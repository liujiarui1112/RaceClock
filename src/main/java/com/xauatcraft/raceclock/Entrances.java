package com.xauatcraft.raceclock;

import org.bukkit.Location;
import org.bukkit.entity.Player;

interface Entrances {
    Location location(RaceMode mode);
    void place(Player player, RaceMode mode);
    void remove(RaceMode mode);
    boolean exists(RaceMode mode);
}
