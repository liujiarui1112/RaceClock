package com.xauatcraft.raceclock;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

record Course(RaceMode mode, World world, Gate start, List<Gate> checks, Gate finish, Float startYaw) {
    static final String BOAT_START_YAW = RaceMode.BOAT.path() + ".start-yaw";
    record Point(String world, int x, int y, int z) {
        static Point at(Location location) {
            return new Point(location.getWorld().getName(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
        }

        static Point read(ConfigurationSection root, String path) {
            ConfigurationSection point = root.getConfigurationSection(path);
            if (point == null || point.getString("world") == null || !point.isInt("x") || !point.isInt("y") || !point.isInt("z")) {
                throw new IllegalArgumentException("缺少坐标 " + path + "。");
            }
            return new Point(point.getString("world"), point.getInt("x"), point.getInt("y"), point.getInt("z"));
        }

        void write(ConfigurationSection root, String path) {
            root.set(path + ".world", world);
            root.set(path + ".x", x);
            root.set(path + ".y", y);
            root.set(path + ".z", z);
        }

        Location center(World target) {
            return new Location(target, x + .5, y, z + .5);
        }
    }

    record Ring(double x,double y,double z,float yaw) {
        static final double RADIUS=10, INNER=RADIUS-1;
        double cross(double ax,double ay,double az,double bx,double by,double bz) {
            return crossPlane(x, y, z, yaw, false, ax, ay, az, bx, by, bz);
        }
    }

    record FinishFrame(String world, double x, double y, double z, float yaw) {
        static final double HALF = 2.5, BORDER = 1.0, OPEN = HALF - BORDER;

        static FinishFrame read(ConfigurationSection config) {
            String base = RaceMode.ELYTRA.path() + ".finish";
            var s = config.getConfigurationSection(base + ".frame");
            if (s == null) return null;
            for (String key : List.of("x", "y", "z", "yaw")) {
                if (!(s.get(key) instanceof Number n) || !Double.isFinite(n.doubleValue()))
                    throw new IllegalArgumentException("飞行终点中心或朝向无效，请重新设置。");
            }
            return new FinishFrame(Point.read(config, base + ".first").world, s.getDouble("x"),
                    s.getDouble("y"), s.getDouble("z"), (float) s.getDouble("yaw"));
        }

        Gate gate() {
            Point center = new Point(world, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
            return new Gate(center, center, null, List.of(), this);
        }

        double cross(double ax,double ay,double az,double bx,double by,double bz) {
            return crossPlane(x, y, z, yaw, true, ax, ay, az, bx, by, bz);
        }
    }

    // Intersect the swept segment with the displayed vertical plane. Coordinates
    // u and v are local to the aperture, so the outline never counts as a hit.
    private static double crossPlane(double x, double y, double z, float yaw, boolean square,
                                     double ax, double ay, double az, double bx, double by, double bz) {
        double angle = Math.toRadians(yaw), c = Math.cos(angle), s = Math.sin(angle);
        double a = (az-z)*c - (ax-x)*s, b = (bz-z)*c - (bx-x)*s;
        if (Math.abs(a) < 1e-8 || (a > 0 ? b > 1e-8 : b < -1e-8)) return Double.POSITIVE_INFINITY;
        double t = Math.min(1, a/(a-b));
        double u = (ax+(bx-ax)*t-x)*c + (az+(bz-az)*t-z)*s, v = ay+(by-ay)*t-y;
        boolean inside = square ? Math.max(Math.abs(u), Math.abs(v)) < FinishFrame.OPEN - 1e-9
                                : u*u+v*v < Ring.INNER*Ring.INNER;
        return inside ? t : Double.POSITIVE_INFINITY;
    }

    record Gate(Point low, Point high, Ring ring, List<Integer> arrows, FinishFrame frame) {
        Gate {
            arrows = List.copyOf(arrows);
        }
        Gate(Point low, Point high, Ring ring) { this(low, high, ring, List.of(), null); }
        Gate(Point low,Point high){this(low,high,null);}

        Gate withArrows(List<Integer> ids) {
            return new Gate(low, high, ring, ids, frame);
        }
        static Gate circular(String world,Ring ring){
            Point p=new Point(world,(int)Math.floor(ring.x),(int)Math.floor(ring.y),(int)Math.floor(ring.z));
            return new Gate(p,p,ring);
        }
        Location aim(World w) {
            if (frame != null) return new Location(w, frame.x, frame.y, frame.z);
            return ring == null ? low.center(w) : new Location(w, ring.x, ring.y, ring.z);
        }
        Gate flight(ConfigurationSection config,String path){
            // Legacy cuboids define the centre and the thinner horizontal axis.
            Ring value=config.contains(path+".yaw")
                ?new Ring(config.getDouble(path+".x"),config.getDouble(path+".y"),config.getDouble(path+".z"),(float)config.getDouble(path+".yaw"))
                :new Ring((low.x+high.x+1)*.5,(low.y+high.y+1)*.5,(low.z+high.z+1)*.5,high.x-low.x<high.z-low.z?90:0);
            return circular(low.world,value);
        }
        static Gate bounds(Point a, Point b) {
            if (!a.world.equals(b.world)) {
                throw new IllegalArgumentException("两个角点必须位于同一世界。");
            }
            return new Gate(new Point(a.world, Math.min(a.x, b.x), Math.min(a.y, b.y), Math.min(a.z, b.z)),
                    new Point(a.world, Math.max(a.x, b.x), Math.max(a.y, b.y), Math.max(a.z, b.z)));
        }

        static Gate read(ConfigurationSection config, String path, boolean plate) {
            Point first = Point.read(config, path + ".first");
            return bounds(first, plate ? first : Point.read(config, path + ".second"));
        }

        void write(ConfigurationSection config, String path) {
            low.write(config, path + ".first");
            high.write(config, path + ".second");
            if (frame != null) {
                config.set(path + ".frame.x", frame.x);
                config.set(path + ".frame.y", frame.y);
                config.set(path + ".frame.z", frame.z);
                config.set(path + ".frame.yaw", frame.yaw);
            } else if (path.equals(RaceMode.ELYTRA.path() + ".finish")) {
                config.set(path + ".frame", null);
            }
            if(ring!=null){
                config.set(path+".ring.x",ring.x);config.set(path+".ring.y",ring.y);
                config.set(path+".ring.z",ring.z);config.set(path+".ring.yaw",ring.yaw);
                config.set(path + ".arrows", arrows.isEmpty() ? null : arrows);
            }
        }

        boolean overlaps(Gate other) {
            return low.world.equals(other.low.world) && low.x <= other.high.x && high.x >= other.low.x
                    && low.y <= other.high.y && high.y >= other.low.y && low.z <= other.high.z && high.z >= other.low.z;
        }

        double enter(Location from, Location to) {
            return enter(from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ());
        }

        double enter(double x0, double y0, double z0, double x1, double y1, double z1) {
            if (frame != null) return frame.cross(x0,y0,z0,x1,y1,z1);
            if(ring!=null)return ring.cross(x0,y0,z0,x1,y1,z1);
            double[] times = {0, 1};
            return slab(x0, x1, low.x, Math.nextDown(high.x + 1.0), times)
                    && slab(y0, y1, low.y, Math.nextDown(high.y + 1.0), times)
                    && slab(z0, z1, low.z, Math.nextDown(high.z + 1.0), times) ? times[0] : Double.POSITIVE_INFINITY;
        }

        private static boolean slab(double from, double to, double min, double max, double[] times) {
            double delta = to - from;
            if (delta == 0) {
                return from >= min && from <= max;
            }
            double a = (min - from) / delta;
            double b = (max - from) / delta;
            times[0] = Math.max(times[0], Math.min(a, b));
            times[1] = Math.min(times[1], Math.max(a, b));
            return times[0] <= times[1];
        }

        boolean contains(Location location) {
            return location.getWorld().getName().equals(low.world) && enter(location, location) == 0;
        }

        String describe() {
            if (frame != null) return frame.world + " 5×5 终点框中心 (" + frame.x + ", " + frame.y + ", "
                    + frame.z + ") 水平朝向 " + frame.yaw + "°，穿过中间 3×3 区域完赛";
            if(ring!=null)return low.world+" 圆心 ("+ring.x+", "+ring.y+", "+ring.z+") 水平朝向 "+ring.yaw+"°";
            return low.world + " (" + low.x + ", " + low.y + ", " + low.z + ") 到 (" + high.x + ", " + high.y + ", " + high.z + ")";
        }
    }

    record Crossing(int gate, double fraction) {}

    static Course read(ConfigurationSection config, RaceMode mode) {
        String base = mode.path();
        boolean plate = mode == RaceMode.PARKOUR;
        Gate start = Gate.read(config, base + ".start", plate);
        World world = Bukkit.getWorld(start.low.world);
        if (world == null) {
            throw new IllegalArgumentException("起点世界尚未加载。");
        }
        var checks = readChecks(config, mode);
        FinishFrame frame = mode == RaceMode.ELYTRA ? FinishFrame.read(config) : null;
        Gate finish = frame == null ? Gate.read(config, base + ".finish", plate) : frame.gate();
        var gates = new ArrayList<Gate>();
        gates.add(start);
        gates.addAll(checks);
        gates.add(finish);
        for (int i = 0; i < gates.size(); i++) {
            Gate gate = gates.get(i);
            String label = i == 0 ? "起点" : i == gates.size() - 1 ? "终点" : "检查点 " + i;
            if (!gate.low.world.equals(world.getName()) || gate.low.y < world.getMinHeight() || gate.high.y >= world.getMaxHeight()
                    || gate.low.x < -29_999_984 || gate.low.z < -29_999_984 || gate.high.x > 29_999_984 || gate.high.z > 29_999_984) {
                throw new IllegalArgumentException(label + " 必须在起点世界的有效高度内。");
            }
            for (int j = 0; j < i; j++) {
                if (gate.overlaps(gates.get(j))) {
                    throw new IllegalArgumentException(label + " 与另一个赛道点重叠。");
                }
            }
            if (plate) {
                Material type = world.getBlockAt(gate.low.x, gate.low.y, gate.low.z).getType();
                if (i > 0 && i < gates.size() - 1 ? type != Material.LIGHT_WEIGHTED_PRESSURE_PLATE : !Tag.PRESSURE_PLATES.isTagged(type)) {
                    throw new IllegalArgumentException(label + " 板型错误。检查点使用轻质测重压力板（金质）。");
                }
            }
        }
        long width = (long) start.high.x - start.low.x + 1;
        long depth = (long) start.high.z - start.low.z + 1;
        long height = (long) start.high.y - start.low.y + 1;
        if (width > 65_536 || depth > 65_536 || width * depth * height > 65_536) {
            throw new IllegalArgumentException("起点出生区域过大，请缩小到 65536 格以内。");
        }
        return new Course(mode, world, start, List.copyOf(checks), finish, mode == RaceMode.BOAT ? boatStartYaw(config) : null);
    }

    static Float boatStartYaw(ConfigurationSection config) {
        Object raw = config.get(BOAT_START_YAW);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number) || !Float.isFinite(number.floatValue())) {
            throw new IllegalArgumentException("冰船起点朝向必须是有效的角度。请用 facing 重新设置。");
        }
        return Location.normalizeYaw(number.floatValue());
    }

