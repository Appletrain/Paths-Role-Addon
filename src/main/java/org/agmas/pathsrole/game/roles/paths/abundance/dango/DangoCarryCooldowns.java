package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 抱起团子的「个人冷却」：每个抱起者独立计数，累计成功抱起 2 次后，
 * <b>只有该抱起者</b>进入 60 秒冷却；冷却作用在抱起者身上，不作用在团子身上，
 * 因此冷却期间其他玩家依然可以抱起团子。
 *
 * <p>实现约定（对齐上游 {@code CLAUDE.md} / {@code ai_doc.md} / {@code docs/角色开发指南.md}）：
 * <ul>
 *   <li>不新增 CCA、不写 Mixin、不引入新依赖：抱起者可以是任意角色，没有可挂载的团子组件，
 *       所以只用一份按 UUID 索引的静态状态表；</li>
 *   <li>冷却按真实时间（{@link System#currentTimeMillis()}）记录，而不是 ticking 组件递减，
 *       既不需要给每个玩家挂组件，也不会被服务端卡顿/低 TPS 拉长或缩短；</li>
 *   <li>状态只在服务端主线程读写（抱起交互 / 回合初始化），方法同步以免重复注册或换服时出现可见性问题，
 *       语音/网络线程不读这张表；</li>
 *   <li>新一局初始化由 {@link #clearAll()} 清空，避免上一局的个人冷却残留到下一局。</li>
 * </ul>
 *
 * <p>冷却只限制「蹲下右键抱起」这一个动作，不影响 READY 窗口内同阵营玩家把团子拿起成刀/盾，
 * 也不影响团子被抱起后的按 Q 放下、自行挣脱等既有语义。
 */
public final class DangoCarryCooldowns {

    private DangoCarryCooldowns() {
    }

    /** 累计成功抱起多少次后进入个人冷却。 */
    public static final int CARRIES_BEFORE_COOLDOWN = 2;
    /** 个人冷却时长：60 秒（毫秒）。 */
    public static final long COOLDOWN_MILLIS = 60_000L;

    private static final Map<UUID, CarryState> STATES = new HashMap<>();

    private static final class CarryState {
        /** 本轮已成功抱起次数（进入冷却时清零）。 */
        int carries;
        /** 冷却结束的绝对时间戳（毫秒）；0 表示当前无冷却。 */
        long cooldownUntil;
    }

    /** 该玩家现在能否抱起团子：冷却结束会自动清零本轮累计次数。 */
    public static synchronized boolean canCarry(@Nullable ServerPlayer carrier) {
        if (carrier == null || carrier.isRemoved()) return false;
        // 服务端防护：只在服务端世界、非旁观玩家身上生效（调用方已校验，这里独立兜底）
        if (carrier.level() == null || carrier.level().isClientSide() || carrier.isSpectator()) return false;
        return remainingMillis(carrier.getUUID()) <= 0L;
    }

    /** 剩余冷却毫秒（<= 0 表示可抱起）；顺带在冷却结束时复位状态。 */
    public static synchronized long remainingMillis(@Nullable UUID id) {
        if (id == null) return 0L;
        CarryState state = STATES.get(id);
        if (state == null || state.cooldownUntil == 0L) return 0L;
        long remaining = state.cooldownUntil - System.currentTimeMillis();
        if (remaining <= 0L) {
            // 冷却结束：本轮累计清零，玩家可以重新抱起 2 次
            state.cooldownUntil = 0L;
            state.carries = 0;
            return 0L;
        }
        return remaining;
    }

    /** 剩余冷却秒数（向上取整、至少 1 秒，用于玩家提示）。 */
    public static synchronized long remainingSeconds(@Nullable UUID id) {
        long millis = remainingMillis(id);
        if (millis <= 0L) return 0L;
        return Math.max(1L, (millis + 999L) / 1000L);
    }

    /** 一次成功抱起后调用：累计到 2 次就给该抱起者挂上 60 秒个人冷却。 */
    public static synchronized void onCarry(@Nullable ServerPlayer carrier) {
        if (carrier == null || carrier.isRemoved()) return;
        // 只在服务端世界记账，避免客户端本地状态或已卸载实体污染冷却
        if (carrier.level() == null || carrier.level().isClientSide()) return;
        UUID id = carrier.getUUID();
        long now = System.currentTimeMillis();
        CarryState state = STATES.get(id);
        if (state == null) {
            state = new CarryState();
            STATES.put(id, state);
        }
        // 兜底归一化：若上次冷却刚结束但还没被 canCarry/remainingMillis 复位
        if (state.cooldownUntil != 0L && state.cooldownUntil <= now) {
            state.cooldownUntil = 0L;
            state.carries = 0;
        }
        // 理论上冷却中不可能抱起成功（startCarried 已门控），这里只做防御，不重复计数
        if (state.cooldownUntil > now) return;
        state.carries++;
        if (state.carries >= CARRIES_BEFORE_COOLDOWN) {
            state.carries = 0;
            state.cooldownUntil = now + COOLDOWN_MILLIS;
        }
        // 没有进入冷却的玩家保留累计次数，直到凑满 2 次或回合重置
    }

    /** 新一局初始化：清空所有抱起者的个人冷却与累计次数。 */
    public static synchronized void clearAll() {
        STATES.clear();
    }
}
