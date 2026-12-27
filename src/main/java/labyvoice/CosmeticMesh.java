package labyvoice;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import labyvoice.CosmeticLayer.Effect;
import labyvoice.Wardrobe.Picture;
import labyvoice.Wardrobe.Shape;
import labyvoice.Wardrobe.Worn;
import net.fabricmc.loader.api.FabricLoader;
import net.laby.lib.bedrock.molang.MolangContext;
import net.laby.lib.model.RigMesh;
import net.laby.lib.model.RigNode;
import net.laby.lib.model.animation.BoneTrack;
import net.laby.lib.model.animation.ChannelKeyframe;
import net.laby.lib.model.animation.Clip;
import net.laby.lib.model.animation.KeyframeChannel;
import net.laby.lib.model.animation.Vec3Writer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * One cosmetic made ready to be drawn many times: only the parts that can be seen with this picture, in plain arrays.
 * With many players around, nearly all the time goes to writing corners, so every face left out counts.
 */
final class CosmeticMesh {
    /** Shaders also draw the world as seen from the sun, where the faces turned away from you are needed. */
    private static final boolean SHADERS = FabricLoader.getInstance().isModLoaded("iris");
    private static final Vec3Writer<float[]> WRITER = Vec3Writer.FLOAT_ARRAY;

    final Shape shape;
    final Picture picture;
    final boolean slim, right;
    /** Nothing moves by itself, so the place of each part is only worked out once. */
    private final boolean still;
    private long posed;

    // Parts, parents first
    private final RigNode[] nodes;
    private final Effect[] effects;
    private final int[] parents, colors;
    private final boolean[] glows, hidden, closed;
    private final Matrix4f[] places, inverses;
    private final Map<Clip, BoneTrack<ChannelKeyframe, MolangContext>[]> tracks = new IdentityHashMap<>();

    // Faces: the first ones are normal, the rest turned inside out
    private final int normalFaces;
    private final int[] faceNodes;
    /** 4 corners of x, y, z in the part's own space, then after the pose. */
    private final float[] corners, posedCorners;
    private final float[] normals, posedNormals, uvs;
    /** The plane of faces of solid boxes, which are not seen from behind. All 0 for others. */
    private final float[] planes;

    private record Face(int node, RigMesh.Quad quad, float[] plane) {
    }

    CosmeticMesh(Worn worn, Shape shape, Picture picture, boolean slim, boolean right) {
        this.shape = shape;
        this.picture = picture;
        this.slim = slim;
        this.right = right;
        List<RigNode> all = shape.rig().nodes();
        boolean[] shown = new boolean[all.size()], used = new boolean[all.size()];
        for (int i = 0; i < shown.length; i++) {
            Effect effect = shape.effects()[i];
            shown[i] = (all.get(i).parent() < 0 || shown[all.get(i).parent()])
                    && (effect == null || effect.kind() != Effect.Kind.LAYER || CosmeticLayer.visible(effect.words(), worn, slim, right));
        }
        List<Face> front = new ArrayList<>(), inverted = new ArrayList<>();
        for (RigMesh.Cube cube : shape.rig().mesh().cubes()) {
            if (!shown[cube.node()]) continue;
            float[] center = center(cube);
            for (RigMesh.Quad quad : cube.quads()) {
                float[] plane = plane(quad);
                if (plane == null || picture.empty(quad.vertices())) continue;
                if (center == null) Arrays.fill(plane, 0);
                else if (plane[0] * center[0] + plane[1] * center[1] + plane[2] * center[2] > plane[3]) for (int i = 0; i < 4; i++) plane[i] = -plane[i];
                (all.get(cube.node()).inverted() ? inverted : front).add(new Face(cube.node(), quad, plane));
                for (int node = cube.node(); node >= 0 && !used[node]; node = all.get(node).parent()) used[node] = true;
            }
        }
        normalFaces = front.size();
        front.addAll(inverted);

        int count = 0;
        int[] numbers = new int[used.length];
        for (int i = 0; i < used.length; i++) numbers[i] = used[i] ? count++ : -1;
        nodes = new RigNode[count];
        effects = new Effect[count];
        parents = new int[count];
        colors = new int[count];
        glows = new boolean[count];
        hidden = new boolean[count];
        closed = new boolean[count];
        places = new Matrix4f[count];
        inverses = new Matrix4f[count];
        boolean moves = !shape.clips().isEmpty();
        for (int i = 0; i < used.length; i++) {
            int number = numbers[i];
            if (number < 0) continue;
            nodes[number] = all.get(i);
            effects[number] = shape.effects()[i];
            parents[number] = all.get(i).parent() < 0 ? -1 : numbers[all.get(i).parent()];
            places[number] = new Matrix4f();
            inverses[number] = new Matrix4f();
            Effect effect = effects[number];
            moves |= effect != null && switch (effect.kind()) {
                case PHYSICS, HEAD_GRAVITY, ORIENTATION -> true;
                case COLOR -> effect.words()[1].equals("rainbow");
                case GLOW, LAYER -> false;
            };
        }
        still = !moves;

        int faces = front.size();
        faceNodes = new int[faces];
        corners = new float[faces * 12];
        posedCorners = new float[faces * 12];
        normals = new float[faces * 3];
        posedNormals = new float[faces * 3];
        uvs = new float[faces * 8];
        planes = new float[faces * 4];
        for (int face = 0; face < faces; face++) {
            Face made = front.get(face);
            faceNodes[face] = numbers[made.node];
            System.arraycopy(made.plane, 0, planes, face * 4, 4);
            closed[faceNodes[face]] |= made.plane[0] != 0 || made.plane[1] != 0 || made.plane[2] != 0;
            normals[face * 3] = made.quad.normal().x();
            normals[face * 3 + 1] = made.quad.normal().y();
            normals[face * 3 + 2] = made.quad.normal().z();
            for (int i = 0; i < 4; i++) {
                RigMesh.Vertex vertex = made.quad.vertices().get(i);
                corners[face * 12 + i * 3] = vertex.x() / 16;
                corners[face * 12 + i * 3 + 1] = vertex.y() / 16;
                corners[face * 12 + i * 3 + 2] = vertex.z() / 16;
                uvs[face * 8 + i * 2] = vertex.u();
                uvs[face * 8 + i * 2 + 1] = vertex.v();
            }
        }
    }

