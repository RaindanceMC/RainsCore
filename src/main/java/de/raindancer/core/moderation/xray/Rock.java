package de.raindancer.core.moderation.xray;

import org.bukkit.Material;

import java.util.function.Predicate;

/**
 * What each block is to a miner, looked up by ordinal: these questions are asked hundreds of times per dig, and
 * {@link Material} answers most of them through the block registry.
 */
public final class Rock {

    private static final int CLOSED = 1;
    private static final int HOST = 2;
    private static final int OVERWORLD = 4;
    private static final int DEEP = 8;
    private static final int NETHER = 16;

    private final byte[] traits;
    private final OreKind[] ores;

    /** @param closed whether a block lets no sight through */
    public Rock(Predicate<Material> closed) {
        Material[] all = Material.values();
        traits = new byte[all.length];
        ores = new OreKind[all.length];
        for (Material type : all) {
            traits[type.ordinal()] = (byte) ((closed.test(type) ? CLOSED : 0) | hostTraits(type));
        }
        for (OreKind kind : OreKind.values()) {
            for (Material block : kind.blocks()) {
                ores[block.ordinal()] = kind;
            }
        }
    }

    /** As the running server knows its blocks. */
    @SuppressWarnings("deprecation")
    public static Rock ofServer() {
        return new Rock(type -> !type.isLegacy() && type.isBlock() && type.isOccluding());
    }

    private static int hostTraits(Material type) {
        return switch (type) {
            case STONE, GRANITE, DIORITE, ANDESITE -> HOST | OVERWORLD;
            case DEEPSLATE, TUFF -> HOST | OVERWORLD | DEEP;
            case NETHERRACK, BASALT, BLACKSTONE -> HOST | NETHER;
            case CALCITE, DRIPSTONE_BLOCK, SMOOTH_BASALT, SOUL_SOIL, MAGMA_BLOCK, END_STONE, INFESTED_STONE,
                 INFESTED_DEEPSLATE -> HOST;
            default -> 0;
        };
    }

    /** Whether sight passes through. What may not be read counts as open: no bait is laid against the unknown. */
    public boolean open(Material type) {
        return type == null || (traits[type.ordinal()] & CLOSED) == 0;
    }

    /** Natural rock that ore hides in: what a miner digs through. */
    public boolean hosts(Material type) {
        return type != null && (traits[type.ordinal()] & HOST) != 0;
    }

    public OreKind ore(Material type) {
        return type == null ? null : ores[type.ordinal()];
    }

    /** Rock or ore: a block of ground nobody built. */
    public boolean natural(Material type) {
        return type != null && ((traits[type.ordinal()] & HOST) != 0 || ores[type.ordinal()] != null);
    }

    /** What a bait of this kind looks like in this rock, or null where the kind never sits in it. */
    public Material fake(OreKind kind, Material host) {
        if (host == null) {
            return null;
        }
        int is = traits[host.ordinal()];
        if (kind == OreKind.ANCIENT_DEBRIS) {
            return (is & NETHER) != 0 ? Material.ANCIENT_DEBRIS : null;
        }
        return (is & OVERWORLD) == 0 ? null : (is & DEEP) != 0 ? kind.deep() : kind.icon();
    }

    /** Whether a block and all six around it are closed: nobody can see it without an x-ray. */
    boolean sealed(BlockView view, int x, int y, int z) {
        return !open(view.at(x, y, z)) && !open(view.at(x + 1, y, z)) && !open(view.at(x - 1, y, z))
                && !open(view.at(x, y + 1, z)) && !open(view.at(x, y - 1, z))
                && !open(view.at(x, y, z + 1)) && !open(view.at(x, y, z - 1));
    }
}
