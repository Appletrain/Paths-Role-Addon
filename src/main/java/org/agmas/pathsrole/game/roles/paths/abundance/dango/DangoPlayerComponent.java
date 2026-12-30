package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.api.RoleComponent;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.SparseRoleSlotKey;
import io.wifi.starrailexpress.cca.AreasWorldComponent;
import io.wifi.starrailexpress.cca.SREAbilityPlayerComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.contract.state.SafeSparseRoleSlotKey;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.agmas.noellesroles.init.ModEffects;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.entity.DangoParticleEntity;
import org.agmas.pathsrole.init.ModEntities;
import org.agmas.pathsrole.init.ModRoles;
import org.jetbrains.annotations.Nullable;
import org.ladysnake.cca.api.v3.component.tick.ServerTickingComponent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 团子（丰饶）玩家的状态机。
 *
 * 阶段：NORMAL（普通团子）→ READY（启用待拿起 10s 窗口）
 *      → HELD（被同阵营玩家拿在背包/手里）→ PARTICLE（粒子态 200s，可低空飞、无敌）→ NORMAL
 *      → HARDENED（变硬 5s，当前体型 ×2 = 1 格 / 2 格立方体无敌）→ NORMAL
 *      → CONCUSSION（假死倒地 100s）→ NORMAL（焕然一新：阵营回未定义）
 */
public class DangoPlayerComponent implements RoleComponent, ServerTickingComponent {

    /** 状态槽由 PathsroleComponents 注册；组件不再持有 KEY 静态字段，避免注册表 ↔ 组件双向静态初始化环。 */

    /**
     * 反向索引：抱人者 UUID → 正在被其抱着的团子玩家 UUID；手持者 UUID → 正在被其手持的团子玩家 UUID。
     * 由 {@link #refreshHolderIndex()} 在每次 sync() 时按真实状态重建，包处理/规则回调热路径查询 O(1)，
     * 不再每次全服遍历 ServerLevel.players()。查询方仍需校验玩家在线、阶段与 holderUuid 一致，发现脏数据即移除。
     */
    private static final Map<UUID, UUID> CARRIED_BY = new ConcurrentHashMap<>();
    private static final Map<UUID, UUID> HELD_BY = new ConcurrentHashMap<>();
    /** 本团子当前已写入反向索引的键；sync 时只移除自己旧条目，避免全表扫描。 */
    @Nullable
    private UUID indexedCarrier;
    @Nullable
    private UUID indexedHeldHolder;

    // ===== 阶段 =====
    public static final int PHASE_NORMAL = 0;
    public static final int PHASE_READY = 1;
    public static final int PHASE_HELD = 2;
    public static final int PHASE_PARTICLE = 3;
    public static final int PHASE_HARDENED = 4;
    public static final int PHASE_CONCUSSION = 5;
    /** 被任意阵营玩家蹲下+右键抱在手上（跟随对方移动、不妨碍主人行动，团子左键/空格可挣脱，挣脱按放下处理）。 */
    public static final int PHASE_CARRIED = 6;

    // ===== 形态 =====
    public static final int FORM_KNIFE = 0;
    public static final int FORM_SHIELD = 1;
    /** 开锁器形态：潜行右键小门/可锁按钮将其封锁（复刻上游 LockpickItem 逻辑），使用后同样进入 200 秒粒子态。 */
    public static final int FORM_LOCKPICK = 2;

    /** 是否为合法的团子形态值（刀 / 盾 / 开锁器）。 */
    public static boolean isValidForm(int form) {
        return form == FORM_KNIFE || form == FORM_SHIELD || form == FORM_LOCKPICK;
    }

    // ===== 阵营归属 =====
    public static final int FACTION_NONE = 0;
    public static final int FACTION_CIVILIAN = 1;
    public static final int FACTION_KILLER = 2;
    public static final int FACTION_NEUTRAL = 3;

    // ===== 时间（tick） =====
    public static final int READY_WINDOW_TICKS = 10 * 20;
    public static final int READY_TIMEOUT_COOLDOWN_TICKS = 30 * 20;
    public static final int PARTICLE_TICKS = 200 * 20;
    public static final int HARDEN_TICKS = 5 * 20;
    public static final int HARDEN_COOLDOWN_TICKS = 200 * 20;
    public static final int CONCUSSION_TICKS = 100 * 20;
    /** 被玩家手持（HELD）时切换刀/盾/开锁器形态的冷却：10 秒（三个形态技能共享）。 */
    public static final int HELD_SWITCH_COOLDOWN_TICKS = 10 * 20;
    /** 团子被丢弃 / 持有者死亡等导致从手持形态脱离回普通形态后，三个形态技能共享的冷却：30 秒。 */
    public static final int DETACH_COOLDOWN_TICKS = 30 * 20;

    // ===== 抚摸（蹲下右键团子 3 秒认主） =====
    /** 抚摸必须持续 3 秒（60 tick）才完成阵营归属。 */
    public static final int PETTING_TICKS = 3 * 20;
    /** 抚摸期间多久挥一次手 / 冒一次爱心 / 刷新一次进度。 */
    public static final int PETTING_SWING_INTERVAL_TICKS = 8;
    /** 抚摸期间抚摸者与团子允许的最大距离（格），超出即中断。 */
    public static final double PETTING_MAX_DISTANCE = 4.5D;

    /** 粒子态低空飞行：离脚下地面最高不得超过 2 格。 */
    public static final double PARTICLE_MAX_FLIGHT_ABOVE_GROUND = 2.0D;
    /** 粒子态从高处坠落到地面、触发“散落一地”所需的最小下落高度（格）。 */
    public static final double PARTICLE_SPLAT_MIN_DROP = 1.2D;

    /** 常态团子边长（格）：0.5 格正方体（小型团子大小）。 */
    public static final float BASE_BODY_SIDE = 0.5F;
    /** 「变硬」把当前体型放大 2 倍：常态 0.5 → 1 格；已膨胀 1 → 2 格。 */
    public static final float HARDEN_SIZE_SCALE = 2.0F;
    /** 「膨胀」开启后的边长：1 格正方体。 */
    public static final float EXPANDED_BODY_SIDE = 1.0F;

    private final Player player;

    private int phase = PHASE_NORMAL;
    private int phaseTicks;
    private int form = FORM_KNIFE;
    /**
     * 技能「膨胀」开关（替代旧的“缩小”）：
     * 关闭 = 常态 0.5 格；开启 = 1 格正方体。
     * 变硬期间也可以切换：未膨胀变硬是 1 格，开启膨胀后变成 2 格；关闭回到 1 格。
     */
    private boolean expanded;
    /** 进入粒子态时是否移除了不可跳跃地图的 no_jumping 修饰符（用于离开粒子态后恢复）。 */
    private boolean particleRemovedNoJumping = false;
    @Nullable
    private UUID holderUuid;
    /** 第一次被玩家抚摸（3 秒）后认的主人；决定团子归属阵营与跟随胜利。 */
    @Nullable
    private UUID masterUuid;
    /** 正在抚摸团子的玩家 UUID（非空 = 抚摸进行中，同步给客户端播被摸的 Q 弹动画）。 */
    @Nullable
    private UUID petterUuid;
    /** 抚摸剩余 tick（3 秒倒计时）。 */
    private int petTicks;
    private int factionKind = FACTION_NONE;
    private String factionRoleId = "";
    /** 认主的角色是否属于“杀手中立”（isNeutralForKiller：直觉里显示橙色，而不是纯杀手红色）。 */
    private boolean factionNeutralForKiller = false;
    /** 认主的角色是否属于“平民中立”（isNeutralForInnocent）。 */
    private boolean factionNeutralForInnocent = false;

    // 服务端专用：整局结束（OnGameEnd）时冻结的结算阵营快照。
    // 上游 finalizeGame 先触发 OnGameEnd、再调用 recordWinStats 结算；结算前 forceResetForRound 会把活字段清回未定义，
    // 若不冻结，团子永远无法跟随任何一方胜利（无皇冠、且被归回平民列）。快照在新局初始化/玩家重置时清空。
    private int settlementFactionKind = FACTION_NONE;
    private String settlementFactionRoleId = "";
    private boolean settlementNeutralForKiller = false;
    private boolean settlementNeutralForInnocent = false;
    private boolean settlementFactionFrozen = false;

    /** 粒子态每次“从高处坠地散落一地”自增一次，客户端据此触发散落动画（同步）。 */
    private int splatSeq;

    // 服务端专用（不同步）
    /** 变硬期间“定身”锁定的位置（变大且无法移动）。 */
    private double hardenAnchorX;
    private double hardenAnchorY;
    private double hardenAnchorZ;
    /** 被抚摸期间“定身”锁定的位置（3 秒内无法移动）。 */
    private double petAnchorX;
    private double petAnchorY;
    private double petAnchorZ;
    private boolean petAnchorValid;
    /** 粒子态对应的真实实体 id（有碰撞箱、会撞墙，不再是玩家 noPhysics 穿墙）。 */
    private int particleEntityId = -1;
    private double particleBaseY;
    private double particleGroundY = Double.NaN;
    private double particleAirMaxY;
    private boolean lastParticleOnGround;
    /** 最近一次站在地面且身处上游 playArea 内的安全位置（被拉下车/出界死亡后拉回这里复活）。 */
    private double safeX;
    private double safeY;
    private double safeZ;
    private float safeYRot;
    private boolean hasSafePos;
    /** 被抱着时用来检测团子玩家左键（挥臂）的上升沿。 */
    private boolean lastSwinging;
    /** 刚被抱起后的短暂时限（tick）：同一只右键会同时发 UseEntity + UseItem 两个包，防止同一次操作立刻又放下。 */
    private int carryGraceTicks;
    /** 抱起时为团子腾出的空快捷栏格而切走的原选中格（放下时恢复并同步客户端）；-1 表示无需恢复。 */
    private int savedCarrierHotbarSlot = -1;
    /** 粒子态地面扫描节流：记录上次扫描的 tick 与坐标，避免每 tick 向下扫 48 格方块。 */
    private long lastGroundScanTick = Long.MIN_VALUE;
    private double lastGroundScanX;
    private double lastGroundScanZ;
    /** 被手持时每 tick 扫描持有者背包太贵：改为每 4 tick 校验一次。 */
    private int heldVerifyCooldown;
    /** 被手持时切换刀/盾形态的剩余冷却 tick（服务端内部判断，防止两个形态技能交替绕过冷却）。 */
    private int heldSwitchCooldownTicks;
    /**
     * 开锁器已成功开过一次门但尚未耗尽：下一次成功开门才碎；期间禁止切换形态，
     * 任何丢弃/丢失/持有者死亡等脱离都会直接进入 200 秒粒子态（防止开一次门后白嫖）。
     */
    private boolean lockpickUsedOnce;
    /**
     * 切换形态发生在技能 useUnified 回调里，上游随后会 markSkillUsed 把冷却重置成技能定义的 0；
     * 这里标记“下一 tick 把 10s 冷却写回持有者的两个形态技能”。
     */
    private boolean pendingHeldSwitchCooldownApply;
    /** 安全点记录节流（5 tick 一次）。 */
    private int safePosCooldown;
    /** 死亡旁观 / 被变成其他角色后已释放过一次，避免每 tick 重复清理。 */
    private boolean released;
    /** serverTick 异常日志节流（避免故障时每 tick 刷屏）。 */
    private static final java.util.concurrent.atomic.AtomicLong LAST_TICK_ERROR_LOG_MS =
            new java.util.concurrent.atomic.AtomicLong(0L);

    // 两侧共用的落地/位移检测
    private double lastX;
    private double lastZ;
    private boolean lastOnGround = true;
    /** 跳跃音效降噪：每累计落地 3 次才轻轻响一次（不再每次起跳/落地都响）。 */
    private int hopsSinceSound;

    public DangoPlayerComponent(Player player) {
        this.player = player;
    }

    @Override
    public Player getPlayer() {
        return player;
    }

    /** 让全部客户端都知道团子的阶段（渲染/视角需要）。 */
    @Override
    public boolean shouldSyncWith(ServerPlayer recipient) {
        return true;
    }

    // ============================================================
    // 生命周期
    // ============================================================

    @Override
    public void init() {
        if (player == null) return;
        boolean server = player.level() != null && !player.level().isClientSide();
        if (server && player instanceof ServerPlayer sp) {
            // 初始化前清理上一轮可能残留的粒子实体 / 被抱时借走的快捷栏选中格 / 被手持时留在持有者身上的团子物品
            if (phase != PHASE_NORMAL || particleEntityId >= 0 || savedCarrierHotbarSlot >= 0 || holderUuid != null) {
                stripHolderArtifacts(sp);
                restoreCarriedHotbarSlot(sp, holderUuid);
            }
        }
        this.phase = PHASE_NORMAL;
        this.phaseTicks = 0;
        this.form = FORM_KNIFE;
        this.expanded = false;
        this.holderUuid = null;
        clearPettingNoSync();
        this.masterUuid = null;
        this.factionKind = FACTION_NONE;
        this.factionRoleId = "";
        this.factionNeutralForKiller = false;
        this.factionNeutralForInnocent = false;
        clearSettlementFaction();
        this.particleEntityId = -1;
        this.released = false;
        this.splatSeq = 0;
        this.hasSafePos = false;
        resetTransientState();
        this.lastX = player.getX();
        this.lastZ = player.getZ();
        this.lastOnGround = player.onGround();
        if (server && player instanceof ServerPlayer sp) {
            // 只清理团子刀/盾物品；绝不能 clearContent() —— 角色组件初始化晚于开局发钥匙/信，会把房间钥匙清掉
            clearDangoItemsOnly(sp);
            sp.setInvisible(false);
            sp.noPhysics = false;
            sp.setHealth(sp.getMaxHealth());
            sp.clearFire();
            sp.setRemainingFireTicks(0);
            sp.refreshDimensions();
            updateSafePos(sp);
        }
        sync();
    }

