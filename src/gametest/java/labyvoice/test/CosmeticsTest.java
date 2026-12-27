package labyvoice.test;

import com.mojang.authlib.GameProfile;
import com.sun.net.httpserver.HttpServer;
import labyvoice.TalkersScreen;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.phys.Vec3;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Cosmetics from a small server of our own, so LabyMod is never asked. */
final class CosmeticsTest {
    private static final UUID LEFT = UUID.randomUUID(), RIGHT = UUID.randomUUID(), HAT = new UUID(1, 2);
    private static final Map<String, byte[]> FILES = new ConcurrentHashMap<>();
    private static final List<String> ASKED = new java.util.concurrent.CopyOnWriteArrayList<>();

    static void serve() {
        put("cosmetics/index.json", """
                {"cosmetics": {
                "1": {"id": 1, "type": "COSMETIC", "name": "Hat", "options": ["texture", "rgb"], "scale": 1, "attached_to": "HEAD", "texture_type": "TYPE_BOUND", "texture_directory": "1"},
                "2": {"id": 2, "type": "COSMETIC", "name": "Cloak", "options": [], "scale": 1, "attached_to": "BODY", "texture_type": "USER_BOUND", "texture_directory": "2", "hide_cape": true},
                "3": {"id": 3, "type": "WALKING_PET", "name": "Pet", "options": ["mojang_uuid"], "scale": 1, "attached_to": "BODY", "texture_type": "MOJANG_BOUND", "move_type": "BOTH"},
                "4": {"id": 4, "type": "NEW_KIND", "name": "From the future", "options": [], "attached_to": "ARM"},
                "5": {"id": 5, "type": "COSMETIC", "name": "Missing", "options": [], "scale": 1, "attached_to": "BODY", "texture_type": "TYPE_BOUND"}}}""");
        // The hat has a part in the player's colour, a part for another picture, and is moved up by its animation
        put("cosmetics/1/geo.json", model(bone("hat", null, "[-5, 8, -5], \"size\": [10, 2, 10]") + "," + bone("color_0_top", "hat", "[-3, 10, -3], \"size\": [6, 6, 6]") + ","
                + bone("layer_" + new UUID(3, 4), "hat", "[-20, 8, -20], \"size\": [40, 1, 40]")));
        put("cosmetics/1/animation.json", """
                {"format_version": "1.8.0", "animations": {"up": {"loop": true, "anim_time_update": "-t IDLE,MOVING,SNEAK_IDLE,SNEAK_MOVING", "bones": {"hat": {"position": [0, 4, 0]}}}}}""");
        put("cosmetics/2/geo.json", model(bone("physics_50_fgs_ppp", null, "[-5, 8, 2], \"size\": [10, 16, 1]")));
        put("cosmetics/3/geo.json", model(bone("pet", null, "[-4, 0, -4], \"size\": [8, 8, 8]")));
        put("textures/1/" + HAT, picture(Color.WHITE));
        put("textures/2/" + LEFT, picture(Color.BLUE));
        put(LEFT + "/products", "{\"c\": [{\"i\": 1, \"d\": [\"" + HAT + "\", \"ff0000\"]}, {\"i\": 2, \"d\": []}, {\"i\": 4, \"d\": []}, {\"i\": 5}, {\"i\": 99, \"d\": [null]}]}");
        put(RIGHT + "/products", "{\"c\": [{\"i\": 3, \"d\": [\"00000000-0000-0000-0000-000000000000\"]}]}");
        put(Minecraft.getInstance().getUser().getProfileId() + "/products", "{\"c\": [{\"i\": 1, \"d\": [\"" + HAT + "\", \"00ff00\"]}]}");
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", request -> {
                String path = request.getRequestURI().getPath().substring(1);
                ASKED.add(path);
                byte[] file = FILES.get(path);
                request.sendResponseHeaders(file == null ? 404 : 200, file == null ? -1 : file.length);
                if (file != null) request.getResponseBody().write(file);
                request.close();
            });
            server.start();
            for (String address : new String[]{"players", "files"}) field("labyvoice.Wardrobe", address).set(null, "http://127.0.0.1:" + server.getAddress().getPort() + "/");
        } catch (IOException | ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static void run(ClientGameTestContext context) {
        context.runOnClient(mc -> {
            add(mc, LEFT, 2_000_001, 1.5);
            add(mc, RIGHT, 2_000_002, -1.5);
        });
        context.waitFor(mc -> worn(LEFT).size() == 4 && ready(LEFT, 0) && ready(LEFT, 1) && worn(RIGHT).size() == 1 && ready(RIGHT, 0));
        context.waitTicks(20);
        context.takeScreenshot("cosmetics");
        context.runOnClient(mc -> {
            for (UUID id : new UUID[]{LEFT, RIGHT}) for (Object worn : worn(id)) if ((boolean) value(worn, "broken")) throw new AssertionError("could not be drawn");
            if ((double) value(worn(LEFT).getFirst(), "reach") < 1000 || (double) value(worn(LEFT).getLast(), "reach") != 16) throw new AssertionError("only the second one on the body should disappear far away");
            Object hat = ((Object[]) value(worn(LEFT).getFirst(), "meshes"))[0];
            if (((int[]) value(hat, "faceNodes")).length != 12) throw new AssertionError("the hidden part of the hat is still drawn");
            double pet = ((Vec3) value(worn(RIGHT).getFirst(), "position")).distanceTo(mc.level.getPlayerByUUID(RIGHT).position());
            if (pet > 3) throw new AssertionError("the pet is " + pet + " blocks away");
            mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
        });
        UUID self = context.computeOnClient(mc -> mc.getUser().getProfileId());
        context.waitFor(mc -> worn(self).size() == 1 && ready(self, 0));
        context.takeScreenshot("cosmetics-yourself");

        // Both switches off: nobody is looked up any more
        context.setScreen(() -> new TalkersScreen());
        context.waitTicks(5);
        double[] size = context.computeOnClient(mc -> new double[]{mc.getWindow().getGuiScale(), mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()});
        for (int y : new int[]{22, 40}) {
            context.getInput().setCursorPos((size[1] / 2 + 90) * size[0], (size[2] / 2 + y) * size[0]);
            context.waitTick();
            context.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
            context.waitTick();
        }
        context.takeScreenshot("cosmetics-switches");
        context.setScreen(() -> null);
        context.runOnClient(mc -> {
            try {
                String saved = Files.readString(FabricLoader.getInstance().getConfigDir().resolve("labyvoice.properties"));
                if (!saved.contains("otherCosmetics=false") || !saved.contains("ownCosmetics=false")) throw new AssertionError("not saved: " + saved);
                Method clear = Class.forName("labyvoice.Wardrobe").getDeclaredMethod("clear");
                clear.setAccessible(true);
                clear.invoke(null);
            } catch (IOException | ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            ASKED.clear();
        });
        context.waitTicks(20);
        context.takeScreenshot("cosmetics-off");
        if (!ASKED.isEmpty()) throw new AssertionError("asked for " + ASKED + " while turned off");
        context.runOnClient(mc -> {
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            mc.level.removeEntity(2_000_001, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            mc.level.removeEntity(2_000_002, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            field("labyvoice.Talkers", "otherCosmetics", true);
            field("labyvoice.Talkers", "ownCosmetics", true);
        });
        System.out.println("LabyVoice cosmetics passed");
    }

    private static void add(Minecraft mc, UUID id, int entity, double side) {
        var player = new RemotePlayer(mc.level, new GameProfile(id, entity % 2 == 0 ? "Pet" : "Cloak"));
        player.setId(entity);
        double yaw = Math.toRadians(mc.player.getYRot());
        player.setPos(mc.player.getX() - Math.sin(yaw) * 4 + Math.cos(yaw) * side, mc.player.getY(), mc.player.getZ() + Math.cos(yaw) * 4 + Math.sin(yaw) * side);
        float turned = mc.player.getYRot() + (entity % 2 == 0 ? 180 : 30);
        player.setYRot(turned);
        player.yRotO = player.yBodyRot = player.yBodyRotO = player.yHeadRot = player.yHeadRotO = turned;
        try { // all parts of the skin on, or the cloak is hidden like Minecraft's own
            Field parts = net.minecraft.world.entity.Avatar.class.getDeclaredField("DATA_PLAYER_MODE_CUSTOMISATION");
            parts.setAccessible(true);
            @SuppressWarnings("unchecked") var accessor = (net.minecraft.network.syncher.EntityDataAccessor<Byte>) parts.get(null);
            player.getEntityData().set(accessor, (byte) 127);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        mc.level.addEntity(player);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> worn(UUID player) {
        return (List<Object>) call("of", UUID.class, player);
    }

    private static boolean ready(UUID player, int number) {
        Object worn = worn(player).get(number);
        try {
            Object cosmetic = value(worn, "cosmetic");
            Method id = cosmetic.getClass().getMethod("id");
            return call("shape", int.class, id.invoke(cosmetic)) != null && (value(worn, "texture") == null || call("picture", worn.getClass(), worn) != null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object call(String name, Class<?> type, Object argument) {
        try {
            Method method = Class.forName("labyvoice.Wardrobe").getDeclaredMethod(name, type);
            method.setAccessible(true);
            return method.invoke(null, argument);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object value(Object owner, String name) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Field field(String owner, String name) throws ReflectiveOperationException {
        Field field = Class.forName(owner).getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void field(String owner, String name, Object value) {
        try {
            field(owner, name).set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static String model(String bones) {
        return "{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{\"description\": {\"identifier\": \"geometry.unknown\", \"texture_width\": 64, \"texture_height\": 64}, \"bones\": [" + bones + "]}]}";
    }

    private static String bone(String name, String parent, String cube) {
        return "{\"name\": \"" + name + "\"," + (parent == null ? "" : "\"parent\": \"" + parent + "\",") + "\"pivot\": [0, 24, 0], \"cubes\": [{\"origin\": " + cube + ", \"uv\": [0, 0]}]}";
    }

    private static void put(String path, String text) {
        FILES.put(path, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void put(String path, byte[] picture) {
        FILES.put(path, picture);
    }

    private static byte[] picture(Color color) {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics graphics = image.getGraphics();
        graphics.setColor(color);
        graphics.fillRect(0, 0, 64, 64);
        graphics.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return out.toByteArray();
    }
}
