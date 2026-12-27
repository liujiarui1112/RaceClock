package com.xauatcraft.raceclock;

import net.kyori.adventure.text.Component;

public final class PackDisplay {
    private PackDisplay() {}
    public static Component visible(Component content, Component vanilla) {
        return Component.translatable("raceclock.ui.local.v1").fallback("%2$s").arguments(content, vanilla);
    }
}
