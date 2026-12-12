package de.raindancer.core.content;

import java.util.Locale;
import java.util.Optional;

/**
 * The one ladder for how good something is, common to mythic, in the names and colours fishing made known on the
 * servers. Anything a player climbs through (minion tiers, loot) reads the same wherever it shows up.
 */
public enum Rarity {
    COMMON("Common", 0xBFBAB0),
    UNCOMMON("Uncommon", 0x5CDC82),
    RARE("Rare", 0x6EAFFF),
    EPIC("Epic", 0xBE82FF),
    LEGENDARY("Legendary", 0xFFBE46),
    MYTHIC("Mythic", 0x7FF6FF);

    private final String title;
    private final int colour;

    Rarity(String title, int colour) {
        this.title = title;
        this.colour = colour;
    }

    public String title() {
        return title;
    }

    public int colour() {
        return colour;
    }

    /** {@code #rrggbb}, for a MiniMessage colour tag. */
    public String hex() {
        return String.format(Locale.ROOT, "#%06x", colour);
    }

    /** 0 for common, 5 for mythic. */
    public int step() {
        return ordinal();
    }

    public Optional<Rarity> next() {
        return ordinal() + 1 < values().length ? Optional.of(values()[ordinal() + 1]) : Optional.empty();
    }

    /** {@code <#rrggbb>}, ready to put in front of a MiniMessage text. */
    public String tag() {
        return "<" + hex() + ">";
    }

    public boolean atLeast(Rarity other) {
        return ordinal() >= other.ordinal();
    }

    public Optional<Rarity> below() {
        return ordinal() == 0 ? Optional.empty() : Optional.of(values()[ordinal() - 1]);
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<Rarity> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String wanted = text.trim().toLowerCase(Locale.ROOT);
        for (Rarity rarity : values()) {
            if (rarity.id().equals(wanted)) {
                return Optional.of(rarity);
            }
        }
        return Optional.empty();
    }
}
