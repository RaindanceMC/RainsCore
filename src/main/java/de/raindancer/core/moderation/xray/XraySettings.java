package de.raindancer.core.moderation.xray;

import java.util.Set;

/**
 * @param veinsPerTenChunks how many bait veins clients are shown; 0 for none
 * @param ores              what counts as worth cheating for
 * @param halfLifeDays      how fast evidence wears off
 */
public record XraySettings(boolean enabled, int veinsPerTenChunks, Set<OreKind> ores, double halfLifeDays) {

    public static final XraySettings DEFAULTS =
            new XraySettings(true, 15, Set.of(OreKind.DIAMOND, OreKind.ANCIENT_DEBRIS), 14);

    public XraySettings {
        ores = Set.copyOf(ores);
    }
}
