package com.xauatcraft.minigame;

import io.papermc.paper.entity.LookAnchor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.util.Vector;

/** Direction of a configured player destination, independent of the setter's pitch and pose. */
public enum Arrival {
    SOUTH("南", 0, 0, 1), WEST("西", 90, -1, 0),
    NORTH("北", -180, 0, -1), EAST("东", -90, 1, 0);

    final String label;
    public final float yaw;
    private final int dx, dz;
    private static final Arrival[] CARDINALS = values();

    Arrival(String label, float yaw, int dx, int dz) {
        this.label = label;
        this.yaw = yaw;
        this.dx = dx;
        this.dz = dz;
    }

    public static Arrival nearest(float yaw) {
        if (!Float.isFinite(yaw)) throw new IllegalArgumentException("无效的水平朝向。");
        return CARDINALS[Math.floorMod(Math.round((yaw % 360f) / 90f), 4)];
    }

    public Location at(Location source) {
        Location point = source.clone();
        point.setYaw(yaw);
        point.setPitch(0);
        return point;
    }

    public static Location cardinal(Location source) {
        return source == null ? null : nearest(source.getYaw()).at(source);
    }

    public static void write(ConfigurationSection config, String path, Location source) {
        var direction = nearest(source.getYaw());
        var point = config.createSection(path);
        point.set("world", source.getWorld().getName());
        point.set("world-id", source.getWorld().getUID().toString());
        point.set("x", source.getX());
        point.set("y", source.getY());
        point.set("z", source.getZ());
        point.set("facing", direction.name());
    }

    public static Location read(ConfigurationSection config, String path) {
        Location old = config.getLocation(path);
        if (old != null) return old.isWorldLoaded() ? cardinal(old) : null;
        var point = config.getConfigurationSection(path);
        if (point == null) return null;
        var world = Bukkit.getWorld(point.getString("world", ""));
        if (world == null || !world.getUID().toString().equals(point.getString("world-id"))) return null;
        double x = point.getDouble("x", Double.NaN);
        double y = point.getDouble("y", Double.NaN);
        double z = point.getDouble("z", Double.NaN);
        if (!(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z))) return null;
        Arrival direction;
        try {
            direction = point.contains("facing") ? valueOf(point.getString("facing", ""))
                    : nearest((float) point.getDouble("yaw", Double.NaN));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        return new Location(world, x, y, z, direction.yaw, 0);
    }

    public static boolean upgrade(ConfigurationSection config, String path) {
        Location old = config.getLocation(path);
        if (old != null) {
            if (!old.isWorldLoaded()) return false;
            write(config, path, old);
            return true;
        }
        var point = config.getConfigurationSection(path);
        if (point == null || !point.isSet("yaw")) return false;
        float raw = (float) point.getDouble("yaw", Double.NaN);
        if (!Float.isFinite(raw)) return false;
        point.set("facing", nearest(raw).name());
        point.set("yaw", null);
        point.set("pitch", null);
        return true;
    }

    /** Once per successful arrival, never while the player is steering or moving away. */
    public static void align(Player player, Location destination) {
        if (player.isDead() || !player.isOnline() || player.isInsideVehicle()) return;
        Location here = player.getLocation();
        if (here.getWorld() != destination.getWorld() || here.distanceSquared(destination) > 0.0001) return;
        Arrival facing = nearest(destination.getYaw());
        player.setVelocity(new Vector());
        player.setFallDistance(0);
        if (player.isGliding()) player.setGliding(false);
        if (player.isSwimming()) player.setSwimming(false);
        if (player.isSprinting()) player.setSprinting(false);
        if (player.isSneaking()) player.setSneaking(false);
        if (player.getPose() != Pose.STANDING && !player.hasFixedPose()) player.setPose(Pose.STANDING, false);
        // The vanilla look-at packet updates the local player's head AND body, unlike a position packet.
        player.lookAt(here.getX() + 16 * facing.dx, here.getY(), here.getZ() + 16 * facing.dz, LookAnchor.FEET);
        // Trigonometry may yield e.g. 89.999985, one packed angle short of west.
        player.setRotation(facing.yaw, 0);
        player.setBodyYaw(facing.yaw);
    }
}
