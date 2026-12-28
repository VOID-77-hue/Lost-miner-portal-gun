package portal;

import java.lang.reflect.*;
import java.util.Map;

/** Portal qurol: B bosib turilsa chiziq chiqadi, qo'yib yuborilsa o'q kamondek uchadi va tekkan joyda portal ochiladi. */
public class PortalMod {
    private static final String P = "com.fsilva.marcelo.lostminer.";
    private static final int[][] PALETTE = {{30, 30, 38}, {225, 230, 235}, {120, 128, 140}, {40, 150, 255}, {255, 140, 20}};
    private static final String[] AMMO = {"blue_orb", "orange_orb"};
    private static final String[] GUN = {   // uchi chapga qaragan
        "................", "................", "................", "................",
        "................", "aa..aaaaaaaaa...", ".aaabbbbbbbbba..", "..accdddddbbba..",
        ".aaabbbbbbbbba..", "aa..aaaaaaaaa...", ".........acca...", ".........acca...",
        "..........aa....", "................", "................", "................"};

    private boolean hello, aiming, sitWas;
    private int sign = 1, aimDir = 1, next;       // next: 0 = ko'k, 1 = sabzirang
    private long lastError, lastShot;

    // uchayotgan o'q
    private Object shot, shotId;
    private int shotColor, still;
    private long shotStart;
    private final java.util.List<float[]> path = new java.util.ArrayList<>(); // {posx, posy, x, y}

    // portallar: {chiqishX, chiqishY (o'yin), x, y (3D)}
    private final float[][] portals = new float[2][];
    private final Object[][] looks = new Object[2][];
    private boolean locked;                       // portaldan uzoqlashmaguncha qayta ishlamaydi

    private Object modelWorld, shown;
    private final java.util.Map<String, Object[]> solids = new java.util.HashMap<>();
    private final java.util.Map<Object, float[]> places = new java.util.IdentityHashMap<>();
    private final java.util.Map<Object, Float> hidden = new java.util.IdentityHashMap<>();
    private final java.util.Map<Object, Object> removed = new java.util.IdentityHashMap<>();

    public void onPlayerTick(Object player, float dt) {
        try {
            Object r = renderer();
            if (r == null) return;
            if (!hello) { hello = true; report("Portal v3 ishga tushdi"); }

            Object gui = get(r, "gui1");
            boolean holding = isGun((Integer) call(gui, "getIdSelected", new Class<?>[0]));
            if (!holding && aiming) stopAim(player);
            // diagnostika: oddiy kamon tortilayotganda maydonlarni nusxalab oladi
            if (!holding && !dumped && (Boolean) get(player, "queratiraralgo") && ++drawn == 15) {
                dumped = true;
                StringBuilder s = new StringBuilder();
                dump(s, "PLAYER", player);
                dump(s, "RENDERER", r);
                copy(s.toString());
                report("Ma'lumot nusxalandi, chatga joylang (Paste)");
            }
            holdGun(r, player, holding);
            follow(player, r);
            teleport(player);
            if (!holding) return;

            set(r, "picaretaOn", false);
            if (!aiming) set(player, "queratiraralgo", false);

            // pastga tugmasi: ikkala portalni o'chiradi
            boolean sit = ((Number) get(r, "setasVert")).intValue() == -1
                    && ((Number) get(r, "setasHoriz")).intValue() == 0;
            if (sit && !sitWas) clearPortals();
            sitWas = sit;

            boolean b = (Boolean) get(r, "bot1");
            if (b && !aiming && shot == null && System.currentTimeMillis() - lastShot > 400) aiming = true;
            if (!aiming) return;
            aimDir = ((Number) get(player, "qualdirecao")).intValue() > 0 ? 1 : -1;
            int ammo = modId(AMMO[next]);
            aim(r, player, ammo);
            if (!b) fire(player, ammo);
        } catch (Throwable e) {
            if (System.currentTimeMillis() - lastError > 4000) {
                lastError = System.currentTimeMillis();
                report("Portal xato: " + (e.getCause() != null ? e.getCause() : e));
            }
        }
    }

