package org.agmas.pathsrole.content.item;

import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.noellesroles.init.ModEffects;
import org.agmas.pathsrole.init.ModRoles;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public class PeepingEyeItem extends Item {
    public PeepingEyeItem(Properties settings) {
        super(settings);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        if (stack == null) return;
        tooltip.add(Component.translatable("item.pathsrole.peeping_eye.desc").withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("item.pathsrole.peeping_eye.desc2").withStyle(ChatFormatting.GRAY));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player == null || level == null) {
            return InteractionResultHolder.pass(ItemStack.EMPTY);
        }

        ItemStack stack = player.getItemInHand(hand);
        if (stack == null || stack.isEmpty()) {
            return InteractionResultHolder.pass(stack);
        }

        // 旁观/客户端：原来这里返回 fail(ItemStack.EMPTY)，会把玩家手里的物品直接销毁
        if (player.isSpectator() || level.isClientSide) {
            return InteractionResultHolder.pass(stack);
        }

        if (!(player instanceof ServerPlayer serverPlayer) || serverPlayer.getServer() == null) {
            return InteractionResultHolder.pass(stack);
        }

        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
        if (gameWorld == null || !gameWorld.isRunning()) {
            return InteractionResultHolder.pass(stack);
        }
        if (serverPlayer.hasEffect(ModEffects.SAFE_TIME)) {
            return InteractionResultHolder.pass(stack);
        }

        Vec3 eyePos = serverPlayer.getEyePosition();
        Vec3 lookVec = serverPlayer.getLookAngle();
        Vec3 endPos = eyePos.add(lookVec.scale(256));

        // 先把所有「射线能打到的持盾玩家」按距离排序，再逐个做遮挡检测。
        // 原来是先选最近目标再做遮挡：墙后有个近目标时，会永远挡死墙前真正可见的目标。
        record Candidate(ServerPlayer player, double distSqr) {
        }
        List<Candidate> candidates = new ArrayList<>();

        for (ServerPlayer candidate : serverPlayer.getServer().getPlayerList().getPlayers()) {
            if (candidate == null || candidate == serverPlayer) continue;
            if (!candidate.isAlive() || candidate.isSpectator()) continue;
            if (candidate.level() != level) continue;
            if (gameWorld.isRole(candidate, ModRoles.REIMU)) continue;

            SREArmorPlayerComponent candidateArmor = SREArmorPlayerComponent.KEY.get(candidate);
            if (candidateArmor == null || candidateArmor.getArmor() <= 0) continue;

            AABB hitbox = candidate.getBoundingBox().inflate(0.3);
            Optional<Vec3> hit = hitbox.clip(eyePos, endPos);
            if (hit.isPresent()) {
                candidates.add(new Candidate(candidate, eyePos.distanceToSqr(hit.get())));
            }
        }
        candidates.sort(Comparator.comparingDouble(Candidate::distSqr));

        ServerPlayer target = null;
        for (Candidate candidate : candidates) {
            var blockHit = level.clip(new ClipContext(
                    eyePos,
                    candidate.player().getEyePosition(),
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    serverPlayer
            ));
            if (blockHit.getType() == HitResult.Type.BLOCK) {
                continue;
            }
            target = candidate.player();
            break;
        }

        if (target == null) {
            serverPlayer.displayClientMessage(
                    Component.translatable("message.pathsrole.peeping_eye.no_target")
                            .withStyle(ChatFormatting.RED),
                    true
            );
            return InteractionResultHolder.fail(stack);
        }

        SREArmorPlayerComponent armorComp = SREArmorPlayerComponent.KEY.get(target);
        if (armorComp == null) {
            return InteractionResultHolder.fail(stack);
        }
        armorComp.removeArmor(armorComp.getArmor());
        // 定时护盾的剩余 tick 也要清，否则它会自己恢复一层盾
        armorComp.timedArmorTicks = 0;

        stack.consume(1, serverPlayer);

        level.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.0F, 1.0F);

        serverPlayer.displayClientMessage(
                Component.translatable("message.pathsrole.peeping_eye.success", target.getDisplayName())
                        .withStyle(ChatFormatting.GREEN),
                true
        );

        return InteractionResultHolder.success(stack);
    }
}
