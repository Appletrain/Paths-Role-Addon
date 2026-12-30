package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.api.WorldInteractionRules;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.agmas.noellesroles.init.ModEffects;
import org.agmas.pathsrole.PathsRoleMod;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 团子 100s 碎裂（倒地）状态的「仿上游脑震荡 / 静语」隔离规则。
 *
 * <p>上游 SRE 5.1 把团子通过 {@code PlayerEliminationEvents.IS_RESTING} 判为非存活，
 * {@code GameUtils.isPlayerSpectator} 因此会把它当旁观者，死亡频道、麦克风与实体瞄准都会按普通旁观处理。
 * 这里全部走上游导出的 {@link WorldInteractionRules} 注册 API（不写 Mixin、不引入新依赖）：
 * <ul>
 *   <li>{@code registerMicrophoneMute}：禁开麦说话（语音线程读线程安全集合）；</li>
 *   <li>{@code registerDeathChannelOptOut}：{@code TrainVoicePlugin.addPlayer} 会跳过，不进死亡频道；</li>
 *   <li>{@code registerPrivateVoice}：{@code NoellesrolesVoiceChatPlugin.shouldBanVoice} 先查
 *       {@code blockVoice}，返回 true 时取消声音包投递，倒地团子听不到存活玩家、也发不出声音；</li>
 *   <li>{@code registerUntargetable}：{@code LivingEntityMixin.isPickable} 注入返回 false，
 *       枪械/小刀的 {@code ProjectileUtil.getEntityHitResult} 目标选择会跳过团子；配合已有的
 *       {@code RoleBehaviorEvents.IMMUNE_TO_MELEE} 实现「无法被枪瞄准击中、无法被刀击中」。</li>
 * </ul>
 *
 * <p>另外按上游 {@code SilencedPlayerTracker.silence} 同款挂
 * {@code ModEffects.VOICE_SILENCE} + {@code ModEffects.CHAT_BAN}，使
 * {@code HabiRolePortVoicePlugin} 的语音快照也把倒地团子判为 silenced（双向静默），并禁 T 聊天。
 *
 * <p>状态集合只由服务端主线程通过 {@link #syncDownedState} 维护，语音/网络线程只读，
 * 绝不在这里读 CCA 组件或世界对象。
 */
public final class DangoDownedRules {

    private DangoDownedRules() {
    }

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

    /** 正在碎裂倒地的团子 UUID；语音线程/网络线程会读，必须线程安全。 */
    private static final Set<UUID> DOWNED = ConcurrentHashMap.newKeySet();
    /** 由本规则挂过 VOICE_SILENCE / CHAT_BAN 的 UUID：只清理自己挂的效果，避免误清其它系统。 */
    private static final Set<UUID> VOICE_EFFECTS_APPLIED = ConcurrentHashMap.newKeySet();

    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) return;

        WorldInteractionRules.registerMicrophoneMute(DangoDownedRules::isDowned);
        WorldInteractionRules.registerDeathChannelOptOut(DangoDownedRules::isDowned);
        WorldInteractionRules.registerUntargetable(DangoDownedRules::isDownedEntity);
        // partner 返回 null：不占用私有语音频道，仅借用 blockVoice 做双向静音判定。
        // 返回 null 时上游会继续交给其它 provider 与正常语音路由决定，不影响其它角色。
        WorldInteractionRules.registerPrivateVoice(sender -> null, (sender, receiver) -> {
            if (sender == null || receiver == null) return null;
            return isDowned(sender.getUUID()) || isDowned(receiver.getUUID()) ? Boolean.TRUE : null;
        });
    }

    public static boolean isDowned(@Nullable UUID id) {
        return id != null && DOWNED.contains(id);
    }

    private static boolean isDownedEntity(@Nullable Entity entity) {
        return entity instanceof Player player && isDowned(player.getUUID());
    }

    /**
     * 由 {@link DangoPlayerComponent#sync()} 在服务端统一调用：按当前阶段登记/注销倒地状态与语音效果。
     * 覆盖 startConcussion / finishConcussion / clear / forceResetForRound / releaseDangoState / 断线等所有路径，
     * 不需要在每个阶段切换点单独维护。
     */
    public static void syncDownedState(@Nullable ServerPlayer dango, boolean downed) {
        if (dango == null || dango.level() == null || dango.level().isClientSide()) return;
        UUID id = dango.getUUID();
        try {
            if (downed) {
                DOWNED.add(id);
                VOICE_EFFECTS_APPLIED.add(id);
                // 与上游 SilencedPlayerTracker.silence 同款；重复 sync 时 addEffect 会刷新时长，不会提前失效
                int duration = DangoPlayerComponent.CONCUSSION_TICKS;
                dango.addEffect(new MobEffectInstance(ModEffects.VOICE_SILENCE, duration, 0, false, false, false));
                dango.addEffect(new MobEffectInstance(ModEffects.CHAT_BAN, duration, 0, false, false, false));
            } else {
                DOWNED.remove(id);
                if (VOICE_EFFECTS_APPLIED.remove(id)) {
                    dango.removeEffect(ModEffects.VOICE_SILENCE);
                    dango.removeEffect(ModEffects.CHAT_BAN);
                }
            }
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] failed to sync downed dango voice rules for {}", id, t);
        }
    }

    /**
     * 客户端读同步 NBT 时只更新索引（不挂效果）：上游 LivingEntityMixin.isPickable 注入在双端执行，
     * 客户端 RevolverItem.getGunTarget 的目标选择也走 isPickable，所以客户端必须知道谁在倒地，
     * 否则团子仍会被客户端枪械瞄准并把命中包发给服务端。
     */
    public static void setDownedClient(@Nullable UUID id, boolean downed) {
        if (id == null) return;
        if (downed) DOWNED.add(id);
        else DOWNED.remove(id);
    }

    /** 断线 / 换服兜底：只清静态索引，不触碰已离线的玩家实体。 */
    public static void clear(@Nullable UUID id) {
        if (id == null) return;
        DOWNED.remove(id);
        VOICE_EFFECTS_APPLIED.remove(id);
    }
}
