package org.agmas.pathsrole.game.roles.paths.abundance.pig;

import com.habitrain.core.api.role.v3.behavior.RoleHooks;
import com.habitrain.core.api.role.v3.behavior.RoleCombatHooks;
import com.habitrain.core.api.role.v3.behavior.RoleInteractionHooks;
import com.habitrain.core.api.role.v3.behavior.RoleHookContext;
import com.habitrain.core.api.role.v3.behavior.Decision;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;
import io.wifi.starrailexpress.contract.economy.QuestEvents;

import io.wifi.starrailexpress.api.RoleMethodDispatcher;
import io.wifi.starrailexpress.rules.ArmorRules;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.role.RoleRuntime;
import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerPsychoComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.cca.SREPlayerTaskComponent;
import io.wifi.starrailexpress.cca.SRERoleDataPlayerComponent;
import io.wifi.starrailexpress.content.item.CocktailItem;
import io.wifi.starrailexpress.contract.combat.PlayerEliminationEvents;
import io.wifi.starrailexpress.contract.role.RoleBehaviorEvents;
import io.wifi.starrailexpress.event.AllowPlayerDeath;
import io.wifi.starrailexpress.event.OnGameEnd;
import io.wifi.starrailexpress.event.OnPlayerDeath;
import io.wifi.starrailexpress.event.OnShieldBroken;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.HoneyBottleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PotionItem;
import org.agmas.harpymodloader.events.ModdedRoleAssigned;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.init.ModRoles;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class PigEvents implements RoleCombatHooks, RoleInteractionHooks {

    private PigEvents() {
    }

    private static final Set<UUID> PIG_PLAYERS = new HashSet<>();
    private static final Map<UUID, Integer> PIG_SHIELD_BREAK_COUNT = new HashMap<>();
    private static final Map<UUID, Long> LAST_SHIELD_BREAK_TICK = new HashMap<>();
    private static final Set<UUID> CURSED_PIGS = new HashSet<>();
    private static final Map<UUID, PigStateSnapshot> SAVED_PIG_STATES = new HashMap<>();
    private static final int CURSE_BREAK_THRESHOLD = 5;
    private static final long SNAPSHOT_MAX_AGE_TICKS = 2L;
    /** 丰饶猪任务白名单：上游 {@code SREPlayerTaskComponent.Task} 枚举名，只允许 睡觉 / 吃东西 / 喝水。 */
    public static final Set<String> PIG_ALLOWED_TASK_NAMES = Set.of("SLEEP", "EAT", "DRINK");

    private record PigStateSnapshot(
            int armor,
            int feedCompleteCount,
            Map<UUID, Integer> feedCooldowns,
            boolean wasInPigForm,
            UUID skinOwnerUuid,
            long capturedGameTime) {
    }

    public static void register() {
        // ==================== 丰饶猪任务限制：只允许睡觉 / 吃东西 / 喝水 ====================
        // 角色只挂了 addOnlyRefreshableTasks(SLEEP, EAT, DRINK)，但那只能拦上游 selectGeneratedTask 普通池；
        // 以下路径都不经过 canRefreshTask：上游小游戏轮换任务（dispatchMinigameTask 只看 ALLOW_MINIGAME）、
        // habitrain-core DLC 任务池（只按 def.canAssign + MODIFY_TASK_WEIGHT）、MODIFY_TASK_WEIGHT 后 / TASK_BIAS
        // 的替换、以及 MANIC 修饰符直接生成 ManicTask。这里用上游 QuestEvents 统一收口：
        //  - ALLOW_MINIGAME：禁止给猪派发/推进小游戏轮换任务；
        //  - MODIFY_TASK_WEIGHT：非白名单任务权重归零（上游 selectGeneratedTask 与 habitrain-core 原版池都过这个事件；
        //    DLC 任务传入的是 fullId，同样不在白名单里 → 权重 0 被丢弃）；
        //  - PigPlayerComponent#serverTick 里再加服务端兜底清理（含 MANIC 任务、换职业残留任务）。
        QuestEvents.ALLOW_MINIGAME.register(player -> !isPigTaskRestricted(player));
        QuestEvents.MODIFY_TASK_WEIGHT.register((player, task, current) ->
                isPigTaskRestricted(player) && !isAllowedPigTaskName(task) ? 0F : current);

        // 被诅咒变成猪的玩家角色仍是原职业，上游技能执行前会统一询问 ALLOW_SKILL_USE（RoleSkill.beginUse），
        // 这里直接封掉其原职业技能（真猪走 PIG 角色自己的技能，不受影响）。
        QuestEvents.ALLOW_SKILL_USE.register(player -> !isCursedPig(player));

        // 护甲可被穿透的死亡原因：猪猪掉出列车和AFK死亡不保护
        ArmorRules.canStickArmor.add((deathInfo -> {
            if (deathInfo == null || deathInfo.deathReason() == null)
                return false;
            // 只对丰饶猪生效：原来这条规则会篡改全服所有职业的护盾规则
            if (!isPig(deathInfo.victim()))
                return false;
            String path = deathInfo.deathReason().getPath();
            return path.equals(GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.getPath())
                    || path.equals(GameConstants.DeathReasons.DEATH_AFK.getPath());
        }));

        // 其他玩家也可能因诅咒变成猪，角色持有者由 RoleHooks 处理。
        OnPlayerDeath.EVENT.register((player, reason) -> {
            if (alternateForm(player)) clearPigForm(player, reason);
        });

        // ==================== 丰饶猪睡觉：40 秒无敌、不可喂食、锁定移动（空中先落到地面再开始） ====================
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity == null || entity.level() == null || entity.level().isClientSide()) return true;
            if (entity instanceof Player sleepingPig && isSleepingPig(sleepingPig)) return false;
            if (source.getDirectEntity() instanceof Player attacker && isSleepingPig(attacker)) return false;
            if (source.getEntity() instanceof Player owner && isSleepingPig(owner)) return false;
            return true;
        });
        AllowPlayerDeath.EVENT.register((player, deathReason) ->
                !(isSleepingPig(player) && !isSleepBypassReason(deathReason)));
        // 强制处死（forceDeath）会跳过 GameMode 里的 allowDeath/AllowPlayerDeath 门控，另行拦截
        PlayerEliminationEvents.BEFORE_KILL.register(attempt -> {
            if (attempt == null || !attempt.forced()) return attempt;
            Player victim = attempt.victim();
            if (victim instanceof ServerPlayer sp && isSleepingPig(sp)
                    && !isSleepBypassReason(attempt.reason())) {
                return null;
            }
            return attempt;
        });
        // 只有落地后才锁 travel；空中触发睡眠时保持重力让猪自然落到地面（LOCK_TRAVEL 会连重力一起取消）
        RoleBehaviorEvents.LOCK_TRAVEL.register(PigEvents::isSleepLandedPig);
        RoleBehaviorEvents.INPUT_FROZEN.register(PigEvents::isSleepingPig);
        RoleBehaviorEvents.LOCK_INVENTORY.register(PigEvents::isSleepingPig);
        RoleBehaviorEvents.IMMUNE_TO_MELEE.register(PigEvents::isSleepingPig);

        // 存活到最后即胜利：OnGameEnd 在 recordWinStats 之前触发，先把胜利标记写入组件（clear 时保留为 persistent）
        OnGameEnd.EVENT.register((level, game) -> {
            if (level == null || game == null) return;
            for (ServerPlayer sp : level.players()) {
                if (sp == null || isCursedPig(sp)) continue;
                if (!game.isRole(sp, ModRoles.PIG)) continue;
                if (!GameUtils.isPlayerAliveAndSurvival(sp)) continue;
                PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(sp);
                if (comp != null) comp.markWinTriggered();
            }
        });

        // ==================== 阻止猪猪所有交互行为 ====================
        // 上游 habitrain-core 的 RoleEventDispatcher 在核心初始化时就把自己的交互监听挂在了默认阶段（fabric:default），
        // 而 Fabric 交互事件是「首个非 PASS 结果生效」。若猪的监听也挂在默认阶段，原职业自己的交互钩子
        // （吉良贴炸弹、仗助拳击/复活、紫菀乞讨等）会先返回非 PASS 把事件吃掉，猪的拦截根本轮不到。
        // 这里把猪的 5 个交互监听挂到独立阶段并声明排在 default 之前，确保猪形态（含被诅咒变猪）的拦截永远先判。
        registerPigInteractionGuards();

        // 每局开始时清空追踪，防止上局猪的 UUID 残留到新局
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PIG_PLAYERS.clear();
            CURSED_PIGS.clear();
            PIG_SHIELD_BREAK_COUNT.clear();
            LAST_SHIELD_BREAK_TICK.clear();
            SAVED_PIG_STATES.clear();
        });

        ModdedRoleAssigned.EVENT.register((player, role) -> {
            if (player == null || player.level() == null)
                return;
            if (role == null || ModRoles.PIG == null)
                return;
            if (role.equals(ModRoles.PIG)) {
                boolean wasAlreadyPig = PIG_PLAYERS.contains(player.getUUID());
                PIG_PLAYERS.add(player.getUUID());
                CURSED_PIGS.remove(player.getUUID());
                PIG_SHIELD_BREAK_COUNT.remove(player.getUUID());
                SAVED_PIG_STATES.remove(player.getUUID());
                // 猪被重新分配为猪（如德古拉血仆结束回退）时，也要清包并确保猪形态与视角生效
                if (!wasAlreadyPig || !(player instanceof ServerPlayer sp))
                    return;
                SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
                if (gameWorld == null)
                    return;
                restorePigFormAndState(sp, gameWorld, null);
                schedulePigRevertFollowup(sp, gameWorld, null, null);
                return;
            }
            if (!PIG_PLAYERS.contains(player.getUUID()))
                return;
            if (!(player instanceof ServerPlayer sp))
                return;
            SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
            if (gameWorld == null)
                return;
            if (gameWorld.getGameStatus() != SREGameWorldComponent.GameStatus.ACTIVE
                        && gameWorld.getGameStatus() != SREGameWorldComponent.GameStatus.INITIATING)
                return;

            gameWorld.removeRole(sp);
            gameWorld.addRole(sp, ModRoles.PIG);

            // 切职业时 ModdedRoleRemoved 已移除 PIG_PLAYER_KEY 并清空猪形态；
            // 这里先清理被拒绝职业刚刚初始化的组件/稀疏槽位，再重新挂载猪组件与特殊外形。
            cleanupRejectedRoleAllSlots(sp, role);
            PigStateSnapshot snapshot = consumeFreshSnapshot(sp);
            restorePigFormAndState(sp, gameWorld, snapshot);

            // 只有「死亡后被亡灵法师复活」这种场景才该返还次数；
            // 平时被 /changerole / 职业书换角色时不能凭空给亡灵法师加一次复活。
            if (!PlayerParticipation.isActive(sp)) {
                RoleRuntime.refundNecromancerRevive(sp);
            }

            schedulePigRevertFollowup(sp, gameWorld, role, snapshot);
        });
    }

    static boolean shouldPreservePigStateOnRoleRemoval(Player player) {
        if (player == null || player.level() == null || player.level().isClientSide()) {
            return false;
        }
        UUID id = player.getUUID();
        if (!PIG_PLAYERS.contains(id) || CURSED_PIGS.contains(id)) {
            return false;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
        if (gameWorld == null) {
            return false;
        }
        SREGameWorldComponent.GameStatus status = gameWorld.getGameStatus();
        return status == SREGameWorldComponent.GameStatus.ACTIVE
                || status == SREGameWorldComponent.GameStatus.INITIATING;
    }

    static void capturePigStateForRevert(
            Player player,
            int armor,
            int feedCompleteCount,
            Map<UUID, Integer> feedCooldowns,
            boolean wasInPigForm,
            UUID skinOwnerUuid) {
        if (player == null || player.level() == null) {
            return;
        }
        Map<UUID, Integer> cooldownCopy = feedCooldowns == null || feedCooldowns.isEmpty()
                ? Map.of()
                : new HashMap<>(feedCooldowns);
        SAVED_PIG_STATES.put(player.getUUID(), new PigStateSnapshot(
                Math.max(0, armor),
                Math.max(0, feedCompleteCount),
                cooldownCopy,
                wasInPigForm,
                skinOwnerUuid != null ? skinOwnerUuid : player.getUUID(),
                player.level().getGameTime()));
    }

    private static PigStateSnapshot consumeFreshSnapshot(ServerPlayer sp) {
        if (sp == null || sp.level() == null) {
            return null;
        }
        PigStateSnapshot snapshot = SAVED_PIG_STATES.remove(sp.getUUID());
        if (snapshot == null) {
            return null;
        }
        long nowTick = sp.level().getGameTime();
        if (Math.abs(nowTick - snapshot.capturedGameTime()) > SNAPSHOT_MAX_AGE_TICKS) {
            return null;
        }
        return snapshot;
    }

    private static boolean shouldPlayerBeInPigForm(ServerPlayer sp, SREGameWorldComponent gameWorld) {
        if (sp == null || gameWorld == null) {
            return false;
        }
        return gameWorld.getGameStatus() == SREGameWorldComponent.GameStatus.INITIATING
                || PlayerParticipation.isActive(sp);
    }

    private static void cleanupRejectedRoleAllSlots(ServerPlayer sp, SRERole rejectedRole) {
        if (sp == null || rejectedRole == null || rejectedRole.equals(ModRoles.PIG)) {
            return;
        }
        var server = sp.getServer();
        if (server != null) {
            try {
                RoleMethodDispatcher.onRemoveRole(rejectedRole, server, sp);
            } catch (Throwable ignored) {
            }
        }
        try {
            SRERoleDataPlayerComponent roleData = SRERoleDataPlayerComponent.KEY.getNullable(sp);
            if (roleData != null) {
                roleData.init();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void cleanupRejectedRoleSlotOnly(ServerPlayer sp, SRERole rejectedRole) {
        if (sp == null || rejectedRole == null || rejectedRole.equals(ModRoles.PIG)) {
            return;
        }
        try {
            var sparseKey = rejectedRole.getSparseSlotKey();
            if (sparseKey != null && !sparseKey.getId().equals(PathsroleComponents.PIG_PLAYER_KEY.slotId())) {
                sparseKey.remove(sp);
            }
        } catch (Throwable ignored) {
        }
        try {
            var legacyKey = rejectedRole.getComponentKey();
            if (legacyKey != null) {
                var legacyComp = legacyKey.getNullable(sp);
                if (legacyComp != null) {
                    legacyComp.clear();
                    legacyKey.sync(sp);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void restorePigFormAndState(
            ServerPlayer sp, SREGameWorldComponent gameWorld, PigStateSnapshot snapshot) {
        if (sp == null || sp.isRemoved() || gameWorld == null) {
            return;
        }
        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.getOrCreate(sp);
        if (comp == null) {
            return;
        }
        if (snapshot != null) {
            comp.restoreFeedState(snapshot.feedCompleteCount(), snapshot.feedCooldowns());
            if (!isCursedPig(sp)) {
                SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.getNullable(sp);
                if (armor != null) {
                    armor.setArmor(snapshot.armor());
                }
            }
        }
        if (shouldPlayerBeInPigForm(sp, gameWorld)) {
            PigFormHelper.clearTransformExpiry(sp.getUUID());
            UUID skinUuid = (snapshot != null
                    && snapshot.skinOwnerUuid() != null
                    && !snapshot.skinOwnerUuid().equals(net.minecraft.Util.NIL_UUID))
                    ? snapshot.skinOwnerUuid()
                    : sp.getUUID();
            comp.setPigForm(true, skinUuid);
        } else {
            comp.setPigForm(false, net.minecraft.Util.NIL_UUID);
        }
        comp.clearInventory();
    }

    private static void schedulePigRevertFollowup(
            ServerPlayer sp,
            SREGameWorldComponent gameWorld,
            SRERole rejectedRole,
            PigStateSnapshot snapshot) {
        if (sp == null || sp.level() == null)
            return;
        if (!(sp.level() instanceof ServerLevel sl))
            return;
        var server = sl.getServer();
        if (server == null || !server.isRunning())
            return;
        server.execute(() -> {
            if (!server.isRunning() || sp.isRemoved())
                return;
            if (!gameWorld.isRole(sp, ModRoles.PIG))
                return;
            if (rejectedRole != null && !rejectedRole.equals(ModRoles.PIG)) {
                cleanupRejectedRoleSlotOnly(sp, rejectedRole);
            }
            PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.getOrCreate(sp);
            if (comp != null) {
                comp.clearInventory();
                if (shouldPlayerBeInPigForm(sp, gameWorld)) {
                    PigFormHelper.clearTransformExpiry(sp.getUUID());
                    UUID skinUuid = sp.getUUID();
                    if (!comp.isInPigForm() || !skinUuid.equals(comp.getSkinOwnerUuid())) {
                        comp.setPigForm(true, skinUuid);
                    } else {
                        sp.refreshDimensions();
                        comp.sync();
                    }
                } else if (comp.isInPigForm()) {
                    comp.setPigForm(false, net.minecraft.Util.NIL_UUID);
                }
            }
            if (snapshot != null && !isCursedPig(sp)) {
                Long lastBreakTick = LAST_SHIELD_BREAK_TICK.get(sp.getUUID());
                if (lastBreakTick == null || lastBreakTick < snapshot.capturedGameTime()) {
                    SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.getNullable(sp);
                    if (armor != null && armor.getArmor() != snapshot.armor()) {
                        armor.setArmor(snapshot.armor());
                    }
                }
            }
            try {
                var psychoCCA = SREPlayerPsychoComponent.KEY.get(sp);
                if (psychoCCA != null) {
                    psychoCCA.stopPsycho();
                    psychoCCA.sync();
                }
            } catch (Exception ignored) {
            }
            clearBloodServantComponent(sp);
        });
    }

    private static void clearBloodServantComponent(ServerPlayer player) {
        // The optional role uses an SRE sparse slot. Removing a missing slot never allocates one.
        var key = io.wifi.starrailexpress.api.SparseRoleSlotKey.byId(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("habi_role_port", "blood_servant"));
        if (key != null) key.remove(player);
    }

    private static boolean isPig(Player player) {
        if (player == null)
            return false;
        if (player.level() == null)
            return false;
        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(player);
        if (comp != null && comp.isInPigForm())
            return true;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
        return gameWorld != null && (gameWorld.isRole(player, ModRoles.PIG) || CURSED_PIGS.contains(player.getUUID()));
    }

    public static boolean isCursedPig(Player player) {
        return player != null && CURSED_PIGS.contains(player.getUUID());
    }

    public static boolean isSleepingPig(Player player) {
        if (player == null || player.level() == null) return false;
        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(player);
        return comp != null && comp.isSleeping() && comp.isInPigForm() && !isCursedPig(player);
    }

    /** 已落地进入正式睡眠的丰饶猪：只有这时才锁 travel；空中下落阶段保留重力。 */
    public static boolean isSleepLandedPig(Player player) {
        if (player == null || player.level() == null) return false;
        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(player);
        return comp != null && comp.isSleepLanded() && comp.isInPigForm() && !isCursedPig(player);
    }

    /** 任务名是否在丰饶猪白名单内（睡觉 / 吃东西 / 喝水）。 */
    public static boolean isAllowedPigTaskName(String taskName) {
        return taskName != null && PIG_ALLOWED_TASK_NAMES.contains(taskName);
    }

    /**
     * 该玩家当前是否受丰饶猪任务限制：进行中对局里角色为丰饶猪且仍存活在局中（被诅咒变成猪形态的其他职业不受限）。
     */
    public static boolean isPigTaskRestricted(Player player) {
        if (player == null || player.level() == null || player.level().isClientSide()) return false;
        if (!(player instanceof ServerPlayer sp) || isCursedPig(sp)) return false;
        SREGameWorldComponent gw = SREGameWorldComponent.KEY.getNullable(sp.level());
        return gw != null && gw.isRole(sp, ModRoles.PIG) && PlayerParticipation.isActive(sp);
    }

    private static boolean isSleepBypassReason(ResourceLocation reason) {
        if (reason == null) return false;
        String path = reason.getPath();
        return path.equals(GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.getPath())
                || path.equals(GameConstants.DeathReasons.LOOSE_END.getPath());
    }

    /**
     * 丰饶猪的「睡觉」技能：仅当拥有未完成的 SLEEP 任务时可用（不再限制护盾层数）。
     * 成功后护盾未满 5 层时 +1，并进入 40 秒睡眠（空中会先关闭飞行并落到地面，落地后才开始计时与趴睡）：
     * 无敌、不可被喂食、不可移动/交互/使用其他技能；通过每 tick 推进上游 SleepTask 的 timer，
     * 40 秒结束后才由上游任务组件正常结算完成奖励。
     */
    public static boolean useSleepSkill(ServerPlayer caster) {
        try {
            return useSleepSkillInternal(caster);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] pig sleep skill failed caster={}",
                    caster != null ? caster.getUUID() : null, t);
            return false;
        }
    }

    private static boolean useSleepSkillInternal(ServerPlayer caster) {
        if (caster == null || caster.isRemoved() || caster.level() == null || caster.level().isClientSide()) return false;
        if (!isPig(caster) || isCursedPig(caster)) return false;
        if (!PlayerParticipation.isActive(caster) || !GameUtils.isGameRunning(caster)) return false;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(caster.level());
        if (gameWorld == null || !gameWorld.isRole(caster, ModRoles.PIG) || !gameWorld.isSkillAvailable) return false;
        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(caster);
        if (comp == null) return false;
        if (comp.isSleeping()) {
            caster.displayClientMessage(
                    Component.translatable("message.pathsrole.pig.sleep_already"), true);
            return false;
        }
        SREPlayerTaskComponent taskComp = SREPlayerTaskComponent.KEY.getNullable(caster);
        SREPlayerTaskComponent.TrainTask task = taskComp != null
                ? taskComp.tasks.get(SREPlayerTaskComponent.Task.SLEEP) : null;
        if (!(task instanceof SREPlayerTaskComponent.SleepTask sleepTask) || task.isFulfilled(caster)) {
            caster.displayClientMessage(
                    Component.translatable("message.pathsrole.pig.sleep_no_task"), true);
            return false;
        }
        if (!PigPlayerComponent.setSleepTaskTimer(sleepTask, PigPlayerComponent.SLEEP_DURATION_TICKS)) {
            PathsRoleMod.LOGGER.warn("[pathsrole] Cannot start pig sleep: SleepTask.timer unavailable for {}", caster.getUUID());
            return false;
        }
        if (!comp.startSleep()) return false;
        // 加盾上限：仅睡觉这一处，护盾已达 5 层及以上时不再加盾
        SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.getNullable(caster);
        if (armor != null && armor.getArmor() < 5) armor.addArmor(1);
        caster.setSprinting(false);
        if (caster.getAbilities().flying) {
            caster.getAbilities().flying = false;
            caster.onUpdateAbilities();
        }
        caster.setDeltaMovement(Vec3.ZERO);
        caster.hurtMarked = true;
        if (caster.connection != null) {
            caster.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(
                    caster.getId(), Vec3.ZERO));
        }
        comp.sync();
        return true;
    }

    private static void handlePigShieldBroken(ServerPlayer victim, @Nullable Player killer) {
        if (victim == null || victim.isRemoved() || victim.level() == null || victim.level().isClientSide()) return;
        try {
            handlePigShieldBrokenInternal(victim, killer);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] pig shield break handling failed victim={}",
                    victim.getUUID(), t);
        }
    }

    private static void handlePigShieldBrokenInternal(ServerPlayer victim, @Nullable Player killer) {
        ItemEntity porkEntity = new ItemEntity(victim.level(),
                victim.getX(), victim.getY() + 0.5, victim.getZ(),
                new ItemStack(Items.PORKCHOP));
        porkEntity.setPickUpDelay(10);
        victim.level().addFreshEntity(porkEntity);

        if (killer instanceof ServerPlayer sk) {
            sk.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.CONFUSION, 600, 1));
            if (!isPig(sk) && !CURSED_PIGS.contains(sk.getUUID())) {
                UUID killerId = sk.getUUID();
                int count = PIG_SHIELD_BREAK_COUNT.getOrDefault(killerId, 0) + 1;
                PIG_SHIELD_BREAK_COUNT.put(killerId, count);
                if (count >= CURSE_BREAK_THRESHOLD) {
                    applyPigCurse(sk);
                }
            }
        }

        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(victim);
        if (comp != null) {
            comp.sync();
        }
    }

    private static void applyPigCurse(ServerPlayer player) {
        if (player == null || player.isRemoved() || player.level() == null || player.level().isClientSide())
            return;
        if (!(player.level() instanceof ServerLevel sl))
            return;
        var server = sl.getServer();
        if (server == null || !server.isRunning())
            return;
        if (CURSED_PIGS.contains(player.getUUID()))
            return;
        CURSED_PIGS.add(player.getUUID());

        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.getOrCreate(player);
        if (comp != null) {
            comp.cancelSleeping();
            comp.clearInventory();
            comp.setPigForm(true, player.getUUID());
        }

        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("message.pathsrole.pig.cursed")
                        .withStyle(net.minecraft.ChatFormatting.RED),
                false);
    }

    @Override
    public void onShieldBroken(ServerPlayer holder, ServerPlayer killer, RoleHookContext ctx) {
        Player victim = holder;
        if (victim == null || victim.level() == null || victim.level().isClientSide())
            return;
        if (!isPig(victim) || isCursedPig(victim))
            return;
        if (!(victim instanceof ServerPlayer spVictim))
            return;
        LAST_SHIELD_BREAK_TICK.put(spVictim.getUUID(), spVictim.level().getGameTime());
        handlePigShieldBroken(spVictim, killer);
    }

    private static void clearPigForm(Player victim, ResourceLocation deathReason) {
        if (victim == null || victim.level() == null)
            return;
        if (!isPig(victim))
            return;
        if (victim.level().isClientSide())
            return;
        var players = victim.level().players();
        if (players == null)
            return;
        players.forEach(p -> {
            if (p != null)
                p.playNotifySound(SoundEvents.PIG_DEATH, SoundSource.PLAYERS, 3.0F, 1.0F);
        });

        // 猪死后必须退出猪形态：否则变旁观后仍然套用猪的碰撞箱/眼高，并且被
        // 「猪不能交互」的拦截锁死，无法换人观战。
        PigPlayerComponent deadComp = PathsroleComponents.PIG_PLAYER_KEY.peek(victim);
        if (deadComp != null) {
            deadComp.cancelSleeping();
            if (deadComp.isInPigForm()) {
                deadComp.setPigForm(false, net.minecraft.Util.NIL_UUID);
                if (victim instanceof ServerPlayer deadSp) {
                    deadSp.refreshDimensions();
                }
            }
        }
        CURSED_PIGS.remove(victim.getUUID());
    }

    @Override
    public void onDeath(ServerPlayer player, ResourceLocation reason, RoleHookContext ctx) {
        clearPigForm(player, reason);
    }

    private static boolean allowAfterShield(Player player, Player killer, ResourceLocation deathReason) {
        if (player == null || player.level() == null)
            return true;
        if (!isPig(player) || isCursedPig(player) || player.level().isClientSide() || deathReason == null)
            return true;
        if (!(player instanceof ServerPlayer spVictim))
            return true;

        String path = deathReason.getPath();
        if (path == null)
            return true;

        if (path.equals(GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.getPath())
                || path.equals(GameConstants.DeathReasons.DEATH_AFK.getPath())) {
            return true;
        }

        long nowTick = spVictim.level().getGameTime();
        Long lastBreakTick = LAST_SHIELD_BREAK_TICK.get(spVictim.getUUID());
        if (lastBreakTick != null && lastBreakTick == nowTick) {
            // 同一次 killPlayer 调用中 OnShieldBroken 已消耗 1 层护盾并掉落 1 块猪排，直接抵消死亡
            return false;
        }

        var armorKey = SREArmorPlayerComponent.KEY;
        if (armorKey == null)
            return true;
        SREArmorPlayerComponent armor = armorKey.getNullable(spVictim);
        if (armor == null || armor.getArmor() <= 0)
            return true;

        armor.removeArmor();
        LAST_SHIELD_BREAK_TICK.put(spVictim.getUUID(), nowTick);
        handlePigShieldBroken(spVictim, killer);
        return false;
    }

    @Override
    public Decision allowDeath(ServerPlayer player, ResourceLocation reason, RoleHookContext ctx) {
        return isSleepingPig(player) && !isSleepBypassReason(reason) ? Decision.DENY : Decision.PASS;
    }

    @Override
    public Decision allowDeathByKiller(ServerPlayer victim, ServerPlayer killer, ResourceLocation reason, RoleHookContext ctx) {
        return isSleepingPig(victim) && !isSleepBypassReason(reason) ? Decision.DENY : Decision.PASS;
    }

    @Override
    public Decision afterShieldAllowDeath(ServerPlayer player, ResourceLocation reason, RoleHookContext ctx) {
        return isSleepingPig(player) && !isSleepBypassReason(reason) ? Decision.DENY : Decision.PASS;
    }

    @Override
    public Decision afterShieldAllowDeathByKiller(ServerPlayer victim, ServerPlayer killer, ResourceLocation reason, RoleHookContext ctx) {
        if (isSleepingPig(victim) && !isSleepBypassReason(reason)) {
            return Decision.DENY;
        }
        return allowAfterShield(victim, killer, reason) ? Decision.PASS : Decision.DENY;
    }

    private static InteractionResultHolder<ItemStack> useItemInForm(Player player, Level world, InteractionHand hand) {
        if (world == null || player == null || hand == null)
            return InteractionResultHolder.pass(ItemStack.EMPTY);
        if (world.isClientSide() || !isPig(player))
            return InteractionResultHolder.pass(ItemStack.EMPTY);
        if (!PlayerParticipation.isActive(player) || !GameUtils.isGameRunning(player))
            return InteractionResultHolder.pass(ItemStack.EMPTY);
        ItemStack held = player.getItemInHand(hand);
        return InteractionResultHolder.consume(held != null ? held : ItemStack.EMPTY);
    }

    @Override
    public InteractionResult useItem(ServerPlayer player, ItemStack stack, InteractionHand hand, RoleHookContext ctx) {
        return useItemInForm(player, player.level(), hand).getResult();
    }

    private static InteractionResult useBlockInForm(Player player, Level world, InteractionHand hand, BlockHitResult hitResult) {
        if (world == null || player == null || hitResult == null)
            return InteractionResult.PASS;
        // 睡眠中的猪拒绝任何方块交互（包括床，避免玩家用床提前推进上游 SleepTask）
        if (isSleepingPig(player))
            return InteractionResult.FAIL;
        if (world.isClientSide() || !isPig(player))
            return InteractionResult.PASS;
        if (!PlayerParticipation.isActive(player) || !GameUtils.isGameRunning(player))
            return InteractionResult.PASS;
        if (world.getBlockState(hitResult.getBlockPos()).getBlock() instanceof net.minecraft.world.level.block.BedBlock)
            return InteractionResult.PASS;
        return InteractionResult.FAIL;
    }

    @Override
    public InteractionResult useBlock(ServerPlayer player, BlockHitResult hitResult, InteractionHand hand, RoleHookContext ctx) {
        return useBlockInForm(player, player.level(), hand, hitResult);
    }

    private static InteractionResult attackBlockInForm(Player player, Level world, InteractionHand hand, BlockPos pos) {
        if (world == null || player == null || pos == null)
            return InteractionResult.PASS;
        if (world.isClientSide() || !isPig(player))
            return InteractionResult.PASS;
        if (!PlayerParticipation.isActive(player) || !GameUtils.isGameRunning(player))
            return InteractionResult.PASS;
        return InteractionResult.FAIL;
    }

    @Override
    public InteractionResult attackBlock(ServerPlayer player, BlockPos pos, InteractionHand hand, RoleHookContext ctx) {
        return attackBlockInForm(player, player.level(), hand, pos);
    }

    private static InteractionResult attackEntityInForm(Player player, Level world, InteractionHand hand, Entity entity) {
        if (world == null || player == null || entity == null)
            return InteractionResult.PASS;
        if (world.isClientSide() || !isPig(player))
            return InteractionResult.PASS;
        if (!PlayerParticipation.isActive(player) || !GameUtils.isGameRunning(player))
            return InteractionResult.PASS;
        return InteractionResult.FAIL;
    }

    @Override
    public InteractionResult attackEntity(ServerPlayer player, Entity entity, InteractionHand hand, RoleHookContext ctx) {
        return attackEntityInForm(player, player.level(), hand, entity);
    }

    private static InteractionResult useEntityInForm(Player player, Level world, InteractionHand hand, Entity entity) {
        if (world == null || player == null || hand == null || entity == null)
            return InteractionResult.PASS;
        try {
            return useEntityInFormInternal(player, world, hand, entity);
        } catch (Throwable t) {
            // 上游任务组件/商店组件等调用失败时兜底，绝不让异常冒泡到服务端交互流程
            warnGuardFailed("useEntity", player, t);
            return InteractionResult.PASS;
        }
    }

    private static InteractionResult useEntityInFormInternal(Player player, Level world, InteractionHand hand, Entity entity) {
        // 猪猪自己右键任何实体都拦截（死后/局外不再拦截，否则旁观会被锁死）
        if (isPig(player) && !world.isClientSide()) {
            if (!PlayerParticipation.isActive(player) || !GameUtils.isGameRunning(player))
                return InteractionResult.PASS;
            return InteractionResult.FAIL;
        }
        // 睡觉中的丰饶猪不可喂食（双端拦截，避免客户端预测消耗食物）
        if (entity instanceof Player sleepingTarget && isSleepingPig(sleepingTarget)) {
            // 客户端手持吃喝时仍返回 SUCCESS 把交互包发给服务端，让服务端回 sleep_no_feed 提示
            if (world.isClientSide())
                return isPigFeedItem(player.getItemInHand(hand)) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            if (player instanceof ServerPlayer feeder && feeder != sleepingTarget) {
                feeder.displayClientMessage(
                        Component.translatable("message.pathsrole.pig.sleep_no_feed"), true);
            }
            return InteractionResult.FAIL;
        }

        // 酒狐同源的双端预测拦截：客户端手持吃的/喝的右键丰饶猪时先吃掉这次交互，
        // 防止原版继续走 useItem 把喂食者自己的食物吃掉；真正判定都在服务端。
        if (world.isClientSide()) {
            if (!(entity instanceof Player clientTarget) || clientTarget == player)
                return InteractionResult.PASS;
            if (isPig(player) || !isPig(clientTarget) || isCursedPig(clientTarget))
                return InteractionResult.PASS;
            return isPigFeedItem(player.getItemInHand(hand))
                    ? InteractionResult.SUCCESS : InteractionResult.PASS;
        }

        if (!(player instanceof ServerPlayer feeder))
            return InteractionResult.PASS;
        if (!(entity instanceof Player pigPlayer))
            return InteractionResult.PASS;
        if (!isPig(pigPlayer) || isCursedPig(pigPlayer))
            return InteractionResult.PASS;
        if (feeder == pigPlayer)
            return InteractionResult.PASS;
        if (!PlayerParticipation.isActive(pigPlayer))
            return InteractionResult.PASS;
        if (!PlayerParticipation.isActive(feeder))
            return InteractionResult.PASS;
        if (!GameUtils.isGameRunning(feeder))
            return InteractionResult.PASS;

        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(pigPlayer);
        if (comp == null)
            return InteractionResult.PASS;

        ItemStack stack = feeder.getItemInHand(hand);
        boolean isDrink = isPigDrink(stack);
        boolean isFood = isPigFood(stack);
        if (!isDrink && !isFood)
            return InteractionResult.PASS;

        // 同一喂食者冷却中：吃掉这次交互但不消耗物品，避免喂食者把自己的食物吃掉
        if (!comp.canFeed(feeder.getUUID()))
            return InteractionResult.SUCCESS;

        SREPlayerTaskComponent taskComp = SREPlayerTaskComponent.KEY.getNullable(pigPlayer);
        if (taskComp == null || taskComp.tasks == null)
            return InteractionResult.PASS;

        // 与酒狐一致：只看未完成的 EAT/DRINK 任务
        int kind = 0;
        SREPlayerTaskComponent.TrainTask eatTask = taskComp.tasks.get(SREPlayerTaskComponent.Task.EAT);
        if (eatTask != null && !eatTask.isFulfilled(pigPlayer)) {
            kind |= FEED_KIND_EAT;
        }
        SREPlayerTaskComponent.TrainTask drinkTask = taskComp.tasks.get(SREPlayerTaskComponent.Task.DRINK);
        if (drinkTask != null && !drinkTask.isFulfilled(pigPlayer)) {
            kind |= FEED_KIND_DRINK;
        }
        if (kind == 0) {
            feeder.displayClientMessage(
                    Component.translatable("message.pathsrole.pig.feed_no_task"), true);
            return InteractionResult.SUCCESS;
        }

        // 与酒狐一致：按物品类别匹配对应任务；蜂蜜瓶归为饮品（不再先判 FOOD 导致只尝试 EAT）
        boolean correct = (isDrink && (kind & FEED_KIND_DRINK) != 0)
                || (isFood && (kind & FEED_KIND_EAT) != 0);
        if (!correct) {
            feeder.displayClientMessage(
                    Component.translatable("message.pathsrole.pig.feed_wrong_kind"), true);
            return InteractionResult.SUCCESS;
        }

        // 与酒狐一致：走上游任务组件的官方完成入口，让任务循环照常结算
        try {
            if (isDrink) {
                taskComp.drinkCocktail();
            } else {
                taskComp.eatFood();
            }
        } catch (Throwable t) {
            // 任务结算异常时不扣物品、不给奖励，只记录日志并吃掉交互避免喂食者自己吃掉食物
            warnGuardFailed("feedComplete", feeder, t);
            return InteractionResult.SUCCESS;
        }

        comp.setFeedCooldown(feeder.getUUID());

        if (!feeder.isCreative()) {
            stack.shrink(1);
        }

        SREPlayerShopComponent feederShop = SREPlayerShopComponent.KEY.getNullable(feeder);
        if (feederShop != null) {
            feederShop.award(5, LedgerCategory.MODIFIER_EFFECT);
        }

        comp.onFeedComplete();

        try {
            comp.sync();
            taskComp.sync();
        } catch (Throwable t) {
            // 同步失败不影响已完成的喂食结算，避免异常导致整次交互回滚/崩溃
            warnGuardFailed("feedSync", feeder, t);
        }

        feeder.playNotifySound(SoundEvents.PLAYER_BURP, SoundSource.PLAYERS, 0.5F, 1.0F);

        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResult useEntity(ServerPlayer player, Entity entity, InteractionHand hand, RoleHookContext ctx) {
        return useEntityInForm(player, player.level(), hand, entity);
    }

    public static InteractionResult feed(ServerPlayer player, Entity target, InteractionHand hand) {
        return useEntityInForm(player, player.level(), hand, target);
    }

    public static void initializeRound(ServerLevel level) {
        PIG_PLAYERS.clear();
        CURSED_PIGS.clear();
        PIG_SHIELD_BREAK_COUNT.clear();
        LAST_SHIELD_BREAK_TICK.clear();
        SAVED_PIG_STATES.clear();
        if (level != null && level.getServer() != null) {
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(sp);
                if (comp != null) comp.resetRoundState();
            }
        }
    }

    public static void endRound(ServerLevel level) {
        if (level != null && level.getServer() != null) {
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(sp);
                if (comp != null) comp.cancelSleeping();
                if (CURSED_PIGS.contains(sp.getUUID())) {
                    if (comp != null && comp.isInPigForm()) {
                        comp.setPigForm(false, net.minecraft.Util.NIL_UUID);
                    }
                    sp.refreshDimensions();
                }
            }
        }
        PIG_PLAYERS.clear();
        CURSED_PIGS.clear();
        PIG_SHIELD_BREAK_COUNT.clear();
        LAST_SHIELD_BREAK_TICK.clear();
        SAVED_PIG_STATES.clear();
    }

    /** 猪交互拦截专用事件阶段：显式声明排在 Fabric 默认阶段（上游 RoleEventDispatcher 的监听所在）之前。 */
    private static final ResourceLocation PIG_INTERCEPT_PHASE = PathsRoleMod.id("pig_intercept");

    private static <T> void registerBeforeDefault(Event<T> event, T listener) {
        if (event == null || listener == null) return;
        event.register(PIG_INTERCEPT_PHASE, listener);
        event.addPhaseOrdering(PIG_INTERCEPT_PHASE, Event.DEFAULT_PHASE);
    }

    /** 猪交互拦截统一服务端防护：任何 Throwable 只记录日志并放行，绝不让异常冒泡导致服务端 tick/交互崩溃。 */
    private static InteractionResultHolder<ItemStack> safeUseItemGuard(Player player, Level world, InteractionHand hand) {
        try {
            if (player == null || world == null || hand == null) return InteractionResultHolder.pass(ItemStack.EMPTY);
            return alternateForm(player)
                    ? useItemInForm(player, world, hand) : InteractionResultHolder.pass(player.getItemInHand(hand));
        } catch (Throwable t) {
            warnGuardFailed("useItem", player, t);
            return InteractionResultHolder.pass(ItemStack.EMPTY);
        }
    }

    private static InteractionResult safeUseBlockGuard(Player player, Level world, InteractionHand hand,
                                                       BlockHitResult hitResult) {
        try {
            if (player == null || world == null || hand == null || hitResult == null) return InteractionResult.PASS;
            return alternateForm(player) ? useBlockInForm(player, world, hand, hitResult) : InteractionResult.PASS;
        } catch (Throwable t) {
            warnGuardFailed("useBlock", player, t);
            return InteractionResult.PASS;
        }
    }

    private static InteractionResult safeAttackBlockGuard(Player player, Level world, InteractionHand hand, BlockPos pos,
                                                          net.minecraft.core.Direction direction) {
        try {
            if (player == null || world == null || hand == null || pos == null) return InteractionResult.PASS;
            return alternateForm(player) ? attackBlockInForm(player, world, hand, pos) : InteractionResult.PASS;
        } catch (Throwable t) {
            warnGuardFailed("attackBlock", player, t);
            return InteractionResult.PASS;
        }
    }

    private static InteractionResult safeAttackEntityGuard(Player player, Level world, InteractionHand hand, Entity entity,
                                                           net.minecraft.world.phys.EntityHitResult hit) {
        try {
            if (player == null || world == null || hand == null || entity == null) return InteractionResult.PASS;
            return alternateForm(player) ? attackEntityInForm(player, world, hand, entity) : InteractionResult.PASS;
        } catch (Throwable t) {
            warnGuardFailed("attackEntity", player, t);
            return InteractionResult.PASS;
        }
    }

    private static InteractionResult safeUseEntityGuard(Player player, Level world, InteractionHand hand, Entity entity,
                                                        net.minecraft.world.phys.EntityHitResult hit) {
        try {
            if (player == null || world == null || hand == null || entity == null) return InteractionResult.PASS;
            // 丰饶猪目标（含被诅咒变猪）的喂食与交互直接在这里处理，不再依赖上游 RoleScope.TARGET 派发
            return alternateForm(player)
                    || (entity instanceof Player target && (alternateForm(target) || isPig(target)))
                    ? useEntityInForm(player, world, hand, entity) : InteractionResult.PASS;
        } catch (Throwable t) {
            warnGuardFailed("useEntity", player, t);
            return InteractionResult.PASS;
        }
    }

    private static final int FEED_KIND_EAT = 1;
    private static final int FEED_KIND_DRINK = 2;

    /** 是否饮品（与 xiaoyu 酒狐一致：鸡尾酒 / 药水 / 蜂蜜瓶）。 */
    private static boolean isPigDrink(ItemStack stack) {
        if (stack == null || stack.isEmpty())
            return false;
        return stack.getItem() instanceof CocktailItem
                || stack.getItem() instanceof PotionItem
                || stack.getItem() instanceof HoneyBottleItem;
    }

    /** 是否食物（与 xiaoyu 酒狐一致：带 FOOD 组件且不是饮品，蜂蜜瓶按饮品算）。 */
    private static boolean isPigFood(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && !isPigDrink(stack) && stack.has(DataComponents.FOOD);
    }

    private static boolean isPigFeedItem(ItemStack stack) {
        return isPigDrink(stack) || isPigFood(stack);
    }

    private static void warnGuardFailed(String action, @Nullable Player player, Throwable t) {
        try {
            PathsRoleMod.LOGGER.warn("[pathsrole] pig interaction guard {} failed player={}",
                    action, player != null ? player.getUUID() : null, t);
        } catch (Throwable ignored) {
            // 日志本身不能再抛异常打断服务端主线程
        }
    }

    private static void registerPigInteractionGuards() {
        // 1. 阻止猪猪使用物品（空气右键）
        registerBeforeDefault(UseItemCallback.EVENT, PigEvents::safeUseItemGuard);

        // 2. 阻止猪猪右键方块（放置/使用方块），但允许右键床睡觉
        registerBeforeDefault(UseBlockCallback.EVENT, PigEvents::safeUseBlockGuard);

        // 3. 阻止猪猪破坏方块
        registerBeforeDefault(AttackBlockCallback.EVENT, PigEvents::safeAttackBlockGuard);

        // 4. 阻止猪猪攻击实体
        registerBeforeDefault(AttackEntityCallback.EVENT, PigEvents::safeAttackEntityGuard);

        // 5. 猪猪不能右键实体（但其他玩家仍可喂食猪猪）
        registerBeforeDefault(UseEntityCallback.EVENT, PigEvents::safeUseEntityGuard);
    }

    private static boolean alternateForm(Player player) {
        if (player == null || player.level() == null || player.level().isClientSide()) return false;
        var form = PathsroleComponents.PIG_PLAYER_KEY.peek(player);
        if (!isCursedPig(player) && (form == null || !form.isInPigForm())) return false;
        var world = SREGameWorldComponent.KEY.getNullable(player.level());
        return world == null || !world.isRole(player, ModRoles.PIG);
    }

    public static RoleHooks hooks() {
        var handler = new PigEvents();
        return RoleHooks.builder().combat(handler).interaction(handler).build();
    }
}
