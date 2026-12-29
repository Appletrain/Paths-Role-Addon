package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.game.ServerTaskInfoClasses;
import io.wifi.starrailexpress.index.TMMItems;
import io.wifi.starrailexpress.index.tag.TMMItemTags;
import io.wifi.starrailexpress.network.PacketTracker;
import io.wifi.starrailexpress.util.SREItemUtils;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.init.ModItems;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 团子专属的“误杀掉枪”惩罚（唯一实现，严格只作用于团子）。
 *
 * <p>触发边界（两条入口共用同一套判定与执行）：
 * <ul>
 *   <li>击杀入口：{@link DangoKillSettlement#rewardKillerAfterDowningDango} 里，击杀者属于无辜者阵营
 *       （平民 + 警长/治安官类，排除杀手阵营/杀手中立/特殊中立），且被击倒团子当前阵营为
 *       无阵营（{@code FACTION_NONE}）或跟随平民（{@code FACTION_CIVILIAN}）；</li>
 *   <li>枪击入口：{@link DangoEvents} 注册的 {@code AllowShootRevolverDrop} 监听里，同样满足
 *       “无辜者阵营枪击无阵营/平民阵营、未碎裂的团子”。</li>
 * </ul>
 *
 * <p>处罚内容（对齐需求与上游掉枪段，但只保留轻量部分）：
 * <ul>
 *   <li>只掉枪：优先清掉主手真枪，否则从背包/物品栏清一把左轮；掉落后设置 20 秒（400 tick）
 *       拾取延迟；<b>不</b>清空理智、<b>不</b>调用 {@code setThrower}（上游 ItemEntityMixin 会永久禁止
 *       投掷者拾取带投掷者的枪，与“仅 20 秒内不能拾取”冲突）；</li>
 *   <li>保留上游的客户端主手预测清理包（{@code GunDropPayload}）。</li>
 * </ul>
 *
 * <p>防互相污染：
 * <ul>
 *   <li>枪击命中并把团子打进碎裂时，枪击事件与击倒结算会在同一 tick 各调用一次本类；
 *       {@link #PENDING} 以击杀者 UUID + 游戏 tick 去重，保证一次事件只掉一把枪；</li>
 *   <li>枪击入口返回 {@code FALSE} 抑制上游默认掉枪（上游默认会清理智、设置 10 tick 延迟并
 *       {@code setThrower}），改由本类统一执行正确规则；非团子目标一律 {@code PASS}，不影响上游原逻辑；</li>
 *   <li>靶向左轮属于 GUNS 标签但不应被当成真枪掉落，掉枪时会跳过它，只在背包里找真左轮。</li>
 * </ul>
 */
public final class DangoGunDropPenalty {
    private DangoGunDropPenalty() {
    }

    /** 掉落后的拾取锁定时长：20 秒（20 tick/秒）。 */
    private static final int PICKUP_LOCK_TICKS = 20 * 20;

    /** 正在等待下一 tick 执行的掉枪任务：击杀者 UUID → 调度时的游戏 tick。 */
    private static final Map<UUID, Long> PENDING = new ConcurrentHashMap<>();

    /**
     * 服务端判定某玩家是否属于“无辜者阵营”：平民 + 警长/治安官类（{@code isInnocent} 或
     * {@code isVigilanteTeam}），与上游 {@code RoundTextRenderer} / {@code UndeadEntity} 的并集口径一致；
     * 显式排除杀手阵营（含被转化者）、杀手中立与特殊中立，避免角色配置重叠时误判。
     * 必须用服务端角色表，不能用客户端按观察者裁剪过的角色视图。
     */
    public static boolean isInnocentCamp(@Nullable ServerPlayer player) {
        if (player == null || player.isRemoved() || player.isSpectator()) return false;
        if (player.level() == null || player.level().isClientSide()) return false;
        if (!player.isAlive() || player.isDeadOrDying()) return false;
        SREGameWorldComponent game = SREGameWorldComponent.KEY.getNullable(player.level());
        if (game == null || !game.isRunning()) return false;
        SRERole role = game.getRole(player);
        if (role == null) return false;
        if (role.canUseKiller() || role.isKillerTeam() || role.isNeutrals()
                || role.isNeutralForKiller() || role.isNeutralForInnocent()) return false;
        if (game.isKillerTeam(player)) return false;
        return role.isInnocent() || role.isVigilanteTeam();
    }

    /**
     * 被命中的团子是否属于“无阵营（{@code FACTION_NONE}）或跟随平民阵营（{@code FACTION_CIVILIAN}）”。
     * 跟随杀手 / 杀手中立 / 特殊中立的团子一律不算，击杀他们等同于击杀杀手，不进入掉枪惩罚。
     */
    public static boolean isInnocentFactionDango(@Nullable ServerPlayer victim) {
        if (victim == null || victim.isRemoved() || victim.isSpectator()) return false;
        if (victim.level() == null || victim.level().isClientSide()) return false;
        if (!victim.isAlive() || victim.isDeadOrDying()) return false;
        if (!DangoEvents.isActiveDango(victim)) return false;
        DangoPlayerComponent comp = DangoEvents.peek(victim);
        if (comp == null || comp.isReleased()) return false;
        int faction = comp.getFactionKind();
        return faction == DangoPlayerComponent.FACTION_NONE || faction == DangoPlayerComponent.FACTION_CIVILIAN;
    }

    /** 击杀入口判定：无辜者阵营击杀无阵营/平民阵营团子。 */
    public static boolean shouldPenalizeDowning(@Nullable ServerPlayer killer, @Nullable ServerPlayer victim) {
        if (killer == null || victim == null || killer == victim) return false;
        if (killer.level() == null || killer.level().isClientSide()) return false;
        if (victim.level() == null || killer.level() != victim.level()) return false;
        if (killer.isCreative()) return false;
        return isInnocentCamp(killer) && isInnocentFactionDango(victim);
    }

    /**
     * 枪击入口判定：只处理“无辜者阵营持真枪命中未碎裂的无阵营/平民阵营团子”。
     * 靶向左轮、非枪物品、任务/创造/旁观/跨世界/非对局一律返回 false，交回上游默认逻辑。
     */
    public static boolean shouldPenalizeShot(@Nullable ServerPlayer shooter, @Nullable ServerPlayer victim) {
        if (shooter == null || victim == null || shooter == victim) return false;
        if (shooter.isRemoved() || victim.isRemoved()) return false;
        if (shooter.level() == null || shooter.level().isClientSide()) return false;
        if (victim.level() == null || victim.level().isClientSide()) return false;
        if (shooter.level() != victim.level()) return false;
        if (!shooter.isAlive() || shooter.isCreative() || shooter.isSpectator()) return false;
        ItemStack hand = shooter.getMainHandItem();
        if (!hand.is(TMMItemTags.GUNS)) return false;
        if (ModItems.TARGET_REVOLVER != null && hand.is(ModItems.TARGET_REVOLVER)) return false;
        if (!isInnocentFactionDango(victim)) return false;
        DangoPlayerComponent comp = DangoEvents.peek(victim);
        if (comp == null || comp.isReleased()) return false;
        // 已经碎裂倒地的团子不可再被当成活体目标结算掉枪
        if (comp.getPhase() == DangoPlayerComponent.PHASE_CONCUSSION) return false;
        return isInnocentCamp(shooter);
    }

    /** 枪击入口调用：符合条件时调度一次掉枪惩罚。 */
    public static void scheduleForShot(@Nullable ServerPlayer shooter, @Nullable ServerPlayer victim) {
        if (!shouldPenalizeShot(shooter, victim)) return;
        scheduleDrop(shooter);
    }

    /** 击倒结算入口调用：符合条件时调度一次掉枪惩罚（与同一 tick 的枪击入口自动去重）。 */
    public static void scheduleForDowning(@Nullable ServerPlayer killer, @Nullable ServerPlayer victim) {
        if (!shouldPenalizeDowning(killer, victim)) return;
        scheduleDrop(killer);
    }

    private static void scheduleDrop(@Nullable ServerPlayer killer) {
        if (killer == null || killer.isRemoved() || killer.level() == null || killer.level().isClientSide()) return;
        if (!killer.isAlive() || killer.isDeadOrDying() || killer.isSpectator() || killer.isCreative()) return;
        final UUID killerId = killer.getUUID();
        final long now = killer.level().getGameTime();
        Long previous = PENDING.putIfAbsent(killerId, now);
        if (previous != null) {
            // 同一 tick 内已由另一入口调度：两个入口（枪击事件 + 击倒结算）只执行一次
            if (previous == now) return;
            // 极端情况下的过期残留（上一 tick 任务未执行）：允许覆盖
            if (!PENDING.replace(killerId, previous, now)) return;
        }
        boolean scheduled = false;
        try {
            GameUtils.serverAsynTaskLists.add(new ServerTaskInfoClasses.SchedulerTask(1, () -> {
                try {
                    applyDrop(killer);
                } catch (Throwable t) {
                    PathsRoleMod.LOGGER.warn("[pathsrole] dango gun drop penalty failed for {}", killerId, t);
                } finally {
                    PENDING.remove(killerId, now);
                }
            }));
            scheduled = true;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] failed to schedule dango gun drop penalty for {}", killerId, t);
        } finally {
            if (!scheduled) PENDING.remove(killerId, now);
        }
    }

    private static void applyDrop(ServerPlayer killer) {
        if (killer.isRemoved() || killer.level() == null || killer.level().isClientSide()) return;
        if (!killer.isAlive() || killer.isDeadOrDying() || killer.isSpectator() || killer.isCreative()) return;
        boolean dropped = false;
        ItemStack mainHand = killer.getMainHandItem();
        boolean mainIsTargetRevolver = ModItems.TARGET_REVOLVER != null && mainHand.is(ModItems.TARGET_REVOLVER);
        if (mainHand.is(TMMItemTags.GUNS) && !mainIsTargetRevolver) {
            killer.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            dropped = true;
        } else if (SREItemUtils.clearItem(killer, TMMItems.REVOLVER, 1) >= 1) {
            dropped = true;
        }
        if (!dropped) return;
        ItemEntity item = killer.drop(new ItemStack(TMMItems.REVOLVER), false, false);
        if (item != null) {
            item.setPickUpDelay(PICKUP_LOCK_TICKS);
            // 不 setThrower：上游 ItemEntityMixin 会对带投掷者标记的枪永久拒绝原投掷者拾取，
            // 这里只要求掉落后 20 秒内无法拾取，到期后按上游常规拾取规则处理。
        }
        sendGunDropPayloadSafely(killer);
    }

    /** 通知客户端清掉主手枪预测（上游 GunDropPayload 走反射避免编译期强依赖）。 */
    private static void sendGunDropPayloadSafely(ServerPlayer player) {
        try {
            Object payload = Class.forName("io.wifi.starrailexpress.network.original.GunDropPayload")
                    .getDeclaredConstructor().newInstance();
            if (payload instanceof CustomPacketPayload packet) {
                PacketTracker.sendToClient(player, packet);
            }
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.debug("[pathsrole] failed to send GunDropPayload for dango penalty", t);
        }
    }

    /** 清理待执行的掉枪去重记录（对局重置/断线时调用，避免跨局残留）。 */
    public static void clearPending(@Nullable UUID playerId) {
        if (playerId != null) {
            PENDING.remove(playerId);
        }
    }

    public static void clearAll() {
        PENDING.clear();
    }
}
