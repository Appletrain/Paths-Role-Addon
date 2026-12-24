package org.agmas.pathsrole.game.roles.paths.equilibrium.reimu;

import io.wifi.starrailexpress.api.NormalRole;
import io.wifi.starrailexpress.api.RoleVisibilityService.InstinctOverride;
import io.wifi.starrailexpress.api.SRERole;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReimuInstinctVisibilityTest {

    private static final SRERole REIMU = new NormalRole(
            ReimuInstinctVisibility.REIMU_ID, 0xFFDC3C3C, false, false, SRERole.MoodType.FAKE, 200, false)
            .setCanUseInstinct(false);

    private static final SRERole CONSPIRATOR = new NormalRole(
            ResourceLocation.fromNamespaceAndPath("noellesroles", "conspirator"),
            0x551A8B, false, true, SRERole.MoodType.FAKE, Integer.MAX_VALUE, true);

    private static final SRERole LOST_KILLER = new NormalRole(
            ResourceLocation.fromNamespaceAndPath("noellesroles", "lost_killer"),
            0xB41E2D, false, true, SRERole.MoodType.FAKE, Integer.MAX_VALUE, false)
            .setCanUseInstinct(false);

    private static final SRERole PUPPETEER = new NormalRole(
            ResourceLocation.fromNamespaceAndPath("noellesroles", "puppeteer"),
            0x8A2BE2, false, false, SRERole.MoodType.FAKE, 100, true)
            .setNeutralForKiller(true)
            .setCanUseInstinct(true);

    private static final SRERole VULTURE = new NormalRole(
            ResourceLocation.fromNamespaceAndPath("noellesroles", "vulture"),
            0xD2691E, false, false, SRERole.MoodType.FAKE, Integer.MAX_VALUE, true)
            .setNeutralForKiller(true)
            .setCanUseInstinct(false);

    private static final SRERole PURE_NEUTRAL = new NormalRole(
            ResourceLocation.fromNamespaceAndPath("noellesroles", "recorder"),
            0x5F9EA0, false, false, SRERole.MoodType.FAKE, 100, true)
            .setNeutrals(true)
            .setCanUseInstinct(true);

    private static final SRERole CIVILIAN = new NormalRole(
            ResourceLocation.fromNamespaceAndPath("starrailexpress", "civilian"),
            0x36E51B, true, false, SRERole.MoodType.REAL, 100, false);

    private static final SRERole VIGILANTE = new NormalRole(
            ResourceLocation.fromNamespaceAndPath("starrailexpress", "vigilante"),
            0x1B8AE5, true, false, SRERole.MoodType.REAL, 100, false)
            .setVigilanteTeam(true);

    @Test
    void conspiratorAndKillerTeamWithInstinctSeeReimuInPinkPurple() {
        InstinctOverride expected = InstinctOverride.color(ReimuInstinctVisibility.REIMU_INSTINCT_COLOR);
        assertEquals(expected, ReimuInstinctVisibility.evaluateForRole(CONSPIRATOR, false, REIMU));
        assertEquals(expected, ReimuInstinctVisibility.evaluateForRole(PUPPETEER, false, REIMU));
        assertEquals(expected, ReimuInstinctVisibility.evaluateForRole(CIVILIAN, true, REIMU));
    }

    @Test
    void killerTeamWithoutInstinctAndPureNeutralsPass() {
        assertEquals(InstinctOverride.pass(), ReimuInstinctVisibility.evaluateForRole(LOST_KILLER, false, REIMU));
        assertEquals(InstinctOverride.pass(), ReimuInstinctVisibility.evaluateForRole(VULTURE, false, REIMU));
        assertEquals(InstinctOverride.pass(), ReimuInstinctVisibility.evaluateForRole(PURE_NEUTRAL, false, REIMU));
    }

    @Test
    void innocentAndVigilanteHideReimuFromInstinct() {
        assertEquals(InstinctOverride.hide(), ReimuInstinctVisibility.evaluateForRole(CIVILIAN, false, REIMU));
        assertEquals(InstinctOverride.hide(), ReimuInstinctVisibility.evaluateForRole(VIGILANTE, false, REIMU));
    }

    @Test
    void nonReimuTargetsAndNullRolesPass() {
        assertEquals(InstinctOverride.pass(), ReimuInstinctVisibility.evaluateForRole(CONSPIRATOR, false, CIVILIAN));
        assertEquals(InstinctOverride.pass(), ReimuInstinctVisibility.evaluateForRole(null, false, REIMU));
        assertEquals(InstinctOverride.pass(), ReimuInstinctVisibility.evaluateForRole(CONSPIRATOR, false, null));
    }

    @Test
    void pathsRulesRegistersReimuInstinctVisibilityAndModRolesSharesColorConstant() throws Exception {
        String prop = System.getProperty("pathsrole.projectDir");
        assertNotNull(prop, "pathsrole.projectDir system property must be set");
        Path root = Path.of(prop).resolve("src/main/java/org/agmas/pathsrole");

        String rulesSrc = Files.readString(root.resolve("PathsRules.java"));
        assertTrue(rulesSrc.contains("ReimuInstinctVisibility.register();"),
                "PathsRules must register ReimuInstinctVisibility");

        String rolesSrc = Files.readString(root.resolve("init/ModRoles.java"));
        assertTrue(rolesSrc.contains("REIMU_INSTINCT_COLOR = ReimuInstinctVisibility.REIMU_INSTINCT_COLOR"),
                "ModRoles must share REIMU_INSTINCT_COLOR with ReimuInstinctVisibility");
        assertTrue(rolesSrc.contains("InstinctType.custom(REIMU_INSTINCT_COLOR)"),
                "ModRoles.REIMU must use REIMU_INSTINCT_COLOR for BeSeenInstinctType");
    }
}
