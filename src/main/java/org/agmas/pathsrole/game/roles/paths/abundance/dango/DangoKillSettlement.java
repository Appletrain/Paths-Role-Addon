package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.event.OnKillPlayerTriggered;
import io.wifi.starrailexpress.event.OnPlayerKilledPlayer;
import io.wifi.starrailexpress.event.OnPlayerKilledPlayerIdentifier;
import io.wifi.starrailexpress.event.OnTeammateKilledTeammate;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.game.ServerTaskInfoClasses;
import io.wifi.starrailexpress.index.TMMItems;
import io.wifi.starrailexpress.index.tag.TMMItemTags;
import io.wifi.starrailexpress.network.PacketTracker;
import io.wifi.starrailexpress.util.SREItemUtils;
import io.wifi.starrailexpress.util.TrueFalseResult;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.agmas.noellesroles.init.ModEffects;
import org.agmas.pathsrole.PathsRoleMod;
import org.jetbrains.annotations.Nullable;

/**
 * 团子被击倒进 60s 碎裂状态时，按上游 GameMode.killPlayer 的奖励段顺序补发结算。
 *
 * 背景：BEFORE_KILL / ALLOW_DAMAGE 拦截了真正死亡，上游 GameMode.killPlayer 的奖励段不会执行，
 * 杀手会拿不到击杀金币、角色击杀奖励、击杀加时与回放记录。本类只负责“补发”，不修改上游。
 *
 * 顺序（与上游一致）：
 *  服务端防护（对局运行中 + 双方角色有效 + 团子仍为当前角色 + 同世界）→
 *  OnKillPlayerTriggered（被取消则不结算）→ 击杀者 SAFE_TIME / 开局保护期（记录未击杀并返回）→
 *  OnPlayerKilledPlayer / OnPlayerKilledPlayerIdentifier → onKill/onDeath/队友击杀/addPlayerKill →
 *  悬赏（executionTarget 至少 +150）→ grantKillCoin → 击杀平民加时 →
 *  受害者心情重置 / 回放记录 / 语音观战（仅旁观 + 语音模组可用）→ 未击杀口径记录。
 */
public final class DangoKillSettlement {
    private DangoKillSettlement() {
    }

