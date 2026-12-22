package org.agmas.pathsrole.command;

import io.wifi.starrailexpress.cca.AreasWorldComponent.PosWithOrientation;
import net.minecraft.world.phys.AABB;
import org.agmas.pathsrole.util.ForcedReadyAreaStorage;
import org.agmas.pathsrole.util.ForcedSpawnPosStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ForcedAreaCommandTest {
    @AfterEach void clear() {
        ForcedSpawnPosStorage.clear();
        ForcedReadyAreaStorage.clear();
    }

    @Test void repeatedSpawnKeepsOriginalAndReassertsChangesToPositionAndRotation() {
        var original = new PosWithOrientation(1, 2, 3, 0, 0);
        var target = new PosWithOrientation(330, 23, -64, 90, 0);
        assertTrue(ForceSpawnPosCommand.applyIfChanged(original, target));
        for (int tick = 0; tick < 400; tick++) {
            assertFalse(ForceSpawnPosCommand.applyIfChanged(target, new PosWithOrientation(330, 23, -64, 90, 0)));
        }
        assertTrue(ForceSpawnPosCommand.applyIfChanged(original, target));
        assertTrue(ForceSpawnPosCommand.applyIfChanged(target, new PosWithOrientation(330, 23, -64, 90, 1)));
        assertTrue(ForceSpawnPosCommand.applyIfChanged(target, new PosWithOrientation(330, 23, -64, 30, 0)));
        assertSame(original, ForcedSpawnPosStorage.getOriginalSpawnPos());
        ForcedSpawnPosStorage.clear();
        assertTrue(ForceSpawnPosCommand.applyIfChanged(target, target));
        assertSame(target, ForcedSpawnPosStorage.getOriginalSpawnPos());
    }

    @Test void readyAreaComparesBoundsAndPreservesOriginalUntilClear() {
        var original = new AABB(0, 0, 0, 1, 1, 1);
        var area = new AABB(368, 64, -132, 267, 5, -76);
        assertTrue(ForceReadyAreaCommand.applyIfChanged(original, area));
        assertFalse(ForceReadyAreaCommand.applyIfChanged(area, new AABB(267, 5, -76, 368, 64, -132)));
        assertTrue(ForceReadyAreaCommand.applyIfChanged(original, area));
        assertTrue(ForceReadyAreaCommand.applyIfChanged(area, area.move(1, 0, 0)));
        assertSame(original, ForcedReadyAreaStorage.getOriginalReadyArea());
        ForcedReadyAreaStorage.clear();
        assertTrue(ForceReadyAreaCommand.applyIfChanged(area, area));
    }
}
