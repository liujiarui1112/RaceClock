package com.xauatcraft.raceclock;

import com.google.common.collect.ImmutableList;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Fireworks;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

final class RaceAssets {
    record BoatKind(EntityType entity, Material item) {}

    static final List<BoatKind> BOATS = Arrays.stream(EntityType.values())
            .filter(type -> type.isSpawnable() && type.name().endsWith("_BOAT") && !type.name().endsWith("_CHEST_BOAT"))
            .filter(type -> type.getEntityClass() != null && Boat.class.isAssignableFrom(type.getEntityClass()))
            .map(type -> new BoatKind(type, Material.getMaterial(type.name())))
            .filter(kind -> kind.item != null && kind.item.isItem()).toList();

    private final JavaPlugin plugin;
    private final NamespacedKey assetKey;
    private final NamespacedKey ownerKey;
    private final NamespacedKey runKey;

    RaceAssets(JavaPlugin plugin) {
        this.plugin = plugin;
        assetKey = new NamespacedKey(plugin, "asset");
        ownerKey = new NamespacedKey(plugin, "owner");
        runKey = new NamespacedKey(plugin, "session");
    }

    void kit(Player player, RaceMode mode, UUID token) {
        player.setGameMode(org.bukkit.GameMode.SURVIVAL);
        player.setFlying(false);
        player.setAllowFlight(false);
        player.setGliding(false);
        player.setVelocity(new Vector());
        player.setFallDistance(0);
        player.setFireTicks(0);
        player.setRemainingAir(player.getMaximumAir());
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        player.setHealth(player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
        player.setAbsorptionAmount(0);
        player.setFoodLevel(20);
        player.setSaturation(5);
        player.setExhaustion(0);
        player.setItemOnCursor(null);
        var inventory = player.getInventory();
        inventory.clear();
        inventory.setArmorContents(new ItemStack[4]);
        inventory.setItemInOffHand(null);
        inventory.setHeldItemSlot(0);
        if (mode == RaceMode.ELYTRA) {
            ItemStack wings = item(Material.ELYTRA, 1, token);
            wings.editMeta(meta -> meta.setUnbreakable(true));
            inventory.setChestplate(wings);
            ItemStack rockets = item(Material.FIREWORK_ROCKET, 64, token);
            rockets.setData(DataComponentTypes.FIREWORKS, Fireworks.fireworks(List.of(), 1));
            ItemStack[] storage = inventory.getStorageContents();
            Arrays.setAll(storage, slot -> rockets.clone());
            inventory.setStorageContents(storage);
        } else if (mode == RaceMode.PARKOUR || mode == RaceMode.WATER) {
            ItemStack guide = item(Material.ENCHANTED_BOOK, 1, token);
            guide.editMeta(meta -> meta.displayName(Component.text(mode == RaceMode.WATER ? "重试本关" : "返回上一存档点")));
            inventory.setItem(0, guide);
        }
    }

    BoatKind chooseBoat() {
        return BOATS.get(ThreadLocalRandom.current().nextInt(BOATS.size()));
    }

    Boat spawnBoat(Location point, BoatKind kind, UUID owner, UUID token) {
        return point.getWorld().spawn(point, kind.entity.getEntityClass().asSubclass(Boat.class), entity -> {
            entity.setPersistent(false);
            tag(entity, "boat", owner, token);
        });
    }

    Interaction lockBoatSteering(Boat boat, Player player, UUID token) {
        var lock = boat.getWorld().spawn(boat.getLocation(), Interaction.class, entity -> {
            entity.setInteractionWidth(0);
            entity.setInteractionHeight(0);
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setPersistent(false);
            tag(entity, "boat_start_lock", player.getUniqueId(), token);
        });
        try {
            if (!boat.addPassenger(lock) || !boat.getPassengers().equals(List.of(player, lock))) {
                throw new IllegalStateException("Could not reserve the starter seat");
            }
            // Vanilla clients steer only from the first seat. Bukkit boards players first and has no reorder API.
            var entityType = Class.forName("net.minecraft.world.entity.Entity");
            var passengers = entityType.getDeclaredField("passengers");
            passengers.setAccessible(true);
            Object handle = boat.getClass().getMethod("getHandle").invoke(boat);
            ImmutableList<?> seated = (ImmutableList<?>) passengers.get(handle);
            passengers.set(handle, seated.reverse());
            return lock;
        } catch (ReflectiveOperationException | RuntimeException error) {
            lock.remove();
            throw new IllegalStateException("Could not lock race boat controls on this Paper build", error);
        }
    }

    BlockDisplay marker(Location point, Player owner, UUID token) {
        BlockDisplay marker = point.getWorld().spawn(point, BlockDisplay.class, entity -> {
            entity.setVisibleByDefault(false);
            entity.setPersistent(false);
            entity.setBlock(point.getBlock().getBlockData());
            entity.setGlowColorOverride(Color.YELLOW);
            entity.setGlowing(true);
            entity.setViewRange(2);
            tag(entity, "marker", owner.getUniqueId(), token);
        });
        owner.showEntity(plugin, marker);
        return marker;
    }

    void giveBoat(Player player, BoatKind type, UUID token) {
        var inventory = player.getInventory();
        if (!usable(inventory.getItemInOffHand(), type.item, token)
                && Arrays.stream(inventory.getStorageContents()).noneMatch(item -> usable(item, type.item, token))) {
            inventory.addItem(item(type.item, 1, token));
        }
    }

    private ItemStack item(Material material, int amount, UUID token) {
        var item = new ItemStack(material, amount);
        item.editMeta(meta -> meta.getPersistentDataContainer().set(runKey, PersistentDataType.STRING, token.toString()));
        return item;
    }

    boolean usable(ItemStack item, Material material, UUID token) {
        return item != null && item.getType() == material
                && token.toString().equals(item.getPersistentDataContainer().get(runKey, PersistentDataType.STRING));
    }

    private void tag(Entity entity, String type, UUID owner, UUID token) {
        var data = entity.getPersistentDataContainer();
        data.set(assetKey, PersistentDataType.STRING, type);
        data.set(ownerKey, PersistentDataType.STRING, owner.toString());
        data.set(runKey, PersistentDataType.STRING, token.toString());
    }

    boolean tagged(Entity entity) {
        return entity.getPersistentDataContainer().has(assetKey, PersistentDataType.STRING);
    }

    boolean owns(Entity entity, UUID player, UUID token) {
        var data = entity.getPersistentDataContainer();
        return player.toString().equals(data.get(ownerKey, PersistentDataType.STRING))
                && token.toString().equals(data.get(runKey, PersistentDataType.STRING));
    }
}
