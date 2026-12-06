package de.raindancer.core.content.actions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class PlayerActionsTest {

    @Test
    @DisplayName("every kind of action is read from its YAML shape")
    void parsesEveryKind() {
        var parsed = PlayerActions.parse(List.of(
                Map.of("attribute", "jump_strength", "multiply", 0, "seconds", 120),
                Map.of("potion", "darkness", "amplifier", 1, "seconds", 15),
                Map.of("sound", "entity.creeper.primed", "behind", 1.5, "pitch", 0.9),
                Map.of("shuffle-inventory", true),
                Map.of("message", "<gray>hi {viewer}"),
                Map.of("actionbar", "<gray>{viewer}"),
                Map.of("title", "<red>Boo", "subtitle", "<gray>from {viewer}"),
                Map.of("command", "give {player} cookie 1")));
        assertThat(parsed.problems()).isEmpty();
        assertThat(parsed.actions()).containsExactly(
                new PlayerAction.Attribute("jump_strength", 0.0, 120),
                new PlayerAction.Potion("darkness", 1, 15),
                new PlayerAction.Sound("entity.creeper.primed", 1.0f, 0.9f, 1.5),
                new PlayerAction.ShuffleInventory(),
                new PlayerAction.Message("<gray>hi {viewer}"),
                new PlayerAction.ActionBar("<gray>{viewer}"),
                new PlayerAction.Title("<red>Boo", "<gray>from {viewer}"),
                new PlayerAction.Command(List.of("give {player} cookie 1"), 0, List.of()));
    }

    @Test
    @DisplayName("command chains run in order and can be undone after their time, with or without a leading slash")
    void commandChains() {
        var parsed = PlayerActions.parse(List.of(
                Map.of("command", List.of("/gamemode adventure {player}", "effect give {player} glowing 60"),
                        "seconds", 60, "undo", List.of("gamemode survival {player}", "effect clear {player} glowing")),
                Map.of("command", "say hi", "undo", "say bye"),
                Map.of("command", List.of())));
        assertThat(parsed.actions()).containsExactly(new PlayerAction.Command(
                List.of("gamemode adventure {player}", "effect give {player} glowing 60"), 60,
                List.of("gamemode survival {player}", "effect clear {player} glowing")));
        assertThat(parsed.problems()).hasSize(2);
        assertThat(parsed.problems().get(0)).contains("undo").contains("seconds");
    }

    @Test
    @DisplayName("a broken entry is skipped and said, the rest still work")
    void problems() {
        var parsed = PlayerActions.parse(List.of(
                Map.of("explode", true),
                Map.of("attribute", "Jump Strength!", "multiply", 0, "seconds", 10),
                Map.of("attribute", "scale", "multiply", 0.4),
                Map.of("potion", "speed", "seconds", 30),
                "not a map"));
        assertThat(parsed.actions()).containsExactly(new PlayerAction.Potion("speed", 0, 30));
        assertThat(parsed.problems()).hasSize(4);
        assertThat(parsed.problems().get(0)).contains("1").contains("explode");
    }

    @Test
    @DisplayName("durations and strengths stay in sane bounds")
    void bounds() {
        var parsed = PlayerActions.parse(List.of(
                Map.of("attribute", "scale", "multiply", 99, "seconds", 99999),
                Map.of("potion", "speed", "amplifier", 200, "seconds", -5)));
        assertThat(parsed.actions()).containsExactly(
                new PlayerAction.Attribute("scale", PlayerActions.MAX_MULTIPLY, PlayerActions.MAX_SECONDS),
                new PlayerAction.Potion("speed", PlayerActions.MAX_AMPLIFIER, 1));
    }

    @Test
    @DisplayName("placeholders: escaped in text, reduced to safe letters in commands")
    void placeholders() {
        Map<String, String> values = Map.of("viewer", "<red>Evil</red>", "player", "Raindancer118");
        assertThat(PlayerActions.fillText("<gray>{viewer} and {player}", values))
                .isEqualTo("<gray>\\<red>Evil\\</red> and Raindancer118");
        assertThat(PlayerActions.fillCommand("give {player} cookie; say {viewer}", Map.of("player", "Rain; op me", "viewer", "a b")))
                .isEqualTo("give Rainopme cookie; say ab");
        assertThat(PlayerActions.fillText("{unknown}", values)).isEqualTo("{unknown}");
    }

    @Test
    @DisplayName("the inventory shuffle only moves items between slots")
    void shuffle() {
        List<String> slots = new ArrayList<>(Arrays.asList("a", null, "b", "c", null, "d"));
        List<String> mixed = PlayerActions.shuffled(slots, new Random(118));
        assertThat(mixed).containsExactlyInAnyOrderElementsOf(slots).isNotEqualTo(slots);
        assertThat(slots).containsExactly("a", null, "b", "c", null, "d");
        assertThat(PlayerActions.shuffled(List.of("x"), new Random(1))).containsExactly("x");
    }
}
