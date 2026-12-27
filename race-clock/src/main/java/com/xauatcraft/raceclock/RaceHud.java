package com.xauatcraft.raceclock;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.entity.Player;

final class RaceHud {
    private static final Key FONT = Key.key("raceclock", "timer");
    private static final char LEFT = '\ue100';
    private static final char RIGHT = '\ue101';
    private static final char COLON = '\ue102';
    private static final char TIGHTEN = '\ue103';
    private static final int DIGIT = 0xe110;

    private BossBar bar;
    private long last = -1;
    private boolean neon;

    void show(Player player, long millis, boolean useNeon) {
        if (bar != null && last == millis && neon == useNeon) {
            return;
        }
        last = millis;
        neon = useNeon;
        String time = RaceRules.time(millis);
        Component vanilla = Component.text(time, NamedTextColor.LIGHT_PURPLE);
        Component title = useNeon ? PackDisplay.visible(neon(time), vanilla) : vanilla;
        if (bar == null) {
            bar = BossBar.bossBar(title, 0, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
            player.showBossBar(bar);
        } else {
            bar.name(title);
        }
    }

    void hide(Player player) {
        if (bar != null) {
            player.hideBossBar(bar);
            bar = null;
        }
    }

    private static Component neon(String time) {
        var out = new StringBuilder().append(LEFT);
        for (int i = 0; i < time.length(); i++) {
            char symbol = time.charAt(i);
            out.append(TIGHTEN).append(symbol == ':' ? COLON : (char) (DIGIT + symbol - '0'));
        }
        return Component.text(out.append(TIGHTEN).append(RIGHT).toString(), NamedTextColor.WHITE)
                .font(FONT).shadowColor(ShadowColor.none());
    }
}
