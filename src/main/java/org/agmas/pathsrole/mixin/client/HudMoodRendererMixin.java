package org.agmas.pathsrole.mixin.client;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.client.gui.HudMoodRenderer;
import io.wifi.utils.client.betterrender.FakeGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.resources.ResourceLocation;
import org.agmas.pathsrole.init.ModRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HudMoodRenderer.class)
public abstract class HudMoodRendererMixin {

    @Unique
    private static final ResourceLocation MOOD_REIMU = ResourceLocation.fromNamespaceAndPath("pathsrole", "hud/mood_reimu");
    @Unique
    private static final ResourceLocation MOOD_PIG = ResourceLocation.fromNamespaceAndPath("pathsrole", "hud/mood_pig");

    @Inject(method = "renderCivilian(Lnet/minecraft/client/gui/Font;Lio/wifi/utils/client/betterrender/FakeGuiGraphics;"
            + "FILio/wifi/starrailexpress/api/SRERole;)V", at = @At("TAIL"))
    private static void pathsrole$civilianMoodIcon(Font font, FakeGuiGraphics context, float prevMood,
                                                  int color, SRERole role, CallbackInfo ci) {
        pathsrole$drawMoodIcon(context, role);
    }

    @Inject(method = "renderKiller(Lnet/minecraft/client/gui/Font;Lio/wifi/utils/client/betterrender/FakeGuiGraphics;"
            + "ILio/wifi/starrailexpress/api/SRERole;)V", at = @At("TAIL"))
    private static void pathsrole$killerMoodIcon(Font font, FakeGuiGraphics context, int color, SRERole role,
                                                CallbackInfo ci) {
        pathsrole$drawMoodIcon(context, role);
    }

    @Unique
    private static void pathsrole$drawMoodIcon(FakeGuiGraphics context, SRERole role) {
        if (role == null) {
            return;
        }
        ResourceLocation sprite;
        if (ModRoles.REIMU_ID.equals(role.identifier())) {
            sprite = MOOD_REIMU;
        } else if (ModRoles.PIG_ID.equals(role.identifier())) {
            sprite = MOOD_PIG;
        } else {
            return;
        }
        int left = HudMoodRenderer.BASE_LEFT_X + 4;
        int top = HudMoodRenderer.BASE_TOP_Y + 4;
        context.fill(left, top, left + 14, top + 14, 0xFF060A14);
        context.blitSprite(sprite, left, top, 14, 14);
    }
}
