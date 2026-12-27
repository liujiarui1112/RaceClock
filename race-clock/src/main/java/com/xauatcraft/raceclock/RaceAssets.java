package com.xauatcraft.raceclock;

import com.xauatcraft.minigame.PlayerRecovery;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Fireworks;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Boat;
import org.bukkit.entity.ChestBoat;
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
            .filter(EntityType::isSpawnable)
            .filter(type -> type.getEntityClass() != null && Boat.class.isAssignableFrom(type.getEntityClass())
                    && !ChestBoat.class.isAssignableFrom(type.getEntityClass()))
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
            ItemStack rockets = item(Material.FIREWORK_ROCKET, 50, token);
            rockets.setData(DataComponentTypes.FIREWORKS, Fireworks.fireworks(List.of(), 1));
            inventory.setItem(0, rockets);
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

    private static final double TRAIL_SPACING = 0.4;
    private static final int PETALS_PER_POINT = 8;

    /** Return the unshifted position for the next race tick, or reset when not gliding. */
    Location cherryTrail(Player player, UUID token, Location previous) {
        if (!player.isGliding() || player.isDead()
                || !usable(player.getInventory().getChestplate(), Material.ELYTRA, token)) return null;

        Location current = player.getLocation();
        double yaw = Math.toRadians(current.getYaw());
        double rightX = Math.cos(yaw), rightZ = Math.sin(yaw);
        // Movement events may run several times per tick. Sample once, independently of gate detection.
        var motion = previous != null && previous.getWorld() == current.getWorld()
                ? current.toVector().subtract(previous.toVector()) : new org.bukkit.util.Vector();
        if (motion.lengthSquared() > 4.0) motion.normalize().multiply(2);
        double sx = .065 + .34 * Math.abs(motion.getX());
        double sy = .085 + .32 * Math.abs(motion.getY());
        double sz = .065 + .34 * Math.abs(motion.getZ());
        var origin = current.clone().subtract(current.getDirection().multiply(.65))
                .add(0, .3, 0).subtract(motion.multiply(1.25));
        for (int side = -2; side <= 2; side++) {
            double offset = side * TRAIL_SPACING;
            current.getWorld().spawnParticle(org.bukkit.Particle.CHERRY_LEAVES,
                    origin.getX() + offset * rightX, origin.getY(), origin.getZ() + offset * rightZ,
                    PETALS_PER_POINT, sx, sy, sz, 2.0);
        }
        return current;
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
        // The rider sits on a non-steering passenger. The client never occupies a
        // boat seat before the start, even if entity tracking packets arrive late.
        try {
            if (!boat.addPassenger(lock) || !lock.addPassenger(player)) {
                throw new IllegalStateException("Could not attach the fixed starting seat");
            }
            return lock;
        } catch (RuntimeException error) {
            lock.remove();
            throw error;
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

    ItemStack item(Material material, int amount, UUID token) {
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
