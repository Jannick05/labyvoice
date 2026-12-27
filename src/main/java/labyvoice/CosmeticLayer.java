package labyvoice;

import com.mojang.blaze3d.vertex.PoseStack;
import labyvoice.Wardrobe.Picture;
import labyvoice.Wardrobe.Shape;
import labyvoice.Wardrobe.Worn;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.laby.lib.bedrock.molang.MolangContext;
import net.laby.lib.cosmetics.AttachmentPoint;
import net.laby.lib.cosmetics.CosmeticType;
import net.laby.lib.cosmetics.MirrorType;
import net.laby.lib.cosmetics.MoveType;
import net.laby.lib.cosmetics.Side;
import net.laby.lib.model.RigMesh;
import net.laby.lib.model.RigNode;
import net.laby.lib.model.animation.ChannelKeyframe;
import net.laby.lib.model.animation.Clip;
import net.laby.lib.model.animation.KeyframeChannel;
import net.laby.lib.model.animation.Trigger;
import net.laby.lib.model.animation.Vec3Writer;
import net.laby.lib.platform.game.AnimationSubject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.awt.Color;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;

/** Draws LabyMod's cosmetics on players. */
final class CosmeticLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    private static final double DISTANCE = 48; // blocks
    private static final long START = System.currentTimeMillis();

    /** Names like physics_50_fgs_nnn_tail tell what LabyMod does with a part. */
    record Effect(Kind kind, String[] words) {
        enum Kind {COLOR, GLOW, LAYER, PHYSICS, HEAD_GRAVITY, ORIENTATION}

        static Effect of(RigNode node) {
            if (node.effect() == null) return null;
            String[] words = node.name().split("_");
            return switch (node.effect()) {
                case COLOR -> words.length > 1 && (number(words[1]) || words[1].equals("rainbow") && words.length > 2 && number(words[2])) ? new Effect(Kind.COLOR, words) : null;
                case GLOW -> new Effect(Kind.GLOW, words);
                case LAYER -> words.length > 1 ? new Effect(Kind.LAYER, words) : null;
                case PHYSICS -> words.length > 3 && number(words[1]) && words[2].length() == words[3].length() && (words[2].length() == 2 || words[2].length() == 3) ? new Effect(Kind.PHYSICS, words) : null;
                case HEAD_GRAVITY -> words.length > 3 && number(words[1]) && words[2].length() == 1 && words[3].length() == 1 ? new Effect(Kind.HEAD_GRAVITY, words) : null;
                case ORIENTATION -> words.length > 1 ? new Effect(Kind.ORIENTATION, words) : null;
                default -> null; // shortcut: clock hands, extruded pictures and items stand still, add them when someone misses them
            };
        }

        private static boolean number(String word) {
            return word.matches("\\d{1,8}");
        }
    }

    private CosmeticLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
        super(parent);
    }

    static void register() {
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
            if (renderer instanceof AvatarRenderer<?> avatar) helper.register(new CosmeticLayer(avatar));
        });
        LivingEntityFeatureRenderEvents.ALLOW_CAPE_RENDER.register(state -> worn(state).stream()
                .noneMatch(worn -> worn.cosmetic.hideCape() && !worn.broken && Wardrobe.shape(worn.cosmetic.id()) != null && (worn.texture == null || Wardrobe.picture(worn) != null)));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(Wardrobe::clear));
        ClientTickEvents.END_CLIENT_TICK.register(CosmeticLayer::tick);
    }

    private static boolean shown(AbstractClientPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player) return Talkers.ownCosmetics;
        // Other versions are for figures made by the server, and for servers without real accounts
        return Talkers.otherCosmetics && player.getUUID().version() == 4 && mc.player != null && player.distanceToSqr(mc.player) < DISTANCE * DISTANCE;
    }

    private static List<Worn> worn(AbstractClientPlayer player) {
        if (!shown(player)) return List.of();
        Minecraft mc = Minecraft.getInstance();
        UUID id = player == mc.player ? mc.getUser().getProfileId() : player.getUUID();
        return Wardrobe.of(id);
    }

    private static List<Worn> worn(AvatarRenderState state) {
        var level = Minecraft.getInstance().level;
        return level != null && level.getEntity(state.id) instanceof AbstractClientPlayer player ? worn(player) : List.of();
    }

    @Override
    public void submit(PoseStack pose, SubmitNodeCollector out, int light, AvatarRenderState state, float yRot, float xRot) {
        if (state.isInvisible || state.isSpectator) return;
        for (Worn worn : worn(state)) {
            if (worn.broken) continue;
            pose.pushPose();
            try {
                draw(worn, pose, out, light, state);
            } catch (RuntimeException | LinkageError e) {
                worn.broken = true;
                LabyVoice.LOG.error("Could not draw cosmetic {}", worn.cosmetic.id(), e);
            } finally {
                pose.popPose();
            }
        }
    }

    private void draw(Worn worn, PoseStack pose, SubmitNodeCollector out, int light, AvatarRenderState state) {
        var cosmetic = worn.cosmetic;
        if (cosmetic.hideCape() && !state.showCape) return;
        if ((cosmetic.hideCape() || cosmetic.name().contains("Cloak")) && state.chestEquipment.is(Items.ELYTRA)) return; // the name also finds what is worn on a cloak
        Shape shape = Wardrobe.shape(cosmetic.id());
        Picture picture = worn.texture == null ? new Picture(skin(worn, state), true, 1, 50) : Wardrobe.picture(worn);
        if (shape == null || picture == null) return;

        boolean moving = state.walkAnimationSpeed > 0.1f, right = worn.options.shoulderSide() == Side.RIGHT, slim = state.skin.model() == PlayerModelType.SLIM;
        var offset = worn.options.offset();
        float x = offset == null ? 0 : (float) offset.x() / 16, y = offset == null ? 0 : (float) -offset.y() / 16, z = offset == null ? 0 : (float) offset.z() / 16;
        if (cosmetic.type() != CosmeticType.COSMETIC) {
            if (state.isFallFlying || state.swimAmount > 0 || state.hasPose(Pose.SLEEPING) || worn.before == null) return;
            float partial = state.ageInTicks - (float) Math.floor(state.ageInTicks);
            if (cosmetic.type() == CosmeticType.WALKING_PET) {
                Vec3 at = worn.before.lerp(worn.position, partial).subtract(state.x, state.y, state.z);
                pose.mulPose(world(state).mul(new Matrix4f().translate((float) at.x, (float) at.y, (float) at.z)
                        .rotateY(Mth.DEG_TO_RAD * (180 - Mth.rotLerp(partial, worn.yawBefore, worn.yaw))).scale(-1, -1, 1)));
            } else {
                shoulder(worn, pose, state, right, partial);
                x *= right ? -1 : 1;
            }
            pose.translate(x, y, z);
            draw(worn, shape, picture, pose, out, light, state, worn.walking, slim, right);
            return;
        }
        PlayerModel model = getParentModel();
        if (cosmetic.attachedTo() == AttachmentPoint.BODY || cosmetic.attachedTo() == AttachmentPoint.HEAD) {
            (cosmetic.attachedTo() == AttachmentPoint.HEAD ? model.head : model.body).translateAndRotate(pose);
            pose.translate(x, y, z);
            draw(worn, shape, picture, pose, out, light, state, moving, slim, right);
            return;
        }
        boolean arm = cosmetic.attachedTo() == AttachmentPoint.ARM;
        if (!arm && cosmetic.attachedTo() != AttachmentPoint.LEG) return;
        for (boolean side : cosmetic.mirror() ? new boolean[]{false, true} : new boolean[]{right}) {
            pose.pushPose();
            ModelPart limb = arm ? side ? model.rightArm : model.leftArm : side ? model.rightLeg : model.leftLeg;
            limb.translateAndRotate(pose);
            if (side) {
                if (cosmetic.mirrorType() == MirrorType.DUPLICATE) pose.translate(arm ? slim ? -0.0625f : -0.125f : 0, 0, 0);
                else if (cosmetic.mirrorType() == MirrorType.MIRROR) pose.scale(-1, 1, 1);
                else pose.mulPose(new Matrix4f().rotateY(Mth.PI));
            }
            if (arm) pose.translate(slim ? 0.03125f : 0.0625f, -0.125f, 0);
            pose.translate(x, y, z);
            draw(worn, shape, picture, pose, out, light, state, moving, slim, side);
            pose.popPose();
        }
    }

    private static Identifier skin(Worn worn, AvatarRenderState state) {
        UUID player = worn.options.mojangUuid();
        return (player == null || player.getMostSignificantBits() == 0 ? state.skin : Look.skin(player)).body().texturePath();
    }

    /** From the player's own space to the world around the feet, the opposite of what the game does before it draws a player. */
    private static Matrix4f world(AvatarRenderState state) {
        return new Matrix4f().translate(0, state.isCrouching ? -0.125f * state.scale : 0, 0).scale(state.scale).rotateY(Mth.DEG_TO_RAD * (180 - state.bodyRot))
                .scale(-0.9375f, -0.9375f, 0.9375f).translate(0, -1.501f, 0).invert();
    }

    private void shoulder(Worn worn, PoseStack pose, AvatarRenderState state, boolean right, float partial) {
        ModelPart arm = right ? getParentModel().rightArm : getParentModel().leftArm;
        float away = (float) Mth.smoothstep(Mth.lerp(partial, worn.awayBefore, worn.away));
        if (away > 0 && Minecraft.getInstance().level.getEntity(state.id) instanceof AbstractClientPlayer player) {
            var cloak = player.avatarState(); // follows the player a little late
            Vector3f behind = world(state).transformDirection(new Vector3f((float) (cloak.getInterpolatedCloakX(partial) - state.x),
                    (float) (cloak.getInterpolatedCloakY(partial) + 0.5 - state.y), (float) (cloak.getInterpolatedCloakZ(partial) - state.z)));
            pose.translate(behind.x * away, behind.y * away, behind.z * away);
        }
        pose.translate(arm.x / 16, arm.y / 16, arm.z / 16);
        float still = Math.max(0, 1 - state.walkAnimationSpeed) * (1 - away);
        pose.mulPose(new Matrix4f().rotateZYX(arm.zRot * still, arm.yRot * still, arm.xRot * still));
        pose.translate(right ? -0.0625f : 0.0625f, -0.125f, -0.0625f);
    }

    private static void draw(Worn worn, Shape shape, Picture picture, PoseStack pose, SubmitNodeCollector out, int light, AvatarRenderState state, boolean moving, boolean slim, boolean right) {
        float scale = (float) worn.cosmetic.scale();
        pose.scale(scale, scale, scale);
        float tick = (System.currentTimeMillis() - START) / 50f;
        animate(worn, shape, state, moving, tick);
        Clip clip = worn.player.playing(tick);
        long progress = worn.player.progressMillis(tick);
        MolangContext context = new MolangContext();
        context.setQuery("anim_time", progress / 1000.0);

        List<RigNode> nodes = shape.rig().nodes();
        Matrix4f[] places = new Matrix4f[nodes.size()]; // null when hidden
        int[] colors = new int[nodes.size()];
        boolean[] glows = new boolean[nodes.size()];
        float[] position = new float[3], turn = new float[3], size = new float[3];
        for (int i = 0; i < places.length; i++) { // parents come first
            RigNode node = nodes.get(i);
            int parent = node.parent();
            Effect effect = shape.effects()[i];
            if (parent >= 0 && places[parent] == null || effect != null && effect.kind() == Effect.Kind.LAYER && !visible(effect.words(), worn, slim, right)) continue;
            colors[i] = parent < 0 ? -1 : colors[parent];
            glows[i] = parent >= 0 && glows[parent];
            position[0] = position[1] = position[2] = turn[0] = turn[1] = turn[2] = 0;
            size[0] = size[1] = size[2] = 1;
            if (effect != null) switch (effect.kind()) {
                case COLOR -> colors[i] = color(effect.words(), worn, colors[i]);
                case GLOW -> glows[i] = true;
                case PHYSICS -> physics(effect.words(), state, turn);
                case HEAD_GRAVITY -> gravity(effect.words(), state, turn);
                case ORIENTATION -> orientation(effect.words(), state, nodes, parent, turn);
                case LAYER -> {
                }
            }
            var track = clip == null ? null : clip.track(node.name());
            if (track != null) {
                sample(track.position(), progress, context, position);
                sample(track.rotation(), progress, context, turn);
                sample(track.scale(), progress, context, size);
            }
            var at = node.translation();
            var rotation = node.rotation();
            places[i] = (parent < 0 ? new Matrix4f() : new Matrix4f(places[parent])).translate((at.x() + position[0]) / 16, (at.y() + position[1]) / 16, (at.z() + position[2]) / 16)
                    .rotateZ(turn[2] + (rotation == null ? 0 : rotation.z())).rotateY(turn[1] + (rotation == null ? 0 : rotation.y())).rotateX(turn[0] + (rotation == null ? 0 : rotation.x()))
                    .scale(size[0], size[1], size[2]);
        }
        float frame = 1f / picture.frames(), first = System.currentTimeMillis() / picture.delay() % picture.frames() * frame;
        var type = picture.translucent() ? RenderTypes.entityTranslucent(picture.texture()) : RenderTypes.entityCutoutNoCull(picture.texture());
        out.submitCustomGeometry(pose, type, (last, buffer) -> cubes(shape, false, last, buffer, places, colors, glows, light, first, frame));
        // Cubes turned inside out are outlines, of which only the far side is shown
        if (shape.inverted()) out.submitCustomGeometry(pose, RenderTypes.entityCutout(picture.texture()), (last, buffer) -> cubes(shape, true, last, buffer, places, colors, glows, light, first, frame));
    }

    /** Exactly on a keyframe, the library returns it instead of writing its values. */
    private static void sample(KeyframeChannel<ChannelKeyframe, MolangContext> channel, long time, MolangContext context, float[] out) {
        ChannelKeyframe exact = channel.sample(time, context, out, Vec3Writer.FLOAT_ARRAY);
        if (exact == null) return;
        out[0] = exact.x();
        out[1] = exact.y();
        out[2] = exact.z();
    }

    private static void cubes(Shape shape, boolean inverted, PoseStack.Pose pose, com.mojang.blaze3d.vertex.VertexConsumer buffer, Matrix4f[] places, int[] colors, boolean[] glows,
                              int light, float first, float frame) {
        Matrix4f place = new Matrix4f();
        Vector3f at = new Vector3f(), normal = new Vector3f();
        for (RigMesh.Cube cube : shape.rig().mesh().cubes()) {
            int node = cube.node();
            if (places[node] == null || shape.rig().nodes().get(node).inverted() != inverted) continue;
            pose.pose().mul(places[node], place);
            for (RigMesh.Quad quad : cube.quads()) {
                place.transformDirection(normal.set(quad.normal().x(), quad.normal().y(), quad.normal().z()));
                if (normal.lengthSquared() > 0) normal.normalize();
                for (RigMesh.Vertex vertex : quad.vertices()) {
                    place.transformPosition(at.set(vertex.x() / 16, vertex.y() / 16, vertex.z() / 16));
                    buffer.addVertex(at.x, at.y, at.z, colors[node], vertex.u(), first + vertex.v() * frame, OverlayTexture.NO_OVERLAY, glows[node] ? LightTexture.FULL_BRIGHT : light, normal.x, normal.y, normal.z);
                }
            }
        }
    }

    /** Chooses the animation the way LabyMod does. */
    private static void animate(Worn worn, Shape shape, AvatarRenderState state, boolean moving, float tick) {
        if (shape.clips().isEmpty()) return;
        if (worn.clips == null) worn.clips = Wardrobe.triggers(shape);
        // shortcut: the rest of what an animation can ask about the player is answered with 0, no cosmetic looked at uses it
        var subject = (AnimationSubject) Proxy.newProxyInstance(AnimationSubject.class.getClassLoader(), new Class<?>[]{AnimationSubject.class}, (proxy, method, args) -> switch (method.getName()) {
            case "crouching" -> state.isCrouching;
            case "inWater" -> state.isInWater;
            case "onGround" -> !state.isFallFlying;
            default -> method.getReturnType() == boolean.class ? (Object) false : method.getReturnType() == int.class ? (Object) 0 : method.getReturnType() == double.class ? (Object) 0.0 : (Object) 0f;
        });
        if (state.isCrouching != worn.wasCrouching) worn.clips.handle(Trigger.sneakingToggle(false, state.isCrouching), worn.player, subject, tick);
        if (moving != worn.wasMoving) worn.clips.handle(Trigger.movingToggle(false, moving), worn.player, subject, tick);
        worn.wasCrouching = state.isCrouching;
        worn.wasMoving = moving;
        long now = System.currentTimeMillis();
        if (now - worn.triggered > 500 || !worn.player.isPlaying(tick)) {
            worn.triggered = now;
            worn.clips.handle(Trigger.movingOrIdle(moving, state.isCrouching, false), worn.player, subject, tick);
        }
    }

    private static boolean visible(String[] words, Worn worn, boolean slim, boolean right) {
        boolean not = words.length > 2 && words[2].equals("negate");
        return not != switch (words[1]) {
            case "slim" -> slim;
            case "right" -> right;
            default -> worn.options.texture() != null && worn.options.texture().toString().replace("-", "").equals(words[1].replace("-", ""));
        };
    }

    private static int color(String[] words, Worn worn, int parent) {
        if (words[1].equals("rainbow")) {
            long cycle = Math.max(1, Long.parseLong(words[2]));
            return Color.HSBtoRGB(System.currentTimeMillis() % cycle / (float) cycle, 0.8f, 0.8f);
        }
        int index = Integer.parseInt(words[1]);
        return worn.options.hasColor(index) ? 0xFF000000 | worn.options.color(index) : parent;
    }

    /** Swings with the same movement as Minecraft's cape: forward, up and down (gravity) and to the sides (strafe). */
    private static void physics(String[] words, AvatarRenderState state, float[] turn) {
        float strength = Integer.parseInt(words[1]) / 50f * Mth.DEG_TO_RAD;
        String axes = words[2], signs = words[3];
        float forward = state.capeLean / 2 * strength, gravity = state.capeFlap * strength, strafe = state.capeLean2 / 2 * strength;
        if (axes.length() == 3) {
            // Each sign belongs to a movement, each letter to an axis
            if (signs.charAt(0) == 'n') forward = -forward;
            if (signs.charAt(1) == 'n') gravity = -gravity;
            if (signs.charAt(2) == 'n') strafe = -strafe;
            for (int i = 0; i < 3; i++) turn[i] = switch (axes.charAt(i)) {
                case 'f' -> forward;
                case 'g' -> gravity;
                case 's' -> strafe;
                default -> 0;
            };
        } else {
            for (int i = 0; i < 2; i++) {
                int axis = "xyz".indexOf(axes.charAt(i));
                if (axis >= 0) turn[axis] = (i == 0 ? forward : strafe) * (signs.charAt(i) == 'n' ? -1 : 1);
            }
        }
    }

    private static void gravity(String[] words, AvatarRenderState state, float[] turn) {
        int axis = "xyz".indexOf(words[2].charAt(0));
        float pitch = state.xRot - (state.isCrouching ? Mth.RAD_TO_DEG * 0.5f : 0); // the body leans when sneaking
        if (axis >= 0) turn[axis] = -Mth.DEG_TO_RAD * pitch * (words[3].equals("n") ? -1 : 1) * Integer.parseInt(words[1]) / 100;
    }

    private static void orientation(String[] words, AvatarRenderState state, List<RigNode> nodes, int parent, float[] turn) {
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        turn[0] = Mth.PI;
        if (words[1].equalsIgnoreCase("camera")) {
            turn[0] += Mth.DEG_TO_RAD * camera.xRot();
            turn[1] = Mth.DEG_TO_RAD * (camera.yRot() - state.bodyRot);
        } else if (words[1].equalsIgnoreCase("north")) {
            turn[1] = -Mth.DEG_TO_RAD * state.bodyRot;
        }
        for (; parent >= 0; parent = nodes.get(parent).parent()) {
            var rotation = nodes.get(parent).rotation();
            if (rotation == null) continue;
            turn[0] -= rotation.x();
            turn[1] -= rotation.y();
            turn[2] -= rotation.z();
        }
    }

    private static void tick(Minecraft mc) {
        if (mc.level == null || mc.isPaused()) return;
        for (var player : mc.level.players()) {
            int pets = 0;
            for (Worn worn : worn(player)) {
                if (worn.cosmetic.type() == CosmeticType.WALKING_PET) walk(worn, player, pets++);
                else if (worn.cosmetic.type() != CosmeticType.COSMETIC) fly(worn, player);
            }
        }
    }

    // shortcut: a pet goes straight to its owner, also through walls. LabyMod's finds its way
    private static void walk(Worn worn, AbstractClientPlayer owner, int number) {
        double beside = Mth.DEG_TO_RAD * (owner.yBodyRot + 180 + 40 * (number % 2 == 0 ? number + 1 : -number)); // several pets stand apart
        Vec3 goal = owner.position().add(-Math.sin(beside) * 1.5, 0, Math.cos(beside) * 1.5);
        if (worn.position == null || worn.position.distanceToSqr(goal) > 12 * 12) {
            worn.position = worn.before = goal;
            worn.yaw = worn.yawBefore = owner.yBodyRot;
        }
        worn.before = worn.position;
        worn.yawBefore = worn.yaw;
        Vec3 way = goal.subtract(worn.position).multiply(1, 0, 1);
        double far = way.length();
        // Starts when the owner is well away, so it does not turn around with every look
        worn.walking = far > (worn.walking ? 0.3 : 2);
        Vec3 next = worn.position;
        if (worn.walking) {
            next = next.add(way.scale(Math.min(1, Math.max(0.12, far * 0.12) / far)));
            worn.yaw = Mth.rotLerp(0.3f, worn.yaw, (float) (Mth.atan2(way.z, way.x) * Mth.RAD_TO_DEG) - 90);
        }
        var ground = owner.level().clip(new ClipContext(new Vec3(next.x, Math.max(next.y, owner.getY()) + 1.1, next.z), new Vec3(next.x, owner.getY() - 6, next.z), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        double y = ground.getType() == HitResult.Type.MISS ? owner.getY() : ground.getLocation().y;
        worn.position = new Vec3(next.x, Mth.lerp(0.5, next.y, y), next.z);
    }

    /** Sits on the shoulder, and a flying pet follows behind while you walk and until 7 seconds after. */
    private static void fly(Worn worn, AbstractClientPlayer owner) {
        long now = System.currentTimeMillis();
        MoveType move = worn.cosmetic.moveType();
        boolean flying = worn.cosmetic.type() == CosmeticType.FLYING_PET, idles = move != MoveType.MOVE_ONLY, moves = move == MoveType.BOTH || !idles;
        if (owner.walkAnimation.speed() > 0.3f) worn.moved = now;
        long since = now - worn.moved;
        worn.before = worn.position = Vec3.ZERO;
        worn.awayBefore = worn.away;
        worn.walking = moves && since < (!flying ? 100 : idles ? 7_000 : 1_000);
        worn.away = Mth.clamp(worn.away + (flying && moves && (!idles || since < 7_000) ? 0.05f : -0.05f), 0, 1);
    }
}