    static ArrayList<Gate> readChecks(ConfigurationSection config, RaceMode mode) {
        var checks = new ArrayList<Gate>();
        String path = mode.path() + ".checkpoints";
        ConfigurationSection section = config.getConfigurationSection(path);
        if (section != null) {
            for (int i = 1; i <= section.getKeys(false).size(); i++) {
                Gate gate=Gate.read(config,path+"."+i,mode==RaceMode.PARKOUR);
                if (mode == RaceMode.ELYTRA) {
                    String point = path + "." + i;
                    gate = gate.flight(config, point + ".ring")
                            .withArrows(config.getIntegerList(point + ".arrows"));
                }
                checks.add(gate);
            }
        }
        return checks;
    }

    List<Crossing> crossings(Location from, Location to, int next) {
        var hits = new ArrayList<Crossing>();
        for (int i = next; i <= checks.size(); i++) {
            Gate gate = i == checks.size() ? finish : checks.get(i);
            double fraction = gate.enter(from, to);
            if (Double.isFinite(fraction)) {
                hits.add(new Crossing(i, fraction));
            }
        }
        hits.sort(Comparator.comparingDouble(Crossing::fraction));
        return hits;
    }

    List<Location> spawns(int count, List<Location> occupied) {
        var choices = new ArrayList<Location>();
        for (int x = start.low.x; x <= start.high.x; x++) {
            for (int z = start.low.z; z <= start.high.z; z++) {
                for (int y = start.low.y; y <= start.high.y; y++) {
                    Location location = new Location(world, x + .5, y, z + .5);
                    if (safe(location, mode == RaceMode.BOAT) && apart(location, occupied)) {
                        choices.add(location);
                    }
                }
            }
        }
        if (choices.size() < count) {
            return List.of();
        }
        for (int attempt = 0; attempt < 32; attempt++) {
            Collections.shuffle(choices, ThreadLocalRandom.current());
            var assigned = new ArrayList<Location>();
            for (Location location : choices) {
                if (apart(location, assigned)) {
                    assigned.add(location);
                    if (assigned.size() == count) {
                        Location aim = (checks.isEmpty() ? finish : checks.getFirst()).aim(world);
                        for (Location spawn : assigned) {
                            if (startYaw != null) {
                                spawn.setYaw(startYaw);
                                continue;
                            }
                            var facing = aim.toVector().subtract(spawn.toVector());
                            facing.setY(0);
                            if (facing.lengthSquared() > 0) {
                                spawn.setDirection(facing);
                            }
                        }
                        return assigned;
                    }
                }
            }
        }
        return List.of();
    }

