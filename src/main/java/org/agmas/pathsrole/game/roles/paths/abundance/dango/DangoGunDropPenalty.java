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
 * 团子专属的“误杀掉枪”独立惩罚（唯一实现，严格只作用于团子，不算小脑惩罚）。
 *
 * <p>触发边界：
 * <ul>
 *   <li>惩罚唯一触发点：{@link DangoKillSettlement#rewardKillerAfterDowningDango} 在
 *       {@link DangoLifecycle#down} 确认团子真正进入碎裂状态（{@code PHASE_CONCUSSION}）之后调用；
 *       未致死命中、假枪、被格挡/免疫等没有让团子进入碎裂的攻击一律不触发。</li>
 *   <li>条件：击杀者属于无辜者阵营（平民 + 警长/治安官类，排除杀手阵营、杀手中立、特殊中立与中立），
 *       且被击倒团子当前阵营为无阵营（{@code FACTION_NONE}）或跟随平民（{@code FACTION_CIVILIAN}）。</li>
 *   <li>枪击入口（{@link DangoEvents} 注册的 {@code AllowShootRevolverDrop}）只负责抑制上游默认的
 *       提前掉枪（上游会清理智、10 tick 锁定并 {@code setThrower} 永久禁止投掷者拾取），
 *       不在枪击当下执行惩罚；是否真正击杀以团子是否进入碎裂为准，统一由击倒结算触发一次。</li>
 * </ul>
 *
 * <p>处罚内容（只保留轻量部分）：
 * <ul>
 *   <li>只掉一把枪：优先清掉主手真枪，否则从背包/物品栏清一把左轮；掉落后设置 40 秒（800 tick）
 *       拾取延迟；<b>不</b>修改其他状态、<b>不</b>调用 {@code setThrower}（上游
 *       ItemEntityMixin 会永久禁止投掷者拾取带投掷者的枪，与“仅 40 秒内不能拾取”冲突）；</li>
 *   <li>清空击杀者理智（{@code SREPlayerMoodComponent.setMood(0)}，与上游掉枪后果对齐）；</li>
 *   <li>保留上游的客户端主手预测清理包（{@code GunDropPayload}）。</li>
 * </ul>
 *
 * <p>不算小脑惩罚：本机制不触发 {@code OnTeammateKilledTeammate} / {@code shot_innocent} 处死，
 * 并清理小脑次数模组（{@code western_cowboy} / train-double-kghua）在 {@code OnPlayerKilledPlayer}
 * 中为本次误杀预记的待结算项，确保即使团子跟随无辜者阵营也不计入小脑次数或被脑统计。
 *
 * <p>防互相污染：
 * <ul>
 *   <li>{@link #PENDING} 以击杀者 UUID + 游戏 tick 去重，保证同一 tick/重复调用只执行一次掉枪；</li>
 *   <li>枪击入口返回 {@code FALSE} 抑制上游默认掉枪时只针对未碎裂的无阵营/平民团子；
 *       非团子目标一律 {@code PASS}，不影响上游原逻辑；</li>
 *   <li>靶向左轮属于 GUNS 标签但不应被当成真枪掉落，掉枪时会跳过它，只在背包里找真左轮。</li>
 * </ul>
 */
public final class DangoGunDropPenalty {
    private DangoGunDropPenalty() {
    }

    /** 掉落后的拾取锁定时长：40 秒（20 tick/秒）。 */
    private static final int PICKUP_LOCK_TICKS = 20 * 40;

    /** 小脑次数模组的可选内部记录类：未安装该模组时静默跳过，不形成编译期依赖。 */
    private static final String CEREBELLUM_PENDING_CLASS = "com.kghua.npcai.player.PlayerPendingTracker";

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

    /**
     * 独立的“无辜者击杀无阵营/平民团子”场景判定（不含创造模式等执行门槛）。
     * 供击倒结算使用：真正进入碎裂后执行掉枪惩罚；并且无论是否实际掉枪（如创造模式），
     * 都不触发小脑误杀事件、不记为小脑惩罚。
     */
    public static boolean isInnocentDowningPenaltyScenario(@Nullable ServerPlayer killer, @Nullable ServerPlayer victim) {
        if (killer == null || victim == null || killer == victim) return false;
        if (killer.level() == null || killer.level().isClientSide()) return false;
        if (victim.level() == null || killer.level() != victim.level()) return false;
        return isInnocentCamp(killer) && isInnocentFactionDango(victim);
    }

    /** 击杀入口判定：无辜者阵营真正击杀（进入碎裂）无阵营/平民阵营团子后执行掉枪惩罚。 */
    public static boolean shouldPenalizeDowning(@Nullable ServerPlayer killer, @Nullable ServerPlayer victim) {
        if (!isInnocentDowningPenaltyScenario(killer, victim)) return false;
        return !killer.isCreative();
    }

    /**
     * 枪击入口判定：只决定是否接管并抑制上游默认掉枪，不在枪击当下执行惩罚。
     * 仅处理“无辜者阵营持真枪命中未碎裂的无阵营/平民阵营团子”；
     * 靶向左轮、非枪物品、任务/创造/旁观/跨世界/非对局一律返回 false，交回上游默认逻辑。
     * 真正是否惩罚由击倒结算在团子进入碎裂状态后判定：未致死/假枪命中不会掉枪。
     */
    public static boolean shouldSuppressUpstreamShotDrop(@Nullable ServerPlayer shooter, @Nullable ServerPlayer victim) {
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
        // 已经碎裂倒地的团子不可再被当成活体目标处理
        if (comp.getPhase() == DangoPlayerComponent.PHASE_CONCUSSION) return false;
        return isInnocentCamp(shooter);
    }

    /** 击倒结算入口调用：仅在真正进入碎裂状态后调度，符合条件时执行一次掉枪惩罚。 */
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
        if (dropped) {
            ItemEntity item = killer.drop(new ItemStack(TMMItems.REVOLVER), false, false);
            if (item != null) {
                item.setPickUpDelay(PICKUP_LOCK_TICKS);
                // 不 setThrower：上游 ItemEntityMixin 会对带投掷者标记的枪永久拒绝原投掷者拾取，
                // 这里只要求掉落后 40 秒内无法拾取，到期后按上游常规拾取规则处理。
            }
            sendGunDropPayloadSafely(killer);
        }
        // 清空理智是独立惩罚的一部分，与是否找到枪无关；此机制不算小脑惩罚。
        clearMood(killer);
    }

    /** 清空击杀者理智（上游 SREPlayerMoodComponent.setMood(0)），失败只记调试日志，不影响掉枪。 */
    private static void clearMood(ServerPlayer killer) {
        try {
            Object moodKey = DangoUpstream.readStaticField("io.wifi.starrailexpress.cca.SREPlayerMoodComponent", "KEY");
            Object mood = DangoUpstream.invokeUpstream(moodKey, "get", killer);
            if (mood != null) DangoUpstream.invokeUpstream(mood, "setMood", 0.0F);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.debug("[pathsrole] failed to clear mood for dango gun drop penalty", t);
        }
    }

    /**
     * 过滤“小脑次数”模组（{@code western_cowboy} / train-double-kghua）的误杀统计：
     * 该模组在 {@code OnPlayerKilledPlayer} 中会把“好人击杀好人”记入待结算的最近被误杀者
     * （{@code recordXiaoNaoVictim}），等击杀者因 {@code shot_innocent} 死亡时把小脑次数 +1
     * 并把该受害者计入被脑榜。团子的独立掉枪惩罚不算小脑惩罚：这里只取回并丢弃本次为受害团子
     * 记下的待结算项；若取回的不是本次受害者（理论上不会发生），立即原样写回，避免影响真实误杀记录。
     * 可选模组未安装或接口不同时静默跳过，不影响本机制。
     */
    public static void suppressExternalCerebellumRecord(@Nullable ServerPlayer killer, @Nullable ServerPlayer victim) {
        if (killer == null || victim == null) return;
        try {
            Class<?> cls = Class.forName(CEREBELLUM_PENDING_CLASS);
            UUID killerId = killer.getUUID();
            UUID victimId = victim.getUUID();
            Object last = cls.getMethod("takeLastXiaoNaoVictim", UUID.class).invoke(null, killerId);
            if (last instanceof UUID previous && !previous.equals(victimId)) {
                cls.getMethod("recordXiaoNaoVictim", UUID.class, UUID.class)
                        .invoke(null, killerId, previous);
            }
        } catch (ClassNotFoundException | NoSuchMethodException ignored) {
            // 可选的小脑次数模组未安装或接口不同：无需过滤
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] failed to filter external xiaonao record for dango penalty", t);
        }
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
