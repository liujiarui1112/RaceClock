package com.xauatcraft.raceclock;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerDropItemEvent;

import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;

final class RaceEvents implements Listener {
    private final JavaPlugin plugin;
    private final Races races;

    RaceEvents(JavaPlugin plugin, Races races) {
        this.plugin = plugin;
        this.races = races;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void freeze(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        Location to = event.getTo();
        if (event instanceof PlayerTeleportEvent || to == null || races.internal(player) || !event.hasChangedPosition()) {
            return;
        }
        Races.Session run = races.session(player);
        if (run == null) {
            if (races.protectedPlayer(player)) {
                event.setCancelled(true);
            }
        } else if (run.phase == Races.Phase.FROZEN && player.getVehicle() == null) {
            Location target = run.spawn.clone();
            target.setYaw(to.getYaw());
            target.setPitch(to.getPitch());
            event.setTo(target);
        } else if (run.locked() && run.phase != Races.Phase.FROZEN) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void teleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (!races.protectedPlayer(player) || races.internal(player)) {
            return;
        }
        Races.Session run = races.session(player);
        Location target = event.getTo();
        if (run != null && run.phase == Races.Phase.FROZEN && target != null && event.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN
                && target.getWorld() == run.spawn.getWorld() && target.distanceSquared(run.spawn) < 1e-9) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void track(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (event instanceof PlayerTeleportEvent || event.getTo() == null || races.internal(player) || !event.hasChangedPosition()) {
            return;
        }
        Races.Session run = races.session(player);
        if (run == null || run.mode == RaceMode.PARKOUR) {
            races.plate(player, event.getTo());
        } else if (player.getVehicle() == null) {
            races.move(player, event.getTo(), System.nanoTime());
        }
    }

    @EventHandler
    void vehicleMove(VehicleMoveEvent event) {
        if (!(event.getVehicle() instanceof Boat boat) || !races.assets.tagged(boat)) {
            return;
        }
        for (Entity passenger : boat.getPassengers()) {
            if (passenger instanceof Player player && races.ownBoat(player, boat) && !races.internal(player)) {
                var run = races.session(player);
                if (run.phase == Races.Phase.FROZEN) {
                    races.holdBoat(player, run);
                } else {
                    races.move(player, event.getTo(), System.nanoTime());
                }
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void enter(VehicleEnterEvent event) {
        if (event.getEntered() instanceof Player player && !races.internal(player)) {
            if (event.getVehicle() instanceof Boat boat && races.assets.tagged(boat)) {
                event.setCancelled(!races.ownBoat(player, boat));
            } else if (races.protectedPlayer(player)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void exit(VehicleExitEvent event) {
        if (event.getExited() instanceof Player player && !races.internal(player)) {
            var run = races.session(player);
            if (run != null && run.locked()) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void vehicleDamage(VehicleDamageEvent event) {
        if (event.getVehicle() instanceof Boat boat && races.assets.tagged(boat)) {
            Player attacker = playerSource(event.getAttacker());
            if (attacker == null || !races.ownBoat(attacker, boat) || races.session(attacker).phase != Races.Phase.LIVE) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void vehicleDestroy(VehicleDestroyEvent event) {
        if (event.getVehicle() instanceof Boat boat && races.assets.tagged(boat)) {
            event.setCancelled(true);
            Player attacker = playerSource(event.getAttacker());
            if (attacker != null) {
                races.breakBoat(attacker, boat);
            }
        }
    }

    private static Player playerSource(Entity source) {
        if (source instanceof Player player) {
            return player;
        }
        return source instanceof Projectile shot && shot.getShooter() instanceof Player player ? player : null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void damage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player victim && races.protectedPlayer(victim)) {
            if (races.waterLive(victim) && event.getFinalDamage() > 0 && !victim.isDead()) {
                // Preserve the original damage source and Paper's normal death lifecycle.
                event.setDamage(Math.max(event.getDamage(), (victim.getHealth() + victim.getAbsorptionAmount() + 1) * 100));
                return;
            }
            event.setCancelled(true);
            return;
        }
        Player attacker = playerSource(event.getDamageSource().getCausingEntity());
        if (attacker != null && races.protectedPlayer(attacker)
                && !(event.getEntity() instanceof Boat boat && races.ownBoat(attacker, boat))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void mode(org.bukkit.event.player.PlayerGameModeChangeEvent event) {
        if (event.getNewGameMode() == org.bukkit.GameMode.SPECTATOR) races.rememberRide(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void breakBlock(BlockBreakEvent event) {
        if (races.protectedPlayer(event.getPlayer()) || races.protectedPlate(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    void placeBlock(BlockPlaceEvent event) {
        if (races.protectedPlayer(event.getPlayer()) || races.protectedPlate(event.getBlockPlaced())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    void use(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        Action action = event.getAction();
        if (action == Action.PHYSICAL) {
            if (event.useInteractedBlock() != org.bukkit.event.Event.Result.DENY) {
                races.plate(player, player.getLocation());
            }
            return;
        }
        if (!races.protectedPlayer(player)) {
            return;
        }
        var run = races.session(player);
        if (run != null && run.phase == Races.Phase.LIVE && action.isRightClick() && event.getHand() != null) {
            if (run.mode == RaceMode.ELYTRA && player.isGliding() && races.assets.usable(event.getItem(), Material.FIREWORK_ROCKET, run.token)) {
                return;
            }
            if ((run.mode == RaceMode.PARKOUR || run.mode == RaceMode.WATER) && races.assets.usable(event.getItem(), Material.ENCHANTED_BOOK, run.token)) {
                event.setCancelled(true);
                if (run.mode == RaceMode.WATER) races.retryWater(player);
                else races.returnToCheckpoint(player, run);
                return;
            }
            if (run.mode == RaceMode.BOAT && action == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null
                    && event.useItemInHand() != org.bukkit.event.Event.Result.DENY
                    && event.useInteractedBlock() != org.bukkit.event.Event.Result.DENY) {
                races.placeBoat(player, event.getClickedBlock().getRelative(event.getBlockFace()), event.getItem(), event.getHand());
            }
        }
        event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    void useEntity(PlayerInteractEntityEvent event) {
        if (races.entrances != null && races.entrances.managed(event.getRightClicked())) return;
        if (races.protectedPlayer(event.getPlayer()) && !(event.getRightClicked() instanceof Boat boat
                && races.ownBoat(event.getPlayer(), boat) && races.session(event.getPlayer()).phase == Races.Phase.LIVE)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    void fill(PlayerBucketFillEvent event) {
        if (races.protectedPlayer(event.getPlayer())) { event.setCancelled(true); }
    }

    @EventHandler(ignoreCancelled = true)
    void empty(PlayerBucketEmptyEvent event) {
        if (races.protectedPlayer(event.getPlayer())) { event.setCancelled(true); }
    }

    @EventHandler(ignoreCancelled = true)
    void pickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && races.protectedPlayer(player)) { event.setCancelled(true); }
    }

    @EventHandler(ignoreCancelled = true)
    void drop(PlayerDropItemEvent event) {
        if (races.protectedPlayer(event.getPlayer())) { event.setCancelled(true); }
    }

    @EventHandler(ignoreCancelled = true)
    void open(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player && races.protectedPlayer(player)) { event.setCancelled(true); }
    }

    @EventHandler(ignoreCancelled = true)
    void click(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player && races.protectedPlayer(player)) { event.setCancelled(true); }
    }

    @EventHandler(ignoreCancelled = true)
    void drag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && races.protectedPlayer(player)) { event.setCancelled(true); }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    void death(PlayerDeathEvent event) {
        if (races.protectedPlayer(event.getEntity())) {
            event.setKeepInventory(true);
            event.getDrops().clear();
            event.setKeepLevel(true);
            if (races.waterLive(event.getEntity())) {
                event.setDroppedExp(0);
                event.deathMessage(null);
                races.waterDeath(event.getEntity());
                return;
            }
        }
        races.disconnect(event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    void waterSpawn(PlayerRespawnEvent event) {
        var player = event.getPlayer();
        if (races.waterLive(player) && races.session(player).respawning) {
            Location point = races.session(player).checkpoint;
            if (CitizensEntrances.safeJump(point)) event.setRespawnLocation(point.clone());
        }
    }

    @EventHandler
    void respawn(PlayerPostRespawnEvent event) {
        Player player = event.getPlayer();
        if (races.waterLive(player) && races.session(player).respawning) {
            races.waterRevived(player);
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && races.session(player) == null) races.restore(player);
        });
    }

    @EventHandler
    void join(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (event.getPlayer().isOnline() && races.session(event.getPlayer()) == null) {
                races.restore(event.getPlayer());
            }
        });
    }

    @EventHandler
    void quit(PlayerQuitEvent event) {
        races.disconnect(event.getPlayer());
    }

    @EventHandler
    void world(WorldLoadEvent event) {
        Bukkit.getScheduler().runTask(plugin, races::refreshParkour);
    }
}