    Location parkourArrival() {
        Location plate = start.low.center(world);
        if (!safe(plate, false) || !Tag.PRESSURE_PLATES.isTagged(plate.getBlock().getType())
                || !plate.clone().subtract(0, 1, 0).getBlock().getType().isSolid()) return null;
        var aim = (checks.isEmpty() ? finish : checks.getFirst()).aim(world);
        var dir = aim.toVector().subtract(plate.toVector()).setY(0);
        return dir.lengthSquared() == 0 ? plate : plate.setDirection(dir);
    }

    static boolean safe(Location location, boolean boat) {
        World world = location.getWorld();
        int y = location.getBlockY();
        if (y <= world.getMinHeight() || y + 1 >= world.getMaxHeight() || !world.getWorldBorder().isInside(location)) {
            return false;
        }
        if (!clear(location.getBlock()) || !clear(location.clone().add(0, 1, 0).getBlock())) {
            return false;
        }
        if (boat) {
            Block below = location.clone().subtract(0, .05, 0).getBlock();
            if (!below.getType().isSolid() && !below.isLiquid() && !location.getBlock().isLiquid()) {
                return false;
            }
            for (double dx : new double[]{-.7, .7}) {
                for (double dz : new double[]{-.7, .7}) {
                    if (!clear(location.clone().add(dx, 0, dz).getBlock())) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean clear(Block block) {
        return block.isPassable() && block.getType() != Material.LAVA && block.getType() != Material.FIRE;
    }

    private static boolean apart(Location point, List<Location> positions) {
        for (Location other : positions) {
            if (point.getWorld().equals(other.getWorld())) {
                double dx = point.getX() - other.getX();
                double dz = point.getZ() - other.getZ();
                if (dx * dx + dz * dz <= 4) {
                    return false;
                }
            }
        }
        return true;
    }
}
