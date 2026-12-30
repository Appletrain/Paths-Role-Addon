package org.agmas.pathsrole.init;

import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoArchiveDisplay;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import static io.wifi.starrailexpress.api.SparseRoleSlotKey.registered;

import io.wifi.starrailexpress.api.CustomWinnerRole;
import io.wifi.starrailexpress.api.InstinctType;
import io.wifi.starrailexpress.api.NormalRole;
import io.wifi.starrailexpress.api.RoleSkill;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.TMMRoles;
import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.index.TMMItems;
import io.wifi.starrailexpress.util.ShopEntry;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.agmas.noellesroles.Noellesroles;
import org.agmas.pathsrole.Paths;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.cca.PathsroleComponents;

import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ReimuInstinctVisibility;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ReimuShopHandler;
import org.agmas.pathsrole.game.roles.paths.elation.kira.KiraShopHandler;
import io.wifi.starrailexpress.cca.SREPlayerTaskComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.the_hunt.bountyhunter.BountyHunterPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.the_hunt.bountyhunter.BountyHunterShopHandler;
import org.agmas.pathsrole.game.roles.paths.nihility.shion.ShionPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.nihility.shion.ShionShopHandler;
import org.jetbrains.annotations.Nullable;

public class ModRoles {
    private static final Map<UUID, Long> PIG_FLIGHT_END_TICKS = new HashMap<>();
    public static final ResourceLocation REIMU_ID = PathsRoleMod.id("reimu");
    public static final int REIMU_INSTINCT_COLOR = ReimuInstinctVisibility.REIMU_INSTINCT_COLOR;
    public static final ResourceLocation BOUNTY_HUNTER_ID = PathsRoleMod.id("bounty_hunter");
    public static final ResourceLocation SHION_ID = PathsRoleMod.id("shion");
    public static final ResourceLocation KIRA_ID = PathsRoleMod.id("kira");
    public static final ResourceLocation JOSUKE_ID = PathsRoleMod.id("josuke");
    public static final ResourceLocation PIG_ID = PathsRoleMod.id("pig");
    public static final ResourceLocation LOST_KILLER_ID = ResourceLocation.fromNamespaceAndPath("noellesroles", "lost_killer");
    public static final SRERole REIMU = (SRERole)new NormalRole(REIMU_ID, 0xFFDC3C3C, false, false, SRERole.MoodType.FAKE, (int)((double)TMMRoles.CIVILIAN.getMaxSprintTime() * 2.5), false){

        public Paths path = Paths.EQUILIBRIUM;

        public Paths getPath() {
            return path;
        }

        @Override
        public List<ItemStack> getDefaultItems() {
            return List.of(ModItems.REIMU_GOHEI.getDefaultInstance(),
                    ModItems.REIMU_SPELL_CARD.getDefaultInstance(),
                    ModItems.BAN_LIST.getDefaultInstance());
        }

        public List<ShopEntry> getShopEntries() {
            return ReimuShopHandler.getEntries();
        }

        @Override
        public boolean afterShieldAllowDeath(Player victim, @Nullable Player killer, ResourceLocation deathReason,
                boolean spawnBody) {
            if (victim == null) return super.afterShieldAllowDeath(null, killer, deathReason, spawnBody);
            if (deathReason != null && deathReason.equals(Noellesroles.id("voodoo"))) {
                SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.get(victim);
                if (armor != null && armor.getArmor() > 0) {
                    return false;
                }
            }
            return super.afterShieldAllowDeath(victim, killer, deathReason, spawnBody);
        }
    }.setComponentKey(registered(PathsroleComponents.REIMU_PLAYER_KEY)).setCanSeeCoin(true).setCanUseInstinct(false).setBeSeenInstinctType(InstinctType.NONE, InstinctType.custom(REIMU_INSTINCT_COLOR)).setCanIgnoreBlackout(true).setDefaultEnableChance(1);
    public static final SRERole BOUNTY_HUNTER = (SRERole)new NormalRole(BOUNTY_HUNTER_ID, 0xFFB08060, false, false, SRERole.MoodType.FAKE, -1, false){

        public Paths path = Paths.THE_HUNT;

        public Paths getPath() {
            return path;
        }

        @Override
        public List<ItemStack> getDefaultItems() {
            return List.of(TMMItems.REVOLVER.getDefaultInstance());
        }

        public List<ShopEntry> getShopEntries() {
            return BountyHunterShopHandler.getEntries();
        }

        @Override
        public boolean onGunHit(Player killer, Player victim) {
            if (killer == null || victim == null) return false;
            BountyHunterPlayerComponent comp = PathsroleComponents.getBountyHunterComponent(killer);
            if (comp == null) {
                return false;
            }
            if (!comp.isTarget(victim)) {
                return false;
            }
            return true;
        }
    }.setComponentKey(registered(PathsroleComponents.BOUNTY_HUNTER_PLAYER_KEY)).setNeutralForKiller(true).setCanSeeCoin(true).setCanUseInstinctAndNightVision(true).setCanIgnoreBlackout(false).setCanEarnKillerCoinAwardsFromKills(true).setKillExtraCoinAwards(5).setInitialCoinCount(100).setDefaultEnableNeededPlayerCount(10).setDefaultMax(1).setDefaultEnableChance(10000);
    public static final SRERole SHION = (SRERole)new CustomWinnerRole(SHION_ID, 0xFF7851A9, false, false, SRERole.MoodType.FAKE, -1, false){

        public Paths path = Paths.NIHILITY;

        public Paths getPath() {
            return path;
        }

        @Override
        public List<ItemStack> getDefaultItems() {
            return List.of(ModItems.BEGGING_BOWL.getDefaultInstance());
        }

        public List<ShopEntry> getShopEntries() {
            return ShionShopHandler.getEntries();
        }

        @Override
        public boolean didPlayerWin(ServerPlayer player, boolean original, GameUtils.WinStatus winStatus) {
            if (player == null) return original;
            ShionPlayerComponent comp = PathsroleComponents.getShionComponent(player);
            if (comp != null && comp.hasWinTriggered()) {
                return true;
            }
            return original;
        }
    }.setComponentKey(registered(PathsroleComponents.SHION_PLAYER_KEY)).setNeutrals(true).setCanSeeCoin(true).setCanUseInstinct(false).setBeSeenInstinctType(InstinctType.NONE, InstinctType.DEFAULT).setCanIgnoreBlackout(true).setOccupiedRoleCount(0).setDefaultMax(1).setDefaultEnableChance(6000);
    public static final SRERole KIRA = (SRERole)new NormalRole(KIRA_ID, 0xFFFFD700, false, true, SRERole.MoodType.FAKE, Integer.MAX_VALUE, true){

        public Paths path = Paths.ELATION;

        public Paths getPath() {
            return path;
        }

        public List<ShopEntry> getShopEntries() {
            return KiraShopHandler.getEntries();
        }
    }.setComponentKey(registered(PathsroleComponents.KIRA_PLAYER_KEY)).setCanSeeCoin(true).setOccupiedRoleCount(2).setCanBeRandomedByOtherRoles(false).setDefaultEnableNeededPlayerCount(12);
    public static final SRERole JOSUKE = (SRERole)new NormalRole(JOSUKE_ID, 0xFF7040B4, true, false, SRERole.MoodType.REAL, 100, false){

        public Paths path = Paths.ABUNDANCE;

        public Paths getPath() {
            return path;
        }

        public List<ShopEntry> getShopEntries() {
            return java.util.Collections.emptyList();
        }
    }.setComponentKey(registered(PathsroleComponents.JOSUKE_PLAYER_KEY)).setVigilanteTeam(true).setCanBeRandomedByOtherRoles(false).setDefaultMax(0);
    public static final SRERole PIG = (SRERole)new CustomWinnerRole(PIG_ID, 0xFFFFB4B4, false, false, SRERole.MoodType.REAL, Integer.MAX_VALUE, false){

        public Paths path = Paths.ABUNDANCE;

        public Paths getPath() {
            return path;
        }

        public List<ShopEntry> getShopEntries() {
            return java.util.Collections.emptyList();
        }

        @Override
        public boolean canIncreaseSurvivingInnocents() {
            return false;
        }

        @Override
        public java.util.function.Predicate<net.minecraft.world.item.Item> cantPickupItem(net.minecraft.world.entity.player.Player player) {
            if (player == null) return a -> false;
            return a -> true;
        }

        // 存活到最后即胜利（仅改变丰饶猪自己是否算赢；不改变任何阵营/独立角色的胜负与存活人数统计）
        @Override
        public boolean didPlayerWin(ServerPlayer player, boolean original, GameUtils.WinStatus winStatus) {
            if (player == null) return original;
            PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(player);
            return comp != null && comp.hasWinTriggered() ? true : original;
        }

        }.setComponentKey(registered(PathsroleComponents.PIG_PLAYER_KEY)).setCanBeRandomedByOtherRoles(false).setOccupiedRoleCount(0).setDefaultEnableChance(1).setDefaultMax(1).addOnlyRefreshableTasks(
            SREPlayerTaskComponent.Task.SLEEP,
            SREPlayerTaskComponent.Task.EAT,
            SREPlayerTaskComponent.Task.DRINK
    );