    @Override
    public void clear() {
        if (player == null) return;
        if (player instanceof ServerPlayer sp) {
            // 统一清理：HELD/PARTICLE/CARRIED 残留（持有者身上物品、粒子实体、借走的快捷栏选中格）
            stripHolderArtifacts(sp);
            restoreCarriedHotbarSlot(sp, holderUuid);
            if (phase == PHASE_CONCUSSION) {
                sp.removeEffect(MobEffects.BLINDNESS);
                sp.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                // 倒地隔离效果由 DangoDownedRules 挂上，clear() 里同步清掉（只清本规则挂的）
                sp.removeEffect(ModEffects.VOICE_SILENCE);
                sp.removeEffect(ModEffects.CHAT_BAN);
            }
            restorePlayerFlags(sp);
        }
        if (player != null) {
            ModRoles.clearActiveDangoState(player.getUUID());
            DangoDownedRules.clear(player.getUUID());
        }
        this.phase = PHASE_NORMAL;
        this.phaseTicks = 0;
        this.form = FORM_KNIFE;
        this.holderUuid = null;
        this.factionKind = FACTION_NONE;
        this.factionRoleId = "";
        this.factionNeutralForKiller = false;
        this.factionNeutralForInnocent = false;
        clearSettlementFaction();
        clearPettingNoSync();
        this.masterUuid = null;
        this.particleEntityId = -1;
        this.expanded = false;
        this.splatSeq = 0;
        this.hasSafePos = false;
        this.released = false;
        resetTransientState();
        this.lastX = player.getX();
        this.lastZ = player.getZ();
        this.lastOnGround = player.onGround();
        sync();
    }

    // ============================================================
    // 同步
    // ============================================================

