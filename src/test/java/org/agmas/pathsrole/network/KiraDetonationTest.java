package org.agmas.pathsrole.network;

import java.util.UUID;
import org.agmas.pathsrole.game.roles.paths.elation.kira.KiraPlayerComponent;
import org.junit.jupiter.api.Test;
import static org.agmas.pathsrole.network.KiraC2SPacket.*;
import static org.junit.jupiter.api.Assertions.*;

class KiraDetonationTest {
    @Test
    void onlyAnExplicitZeroUuidCanDetonateAll() {
        UUID actor = UUID.randomUUID();
        var single = new KiraC2SPacket(UUID.randomUUID(), ACTION_DETONATE);
        assertEquals(Detonation.SINGLE, single.resolveDetonation(actor, true));
        assertEquals(Detonation.INVALID, single.resolveDetonation(actor, false));
        assertEquals(Detonation.INVALID, new KiraC2SPacket(actor, ACTION_DETONATE).resolveDetonation(actor, true));
        assertEquals(Detonation.INVALID, new KiraC2SPacket(null, ACTION_DETONATE).resolveDetonation(actor, false));
        assertEquals(Detonation.INVALID, new KiraC2SPacket(ALL_TARGETS, ACTION_MARK).resolveDetonation(actor, false));
        assertEquals(Detonation.ALL, new KiraC2SPacket(new UUID(0, 0), ACTION_DETONATE).resolveDetonation(actor, false));
    }

    @Test
    void existingDetonationBalanceRemainsTenSeconds() {
        assertEquals(200, KiraPlayerComponent.DETONATE_COOLDOWN_TICKS);
    }
}
