package org.agmas.pathsrole.item;

import io.wifi.starrailexpress.content.item.api.SREItemProperties;
import io.wifi.starrailexpress.index.TMMSounds;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import java.util.UUID;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoItems;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoEvents;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;


/**
 * 团子变成的刀：
 *  - 不继承上游 SkinableItem/KnifeItem —— 上游 GeneralModelLoadingPlugin 会把所有 SkinableItem 的
 *    builtin/entity 模型换成普通刀皮肤模型，导致 GeckoLib 皮肤粒子刀在背包/手持时消失；
 *  - 改为 Item + GeoItem（GeckoLib 皮肤粒子渲染）+ SREItemProperties.LeftClickHurtable
 *    （允许像上游普通刀一样左键普通近战，不被 PlayerEntityMixin 攻击拦截挡掉）；
 *  - 右键逻辑对齐上游普通小刀：startUsingItem 举刀、UseAnim.SPEAR 与上游刀同款抬刀姿态、
 *    举刀期间不会自动捅人；必须在蓄力满 8 tick 后手动松开右键（releaseUsing）才判定视线 2 格内
 *    存活玩家并一刀致死；刺出一次刀碎、团子进入 200 秒粒子态；
 *  - 如果一直不松手，举满 110 tick 后由原版 completeUsingItem 自动结束（默认 finishUsingItem，
 *    不会触发 releaseUsing，也不会击杀/消耗刀）；
 *  - 潜行 + 右键是丢弃团子（由 DangoEvents.onUseItem 处理）。
 */
public class DangoKnifeItem extends Item implements GeoItem, SREItemProperties.LeftClickHurtable {
    private static final int USE_DURATION = 110;
    private static final int CHARGE_TICKS = 8;
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public DangoKnifeItem(Item.Properties properties) {
        super(properties);
        GeoItem.registerSyncedAnimatable(this);
    }

    /** 团子形态物品不允许进入收纳袋/潜影盒等容器物品，避免脱离持有者保护。 */
    @Override
    public boolean canFitInsideContainerItems() {
        return false;
    }

    /**
     * 服务端防残留：如果团子已经脱离/碎裂/离线，或这把刀被复制到非持有者背包，自动清除物品堆，绝不掉落。
     */
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level == null || level.isClientSide || stack == null || stack.isEmpty()) return;
        if (!(entity instanceof ServerPlayer holder) || holder.isRemoved()) return;
        UUID dangoId = DangoItems.readDangoUuid(stack);
        if (dangoId == null) return;
        if (!DangoItems.isLiveHeldDangoItem(holder, dangoId)) {
            // 只停止“正在使用这把刀”的动作，不能无差别打断持有者正在使用的其他物品
            ItemStack using = holder.getUseItem();
            boolean usingThisStack = holder.isUsingItem()
                    && (using == stack || ItemStack.isSameItemSameComponents(using, stack));
            stack.setCount(0);
            if (usingThisStack) holder.stopUsingItem();
            if (holder.getInventory() != null) holder.getInventory().setChanged();
            if (holder.containerMenu != null) holder.containerMenu.broadcastChanges();
        }
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (DangoItems.readDangoUuid(stack) == null) return InteractionResultHolder.pass(stack);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (stack.getMaxDamage() > 0 && stack.getDamageValue() >= stack.getMaxDamage()) {
            return InteractionResultHolder.pass(stack);
        }
        if (!level.isClientSide) {
            // 与上游 KnifeItem 同款“举刀准备”音效，音量略收一点
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    TMMSounds.ITEM_KNIFE_PREPARE, SoundSource.PLAYERS, 0.55F, 1.0F);
        }
        // 与上游 KnifeItem 相同：自己 startUsingItem 才会进入举刀蓄力状态并驱动 onUseTick / 抬刀动画
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return USE_DURATION;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        // 与上游 KnifeItem 的 method_7853 返回 field_8951（SPEAR）一致：第三人称/第一人称都会把刀举起来
        return UseAnim.SPEAR;
    }

    /**
     * 松手（右键抬起）时才触发捅杀，不在举刀期间逐 tick 自动触发。
     *  - 前 8 tick（0.4 秒）内松手：只放下刀，不击杀；
     *  - 自然举满 110 tick 超时：原版走 completeUsingItem → 默认 finishUsingItem，不调用 releaseUsing，
     *    所以不会击杀，也不会消耗刀；
     *  - 有效松手：timeLeft > 0 且 8 tick ≤ elapsed < 110 tick，沿视线找 2 格内目标并交给
     *    DangoEvents.stabWithDangoKnife 做上游同款校验/结算。
     */
    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (level == null || level.isClientSide || !(entity instanceof ServerPlayer holder)) return;
        if (stack == null || stack.isEmpty()) return;
        if (DangoItems.readDangoUuid(stack) == null) return;
        if (DangoItems.readDangoUuid(holder.getMainHandItem()) == null) return;
        int duration = getUseDuration(stack, holder);
        int elapsed = duration - timeLeft;
        // 手动松手才允许击杀：自然超时不会进入 releaseUsing；这里再排除 timeLeft<=0 / 超出时长等边界
        if (timeLeft <= 0 || elapsed < CHARGE_TICKS || elapsed >= duration) return;
        try {
            ServerPlayer target = findKnifeTarget(holder);
            if (target != null) {
                DangoEvents.stabWithDangoKnife(holder, target);
            }
        } catch (Throwable t) {
            org.agmas.pathsrole.PathsRoleMod.LOGGER.warn("[pathsrole] dango knife release failed holder={}",
                    holder.getUUID(), t);
        }
    }

    /** 和上游普通小刀一致：从眼睛沿视线方向在 2 格内找存活玩家（实心命中盒判定）；兼容创造模式测试目标。 */
    private static ServerPlayer findKnifeTarget(ServerPlayer holder) {
        if (holder == null || holder.isRemoved() || holder.level() == null) return null;
        double reach = DangoEvents.DANGO_KNIFE_REACH;
        Vec3 start = holder.getEyePosition();
        Vec3 look = holder.getViewVector(1.0F);
        Vec3 end = start.add(look.scale(reach));
        AABB box = holder.getBoundingBox().expandTowards(look.scale(reach)).inflate(1.0D);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(holder, start, end, box,
                entity -> entity instanceof ServerPlayer candidate && candidate != holder
                        && DangoEvents.isDangoCombatAlive(candidate), reach * reach);
        return hit != null && hit.getEntity() instanceof ServerPlayer target ? target : null;
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<DangoKnifeItem>(this, "main", 0,
                state -> state.setAndContinue(RawAnimation.begin().thenLoop("idle")))
                .triggerableAnim("materialize", RawAnimation.begin().thenPlay("materialize")));
    }

}