    // ============================================================
    // 团子（丰饶）—— 特殊中立阵营（loose_end）、带假心情的小团子
    // ============================================================

    public static final ResourceLocation DANGO_ID = PathsRoleMod.id("dango");
    public static final ResourceLocation DANGO_BECOME_SHIELD_SKILL_ID = PathsRoleMod.id("dango_become_shield");
    public static final ResourceLocation DANGO_BECOME_KNIFE_SKILL_ID = PathsRoleMod.id("dango_become_knife");
    public static final ResourceLocation DANGO_BECOME_LOCKPICK_SKILL_ID = PathsRoleMod.id("dango_become_lockpick");
    public static final ResourceLocation DANGO_HARDEN_SKILL_ID = PathsRoleMod.id("dango_harden");
    public static final ResourceLocation DANGO_EXPAND_SKILL_ID = PathsRoleMod.id("dango_expand");

    /**
     * 每个在线团子玩家当前的阵营状态（key = 团子玩家 UUID）。
     * 上游 SRERole 的阵营/存活计数/胜利方法不带玩家参数，只能通过这份按玩家记录的状态动态覆写；
     * 使用 Map 而不是单个 static 字段，避免多只团子互相覆盖导致直觉颜色/阵营判定被最后同步的那只污染。
     */
    public record DangoFactionState(int kind, boolean neutralForKiller, boolean neutralForInnocent) {
    }

