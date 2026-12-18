package org.agmas.pathsrole.content.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.nihility.shion.ShionEvents;
import org.agmas.pathsrole.game.roles.paths.nihility.shion.ShionPlayerComponent;
import org.agmas.pathsrole.init.ModRoles;
import org.agmas.pathsrole.network.BowlAlmsOpenPayload;

public class BowlBlock extends Block {

    public BowlBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                Player player, BlockHitResult hitResult) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (player.isSpectator()) return InteractionResult.PASS;
        if (!(player instanceof ServerPlayer sp)) {
            return InteractionResult.PASS;
        }

        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(sp.serverLevel());
        if (gameWorld == null || !gameWorld.isRunning()) {
            return InteractionResult.SUCCESS;
        }

        // 非紫苑（且非创造）的玩家右键碗：打开施舍界面
        if (!gameWorld.isRole(sp, ModRoles.SHION) && !sp.isCreative()) {
            ServerPlayer owner = ShionEvents.findSittingBowlOwner(sp.serverLevel(), pos);
            if (owner == null || owner == sp) {
                return InteractionResult.SUCCESS;
            }
            ShionPlayerComponent ownerComp = PathsroleComponents.getShionComponent(owner);
            if (ownerComp == null || !ownerComp.isSitting() || !pos.equals(ownerComp.getPlacedBowlPos())) {
                return InteractionResult.SUCCESS;
            }
            if (!PlayerParticipation.isActive(sp) || !PlayerParticipation.isActive(owner)) {
                return InteractionResult.SUCCESS;
            }
            if (!ownerComp.canBegTarget(sp.getUUID())) {
                int perPlayerCd = ownerComp.getPerPlayerBegCooldown(sp.getUUID());
                int remaining = (perPlayerCd > 0 ? perPlayerCd : ownerComp.getBegCooldown()) / 20;
                sp.displayClientMessage(
                        Component.translatable("message.pathsrole.shion.beg_cooldown", remaining)
                                .withStyle(ChatFormatting.RED),
                        true);
                return InteractionResult.SUCCESS;
            }
            ServerPlayNetworking.send(sp, new BowlAlmsOpenPayload(owner.getUUID(), owner.getName().getString(), pos));
            return InteractionResult.SUCCESS;
        }

        ShionPlayerComponent comp = PathsroleComponents.getShionComponent(sp);
        if (comp == null) return InteractionResult.PASS;

        if (comp.isSitting()) {
            return InteractionResult.SUCCESS;
        }

        if (comp.getBowlCooldown() > 0) {
            int remaining = comp.getBowlCooldown() / 20;
            sp.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.bowl_cooldown", remaining)
                            .withStyle(ChatFormatting.RED),
                    true);
            return InteractionResult.SUCCESS;
        }

        // 只有这个碗的主人（placedBowlPos 指向它）才能主动收碗
        if (comp.getPlacedBowlPos() == null || !comp.getPlacedBowlPos().equals(pos)) {
            sp.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.bowl_not_yours")
                            .withStyle(ChatFormatting.RED),
                    true);
            return InteractionResult.SUCCESS;
        }

        // Abnormal state, remove bowl
        level.removeBlock(pos, false);
        comp.setPlacedBowlPos(null);
        comp.setBowlCooldown(200);
        sp.displayClientMessage(
                Component.translatable("message.pathsrole.shion.bowl_not_yours")
                        .withStyle(ChatFormatting.RED),
                true);
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos,
                            BlockState newState, boolean moved) {
        if (!level.isClientSide && !state.is(newState.getBlock())) {
            for (Player p : level.players()) {
                ShionPlayerComponent comp = PathsroleComponents.getShionComponent(p);
                if (comp != null && comp.isSitting()
                        && comp.getPlacedBowlPos() != null
                        && comp.getPlacedBowlPos().equals(pos)) {
                    comp.stopBowlSitting();
                    // 拆碗后必须把姿态复位，否则玩家会一直保持坐姿、相机卡在低处
                    p.setPose(net.minecraft.world.entity.Pose.STANDING);
                    p.removeEffect(MobEffects.GLOWING);
                    if (p instanceof ServerPlayer sp) {
                        sp.displayClientMessage(
                                Component.translatable("message.pathsrole.shion.bowl_broken")
                                        .withStyle(ChatFormatting.RED),
                                true);
                    }
                }
            }
        }
        super.onRemove(state, level, pos, newState, moved);
    }
}