    boolean hasNormal() {
        return normalFaces > 0;
    }

    boolean hasInverted() {
        return faceNodes.length > normalFaces;
    }

    /** The middle of a box of which no side can be looked through, otherwise null. */
    private float[] center(RigMesh.Cube cube) {
        if (SHADERS || cube.quads().size() != 6 || shape.rig().nodes().get(cube.node()).inverted()) return null;
        float[] center = new float[3];
        for (RigMesh.Quad quad : cube.quads()) {
            if (plane(quad) == null || !picture.solid(quad.vertices())) return null;
            for (RigMesh.Vertex vertex : quad.vertices()) {
                center[0] += vertex.x() / 16 / 24;
                center[1] += vertex.y() / 16 / 24;
                center[2] += vertex.z() / 16 / 24;
            }
        }
        return center;
    }

    /** x, y and z of the direction and the distance, or null for a face without any area. */
    private static float[] plane(RigMesh.Quad quad) {
        List<RigMesh.Vertex> v = quad.vertices();
        if (v.size() != 4) return null;
        Vector3f a = new Vector3f(v.get(2).x() - v.get(0).x(), v.get(2).y() - v.get(0).y(), v.get(2).z() - v.get(0).z()).div(16);
        Vector3f b = new Vector3f(v.get(3).x() - v.get(1).x(), v.get(3).y() - v.get(1).y(), v.get(3).z() - v.get(1).z()).div(16);
        Vector3f normal = a.cross(b);
        if (normal.length() < 1e-8f) return null;
        normal.normalize();
        return new float[]{normal.x, normal.y, normal.z, normal.dot(v.get(0).x() / 16, v.get(0).y() / 16, v.get(0).z() / 16)};
    }

