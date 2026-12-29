package portal;

import java.lang.reflect.*;
import java.util.Map;

/** Portal qurol: personajdan barmoq bilan tortib qo'yib yuborilsa o'q kamondek uchadi va tekkan joyda portal ochiladi. */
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
    private int aimDir = 1, next;       // next: 0 = ko'k, 1 = sabzirang
    private long lastError;

    // uchayotgan o'q
    private Object shot, shotId;
    private int shotColor, still;
    private long shotStart;
    private final java.util.List<float[]> path = new java.util.ArrayList<>(); // {posx, posy, x, y}

    // portallar: {chiqishX, chiqishY (o'yin), x, y (3D)}
    private final float[][] portals = new float[2][];
    private final Object[][] looks = new Object[2][];
    private boolean locked;                       // portaldan uzoqlashmaguncha qayta ishlamaydi

    private Object mainWorld, modelWorld, shown;
    private final java.util.Map<String, Object[]> solids = new java.util.HashMap<>();
    private final java.util.Map<Object, float[]> places = new java.util.IdentityHashMap<>();
    private final java.util.Map<Object, Float> hidden = new java.util.IdentityHashMap<>();
    private final java.util.Map<Object, Object> removed = new java.util.IdentityHashMap<>();

    public void onPlayerTick(Object player, float dt) {
        try {
            Object r = renderer();
            if (r == null) return;
            if (!hello) { hello = true; report("Portal v21 ishga tushdi"); }

            for (Object thing : things().values())
                if ("portal".equals(get(thing, "mod")) && "portal_gun".equals(get(thing, "key"))) set(thing, "like", 680);

            Object gui = get(r, "gui1");
            boolean holding = isGun((Integer) call(gui, "getIdSelected", new Class<?>[0]));
                if (!holding && aiming) stopAim(player);
            boolean menu = false;
            for (String flag : new String[]{"exibindo_invent", "exibindo_invent_criativo", "exibindo_bau", "exibindo_forno",
                    "exibindo_shop", "exibindo_envil", "exibindo_copyer", "exibindoLivro", "exibindochat",
                    "menu_showing", "pause", "dialog_pause"})
                menu |= (Boolean) get(r, flag);
            gunHeld = holding && !menu;
            tickAt = System.currentTimeMillis();
            moveMobs(r, player);
            if (holding && !dumped && portals[0] != null && portals[1] != null) { dumped = true; copy(info(r, holding)); report("Ma'lumot nusxalandi: chatga Paste qiling"); }
            holdGun(r, player, holding);
            colorMark(r, player, holding);
            follow(player, r);
            teleport(player);
            if (energy < 0) loadEnergy();
            if (!holding) return;

            set(r, "picaretaOn", false);
            if (!aiming) set(player, "queratiraralgo", false);

            // pastga tugmasi: ikkala portalni o'chiradi
            boolean sit = ((Number) get(r, "setasVert")).intValue() == -1
                    && ((Number) get(r, "setasHoriz")).intValue() == 0;
            if (sit && !sitWas) clearPortals();
            sitWas = sit;

            midX = ((Number) get(r, "fbW")).floatValue() / 2;
            midY = ((Number) get(r, "fbH")).floatValue() / 2;
            hookTouch();
            float cx = ((Number) get(r, "fbW")).floatValue() / 2;
            float cy = ((Number) get(r, "fbH")).floatValue() / 2;
            float[] t = touch;   // {boshX, boshY, hozirX, hozirY, qo'yildi}
            if (t == null) { if (aiming) stopAim(player); return; }
            boolean released = t[4] > 0;
            if (released) touch = null;
            // faqat personajdan boshlangan va yetarlicha tortilgan harakat
            if (!gunHeld || Math.hypot(t[0] - cx, t[1] - cy) > cy * 0.25f || Math.hypot(t[2] - t[0], t[3] - t[1]) < cy * 0.08f
                    || shot != null || energy < 1) {
                if (released && energy < 1) report("Energiya tugadi");
                if (aiming) stopAim(player);
                return;
            }
            aiming = true;
            int ammo = modId(AMMO[next]);
            set(player, "temfelcha", true);
            set(player, "id_flecha", ammo);
            call(player, "querAtirarAlgo",
                    new Class<?>[]{int.class, boolean.class, float.class, float.class, float.class, float.class},
                    ammo, false, t[0], t[1], t[2], t[3]);
            // kamondagi kabi: tortib turilganda o'yinning sariq chizig'i ko'rinib turadi
            set(player, "queratiraralgo", !released);
            if (!released) showLine(player);
            aimDir = ((Number) get(player, "lastdir_atirar_algo")).intValue() > 0 ? 1 : -1;
            if (released) { fire(player, ammo); useEnergy(r); }
        } catch (Throwable e) {
            if (System.currentTimeMillis() - lastError > 4000) {
                lastError = System.currentTimeMillis();
                report("Portal xato: " + (e.getCause() != null ? e.getCause() : e));
            }
        }
    }

    private static volatile float[] touch;
    private static int finger = -1;
    private static boolean hooked;
    private static boolean swallow;
    private static volatile boolean gunHeld;
    private static volatile float midX, midY;
    private static volatile long tickAt;

    /** Barmoq harakatini o'yin oynasidan kuzatadi (o'yinga ham o'zgarishsiz yetib boradi). */
    private static void hookTouch() throws Exception {
        if (hooked) return;
        hooked = true;
        Class<?> threadClass = Class.forName("android.app.ActivityThread");
        Object thread = threadClass.getMethod("currentActivityThread").invoke(null);
        Field list = threadClass.getDeclaredField("mActivities");
        list.setAccessible(true);
        for (Object record : ((Map<?, ?>) list.get(thread)).values()) {
            final Object activity = get(record, "activity");
            Runnable job = () -> {
                try {
                    wrap(activity);
                    report("Tortish ulandi");
                } catch (Exception e) {
                    report("Tortish ulanmadi: " + e);
                }
            };
            Class.forName("android.app.Activity").getMethod("runOnUiThread", Runnable.class).invoke(activity, job);
        }
    }

    private static void wrap(Object activity) throws Exception {
        Object window = Class.forName("android.app.Activity").getMethod("getWindow").invoke(activity);
        Class<?> windowClass = Class.forName("android.view.Window");
        Class<?> callback = Class.forName("android.view.Window$Callback");
        final Object original = windowClass.getMethod("getCallback").invoke(window);
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getName().equals("dispatchTouchEvent")) {
                try {
                    track(args[0]);
                    if (swallowed(args[0])) return true;
                } catch (Exception ignored) { }
            }
            try {
                return method.invoke(original, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        };
        Object wrapped = Proxy.newProxyInstance(callback.getClassLoader(), new Class<?>[]{callback}, handler);
        windowClass.getMethod("setCallback", callback).invoke(window, wrapped);
    }

    private static boolean swallowed(Object event) throws Exception {
        Class<?> c = Class.forName("android.view.MotionEvent");
        int action = (Integer) c.getMethod("getActionMasked").invoke(event);
        if (action == 0) {
            float x = (Float) c.getMethod("getX").invoke(event), y = (Float) c.getMethod("getY").invoke(event);
            swallow = gunHeld && System.currentTimeMillis() - tickAt < 300 && Math.hypot(x - midX, y - midY) <= midY * 0.25f;
        }
        boolean result = swallow;
        if (action == 1 || action == 3) swallow = false;
        return result;
    }

    private static void track(Object event) throws Exception {
        Class<?> c = Class.forName("android.view.MotionEvent");
        int action = (Integer) c.getMethod("getActionMasked").invoke(event);
        int index = (Integer) c.getMethod("getActionIndex").invoke(event);
        Method id = c.getMethod("getPointerId", int.class);
        Method getX = c.getMethod("getX", int.class), getY = c.getMethod("getY", int.class);
        if (action == 0 || action == 5) {                       // barmoq tegdi
            float x = (Float) getX.invoke(event, index), y = (Float) getY.invoke(event, index);
            float[] old = touch;
            if (old == null || old[4] > 0 || action == 5) {
                finger = (Integer) id.invoke(event, index);
                touch = new float[]{x, y, x, y, 0};
            }
            return;
        }
        float[] t = touch;
        if (t == null || t[4] > 0) return;
        int at = (Integer) c.getMethod("findPointerIndex", int.class).invoke(event, finger);
        if (at < 0 || action == 3) { touch = null; return; }
        float x = (Float) getX.invoke(event, at), y = (Float) getY.invoke(event, at);
        boolean up = action == 1 || (action == 6 && index == at);
        touch = new float[]{t[0], t[1], x, y, up ? 1 : 0};
        if (up && Math.hypot(x - t[0], y - t[1]) < 20) touch = null;
    }

    private Object launch(Object player, int ammo) throws Exception {
        Class<?> pool = Class.forName(P + "itens.PoolObjs", false, player.getClass().getClassLoader());
        Object objs = pool.getMethod("getInstance").invoke(null);
        for (Method m : pool.getDeclaredMethods()) {
            if (!m.getName().equals("startAlgo") || m.getParameterTypes().length != 12) continue;
            m.setAccessible(true);
            Object s = m.invoke(objs, ammo, false,
                    get(player, "start_arremessox"), get(player, "start_arremessoy"),
                    aimDir, get(player, "forca_arremessox"), get(player, "forca_arremessoy"),
                    false, false, 0, myId(player), -1);
            if (s != null) visible(get(s, "obj"), true);
            return s;
        }
        throw new NoSuchMethodException("startAlgo");
    }

    private void fire(Object player, int ammo) throws Exception {
        Object s = launch(player, ammo);
        stopAim(player);
        if (s == null) return;
        shot = s;
        shotId = get(s, "id");
        shotColor = next;
        next = 1 - next;
        shotStart = System.currentTimeMillis();
        still = 0;
        path.clear();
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
        float x = end[2] - Math.signum(end[2] - back[2]) * half(player) * 0.8f;
        // chiqish nuqtasi portaldan yarim blok nari, devordan tashqarida
        float exit = x - Math.signum(end[2] - back[2]) * half(player);
        portals[shotColor] = new float[]{exit, y, x, y};
        showPortal(r, player, shotColor);
        locked = true;
    }

    private float[] forced;
    private int frames;

    private long pauseUntil;

    private void teleport(Object player) throws Exception {
        Object pos = get(player, "posJPCT");
        float x = (Float) get(pos, "x"), y = (Float) get(pos, "y");
        if (forced != null) {   // o'yin ko'chirib bo'lishini kutamiz
            float half = half(player);
            frames++;
            if (Math.abs(x - forced[0]) < half * 2f && Math.abs(y - forced[1]) < half * 3f) {
                forced = null;
                pauseUntil = System.currentTimeMillis() + 2000;
            } else if (frames == 60) {          // ikkinchi usul
                call(player, "setPos", new Class<?>[]{float.class, float.class}, forced[0], forced[1]);
            } else if (frames > 120) {
                forced = null;
                pauseUntil = System.currentTimeMillis() + 2000;
            }
            return;
        }
        if (portals[0] == null || portals[1] == null) return;
        float half = half(player);
        int in = -1;
        for (int i = 0; i < 2; i++)
            if (Math.abs(x - portals[i][2]) < half * 0.7f && Math.abs(y - portals[i][3]) < half * 1.4f) in = i;
        if (System.currentTimeMillis() < pauseUntil) return;
        if (in < 0) {
            boolean near = false;
            for (int i = 0; i < 2; i++)
                if (Math.abs(x - portals[i][2]) < half * 3f && Math.abs(y - portals[i][3]) < half * 3.5f) near = true;
            if (!near) locked = false;
            return;
        }
        if (locked) return;
        locked = true;
        pauseUntil = System.currentTimeMillis() + 2000;
        forced = portals[1 - in];
        frames = 0;
        // o'yinning o'z ko'chirish funksiyasi
        Class<?> vector = Class.forName("com.threed.jpct.SimpleVector");
        Object target = vector.getConstructor(float.class, float.class, float.class)
                .newInstance(forced[0], forced[1], (Float) get(pos, "z"));
        call(renderer(), "playerToPos", new Class<?>[]{vector}, target);
    }

    // energiya: 60 ta otish, tiklanmaydi; tugasa qurol yo'qoladi
    private static final int MAX = 60;
    private int energy = -1;                 // -1 = hali fayldan o'qilmagan

    private static java.io.File saveFile() throws Exception {
        Object app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
        java.io.File dir = (java.io.File) Class.forName("android.content.Context").getMethod("getFilesDir").invoke(app);
        return new java.io.File(dir, "portal_energy_v19.txt");
    }

    private void loadEnergy() throws Exception {
        energy = MAX;
        java.io.File file = saveFile();
        if (!file.exists()) return;
        try (java.util.Scanner in = new java.util.Scanner(file)) {
            if (in.hasNextInt()) energy = Math.max(1, Math.min(MAX, in.nextInt()));
        }
    }

    private void useEnergy(Object r) throws Exception {
        energy--;
        if (energy <= 0) {
            call(r, "subtract_item", new Class<?>[0]);   // o'yinning o'zi bitta buyumni oladi
            report("Portal gun tugadi");
            energy = MAX;                                 // keyingi qurol to'la bo'ladi
        }
        try (java.io.PrintWriter out = new java.io.PrintWriter(saveFile())) {
            out.print(energy);
        }
    }

    // ---- moblar ham portaldan o'tadi ----
    private final java.util.Map<Object, Long> mobWait = new java.util.WeakHashMap<>();

    private static java.util.List<Object> mobs(Object r) throws Exception {
        java.util.List<Object> found = new java.util.ArrayList<>();
        for (Field f : r.getClass().getDeclaredFields()) {
            if (!f.getType().getSimpleName().equals("ManageMobs")) continue;
            f.setAccessible(true);
            Object manager = f.get(r);
            if (manager == null) continue;
            for (Field g : manager.getClass().getDeclaredFields()) {
                g.setAccessible(true);
                collect(g.get(manager), found, 3);
            }
        }
        return found;
    }

    private static void collect(Object v, java.util.List<Object> found, int depth) {
        if (v == null || depth < 0) return;
        if (isMob(v)) { found.add(v); return; }
        if (v instanceof Map) v = ((Map<?, ?>) v).values();
        if (v instanceof Object[]) v = java.util.Arrays.asList((Object[]) v);
        if (v instanceof java.util.Collection) {
            for (Object item : (java.util.Collection<?>) v) collect(item, found, depth - 1);
        } else if (v.getClass().getSimpleName().startsWith("My")) {   // o'yinning o'z ro'yxatlari
            try {
                Method size = v.getClass().getMethod("size"), at = v.getClass().getMethod("get", int.class);
                int n = (Integer) size.invoke(v);
                for (int i = 0; i < n; i++) collect(at.invoke(v, i), found, depth - 1);
            } catch (Exception noList) {
                for (Field f : v.getClass().getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    try {
                        f.setAccessible(true);
                        collect(f.get(v), found, depth - 1);
                    } catch (Exception ignored) { }
                }
            }
        }
    }

    private static boolean isMob(Object o) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass())
            if (c.getSimpleName().equals("Mob")) return true;
        return false;
    }

    private static boolean hasField(Object o, String name) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass())
            for (Field f : c.getDeclaredFields())
                if (f.getName().equals(name)) return true;
        return false;
    }

    private void moveMobs(Object r, Object player) throws Exception {
        if (portals[0] == null || portals[1] == null) return;
        float half = half(player);
        long now = System.currentTimeMillis();
        for (Object mob : mobs(r)) {
            if (!hasField(mob, "posJPCT")) continue;
            Object pos = get(mob, "posJPCT");
            if (pos == null) continue;
            Long wait = mobWait.get(mob);
            if (wait != null && now < wait) continue;
            float x = (Float) get(pos, "x"), y = (Float) get(pos, "y");
            for (int i = 0; i < 2; i++) {
                if (Math.abs(x - portals[i][2]) >= half || Math.abs(y - portals[i][3]) >= half * 1.6f) continue;
                // portalga nisbatan balandlik saqlanadi
                float[] to = {portals[1 - i][0], portals[1 - i][3] + Math.min(0f, y - portals[i][3])};
                java.util.List<Object> models = new java.util.ArrayList<>();
                models(mob, models, 1);
                java.util.List<float[]> before = new java.util.ArrayList<>();
                for (Object o : models) before.add(center(o));
                boolean done = false;
                for (Class<?> c = mob.getClass(); c != null && !done; c = c.getSuperclass()) {
                    try {
                        Method m = c.getDeclaredMethod("setPos", float.class, float.class);
                        m.setAccessible(true);
                        m.invoke(mob, to[0], to[1]);
                        done = true;
                    } catch (NoSuchMethodException ignored) { }
                }
                Object moved = get(mob, "posJPCT");
                set(moved, "x", to[0]);
                set(moved, "y", to[1]);
                // o'yin siljitmagan qismlarni o'zimiz xuddi shu masofaga siljitamiz
                Class<?> object3d = Class.forName("com.threed.jpct.Object3D");
                for (int k = 0; k < models.size(); k++) {
                    float[] was = before.get(k), is = center(models.get(k));
                    object3d.getMethod("translate", float.class, float.class, float.class)
                            .invoke(models.get(k), was[0] + to[0] - x - is[0], was[1] + to[1] - y - is[1], 0f);
                }
                mobWait.put(mob, now + 3000);
                break;
            }
        }
    }

    private static float[] center(Object o) throws Exception {
        Object c = o.getClass().getMethod("getTransformedCenter").invoke(o);
        return new float[]{(Float) get(c, "x"), (Float) get(c, "y")};
    }

    /** Mobning 3D qismlari (o'zidagi va tana obyektidagi). */
    private static void models(Object owner, java.util.List<Object> found, int depth) throws Exception {
        Class<?> object3d = Class.forName("com.threed.jpct.Object3D");
        for (Class<?> c = owner.getClass(); c != null && c != Object.class; c = c.getSuperclass())
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                f.setAccessible(true);
                Object v = f.get(owner);
                if (v == null) continue;
                Object[] all = v instanceof Object[] ? (Object[]) v : new Object[]{v};
                for (Object item : all) {
                    if (item == null || isMob(item)) continue;
                    if (object3d.isInstance(item)) {
                        if (!found.contains(item)) found.add(item);
                    } else if (depth > 0 && item.getClass().getName().startsWith(P)) {
                        models(item, found, depth - 1);
                    }
                }
            }
    }

    // ---- bosh ustidagi dumaloqcha: keyingi portal rangi ----
    private final Object[][] marks = new Object[2][];

    private void colorMark(Object r, Object player, boolean on) throws Exception {
        for (int i = 0; i < 2; i++)
            if (marks[i] != null && (!on || i != next)) for (Object o : marks[i]) visible(o, false);
        if (!on) return;
        Object world = modelWorld != null ? modelWorld : get(r, "world");
        float half = half(player);
        if (marks[next] == null) {
            String[] art = new String[16];
            for (int row = 0; row < 16; row++) {
                StringBuilder line = new StringBuilder();
                for (int col = 0; col < 16; col++)
                    line.append(Math.hypot(col - 7.5, row - 7.5) <= 6 ? (char) ('d' + next) : '.');
                art[row] = line.toString();
            }
            marks[next] = shape(world, art, 1, half * 0.05f);
        }
        Object pos = get(player, "posJPCT");
        move(marks[next], (Float) get(pos, "x"), (Float) get(pos, "y") - half * 2f,
                front(world, (Float) get(pos, "z"), half * 1.8f));
    }

    // ---- bir martalik ma'lumot: buyum turlari va moblar ----
    private boolean dumped;

    private static String info(Object r, boolean holding) throws Exception {
        StringBuilder s = new StringBuilder();
        java.util.List<Object> list = mobs(r);
        s.append("== MOBS ").append(list.size()).append('\n');
        for (Field f : r.getClass().getDeclaredFields()) {
            if (!f.getType().getSimpleName().equals("ManageMobs")) continue;
            f.setAccessible(true);
            Object manager = f.get(r);
            if (manager == null) continue;
            for (Field g : manager.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(g.getModifiers()) || g.getType().isPrimitive()) continue;
                g.setAccessible(true);
                Object v = g.get(manager);
                s.append("manager ").append(g.getName()).append(": ");
                if (v == null) { s.append("null\n"); continue; }
                s.append(v.getClass().getName());
                if (v instanceof Object[]) {
                    Object first = null;
                    int n = 0;
                    for (Object item : (Object[]) v) if (item != null) { n++; first = item; }
                    s.append(" full=").append(n);
                    if (first != null) s.append(" item=").append(first.getClass().getName());
                } else if (v.getClass().getSimpleName().startsWith("My")) {
                    for (Field h : v.getClass().getDeclaredFields()) {
                        h.setAccessible(true);
                        s.append(" | ").append(h.getType().getSimpleName()).append(' ').append(h.getName())
                                .append('=').append(h.getType().isPrimitive() ? String.valueOf(h.get(v)) : "");
                    }
                    for (Method m : v.getClass().getDeclaredMethods()) {
                        s.append(" | ").append(m.getName()).append('(');
                        for (Class<?> t : m.getParameterTypes()) s.append(t.getSimpleName()).append(',');
                        s.append(')');
                    }
                }
                s.append('\n');
            }
        }
        if (!list.isEmpty())
            for (Class<?> c = list.get(0).getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                s.append("== ").append(c.getSimpleName()).append('\n');
                for (Field f : c.getDeclaredFields()) {
                    f.setAccessible(true);
                    if (f.getType().isPrimitive() || f.getType().getSimpleName().equals("SimpleVector"))
                        s.append(f.getName()).append('=').append(f.get(list.get(0))).append('\n');
                }
                for (Method m : c.getDeclaredMethods()) {
                    s.append(m.getName()).append('(');
                    for (Class<?> t : m.getParameterTypes()) s.append(t.getSimpleName()).append(',');
                    s.append(")\n");
                }
            }
        return s.toString();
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
                    line.append(d > 1f || d <= 0.45f ? '.' : (char) ('d' + color));
                }
                art[row] = line.toString();
            }
            looks[color] = shape(world, art, 1, half * 2.4f / 16f);
        }
        Object pos = get(player, "posJPCT");
        move(looks[color], portals[color][2], portals[color][3], front(world, (Float) get(pos, "z"), -half * 0.6f));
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
        // portallar faqat o'yin dunyosi almashganda o'chadi (qo'ldagi buyum almashganda emas)
        Object main = get(r, "world");
        if (main != mainWorld) {
            solids.clear(); places.clear(); shown = null; shot = null; forced = null;
            portals[0] = portals[1] = null;
            looks[0] = looks[1] = null;
            marks[0] = marks[1] = null;
            modelWorld = null;
            mainWorld = main;
        }
        if (modelWorld == null && on) {
            modelWorld = worldOf(r, handD);
            if (modelWorld == null) modelWorld = main;
        }
        Object world = modelWorld != null ? modelWorld : main;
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

    private static void showLine(Object player) throws Exception {
        Class<?>[] bool = {boolean.class};
        Object line = get(player, "line");
        if (line != null) call(line, "setVisible", bool, true);
        Object[] ends = (Object[]) get(player, "finalline");
        if (ends != null) for (Object l : ends) if (l != null) call(l, "setVisible", bool, true);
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
