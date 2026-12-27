package com.xauatcraft.minigame;

import org.bukkit.GameMode;
import org.bukkit.attribute.Attribute;
import java.util.function.BiPredicate;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class PlayerRecovery {
    /** Keep each plugin's existing on-disk names, health limits and return policy. */
    public enum Layout {
        RACE("recovery", "items", "mode", "flight", .01),
        CLASH("pending-players", "inventory", "gamemode", "allow-flight", 1.0);

        private final String folder, items, mode, flight;
        private final double minimumHealth;

        Layout(String folder, String items, String mode, String flight, double minimumHealth) {
            this.folder = folder;
            this.items = items;
            this.mode = mode;
            this.flight = flight;
            this.minimumHealth = minimumHealth;
        }
    }

    private final Layout layout;
    private final Logger logger;
    private final Path directory;
    private final Set<UUID> snapshots = new HashSet<>();

    public PlayerRecovery(Path data, Layout layout, Logger logger) throws IOException {
        this.layout = layout;
        this.logger = logger;
        directory = Files.createDirectories(data.resolve(layout.folder));
        try (var files = Files.newDirectoryStream(directory, "*.yml")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                try {
                    snapshots.add(UUID.fromString(name.substring(0, name.length() - 4)));
                } catch (IllegalArgumentException ignored) {
                    logger.warning("Ignoring an invalid recovery file name: " + name);
                }
            }
        }
    }

    private Path file(UUID id) {
        return directory.resolve(id + ".yml");
    }

    public boolean pending(Player player) {
        return snapshots.contains(player.getUniqueId());
    }

    /** Called after the inventory has been journaled. Experience and gear are mode-specific. */
    public static void prepareSurvival(Player player) {
        player.setGameMode(GameMode.SURVIVAL);
        player.setFlying(false);
        player.setAllowFlight(false);
        player.setGliding(false);
        player.setVelocity(new org.bukkit.util.Vector());
        player.setFallDistance(0);
        player.setFireTicks(0);
        player.setRemainingAir(player.getMaximumAir());
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        player.setHealth(player.getAttribute(Attribute.MAX_HEALTH).getValue());
        player.setAbsorptionAmount(0);
        player.setFoodLevel(20);
        player.setSaturation(5);
        player.setExhaustion(0);
    }

    public void save(Player player) throws IOException {
        Path path = file(player.getUniqueId());
        if (Files.exists(path)) throw new IOException("An existing player snapshot still needs to be restored");
        player.closeInventory();
        var data = new YamlConfiguration();
        data.set(layout.items, Arrays.stream(player.getInventory().getContents()).map(PlayerRecovery::encode).toList());
        data.set("slot", player.getInventory().getHeldItemSlot());
        data.set("cursor", encode(player.getItemOnCursor()));
        data.set(layout.mode, player.getGameMode().name());
        data.set("health", player.getHealth());
        data.set("absorption", player.getAbsorptionAmount());
        data.set("food", player.getFoodLevel());
        data.set("saturation", player.getSaturation());
        data.set("exhaustion", player.getExhaustion());
        data.set("exp", player.getExp());
        data.set("level", player.getLevel());
        data.set("total-exp", player.getTotalExperience());
        data.set("fire", player.getFireTicks());
        data.set("air", player.getRemainingAir());
        data.set(layout.flight, player.getAllowFlight());
        data.set("flying", player.isFlying());
        if (layout == Layout.RACE) {
            data.set("flight-speed", player.getFlySpeed());
            data.set("collidable", player.isCollidable());
            data.set("collidable-exceptions", player.getCollidableExemptions().stream().map(UUID::toString).toList());
            data.set("invisible", player.isInvisible());
            data.set("pickup", player.getCanPickupItems());
        }
        data.set("effects", new ArrayList<>(player.getActivePotionEffects()));
        if (layout == Layout.CLASH) {
            Location location = player.getLocation();
            data.set("return.world", location.getWorld().getName());
            data.set("return.x", location.getX());
            data.set("return.y", location.getY());
            data.set("return.z", location.getZ());
            data.set("return.yaw", location.getYaw());
            data.set("return.pitch", location.getPitch());
        }
        if (layout == Layout.RACE) AtomicFiles.write(path, data.saveToString());
        else AtomicFiles.writeNew(path, data);
        snapshots.add(player.getUniqueId());
    }

    public boolean restore(Player player) throws IOException {
        return restore(player, null);
    }

    public boolean restore(Player player, BiPredicate<Player, Location> teleport) throws IOException {
        Path path = file(player.getUniqueId());
        if (!Files.exists(path)) {
            snapshots.remove(player.getUniqueId());
            return true;
        }
        if (player.isDead()) {
            return false;
        }
        var data = AtomicFiles.read(path);
        ItemStack[] items;
        ItemStack cursor;
        GameMode mode;
        try {
            items = data.getStringList(layout.items).stream().map(PlayerRecovery::decode).toArray(ItemStack[]::new);
            cursor = decode(data.getString("cursor", ""));
            mode = GameMode.valueOf(data.getString(layout.mode, ""));
        } catch (RuntimeException error) {
            throw new IOException("Invalid snapshot for " + player.getUniqueId(), error);
        }
        if (items.length != player.getInventory().getContents().length || data.getInt("slot") < 0 || data.getInt("slot") > 8) {
            throw new IOException("Unexpected inventory shape for " + player.getUniqueId());
        }

        Location original = teleport == null ? null : returnLocation(player, data);
        player.closeInventory();
        player.setItemOnCursor(null);
        player.setGameMode(mode);
        if (player.getGameMode() != mode) {
            return false;
        }
        player.getInventory().setContents(items);
        player.getInventory().setHeldItemSlot(data.getInt("slot"));
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        for (Object effect : data.getList("effects", List.of())) {
            if (effect instanceof PotionEffect potion) {
                player.addPotionEffect(potion);
            }
        }
        double maxHealth = player.getAttribute(Attribute.MAX_HEALTH).getValue();
        player.setHealth(Math.clamp(data.getDouble("health", maxHealth), layout.minimumHealth, maxHealth));
        player.setAbsorptionAmount(data.getDouble("absorption"));
        player.setFoodLevel(data.getInt("food", 20));
        player.setSaturation((float) data.getDouble("saturation"));
        player.setExhaustion((float) data.getDouble("exhaustion"));
        player.setTotalExperience(data.getInt("total-exp"));
        player.setLevel(data.getInt("level"));
        player.setExp((float) data.getDouble("exp"));
        player.setFireTicks(data.getInt("fire"));
        player.setRemainingAir(data.getInt("air", player.getMaximumAir()));
        boolean flight = data.getBoolean(layout.flight);
        player.setAllowFlight(flight);
        player.setFlying(flight && data.getBoolean("flying"));
        // Pre-observer snapshots do not contain these keys.
        if (layout == Layout.RACE && data.contains("flight-speed")) {
            player.setFlySpeed((float) data.getDouble("flight-speed"));
            player.setCollidable(data.getBoolean("collidable"));
            player.getCollidableExemptions().clear();
            for (String id : data.getStringList("collidable-exceptions"))
                player.getCollidableExemptions().add(UUID.fromString(id));
            player.setInvisible(data.getBoolean("invisible"));
            player.setCanPickupItems(data.getBoolean("pickup"));
        }
        player.setFallDistance(0);
        if (teleport != null && !teleport.test(player, original)) {
            logger.warning("The return teleport was cancelled for " + player.getName());
        }
        player.setItemOnCursor(cursor);
        player.saveData();
        Files.delete(path);
        snapshots.remove(player.getUniqueId());
        return true;
    }

    public Location returnLocation(Player player) throws IOException {
        Path path = file(player.getUniqueId());
        return Files.exists(path) ? returnLocation(player, AtomicFiles.read(path)) : player.getWorld().getSpawnLocation();
    }

    private static Location returnLocation(Player player, YamlConfiguration state) {
        String name = state.getString("return.world");
        World world = name == null ? null : Bukkit.getWorld(name);
        if (world == null) {
            return player.getWorld().getSpawnLocation();
        }
        return new Location(world, state.getDouble("return.x"), state.getDouble("return.y"), state.getDouble("return.z"),
                (float) state.getDouble("return.yaw"), (float) state.getDouble("return.pitch"));
    }

    private static String encode(ItemStack item) {
        return item == null || item.isEmpty() ? "" : Base64.getEncoder().encodeToString(item.serializeAsBytes());
    }

    private static ItemStack decode(String raw) {
        return raw.isEmpty() ? null : ItemStack.deserializeBytes(Base64.getDecoder().decode(raw));
    }
}
