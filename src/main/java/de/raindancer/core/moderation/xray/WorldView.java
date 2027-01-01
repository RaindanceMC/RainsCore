package de.raindancer.core.moderation.xray;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;

/** The live world, never loading a chunk or reading one that belongs to another Folia region. For one event only. */
final class WorldView implements BlockView {

    private final World world;
    private final int bottom;
    private final int top;
    private int chunkX = Integer.MIN_VALUE;
    private int chunkZ;
    private boolean readable;

    WorldView(World world) {
        this.world = world;
        this.bottom = world.getMinHeight();
        this.top = world.getMaxHeight();
    }

    @Override
    public Material at(int x, int y, int z) {
        if (y < bottom || y >= top) {
            return Material.BEDROCK;
        }
        if (x >> 4 != chunkX || z >> 4 != chunkZ) {
            chunkX = x >> 4;
            chunkZ = z >> 4;
            readable = world.isChunkLoaded(chunkX, chunkZ) && Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ);
        }
        return readable ? world.getType(x, y, z) : null;
    }
}
