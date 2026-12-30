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
 * 团子被击倒进 100s 碎裂状态时，按上游 GameMode.killPlayer 的奖励段顺序补发结算。
 *
 * 背景：BEFORE_KILL / ALLOW_DAMAGE 拦截了真正死亡，上游 GameMode.killPlayer 的奖励段不会执行，
 * 杀手会拿不到击杀金币、角色击杀奖励、击杀加时与回放记录。本类只负责“补发”，不修改上游。
 *
 * 顺序（与上游一致）：
 *  服务端防护（对局运行中 + 双方角色有效 + 团子仍为当前角色 + 同世界）→
 *  OnKillPlayerTriggered（被取消则不结算）→ 击杀者 SAFE_TIME / 开局保护期（记录未击杀并返回）→
 *  OnPlayerKilledPlayer / OnPlayerKilledPlayerIdentifier → onKill/onDeath/队友击杀/addPlayerKill →
 *  击杀赏金（仅对本来具击杀奖励资格的杀手阵营击杀者：固定基础 5 金币，不再叠加处决目标 +150）→ grantKillCoin → 击杀平民加时 →
 *  受害者心情重置 / 回放记录 / 语音观战（仅旁观 + 语音模组可用）→ 未击杀口径记录。
 */
public final class DangoKillSettlement {
    /** 击倒团子的固定基础击杀赏金：只覆盖本次“击杀者是凶手”的击杀奖励，不改全局 moneyPerKill。 */
    public static final int DANGO_KILL_REWARD = 5;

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

        // 团子独立惩罚（不算小脑惩罚）：只在真正进入碎裂状态后结算，且即使团子跟随无辜者阵营
        // 也不触发小脑误杀事件/处死；同时过滤小脑次数模组在 OnPlayerKilledPlayer 中预记的待结算项。
        boolean dangoInnocentPenalty = DangoGunDropPenalty.isInnocentDowningPenaltyScenario(killer, victim);

        OnPlayerKilledPlayer.EVENT.invoker().playerKilled(victim, killer, DangoUpstream.mapKillEventReason(reason));
        OnPlayerKilledPlayerIdentifier.EVENT.invoker().playerKilled(victim, killer, reason);
        if (dangoInnocentPenalty) {
            DangoGunDropPenalty.suppressExternalCerebellumRecord(killer, victim);
        }

        // 上游 GameMode.killPlayer 在奖励段之前会执行击杀/死亡角色钩子与队伍击杀事件
        DangoUpstream.invokeUpstream(killerRole, "onKill", victim, false, killer, reason);
        DangoUpstream.invokeUpstream(victimRole, "onDeath", victim, false, killer, reason, false);
        // 无辜者阵营（平民 + 警长/治安官类）真正击杀“跟随平民 / 无阵营”的团子：团子在规则上算无辜者，走上游
        // OnTeammateKilledTeammate 会被 XiaoNaoHandler 按“误杀平民”直接处死击杀者（小脑惩罚）。这里对整个
        // 无辜者阵营豁免该处死，改由 DangoGunDropPenalty 统一执行“掉枪 + 40 秒拾取锁定 + 清空理智”，
        // 并明确该机制不算小脑惩罚（不触发 OnTeammateKilledTeammate / shot_innocent，不计小脑次数）。
        // 团子跟随杀手/杀手中立/特殊中立时不算无辜者，第三分支的 victimRole.isInnocent() 为 false，
        // 不会触发队友误杀事件，效果等同于直接击杀杀手：没有小脑惩罚，也不会掉枪。
        if (dangoInnocentPenalty) {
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
        // 团子的固定 5 金币击杀赏金只发给“本来就有击杀奖励资格”的击杀者：
        // 上游 GameMode.shouldGiveKillerBalance 的兜底判定就是 killerRole.canEarnKillerCoinAwardsFromKills()
        // （默认 = 纯杀手阵营、非无辜、非中立）。平民、中立、杀手中立等原本击杀不给奖励的阵营与角色
        // 一律不发；模式对象缺失或反射失败时也按该资格判定，绝不默认放行给所有击杀者。
        boolean killerEligible = killerRole.canEarnKillerCoinAwardsFromKills();
        boolean shouldPay = killerEligible;
        if (killerEligible && mode != null) {
            Object r = DangoUpstream.invokeUpstream(mode, "shouldGiveKillerBalance", victim, killer, reason);
            if (r instanceof Boolean b) shouldPay = b;
        }
        if (shouldPay) {
            // 上游对普通玩家是 OnGiveKillerBalance 增量 + 基础击杀赏金（默认 100）[+ 处决目标至少 150]。
            // 团子被击倒：只把本次基础击杀赏金替换为固定 5，并不再叠加处决目标 +150；
            // 不修改全局 SREConfig.moneyPerKill、不影响其他玩家或其他击杀，其他模组通过
            // OnGiveKillerBalance 追加的增量仍保留（没有监听者时即为 5）；
            // 且只有通过上方 killerEligible（canEarnKillerCoinAwardsFromKills）的击杀者才会进入这里。
            int eventGift = DangoUpstream.invokeGiveKillerBalanceEvent(victim, killer, reason);
            int gift = eventGift + DANGO_KILL_REWARD;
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
        // 团子进的是 100s 碎裂状态（仍存活、不是旁观），绝不能被塞进 Train Spectators 组。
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