    private static final java.util.Map<java.util.UUID, DangoFactionState> ACTIVE_DANGO_STATES =
            new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * 上游 SRERole 方法不带玩家参数，所以只能有一个“当前生效”的阵营视图。
     * 角色定义已限制每局至多 1 只团子（setDefaultMax(1)），这里再保证查询结果确定：
     * 永远取最近一次同步的团子状态，而不是“任意一只满足条件就为真”的聚合（多只残留时不会互相污染）。
     */
    private static volatile DangoFactionState PRIMARY_STATE;
    private static volatile java.util.UUID PRIMARY_STATE_ID;

    /** 更新/移除某只团子的阵营状态（服务端 sync() 与客户端读同步 NBT 时都会调用）。 */
    public static void updateDangoState(@org.jetbrains.annotations.Nullable java.util.UUID playerId,
                                        int factionKind, boolean neutralForKiller, boolean neutralForInnocent) {
        if (playerId == null) return;
        if (factionKind == DangoPlayerComponent.FACTION_NONE && !neutralForKiller && !neutralForInnocent) {
            clearActiveDangoState(playerId);
            return;
        }
        DangoFactionState state = new DangoFactionState(factionKind, neutralForKiller, neutralForInnocent);
        ACTIVE_DANGO_STATES.put(playerId, state);
        PRIMARY_STATE = state;
        PRIMARY_STATE_ID = playerId;
    }

    /** 团子被清理/释放/退场时移除其阵营状态。 */
    public static void clearActiveDangoState(@org.jetbrains.annotations.Nullable java.util.UUID playerId) {
        if (playerId == null) return;
        ACTIVE_DANGO_STATES.remove(playerId);
        if (playerId.equals(PRIMARY_STATE_ID)) {
            // 主视图被清理时退化到任意一个剩余团子状态；没有则回到“未定义”
            var it = ACTIVE_DANGO_STATES.entrySet().iterator();
            if (it.hasNext()) {
                var e = it.next();
                PRIMARY_STATE_ID = e.getKey();
                PRIMARY_STATE = e.getValue();
            } else {
                PRIMARY_STATE_ID = null;
                PRIMARY_STATE = null;
            }
        }
    }

    /** 当前生效的团子阵营视图（没有记录时为 null，按未定义阵营处理）。 */
    @org.jetbrains.annotations.Nullable
    private static DangoFactionState currentDangoState() {
        return PRIMARY_STATE;
    }

    private static boolean anyDangoState(java.util.function.Predicate<DangoFactionState> predicate) {
        DangoFactionState state = currentDangoState();
        return state != null && predicate.test(state);
    }

    /** 直觉颜色：纯杀手红 0xFFFF0000（上游 InstinctManager Color.RED），杀手中立橙 0xFFFFC800（Color.ORANGE）。 */
    private static boolean dangoInstinctRed() {
        return anyDangoState(s -> s.kind() == DangoPlayerComponent.FACTION_KILLER && !s.neutralForKiller());
    }

    private static boolean dangoInstinctOrange() {
        return anyDangoState(s -> (s.kind() == DangoPlayerComponent.FACTION_KILLER
                || s.kind() == DangoPlayerComponent.FACTION_NEUTRAL) && s.neutralForKiller());
    }

    private static boolean dangoIsKillerFaction() {
        return anyDangoState(s -> s.kind() == DangoPlayerComponent.FACTION_KILLER);
    }

