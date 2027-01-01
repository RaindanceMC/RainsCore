package de.raindancer.core.moderation.xray;

import org.bukkit.Material;

import java.util.Locale;
import java.util.Optional;

/** Ores the way a player thinks of them: a deepslate diamond is a diamond. */
public enum OreKind {

    DIAMOND("Diamonds", Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE),
    ANCIENT_DEBRIS("Ancient debris", Material.ANCIENT_DEBRIS),
    EMERALD("Emeralds", Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE),
    GOLD("Gold", Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE),
    NETHER_GOLD("Nether gold", Material.NETHER_GOLD_ORE),
    IRON("Iron", Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE),
    COPPER("Copper", Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE),
    LAPIS("Lapis", Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE),
    REDSTONE("Redstone", Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE),
    COAL("Coal", Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE),
    QUARTZ("Quartz", Material.NETHER_QUARTZ_ORE);

    private final String title;
    private final Material[] blocks;

    OreKind(String title, Material... blocks) {
        this.title = title;
        this.blocks = blocks;
    }

    public String title() {
        return title;
    }

    /** The ore block that stands for this kind in a menu. */
    public Material icon() {
        return blocks[0];
    }

    Material[] blocks() {
        return blocks;
    }

    /** This kind as it looks in deepslate, where it has such a form. */
    Material deep() {
        return blocks[blocks.length - 1];
    }

    /** The kind somebody typed: {@code diamond}, {@code DIAMOND_ORE}, {@code deepslate_diamond_ore}. */
    public static Optional<OreKind> named(String typed) {
        if (typed == null) {
            return Optional.empty();
        }
        String name = typed.trim().toUpperCase(Locale.ROOT);
        for (OreKind kind : values()) {
            if (kind.name().equals(name)) {
                return Optional.of(kind);
            }
            for (Material block : kind.blocks) {
                if (block.name().equals(name)) {
                    return Optional.of(kind);
                }
            }
        }
        return Optional.empty();
    }
}
