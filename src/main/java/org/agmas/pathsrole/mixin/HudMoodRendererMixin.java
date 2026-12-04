package org.agmas.pathsrole.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.client.gui.HudMoodRenderer;
import io.wifi.utils.client.betterrender.FakeGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.resources.ResourceLocation;
import org.agmas.pathsrole.init.ModRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 心情 HUD 的图标替换（灵梦 / 猪）。
 * <p>原来用的是 {@code @Redirect}，它对同一个调用点是排他的：只要另一个模组也在
 * 同一个 {@code blitSprite} 上用 {@code @Redirect}，两者必然有一个应用失败。
 * 改用 MixinExtras 的 {@code @WrapOperation}，可以和其他模组的改写叠加。
 */
@Mixin(value = {HudMoodRenderer.class})
public class HudMoodRendererMixin {

    private static final ResourceLocation MOOD_REIMU = ResourceLocation.fromNamespaceAndPath("pathsrole", "hud/mood_reimu");
    private static final ResourceLocation MOOD_PIG = ResourceLocation.fromNamespaceAndPath("pathsrole", "hud/mood_pig");

    @WrapOperation(method = "renderCivilian",
            at = @At(value = "INVOKE",
                    target = "Lio/wifi/utils/client/betterrender/FakeGuiGraphics;blitSprite(Lnet/minecraft/resources/ResourceLocation;IIII)V"),
            require = 0)
    private static void wrapCivilianMoodSprite(FakeGuiGraphics instance, ResourceLocation sprite,
                                               int x, int y, int width, int height,
                                               Operation<Void> original,
                                               Font textRenderer, FakeGuiGraphics context, float prevMood,
                                               int color, SRERole role) {
        ResourceLocation finalSprite = sprite;
        if (sprite != null) {
            ResourceLocation customSprite = getCustomMoodSprite(role, sprite);
            if (customSprite != null && !customSprite.equals(sprite)) {
                finalSprite = customSprite;
            }
        }
        if (finalSprite == null) {
            return;
        }
        original.call(instance, finalSprite, x, y, width, height);
    }

    @WrapOperation(method = "renderKiller",
            at = @At(value = "INVOKE",
                    target = "Lio/wifi/utils/client/betterrender/FakeGuiGraphics;blitSprite(Lnet/minecraft/resources/ResourceLocation;IIII)V"),
            require = 0)
    private static void wrapKillerMoodSprite(FakeGuiGraphics instance, ResourceLocation sprite,
                                             int x, int y, int width, int height,
                                             Operation<Void> original,
                                             Font textRenderer, FakeGuiGraphics context, int color, SRERole role) {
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
            original.call(instance, finalSprite, cx, cy, scaledWidth, scaledHeight);
        } else {
            original.call(instance, finalSprite, x, y, width, height);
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
