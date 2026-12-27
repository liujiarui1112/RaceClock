package com.xauatcraft.raceclock;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.Objects;
import java.util.logging.Level;

public final class RaceClockPlugin extends JavaPlugin {
    private Races races;
    private Entrances entrances;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            var directory = getDataFolder().toPath();
            races = new Races(this, new PlayerRecovery(directory), new BestTimes(directory), this::entrance);
        } catch (IOException error) {
            getLogger().log(Level.SEVERE, "Could not open race results or player recovery storage", error);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        if (Bukkit.getPluginManager().isPluginEnabled("Citizens")) {
            var citizens = new CitizensEntrances(this, races);
            entrances = citizens;
            Bukkit.getPluginManager().registerEvents(citizens, this);
        }
        var commands = new RaceCommands(this, races, entrances);
        var command = Objects.requireNonNull(getCommand("raceclock"));
        command.setExecutor(commands);
        command.setTabCompleter(commands);
        Bukkit.getPluginManager().registerEvents(commands, this);
        Bukkit.getPluginManager().registerEvents(new RaceEvents(this, races), this);
        Bukkit.getScheduler().runTask(this, () -> {
            Bukkit.getWorlds().forEach(world -> world.getEntities().stream().filter(races.assets::tagged).forEach(entity -> entity.remove()));
            Bukkit.getOnlinePlayers().forEach(races::restore);
        });
        Bukkit.getScheduler().runTaskTimer(this, races::tick, 1, 1);
    }

    private Location entrance(RaceMode mode) {
        return entrances == null ? getConfig().getLocation(mode.path() + ".npc.location") : entrances.location(mode);
    }

    @Override
    public void onDisable() {
        if (races != null) {
            races.close();
        }
    }
}
