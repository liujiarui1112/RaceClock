package com.xauatcraft.raceclock;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.Objects;
import java.util.logging.Level;

public final class RaceClockPlugin extends JavaPlugin {
    private com.xauatcraft.racerankings.RaceRankingsPlugin rankings;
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
            races.entrances = citizens;
            Bukkit.getPluginManager().registerEvents(citizens, this);
        }
        if (!getConfig().isSet("rankings.compact")) {
            var old = new java.io.File(getDataFolder().getParentFile(), "RaceRankings/config.yml");
            boolean compact = !old.isFile() || org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(old).getBoolean("compact", true);
            getConfig().set("rankings.compact", compact);
            saveConfig();
        }
        if (getServer().getPluginManager().getPlugin("RaceRankings") != null) {
            getLogger().warning("检测到独立 RaceRankings。请停服移走旧版排行榜 JAR 并重启，才能显示第四个榜单。");
        } else if (getConfig().getBoolean("rankings.enabled", true)) {
            rankings = new com.xauatcraft.racerankings.RaceRankingsPlugin(this, getConfig().getBoolean("rankings.compact", true));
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

    void refreshRankings() {
        if (rankings != null) rankings.refreshAfterDelete();
    }

    private Location entrance(RaceMode mode) {
        return entrances == null ? getConfig().getLocation(mode.path() + ".npc.location") : entrances.location(mode);
    }

    @Override
    public void onDisable() {
        if (rankings != null) rankings.close();
        if (races != null) {
            races.close();
        }
    }
}