    /**
     * 补发一次“团子被击倒”的击杀结算。所有入口（处死拦截/致命伤/角色钩子）在确认团子发生了
     * NORMAL/READY → CONCUSSION 状态转移后调用；重复调用由调用方（DangoLifecycle）的幂等转移保证不会发生。
     */
    public static void rewardKillerAfterDowningDango(@Nullable ServerPlayer killer, @Nullable ServerPlayer victim,
                                                     @Nullable ResourceLocation deathReason) {
        if (killer == null || victim == null || killer == victim) return;
        if (killer.isRemoved() || victim.isRemoved()) return;
        if (killer.level() == null || killer.level().isClientSide()) return;
        if (victim.level() != killer.level()) return;
        if (!DangoEvents.isDangoCombatAlive(killer) || !DangoEvents.isActiveDango(victim)) return;
        ResourceLocation reason = deathReason != null ? deathReason : GameConstants.DeathReasons.GENERIC;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(killer.level());
        if (gameWorld == null || !gameWorld.isRunning()) return;
        SRERole killerRole = gameWorld.getRole(killer);
        SRERole victimRole = gameWorld.getRole(victim);
        if (killerRole == null || victimRole == null) return;

        // 与上游 GameMode.killPlayer 一致：先询问 OnKillPlayerTriggered，被取消则不进行任何击杀结算
        TrueFalseResult triggered = OnKillPlayerTriggered.EVENT.invoker()
                .onKillPlayerTriggered(victim, false, killer, reason, false);
        if (triggered == TrueFalseResult.FALSE) {
            PathsRoleMod.LOGGER.debug("OnKillPlayerTriggered cancelled dango downing settlement {} -> {}",
                    killer.getUUID(), victim.getUUID());
            return;
        }

        // 与上游一致：击杀者带 SAFE_TIME 或对局仍在开局保护期时，不结算任何击杀奖励，只记录未击杀
        Object mode = DangoUpstream.invokeUpstream(gameWorld, "getModeRuntime");
        if (killer.hasEffect(ModEffects.SAFE_TIME) || isInOpeningSafeTime(mode, killer)) {
            recordPlayerNotKilledSafely(killer, victim, reason);
            return;
        }

        OnPlayerKilledPlayer.EVENT.invoker().playerKilled(victim, killer, DangoUpstream.mapKillEventReason(reason));
        OnPlayerKilledPlayerIdentifier.EVENT.invoker().playerKilled(victim, killer, reason);

        // 上游 GameMode.killPlayer 在奖励段之前会执行击杀/死亡角色钩子与队伍击杀事件
        DangoUpstream.invokeUpstream(killerRole, "onKill", victim, false, killer, reason);
        DangoUpstream.invokeUpstream(victimRole, "onDeath", victim, false, killer, reason, false);
        // 无辜者阵营（平民 + 警长/治安官类）击杀“跟随平民 / 无阵营”的团子：团子在规则上算无辜者，走上游
        // OnTeammateKilledTeammate 会被 XiaoNaoHandler 按“误杀平民”直接处死击杀者（小脑惩罚）。这里对整个
        // 无辜者阵营豁免该处死，只保留掉枪（掉落后 20 秒内不可拾取），不再清空理智。
        // 团子跟随杀手/杀手中立/特殊中立时不算无辜者，第三分支的 victimRole.isInnocent() 为 false，
        // 不会触发队友误杀事件，效果等同于直接击杀杀手：没有小脑惩罚，也不会掉枪。
        if (isInnocentFactionKillOnInnocentDango(killer, victim)) {
            scheduleInnocentKillerGunDropPenalty(killer);
        } else if (killerRole.canUseKiller() && victimRole.canUseKiller()) {
            OnTeammateKilledTeammate.EVENT.invoker().playerKilled(victim, killer, false, reason);
        } else if (killerRole.isInnocent() && victimRole.isInnocent()) {
            OnTeammateKilledTeammate.EVENT.invoker().playerKilled(victim, killer, true, reason);
        }
        DangoUpstream.invokeUpstream(gameWorld, "addPlayerKill", killer.getUUID());
        DangoUpstream.invokeUpstreamStaticByClass("io.wifi.starrailexpress.progression.ProgressionDataManager", "onPlayerKill", killer);

        // 上游 GameMode / SREPlayerShopComponent / OnGiveKillerBalance / SRERole.grantKillCoin 等高版本 API
        // 不在 role-api 编译桩里，统一用反射调用完整版运行时；任何一步失败都不影响团子进碎裂状态。
        boolean shouldPay = true;
        if (mode != null) {
            Object r = DangoUpstream.invokeUpstream(mode, "shouldGiveKillerBalance", victim, killer, reason);
            if (r instanceof Boolean b) shouldPay = b;
        }
        if (shouldPay) {
            // 与上游一致：处决目标（executionTarget）在基础击杀赏金上至少 +150
            boolean executionTarget = false;
            Object et = DangoUpstream.invokeUpstreamStatic(io.wifi.starrailexpress.game.ProductionBalance.class,
                    "executionTarget", killer, victim);
            if (et instanceof Boolean b) executionTarget = b;
            int eventGift = DangoUpstream.invokeGiveKillerBalanceEvent(victim, killer, reason);
            int baseReward = 0;
            Object base = DangoUpstream.invokeUpstreamStatic(GameConstants.class, "getMoneyPerKill");
            if (base instanceof Integer i) baseReward = i;
            int gift = eventGift + (executionTarget ? Math.max(150, baseReward) : baseReward);
            if (gift != 0) {
                Object shopKey = DangoUpstream.readStaticField("io.wifi.starrailexpress.cca.SREPlayerShopComponent", "KEY");
                Object shop = DangoUpstream.invokeUpstream(shopKey, "get", killer);
                Object ledger = DangoUpstream.readEnumConstant("io.wifi.starrailexpress.contract.economy.EconomyEvents$LedgerCategory", "KILL_BOUNTY");
                if (shop != null && ledger != null) DangoUpstream.invokeUpstream(shop, "award", gift, ledger);
            }
        }
        DangoUpstream.invokeUpstream(killerRole, "grantKillCoin", killer);

        if (gameWorld.isInnocent(victim) && mode != null) {
            Object timeKey = DangoUpstream.readStaticField("io.wifi.starrailexpress.cca.SREGameTimeComponent", "KEY");
            Object gameTime = DangoUpstream.invokeUpstream(timeKey, "get", killer.level());
            if (gameTime != null) DangoUpstream.invokeUpstream(mode, "addKillRewardTime", gameTime);
        }
        // 受害者心情组件重置 / 回放记录（与上游 killPlayer 奖励段一致）
        Object moodKey = DangoUpstream.readStaticField("io.wifi.starrailexpress.cca.SREPlayerMoodComponent", "KEY");
        Object mood = DangoUpstream.invokeUpstream(moodKey, "get", victim);
        DangoUpstream.invokeUpstream(mood, "init");
        Object replayManager = DangoUpstream.readStaticField("io.wifi.starrailexpress.SRE", "REPLAY_MANAGER");
        DangoUpstream.invokeUpstream(replayManager, "recordPlayerKill", killer.getUUID(), victim.getUUID(), reason);
        // 语音：与上游一致只在受害者已是旁观者且语音模组可用时才切到观战分组；
        // 团子进的是 60s 碎裂状态（仍存活、不是旁观），绝不能被塞进 Train Spectators 组。
        if (victim.isSpectator() && !DangoUpstream.isVoiceChatMissing()) {
            DangoUpstream.invokeUpstreamStaticByClass("io.wifi.starrailexpress.compat.TrainVoicePlugin", "addPlayer", victim.getUUID());
        }

        // 团子并未真正死亡（进入碎裂状态，不是旁观）：按上游“拦截/未击杀”口径记录，而不是成功击杀
        recordPlayerNotKilledSafely(killer, victim, reason);
        DangoUpstream.invokeUpstreamStatic(GameUtils.class, "recordPlayerKill", killer, victim, reason, false);
    }

