package de.raindancer.core.ui.identity;

import de.raindancer.core.CoreConfig;
import de.raindancer.core.moderation.vanish.Vanish;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Whether somebody sees the name above their own head: what the server says, until they say otherwise. */
class OwnNametagTest {

    private final Nametags nametags = new Nametags(mock(Plugin.class), mock(Identities.class), mock(Vanish.class));
    private final Player player = mock(Player.class);
    private final PersistentDataContainer data = mock(PersistentDataContainer.class);

    @BeforeEach
    void setUp() {
        when(player.getPersistentDataContainer()).thenReturn(data);
    }

    @Test
    @DisplayName("seen as before, until the server switches it off")
    void theServerDecides() {
        assertThat(CoreConfig.DEFAULTS.ownNametag()).isTrue();
        assertThat(nametags.ownName().isOn(player)).isTrue();

        nametags.ownByDefault(() -> false);

        assertThat(nametags.ownName().isOn(player)).isFalse();
    }

    @Test
    @DisplayName("a player's own choice outlasts the server's")
    void thePlayerMayDiffer() {
        nametags.ownByDefault(() -> false);
        when(data.get(eq(nametags.ownName().key()), any(PersistentDataType.class))).thenReturn(true);

        assertThat(nametags.ownName().isOn(player)).isTrue();
    }
}
