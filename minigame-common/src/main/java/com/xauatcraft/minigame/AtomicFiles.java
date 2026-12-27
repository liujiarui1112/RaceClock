package com.xauatcraft.minigame;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

public final class AtomicFiles {
    private AtomicFiles() {}

    public static void write(Path target, String data) throws IOException {
        store(target, data, true);
    }

    public static void writeNew(Path target, YamlConfiguration config) throws IOException {
        if (Files.exists(target)) throw new IOException("Recovery file already exists: " + target.getFileName());
        store(target, config.saveToString(), false);
    }

    private static void store(Path target, String data, boolean replace) throws IOException {
        Path temporary = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".tmp");
        try {
            try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                var bytes = ByteBuffer.wrap(data.getBytes(StandardCharsets.UTF_8));
                while (bytes.hasRemaining()) {
                    channel.write(bytes);
                }
                channel.force(true);
            }
            try {
                if (replace) Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                else Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                if (!replace) Files.move(temporary, target);
                else throw new IOException("The data directory does not support atomic replacement", unsupported);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public static YamlConfiguration read(Path path) throws IOException {
        var config = new YamlConfiguration();
        try {
            config.loadFromString(Files.readString(path));
        } catch (InvalidConfigurationException error) {
            throw new IOException("Invalid recovery file " + path.getFileName(), error);
        }
        return config;
    }
}
