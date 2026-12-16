package org.agmas.pathsrole.mixin.client;

import io.wifi.starrailexpress.client.gui.TrainHudChrome;
import io.wifi.utils.client.betterrender.FakeGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 紫苑（负金币/负债）渲染适配：SRE 5.0 统一由 {@link TrainHudChrome.RollingBalanceModel} 绘制余额，
 * 其内部将负值截断为 0；此处在 {@code target < 0} 时改绘红色负债文本（同时覆盖常驻 HUD 与背包商店）。
 */
@Mixin(TrainHudChrome.RollingBalanceModel.class)
public class MoneyRendererHudMixin {

    @Shadow
    private double target;

    @Inject(method = "getWidth(Lnet/minecraft/client/gui/Font;)I", at = @At("HEAD"), cancellable = true)
    private void pathsrole$getDebtWidth(Font font, CallbackInfoReturnable<Integer> cir) {
        if (this.target < 0.0) {
            String debtText = Component.translatable("hud.pathsrole.money_debt", -(int) this.target).getString();
            cir.setReturnValue(font.width(debtText));
        }
    }

    @Inject(method = "renderFake(Lnet/minecraft/client/gui/Font;Lio/wifi/utils/client/betterrender/FakeGuiGraphics;IIIIF)V",
            at = @At("HEAD"), cancellable = true)
    private void pathsrole$renderDebtFake(
            Font font, FakeGuiGraphics g, int rightIconX, int y,
            int digitColor, int iconColor, float delta, CallbackInfo ci) {
        if (this.target < 0.0) {
            ci.cancel();
            String debtText = Component.translatable("hud.pathsrole.money_debt", -(int) this.target).getString();
            int textWidth = font.width(debtText);
            g.drawString(font, debtText, rightIconX - textWidth, y, 0xFFFF5555, true);
        }
    }

    @Inject(method = "renderReal(Lnet/minecraft/client/gui/Font;Lnet/minecraft/client/gui/GuiGraphics;IIIIF)V",
            at = @At("HEAD"), cancellable = true)
    private void pathsrole$renderDebtReal(
            Font font, GuiGraphics g, int rightIconX, int y,
            int digitColor, int iconColor, float delta, CallbackInfo ci) {
        if (this.target < 0.0) {
            ci.cancel();
            String debtText = Component.translatable("hud.pathsrole.money_debt", -(int) this.target).getString();
            int textWidth = font.width(debtText);
            g.drawString(font, debtText, rightIconX - textWidth, y, 0xFFFF5555, true);
        }
    }
}