    private static boolean dangoIsNeutralFaction() {
        return anyDangoState(s -> s.kind() == DangoPlayerComponent.FACTION_NEUTRAL);
    }

    private static boolean dangoIsCivilianFaction() {
        return anyDangoState(s -> s.kind() == DangoPlayerComponent.FACTION_CIVILIAN);
    }

    private static boolean dangoIsUndefinedFaction() {
        // 没有记录（尚未同步/已清理）或当前生效团子仍为未定义，按“未定义阵营”处理
        DangoFactionState state = currentDangoState();
        return state == null || state.kind() == DangoPlayerComponent.FACTION_NONE;
    }

    private static boolean dangoAnyNeutralForKiller() {
        return anyDangoState(DangoFactionState::neutralForKiller);
    }

    private static boolean dangoAnyNeutralForInnocent() {
        return anyDangoState(DangoFactionState::neutralForInnocent);
    }

    public static final SRERole DANGO = (SRERole) new CustomWinnerRole(
            DANGO_ID, 0xFFF48FB1, false, false, SRERole.MoodType.FAKE, Integer.MAX_VALUE, false) {

        public Paths path = Paths.ABUNDANCE;

        public Paths getPath() {
            return path;
        }

        public List<ShopEntry> getShopEntries() {
            return List.of();
        }

        // ---- 阵营完全跟随团子当前被摸出来的阵营（覆写上游 SRERole 的阵营/存活统计/胜利判定） ----
        // 基础阵营 = 特殊中立（dango.json 的 faction=loose_end）：未认主（无记录 / FACTION_NONE）时
        // isInnocent()=false、isNeutrals()=true，上游 getRoleType() 返回 2（特殊中立），
        // 角色图鉴/对局名单/分配权重/结算阵营卡都按特殊中立归类，不再落到平民阵营。
        @Override
        public boolean isInnocent() {
            // 职业介绍/角色图鉴内固定显示特殊中立，不随当前跟随阵营变化
            if (DangoArchiveDisplay.isActive()) return false;
            return dangoIsCivilianFaction();
        }

        @Override
        public boolean isNeutrals() {
            // 职业介绍/角色图鉴内固定显示特殊中立，不随当前跟随阵营变化
            if (DangoArchiveDisplay.isActive()) return true;
            // 未认主（无记录 / FACTION_NONE）= 特殊中立；认主其他中立角色也是中立；
            // 认主对象是“杀手中立”时按上游语义也算中立（canUseKiller=false / isNeutralForKiller=true）
            return dangoIsUndefinedFaction() || dangoIsNeutralFaction()
                    || (dangoIsKillerFaction() && dangoAnyNeutralForKiller());
        }

        @Override
        public boolean isKillerTeam() {
            // 上游 isKillerTeam = !isInnocent && (isNeutralForKiller || canUseKiller)
            if (DangoArchiveDisplay.isActive()) return false;
            return dangoInstinctRed() || dangoInstinctOrange();
        }

        @Override
        public boolean isKiller() {
            // 上游 isKiller 排除中立：纯杀手阵营才为 true，杀手中立不算
            if (DangoArchiveDisplay.isActive()) return false;
            return dangoInstinctRed();
        }

        /**
         * 对接上游直觉/名字/角色色：
         *  - 纯杀手阵营：canUseKiller=true → 杀手直觉默认把团子看成杀手红；
         *  - 杀手中立（isNeutralForKiller）：isNeutralForKiller=true 且 canUseKiller=false → 杀手直觉按上游规则为橙色；
         *  - 其他（平民/未定义/非杀手中立）：保持团子原本的粉色。
         */
        @Override
        public boolean canUseKiller() {
            if (DangoArchiveDisplay.isActive()) return false;
            return dangoInstinctRed();
        }

        @Override
        public boolean isNeutralForKiller() {
            if (DangoArchiveDisplay.isActive()) return false;
            return dangoInstinctOrange();
        }

        @Override
        public boolean isNeutralForInnocent() {
            return dangoAnyNeutralForInnocent();
        }

        /**
         * 假心情为团子的基础状态；左上角心情/理智图标由上游 HudMoodRenderer 取
         * getDisplayRole(player).getMoodType() 决定（FAKE → renderKiller / REAL → renderCivilian），
         * 所以这里按团子当前阵营同步：
         *  - 跟随平民阵营 → REAL（真心情/理智条，且 renderCivilian 会按 isNeutrals/isVigilanteTeam 选图标）；
         *  - 未定义 / 杀手 / 中立阵营 → FAKE（假心情，renderKiller 会按 isNeutrals/isInnocent 选图标）。
         * 配合已覆写的 isInnocent/isNeutrals/isNeutralForKiller，图标与颜色都会跟着阵营走。
         */
        @Override
        public SRERole.MoodType getMoodType() {
            return dangoIsCivilianFaction() ? SRERole.MoodType.REAL : SRERole.MoodType.FAKE;
        }

        @Override
        public int getColor() {
            // 职业介绍/角色图鉴内固定使用团子本色，不随当前跟随阵营变化
            if (DangoArchiveDisplay.isActive()) return 0xFFF48FB1;
            if (dangoInstinctRed()) return 0xFFFF0000;
            if (dangoInstinctOrange()) return 0xFFFFC800;
            return super.getColor();
        }

        @Override
        public int color() {
            // 职业介绍/角色图鉴内固定使用团子本色，不随当前跟随阵营变化
            if (DangoArchiveDisplay.isActive()) return 0xFFF48FB1;
            if (dangoInstinctRed()) return 0xFFFF0000;
            if (dangoInstinctOrange()) return 0xFFFFC800;
            return super.color();
        }

        // 以下 6 个方法完整版 SRE 的 SRERole 里存在：其中 isVisibleKillerTeammate / winWithKiller / winWithInnocent /
        // canIncreaseSurvivingKillers 在 role-api 编译桩未导出，所以不加 @Override（运行时仍是正常覆写）；
        // canIncreaseSurvivingInnocents / canEarnKillerCoinAwardsFromKills 在编译桩里存在，保留 @Override。
        public boolean isVisibleKillerTeammate() {
            // 上游 isVisibleKillerTeammate = isKillerTeam() || isKiller() || isNeutralForKiller()，与 isKillerTeam() 等价
            return dangoInstinctRed() || dangoInstinctOrange();
        }

        public boolean winWithKiller() {
            // 纯杀手阵营与杀手中立（isNeutralForKiller）都随杀手胜利（上游 winWithKiller = isKillerTeam && !isInnocent）
            return dangoIsKillerFaction()
                    || (dangoIsNeutralFaction() && dangoAnyNeutralForKiller());
        }

        public boolean winWithInnocent() {
            // 平民阵营或平民中立（isNeutralForInnocent）随平民胜利（上游 winWithInnocent = isNeutralForInnocent || isInnocent）
            return dangoIsCivilianFaction() || isNeutralForInnocent();
        }

        @Override
        public boolean canIncreaseSurvivingInnocents() {
            // 只有跟随平民阵营时才算存活的无辜者；未认主的特殊中立不再按平民占位（不阻挡杀手胜利结算）
            return dangoIsCivilianFaction();
        }

        public boolean canIncreaseSurvivingKillers() {
            // 上游默认 = isKiller()：杀手中立不算“杀手存活”
            return dangoInstinctRed();
        }

        @Override
        public boolean canEarnKillerCoinAwardsFromKills() {
            // 上游默认 = canUseKiller() && !isInnocent() && !isNeutrals()：杀手中立不获得杀手金币奖励
            return dangoInstinctRed();
        }

        /**
         * 胜负跟随团子当前被定义的阵营：
         * 未定义（没人摸过）→ 不算任何一方胜利（平民赢了也不算它赢）；
         * 摸过 → 跟随摸它的那方阵营的胜利结算。
         */
        @Override
        public boolean didPlayerWin(ServerPlayer player, boolean original, GameUtils.WinStatus winStatus) {
            DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(player);
            return comp != null && comp.followsWin(winStatus);
        }
    }
            .setComponentKey(registered(PathsroleComponents.DANGO_PLAYER_KEY))
            .setOccupiedRoleCount(1)
            .setCanSeeCoin(false)
            .setDefaultMax(1)
            .setDefaultEnableChance(10000);