    /** Works out where each part is now. Those far away move less often, which is not seen but costs the most. */
    void pose(Worn worn, AvatarRenderState state, boolean moving) {
        long now = System.currentTimeMillis();
        double distance = state.distanceToCameraSq;
        if (posed != 0 && (still || now - posed < (distance < 10 * 10 ? 0 : distance < 24 * 24 ? 33 : 66))) return;
        posed = now;
        float tick = (now - CosmeticLayer.START) / 50f;
        CosmeticLayer.animate(worn, shape, state, moving, tick);
        Clip clip = worn.player.playing(tick);
        long progress = worn.player.progressMillis(tick);
        var bones = clip == null ? null : tracks.computeIfAbsent(clip, this::tracks);
        MolangContext context = null;
        if (bones != null) {
            context = new MolangContext();
            context.setQuery("anim_time", progress / 1000.0);
        }

        float[] position = new float[3], turn = new float[3], size = new float[3];
        for (int i = 0; i < nodes.length; i++) {
            RigNode node = nodes[i];
            int parent = parents[i];
            Effect effect = effects[i];
            hidden[i] = parent >= 0 && hidden[parent];
            if (hidden[i]) continue;
            colors[i] = parent < 0 ? -1 : colors[parent];
            glows[i] = parent >= 0 && glows[parent];
            position[0] = position[1] = position[2] = turn[0] = turn[1] = turn[2] = 0;
            size[0] = size[1] = size[2] = 1;
            if (effect != null) switch (effect.kind()) {
                case COLOR -> colors[i] = CosmeticLayer.color(effect.words(), worn, colors[i]);
                case GLOW -> glows[i] = true;
                case PHYSICS -> CosmeticLayer.physics(effect.words(), state, turn);
                case HEAD_GRAVITY -> CosmeticLayer.gravity(effect.words(), state, turn);
                case ORIENTATION -> CosmeticLayer.orientation(effect.words(), state, shape.rig().nodes(), node.parent(), turn);
                case LAYER -> {
                }
            }
            if (bones != null && bones[i] != null) {
                sample(bones[i].position(), progress, context, position);
                sample(bones[i].rotation(), progress, context, turn);
                sample(bones[i].scale(), progress, context, size);
            }
            // Animations hide parts by making them 0 large
            if (size[0] == 0 && size[1] == 0 || size[1] == 0 && size[2] == 0 || size[0] == 0 && size[2] == 0) {
                hidden[i] = true;
                continue;
            }
            var at = node.translation();
            var rotation = node.rotation();
            if (rotation != null) {
                turn[0] += rotation.x();
                turn[1] += rotation.y();
                turn[2] += rotation.z();
            }
            Matrix4f place = parent < 0 ? places[i].identity() : places[i].set(places[parent]);
            place.translate((at.x() + position[0]) / 16, (at.y() + position[1]) / 16, (at.z() + position[2]) / 16);
            if (turn[2] != 0) place.rotateZ(turn[2]);
            if (turn[1] != 0) place.rotateY(turn[1]);
            if (turn[0] != 0) place.rotateX(turn[0]);
            if (size[0] != 1 || size[1] != 1 || size[2] != 1) place.scale(size[0], size[1], size[2]);
            if (closed[i]) place.invertAffine(inverses[i]);
        }

        Vector3f at = new Vector3f();
        for (int face = 0; face < faceNodes.length; face++) {
            int node = faceNodes[face];
            if (hidden[node]) continue;
            Matrix4f place = places[node];
            for (int i = face * 12; i < face * 12 + 12; i += 3) {
                place.transformPosition(corners[i], corners[i + 1], corners[i + 2], at);
                posedCorners[i] = at.x;
                posedCorners[i + 1] = at.y;
                posedCorners[i + 2] = at.z;
            }
            int n = face * 3;
            place.transformDirection(normals[n], normals[n + 1], normals[n + 2], at);
            if (at.lengthSquared() > 0) at.normalize();
            posedNormals[n] = at.x;
            posedNormals[n + 1] = at.y;
            posedNormals[n + 2] = at.z;
        }
    }

    @SuppressWarnings("unchecked")
    private BoneTrack<ChannelKeyframe, MolangContext>[] tracks(Clip clip) {
        return Arrays.stream(nodes).map(node -> clip.track(node.name())).toArray(BoneTrack[]::new);
    }

    /** Exactly on a keyframe, the library returns it instead of writing its values. */
    private static void sample(KeyframeChannel<ChannelKeyframe, MolangContext> channel, long time, MolangContext context, float[] out) {
        ChannelKeyframe exact = channel.sample(time, context, out, WRITER);
        if (exact == null) return;
        out[0] = exact.x();
        out[1] = exact.y();
        out[2] = exact.z();
    }

    void write(boolean inverted, PoseStack.Pose pose, VertexConsumer buffer, int light, float firstFrame, float frame) {
        Matrix4f m = pose.pose();
        float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12(), m20 = m.m20(), m21 = m.m21(), m22 = m.m22(), m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
        float size = 1 / (float) Math.sqrt(m00 * m00 + m01 * m01 + m02 * m02); // the same in all directions
        // In menus everything is seen from far away in front instead of from the camera
        boolean leaveOut = !inverted && RenderSystem.getProjectionType() == ProjectionType.PERSPECTIVE;
        Vector3f camera = leaveOut ? m.invertAffine(new Matrix4f()).getTranslation(new Vector3f()) : null, eye = new Vector3f();
        int last = -1;
        for (int face = inverted ? normalFaces : 0, end = inverted ? faceNodes.length : normalFaces; face < end; face++) {
            int node = faceNodes[face];
            if (hidden[node]) continue;
            if (leaveOut && closed[node]) {
                if (node != last) inverses[node].transformPosition(camera, eye);
                last = node;
                int p = face * 4;
                if (planes[p] * eye.x + planes[p + 1] * eye.y + planes[p + 2] * eye.z < planes[p + 3]) continue; // seen from behind
            }
            int color = colors[node], brightness = glows[node] ? LightTexture.FULL_BRIGHT : light, n = face * 3;
            float x = posedNormals[n], y = posedNormals[n + 1], z = posedNormals[n + 2];
            float nx = (m00 * x + m10 * y + m20 * z) * size, ny = (m01 * x + m11 * y + m21 * z) * size, nz = (m02 * x + m12 * y + m22 * z) * size;
            for (int i = 0; i < 4; i++) {
                int c = face * 12 + i * 3, t = face * 8 + i * 2;
                x = posedCorners[c];
                y = posedCorners[c + 1];
                z = posedCorners[c + 2];
                buffer.addVertex(m00 * x + m10 * y + m20 * z + m30, m01 * x + m11 * y + m21 * z + m31, m02 * x + m12 * y + m22 * z + m32,
                        color, uvs[t], firstFrame + uvs[t + 1] * frame, OverlayTexture.NO_OVERLAY, brightness, nx, ny, nz);
            }
        }
    }
}
