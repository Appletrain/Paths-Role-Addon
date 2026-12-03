package org.agmas.pathsrole.mixin;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.client.gui.HudMoodRenderer;
import io.wifi.utils.client.betterrender.FakeGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.resources.ResourceLocation;
import org.agmas.pathsrole.init.ModRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = {HudMoodRenderer.class})
public class HudMoodRendererMixin {

    private static final ResourceLocation MOOD_REIMU = ResourceLocation.fromNamespaceAndPath("pathsrole", "hud/mood_reimu");
    private static final ResourceLocation MOOD_PIG = ResourceLocation.fromNamespaceAndPath("pathsrole", "hud/mood_pig");

    @Redirect(method = "renderCivilian",
              at = @At(value = "INVOKE",
                       target = "Lio/wifi/utils/client/betterrender/FakeGuiGraphics;blitSprite(Lnet/minecraft/resources/ResourceLocation;IIII)V"),
              require = 0)
    private static void redirectCivilianMoodSprite(FakeGuiGraphics instance, ResourceLocation sprite, int x, int y, int width, int height,
                                                    Font textRenderer, FakeGuiGraphics context, float prevMood, int color, SRERole role) {
        if (instance == null) {
            return;
        }
        ResourceLocation finalSprite = sprite;
        if (sprite != null) {
            ResourceLocation customSprite = getCustomMoodSprite(role, sprite);
            if (customSprite != null && !customSprite.equals(sprite)) {
                finalSprite = customSprite;
            }
        }
        if (finalSprite != null) {
            instance.blitSprite(finalSprite, x, y, width, height);
        }
    }

    @Redirect(method = "renderKiller",
              at = @At(value = "INVOKE",
                       target = "Lio/wifi/utils/client/betterrender/FakeGuiGraphics;blitSprite(Lnet/minecraft/resources/ResourceLocation;IIII)V"),
              require = 0)
    private static void redirectKillerMoodSprite(FakeGuiGraphics instance, ResourceLocation sprite, int x, int y, int width, int height,
                                                  Font textRenderer, FakeGuiGraphics context, int color, SRERole role) {
        if (instance == null) {
            return;
        }
        ResourceLocation finalSprite = sprite;
        boolean isCustom = false;
        if (sprite != null) {
            ResourceLocation customSprite = getCustomMoodSprite(role, sprite);
            if (customSprite != null && !customSprite.equals(sprite)) {
                finalSprite = customSprite;
                isCustom = true;
            }
        }
        if (finalSprite == null) {
            return;
        }
        if (isCustom) {
            int scaledWidth = width * 2;
            int scaledHeight = height * 2;
            int cx = x - (scaledWidth - width) / 2;
            int cy = y - (scaledHeight - height) / 2;
            instance.blitSprite(finalSprite, cx, cy, scaledWidth, scaledHeight);
        } else {
            instance.blitSprite(finalSprite, x, y, width, height);
        }
    }

    private static ResourceLocation getCustomMoodSprite(SRERole role, ResourceLocation defaultSprite) {
        if (role == null || defaultSprite == null) {
            return defaultSprite;
        }
        ResourceLocation roleId = role.identifier();
        if (roleId == null) {
            return defaultSprite;
        }
        if (ModRoles.REIMU != null && roleId.equals(ModRoles.REIMU.identifier())) {
            return MOOD_REIMU;
        }
        if (ModRoles.PIG != null && roleId.equals(ModRoles.PIG.identifier())) {
            return MOOD_PIG;
        }
        return defaultSprite;
    }
}