package com.xauatcraft.raceclock;

import org.bukkit.Location;
import org.bukkit.entity.Player;

interface Entrances {
    record Level(Location jump, java.util.UUID npc) {}
    java.util.List<Level> waterLevels();
    void waterCommand(org.bukkit.command.CommandSender sender, String[] args);
    boolean managed(org.bukkit.entity.Entity entity);
    Location location(RaceMode mode);
    void place(Player player, RaceMode mode);
    void remove(RaceMode mode);
    boolean exists(RaceMode mode);
}