    /** 对局是否仍处于开局保护期（上游 GameMode.isInOpeningSafeTime）。 */
    public static boolean isInOpeningSafeTime(@Nullable Object mode, @Nullable ServerPlayer player) {
        if (mode == null || player == null || player.isRemoved() || player.level() == null
                || player.level().isClientSide() || player.serverLevel() == null) return false;
        Object result = DangoUpstream.invokeUpstream(mode, "isInOpeningSafeTime", player.serverLevel());
        return result instanceof Boolean b && b;
    }

    /** 回报放“未击杀”（与上游拦截分支一致）；失败只写日志。 */
    public static void recordPlayerNotKilledSafely(@Nullable Player killer, ServerPlayer victim, @Nullable ResourceLocation reason) {
        if (victim == null) return;
        ResourceLocation r = reason != null ? reason : GameConstants.DeathReasons.GENERIC;
        try {
            Object replayManager = DangoUpstream.readStaticField("io.wifi.starrailexpress.SRE", "REPLAY_MANAGER");
            if (replayManager != null) {
                DangoUpstream.invokeUpstream(replayManager, "recordPlayerNotKilled", killer, victim, r);
            }
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("Failed to record not-killed for dango {}", victim.getUUID(), t);
        }
    }

    // ============================================================
    // 无辜者阵营击杀“跟随平民 / 无阵营”团子：豁免小脑处死，只掉枪（20 秒不可拾取）
    // ============================================================

    /** 掉落后禁止拾取的时长：20 秒（对齐上游 20 tick/秒 的换算规范）。 */
    private static final int MISTAKE_GUN_PICKUP_LOCK_TICKS = 20 * 20;

