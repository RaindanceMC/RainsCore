package de.raindancer.core.content.actions;

/**
 * One small thing done to a player, as an owner writes it in YAML (see {@link PlayerActions#parse}). Text may carry
 * placeholders like {@code {player}}; names are Minecraft keys ({@code jump_strength}, {@code darkness},
 * {@code entity.creeper.primed}).
 */
public sealed interface PlayerAction {

    /** Multiplies an attribute for a while, e.g. jump_strength 0 (no jumping) or scale 0.4 (tiny). Never saved. */
    record Attribute(String attribute, double multiply, int seconds) implements PlayerAction {
    }

    record Potion(String effect, int amplifier, int seconds) implements PlayerAction {
    }

    /** Heard by this player only; {@code behind} puts it that many blocks behind them. */
    record Sound(String sound, float volume, float pitch, double behind) implements PlayerAction {
    }

    /** Main inventory and hotbar change places; armour and off hand stay. */
    record ShuffleInventory() implements PlayerAction {
    }

    record Message(String text) implements PlayerAction {
    }

    record ActionBar(String text) implements PlayerAction {
    }

    record Title(String title, String subtitle) implements PlayerAction {
    }

    /** Run by the console. Placeholder values are cut down to letters, digits and underscores here. */
    record Command(String command) implements PlayerAction {
    }
}
