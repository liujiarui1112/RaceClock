package com.xauatcraft.raceclock;

import org.bukkit.Location;

interface Entrances {
    record Level(Location jump, java.util.UUID npc) {}
    java.util.List<Level> waterLevels();
    void waterCommand(org.bukkit.command.CommandSender sender, String[] args);
    boolean managed(org.bukkit.entity.Entity entity);
    Location location(RaceMode mode);
    void configureNpc(org.bukkit.command.CommandSender sender, RaceMode mode, boolean portal, String action);
    boolean exists(RaceMode mode);
}