    public void sync() {
        if (player == null) return;
        try {
            refreshHolderIndex();
            if (player.level() == null) return;
            // 碎裂倒地状态的语音/瞄准隔离统一在 sync 里同步（覆盖 startConcussion、finishConcussion、
            // clear、forceResetForRound、releaseDangoState、断线等全部阶段切换与清场路径）
            if (!player.level().isClientSide() && player instanceof ServerPlayer dangoSp) {
                DangoDownedRules.syncDownedState(dangoSp, phase == PHASE_CONCUSSION && !released);
            }
            // 记录本局最后一次有效阵营，作为结算快照兜底（即使 OnGameEnd 时活字段已被其他清场逻辑复位）
            if (!settlementFactionFrozen && factionKind != FACTION_NONE) {
                settlementFactionKind = factionKind;
                settlementFactionRoleId = factionRoleId == null ? "" : factionRoleId;
                settlementNeutralForKiller = factionNeutralForKiller;
                settlementNeutralForInnocent = factionNeutralForInnocent;
            }
            // 同步给上游 SRERole 单例：阵营/存活计数/胜利判定/杀人奖励都要跟着团子当前阵营走（按玩家 UUID 记录，多团子互不覆盖）
            ModRoles.updateDangoState(player.getUUID(), factionKind, factionNeutralForKiller, factionNeutralForInnocent);
            SparseRoleSlotKey.registered(PathsroleComponents.DANGO_PLAYER_KEY).sync(player);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] Failed to sync dango component for {}",
                    player.getUUID(), t);
        }
    }

    /** 按当前阶段与 holderUuid 更新反向索引；只替换本团子自己的旧条目，O(1) 不做全表扫描。 */
    private void refreshHolderIndex() {
        UUID self = player != null ? player.getUUID() : null;
        if (self == null) return;
        UUID prevCarrier = indexedCarrier;
        UUID prevHeld = indexedHeldHolder;
        if (prevCarrier != null && !prevCarrier.equals(holderUuid)) {
            CARRIED_BY.remove(prevCarrier, self);
            indexedCarrier = null;
        }
        if (prevHeld != null && !prevHeld.equals(holderUuid)) {
            HELD_BY.remove(prevHeld, self);
            indexedHeldHolder = null;
        }
        if (released || holderUuid == null) {
            if (prevCarrier != null) { CARRIED_BY.remove(prevCarrier, self); indexedCarrier = null; }
            if (prevHeld != null) { HELD_BY.remove(prevHeld, self); indexedHeldHolder = null; }
            return;
        }
        if (phase == PHASE_CARRIED) {
            if (prevHeld != null) { HELD_BY.remove(prevHeld, self); indexedHeldHolder = null; }
            CARRIED_BY.put(holderUuid, self);
            indexedCarrier = holderUuid;
        } else if (phase == PHASE_HELD) {
            if (prevCarrier != null) { CARRIED_BY.remove(prevCarrier, self); indexedCarrier = null; }
            HELD_BY.put(holderUuid, self);
            indexedHeldHolder = holderUuid;
        } else {
            if (prevCarrier != null) { CARRIED_BY.remove(prevCarrier, self); indexedCarrier = null; }
            if (prevHeld != null) { HELD_BY.remove(prevHeld, self); indexedHeldHolder = null; }
        }
    }

    /** 当前正抱着某只团子的团子玩家 UUID（可能为脏数据，调用方需用 {@link #forgetHolderIndex} 清理）。 */
    @Nullable
    public static UUID carriedDangoOf(@Nullable UUID carrierId) {
        return carrierId == null ? null : CARRIED_BY.get(carrierId);
    }

    /** 当前正手持某只团子的团子玩家 UUID（可能为脏数据，调用方需用 {@link #forgetHolderIndex} 清理）。 */
    @Nullable
    public static UUID heldDangoOf(@Nullable UUID holderId) {
        return holderId == null ? null : HELD_BY.get(holderId);
    }

    /** 清理失效索引项（仅当映射仍指向该团子时才移除，避免误删新状态）。 */
    public static void forgetHolderIndex(@Nullable UUID holderId, @Nullable UUID dangoId, boolean carried) {
        if (holderId == null || dangoId == null) return;
        if (carried) {
            CARRIED_BY.remove(holderId, dangoId);
        } else {
            HELD_BY.remove(holderId, dangoId);
        }
    }

    /** 玩家断线时清理以他为键的抱持/手持索引（他可能正抱着/拿着某只团子）。 */
    public static void clearHolderIndexesFor(@Nullable UUID holderId) {
        if (holderId == null) return;
        CARRIED_BY.remove(holderId);
        HELD_BY.remove(holderId);
    }

    /** 该团子当前正被该玩家抱着/手持（索引+真实状态双向校验）。 */
    private boolean isHolderIndexedBy(@Nullable UUID holderId, boolean carried) {
        if (holderId == null || holderUuid == null || released) return false;
        if (!holderId.equals(holderUuid)) return false;
        return carried ? phase == PHASE_CARRIED : phase == PHASE_HELD;
    }

    @Override
    public void writeToSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        tag.putInt("Phase", phase);
        tag.putInt("PhaseTicks", phaseTicks);
        tag.putInt("Form", form);
        tag.putBoolean("Expanded", expanded);
        tag.putBoolean("LockpickUsedOnce", lockpickUsedOnce);
        tag.putInt("SplatSeq", splatSeq);
        tag.putInt("FactionKind", factionKind);
        tag.putString("FactionRole", factionRoleId);
        tag.putBoolean("FactionNeutralKiller", factionNeutralForKiller);
        tag.putBoolean("FactionNeutralInnocent", factionNeutralForInnocent);
        // 同步 released：客户端用于判断旧组件是否已释放，避免把“服务端已释放”的残留状态当活跃团子
        tag.putBoolean("Released", released);
        if (holderUuid != null) {
            tag.putString("Holder", holderUuid.toString());
        }
        if (masterUuid != null) {
            tag.putString("Master", masterUuid.toString());
        }
        if (petterUuid != null) {
            tag.putString("Petter", petterUuid.toString());
        }
        tag.putInt("PetTicks", petTicks);
    }

    @Override
    public void readFromSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        if (tag == null) return;
        int rawPhase = tag.getInt("Phase");
        phase = rawPhase >= PHASE_NORMAL && rawPhase <= PHASE_CARRIED ? rawPhase : PHASE_NORMAL;
        phaseTicks = Math.max(0, tag.getInt("PhaseTicks"));
        int rawForm = tag.getInt("Form");
        form = isValidForm(rawForm) ? rawForm : FORM_KNIFE;
        expanded = tag.getBoolean("Expanded");
        lockpickUsedOnce = tag.getBoolean("LockpickUsedOnce");
        splatSeq = Math.max(0, tag.getInt("SplatSeq"));
        int rawFaction = tag.getInt("FactionKind");
        factionKind = rawFaction >= FACTION_NONE && rawFaction <= FACTION_NEUTRAL ? rawFaction : FACTION_NONE;
        String rawRole = tag.getString("FactionRole");
        factionRoleId = rawRole == null ? "" : rawRole;
        factionNeutralForKiller = tag.getBoolean("FactionNeutralKiller");
        factionNeutralForInnocent = tag.getBoolean("FactionNeutralInnocent");
        released = tag.getBoolean("Released");
        // 双端都写回 SRERole 单例：客户端直觉/名字颜色也按团子当前阵营走（专用服客户端不会再一直停在未定义粉色）
        ModRoles.updateDangoState(player != null ? player.getUUID() : null,
                factionKind, factionNeutralForKiller, factionNeutralForInnocent);
        holderUuid = tag.contains("Holder") ? parseUuid(tag.getString("Holder")) : null;
        masterUuid = tag.contains("Master") ? parseUuid(tag.getString("Master")) : null;
        petterUuid = tag.contains("Petter") ? parseUuid(tag.getString("Petter")) : null;
        petTicks = Math.max(0, tag.getInt("PetTicks"));
        // 双端同步倒地索引：客户端 isPickable 注入才能跳过倒地团子（枪械/小刀目标选择）
        DangoDownedRules.setDownedClient(player != null ? player.getUUID() : null,
                phase == PHASE_CONCUSSION && !released);
        // 客户端按同步到的阶段/体型刷新视线高度，避免镜头停在正常玩家眼高
        refreshClientDimensions(player);
    }

    @Nullable
    private static UUID parseUuid(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            return UUID.fromString(raw);
        } catch (Throwable e) {
            return null;
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean CLIENT_DIMENSION_REFRESH_WARNED =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /**
     * 客户端刷新玩家缓存的碰撞箱与视线高度（本地玩家与远程玩家都适用）：
     * 上游 DIMENSIONS 钩子只影响动态的 getDimensions(pose)，服务端 refreshDimensions() 不会同步到客户端，
     * 客户端缓存的 eyeHeight 会一直停在正常玩家的 1.62 格——表现为团子（0.5 格方块，眼高应 0.25 格）
     * 第一/第三人称镜头仍按正常玩家眼高，甚至被抱时镜头浮在手部上方 1.62 格。
     * 仅在缓存与期望尺寸不一致时才 refreshDimensions()，镜像无法看到尺寸变化等异常只记一次日志。
     */
    public static void refreshClientDimensions(@Nullable Player target) {
        if (target == null || target.level() == null || !target.level().isClientSide()) return;
        try {
            EntityDimensions expected = target.getDimensions(target.getPose());
            boolean mismatch = Math.abs(target.getEyeHeight() - expected.eyeHeight()) > 1.0e-3F
                    || Math.abs(target.getBbHeight() - expected.height()) > 1.0e-3F
                    || Math.abs(target.getBbWidth() - expected.width()) > 1.0e-3F;
            if (mismatch) {
                target.refreshDimensions();
            }
        } catch (Throwable t) {
            if (CLIENT_DIMENSION_REFRESH_WARNED.compareAndSet(false, true)) {
                PathsRoleMod.LOGGER.warn("[pathsrole] Failed to refresh client dimensions for {}",
                        target.getUUID(), t);
            }
        }
    }

    // ============================================================
    // 读取
    // ============================================================

    public int getPhase() {
        return phase;
    }

    public int getPhaseTicks() {
        return phaseTicks;
    }

    public int getForm() {
        return form;
    }

    public boolean isExpanded() {
        return expanded;
    }

    /** 粒子态坠地散落触发计数（变化时客户端播放散落动画）。 */
    public int getSplatSeq() {
        return splatSeq;
    }

    /** 已因死亡旁观 / 变成其他角色而释放团子状态（不再是团子玩法）。 */
    public boolean isReleased() {
        return released;
    }

    /**
     * 当前团子立方体应有的边长（格）：
     *  - 常态 / 膨胀：0.5 格 ↔ 1 格（{@link #BASE_BODY_SIDE} / {@link #EXPANDED_BODY_SIDE}）；
     *  - 变硬：在当前体型基础上放大 2 倍：未膨胀 0.5 → 1 格；已膨胀 1 → 2 格。
     */
    public float getBodySide() {
        if (phase == PHASE_HARDENED) {
            return (expanded ? EXPANDED_BODY_SIDE : BASE_BODY_SIDE) * HARDEN_SIZE_SCALE;
        }
        return expanded ? EXPANDED_BODY_SIDE : BASE_BODY_SIDE;
    }

    /**
     * 这些阶段锁住玩家本体 travel：被拿着（物品）、被抱走、碎裂状态、变硬定身、被抚摸定身。
     * 粒子态不在此列：粒子态由真实实体 + 玩家正常碰撞负责撞墙，不能穿墙。
     */
    public boolean locksTravel() {
        return phase == PHASE_HELD || phase == PHASE_CARRIED || phase == PHASE_CONCUSSION
                || phase == PHASE_HARDENED || isPetting();
    }

    public boolean ignoresPhysics() {
        return phase == PHASE_HELD || phase == PHASE_CARRIED || phase == PHASE_CONCUSSION;
    }

    public int getFactionKind() {
        return factionKind;
    }

    public String getFactionRoleId() {
        return factionRoleId;
    }

    @Nullable
    public UUID getHolderUuid() {
        return holderUuid;
    }

    /** 认的主人（完成 3 秒抚摸的玩家）；没被抚摸过 / 焕然一新后为 null。 */
    @Nullable
    public UUID getMasterUuid() {
        return masterUuid;
    }

    /** 当前是否正在被玩家抚摸（3 秒动画进行中）。 */
    public boolean isPetting() {
        return petterUuid != null && petTicks > 0;
    }

    @Nullable
    public UUID getPetterUuid() {
        return petterUuid;
    }

    public int getPetTicks() {
        return petTicks;
    }

    public boolean isUndefinedFaction() {
        return factionKind == FACTION_NONE;
    }

    /** 是否处于“蹲下右键抚摸 3 秒就能定义阵营”的状态（抚摸进行中或已归属后都不能再被摸）。 */
    public boolean canBeTouched() {
        return phase == PHASE_NORMAL && factionKind == FACTION_NONE && petterUuid == null;
    }

    /**
     * 是否免疫一切伤害（变硬 / 被拿着 / 被抱着 / 倒地）。
     * 粒子态不再免伤：会正常吃伤害，且一旦遭到攻击会立刻散架进入碎裂状态。
     */
    public boolean isDamageImmune() {
        return phase == PHASE_HARDENED
                || phase == PHASE_HELD || phase == PHASE_CONCUSSION
                || phase == PHASE_CARRIED;
    }

    // ============================================================
    // 阵营 / 胜利
    // ============================================================

    /** 被某个玩家抚摸满 3 秒：团子认其为主，归属其所在阵营，之后无法再被抚摸。 */
    public void setFactionFromToucher(@Nullable ServerPlayer toucher) {
        if (toucher == null || toucher.level() == null || toucher.isRemoved()) return;
        masterUuid = toucher.getUUID();
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(toucher.level());
        SRERole role = gameWorld == null ? null : gameWorld.getRole(toucher);
        String roleId = roleIdOf(role);
        if (role == null || roleId == null || roleId.isEmpty()) {
            // 兜底：按平民处理
            factionKind = FACTION_CIVILIAN;
            factionRoleId = "";
            factionNeutralForKiller = false;
            factionNeutralForInnocent = false;
        } else if (role.canUseKiller() || role.isKillerTeam()) {
            factionKind = FACTION_KILLER;
            factionRoleId = roleId;
            factionNeutralForKiller = role.isNeutralForKiller();
            factionNeutralForInnocent = role.isNeutralForInnocent();
        } else if (role.isNeutrals() || role.isVigilanteTeam()) {
            factionKind = FACTION_NEUTRAL;
            factionRoleId = roleId;
            factionNeutralForKiller = role.isNeutralForKiller();
            factionNeutralForInnocent = role.isNeutralForInnocent();
        } else {
            factionKind = FACTION_CIVILIAN;
            factionRoleId = roleId;
            factionNeutralForKiller = false;
            factionNeutralForInnocent = false;
        }
        sync();
    }

    @Nullable
    private static String roleIdOf(@Nullable SRERole role) {
        if (role == null) return null;
        try {
            return role.identifier() == null ? null : role.identifier().toString();
        } catch (Throwable t) {
            return null;
        }
    }

    // ============================================================
    // 蹲下抚摸 3 秒认主（抚摸者不无敌）
    // ============================================================

    /** 清掉抚摸计时与抚摸者记录（不广播、不 sync；供清理/复位使用）。 */
    private void clearPettingNoSync() {
        petterUuid = null;
        petTicks = 0;
        petAnchorValid = false;
    }

    /**
     * 开始抚摸：必须由其他玩家蹲下（isShiftKeyDown）右键未归属的普通团子触发；
     * 持续 3 秒（60 tick）；打断/离开/站起则取消，不改变阵营。
     */
    public boolean startPetting(ServerPlayer petter) {
        if (petter == null || petter == player) return false;
        if (!(player instanceof ServerPlayer dango)) return false;
        if (dango.level() == null || dango.level().isClientSide() || dango.serverLevel() == null) return false;
        if (petter.isRemoved() || petter.level() == null || petter.level().isClientSide()) return false;
        if (phase != PHASE_NORMAL || factionKind != FACTION_NONE || petterUuid != null) return false;
        if (!isValidCarrier(petter)) return false;
        if (petter.level() != dango.level()) return false;
        if (!petter.isShiftKeyDown()) return false;
        if (petter.distanceToSqr(dango) > PETTING_MAX_DISTANCE * PETTING_MAX_DISTANCE) return false;

        petterUuid = petter.getUUID();
        petTicks = PETTING_TICKS;
        // 被抚摸期间定身：记录锚点并立刻清掉速度，之后每 tick 由 lockPettingAtAnchor 锁回
        petAnchorX = dango.getX();
        petAnchorY = dango.getY();
        petAnchorZ = dango.getZ();
        petAnchorValid = true;
        dango.setDeltaMovement(Vec3.ZERO);
        dango.fallDistance = 0F;
        dango.hurtMarked = true;
        // 抚摸动画：蹲姿 + 连续挥手拍一拍 + 团子冒爱心
        petter.swing(InteractionHand.MAIN_HAND, true);
        spawnPettingHearts(dango, 3);
        dango.level().playSound(null, dango.getX(), dango.getY(), dango.getZ(),
                SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS, 0.28F, 1.3F);
        petter.displayClientMessage(Component.translatable("message.pathsrole.dango.petting",
                formatSeconds(petTicks)), true);
        sync();
        return true;
    }

    /**
     * 中立角色抚摸：只播放一次抚摸动画（挥手 + 爱心 + 音效），不进入 3 秒认主计时、
     * 不定身、不改变阵营，也不写同步。用于「被其他中立角色抚摸时不产生机制效果，仅播放抚摸动画」。
     */
    public void playPettingAnimationOnly(@Nullable ServerPlayer petter) {
        if (petter == null || petter == player || petter.isRemoved()) return;
        if (petter.level() == null || petter.level().isClientSide()) return;
        if (!(player instanceof ServerPlayer dango) || dango.level() == null || dango.level().isClientSide()) return;
        // 服务端防护：与 startPetting 同口径，只允许存活非旁观、同世界、蹲下、有效距离内、尚未认主的普通团子播动画
        if (!isValidCarrier(petter)) return;
        if (petter.level() != dango.level()) return;
        if (!petter.isShiftKeyDown()) return;
        if (petter.distanceToSqr(dango) > PETTING_MAX_DISTANCE * PETTING_MAX_DISTANCE) return;
        if (!canBeTouched()) return;
        petter.swing(InteractionHand.MAIN_HAND, true);
        spawnPettingHearts(dango, 3);
        dango.level().playSound(null, dango.getX(), dango.getY(), dango.getZ(),
                SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS, 0.28F, 1.3F);
    }

    /** 被抚摸 3 秒完成：正式认抚摸者为主、归属其阵营；之后无法再被抚摸。 */
    private void finishPetting(@Nullable ServerPlayer petter) {
        petterUuid = null;
        petTicks = 0;
        petAnchorValid = false;
        if (petter == null || petter.level() == null || petter.isRemoved()) {
            sync();
            return;
        }
        setFactionFromToucher(petter); // 内含 sync()
        if (player instanceof ServerPlayer dango && dango.level() != null) {
            spawnPettingHearts(dango, 10);
            dango.level().playSound(null, dango.getX(), dango.getY(), dango.getZ(),
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.35F, 1.25F);
        }
        petter.displayClientMessage(Component.translatable("message.pathsrole.dango.petting_done"), true);
    }

    /** 取消抚摸（站起/走远/死亡/换阶段/开技能）：不改变阵营。 */
    public void cancelPetting(boolean notify) {
        if (petterUuid == null) return;
        UUID petterId = petterUuid;
        clearPettingNoSync();
        if (notify && player instanceof ServerPlayer dango && dango.level() != null && !dango.level().isClientSide) {
            Player p = dango.level().getPlayerByUUID(petterId);
            if (p instanceof ServerPlayer ps) {
                ps.displayClientMessage(Component.translatable("message.pathsrole.dango.petting_cancelled"), true);
            }
        }
        sync();
    }

    private void tickPetting(ServerPlayer dango) {
        if (dango == null || dango.level() == null || petterUuid == null) return;
        // 阶段变化（非 NORMAL）已由 serverTick 统一取消抚摸，这里只处理“仍在 NORMAL 但已归属”的异常
        if (factionKind != FACTION_NONE) {
            cancelPetting(false);
            return;
        }
        Player raw = dango.level().getPlayerByUUID(petterUuid);
        ServerPlayer petter = raw instanceof ServerPlayer ps && !ps.isRemoved() ? ps : null;
        boolean valid = petter != null
                && petter.level() == dango.level()
                && isValidCarrier(petter)
                && petter.isShiftKeyDown()
                && petter.distanceToSqr(dango) <= PETTING_MAX_DISTANCE * PETTING_MAX_DISTANCE;
        if (!valid) {
            cancelPetting(true);
            return;
        }
        if (--petTicks <= 0) {
            finishPetting(petter);
            return;
        }
        if (petTicks % PETTING_SWING_INTERVAL_TICKS == 0) {
            petter.swing(InteractionHand.MAIN_HAND, true);
            spawnPettingHearts(dango, 1);
            petter.displayClientMessage(Component.translatable("message.pathsrole.dango.petting",
                    formatSeconds(petTicks)), true);
            sync();
        }
    }

    private static String formatSeconds(int ticks) {
        return String.format(java.util.Locale.ROOT, "%.1f", ticks / 20.0F);
    }

    private static void spawnPettingHearts(ServerPlayer dango, int count) {
        if (dango == null || count <= 0) return;
        if (!(dango.level() instanceof ServerLevel level)) return;
        float side = Math.max(0.5F, dango.getBbWidth());
        level.sendParticles(ParticleTypes.HEART,
                dango.getX(), dango.getY() + side * 0.8D + 0.12D, dango.getZ(),
                count, 0.22D, 0.12D, 0.22D, 0.01D);
    }

    /** 该玩家是否与团子当前归属阵营同阵营（阵营全灭等统计口径；拿起资格用 {@link #canPickUpAsFactionMember}）。 */
    public boolean matchesFaction(@Nullable ServerPlayer candidate) {
        if (factionKind == FACTION_NONE || candidate == null || candidate.level() == null) return false;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(candidate.level());
        SRERole role = gameWorld == null ? null : gameWorld.getRole(candidate);
        if (role == null) return false;
        String roleId = roleIdOf(role);
        return switch (factionKind) {
            case FACTION_CIVILIAN -> role.isInnocent() && !role.isVigilanteTeam();
            case FACTION_KILLER -> role.canUseKiller() || role.isKillerTeam();
            case FACTION_NEUTRAL -> role.isNeutrals()
                    || (roleId != null && roleId.equals(factionRoleId));
            default -> false;
        };
    }

    /**
     * 该玩家是否有资格在 READY 窗口内把团子拿起成刀/盾：只允许团子当前真正跟随的阵营成员。
     * 与 {@link #matchesFaction} 分开，避免收紧拿起资格影响阵营全灭统计（hasLivingFactionMember）：
     *  - 跟随平民：平民阵营存活玩家（排除警长/治安官类治安阵营）；
     *  - 跟随纯杀手：仅纯杀手阵营（排除只是“对杀手友好”的第三方中立）；
     *  - 跟随杀手中立：仅认主该团子的具体角色或同为杀手中立的角色；
     *  - 跟随中立：只认最初认主/同角色的中被跟随者，不允许其他中立角色“顺便”拿起。
     * 认主角色本身始终可以拿起（按 factionRoleId 精确匹配）。
     */
    public boolean canPickUpAsFactionMember(@Nullable ServerPlayer candidate) {
        if (factionKind == FACTION_NONE || candidate == null || candidate.level() == null) return false;
        if (candidate.level().isClientSide() || candidate.isRemoved() || candidate.isSpectator()
                || candidate.isDeadOrDying() || !candidate.isAlive()) return false;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(candidate.level());
        SRERole role = gameWorld == null ? null : gameWorld.getRole(candidate);
        if (role == null) return false;
        String roleId = roleIdOf(role);
        String followedRole = factionRoleId == null ? "" : factionRoleId;
        if (!followedRole.isEmpty() && followedRole.equals(roleId)) return true;
        return switch (factionKind) {
            case FACTION_CIVILIAN -> role.isInnocent() && !role.isVigilanteTeam();
            case FACTION_KILLER -> factionNeutralForKiller
                    ? role.isNeutralForKiller()
                    : (role.canUseKiller() || role.isKillerTeam()) && !role.isNeutralForKiller();
            case FACTION_NEUTRAL -> false;
            default -> false;
        };
    }

    /** 直觉着色用：团子当前是否跟随纯杀手阵营（红）。 */
    public boolean followsPureKillerFaction() {
        return factionKind == FACTION_KILLER && !factionNeutralForKiller;
    }

    /** 直觉着色用：团子当前是否属于杀手中立（橙，isNeutralForKiller）。 */
    public boolean followsNeutralForKillerFaction() {
        return (factionKind == FACTION_KILLER || factionKind == FACTION_NEUTRAL) && factionNeutralForKiller;
    }

    /**
     * 整局结束、结算开始之前冻结当前阵营。
     * 上游 finalizeGame 的顺序是 OnGameEnd → recordWinStats；清场逻辑若在 OnGameEnd 把团子状态复位，
     * 结算时就读不到阵营了，所以必须先把阵营快照留下来给 followsWin 用。
     */
    public void freezeFactionForSettlement() {
        // 活字段还有阵营就以它为准；若已被清场逻辑复位成未定义，则保留本局最后一次有效快照
        if (factionKind != FACTION_NONE) {
            settlementFactionKind = factionKind;
            settlementFactionRoleId = factionRoleId == null ? "" : factionRoleId;
            settlementNeutralForKiller = factionNeutralForKiller;
            settlementNeutralForInnocent = factionNeutralForInnocent;
        }
        settlementFactionFrozen = true;
    }

    /** 清掉结算阵营快照（新局初始化/玩家重置时调用，避免上一局阵营影响下一局）。 */
    public void clearSettlementFaction() {
        settlementFactionFrozen = false;
        settlementFactionKind = FACTION_NONE;
        settlementFactionRoleId = "";
        settlementNeutralForKiller = false;
        settlementNeutralForInnocent = false;
    }

    /**
     * 团子是否跟随该胜利结算胜利。
     * 未定义阵营（没人摸过，或碎裂焕然一新后尚未重新认主）时谁也不跟 —— 即使平民赢了也不算它赢。
     * 已冻结结算快照时以快照为准（整局结束时活字段可能已被清场复位）。
     */
    public boolean followsWin(GameUtils.WinStatus winStatus) {
        if (winStatus == null) return false;
        final int kind = settlementFactionFrozen ? settlementFactionKind : factionKind;
        final String roleId = settlementFactionFrozen ? settlementFactionRoleId : factionRoleId;
        final boolean neutralForKiller = settlementFactionFrozen
                ? settlementNeutralForKiller : factionNeutralForKiller;
        final boolean neutralForInnocent = settlementFactionFrozen
                ? settlementNeutralForInnocent : factionNeutralForInnocent;
        return switch (kind) {
            case FACTION_CIVILIAN -> winStatus == GameUtils.WinStatus.TIME
                    || winStatus == GameUtils.WinStatus.PASSENGERS;
            case FACTION_KILLER -> winStatus == GameUtils.WinStatus.KILLERS;
            case FACTION_NEUTRAL -> {
                // 中立但明确站在某一方时跟随该方胜利（与上游 winWithKiller/winWithInnocent 语义一致）
                if (neutralForKiller && winStatus == GameUtils.WinStatus.KILLERS) {
                    yield true;
                }
                if (neutralForInnocent && (winStatus == GameUtils.WinStatus.TIME
                        || winStatus == GameUtils.WinStatus.PASSENGERS)) {
                    yield true;
                }
                if (roleId == null || roleId.isEmpty()) yield false;
                if (winStatus == GameUtils.WinStatus.NONE || winStatus == GameUtils.WinStatus.NOT_MODIFY
                        || winStatus == GameUtils.WinStatus.NO_PLAYER) {
                    yield false;
                }
                yield neutralMatchesSpecialWin(roleId, winStatus);
            }
            default -> false;
        };
    }

    /** 中立阵营的专属胜利（LOOSE_END / GAMBLER / RECORDER / NIAN_SHOU / LOVERS / CUSTOM）走上游 WinnerIds。 */
    private static boolean neutralMatchesSpecialWin(String factionRoleId, GameUtils.WinStatus winStatus) {
        try {
            var id = net.minecraft.resources.ResourceLocation.tryParse(factionRoleId);
            if (id == null) return false;
            var m = Class.forName("io.wifi.starrailexpress.game.WinnerIds")
                    .getMethod("matches", net.minecraft.resources.ResourceLocation.class,
                            GameUtils.WinStatus.class);
            return Boolean.TRUE.equals(m.invoke(null, id, winStatus));
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("Failed to query WinnerIds for neutral win '{}' ({})", factionRoleId, winStatus, t);
            return false;
        }
    }

    // ============================================================
    // 技能入口
    // ============================================================

    /** 技能：变成刀 / 变成盾 / 变成开锁器 —— 设置形态并进入 10 秒待拿起窗口。 */
    public boolean enterReady(int form) {
        if (petterUuid != null) cancelPetting(false);
        if (!isValidForm(form)) return false;
        if (phase == PHASE_READY) {
            // 已在 10 秒待拿起窗口内：按 G 可以切换成另一个形态，但不重置倒计时；同形态再按视为未生效
            if (this.form == form) return false;
            this.form = form;
            lockpickUsedOnce = false;
            sync();
            return true;
        }
        if (factionKind == FACTION_NONE || phase != PHASE_NORMAL) return false;
        this.form = form;
        this.expanded = false;
        if (player instanceof ServerPlayer sp) {
            sp.refreshDimensions();
        }
        phase = PHASE_READY;
        phaseTicks = READY_WINDOW_TICKS;
        lockpickUsedOnce = false;
        sync();
        return true;
    }

    /**
     * 技能：变硬 —— 不需要追随（被拿起）/待拿起，普通团子状态直接可用；
     * READY 待拿起时使用则取消待拿起窗口。5 秒内定身（无法移动）+ 免疫一切伤害：
     *  - 未膨胀（常态 0.5 格）→ 放大 2 倍 = 1 格；
     *  - 已膨胀（1 格）→ 同样放大 2 倍 = 2 格。
     * 变硬期间仍可用「膨胀」在 1 格 ↔ 2 格之间切换，定身与无敌效果不变。
     */
    public boolean enterHardened() {
        if (petterUuid != null) cancelPetting(false);
        if (phase != PHASE_NORMAL && phase != PHASE_READY) return false;
        phase = PHASE_HARDENED;
        phaseTicks = HARDEN_TICKS;
        hardenAnchorX = player.getX();
        hardenAnchorY = player.getY();
        hardenAnchorZ = player.getZ();
        if (player.level() != null && !player.level().isClientSide) {
            player.refreshDimensions();
        }
        sync();
        return true;
    }

    /**
     * 技能：膨胀 —— 开关切换（开启 / 关闭）。
     * 常态 0.5 格 ↔ 1 格正方体；变硬期间 1 格 ↔ 2 格（变硬定身/无敌保持）。
     * 仅在团子实体形态可用：普通 / 待拿起 / 变硬；被拿起、被抱着、粒子态、碎裂状态期间拒绝。
     */
    public boolean toggleExpand() {
        if (petterUuid != null) cancelPetting(false);
        if (phase != PHASE_NORMAL && phase != PHASE_READY && phase != PHASE_HARDENED) return false;
        expanded = !expanded;
        if (player instanceof ServerPlayer sp) {
            sp.refreshDimensions();
        }
        sync();
        return true;
    }

    // ============================================================
    // 抱起来（蹲下 + 右键）：团子待在对方手上（在身前胸手高度），左键挣脱
    // ============================================================

    /** 持有者/抱人者是否仍有效：旁观/死亡/离线/已移除视为失效；冒险与创造模式都可以持有。 */
    private static boolean isValidCarrier(ServerPlayer player) {
        if (player == null || player.isRemoved()) return false;
        if (player.level() == null || player.level().isClientSide() || player.isSpectator()) return false;
        // 与上游 isPlayerAliveAndSurvivalOrCreative 等价（role-api 未导出该便捷方法）
        if (GameUtils.isPlayerAliveAndSurvival(player)) return true;
        return player.isCreative() && player.isAlive() && !GameUtils.isPlayerSpectator(player);
    }

    /** 任意阵营玩家蹲下右键：把普通团子抱在手上（待拿起的刀/盾不走抱起，必须右键拿起）。 */
    public boolean startCarried(@Nullable ServerPlayer carrier) {
        if (carrier == null || carrier == player || carrier.isRemoved()) return false;
        if (petterUuid != null) cancelPetting(false);
        if (phase != PHASE_NORMAL) return false;
        // 抱起不受阵营限制：抱人者与团子当前归属阵营可以完全不同。
        // 阵营限制只保留在 READY 窗口内把团子拿起成刀/盾（pickUpBy）。
        if (!(player instanceof ServerPlayer sp)) return false;
        if (sp.level() == null || sp.level().isClientSide() || sp.serverLevel() == null
                || carrier.level() == null || carrier.level().isClientSide()
                || carrier.serverLevel() == null) return false;
        // 服务端防护：与 startPetting 一致，校验抱人者存活/非旁观、同世界、在有效交互距离内
        if (!isValidCarrier(carrier)) return false;
        // 个人冷却：该抱起者累计抱起 2 次后进入 60 秒冷却；冷却只作用于抱起者本人，其他人仍可抱起团子
        if (!DangoCarryCooldowns.canCarry(carrier)) return false;
        if (carrier.level() != sp.level()) return false;
        if (carrier.distanceToSqr(sp) > PETTING_MAX_DISTANCE * PETTING_MAX_DISTANCE) return false;

        // 抱起来会占用一个空快捷栏格：自动切到离当前选中格最近的空位；没有空位则无法抱起
        int emptySlot = findNearestEmptyHotbarSlot(carrier);
        if (emptySlot < 0) {
            if (carrier.connection != null) {
                carrier.displayClientMessage(Component.translatable("message.pathsrole.dango.carry_no_slot"), true);
            }
            return false;
        }
        savedCarrierHotbarSlot = -1;
        if (emptySlot != carrier.getInventory().selected) {
            savedCarrierHotbarSlot = carrier.getInventory().selected;
            carrier.getInventory().selected = emptySlot;
            carrier.getInventory().setChanged();
            if (carrier.connection != null) {
                carrier.connection.send(new ClientboundSetCarriedItemPacket(emptySlot));
            }
        }

        phase = PHASE_CARRIED;
        phaseTicks = 0;
        holderUuid = carrier.getUUID();
        lastSwinging = sp.swinging;
        // 抱起这一下右键：客户端还会追加一个 UseItem 包触发 onUseItem 的“蹲下右键放下”，
        // 用 8 tick 宽限把“抱起来”和“放下来”隔离，避免同一次操作又被立刻放下。
        carryGraceTicks = 8;
        sp.setDeltaMovement(Vec3.ZERO);
        sp.fallDistance = 0F;
        sp.setInvisible(false);
        // 关键：noPhysics 必须保持 true —— 否则团子的碰撞箱会挤压/阻挡主人走路和跳跃
        sp.noPhysics = true;
        sp.refreshDimensions();
        double yawRad = Math.toRadians(carrier.yBodyRot);
        double reach = carriedReach(carrier.getBbWidth());
        double handY = carriedHandY(carrier.getY(), carrier.getEyeHeight());
        sp.teleportTo(carrier.serverLevel(), carrier.getX() - Math.sin(yawRad) * reach, handY,
                carrier.getZ() + Math.cos(yawRad) * reach, RelativeMovement.ROTATION, sp.getYRot(), sp.getXRot());
        sp.level().playSound(null, sp.getX(), sp.getY(), sp.getZ(),
                SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS, 0.28F, 1.1F);
        sync();
        // 成功抱起后给该抱起者累计次数；凑满 2 次即进入 60 秒个人冷却
        DangoCarryCooldowns.onCarry(carrier);
        return true;
    }

    /** 被抱时团子中心在主人身前多远（服务端 tickCarried 与客户端镜头跟随共用同一公式）。 */
    public static double carriedReach(double carrierWidth) {
        return carrierWidth * 0.5D + BASE_BODY_SIDE * 0.5D + 0.08D;
    }

    /** 被抱时团子中心离主人脚底的高度（胸前手部，与服务端/客户端共用）。 */
    public static double carriedHandY(double carrierY, double carrierEyeHeight) {
        return carrierY + carrierEyeHeight * 0.62D;
    }

    /** 从当前选中快捷栏格向左右找最近的空格（0..8）；整条快捷栏都满了返回 -1。 */
    public static int findNearestEmptyHotbarSlot(ServerPlayer carrier) {
        if (carrier == null) return -1;
        var inv = carrier.getInventory();
        int cur = Math.max(0, Math.min(8, inv.selected));
        for (int d = 0; d <= 8; d++) {
            int left = cur - d;
            if (left >= 0 && inv.getItem(left).isEmpty()) return left;
            int right = cur + d;
            if (d != 0 && right <= 8 && inv.getItem(right).isEmpty()) return right;
        }
        return -1;
    }

    /** 团子玩家左键挣脱（或载体失效）：落回普通团子，阵营保留。 */
    public void releaseCarried(@Nullable ServerPlayer sp) {
        if (sp == null || sp.level() == null || sp.level().isClientSide() || sp.serverLevel() == null) return;
        if (phase != PHASE_CARRIED) return;
        UUID carrierId = holderUuid;
        phase = PHASE_NORMAL;
        phaseTicks = 0;
        holderUuid = null;
        lastSwinging = false;
        carryGraceTicks = 0;
        restoreCarriedHotbarSlot(sp, carrierId);
        restorePlayerFlags(sp);
        sp.noPhysics = false;
        sp.setDeltaMovement(Vec3.ZERO);
        sp.fallDistance = 0F;
        sp.refreshDimensions();
        // 松手时只对齐一次位置并保留团子玩家自己的视角（不再每 tick 发传送包造成镜头卡顿）
        sp.teleportTo(sp.serverLevel(), sp.getX(), sp.getY(), sp.getZ(), RelativeMovement.ROTATION,
                sp.getYRot(), sp.getXRot());
        sync();
    }

    /** 放下/松开团子后，把主人抱起时被临时切走的快捷栏选中格恢复并同步客户端。 */
    private void restoreCarriedHotbarSlot(ServerPlayer sp, @Nullable UUID carrierId) {
        if (savedCarrierHotbarSlot < 0) return;
        int slot = savedCarrierHotbarSlot;
        savedCarrierHotbarSlot = -1;
        if (sp == null || sp.level() == null || carrierId == null) return;
        Player raw = sp.level().getPlayerByUUID(carrierId);
        if (!(raw instanceof ServerPlayer carrier)) return;
        var inv = carrier.getInventory();
        int target = Math.max(0, Math.min(8, slot));
        if (inv.selected != target) {
            inv.selected = target;
            inv.setChanged();
            if (carrier.connection != null) {
                carrier.connection.send(new ClientboundSetCarriedItemPacket(target));
            }
        }
    }

    /** 抱着团子的主人按 Q（丢弃键）：把团子放下（回到普通团子，阵营保留）。 */
    public boolean releaseCarriedByQ(ServerPlayer carrier) {
        if (carrier == null || phase != PHASE_CARRIED || holderUuid == null
                || !holderUuid.equals(carrier.getUUID())) return false;
        int savedGrace = carryGraceTicks;
        carryGraceTicks = 0;
        boolean ok = releaseCarriedByCarrier(carrier);
        if (!ok) carryGraceTicks = savedGrace;
        return ok;
    }

    /** 抱着团子时把团子放下（Q 键调用；保留 8 tick 宽限给误触的右键余包使用）。 */
    public boolean releaseCarriedByCarrier(ServerPlayer carrier) {
        if (carrier == null || phase != PHASE_CARRIED || holderUuid == null
                || !holderUuid.equals(carrier.getUUID())) return false;
        // 刚抱起来的 8 tick 内忽略放下（同一只右键的 UseItem 后续包），隔离抱起与放下
        if (carryGraceTicks > 0) return false;
        if (!(player instanceof ServerPlayer sp)) return false;
        if (sp.level() == null || sp.level().isClientSide()) return false;
        sp.level().playSound(null, sp.getX(), sp.getY(), sp.getZ(),
                SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS, 0.22F, 0.95F);
        releaseCarried(sp);
        return true;
    }

    /**
     * 团子自行挣脱（左键挥臂 / 空格）统一按「放下」处理：与主人按 Q 放下走同一路径，不受阵营限制。
     * 载体仍在线时调用 releaseCarriedByCarrier（与按 Q 放下同款：跳过 8 tick 防误触宽限、播松手音效），
     * 载体已离线/失效时与 tickCarried 的自动松手一致，直接落地。
     */
    public boolean escapeCarriedAsPutDown(@Nullable ServerPlayer sp) {
        if (sp == null || sp.level() == null || sp.level().isClientSide() || sp.serverLevel() == null) return false;
        // 服务端防护：只允许团子本人挣脱；其他人即使拿到组件也不得替它解除抱持
        if (player == null || !sp.getUUID().equals(player.getUUID())) return false;
        if (phase != PHASE_CARRIED || holderUuid == null) return false;
        Player raw = sp.level().getPlayerByUUID(holderUuid);
        if (raw instanceof ServerPlayer carrier && !carrier.isRemoved()) {
            // 挣脱是团子的明确意图，与「同一次右键余包」宽限无关：与按 Q 放下同款跳过宽限后再走放下入口
            int savedGrace = carryGraceTicks;
            carryGraceTicks = 0;
            boolean ok = releaseCarriedByCarrier(carrier);
            if (!ok) carryGraceTicks = savedGrace;
            return ok;
        }
        releaseCarried(sp);
        return true;
    }

    private void tickCarried(ServerPlayer sp) {
        if (sp == null || sp.isRemoved() || sp.level() == null || sp.serverLevel() == null) return;
        if (carryGraceTicks > 0) carryGraceTicks--;
        if (holderUuid == null) {
            releaseCarried(sp);
            return;
        }
        Player carrier = sp.level().getPlayerByUUID(holderUuid);
        if (!(carrier instanceof ServerPlayer cs) || cs.isRemoved() || !isValidCarrier(cs)) {
            // 抱着自己的玩家死亡/离线/旁观：自动松手落地
            releaseCarried(sp);
            return;
        }
        // 抱持期间的快捷栏选中格/副手交换/创造槽/中键拾取由上游 LOCK_CONTAINER_AND_VEHICLE 在包入口拦截并自动 resync
        // 团子玩家左键（挥臂）→ 挣脱：视为放下，统一走放下路径（不受阵营限制）
        boolean swinging = sp.swinging;
        boolean justSwung = swinging && !lastSwinging;
        lastSwinging = swinging;
        if (justSwung) {
            escapeCarriedAsPutDown(sp);
            return;
        }
        // 抱在主人身前手上（胸/手高度），不再锁在头顶；全程 noPhysics=true + 极小碰撞箱，不挤压、不阻挡主人
        sp.noPhysics = true;
        sp.setInvisible(false);
        sp.setDeltaMovement(Vec3.ZERO);
        sp.fallDistance = 0F;
        double yawRad = Math.toRadians(cs.yBodyRot);
        double reach = carriedReach(cs.getBbWidth());
        double handY = carriedHandY(cs.getY(), cs.getEyeHeight());
        // 服务端只更新坐标，不发传送包；客户端镜头按主人插值位置平滑跟随（无卡顿、保留自由视角）
        sp.setPos(cs.getX() - Math.sin(yawRad) * reach, handY, cs.getZ() + Math.cos(yawRad) * reach);
    }

    // ============================================================
    // 被拿起 / 脱离
    // ============================================================

    /** 同阵营玩家在 READY 窗口内右键团子：团子变成他背包里的一件物品（刀/盾）。 */
    public boolean pickUpBy(ServerPlayer holder) {
        if (petterUuid != null) cancelPetting(false);
        if (phase != PHASE_READY || holder == null || holder == player || holder.isRemoved()) return false;
        if (holder.serverLevel() == null || holder.level() == null || holder.level().isClientSide()) return false;
        if (!isValidCarrier(holder)) return false;
        if (!canPickUpAsFactionMember(holder)) return false;
        if (!(player instanceof ServerPlayer dangoPlayer)) return false;
        // 服务端防护：拿起者必须存活/非旁观、与团子同世界且在交互距离内（不能隔墙/跨维度远距离拿走）
        if (dangoPlayer.level() == null || dangoPlayer.serverLevel() == null
                || holder.level() != dangoPlayer.level()) return false;
        if (holder.distanceToSqr(dangoPlayer) > PETTING_MAX_DISTANCE * PETTING_MAX_DISTANCE) return false;

        var stack = DangoEvents.createDangoStack(form, dangoPlayer.getUUID(), holder.serverLevel());
        if (!holder.getInventory().add(stack)) {
            return false; // 背包满
        }
        holder.getInventory().setChanged();
        if (holder.containerMenu != null) {
            holder.containerMenu.broadcastChanges();
        }

        phase = PHASE_HELD;
        phaseTicks = 0;
        holderUuid = holder.getUUID();
        heldVerifyCooldown = 0;
        heldSwitchCooldownTicks = 0;
        pendingHeldSwitchCooldownApply = false;
        lockpickUsedOnce = false;
        dangoPlayer.setInvisible(true);
        dangoPlayer.noPhysics = true;
        dangoPlayer.setDeltaMovement(Vec3.ZERO);
        dangoPlayer.refreshDimensions();
        dangoPlayer.teleportTo(holder.serverLevel(), holder.getX(), holder.getY(), holder.getZ(),
                RelativeMovement.ROTATION, dangoPlayer.getYRot(), dangoPlayer.getXRot());
        sync();
        return true;
    }

    /** 刀（或盾）被用掉一次之后：团子进入 200 秒粒子态。 */
    public void onFormUsedByHolder() {
        try {
            onFormUsedByHolderInternal();
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango onFormUsedByHolder failed player={}",
                    player != null ? player.getUUID() : null, t);
            forceResetHeldAfterFailure();
        }
    }

    private void onFormUsedByHolderInternal() {
        if (phase != PHASE_HELD) return;
        if (player instanceof ServerPlayer sp) {
            if (sp.isRemoved() || sp.level() == null || sp.serverLevel() == null) return;
            restorePlayerFlags(sp);
            if (holderUuid != null && sp.level() != null) {
                Player holder = sp.level().getPlayerByUUID(holderUuid);
                if (holder instanceof ServerPlayer hs) {
                    DangoEvents.stripDangoItemFromHolder(hs, sp.getUUID());
                }
            }
            sp.refreshDimensions();
        }
        holderUuid = null;
        heldSwitchCooldownTicks = 0;
        pendingHeldSwitchCooldownApply = false;
        startParticle();
    }

    /**
     * 团子玩家在被玩家手持（HELD）时自己按 Y 选“变成刀/变成盾/变成开锁器”再按 G 切换形态：
     *  - 要求当前是 HELD、目标形态与当前不同、10 秒内部冷却已好；
     *  - 找到当前持有者，把其背包/鼠标光标/容器槽位里的旧团子物品栈直接替换成新形态物品（不会多掉一个盾牌/刀/开锁器）；
     *  - 记录 10 秒共享冷却，下一 tick 写回团子玩家的三个形态技能冷却（HUD 同步显示 10s）。
     */
    public boolean switchFormWhileHeld(ServerPlayer caster, int newForm) {
        try {
            return switchFormWhileHeldInternal(caster, newForm);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango switchFormWhileHeld failed caster={} form={}",
                    caster != null ? caster.getUUID() : null, newForm, t);
            return false;
        }
    }

    private boolean switchFormWhileHeldInternal(ServerPlayer caster, int newForm) {
        if (phase != PHASE_HELD || caster == null) return false;
        if (!isValidForm(newForm)) return false;
        if (form == newForm) return false;
        // 开锁器已经开过一次门：不得再切换成刀/盾（否则可开一次门后切形态绕过耗尽）
        if (form == FORM_LOCKPICK && lockpickUsedOnce) return false;
        if (heldSwitchCooldownTicks > 0) return false;
        if (!(player instanceof ServerPlayer sp) || sp.level() == null || sp.level().isClientSide()) return false;
        // 施放技能的是被拿在手上的团子玩家本人（持有者没有团子技能），这里校验是团子本人
        if (!caster.getUUID().equals(sp.getUUID())) return false;
        if (holderUuid == null) return false;
        Player holder = sp.level().getPlayerByUUID(holderUuid);
        if (!(holder instanceof ServerPlayer hs) || hs.isRemoved() || hs.level() == null
                || hs.level().isClientSide() || hs.serverLevel() == null) return false;
        ItemStack replacement = DangoEvents.createDangoStack(newForm, sp.getUUID(), hs.serverLevel());
        if (replacement == null || replacement.isEmpty()) return false;
        if (!DangoEvents.replaceDangoStack(hs, sp.getUUID(), replacement)) return false;
        this.form = newForm;
        this.heldSwitchCooldownTicks = HELD_SWITCH_COOLDOWN_TICKS;
        this.pendingHeldSwitchCooldownApply = true;
        this.lockpickUsedOnce = false;
        hs.stopUsingItem();
        sync();
        return true;
    }

    public int getHeldSwitchCooldownTicks() {
        return heldSwitchCooldownTicks;
    }

    /** 开锁器是否已成功开过一次门（尚未耗尽）：用于禁止切换形态与脱离保护。 */
    public boolean isLockpickUsedOnce() {
        return lockpickUsedOnce;
    }

    /** 开锁器第一次成功开门成功后标记“已使用 1 次”（不消耗物品，第二次开门才耗尽）。 */
    public boolean markLockpickUsedOnce() {
        if (phase != PHASE_HELD || form != FORM_LOCKPICK || lockpickUsedOnce) return false;
        if (player == null || player.isRemoved() || player.level() == null || player.level().isClientSide()) return false;
        lockpickUsedOnce = true;
        sync();
        return true;
    }

    /** 持有者手持物品潜行右键“丢弃”/物品离开背包：团子脱离并清掉持有者手上的团子工具，回到普通团子形态（阵营保留）。 */
    public void detachToNormal(@Nullable ServerPlayer sp) {
        try {
            detachToNormalInternal(sp);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango detachToNormal failed player={}",
                    sp != null ? sp.getUUID() : null, t);
            forceResetHeldAfterFailure();
            if (sp != null) {
                try {
                    restorePlayerFlags(sp);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 异常兜底：绝不把团子卡死在 HELD，强制回到普通形态并清理残留标记。 */
    private void forceResetHeldAfterFailure() {
        try {
            if (phase != PHASE_HELD) return;
            phase = PHASE_NORMAL;
            phaseTicks = 0;
            holderUuid = null;
            heldSwitchCooldownTicks = 0;
            pendingHeldSwitchCooldownApply = false;
            heldVerifyCooldown = 0;
            lockpickUsedOnce = false;
            sync();
        } catch (Throwable ignored) {
        }
    }

    private void detachToNormalInternal(@Nullable ServerPlayer sp) {
        if (phase != PHASE_HELD || sp == null || sp.isRemoved() || sp.level() == null
                || sp.level().isClientSide() || sp.serverLevel() == null) return;
        Player anchorHolder = holderUuid != null && sp.level() != null
                ? sp.level().getPlayerByUUID(holderUuid) : null;
        if (anchorHolder instanceof ServerPlayer hs) {
            // 反复脱离保护：绝不能出现“团子掉下来了、主人手上还留着刀/盾物品”
            DangoEvents.stripDangoItemFromHolder(hs, sp.getUUID());
        }
        // 已开过一次门的开锁器：任何丢弃/丢失/持有者失效等脱离都视为耗尽，直接进入 200 秒粒子态，
        // 不走普通脱离与 30 秒变形冷却（不能让“开一次门后丢出去/让持有者死”逃避碎裂）。
        if (form == FORM_LOCKPICK && lockpickUsedOnce) {
            if (anchorHolder instanceof ServerPlayer hs) {
                DangoEvents.stripDangoItemFromHolder(hs, sp.getUUID());
            }
            onFormUsedByHolder();
            return;
        }
        lockpickUsedOnce = false;
        restorePlayerFlags(sp);
        sp.setDeltaMovement(Vec3.ZERO);
        sp.fallDistance = 0F;
        phase = PHASE_NORMAL;
        phaseTicks = 0;
        holderUuid = null;
        heldSwitchCooldownTicks = 0;
        pendingHeldSwitchCooldownApply = false;
        heldVerifyCooldown = 0;
        applyDetachFormCooldown(sp);
        sp.refreshDimensions();
        if (anchorHolder instanceof ServerPlayer hs && hs.level() == sp.level()) {
            sp.teleportTo(hs.serverLevel(), hs.getX(), hs.getY(), hs.getZ(), RelativeMovement.ROTATION,
                    sp.getYRot(), sp.getXRot());
        } else {
            sp.teleportTo(sp.serverLevel(), sp.getX(), sp.getY(), sp.getZ(), RelativeMovement.ROTATION,
                    sp.getYRot(), sp.getXRot());
        }
        sync();
    }

    /** 被丢弃 / 持有者死亡脱离后：三个变形技能（刀/盾/开锁器）共享 30 秒冷却。 */
    private static void applyDetachFormCooldown(@Nullable ServerPlayer sp) {
        if (sp == null || sp.isRemoved() || sp.level() == null || sp.level().isClientSide()) return;
        SREAbilityPlayerComponent ability = SREAbilityPlayerComponent.KEY.getNullable(sp);
        if (ability != null) {
            ability.setSkillCooldown(ModRoles.DANGO_BECOME_KNIFE_SKILL_ID, DETACH_COOLDOWN_TICKS);
            ability.setSkillCooldown(ModRoles.DANGO_BECOME_SHIELD_SKILL_ID, DETACH_COOLDOWN_TICKS);
            ability.setSkillCooldown(ModRoles.DANGO_BECOME_LOCKPICK_SKILL_ID, DETACH_COOLDOWN_TICKS);
        }
        sp.displayClientMessage(Component.translatable("message.pathsrole.dango.detach_cooldown"), true);
    }

    // ============================================================
    // 粒子态
    // ============================================================

    public void startParticle() {
        try {
            startParticleInternal();
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango startParticle failed player={}",
                    player != null ? player.getUUID() : null, t);
        }
    }

    private void startParticleInternal() {
        if (!(player instanceof ServerPlayer sp)) return;
        if (sp.isRemoved() || sp.level() == null || sp.level().isClientSide() || sp.serverLevel() == null) return;
        if (petterUuid != null) cancelPetting(false);
        if (phase == PHASE_PARTICLE) return;
        phase = PHASE_PARTICLE;
        phaseTicks = PARTICLE_TICKS;
        holderUuid = null;
        expanded = false;
        heldSwitchCooldownTicks = 0;
        pendingHeldSwitchCooldownApply = false;
        lockpickUsedOnce = false;
        discardParticleEntity(sp);
        sp.setInvisible(true);
        // 粒子态有真实实体并恢复玩家正常碰撞：不再 noPhysics 穿墙
        sp.noPhysics = false;
        sp.setDeltaMovement(Vec3.ZERO);
        sp.setHealth(sp.getMaxHealth());
        sp.fallDistance = 0F;
        sp.stopRiding();
        sp.refreshDimensions();
        particleBaseY = sp.getY();
        particleAirMaxY = sp.getY();
        lastParticleOnGround = sp.onGround();
        particleGroundY = findGroundY(sp.serverLevel(), sp.getX(), sp.getY(), sp.getZ());
        if (!sp.isCreative() && !sp.isSpectator()) {
            // 参考本模组灵梦的飞行：mayfly + flying + 灵梦同款飞行速度，并移除不可跳跃地图的 no_jumping 修饰符
            sp.getAbilities().mayfly = true;
            sp.getAbilities().flying = true;
            sp.getAbilities().setFlyingSpeed(0.018f);
            particleRemovedNoJumping = removeNoJumpingModifier(sp);
            sp.onUpdateAbilities();
        }
        spawnParticleEntity(sp);
        // 从被拿着/被抱着的镜头高度对齐回实体位置（保留团子自己的朝向）；只发一次传送包
        sp.teleportTo(sp.serverLevel(), sp.getX(), sp.getY(), sp.getZ(), RelativeMovement.ROTATION,
                sp.getYRot(), sp.getXRot());
        sync();
    }

    /** 粒子态的真实实体：跟随团子玩家、有碰撞箱、负责客户端皮肤粒子群渲染。 */
    private void spawnParticleEntity(ServerPlayer sp) {
        if (sp == null || sp.isRemoved() || sp.level() == null || sp.level().isClientSide()
                || sp.serverLevel() == null) return;
        // 服务端防护：新建前先清理旧的已追踪实体，避免实体 id 被覆盖后旧实体永远留在世界里泄漏
        if (particleEntityId >= 0) {
            net.minecraft.world.entity.Entity old = sp.serverLevel().getEntity(particleEntityId);
            if (old instanceof DangoParticleEntity oldParticle) {
                oldParticle.discard();
            }
            particleEntityId = -1;
        }
        DangoParticleEntity entity = new DangoParticleEntity(ModEntities.DANGO_PARTICLE, sp.serverLevel());
        entity.setOwnerUuid(sp.getUUID());
        entity.setOwnerEntityId(sp.getId());
        entity.moveTo(sp.getX(), sp.getY(), sp.getZ(), sp.getYRot(), 0F);
        sp.serverLevel().addFreshEntity(entity);
        particleEntityId = entity.getId();
    }

    private void discardParticleEntity(@Nullable ServerPlayer sp) {
        if (sp == null || sp.level() == null || sp.level().isClientSide() || sp.serverLevel() == null) {
            particleEntityId = -1;
            return;
        }
        if (particleEntityId >= 0) {
            net.minecraft.world.entity.Entity e = sp.serverLevel().getEntity(particleEntityId);
            if (e instanceof DangoParticleEntity) {
                e.discard();
            }
        }
        particleEntityId = -1;
    }

    private void finishParticle(ServerPlayer sp) {
        if (sp == null || sp.level() == null || sp.serverLevel() == null) return;
        discardParticleEntity(sp);
        phase = PHASE_NORMAL;
        phaseTicks = 0;
        expanded = false;
        particleGroundY = Double.NaN;
        particleAirMaxY = 0D;
        lastParticleOnGround = false;
        restorePlayerFlags(sp);
        sp.fallDistance = 0F;
        sp.refreshDimensions();
        sync();
    }

    // ============================================================
    // 碎裂状态（自实现的上游同款表现，不改成失忆患者）
    // ============================================================

    /**
     * 死亡 / 碎裂状态 100s：
     *  - 上游通过 IS_RESTING 把团子严格判定为非存活（杀手阵营可正常获胜/结算）；
     *  - 表现改为客户端散落一地的皮肤像素粒子（见 DangoRenderer），不再借用上游假尸体；
     *  - 被拉/跳下车（FELL_OUT_OF_TRAIN）或其它致命伤都进入这里，位置会拉回最近的安全点；
     *  - 100s 后“焕然一新”：阵营回未定义，需要重新被摸一次。
     */
    public boolean startConcussion(ServerPlayer sp) {
        if (sp == null || sp.isRemoved() || sp.level() == null || sp.level().isClientSide()
                || sp.serverLevel() == null) return false;
        if (petterUuid != null) cancelPetting(false);
        // 幂等：已处于碎裂状态时返回 false，调用方据此跳过重复的击杀结算
        if (phase == PHASE_CONCUSSION) return false;
        if (phase == PHASE_PARTICLE) {
            discardParticleEntity(sp);
        }
        if (phase == PHASE_HELD) {
            // 修复：这里必须清持有者的团子刀/盾，而不是清团子玩家自己（导致碎裂后持有者手上残留物品）
            stripHolderArtifacts(sp);
        }
        if (phase == PHASE_CARRIED) {
            // 抱着时被打进碎裂状态：主人抱起时被切走的快捷栏选中格也要还回去
            restoreCarriedHotbarSlot(sp, holderUuid);
        }
        // 离开被拿/被抱阶段时统一清掉瞬时状态（HELD 冷却/校验延迟、CARRIED 宽限与挥臂上升沿等）
        resetTransientState();
        restorePlayerFlags(sp);
        expanded = false;

        // 被拉下车/出界/悬空死亡：把粒子散落点放到 playArea 内的安全地面
        AABB area = playArea(sp);
        boolean outside = area != null && !insideBox(area, sp.getX(), sp.getY(), sp.getZ());
        if (outside) {
            teleportToSafe(sp);
        } else if (!sp.onGround()) {
            double gy = findGroundY(sp.serverLevel(), sp.getX(), sp.getY(), sp.getZ());
            if (!Double.isNaN(gy) && sp.getY() - gy <= 24.0D) {
                sp.teleportTo(sp.serverLevel(), sp.getX(), gy + 0.02D, sp.getZ(), sp.getYRot(), 0F);
            } else if (hasSafePos) {
                teleportToSafe(sp);
            }
        }

        phase = PHASE_CONCUSSION;
        phaseTicks = CONCUSSION_TICKS;
        holderUuid = null;
        particleGroundY = Double.NaN;
        particleAirMaxY = 0D;
        lastParticleOnGround = false;
        sp.stopRiding();
        sp.setDeltaMovement(Vec3.ZERO);
        sp.fallDistance = 0F;
        sp.noPhysics = true;
        sp.setInvisible(false);
        sp.setHealth(sp.getMaxHealth());
        sp.removeEffect(MobEffects.BLINDNESS);
        sp.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, CONCUSSION_TICKS, 0, false, false, false));
        sp.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, CONCUSSION_TICKS, 4, false, false, false));
        sp.refreshDimensions();
        sync();
        return true;
    }

    private void finishConcussion(ServerPlayer sp) {
        if (sp == null || sp.level() == null || sp.serverLevel() == null) return;
        phase = PHASE_NORMAL;
        phaseTicks = 0;
        form = FORM_KNIFE;
        expanded = false;
        resetTransientState();
        // 焕然一新：阵营回未定义、主人清空，需要重新被摸一次（结算快照同时清空，碎裂复活后不再跟随旧阵营）
        factionKind = FACTION_NONE;
        factionRoleId = "";
        factionNeutralForKiller = false;
        factionNeutralForInnocent = false;
        clearSettlementFaction();
        masterUuid = null;
        clearPettingNoSync();
        sp.removeEffect(MobEffects.BLINDNESS);
        sp.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        sp.setHealth(sp.getMaxHealth());
        sp.clearFire();
        sp.setRemainingFireTicks(0);
        restorePlayerFlags(sp);
        sp.setInvisible(false);
        sp.fallDistance = 0F;
        // 若死在 playArea 外，复活前拉回最近的安全点，避免立刻又被上游判定 FELL_OUT_OF_TRAIN
        AABB area = playArea(sp);
        if (area != null && !insideBox(area, sp.getX(), sp.getY(), sp.getZ())) {
            teleportToSafe(sp);
        }
        sp.refreshDimensions();
        sync();
    }

    // ============================================================
    // 上游 playArea / 安全位置 / 地面高度
    // ============================================================

    @Nullable
    private static AABB playArea(ServerPlayer sp) {
        if (sp.level() == null) return null;
        try {
            AreasWorldComponent areas = AreasWorldComponent.KEY.getNullable(sp.level());
            if (areas == null) return null;
            AABB box = areas.getPlayArea();
            return box == null || box.getSize() <= 0.0D ? null : box;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean insideBox(@Nullable AABB box, double x, double y, double z) {
        if (box == null) return true;
        double e = 1.0E-3D;
        return x >= box.minX - e && x <= box.maxX + e
                && y >= box.minY - e && y <= box.maxY + e
                && z >= box.minZ - e && z <= box.maxZ + e;
    }

    /** 记录最近一次站在 playArea 地面上的位置（被拉下车后用来复位）。 */
    private void updateSafePos(ServerPlayer sp) {
        // 被抱时悬浮在主人手上（onGround=false），不能把半空坐标记成“安全地面点”
        if (phase == PHASE_CONCUSSION || phase == PHASE_HELD || phase == PHASE_CARRIED) return;
        AABB area = playArea(sp);
        double x = sp.getX(), y = sp.getY(), z = sp.getZ();
        if (area != null && !insideBox(area, x, y, z)) return;
        if (sp.onGround() || !hasSafePos) {
            safeX = x;
            safeY = y;
            safeZ = z;
            safeYRot = sp.getYRot();
            hasSafePos = true;
        }
    }

    private void teleportToSafe(ServerPlayer sp) {
        if (sp == null || sp.isRemoved() || sp.level() == null || sp.level().isClientSide()
                || sp.serverLevel() == null) return;
        ServerLevel level = sp.serverLevel();
        double x, y, z;
        if (hasSafePos) {
            x = safeX;
            y = safeY;
            z = safeZ;
        } else {
            AABB area = playArea(sp);
            if (area != null) {
                x = Mth.clamp(sp.getX(), area.minX + 0.5D, Math.max(area.minX + 0.5D, area.maxX - 0.5D));
                z = Mth.clamp(sp.getZ(), area.minZ + 0.5D, Math.max(area.minZ + 0.5D, area.maxZ - 0.5D));
                y = Mth.clamp(sp.getY(), area.minY + 0.1D, Math.max(area.minY + 0.1D, area.maxY - 0.5D));
            } else {
                return;
            }
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return;
        sp.teleportTo(level, x, y, z, safeYRot, 0F);
        sp.setDeltaMovement(Vec3.ZERO);
        sp.fallDistance = 0F;
        sp.hurtMarked = true;
    }

    /** 向下找脚下的地面高度（方块碰撞顶面 y）；找不到返回 NaN。 */
    public static double findGroundY(@Nullable ServerLevel level, double x, double y, double z) {
        if (level == null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return Double.NaN;
        try {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int startY = Math.min(Mth.floor(y - 0.01D), level.getMaxBuildHeight());
            int minY = Math.max(level.getMinBuildHeight(), startY - 48);
            for (int by = startY; by >= minY; by--) {
                pos.set(Mth.floor(x), by, Mth.floor(z));
                BlockState state = level.getBlockState(pos);
                if (state.isAir()) continue;
                VoxelShape shape = state.getCollisionShape(level, pos);
                if (shape.isEmpty()) continue;
                double top = by + shape.max(Direction.Axis.Y);
                if (top <= y + 0.3D) return top;
            }
        } catch (Throwable t) {
            return Double.NaN;
        }
        return Double.NaN;
    }

    // ============================================================
    // 通用复位
    // ============================================================

    /**
     * 统一复位“跨阶段残留”的瞬时字段（粒子地面扫描、变硬锚点、抱持/手持冷却、被抱宽限、挥臂沿、跳跃音效计数）。
     * init / clear / 碎裂结束 / 释放 / 整局重置 / 冒险恢复都调用这里，新增瞬时字段只需改一处。
     */
    private void resetTransientState() {
        this.heldSwitchCooldownTicks = 0;
        this.pendingHeldSwitchCooldownApply = false;
        this.heldVerifyCooldown = 0;
        this.lockpickUsedOnce = false;
        this.carryGraceTicks = 0;
        this.lastSwinging = false;
        this.hopsSinceSound = 0;
        this.safePosCooldown = 0;
        this.lastGroundScanTick = Long.MIN_VALUE;
        this.lastGroundScanX = 0D;
        this.lastGroundScanZ = 0D;
        this.hardenAnchorX = 0D;
        this.hardenAnchorY = 0D;
        this.hardenAnchorZ = 0D;
        this.particleBaseY = 0D;
        this.particleGroundY = Double.NaN;
        this.particleAirMaxY = 0D;
        this.lastParticleOnGround = false;
        this.savedCarrierHotbarSlot = -1;
        this.indexedCarrier = null;
        this.indexedHeldHolder = null;
    }

    private void stripHolderArtifacts(@Nullable ServerPlayer sp) {        if (sp == null || sp.level() == null) return;
        if (holderUuid != null) {
            Player holder = sp.level().getPlayerByUUID(holderUuid);
            if (holder instanceof ServerPlayer hs) {
                DangoEvents.stripDangoItemFromHolder(hs, sp.getUUID());
            }
        }
        if (phase == PHASE_PARTICLE || particleEntityId >= 0) {
            discardParticleEntity(sp);
        }
    }

    private void restorePlayerFlags(@Nullable ServerPlayer sp) {
        if (sp == null) return;
        sp.setInvisible(false);
        sp.noPhysics = false;
        if (!sp.isCreative() && !sp.isSpectator()) {
            sp.getAbilities().mayfly = false;
            sp.getAbilities().flying = false;
            sp.getAbilities().setFlyingSpeed(0.05f);
            sp.onUpdateAbilities();
        }
        restoreNoJumpingIfNeeded(sp);
        if (sp.level() != null && !sp.level().isClientSide) {
            sp.refreshDimensions();
        }
    }

    /** 不可跳跃地图（上游 NRGameStateEvents 在 JUMP_STRENGTH 上加 noellesroles:no_jumping -1）：移除以允许粒子态飞行。 */
    private static boolean removeNoJumpingModifier(ServerPlayer sp) {
        var jumpAttr = sp.getAttribute(Attributes.JUMP_STRENGTH);
        if (jumpAttr == null) return false;
        return jumpAttr.removeModifier(ResourceLocation.fromNamespaceAndPath("noellesroles", "no_jumping"));
    }

    /** 离开粒子态/被释放后恢复地图的不可跳跃限制（仅当进入粒子态时确实移除了 no_jumping）。 */
    private void restoreNoJumpingIfNeeded(@Nullable ServerPlayer sp) {
        if (!particleRemovedNoJumping) return;
        particleRemovedNoJumping = false;
        if (sp == null || sp.level() == null || sp.level().isClientSide()) return;
        var jumpAttr = sp.getAttribute(Attributes.JUMP_STRENGTH);
        if (jumpAttr == null) return;
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("noellesroles", "no_jumping");
        if (jumpAttr.getModifier(id) == null) {
            jumpAttr.addTransientModifier(new AttributeModifier(id, -1.0D, AttributeModifier.Operation.ADD_VALUE));
        }
    }

    /** 死亡旁观 / 被变成其他角色：彻底释放团子的状态、渲染与视角（不再隐形、冻结输入、跟随、假死或占着物品）。 */
    public void releaseDangoState(@Nullable ServerPlayer sp) {
        if (released || sp == null || sp.isRemoved() || sp.level() == null || sp.serverLevel() == null) return;
        if (petterUuid != null) cancelPetting(true);
        released = true;
        if (phase == PHASE_PARTICLE || particleEntityId >= 0) {
            discardParticleEntity(sp);
        }
        if (phase == PHASE_HELD) {
            stripHolderArtifacts(sp);
        }
        if (phase == PHASE_CARRIED) {
            restoreCarriedHotbarSlot(sp, holderUuid);
        }
        sp.removeEffect(MobEffects.BLINDNESS);
        sp.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        restorePlayerFlags(sp);
        sp.setInvisible(false);
        sp.stopRiding();
        holderUuid = null;
        particleEntityId = -1;
        hasSafePos = false;
        splatSeq = 0;
        form = FORM_KNIFE;
        lastX = sp.getX();
        lastZ = sp.getZ();
        lastOnGround = sp.onGround();
        resetTransientState();
        phase = PHASE_NORMAL;
        phaseTicks = 0;
        expanded = false;
        factionKind = FACTION_NONE;
        factionRoleId = "";
        factionNeutralForKiller = false;
        factionNeutralForInnocent = false;
        clearSettlementFaction();
        clearPettingNoSync();
        masterUuid = null;
        if (sp.level() != null && !sp.level().isClientSide) {
            sp.refreshDimensions();
        }
        sync();
    }

    /** 整局结束/重开时强制复位。 */
    public void forceResetForRound() {
        if (player == null) return;
        if (player instanceof ServerPlayer sp) {
            if (phase == PHASE_PARTICLE || particleEntityId >= 0) {
                discardParticleEntity(sp);
            }
            if (phase == PHASE_HELD) {
                stripHolderArtifacts(sp);
            }
            if (phase == PHASE_CARRIED) {
                restoreCarriedHotbarSlot(sp, holderUuid);
            }
            if (phase == PHASE_CONCUSSION) {
                sp.removeEffect(MobEffects.BLINDNESS);
                sp.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                sp.removeEffect(ModEffects.VOICE_SILENCE);
                sp.removeEffect(ModEffects.CHAT_BAN);
            }
            restorePlayerFlags(sp);
            sp.setInvisible(false);
        }
        phase = PHASE_NORMAL;
        phaseTicks = 0;
        form = FORM_KNIFE;
        holderUuid = null;
        particleEntityId = -1;
        hasSafePos = false;
        splatSeq = 0;
        factionKind = FACTION_NONE;
        factionRoleId = "";
        factionNeutralForKiller = false;
        factionNeutralForInnocent = false;
        clearPettingNoSync();
        masterUuid = null;
        expanded = false;
        released = false;
        lastX = player.getX();
        lastZ = player.getZ();
        lastOnGround = player.onGround();
        resetTransientState();
        // expanded 已复位为 false：这里必须按新体型刷新一次碰撞箱（restorePlayerFlags 里刷新时 expanded 仍是旧值）
        if (player instanceof ServerPlayer sp) {
            sp.refreshDimensions();
        }
        sync();
    }

    /** 只移除背包里的团子刀/盾物品（带 pathsrole_dango_uuid 标记），不动钥匙/信等其它物品（实现见 DangoItems）。 */
    private static void clearDangoItemsOnly(ServerPlayer sp) {
        DangoItems.clearDangoItemsOnly(sp);
    }

    /**
     * 团子从旁观/其他角色重新变回冒险（非旁观、存活、且当前角色仍是团子）时，恢复团子的完整状态：
     * 清掉 released 标记并从普通团子重新开始（0.5 格体型、正常渲染、正常视角与技能）。
     */
    private boolean canRestoreFromAdventure(ServerPlayer sp) {
        if (sp.isSpectator() || sp.isDeadOrDying() || !sp.isAlive()) return false;
        if (sp.level() == null || sp.level().isClientSide()) return false;
        // 只有“对局进行中且当前角色仍是团子”才允许从 released 恢复；
        // 对局结束/未运行/无对局组件时不能恢复，否则非团子玩家会被误恢复成团子激活态（锁背包、清物品）
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(sp.level());
        if (gameWorld == null || !gameWorld.isRunning()) return false;
        SRERole currentRole = gameWorld.getRole(sp);
        return currentRole != null && currentRole.identifier() != null
                && ModRoles.DANGO_ID.equals(currentRole.identifier());
    }

    private void restoreDangoFromAdventure(ServerPlayer sp) {
        if (sp == null || sp.isRemoved() || sp.level() == null || sp.level().isClientSide()
                || sp.serverLevel() == null) return;
        if (petterUuid != null) cancelPetting(true);
        restoreCarriedHotbarSlot(sp, holderUuid);
        discardParticleEntity(sp);
        sp.removeEffect(MobEffects.BLINDNESS);
        sp.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        sp.stopRiding();
        restorePlayerFlags(sp);
        sp.setInvisible(false);
        sp.noPhysics = false;
        sp.setHealth(sp.getMaxHealth());
        sp.clearFire();
        sp.setRemainingFireTicks(0);
        // 只清理团子刀/盾物品；保留开局发的房间钥匙、信等其它物品
        clearDangoItemsOnly(sp);

        holderUuid = null;
        masterUuid = null;
        clearPettingNoSync();
        factionKind = FACTION_NONE;
        factionRoleId = "";
        factionNeutralForKiller = false;
        factionNeutralForInnocent = false;
        clearSettlementFaction();
        form = FORM_KNIFE;
        expanded = false;
        phase = PHASE_NORMAL;
        phaseTicks = 0;
        particleEntityId = -1;
        hasSafePos = false;
        splatSeq = 0;
        lastX = sp.getX();
        lastZ = sp.getZ();
        lastOnGround = sp.onGround();
        released = false;
        resetTransientState();
        sp.refreshDimensions();
        updateSafePos(sp);
        sync();
    }

    // ============================================================
    // 服务端 tick
    // ============================================================

    @Override
    public void serverTick() {
        if (!(player instanceof ServerPlayer sp)) return;
        try {
            tickServer(sp);
        } catch (Throwable t) {
            long now = System.currentTimeMillis();
            long last = LAST_TICK_ERROR_LOG_MS.get();
            if (now - last >= 5000L && LAST_TICK_ERROR_LOG_MS.compareAndSet(last, now)) {
                PathsRoleMod.LOGGER.warn("[pathsrole] Dango serverTick failed for {} (further errors suppressed for 5s)",
                        sp.getUUID(), t);
            }
        }
    }

    /** 团子服务端主 tick（异常由外层统一捕获，避免单个团子的异常状态打崩整个服务端 tick）。 */
    private void tickServer(ServerPlayer sp) {
        if (sp == null || sp.isRemoved() || sp.level() == null || sp.level().isClientSide()
                || sp.serverLevel() == null) return;
        if (released) {
            // 团子重新变回冒险（从旁观/其他角色恢复、且当前仍是团子）：状态与渲染/视角全部恢复
            if (canRestoreFromAdventure(sp)) {
                restoreDangoFromAdventure(sp);
            }
            return;
        }

        // 被变成其他角色：释放团子状态、渲染与视角（客户端另按当前角色 ID 停止团子渲染与视角放行）
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(sp.level());
        if (gameWorld != null && gameWorld.isRunning()) {
            SRERole currentRole = gameWorld.getRole(sp);
            if (currentRole == null || currentRole.identifier() == null
                    || !ModRoles.DANGO_ID.equals(currentRole.identifier())) {
                releaseDangoState(sp);
                return;
            }
        }
        // 真的死亡进入旁观（强制处决 / 命令等）：立刻释放，避免冻结输入、隐形、假尸体或跟随把玩家卡住
        if (sp.isSpectator() || sp.isDeadOrDying()) {
            releaseDangoState(sp);
            return;
        }

        // 记录安全位置：被拉下车（FELL_OUT_OF_TRAIN）后回到这里复活（节流到每 5 tick 查一次 playArea）
        if (safePosCooldown > 0) {
            safePosCooldown--;
        } else {
            safePosCooldown = 5;
            updateSafePos(sp);
        }
        if (petterUuid != null && phase != PHASE_NORMAL) {
            cancelPetting(false);
        }

        // 跟随的阵营全员阵亡：团子立即碎裂（进入 100s 倒地），复活后阵营回未定义、可重新认主跟随新阵营
        if (!settlementFactionFrozen && factionKind != FACTION_NONE && phase != PHASE_CONCUSSION
                && gameWorld != null && gameWorld.isRunning()
                && !hasLivingFactionMember(sp)) {
            if (sp.connection != null) {
                sp.displayClientMessage(Component.translatable("message.pathsrole.dango.faction_wiped"), true);
            }
            DangoLifecycle.down(sp, null, null);
            return;
        }

        switch (phase) {
            case PHASE_READY -> tickReady(sp);
            case PHASE_HELD -> tickHeld(sp);
            case PHASE_CARRIED -> tickCarried(sp);
            case PHASE_PARTICLE -> tickParticle(sp);
            case PHASE_HARDENED -> {
                tickHarden(sp);
                if (--phaseTicks <= 0) {
                    phase = PHASE_NORMAL;
                    phaseTicks = 0;
                    sp.refreshDimensions();
                    sync();
                }
            }
            case PHASE_CONCUSSION -> {
                sp.setDeltaMovement(Vec3.ZERO);
                sp.fallDistance = 0F;
                sp.noPhysics = true;
                if (--phaseTicks <= 0) {
                    finishConcussion(sp);
                }
            }
            default -> {
                if (petterUuid != null) {
                    tickPetting(sp);
                    if (petterUuid != null) lockPettingAtAnchor(sp);
                } else {
                    tickHop(sp);
                }
            }
        }
    }

    /**
     * 团子当前跟随的阵营里是否还有存活成员（不含团子自己）。
     * 口径与 {@link #matchesFaction(ServerPlayer)} 一致（同阵营玩家判定，统计口径比拿起资格更宽），
     * 旁观 / 死亡 / 已移除 / 非存活模式（创造测试号除外）都不算存活。
     * 查询异常时返回 true（fail-safe），宁可漏触发一次，也不误杀团子。
     */
    private boolean hasLivingFactionMember(ServerPlayer self) {
        if (self == null || self.level() == null || self.level().isClientSide()) return true;
        try {
            for (Player raw : self.level().players()) {
                if (!(raw instanceof ServerPlayer other) || other == self || other.isRemoved()) continue;
                if (!isLivingFactionMember(other)) continue;
                if (matchesFaction(other)) return true;
            }
            return false;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango faction survival check failed for {}", self.getUUID(), t);
            return true;
        }
    }

    /** 阵营成员存活判定：与持有者/抱起者同口径（冒险/生存存活，或存活且非旁观的创造测试号）。 */
    private static boolean isLivingFactionMember(@Nullable ServerPlayer member) {
        if (member == null || member.isRemoved() || member.level() == null || member.level().isClientSide()) return false;
        if (member.isSpectator() || member.isDeadOrDying() || !member.isAlive()) return false;
        if (GameUtils.isPlayerAliveAndSurvival(member)) return true;
        return member.isCreative() && !GameUtils.isPlayerSpectator(member);
    }

    /**
     * 变硬：当前体型 ×2（1 格 / 2 格）+ 无敌 + 定身（无法移动）。
     * 每 tick 锁回施法时的锚点位置，只允许转动视角。
     */
    private void tickHarden(ServerPlayer sp) {
        if (sp == null || sp.serverLevel() == null) return;
        sp.setDeltaMovement(Vec3.ZERO);
        sp.fallDistance = 0F;
        sp.hurtMarked = true;
        if (!Double.isFinite(hardenAnchorX) || !Double.isFinite(hardenAnchorY) || !Double.isFinite(hardenAnchorZ)) {
            hardenAnchorX = sp.getX();
            hardenAnchorY = sp.getY();
            hardenAnchorZ = sp.getZ();
            return;
        }
        if (sp.getX() != hardenAnchorX || sp.getY() != hardenAnchorY || sp.getZ() != hardenAnchorZ) {
            sp.teleportTo(sp.serverLevel(), hardenAnchorX, hardenAnchorY, hardenAnchorZ, sp.getYRot(), sp.getXRot());
        }
    }

    /**
     * 被抚摸定身：定的是团子自己，绝不影响抚摸者。
     * 与变硬同款（清零速度 + 锚点传回），每 tick 锁回开始抚摸时的位置，只允许转动视角。
     * 不走上游 INPUT_FROZEN：那会同时冻结交互/使用物品/丢弃/快捷栏/容器，范围大于“无法移动”。
     */
    private void lockPettingAtAnchor(ServerPlayer dango) {
        // 显式防呆：只允许锁团子玩家自己；即使误传抚摸者（petter）也直接忽略
        if (dango == null || !(player instanceof ServerPlayer self) || dango != self) return;
        if (!petAnchorValid) {
            // 兼容中途读档/同步异常：没有锚点时以当前位置为起点，绝不传回旧坐标
            petAnchorX = dango.getX();
            petAnchorY = dango.getY();
            petAnchorZ = dango.getZ();
            petAnchorValid = true;
        }
        dango.setDeltaMovement(Vec3.ZERO);
        dango.fallDistance = 0F;
        dango.hurtMarked = true;
        if (dango.serverLevel() != null
                && (dango.getX() != petAnchorX || dango.getY() != petAnchorY || dango.getZ() != petAnchorZ)) {
            dango.teleportTo(dango.serverLevel(), petAnchorX, petAnchorY, petAnchorZ, dango.getYRot(), dango.getXRot());
        }
        lastX = dango.getX();
        lastZ = dango.getZ();
        lastOnGround = dango.onGround();
    }

    private void tickReady(ServerPlayer sp) {
        if (phaseTicks > 0) phaseTicks--;
        if (phaseTicks <= 0) {
            phase = PHASE_NORMAL;
            phaseTicks = 0;
            SREAbilityPlayerComponent ability = SREAbilityPlayerComponent.KEY.getNullable(sp);
            if (ability != null) {
                // 10 秒无人拿起：变成刀 / 变成盾 / 变成开锁器 三个形态技能一起进 30 秒冷却（防止换另一个形态绕过冷却）
                ability.setSkillCooldown(ModRoles.DANGO_BECOME_KNIFE_SKILL_ID, READY_TIMEOUT_COOLDOWN_TICKS);
                ability.setSkillCooldown(ModRoles.DANGO_BECOME_SHIELD_SKILL_ID, READY_TIMEOUT_COOLDOWN_TICKS);
                ability.setSkillCooldown(ModRoles.DANGO_BECOME_LOCKPICK_SKILL_ID, READY_TIMEOUT_COOLDOWN_TICKS);
            }
            // 给出可见反馈：否则玩家只看到技能突然进冷却，不知道为什么
            sp.displayClientMessage(Component.translatable("message.pathsrole.dango.ready.timeout"), true);
            sync();
        }
    }

    private void tickHeld(ServerPlayer sp) {
        if (sp == null || sp.level() == null || sp.serverLevel() == null) return;
        if (holderUuid == null) {
            detachToNormal(sp);
            return;
        }
        // 被手持时切换刀/盾形态：10 秒共享冷却（HUD 冷却在切换后的下一 tick 写回，避开上游 markSkillUsed 覆盖）
        if (heldSwitchCooldownTicks > 0) heldSwitchCooldownTicks--;
        if (pendingHeldSwitchCooldownApply) {
            pendingHeldSwitchCooldownApply = false;
            // 冷却属于被手持的团子玩家本人（是团子按 Y/G 切换形态，不是持有者的角色技能）
            SREAbilityPlayerComponent ability = SREAbilityPlayerComponent.KEY.getNullable(sp);
            if (ability != null) {
                ability.setSkillCooldown(ModRoles.DANGO_BECOME_KNIFE_SKILL_ID, HELD_SWITCH_COOLDOWN_TICKS);
                ability.setSkillCooldown(ModRoles.DANGO_BECOME_SHIELD_SKILL_ID, HELD_SWITCH_COOLDOWN_TICKS);
                ability.setSkillCooldown(ModRoles.DANGO_BECOME_LOCKPICK_SKILL_ID, HELD_SWITCH_COOLDOWN_TICKS);
            }
        }
        Player holder = sp.level().getPlayerByUUID(holderUuid);
        if (!(holder instanceof ServerPlayer hs) || hs.isRemoved() || !isValidCarrier(hs)) {
            // 持有者离线/死亡/旁观：先清掉残留工具，再复用统一的 detachToNormal（恢复标志/重置冷却/传送/同步）
            if (holder instanceof ServerPlayer hs) {
                DangoEvents.stripDangoItemFromHolder(hs, sp.getUUID());
            }
            detachToNormal(sp);
            return;
        }
        // 性能优化：不必每 tick 扫描持有者 41 格背包；每 4 tick 校验一次（约 0.2 秒内发现物品丢失/丢弃）
        if (heldVerifyCooldown > 0) {
            heldVerifyCooldown--;
        } else {
            heldVerifyCooldown = 4;
            if (!DangoEvents.holderHasDangoItem(hs, sp.getUUID())) {
                // 物品被丢掉/清掉：团子脱落到持有者位置，并清掉任何残留的团子工具
                detachToNormal(sp);
                return;
            }
        }
        // 附着于持有者：服务端只同步坐标（不发每 tick 传送包），客户端镜头平滑跟随持有者、只锁位置不锁视角。
        // noPhysics=true + 极小碰撞箱，避免把持有者或其他人挤开。
        sp.noPhysics = true;
        sp.setInvisible(true);
        sp.setDeltaMovement(Vec3.ZERO);
        sp.fallDistance = 0F;
        if (sp.level() != hs.level()) {
            sp.teleportTo(hs.serverLevel(), hs.getX(), hs.getY(), hs.getZ(), RelativeMovement.ROTATION,
                    sp.getYRot(), sp.getXRot());
        } else {
            sp.setPos(hs.getX(), hs.getY(), hs.getZ());
        }
    }

    private void tickParticle(ServerPlayer sp) {
        if (sp == null || sp.level() == null || sp.serverLevel() == null) return;
        ServerLevel level = sp.serverLevel();
        // 粒子态有真实实体 + 正常玩家碰撞：不可能穿墙
        sp.noPhysics = false;
        ensureParticleEntity(sp);
        // 低空飞行：参考灵梦，粒子态始终可飞（不可跳跃的地图也移除 no_jumping 修饰符），但离地不得超过 2 格
        if (!sp.isCreative() && !sp.isSpectator()) {
            boolean changed = false;
            if (!sp.getAbilities().mayfly) {
                sp.getAbilities().mayfly = true;
                changed = true;
            }
            if (!sp.getAbilities().flying) {
                sp.getAbilities().flying = true;
                changed = true;
            }
            if (sp.getAbilities().getFlyingSpeed() != 0.018f) {
                sp.getAbilities().setFlyingSpeed(0.018f);
                changed = true;
            }
            if (removeNoJumpingModifier(sp)) {
                particleRemovedNoJumping = true;
                changed = true;
            }
            if (changed) sp.onUpdateAbilities();
        }
        // 性能优化：地面高度扫描从每 tick 降到每 5 tick 或水平移动超过 2 格 / 明显低于缓存地面时再扫
        long gameTick = level.getGameTime();
        double scanDx = sp.getX() - lastGroundScanX;
        double scanDz = sp.getZ() - lastGroundScanZ;
        boolean needGroundScan = gameTick - lastGroundScanTick >= 5L
                || Double.isNaN(particleGroundY)
                || scanDx * scanDx + scanDz * scanDz > 4.0D
                || sp.getY() < particleGroundY - 0.5D;
        if (needGroundScan) {
            lastGroundScanTick = gameTick;
            lastGroundScanX = sp.getX();
            lastGroundScanZ = sp.getZ();
            double ground = findGroundY(level, sp.getX(), sp.getY(), sp.getZ());
            if (!Double.isNaN(ground)) particleGroundY = ground;
        }
        double baseGround = Double.isNaN(particleGroundY) ? (particleBaseY - 1.0D) : particleGroundY;
        double ceiling = baseGround + PARTICLE_MAX_FLIGHT_ABOVE_GROUND;
        if (sp.getY() > ceiling) {
            Vec3 mv = sp.getDeltaMovement();
            sp.teleportTo(level, sp.getX(), ceiling, sp.getZ(), sp.getYRot(), sp.getXRot());
            Vec3 clamped = new Vec3(mv.x, Math.min(0D, mv.y), mv.z);
            sp.setDeltaMovement(clamped);
            sp.hurtMarked = true;
            if (sp.connection != null) {
                sp.connection.send(new ClientboundSetEntityMotionPacket(sp.getId(), clamped));
            }
        }
        // 从高处坠落到地面：散落一地（同步一个计数给客户端播散落动画）
        boolean onGround = sp.onGround();
        if (!onGround) {
            particleAirMaxY = Math.max(particleAirMaxY, sp.getY());
        } else if (!lastParticleOnGround) {
            double drop = particleAirMaxY - sp.getY();
            if (drop >= PARTICLE_SPLAT_MIN_DROP) {
                splatSeq++;
                sync();
                DangoParticleEntity entity = particleEntity(sp);
                if (entity != null) {
                    entity.triggerSplat(38);
                }
                level.playSound(null, sp.getX(), sp.getY(), sp.getZ(),
                        SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 0.35F, 0.85F);
            }
            particleAirMaxY = sp.getY();
        }
        lastParticleOnGround = onGround;
        DangoParticleEntity entity = particleEntity(sp);
        if (entity != null) {
            entity.followOwner(sp);
        }
        if (--phaseTicks <= 0) {
            finishParticle(sp);
        }
    }

    @Nullable
    private DangoParticleEntity particleEntity(ServerPlayer sp) {
        if (particleEntityId < 0 || sp == null || sp.level() == null || sp.serverLevel() == null) return null;
        net.minecraft.world.entity.Entity e = sp.serverLevel().getEntity(particleEntityId);
        return e instanceof DangoParticleEntity dp ? dp : null;
    }

    private void ensureParticleEntity(ServerPlayer sp) {
        DangoParticleEntity entity = particleEntity(sp);
        if (entity == null || !entity.isAlive()) {
            spawnParticleEntity(sp);
        }
    }

    /**
     * 史莱姆式一蹦一蹦地走：
     * 站地且本 tick 有水平位移时主动给一个起跳速度；落地音效已降噪为每跳三下才轻轻响一次，不再每次起跳/落地都响。
     */
    private void tickHop(ServerPlayer sp) {
        if (sp == null || sp.level() == null) return;
        boolean onGround = sp.onGround();
        double dx = sp.getX() - lastX;
        double dz = sp.getZ() - lastZ;
        boolean moved = (dx * dx + dz * dz) > 4.0E-4D;

        if (onGround && !lastOnGround) {
            hopsSinceSound++;
            if (hopsSinceSound >= 3) {
                hopsSinceSound = 0;
                sp.level().playSound(null, sp.getX(), sp.getY(), sp.getZ(),
                        SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS, 0.28F,
                        0.95F + sp.getRandom().nextFloat() * 0.15F);
            }
        }
        if (onGround && moved) {
            Vec3 mv = sp.getDeltaMovement();
            Vec3 jump = new Vec3(mv.x, 0.42D, mv.z);
            sp.setDeltaMovement(jump);
            sp.hurtMarked = true;
            if (sp.connection != null) {
                sp.connection.send(new ClientboundSetEntityMotionPacket(sp.getId(), jump));
            }
        }
        lastX = sp.getX();
        lastZ = sp.getZ();
        lastOnGround = onGround;
    }
}