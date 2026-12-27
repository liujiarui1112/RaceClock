package com.xauatcraft.raceclock;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.event.NPCRightClickEvent;
import net.citizensnpcs.api.npc.NPC;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;

final class CitizensEntrances implements Entrances, Listener {
    private final JavaPlugin plugin;
    private final Races races;

    CitizensEntrances(JavaPlugin plugin, Races races) {
        this.plugin = plugin;
        this.races = races;
    }

    private NPC lookup(RaceMode mode) {
        String value = plugin.getConfig().getString(mode.path() + ".npc.uuid");
        if (value == null || !CitizensAPI.hasImplementation()) {
            return null;
        }
        try {
            return CitizensAPI.getNPCRegistry().getByUniqueId(UUID.fromString(value));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    @Override
    public void place(Player player, RaceMode mode) {
        var registry = CitizensAPI.getNPCRegistry();
        NPC npc = lookup(mode);
        boolean created = npc == null;
        if (created) {
            npc = registry.createNPC(EntityType.PLAYER, "加入" + mode.label);
        }
        npc.setProtected(true);
        npc.data().setPersistent(NPC.Metadata.ALWAYS_USE_NAME_HOLOGRAM, true);
        npc.data().setPersistent(NPC.Metadata.COLLIDABLE, false);
        Location spot = player.getLocation();
        if (npc.isSpawned()) {
            npc.teleport(spot, PlayerTeleportEvent.TeleportCause.PLUGIN);
        } else if (!npc.spawn(spot) && !npc.isSpawned()) {
            if (created) {
                npc.destroy();
            }
            throw new IllegalStateException("Citizens 未能在当前位置生成 NPC。");
        }
        plugin.getConfig().set(mode.path() + ".npc.uuid", npc.getUniqueId().toString());
        plugin.getConfig().set(mode.path() + ".npc.location", npc.getStoredLocation());
        plugin.saveConfig();
        registry.saveToStore();
    }

    @Override
    public void remove(RaceMode mode) {
        NPC npc = lookup(mode);
        if (npc != null) {
            npc.destroy();
            CitizensAPI.getNPCRegistry().saveToStore();
        }
        plugin.getConfig().set(mode.path() + ".npc", null);
        plugin.saveConfig();
    }

    @Override
    public boolean exists(RaceMode mode) {
        return lookup(mode) != null;
    }

    @Override
    public Location location(RaceMode mode) {
        NPC npc = lookup(mode);
        return npc == null ? plugin.getConfig().getLocation(mode.path() + ".npc.location") : npc.getStoredLocation();
    }

    @EventHandler(ignoreCancelled = true)
    public void click(NPCRightClickEvent event) {
        for (RaceMode mode : RaceMode.values()) {
            NPC npc = lookup(mode);
            if (npc != null && npc.getUniqueId().equals(event.getNPC().getUniqueId())) {
                event.setCancelled(true);
                races.join(event.getClicker(), mode);
                return;
            }
        }
    }
}
