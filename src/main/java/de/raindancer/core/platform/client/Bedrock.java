package de.raindancer.core.platform.client;

import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Bedrock players, who come in through Geyser and Floodgate, and the packs written out for them. */
public final class Bedrock {

    private Bedrock() {
    }

    /** Floodgate gives Bedrock players ids whose upper half is zero; no Java account has one. */
    public static boolean is(UUID id) {
        return id != null && id.getMostSignificantBits() == 0;
    }

    public static boolean is(Player player) {
        return player != null && is(player.getUniqueId());
    }

    /** The files under {@code root} on {@code owner}'s class path, by their path below it, in the order given. */
    public static Map<String, byte[]> resources(Class<?> owner, String root, List<String> files) throws IOException {
        Map<String, byte[]> read = new LinkedHashMap<>();
        for (String file : files) {
            try (InputStream in = owner.getResourceAsStream(root + file)) {
                if (in == null) {
                    throw new IOException("The Bedrock pack is missing " + root + file);
                }
                read.put(file, in.readAllBytes());
            }
        }
        return read;
    }

    /**
     * Writes {@code entries} (path in the pack to content) as an {@code .mcpack} to {@code target}, over an older one.
     * It is written beside it first and moved into place, so Geyser never reads half a pack.
     */
    public static Path writePack(Path target, Map<String, byte[]> entries) throws IOException {
        Path folder = target.toAbsolutePath().getParent();
        Files.createDirectories(folder);
        Path partial = Files.createTempFile(folder, target.getFileName().toString(), ".part");
        try {
            try (OutputStream out = Files.newOutputStream(partial); ZipOutputStream zip = new ZipOutputStream(out)) {
                for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                    zip.putNextEntry(new ZipEntry(entry.getKey()));
                    zip.write(entry.getValue());
                    zip.closeEntry();
                }
            }
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(partial);
        }
        return target;
    }
}
