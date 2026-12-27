package com.xauatcraft.minigame;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.CommandSender;

public final class GameChat {
    private GameChat() {}

    public static void send(CommandSender sender, String text) {
        send(sender, Component.text(text));
    }

    public static void send(CommandSender sender, Component text) {
        sender.sendMessage(text.color(NamedTextColor.GREEN));
    }

    public static Component link(String caption, String command) {
        return Component.text("[" + caption + "]", NamedTextColor.YELLOW, TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.runCommand(command));
    }

    public static Component controls(String command, boolean finished, String entry, java.util.UUID token) {
        Component primary = finished ? link("返回入口", command + " return " + entry)
                                     : link("退出游戏", command + " leave " + token);
        return Component.empty().append(primary).append(Component.space()).append(link("返回大厅", command + " lobby " + token));
    }
}
