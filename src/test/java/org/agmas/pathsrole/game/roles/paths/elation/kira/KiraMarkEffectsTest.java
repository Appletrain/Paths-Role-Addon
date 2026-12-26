package org.agmas.pathsrole.game.roles.paths.elation.kira;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class KiraMarkEffectsTest {
    private final KiraMarkEffects effects = new KiraMarkEffects();
    private final UUID target = UUID.randomUUID();
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();

    @Test
    void removingLastMarkHandsVoiceBackToOtherRules() {
        assertFalse(effects.release(first, target));
        assertFalse(effects.isMuted(target));
        effects.mark(first, target);
        effects.mark(second, target);
        assertTrue(effects.isMuted(target));
        assertFalse(effects.isMuted(first));
        effects.release(first, target);
        assertTrue(effects.isMuted(target));
        effects.release(second, target);
        assertFalse(effects.isMuted(target));
    }

    @Test
    void onlyTheFinalAutomaticOwnerCanRemoveJeb() {
        effects.mark(first, target);
        effects.mark(second, target);
        effects.claimJeb(first, target, false);
        effects.claimJeb(second, target, true);
        assertFalse(effects.release(first, target));
        assertTrue(effects.release(second, target));
        assertFalse(effects.release(second, target));
    }

    @Test
    void existingOrManuallyReplacedJebSurvivesMarkCleanup() {
        effects.mark(first, target);
        effects.claimJeb(first, target, true);
        assertFalse(effects.release(first, target));
        effects.mark(first, target);
        effects.claimJeb(first, target, false);
        effects.manualJebChange(target);
        assertFalse(effects.release(first, target));
        effects.mark(first, target);
        effects.clear();
        assertFalse(effects.isMuted(target));
    }
}
