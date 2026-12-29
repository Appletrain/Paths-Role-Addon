package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.event.OnKillPlayerTriggered;
import io.wifi.starrailexpress.event.OnPlayerKilledPlayer;
import io.wifi.starrailexpress.event.OnPlayerKilledPlayerIdentifier;
import io.wifi.starrailexpress.event.OnTeammateKilledTeammate;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.util.TrueFalseResult;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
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
        // 无辜者阵营豁免该处死，改由 DangoGunDropPenalty 统一执行“只掉枪，掉落后 20 秒内不可拾取”。
        // 团子跟随杀手/杀手中立/特殊中立时不算无辜者，第三分支的 victimRole.isInnocent() 为 false，
        // 不会触发队友误杀事件，效果等同于直接击杀杀手：没有小脑惩罚，也不会掉枪。
        if (DangoGunDropPenalty.shouldPenalizeDowning(killer, victim)) {
            DangoGunDropPenalty.scheduleForDowning(killer, victim);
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
}
