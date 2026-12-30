package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.pathsrole.PathsRoleMod;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 团子被无辜者阵营命中/击倒时的纯豁免规则：只取消惩罚，不再施加任何处罚。
 *
 * <p>已取消的旧机制：无辜者阵营（平民 + 警长/治安官类）击中或击倒无阵营/跟随平民阵营的团子时，
 * 原来会清空击杀者理智并只掉一把枪、掉落的枪 40 秒内不可拾取。现在这些处罚全部移除，
 * 击中/击杀团子不再掉枪、不清空理智、不加拾取锁定。
 *
 * <p>仍然保留的豁免（避免上游按“误杀平民”处罚无辜者）：
 * <ul>
 *   <li>枪击入口（{@link DangoEvents} 注册的 {@code AllowShootRevolverDrop}）：无辜者阵营持枪命中
 *       无阵营/跟随平民阵营的团子时返回 {@code FALSE}，抑制上游默认的“命中无辜者掉枪”
 *       （上游会掉枪 + 清空理智 + {@code setThrower} 永久禁止投掷者拾取）以及断枪掉落判定；
 *       其余目标一律 {@code PASS}，不影响上游默认判定、其他模组的掉枪规则与非团子角色。</li>
 *   <li>击倒结算（{@link DangoKillSettlement#rewardKillerAfterDowningDango}）：无辜者阵营真正击倒
 *       无阵营/跟随平民阵营的团子时，豁免上游 {@code OnTeammateKilledTeammate} 触发的“误杀平民”
 *       小脑处死；同时清理可选小脑次数模组为本次误杀预记的待结算项，确保不计入小脑次数。</li>
 * </ul>
 */
public final class DangoInnocentExemption {
    private DangoInnocentExemption() {
    }

    /** 小脑次数模组的可选内部记录类：未安装该模组时静默跳过，不形成编译期依赖。 */
    private static final String CEREBELLUM_PENDING_CLASS = "com.kghua.npcai.player.PlayerPendingTracker";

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
     * 跟随杀手 / 杀手中立 / 特殊中立的团子一律不算，击杀他们等同于击杀杀手，不进入豁免。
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
     * 独立的“无辜者阵营击倒无阵营/平民团子”场景判定（不含创造模式等执行门槛）。
     * 供击倒结算使用：命中该场景时豁免上游小脑处死，不再施加任何惩罚。
     */
    public static boolean isInnocentDowningScenario(@Nullable ServerPlayer killer, @Nullable ServerPlayer victim) {
        if (killer == null || victim == null || killer == victim) return false;
        if (killer.level() == null || killer.level().isClientSide()) return false;
        if (victim.level() == null || killer.level() != victim.level()) return false;
        return isInnocentCamp(killer) && isInnocentFactionDango(victim);
    }

    /**
     * 枪击命中入口判定：是否抑制上游默认的“命中无辜者掉枪”（掉枪 + 清空理智 + 拾取惩罚）。
     * 仅处理“无辜者阵营持枪命中无阵营/平民阵营团子（未释放、仍存活，不论是否已碎裂）”；
     * 其余情况一律返回 false 交回上游默认逻辑，不影响其他目标与其他模组规则。
     */
    public static boolean shouldSuppressUpstreamGunDrop(@Nullable ServerPlayer shooter, @Nullable ServerPlayer victim) {
        if (shooter == null || victim == null || shooter == victim) return false;
        if (shooter.isRemoved() || victim.isRemoved()) return false;
        if (shooter.level() == null || shooter.level().isClientSide()) return false;
        if (victim.level() == null || victim.level().isClientSide()) return false;
        if (shooter.level() != victim.level()) return false;
        if (!shooter.isAlive() || shooter.isCreative() || shooter.isSpectator()) return false;
        return isInnocentCamp(shooter) && isInnocentFactionDango(victim);
    }

    /**
     * 过滤“小脑次数”模组（{@code western_cowboy} / train-double-kghua）的误杀统计：
     * 该模组在 {@code OnPlayerKilledPlayer} 中会把“好人击杀好人”记入待结算的最近被误杀者
     * （{@code recordXiaoNaoVictim}），等击杀者因 {@code shot_innocent} 死亡时把小脑次数 +1
     * 并把该受害者计入被脑榜。团子误杀豁免不算小脑惩罚：这里只取回并丢弃本次为受害团子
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
            PathsRoleMod.LOGGER.warn("[pathsrole] failed to filter external xiaonao record for dango exemption", t);
        }
    }
}
