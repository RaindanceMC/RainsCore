package de.raindancer.core.content;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RarityTest {

    @Test
    @DisplayName("the ladder runs common to mythic, in fishing's names and colours")
    void ladder() {
        assertThat(Rarity.values()).extracting(Rarity::title)
                .containsExactly("Common", "Uncommon", "Rare", "Epic", "Legendary", "Mythic");
        assertThat(Rarity.COMMON.hex()).isEqualTo("#bfbab0");
        assertThat(Rarity.MYTHIC.hex()).isEqualTo("#7ff6ff");
    }

    @Test
    @DisplayName("each step knows the next, the top has none")
    void steps() {
        assertThat(Rarity.COMMON.next()).contains(Rarity.UNCOMMON);
        assertThat(Rarity.MYTHIC.next()).isEmpty();
        assertThat(Rarity.RARE.step()).isEqualTo(2);
    }

    @Test
    @DisplayName("parses ids, names and any case, and nothing else")
    void parse() {
        assertThat(Rarity.parse("legendary")).contains(Rarity.LEGENDARY);
        assertThat(Rarity.parse(" Epic ")).contains(Rarity.EPIC);
        assertThat(Rarity.parse("shiny")).isEmpty();
        assertThat(Rarity.parse(null)).isEmpty();
    }

    @Test
    @DisplayName("compares and steps down, and writes its own colour tag")
    void compare() {
        assertThat(Rarity.EPIC.atLeast(Rarity.RARE)).isTrue();
        assertThat(Rarity.EPIC.atLeast(Rarity.EPIC)).isTrue();
        assertThat(Rarity.RARE.atLeast(Rarity.EPIC)).isFalse();
        assertThat(Rarity.COMMON.below()).isEmpty();
        assertThat(Rarity.RARE.below()).contains(Rarity.UNCOMMON);
        assertThat(Rarity.COMMON.tag()).isEqualTo("<#bfbab0>");
    }
}
