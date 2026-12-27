package com.xauatcraft.minigame;

import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public record ReturnPoint(String scope, String prefix) {

    public static Location read(JavaPlugin plugin, String id) {
        return Arrival.read(plugin.getConfig(), "return-points." + id);
    }

    public static void command(JavaPlugin plugin, CommandSender sender, String id, String label, String action) {
        String path = "return-points." + id;
        switch (action.toLowerCase(Locale.ROOT)) {
            case "set" -> {
                if (!(sender instanceof Player player)) throw new IllegalArgumentException("请在游戏内站到返回点执行。");
                Arrival.write(plugin.getConfig(), path, player.getLocation());
                plugin.saveConfig();
            }
            case "remove" -> {
                plugin.getConfig().set(path, null);
                plugin.saveConfig();
            }
            case "show" -> {}
            default -> throw new IllegalArgumentException("用法 returnpoint set|show|remove");
        }
        Location point = read(plugin, id);
        GameChat.send(sender, label + "返回点 " + (point == null ?
                (plugin.getConfig().contains(path) ? "暂不可用，暂用入口 NPC。" : "未设置，使用入口 NPC。")
                : describe(point)));
    }

    private static String describe(Location point) {
        return String.format(Locale.ROOT, "%s %.2f %.2f %.2f，朝向正%s", point.getWorld().getName(),
                point.getX(), point.getY(), point.getZ(), Arrival.nearest(point.getYaw()).label);
    }

    // One lobby per plugin. All modes read it at click time, independently of return-points.
    public void lobbyCommand(JavaPlugin plugin, CommandSender sender, String action) {
        var cfg = plugin.getConfig();
        switch (action.toLowerCase(Locale.ROOT)) {
            case "set" -> {
                if (!(sender instanceof Player player)) throw new IllegalArgumentException("请站在大厅返回位置执行。");
                Location p = checkedLobby(player.getLocation());
                Arrival.write(cfg, "lobby", p);
                plugin.saveConfig();
            }
            case "remove" -> {
                cfg.set("lobby", null);
                plugin.saveConfig();
                GameChat.send(sender, "已移除" + scope + "的大厅返回点，各玩法的入口不变。");
                return;
            }
            case "show" -> {}
            default -> throw new IllegalArgumentException("用法 " + prefix + " lobby set|show|remove");
        }
        if (!cfg.isConfigurationSection("lobby")) {
            GameChat.send(sender, scope + "尚未设置大厅返回点。");
            return;
        }
        GameChat.send(sender, scope + "的大厅返回点为 " + describe(lobby(plugin)) + "。");
    }

    public Location lobby(JavaPlugin plugin) {
        var cfg = plugin.getConfig().getConfigurationSection("lobby");
        if (cfg == null) throw new IllegalStateException(scope + "尚未设置大厅，请联系管理员。");
        Location target = Arrival.read(plugin.getConfig(), "lobby");
        if (target == null) throw new IllegalStateException("大厅坐标无效或世界未加载，请联系管理员。");
        return checkedLobby(target);
    }

    private static Location checkedLobby(Location target) {
        var world = target.getWorld();
        if (target.getY() < world.getMinHeight() || target.getY() >= world.getMaxHeight()
                || !world.getWorldBorder().isInside(target)) {
            throw new IllegalStateException("大厅超出世界范围，请联系管理员重新设置。");
        }
        return target;
    }
}
