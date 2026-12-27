package com.xauatcraft.racerankings;

import java.lang.reflect.*;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

// Only this row is viewer-specific. Keep shared teams, objectives and normal scores intact.
final class PersonalScore {
    private Constructor<?> packet;
    private Method vanilla, handle, send;
    private Field connection;
    private boolean failed;

    void send(Player viewer, Component text) {
        if (failed) return;
        try {
            if (packet == null) {
                handle = viewer.getClass().getMethod("getHandle");
                connection = handle.getReturnType().getField("connection");
                send = connection.getType().getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"));
                vanilla = Class.forName("io.papermc.paper.adventure.PaperAdventure").getMethod("asVanilla", Component.class);
                packet = Class.forName("net.minecraft.network.protocol.game.ClientboundSetScorePacket")
                        .getConstructor(String.class, String.class, int.class, Optional.class, Optional.class);
            }
            Object score = packet.newInstance("rr-personal", Sidebars.ID, Rotation.PAGE_SIZE + 1,
                    Optional.of(vanilla.invoke(null, text)), Optional.empty());
            send.invoke(connection.get(handle.invoke(viewer)), score);
        } catch (ReflectiveOperationException ex) {
            failed = true;
            org.bukkit.Bukkit.getLogger().log(java.util.logging.Level.SEVERE, "RaceClock personal score", ex);
        }
    }
}
