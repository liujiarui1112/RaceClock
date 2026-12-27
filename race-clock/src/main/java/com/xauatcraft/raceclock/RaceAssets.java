package com.xauatcraft.raceclock;

import com.xauatcraft.minigame.PlayerRecovery;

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
        PlayerRecovery.prepareSurvival(player);
        player.setItemOnCursor(null);
        var inventory = player.getInventory();
        inventory.clear();
        inventory.setArmorContents(new ItemStack[4]);
        inventory.setItemInOffHand(null);
        inventory.setHeldItemSlot(0);
        if (mode == RaceMode.ELYTRA) {
            ItemStack wings = item(Material.ELYTRA, 1, token);
            wings.editMeta(meta -> {
                meta.setUnbreakable(true);
                meta.addEnchant(org.bukkit.enchantments.Enchantment.FEATHER_FALLING,5,true);
                String pink="<gradient:#ff77ff:#ffb3ff:#cc00cc><bold>樱花鞘翅</bold></gradient>";
                Component line=wingText("<gradient:#ff0000:#00ff00:#0000ff:#ff00ff>-------------------------------</gradient>");
                meta.displayName(wingText(pink));
                meta.lore(List.of(line,wingText("<gold>仙建世界2027元旦跨年活动特供，尽情翱翔吧！"),line,
                    wingText("<dark_green>特殊功能："),
                    wingText("<dark_green>① <green>摔落保护 V · <dark_red><bold>无限耐久"),
                    wingText("<dark_green>② <green>滑翔时持续喷出<gradient:#ff77ff:#ffb3ff:#cc00cc><bold>樱花尾流"),
                    line,wingText("<dark_green>飞行大赛专用"),line));
            });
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

    private static Component wingText(String text) {
        return net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().deserialize(text)
                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC,false);
    }

    void cherryTrail(Player player, UUID token) {
        if (!player.isGliding() || player.isDead() ||
                !usable(player.getInventory().getChestplate(), Material.ELYTRA, token)) return;
        var pos=player.getLocation();
        double yaw=Math.toRadians(pos.getYaw());
        double x=Math.cos(yaw), z=Math.sin(yaw);
        // Local wing offsets from the 2024 enhanced plume. No propulsion.
        pos.subtract(pos.getDirection().multiply(.65)).add(0,.3,0);
        for(int side=-2;side<=2;side++){
            if(side==0)continue;
            player.getWorld().spawnParticle(org.bukkit.Particle.CHERRY_LEAVES,
                    pos.getX()+side*x,pos.getY(),pos.getZ()+side*z,5,.1,.1,.1,2.0);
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
