package de.raindancer.core.platform.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.assertThat;

class BedrockTest {

    @Test
    @DisplayName("Floodgate ids, upper half zero, are Bedrock; Java ids and none are not")
    void floodgateIds() {
        assertThat(Bedrock.is(new UUID(0, 0x0009_01F4_5A2B_33C1L))).isTrue();
        assertThat(Bedrock.is(UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"))).isFalse();
        assertThat(Bedrock.is((UUID) null)).isFalse();
    }

    @Test
    @DisplayName("a pack is written whole, over an older one, with nothing left beside it")
    void writesPack(@TempDir Path folder) throws Exception {
        Path target = folder.resolve("bedrock/test.mcpack");
        Bedrock.writePack(target, Map.of("old.json", new byte[1]));
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("manifest.json", "{}".getBytes(StandardCharsets.UTF_8));
        entries.put("textures/a.png", new byte[]{1, 2, 3});
        Bedrock.writePack(target, entries);

        try (ZipFile zip = new ZipFile(target.toFile())) {
            assertThat(zip.stream().map(entry -> entry.getName())).containsExactly("manifest.json", "textures/a.png");
            assertThat(zip.getInputStream(zip.getEntry("textures/a.png")).readAllBytes()).containsExactly(1, 2, 3);
        }
        try (var left = Files.list(target.getParent())) {
            assertThat(left).containsExactly(target);
        }
    }
}
