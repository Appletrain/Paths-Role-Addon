package org.agmas.pathsrole.mixin;

import io.wifi.starrailexpress.network.original.GunShootPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.agmas.pathsrole.content.item.TargetRevolverItem;
import org.agmas.pathsrole.init.ModItems;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(GunShootPayload.Receiver.class)
public class TargetRevolverGunShootMixin {

    @Inject(
            method = "receive(Lio/wifi/starrailexpress/network/original/GunShootPayload;Lnet/fabricmc/fabric/api/networking/v1/ServerPlayNetworking$Context;)V",
            at = @At("HEAD"),
            cancellable = true)
    private void blockTargetRevolverOnNonHunter(GunShootPayload payload, ServerPlayNetworking.Context context, CallbackInfo ci) {
        ServerPlayer player = context.player();
        if (player == null) {
            return;
        }
        ItemStack mainHandStack = player.getMainHandItem();
        if (!mainHandStack.is(ModItems.TARGET_REVOLVER)) {
            return;
        }

        UUID hunterUUID = TargetRevolverItem.getHunterUUID(mainHandStack);
        if (hunterUUID == null) {
            ci.cancel();
            return;
        }
        if (mainHandStack.isDamageableItem() && mainHandStack.getDamageValue() >= mainHandStack.getMaxDamage()) {
            ci.cancel();
            return;
        }
        if (payload.target() == -1) {
            return;
        }

        Entity hitEntity = player.serverLevel().getEntity(payload.target());
        if (hitEntity instanceof ServerPlayer targetPlayer && !targetPlayer.getUUID().equals(hunterUUID)) {
            player.displayClientMessage(
                    Component.translatable("message.pathsrole.target_revolver.wrong_target")
                            .withStyle(ChatFormatting.RED),
                    true);
            ci.cancel();
        }
    }
}