package com.xauatcraft.raceclock;

import org.bukkit.GameMode;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.InvalidConfigurationException;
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

final class PlayerRecovery {
    private final Path directory;
    private final Set<UUID> snapshots = new HashSet<>();

    PlayerRecovery(Path data) throws IOException {
        directory = Files.createDirectories(data.resolve("recovery"));
        try (var files = Files.newDirectoryStream(directory, "*.yml")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                try {
                    snapshots.add(UUID.fromString(name.substring(0, name.length() - 4)));
                } catch (IllegalArgumentException ignored) {
                    // Non-player files are left in place.
                }
            }
        }
    }

    private Path file(UUID id) {
        return directory.resolve(id + ".yml");
    }

    boolean pending(Player player) {
        return snapshots.contains(player.getUniqueId());
    }

    void save(Player player) throws IOException {
        Path path = file(player.getUniqueId());
        if (Files.exists(path)) {
            throw new IOException("An existing player snapshot still needs to be restored");
        }
        player.closeInventory();
        var data = new YamlConfiguration();
        data.set("items", Arrays.stream(player.getInventory().getContents()).map(PlayerRecovery::encode).toList());
        data.set("slot", player.getInventory().getHeldItemSlot());
        data.set("cursor", encode(player.getItemOnCursor()));
        data.set("mode", player.getGameMode().name());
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
        data.set("flight", player.getAllowFlight());
        data.set("flying", player.isFlying());
        data.set("effects", new ArrayList<>(player.getActivePotionEffects()));
        AtomicFiles.write(path, data.saveToString());
        snapshots.add(player.getUniqueId());
    }

    boolean restore(Player player) throws IOException {
        Path path = file(player.getUniqueId());
        if (!Files.exists(path)) {
            snapshots.remove(player.getUniqueId());
            return true;
        }
        if (player.isDead()) {
            return false;
        }
        var data = new YamlConfiguration();
        ItemStack[] items;
        ItemStack cursor;
        GameMode mode;
        try {
            data.loadFromString(Files.readString(path));
            items = data.getStringList("items").stream().map(PlayerRecovery::decode).toArray(ItemStack[]::new);
            cursor = decode(data.getString("cursor", ""));
            mode = GameMode.valueOf(data.getString("mode", ""));
        } catch (InvalidConfigurationException | RuntimeException error) {
            throw new IOException("Invalid snapshot for " + player.getUniqueId(), error);
        }
        if (items.length != player.getInventory().getContents().length || data.getInt("slot") < 0 || data.getInt("slot") > 8) {
            throw new IOException("Unexpected inventory shape for " + player.getUniqueId());
        }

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
        player.setHealth(Math.clamp(data.getDouble("health", maxHealth), .01, maxHealth));
        player.setAbsorptionAmount(data.getDouble("absorption"));
        player.setFoodLevel(data.getInt("food", 20));
        player.setSaturation((float) data.getDouble("saturation"));
        player.setExhaustion((float) data.getDouble("exhaustion"));
        player.setTotalExperience(data.getInt("total-exp"));
        player.setLevel(data.getInt("level"));
        player.setExp((float) data.getDouble("exp"));
        player.setFireTicks(data.getInt("fire"));
        player.setRemainingAir(data.getInt("air", player.getMaximumAir()));
        boolean flight = data.getBoolean("flight");
        player.setAllowFlight(flight);
        player.setFlying(flight && data.getBoolean("flying"));
        player.setFallDistance(0);
        player.setItemOnCursor(cursor);
        player.saveData();
        Files.delete(path);
        snapshots.remove(player.getUniqueId());
        return true;
    }

    private static String encode(ItemStack item) {
        return item == null || item.getType().isAir() ? "" : Base64.getEncoder().encodeToString(item.serializeAsBytes());
    }

    private static ItemStack decode(String raw) {
        return raw.isEmpty() ? null : ItemStack.deserializeBytes(Base64.getDecoder().decode(raw));
    }
}
