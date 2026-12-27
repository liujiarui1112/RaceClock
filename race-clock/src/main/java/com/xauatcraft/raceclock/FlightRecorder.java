package com.xauatcraft.raceclock;

import com.xauatcraft.minigame.GameChat;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Locale;
import java.util.UUID;

/** A single persistent viewer. The UUID is authoritative, the name is only a label. */
final class FlightRecorder {
    private static final String PATH = "flight-guide.recorder";
    private static final String USAGE =
            "用法 /raceclock admin elytra recorder set <玩家名或UUID>、show 或 remove。";
    private final JavaPlugin plugin;
    private UUID id;

    FlightRecorder(JavaPlugin plugin) {
        this.plugin = plugin;
        String raw = plugin.getConfig().getString(PATH + ".uuid");
        if (raw != null) {
            id = parseUuid(raw);
            if (id == null) plugin.getLogger().warning("飞行录制账号 UUID 无效，已停用录制视角。请重新设置。");
        }
    }

    UUID id() {
        return id;
    }

    static UUID parseUuid(String text) {
        if (text.length() != 36) return null;
        try {
            UUID uuid = UUID.fromString(text);
            return uuid.toString().equalsIgnoreCase(text) ? uuid : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    void command(CommandSender sender, String[] args) {
        String action = args.length >= 4 ? args[3].toLowerCase(Locale.ROOT) : "";
        if (args.length != ("set".equals(action) ? 5 : 4)) throw new IllegalArgumentException(USAGE);
        switch (action) {
            case "set" -> {
                String input = args[4];
                UUID uuid = parseUuid(input);
                OfflinePlayer target;
                if (uuid != null) {
                    target = Bukkit.getPlayer(uuid);
                } else {
                    target = Bukkit.getPlayerExact(input);
                    if (target == null && input.matches("[A-Za-z0-9_]{1,16}")) {
                        target = Bukkit.getOfflinePlayerIfCached(input);
                        if (target != null && !target.hasPlayedBefore()) target = null;
                    }
                    if (target == null || !input.equalsIgnoreCase(target.getName())) {
                        throw new IllegalArgumentException("未找到该玩家。请让录制账号上线后再设置，或填写完整 UUID。");
                    }
                    uuid = target.getUniqueId();
                }
                plugin.getConfig().set(PATH + ".uuid", uuid.toString());
                plugin.getConfig().set(PATH + ".name", target == null ? null : target.getName());
                plugin.saveConfig();
                id = uuid;
                GameChat.send(sender, "已设置飞行录制账号 " + description() + "。无需参赛即可查看已加载的全部圆环和箭头。");
            }
            case "show" -> GameChat.send(sender, id == null ? "尚未设置飞行录制账号。" : "飞行录制账号 " + description());
            case "remove" -> {
                plugin.getConfig().set(PATH, null);
                plugin.saveConfig();
                id = null;
                GameChat.send(sender, "已移除飞行录制账号，恢复普通显示规则。");
            }
            default -> throw new IllegalArgumentException(USAGE);
        }
    }

    private String description() {
        var online = Bukkit.getPlayer(id);
        String name = online == null ? plugin.getConfig().getString(PATH + ".name", "") : online.getName();
        return (name.isBlank() ? "" : name + "  ") + id + (online == null ? "（离线）" : "（在线）");
    }
}
