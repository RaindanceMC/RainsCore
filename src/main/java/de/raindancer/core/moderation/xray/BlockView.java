package de.raindancer.core.moderation.xray;

import org.bukkit.Material;

/** Blocks by position: the world on a server, an array in a test. */
@FunctionalInterface
public interface BlockView {

    /** The block there, or null where nothing may be read: not loaded, or another Folia region's. */
    Material at(int x, int y, int z);
}
