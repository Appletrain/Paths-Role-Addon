package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.agmas.pathsrole.PathsRoleMod;
import org.jetbrains.annotations.Nullable;

/**
 * 团子“被击倒 → 100s 碎裂状态”的唯一生命周期入口。
 *
 * 所有致死来源（上游 BEFORE_KILL 处死/强制处死/出界、ALLOW_DAMAGE 致命伤、RoleCombatHooks.allowDeath*）
 * 都必须走 {@link #down(ServerPlayer, ServerPlayer, ResourceLocation)}：
 *  - 状态转移由 {@link DangoPlayerComponent#startConcussion(ServerPlayer)} 返回 boolean 保证幂等，
 *    同一 tick 多次伤害/处死只会成功一次，击杀奖励不会重复补发；
 *  - 只有真正发生了 NORMAL/READY/其它阶段 → CONCUSSION 转移时才补发击杀结算；
 *  - 任何结算异常只记 WARN，不影响团子进入碎裂状态。
 */
public final class DangoLifecycle {
    /** 团子被致命攻击击中并进入碎裂状态时，掉落原版粘液球的概率（百分比）。 */
    public static final int CONCUSSION_SLIME_BALL_CHANCE_PERCENT = 1;
    /** 触发时掉落的原版粘液球数量。 */
    public static final int CONCUSSION_SLIME_BALL_COUNT = 3;

    private DangoLifecycle() {
    }

    /**
     * 碎裂状态掉落：仅在本次调用真的把团子从非碎裂阶段打入碎裂状态后掷一次 1% 概率，
     * 命中则在其位置掉落 3 个原版粘液球。仅服务端执行；异常只告警，不影响碎裂/击杀结算。
     */
    private static void rollConcussionSlimeBallDrop(@Nullable ServerPlayer victim) {
        try {
            if (victim == null || victim.isRemoved() || victim.level() == null || victim.level().isClientSide()) return;
            if (victim.getRandom().nextInt(100) >= CONCUSSION_SLIME_BALL_CHANCE_PERCENT) return;
            ItemStack slimeBalls = new ItemStack(Items.SLIME_BALL, CONCUSSION_SLIME_BALL_COUNT);
            if (slimeBalls.isEmpty()) return;
            victim.drop(slimeBalls, false, false);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("Failed to drop concussion slime balls for dango {}",
                    victim != null ? victim.getUUID() : null, t);
        }
    }

    /**
     * 把团子击倒进碎裂状态，并在发生真实转移时补发击杀结算。
     *
     * @param victim 团子玩家（必须是对局运行中、当前角色仍为团子）
     * @param killer 击杀者，可为空（环境伤害/强制处决）
     * @param reason 死亡原因，可为空
     * @return 是否真的发生了碎裂状态转移
     */
    public static boolean down(@Nullable ServerPlayer victim, @Nullable ServerPlayer killer,
                               @Nullable ResourceLocation reason) {
        if (victim == null || victim.isRemoved() || victim.level() == null || victim.level().isClientSide()) return false;
        if (victim.isSpectator() || victim.isDeadOrDying() || !victim.isAlive()) return false;
        if (!DangoEvents.isActiveDango(victim)) return false;
        DangoPlayerComponent comp = DangoEvents.peek(victim);
        if (comp == null || comp.isReleased()) return false;
        if (!comp.startConcussion(victim)) {
            // 已经处于碎裂状态：忽略重复处死/重复伤害，不重复结算奖励
            PathsRoleMod.LOGGER.debug("Ignored duplicate downing request for dango {} (reason={})",
                    victim.getUUID(), reason);
            return false;
        }
        // 进入碎裂状态后按 1% 概率掉落 3 个粘液球（幂等：重复伤害不会再次进入这里）
        rollConcussionSlimeBallDrop(victim);
        if (killer != null && killer != victim) {
            try {
                DangoKillSettlement.rewardKillerAfterDowningDango(killer, victim, reason);
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("Failed to settle dango downing reward for {} -> {}",
                        killer.getUUID(), victim.getUUID(), t);
            }
        }
        return true;
    }
}