    /**
     * 是否属于“无辜者阵营击杀当前为无阵营（{@code FACTION_NONE}）或跟随平民阵营
     * （{@code FACTION_CIVILIAN}）的团子”。
     *
     * <p>击杀者口径与上游无辜者阵营一致：{@code isInnocent() || isVigilanteTeam()}（含警长/治安官类），
     * 并排除杀手阵营（含被转化者）、杀手中立与特殊中立（见 {@link DangoEvents#isInnocentCamp}）。
     *
     * <p>这两类团子的 {@code isInnocent()} 为 true，因此上游击杀链会触发
     * {@code OnTeammateKilledTeammate(isInnocent=true)}，被 {@code XiaoNaoHandler} 按“误杀平民”
     * 直接处死击杀者（小脑惩罚）。按要求这里对无辜者阵营豁免该处死，只保留掉枪（20 秒不可拾取）。
     *
     * <p>边界：团子跟随杀手 / 杀手中立 / 特殊中立阵营时，{@code victimRole.isInnocent()} 为 false，
     * 本方法返回 false，击杀链不会触发队友误杀事件，等同于正常击杀杀手：无小脑惩罚、不掉枪。
     * 本规则只作用于团子被击倒的结算路径，不会影响其他角色被击杀时的上游判定。
     */
    private static boolean isInnocentFactionKillOnInnocentDango(@Nullable ServerPlayer killer, @Nullable ServerPlayer victim) {
        if (killer == null || victim == null) return false;
        if (!DangoEvents.isInnocentCamp(killer)) return false;
        DangoPlayerComponent comp = DangoEvents.peek(victim);
        if (comp == null || comp.isReleased()) return false;
        int faction = comp.getFactionKind();
        return faction == DangoPlayerComponent.FACTION_NONE || faction == DangoPlayerComponent.FACTION_CIVILIAN;
    }

    /**
     * 无辜者阵营误杀团子的轻量惩罚：延迟 1 tick 复刻上游 {@code GunShootPayload} 的掉枪段——
     * 优先清掉主手枪，否则从背包/物品栏清一把左轮；掉落后设置 20 秒拾取延迟，并通知客户端清掉主手预测
     * （{@code GunDropPayload}）。不修改心情/理智，也不调用 {@code setThrower}：上游 {@code ItemEntityMixin}
     * 会永久禁止投掷者拾取自己掉落的枪，而这里只要求“20 秒内无法拾枪”，到期后按上游常规拾取规则处理。
     */
    private static void scheduleInnocentKillerGunDropPenalty(@Nullable ServerPlayer killer) {
        if (killer == null || killer.isRemoved() || killer.level() == null || killer.level().isClientSide()) return;
        try {
            GameUtils.serverAsynTaskLists.add(new ServerTaskInfoClasses.SchedulerTask(1, () -> {
                try {
                    if (killer.isRemoved() || killer.level() == null || killer.level().isClientSide()) return;
                    if (!killer.isAlive() || killer.isSpectator()) return;
                    boolean dropped = false;
                    if (killer.getMainHandItem().is(TMMItemTags.GUNS)) {
                        killer.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                        dropped = true;
                    } else if (SREItemUtils.clearItem(killer, TMMItems.REVOLVER, 1) >= 1) {
                        dropped = true;
                    }
                    if (dropped) {
                        ItemEntity item = killer.drop(new ItemStack(TMMItems.REVOLVER), false, false);
                        if (item != null) {
                            item.setPickUpDelay(MISTAKE_GUN_PICKUP_LOCK_TICKS);
                        }
                        sendGunDropPayloadSafely(killer);
                    }
                } catch (Throwable t) {
                    PathsRoleMod.LOGGER.warn("[pathsrole] innocent killer dango gun drop penalty failed for {}",
                            killer.getUUID(), t);
                }
            }));
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] failed to schedule innocent killer dango gun drop penalty for {}",
                    killer.getUUID(), t);
        }
    }

    /** 通知客户端清掉主手枪预测（上游 GunDropPayload 只在完整版运行时/网络注册，走反射避免编译期强依赖）。 */
    private static void sendGunDropPayloadSafely(ServerPlayer player) {
        try {
            Object payload = Class.forName("io.wifi.starrailexpress.network.original.GunDropPayload")
                    .getDeclaredConstructor().newInstance();
            if (payload instanceof CustomPacketPayload packet) {
                PacketTracker.sendToClient(player, packet);
            }
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.debug("[pathsrole] failed to send GunDropPayload for innocent killer dango penalty", t);
        }
    }
}