    private void aim(Object r, Object player, int ammo) throws Exception {
        float cx = ((Number) get(r, "fbW")).floatValue() / 2;
        float cy = ((Number) get(r, "fbH")).floatValue() / 2;
        set(player, "temfelcha", true);
        set(player, "id_flecha", ammo);
        drag(player, ammo, cx, cy);
        if (((Number) get(player, "lastdir_atirar_algo")).intValue() * aimDir < 0) {
            sign = -sign;
            drag(player, ammo, cx, cy);
        }
    }

    private void drag(Object player, int ammo, float cx, float cy) throws Exception {
        call(player, "querAtirarAlgo",
                new Class<?>[]{int.class, boolean.class, float.class, float.class, float.class, float.class},
                ammo, false, cx, cy, cx - aimDir * sign * cx / 2, cy);
        set(player, "queratiraralgo", false);
    }

    private void fire(Object player, int ammo) throws Exception {
        Class<?> pool = Class.forName(P + "itens.PoolObjs", false, player.getClass().getClassLoader());
        Object objs = pool.getMethod("getInstance").invoke(null);
        for (Method m : pool.getDeclaredMethods()) {
            if (!m.getName().equals("startAlgo") || m.getParameterTypes().length != 12) continue;
            m.setAccessible(true);
            Object s = m.invoke(objs, ammo, false,
                    get(player, "start_arremessox"), get(player, "start_arremessoy"),
                    aimDir, get(player, "forca_arremessox"), 0f,
                    false, false, 0, myId(player), -1);
            stopAim(player);
            lastShot = System.currentTimeMillis();
            if (s == null) return;
            shot = s;
            shotId = get(s, "id");
            shotColor = next;
            next = 1 - next;
            shotStart = lastShot;
            still = 0;
            path.clear();
            return;
        }
        throw new NoSuchMethodException("startAlgo");
    }

    /** O'qni kuzatadi: to'xtasa yoki yo'qolsa, o'sha joyda portal ochadi. */
    private void follow(Object player, Object r) throws Exception {
        if (shot == null) return;
        if (System.currentTimeMillis() - shotStart > 4000) { shot = null; return; }
        boolean gone = !get(shot, "id").equals(shotId);
        if (!gone) {
            Object obj = get(shot, "obj");
            if (obj != null) {
                Object c = obj.getClass().getMethod("getTransformedCenter").invoke(obj);
                float[] now = {(Float) get(shot, "posx"), (Float) get(shot, "posy"),
                        (Float) get(c, "x"), (Float) get(c, "y")};
                float[] last = path.isEmpty() ? null : path.get(path.size() - 1);
                if (last != null && Math.abs(now[0] - last[0]) < 0.01f && Math.abs(now[1] - last[1]) < 0.01f) still++;
                else { still = 0; path.add(now); }
            }
        }
        if (!gone && still < 3) return;
        shot = null;
        if (path.isEmpty()) return;
        float[] end = path.get(path.size() - 1);
        float[] back = path.get(Math.max(0, path.size() - 5));   // devordan sal oldingi nuqta
        // pastga tushayotgan o'q (yer): portal yer ustida tursin (3D da y pastga o'sadi)
        float y = end[3] > back[3] ? end[3] - half(player) * 1.15f : end[3];
        portals[shotColor] = new float[]{back[0], back[1], end[2], y};
        showPortal(r, player, shotColor);
        locked = true;
    }

    private void teleport(Object player) throws Exception {
        if (portals[0] == null || portals[1] == null) return;
        float half = half(player);
        Object pos = get(player, "posJPCT");
        float x = (Float) get(pos, "x"), y = (Float) get(pos, "y");
        int in = -1;
        for (int i = 0; i < 2; i++)
            if (Math.abs(x - portals[i][2]) < half && Math.abs(y - portals[i][3]) < half * 1.6f) in = i;
        if (in < 0) { locked = false; return; }
        if (locked) return;
        locked = true;
        float[] out = portals[1 - in];
        try {
            set(player, "posx", out[0]);
            set(player, "posy", out[1]);
        } catch (NoSuchFieldException e) {
            report("Joy maydoni topilmadi: " + floatFields(player));
        }
    }

