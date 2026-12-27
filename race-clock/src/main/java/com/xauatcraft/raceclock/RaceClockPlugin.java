package com.xauatcraft.raceclock;

import com.xauatcraft.minigame.Arrival;
import com.xauatcraft.minigame.GameChat;
import com.xauatcraft.minigame.PlayerRecovery;
import com.xauatcraft.minigame.ReturnPoint;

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

    static final ReturnPoint DESTINATIONS = new ReturnPoint("竞速计时四个玩法", "/raceclock admin");

    private void migrateDestinations() {
        var config = getConfig();
        boolean changed = Arrival.upgrade(config, "lobby");
        for (RaceMode mode : RaceMode.values()) {
            changed |= Arrival.upgrade(config, "return-points." + mode.id);
            changed |= Arrival.upgrade(config, mode.path() + ".npc.location");
        }
        var stages = config.getConfigurationSection("courses.watercube.levels");
        if (stages != null) for (String key : stages.getKeys(false)) {
            changed |= Arrival.upgrade(stages, key + ".jump");
        }
        if (changed) saveConfig();
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        migrateDestinations();
        if (!getConfig().contains("hud.auto-migrated",true)) {
            getConfig().set("hud.default", "auto");
            getConfig().set("hud.auto-migrated",true);
            saveConfig();
        }
        try {
            var directory = getDataFolder().toPath();
            races = new Races(this, new PlayerRecovery(directory, PlayerRecovery.Layout.RACE, getLogger()), new BestTimes(directory), this::entrance);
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
        org.bukkit.command.CommandExecutor official = (sender, cmd, alias, args) -> {
            if (!(sender instanceof org.bukkit.command.ConsoleCommandSender) &&
                    !(sender instanceof org.bukkit.entity.Player p && p.isOp())) {
                GameChat.send(sender, "只有 OP 或服务器控制台可以管理正式比赛。");
                return true;
            }
            if (args.length != 0) {
                GameChat.send(sender, "用法 /" + cmd.getName());
                return true;
            }
            boolean locked = cmd.getName().equalsIgnoreCase("minigamestart");
            getConfig().set("official-mode", locked);
            if (locked) races.revokeTesting();
            saveConfig();
            GameChat.send(sender, locked ? "正式比赛已开始，所有调试权限已收回。" : "已解除正式比赛锁定，OP 可重新开启调试。");
            return true;
        };
        Objects.requireNonNull(getCommand("minigamestart")).setExecutor(official);
        Objects.requireNonNull(getCommand("minigamecontinue")).setExecutor(official);
        Objects.requireNonNull(getCommand("minigametest")).setExecutor((sender, cmd, alias, args) -> {
            if (!(sender instanceof org.bukkit.entity.Player p) || args.length != 0) {
                GameChat.send(sender, "请在游戏内执行 /minigametest。");
                return true;
            }
            if (!p.isOp()) {
                GameChat.send(p, "只有 OP 可以使用小游戏调试指令。");
                return true;
            }
            if (getConfig().getBoolean("official-mode")) {
                GameChat.send(p, "正式比赛期间无法开启调试模式。");
                return true;
            }
            races.toggleTest(p);
            return true;
        });
        var commands = new RaceCommands(this, races, entrances);
        var command = Objects.requireNonNull(getCommand("raceclock"));
        command.setExecutor(commands);
        command.setTabCompleter(commands);
        var elytra = Objects.requireNonNull(getCommand("elytra"));
        elytra.setExecutor(commands);
        elytra.setTabCompleter(commands);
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
        Location point = ReturnPoint.read(this, mode.id);
        if (point != null) return point;
        return entrances == null ? Arrival.read(getConfig(), mode.path() + ".npc.location") : entrances.location(mode);
    }

    @Override
    public void onDisable() {
        if (rankings != null) rankings.close();
        if (races != null) {
            races.close();
        }
    }
}
