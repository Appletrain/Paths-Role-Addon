package org.agmas.pathsrole.game.roles.paths.nihility.shion;

import io.wifi.starrailexpress.api.InstinctType;
import io.wifi.starrailexpress.api.NormalRole;
import io.wifi.starrailexpress.api.SRERole;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShionInstinctVisibilityTest {

    @Test
    void shionRoleIsVisibleInKillerInstinctWithDefaultColor() throws Exception {
        String prop = System.getProperty("pathsrole.projectDir");
        assertNotNull(prop, "pathsrole.projectDir system property must be set");
        Path rolesPath = Path.of(prop).resolve("src/main/java/org/agmas/pathsrole/init/ModRoles.java");
        String rolesSrc = Files.readString(rolesPath);

        int shionStart = rolesSrc.indexOf("public static final SRERole SHION =");
        int kiraStart = rolesSrc.indexOf("public static final SRERole KIRA =", shionStart);
        assertTrue(shionStart > 0 && kiraStart > shionStart, "ModRoles must declare SHION before KIRA");

        String shionDecl = rolesSrc.substring(shionStart, kiraStart);
        assertTrue(shionDecl.contains(".setBeSeenInstinctType(InstinctType.NONE, InstinctType.DEFAULT)"),
                "ModRoles.SHION must be visible with default color when killer instinct is on");
        assertFalse(shionDecl.contains(".setBeSeenInstinctType(InstinctType.NONE, InstinctType.NONE)"),
                "ModRoles.SHION must not be hidden from killers when killer instinct is on");
    }

    @Test
    void noneOffDefaultOnInstinctTypeConfiguresToggledStates() throws Exception {
        SRERole shionLike = new NormalRole(
                ResourceLocation.fromNamespaceAndPath("pathsrole", "shion"),
                0xFF7851A9, false, false, SRERole.MoodType.FAKE, -1, false)
                .setBeSeenInstinctType(InstinctType.NONE, InstinctType.DEFAULT);

        Object offType = SRERole.class.getMethod("getToggledOffBeSeenInstinctType").invoke(shionLike);
        Object onType = SRERole.class.getMethod("getToggledOnBeSeenInstinctType").invoke(shionLike);
        assertEquals(InstinctType.NONE, offType);
        assertEquals(InstinctType.DEFAULT, onType);
    }
}