    private boolean dumped;
    private int drawn;

    private static void dump(StringBuilder s, String title, Object o) throws Exception {
        s.append("== ").append(title).append('\n');
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass())
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                Class<?> t = f.getType();
                if (!t.isPrimitive() && !t.getName().endsWith("SimpleVector")) continue;
                f.setAccessible(true);
                s.append(f.getName()).append('=').append(f.get(o)).append('\n');
            }
    }

    private static void copy(final String text) throws Exception {
        final Object app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
        Class<?> looper = Class.forName("android.os.Looper");
        Object handler = Class.forName("android.os.Handler").getConstructor(looper)
                .newInstance(looper.getMethod("getMainLooper").invoke(null));
        Runnable job = () -> {
            try {
                Object board = Class.forName("android.content.Context")
                        .getMethod("getSystemService", String.class).invoke(app, "clipboard");
                Class<?> data = Class.forName("android.content.ClipData");
                Object clip = data.getMethod("newPlainText", CharSequence.class, CharSequence.class)
                        .invoke(null, "portal", text);
                Class.forName("android.content.ClipboardManager").getMethod("setPrimaryClip", data).invoke(board, clip);
            } catch (Exception e) {
                report("Nusxalash xatosi: " + e);
            }
        };
        handler.getClass().getMethod("post", Runnable.class).invoke(handler, job);
    }

    private static String floatFields(Object o) {
        StringBuilder s = new StringBuilder();
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass())
            for (Field f : c.getDeclaredFields())
                if (f.getType() == float.class && f.getName().toLowerCase().contains("pos")) s.append(f.getName()).append(' ');
        return s.toString();
    }

    private void showPortal(Object r, Object player, int color) throws Exception {
        Object world = modelWorld != null ? modelWorld : get(r, "world");
        float half = half(player);
        if (looks[color] == null) {
            String[] art = new String[16];
            for (int row = 0; row < 16; row++) {
                StringBuilder line = new StringBuilder();
                for (int col = 0; col < 16; col++) {
                    float dx = (col - 7.5f) / 3.6f, dy = (row - 7.5f) / 8f;
                    float d = dx * dx + dy * dy;
                    line.append(d > 1f ? '.' : d > 0.45f ? (char) ('d' + color) : 'a');
                }
                art[row] = line.toString();
            }
            looks[color] = shape(world, art, 1, half * 2.4f / 16f);
        }
        Object pos = get(player, "posJPCT");
        move(looks[color], portals[color][2], portals[color][3], front(world, (Float) get(pos, "z"), half));
    }

    private void clearPortals() throws Exception {
        for (int i = 0; i < 2; i++) {
            portals[i] = null;
            if (looks[i] != null) for (Object o : looks[i]) visible(o, false);
        }
        next = 0;
    }

    private void move(Object[] parts, float x, float y, float z) throws Exception {
        Class<?> object3d = Class.forName("com.threed.jpct.Object3D");
        for (Object o : parts) {
            float[] at = places.get(o);
            object3d.getMethod("translate", float.class, float.class, float.class)
                    .invoke(o, x - at[0], y - at[1], z - at[2]);
            at[0] = x; at[1] = y; at[2] = z;
            visible(o, true);
        }
    }

    private void holdGun(Object r, Object player, boolean on) throws Exception {
        Object body = get(player, "esse");
        Object handD = get(body, "in_game_item_d");
        Object world = removed.containsKey(handD) ? removed.get(handD) : worldOf(r, handD);
        if (world == null) world = get(r, "world");
        if (world != modelWorld) {   // boshqa dunyo: eski shakllar yaroqsiz
            solids.clear(); places.clear(); shown = null; shot = null;
            portals[0] = portals[1] = null;
            looks[0] = looks[1] = null;
            modelWorld = world;
        }
        if (!on) {
            if (shown != null) {
                for (Object o : (Object[]) shown) visible(o, false);
                shown = null;
                for (Map.Entry<Object, Float> e : hidden.entrySet()) scaleTo(e.getKey(), e.getValue());
                hidden.clear();
                Class<?> object3d = Class.forName("com.threed.jpct.Object3D");
                for (Map.Entry<Object, Object> e : removed.entrySet())
                    e.getValue().getClass().getMethod("addObject", object3d).invoke(e.getValue(), e.getKey());
                removed.clear();
                visible(get(body, "in_game_d"), true);
                visible(get(body, "in_game_e"), true);
                set(player, "queratiraralgo", false);
            }
            return;
        }
        int side = ((Number) get(player, "qualdirecao")).intValue() > 0 ? 1 : -1;
        float half = half(player);
        Object[] parts = solids.get("gun" + side);
        if (parts == null) {
            parts = shape(world, GUN, side, half * 0.9f / 16f);
            solids.put("gun" + side, parts);
        }
        if (shown != null && shown != parts) for (Object o : (Object[]) shown) visible(o, false);
        shown = parts;

        for (String n : new String[]{"in_game_item_d", "in_game_item_e", "in_game_d", "in_game_e", "arco", "flecha_arco"}) {
            Object o = get(body, n);
            if (o == null) continue;
            if (!hidden.containsKey(o)) {
                float size = (Float) o.getClass().getMethod("getScale").invoke(o);
                hidden.put(o, size > 0.01f ? size : 1f);
            }
            scaleTo(o, 0.0001f);
            visible(o, false);
            Object w = worldOf(r, o);
            if (w != null) {
                w.getClass().getMethod("removeObject", Class.forName("com.threed.jpct.Object3D")).invoke(w, o);
                removed.put(o, w);
            }
        }
        Object pos = get(player, "posJPCT");
        move(parts, (Float) get(pos, "x") + side * half * 0.6f, (Float) get(pos, "y"),
                front(world, (Float) get(pos, "z"), half * 1.8f));
    }

    /** Har bir nuqta = kichik kvadrat; har bir rang uchun bitta shakl. */
    private Object[] shape(Object world, String[] art, int side, float px) throws Exception {
        Class<?> object3d = Class.forName("com.threed.jpct.Object3D");
        Class<?> color = Class.forName("com.threed.jpct.RGBColor");
        Class<?> texture = Class.forName("com.threed.jpct.Texture");
        Class<?> manager = Class.forName("com.threed.jpct.TextureManager");
        Object textures = manager.getMethod("getInstance").invoke(null);
        java.util.List<Object> parts = new java.util.ArrayList<>();
        for (int c = 0; c < PALETTE.length; c++) {
            java.util.List<float[]> cells = new java.util.ArrayList<>();
            for (int row = 0; row < 16; row++)
                for (int col = 0; col < 16; col++)
                    if (art[row].charAt(col) == 'a' + c) {
                        float left = (side > 0 ? 15 - col : col) - 8;
                        cells.add(new float[]{left * px, (row - 8) * px});
                    }
            if (cells.isEmpty()) continue;
            float[] xyz = new float[cells.size() * 12];
            float[] uv = new float[cells.size() * 8];
            int[] index = new int[cells.size() * 6];
            java.util.Arrays.fill(uv, 0.5f);
            for (int i = 0; i < cells.size(); i++) {
                float x0 = cells.get(i)[0], y0 = cells.get(i)[1];
                float[] quad = {x0, y0, 0, x0 + px, y0, 0, x0, y0 + px, 0, x0 + px, y0 + px, 0};
                System.arraycopy(quad, 0, xyz, i * 12, 12);
                int v = i * 4;
                int[] tri = {v, v + 1, v + 2, v + 2, v + 1, v + 3};
                System.arraycopy(tri, 0, index, i * 6, 6);
            }
            Object rgb = color.getConstructor(int.class, int.class, int.class)
                    .newInstance(PALETTE[c][0], PALETTE[c][1], PALETTE[c][2]);
            String key = "portal_c" + c;
            if (!(Boolean) manager.getMethod("containsTexture", String.class).invoke(textures, key))
                manager.getMethod("addTexture", String.class, texture).invoke(textures, key,
                        texture.getConstructor(int.class, int.class, color).newInstance(16, 16, rgb));
            int tex = (Integer) manager.getMethod("getTextureID", String.class).invoke(textures, key);
            Object o = object3d.getConstructor(float[].class, float[].class, int[].class, int.class)
                    .newInstance(xyz, uv, index, tex);
            object3d.getMethod("setCulling", boolean.class).invoke(o, false);
            object3d.getMethod("setAdditionalColor", color).invoke(o, rgb);
            object3d.getMethod("build").invoke(o);
            world.getClass().getMethod("addObject", object3d).invoke(world, o);
            places.put(o, new float[3]);
            parts.add(o);
        }
        return parts.toArray();
    }

    private void stopAim(Object player) throws Exception {
        aiming = false;
        set(player, "queratiraralgo", false);
        Class<?>[] bool = {boolean.class};
        Object line = get(player, "line");
        if (line != null) call(line, "setVisible", bool, false);
        Object[] ends = (Object[]) get(player, "finalline");
        if (ends != null) for (Object l : ends) if (l != null) call(l, "setVisible", bool, false);
    }

    private static float front(Object world, float z, float half) throws Exception {
        Object camera = world.getClass().getMethod("getCamera").invoke(world);
        Object at = camera.getClass().getMethod("getPosition").invoke(camera);
        return z + Math.signum((Float) get(at, "z") - z) * half * 0.9f;
    }

    private static Object worldOf(Object r, Object object) throws Exception {
        Class<?> world = Class.forName("com.threed.jpct.World");
        Class<?> object3d = Class.forName("com.threed.jpct.Object3D");
        for (Field f : r.getClass().getDeclaredFields()) {
            if (f.getType() != world) continue;
            f.setAccessible(true);
            Object w = f.get(r);
            if (w != null && (Boolean) world.getMethod("containsObject", object3d).invoke(w, object)) return w;
        }
        return null;
    }

    private static void scaleTo(Object o, float scale) throws Exception {
        if (o != null) o.getClass().getMethod("setScale", float.class).invoke(o, scale);
    }

    private static void visible(Object o, boolean on) throws Exception {
        if (o != null) o.getClass().getMethod("setVisibility", boolean.class).invoke(o, on);
    }

    private static float half(Object player) throws Exception {
        Object pool = Class.forName(P + "itens.PoolObjs", false, player.getClass().getClassLoader())
                .getMethod("getInstance").invoke(null);
        return ((Number) get(pool, "tileswhp2")).floatValue();
    }

    private static int myId(Object player) throws Exception {
        try {
            Field f = Class.forName(P + "multiplayer.MultiPlayer", false, player.getClass().getClassLoader())
                    .getDeclaredField("MYID");
            f.setAccessible(true);
            return f.getInt(null);
        } catch (ClassNotFoundException ignored) {
            return 0;
        }
    }

    private static Map<?, ?> things() throws Exception {
        Field f = Class.forName(P + "mods.ModLoader").getDeclaredField("items");
        f.setAccessible(true);
        return (Map<?, ?>) f.get(null);
    }

    private static int modId(String key) throws Exception {
        for (Map.Entry<?, ?> e : things().entrySet()) {
            Object t = e.getValue();
            if ("portal".equals(get(t, "mod")) && key.equals(get(t, "key"))) return (Integer) e.getKey();
        }
        throw new IllegalStateException(key);
    }

    private static boolean isGun(int id) throws Exception {
        Object t = things().get(id);
        return t != null && "portal".equals(get(t, "mod")) && "portal_gun".equals(get(t, "key"));
    }

    private static Object renderer() throws Exception {
        return Class.forName(P + "utils.ClassContainer").getField("renderer").get(null);
    }

    private static void set(Object o, String name, Object value) throws Exception {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(o, value);
                return;
            } catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object get(Object o, String name) throws Exception {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object call(Object o, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = o.getClass().getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(o, args);
    }

    private static void report(String msg) {
        try {
            call(renderer(), "showToast", new Class<?>[]{String.class}, msg);
        } catch (Throwable ignored) { }
    }
}