    public static void bindCommittedRoles() {
        verifyUpstreamOverrides();
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (PIG_FLIGHT_END_TICKS.isEmpty()) return;
            long now = server.getTickCount();
            PIG_FLIGHT_END_TICKS.entrySet().removeIf(entry -> {
                if (now < entry.getValue()) return false;
                ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                if (player != null && !player.isCreative() && !player.isSpectator()) {
                    // 到期必须同时关掉 mayfly 和 flying：只关 mayfly 时正在飞的玩家仍然悬空
                    player.getAbilities().mayfly = false;
                    player.getAbilities().flying = false;
                    player.onUpdateAbilities();
                    // 恢复猪原本的「不能跳」限制（上游用 -1.0f 的 ADD_MULTIPLIED_TOTAL）
                    var jumpAttr = player.getAttribute(Attributes.JUMP_STRENGTH);
                    if (jumpAttr != null && jumpAttr.getModifier(Noellesroles.id("no_jumping")) == null) {
                        jumpAttr.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                                Noellesroles.id("no_jumping"), -1.0f,
                                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
                    }
                }
                return true;
            });
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> PIG_FLIGHT_END_TICKS.clear());
        io.wifi.starrailexpress.event.OnGameEnd.EVENT.register((level, gameWorldComponent) ->
                PIG_FLIGHT_END_TICKS.clear());
        RoleSkill.register(ModRoles.PIG, new RoleSkill.Definition[]{
            RoleSkill.skill(
                PathsRoleMod.id("pig_fly"),
                "skill.pathsrole.pig.fly",
                context -> {
                    ServerPlayer caster = context.player();
                    if (caster == null) return false;
                    if (caster.isRemoved()) return false;
                    if (caster.level() == null || caster.level().isClientSide()) return false;
                    if (!PlayerParticipation.isActive(caster))
                        return false;
                    ServerLevel serverLevel = caster.serverLevel();
                    if (serverLevel == null || !serverLevel.getServer().isRunning())
                        return false;
                    SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(caster.level());
                    if (gameWorld != null && !gameWorld.isSkillAvailable)
                        return false;
                    PigPlayerComponent flyingComp = PathsroleComponents.PIG_PLAYER_KEY.peek(caster);
                    if (flyingComp != null && flyingComp.isSleeping()) {
                        caster.displayClientMessage(
                                Component.translatable("message.pathsrole.pig.sleep_locked"), true);
                        return false;
                    }

                    caster.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 600, 2));
                    caster.addEffect(new MobEffectInstance(MobEffects.JUMP, 600, 2));

                    caster.getAbilities().mayfly = true;
                    caster.onUpdateAbilities();
                    var jumpAttr = caster.getAttribute(Attributes.JUMP_STRENGTH);
                    if (jumpAttr != null) {
                        jumpAttr.removeModifier(Noellesroles.id("no_jumping"));
                    }

                    PIG_FLIGHT_END_TICKS.put(caster.getUUID(),
                            (long) serverLevel.getServer().getTickCount() + 30L * 20L);

                    return true;
                }
            ).cooldownSeconds(200).showOnHud(true).build(),
            RoleSkill.skill(
                PathsRoleMod.id("pig_charge"),
                "skill.pathsrole.pig.charge",
                context -> {
                    ServerPlayer caster = context.player();
                    if (caster == null) return false;
                    if (caster.isRemoved()) return false;
                    if (caster.level() == null || caster.level().isClientSide()) return false;
                    if (!PlayerParticipation.isActive(caster))
                        return false;
                    ServerLevel serverLevel = caster.serverLevel();
                    if (serverLevel == null || !serverLevel.getServer().isRunning())
                        return false;
                    PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(caster);
                    if (comp == null)
                        return false;
                    if (comp.isSleeping()) {
                        caster.displayClientMessage(
                                Component.translatable("message.pathsrole.pig.sleep_locked"), true);
                        return false;
                    }
                    return comp.useChargeSkill();
                }
            ).cooldownSeconds(42).showOnHud(true).build(),
            RoleSkill.skill(
                PathsRoleMod.id("pig_sleep"),
                "skill.pathsrole.pig.sleep",
                context -> {
                    ServerPlayer caster = context.player();
                    if (caster == null) return false;
                    if (caster.isRemoved()) return false;
                    if (caster.level() == null || caster.level().isClientSide()) return false;
                    if (!PlayerParticipation.isActive(caster)) return false;
                    ServerLevel serverLevel = caster.serverLevel();
                    if (serverLevel == null || !serverLevel.getServer().isRunning()) return false;
                    SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(caster.level());
                    if (gameWorld == null || !gameWorld.isSkillAvailable) return false;
                    return org.agmas.pathsrole.game.roles.paths.abundance.pig.PigEvents.useSleepSkill(caster);
                }
            ).cooldownSeconds(60).showOnHud(true).build()
        });
        // 团子的五个技能全部挂在 primary_g：
        // 上游统一技能键（默认）—— Y = nextAbilityBind 切换当前选中的技能，G = abilityBind 启用当前技能。
        // 顺序与 dango.json 一致：变成盾 → 变成刀 → 变成开锁器 → 变硬 → 膨胀（Y 键循环）。
        RoleSkill.register(ModRoles.DANGO, new RoleSkill.Definition[]{
                // 技能1：变成盾 —— 进入 10 秒待拿起窗口（同阵营右键拿起后变成盾牌）
                RoleSkill.skill(
                        ModRoles.DANGO_BECOME_SHIELD_SKILL_ID,
                        "skill.pathsrole.dango.become_shield",
                        context -> {
                            ServerPlayer caster = context.player();
                            if (caster == null || caster.isRemoved()) return false;
                            if (caster.level() == null || caster.level().isClientSide()) return false;
                            if (!PlayerParticipation.isActive(caster)) return false;
                            DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(caster);
                            if (comp == null) return false;
                            // 团子正被玩家手持（HELD）时：持有者也可以按 Y 选形态 + G 切换刀/盾/开锁器，冷却 10 秒（三形态共享）
                            if (comp.getPhase() == DangoPlayerComponent.PHASE_HELD) {
                                if (comp.switchFormWhileHeld(caster, DangoPlayerComponent.FORM_SHIELD)) {
                                    dangoMessage(caster, "skill.pathsrole.dango.held_switch.shield");
                                    return true;
                                }
                                dangoHeldSwitchFailure(caster, comp, DangoPlayerComponent.FORM_SHIELD);
                                return false;
                            }
                            if (comp.enterReady(DangoPlayerComponent.FORM_SHIELD)) {
                                dangoMessage(caster, "skill.pathsrole.dango.ready.shield");
                                return true;
                            }
                            dangoReadyFailure(caster, comp, DangoPlayerComponent.FORM_SHIELD);
                            return false;
                        }
                ).cooldownSeconds(0).showOnHud(true).build(),

                // 技能2：变成刀 —— 进入 10 秒待拿起窗口（同阵营右键拿起后变成刀）
                RoleSkill.skill(
                        ModRoles.DANGO_BECOME_KNIFE_SKILL_ID,
                        "skill.pathsrole.dango.become_knife",
                        context -> {
                            ServerPlayer caster = context.player();
                            if (caster == null || caster.isRemoved()) return false;
                            if (caster.level() == null || caster.level().isClientSide()) return false;
                            if (!PlayerParticipation.isActive(caster)) return false;
                            DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(caster);
                            if (comp == null) return false;
                            if (comp.getPhase() == DangoPlayerComponent.PHASE_HELD) {
                                if (comp.switchFormWhileHeld(caster, DangoPlayerComponent.FORM_KNIFE)) {
                                    dangoMessage(caster, "skill.pathsrole.dango.held_switch.knife");
                                    return true;
                                }
                                dangoHeldSwitchFailure(caster, comp, DangoPlayerComponent.FORM_KNIFE);
                                return false;
                            }
                            if (comp.enterReady(DangoPlayerComponent.FORM_KNIFE)) {
                                dangoMessage(caster, "skill.pathsrole.dango.ready.knife");
                                return true;
                            }
                            dangoReadyFailure(caster, comp, DangoPlayerComponent.FORM_KNIFE);
                            return false;
                        }
                ).cooldownSeconds(0).showOnHud(true).build(),

                // 技能3：变成开锁器 —— 进入 10 秒待拿起窗口（同阵营右键拿起后变成开锁器，潜行右键小门/可锁按钮封锁）
                RoleSkill.skill(
                        ModRoles.DANGO_BECOME_LOCKPICK_SKILL_ID,
                        "skill.pathsrole.dango.become_lockpick",
                        context -> {
                            ServerPlayer caster = context.player();
                            if (caster == null || caster.isRemoved()) return false;
                            if (caster.level() == null || caster.level().isClientSide()) return false;
                            if (!PlayerParticipation.isActive(caster)) return false;
                            DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(caster);
                            if (comp == null) return false;
                            if (comp.getPhase() == DangoPlayerComponent.PHASE_HELD) {
                                if (comp.switchFormWhileHeld(caster, DangoPlayerComponent.FORM_LOCKPICK)) {
                                    dangoMessage(caster, "skill.pathsrole.dango.held_switch.lockpick");
                                    return true;
                                }
                                dangoHeldSwitchFailure(caster, comp, DangoPlayerComponent.FORM_LOCKPICK);
                                return false;
                            }
                            if (comp.enterReady(DangoPlayerComponent.FORM_LOCKPICK)) {
                                dangoMessage(caster, "skill.pathsrole.dango.ready.lockpick");
                                return true;
                            }
                            dangoReadyFailure(caster, comp, DangoPlayerComponent.FORM_LOCKPICK);
                            return false;
                        }
                ).cooldownSeconds(0).showOnHud(true).build(),

                // 技能4：变硬（不需要追随/待拿起，普通团子状态直接可用；5 秒内无法移动 + 无敌，冷却 200 秒；
                // 注意：冷却同时声明在 dango.json(cooldown_ticks=4000) / 这里 cooldownSeconds(200) /
                // DangoPlayerComponent.HARDEN_COOLDOWN_TICKS(200*20)，数据包存在时以 JSON 为生效值，改一处必须三处同步）
                // 常态 0.5 格会放大 2 倍 → 1 格；若已开膨胀则 1 格 → 2 格）
                RoleSkill.skill(
                        ModRoles.DANGO_HARDEN_SKILL_ID,
                        "skill.pathsrole.dango.harden",
                        context -> {
                            ServerPlayer caster = context.player();
                            if (caster == null || caster.isRemoved()) return false;
                            if (caster.level() == null || caster.level().isClientSide()) return false;
                            if (!PlayerParticipation.isActive(caster)) return false;
                            DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(caster);
                            if (comp == null) return false;
                            if (comp.enterHardened()) {
                                dangoMessage(caster, "skill.pathsrole.dango.harden.cast");
                                return true;
                            }
                            dangoMessage(caster, "skill.pathsrole.dango.busy");
                            return false;
                        }
                ).cooldownSeconds(200).showOnHud(true).build(),

                // 技能5：膨胀（toggleable 开关切换：常态 0.5 格 ↔ 膨胀 1 格正方体；
                // 变硬期间同样可切换：1 格 ↔ 2 格，且变硬状态保持不变）
                RoleSkill.skill(
                        ModRoles.DANGO_EXPAND_SKILL_ID,
                        "skill.pathsrole.dango.expand",
                        context -> {
                            ServerPlayer caster = context.player();
                            if (caster == null || caster.isRemoved()) return false;
                            if (caster.level() == null || caster.level().isClientSide()) return false;
                            if (!PlayerParticipation.isActive(caster)) return false;
                            DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(caster);
                            if (comp == null) return false;
                            if (comp.toggleExpand()) {
                                dangoMessage(caster, comp.isExpanded()
                                        ? "skill.pathsrole.dango.expand.on"
                                        : "skill.pathsrole.dango.expand.off");
                                return true;
                            }
                            dangoMessage(caster, "skill.pathsrole.dango.busy");
                            return false;
                        }
                ).cooldownSeconds(0).toggleable(true).showOnHud(true).build()
        });

        KIRA.addOccupationRoleOnce(JOSUKE);
    }

    /**
     * 启动期自检：团子有若干覆写方法在 role-api 编译桩里不存在（无法写 @Override），另探测一个编译期存在的关键方法作兜底。
     * 如果上游某天改名/删除，编译仍会通过但覆写会静默失效；这里用反射探测并显式告警，便于排查。
     */
    private static void verifyUpstreamOverrides() {
        String[] methods = {
                "isVisibleKillerTeammate", "winWithKiller", "winWithInnocent",
                "canIncreaseSurvivingKillers", "canEarnKillerCoinAwardsFromKills"
        };
        for (String name : methods) {
            try {
                SRERole.class.getMethod(name);
            } catch (NoSuchMethodException e) {
                PathsRoleMod.LOGGER.warn(
                        "Upstream SRERole#{} not found (role-api stub); Dango override cannot be verified at runtime", name);
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("Failed to verify SRERole#{} on startup", name, t);
            }
        }
    }

    /** 团子技能按键反馈（actionbar，只给自己看）。 */
    private static void dangoMessage(@org.jetbrains.annotations.Nullable ServerPlayer player, String key) {
        if (player == null || player.isRemoved()) return;
        player.displayClientMessage(Component.translatable(key), true);
    }

    /** 手持团子时切换形态失败原因（冷却中 / 已经是该形态 / 其他）。 */
    private static void dangoHeldSwitchFailure(ServerPlayer player, DangoPlayerComponent comp, int targetForm) {
        if (comp.getForm() == targetForm) {
            dangoMessage(player, "skill.pathsrole.dango.held_switch.same");
        } else if (comp.getForm() == DangoPlayerComponent.FORM_LOCKPICK && comp.isLockpickUsedOnce()) {
            dangoMessage(player, "skill.pathsrole.dango.held_switch.lockpick_used");
        } else if (comp.getHeldSwitchCooldownTicks() > 0) {
            dangoMessage(player, "skill.pathsrole.dango.held_switch.cooldown");
        } else {
            dangoMessage(player, "skill.pathsrole.dango.busy");
        }
    }

    /** 变成刀/变成盾/变成开锁器失败时给出原因，避免“按了 G 没反应以为键位坏了”。 */
    private static void dangoReadyFailure(ServerPlayer player, DangoPlayerComponent comp, int targetForm) {
        int phase = comp.getPhase();
        if (comp.isUndefinedFaction()) {
            dangoMessage(player, "skill.pathsrole.dango.need_touch");
        } else if (phase == DangoPlayerComponent.PHASE_READY && comp.getForm() == targetForm) {
            dangoMessage(player, "skill.pathsrole.dango.held_switch.same");
        } else if (phase == DangoPlayerComponent.PHASE_HARDENED) {
            dangoMessage(player, "skill.pathsrole.dango.ready.blocked_harden");
        } else {
            dangoMessage(player, "skill.pathsrole.dango.busy");
        }
    }
}
