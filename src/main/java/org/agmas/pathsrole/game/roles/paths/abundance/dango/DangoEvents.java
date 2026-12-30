package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import com.habitrain.core.api.role.v3.behavior.Decision;
import com.habitrain.core.api.role.v3.behavior.RoleCombatHooks;
import com.habitrain.core.api.role.v3.behavior.RoleHookContext;
import com.habitrain.core.api.role.v3.behavior.RoleHooks;
import com.habitrain.core.api.role.v3.behavior.RoleInteractionHooks;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.TargetSelectionFilter;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.contract.client.PlayerDimensionsAndRenderApi;
import io.wifi.starrailexpress.contract.combat.PlayerEliminationEvents;
import io.wifi.starrailexpress.contract.match.PlayerRuleEvents;
import io.wifi.starrailexpress.contract.role.RoleBehaviorEvents;
import io.wifi.starrailexpress.rules.CollisionRules;
import io.wifi.starrailexpress.event.AllowPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.AllowShootRevolverDrop;
import io.wifi.starrailexpress.event.CanCollideWith;
import io.wifi.starrailexpress.event.AfterShieldAllowPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.OnGameEnd;
import io.wifi.starrailexpress.event.OnGameStarted;
import io.wifi.starrailexpress.event.OnKillPlayerTriggered;
import io.wifi.starrailexpress.event.OnPlayerKilledPlayer;
import io.wifi.starrailexpress.event.OnPlayerKilledPlayerIdentifier;
import io.wifi.starrailexpress.event.OnTeammateKilledTeammate;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.util.TrueFalseResult;
import io.wifi.starrailexpress.index.TMMSounds;
import io.wifi.starrailexpress.util.ShopEntry;
import io.wifi.starrailexpress.util.WeaponRaycastUtils;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.agmas.harpymodloader.component.WorldModifierComponent;
import org.agmas.harpymodloader.events.GameInitializeEvent;
import org.agmas.harpymodloader.events.ModifierAssigned;
import org.agmas.harpymodloader.events.ModifierRemoved;
import org.agmas.harpymodloader.modifiers.HMLModifiers;
import org.agmas.harpymodloader.modifiers.SREModifier;
import org.agmas.harpymodloader.events.ResetPlayerEvent;
import org.agmas.noellesroles.init.ModEffects;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.init.ModItems;
import org.agmas.pathsrole.init.ModRoles;
import org.agmas.pathsrole.item.DangoLockpickItem;
import org.agmas.pathsrole.item.DangoShieldItem;
import org.agmas.pathsrole.network.DangoKeyPayload;
import org.jetbrains.annotations.Nullable;
import pro.fazeclan.river.stupid_express.constants.SEModifiers;
import software.bernie.geckolib.animatable.GeoItem;

import java.util.HashSet;
import java.util.UUID;

/**
 * 团子（丰饶）的全部事件与交互。
 *
 * 规则速览：
 *  - 特殊中立阵营（loose_end）+ 假心情：左上角心情图标随当前阵营同步（跟随平民阵营时为理智条）。
 *    开局阵营未定义：谁也拿不了、用不了、不算任何一方胜利；需要被任意玩家右键“摸”一次才定义成摸它的那方。
 *  - 定义后不能再被摸；中立角色抚摸只播动画、不触发认主；同阵营玩家才能在 READY（启用后 10s 窗口）右键拿起团子。
 *  - 团子被拿起后变成持有者背包里的一件自定义 GeckoLib 物品：
 *    刀 = pathsrole:dango_knife（玩家皮肤粒子渲染），盾 = pathsrole:dango_shield（玩家皮肤粒子渲染）；
 *    刀攻击一次（有效距离 2 格），或盾按上游保安盾规则「举盾（右键长按）+ 正面格挡一次」后，
 *    团子进入 200s 粒子态（真实体、可低空飞但离地不超过 2 格、无敌、不能穿墙）。
 *  - 抱起/放下/挣脱不受阵营限制（挣脱视为放下）；READY 窗口内拿起刀/盾仍限同阵营。
 *    每个抱起者累计抱起 2 次后，该抱起者个人进入 60 秒冷却；冷却不作用于团子，其他人仍可抱起。
 *  - 致命伤不会真的死：进入 100s 粒子散落的死亡/碎裂状态；期间仿上游脑震荡：禁开麦、禁死亡频道、
 *    听不到存活玩家声音、不可被枪瞄准/刀击；100s 内接上游 IS_RESTING 严格判定为非存活（杀手可获胜），
 *    醒来“焕然一新”：阵营回未定义。被拉下车 / 跳车出界（上游 FELL_OUT_OF_TRAIN）同样转入该状态并拉回安全位置，不再卡成旁观。
 */
public final class DangoEvents implements RoleCombatHooks, RoleInteractionHooks {

    /** 上游保安盾（RiotShield）同款可被格挡的死亡原因。 */
    private static final java.util.Set<ResourceLocation> SHIELD_BLOCKABLE_REASONS = java.util.Set.of(
            GameConstants.DeathReasons.REVOLVER,
            GameConstants.DeathReasons.ARROW,
            GameConstants.DeathReasons.DERRINGER,
            GameConstants.DeathReasons.TRIDENT,
            GameConstants.DeathReasons.KNIFE,
            GameConstants.DeathReasons.BAT,
            ResourceLocation.fromNamespaceAndPath("trainmurdermystery", "bat"),
            GameConstants.DeathReasons.GRENADE);

    /** 团子之刃最大有效距离（格）：目标选择、距离校验、上游视线校验共用同一常量。 */
    public static final double DANGO_KNIFE_REACH = 2.0D;

    /** 全局 Fabric 事件监听只注册一次（Fabric Event.register 不去重，重复 commit 会导致 beforeKill 等重复执行）。 */
    private static final AtomicBoolean EVENTS_REGISTERED = new AtomicBoolean(false);

    /** 上游垃圾桶方块：直接销毁手持物品（不经过丢弃/脱离链路），不在 role-api 中，按类名判定。 */
    private static final String TRASH_CAN_BLOCK_CLASS =
            "org.agmas.noellesroles.content.block.scene.TrashCanBlock";

    private DangoEvents() {
    }

    @Nullable
    public static DangoPlayerComponent peek(@Nullable Player player) {
        if (player == null) return null;
        return PathsroleComponents.DANGO_PLAYER_KEY.peek(player);
    }

    /**
     * 该玩家当前是否仍是“进行中对局里的团子角色”（组件存在且未释放 + 对局运行中 + 当前角色为 dango）。
     * 所有服务端行为谓词/伤害拦截/击杀结算/按键处理都必须经过这个门控：
     * 团子被改成别的角色、对局结束或未开局时，旧组件残留状态不能继续锁背包、免伤或吞掉处死请求。
     */
    public static boolean isActiveDango(@Nullable Player player) {
        return DangoPredicates.isActiveDango(player);
    }

    /** 该玩家是否仍是团子角色（不要求对局运行；仅用于同一局内被结束前的清场路径）。 */
    public static boolean isDangoRole(@Nullable Player player) {
        return DangoPredicates.isDangoRole(player);
    }

    public static RoleHooks hooks() {
        return RoleHooks.builder().combat(new DangoEvents()).build();
    }

    // ============================================================
    // 事件注册（在 RoleProvider.onCommitted 里调用一次）
    // ============================================================

    public static void registerEvents() {
        if (!EVENTS_REGISTERED.compareAndSet(false, true)) return;
        PathsRoleMod.LOGGER.info("Registering Dango (团子) events...");

        // 体型：普通团子 0.5 格正方体；膨胀开启 → 1 格；变硬在当前体型上 ×2 → 1 格（膨胀 1 格 → 2 格）
        PlayerDimensionsAndRenderApi.DIMENSIONS.register(DangoEvents::dangoDimensions);

        // 行为规则（统一按“进行中对局 + 当前角色仍是团子”门控，避免残留组件继续锁背包/免疫近战/冻结输入）
        // 物理/移动锁定（上游 common 侧 PlayerEntityMixin，替代原 PlayerNoPhysicsMixin）：
        //  - KEEP_NO_PHYSICS：Player.tick 写入 noPhysics 后立刻按团子阶段置回 true（被拿/被抱/碎裂不产生实体碰撞）；
        //  - LOCK_TRAVEL：Player.travel 入口直接取消并清零速度/坠落距离（被拿/被抱/碎裂/变硬/被抚摸不受重力与输入移动），
        //    镜头转动不经过 travel，仍可自由旋转视角与切换人称。
        RoleBehaviorEvents.KEEP_NO_PHYSICS.register(player -> {
            DangoPlayerComponent c = peek(player);
            return c != null && !c.isReleased() && c.ignoresPhysics();
        });
        RoleBehaviorEvents.LOCK_TRAVEL.register(player -> {
            DangoPlayerComponent c = peek(player);
            return c != null && !c.isReleased() && c.locksTravel();
        });
        RoleBehaviorEvents.INPUT_FROZEN.register(player -> {
            if (!isActiveDango(player)) return false;
            DangoPlayerComponent c = peek(player);
            return c != null && !c.isReleased() && (c.getPhase() == DangoPlayerComponent.PHASE_HELD
                    || c.getPhase() == DangoPlayerComponent.PHASE_CARRIED
                    || c.getPhase() == DangoPlayerComponent.PHASE_CONCUSSION);
        });
        RoleBehaviorEvents.IMMUNE_TO_MELEE.register(player -> {
            if (!isActiveDango(player)) return false;
            DangoPlayerComponent c = peek(player);
            return c != null && !c.isReleased() && c.isDamageImmune();
        });
        // 只给抱着团子的主人挂 LOCK_INVENTORY：上游 5.1.0 的 LOCK_INVENTORY 会连 handleSetCarriedItem（数字键/滚轮切快捷栏）
        // 一起拦截并回滚，若给团子本人挂上会导致团子自己完全切不了快捷栏（旧 Mixin 只锁主人，不锁团子本人）。
        // 团子本人的容器点击/丢弃仍由 DangoInventoryRules.beforeClick / blockDrop 精确收口。
        RoleBehaviorEvents.LOCK_INVENTORY.register(DangoEvents::isCarryingDango);
        // 抱着团子的主人无法切换快捷栏/副手/打开容器界面（上游 LOCK_CONTAINER_AND_VEHICLE 会拦截快捷栏、副手交换、
        // 创造槽、中键拾取与容器点击，并在所有拒绝路径自动回发选中格/背包/容器同步包）
        RoleBehaviorEvents.LOCK_CONTAINER_AND_VEHICLE.register(DangoEvents::isCarryingDango);
        // 服务端入口直接拒绝主人打开任何容器菜单（与客户端 DangoClientController.blockScreen 配套）
        RoleBehaviorEvents.CAN_OPEN_CONTAINER.register((player, menu) -> !isCarryingDango(player));

        // 禁拾取（替代原 ItemEntityPickupMixin）：进行中的团子角色与抱着团子的主人都不能拾取掉落物
        PlayerRuleEvents.ALLOW_PICKUP.register((player, stack) -> {
            if (player == null) return true;
            if (player instanceof ServerPlayer sp) return !isActiveDango(sp) && !isCarryingDango(sp);
            return !isActiveDango(player);
        });

        // 抱着团子的主人不能使用物品/交互方块（上游 common 侧 PlayerRuleEvents，客户端发包前与服务端入口都拦）
        PlayerRuleEvents.ALLOW_USE_BLOCK.register((player, level, pos, hand) ->
                !isCarryingDangoCommon(player));
        PlayerRuleEvents.ALLOW_USE_ITEM.register((player, hand, stack) ->
                !isCarryingDangoCommon(player));

        // 被抱着的团子不与玩家/实体发生推挤碰撞（替代 EntityPushMixin）
        registerCarriedCollisionRules();

        // 上游判活接口：团子 100s 死亡/碎裂状态期间严格算“非存活（resting）”，杀手阵营可以正常获胜/结算
        PlayerEliminationEvents.IS_RESTING.register(DangoEvents::isResting);

        // 碎裂状态倒下期间禁言（学习上游碎裂状态：无法打开 T 聊天 / 无法发言）
        net.fabricmc.fabric.api.message.v1.ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            if (!isActiveDango(sender)) return true;
            DangoPlayerComponent c = peek(sender);
            return c == null || c.isReleased() || c.getPhase() != DangoPlayerComponent.PHASE_CONCUSSION;
        });

        // 上游处死请求入口（包括 forceDeath 强制处决/环境出界）：团子不被踢成旁观，转 100s 碎裂状态
        PlayerEliminationEvents.BEFORE_KILL.register(DangoEvents::beforeKill);

        // 被变成其他角色：释放团子状态、渲染与视角
        org.agmas.harpymodloader.events.ModdedRoleRemoved.EVENT.register((removedPlayer, oldRole) -> {
            try {
                if (oldRole == null || oldRole.identifier() == null
                        || !ModRoles.DANGO_ID.equals(oldRole.identifier())) return;
                if (removedPlayer instanceof ServerPlayer sp && !sp.isRemoved()) {
                    DangoPlayerComponent comp = peek(sp);
                    if (comp != null) comp.releaseDangoState(sp);
                }
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("[pathsrole] failed to release dango on role removal", t);
            }
        });

        // 伤害：变硬/被拿/被抱/倒地阶段免疫；粒子态不再免伤，遭任何攻击立刻散架进碎裂；普通阶段致命伤 → 碎裂状态
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(DangoEvents::allowDamage);

        // SRE 的死亡结算链兜底（与上游 habits 的碎裂状态同一挂点）
        AfterShieldAllowPlayerDeathWithKiller.EVENT.register(DangoEvents::afterShieldAllowDeathWithKiller);

        // 盾牌：必须和上游保安盾（RiotShield）一样举着（右键长按 isUsingItem）并在正面 60° 内格挡才有效
        AllowPlayerDeathWithKiller.EVENT.register(DangoEvents::allowGuardShieldBlock);

        // 盾牌必须举着格挡，不再给持有者被动护甲层（移除 OnShieldBroken 旧逻辑）

        // 持有者手持右键“丢弃”团子物品 → 团子脱落到地上
        UseItemCallback.EVENT.register(DangoEvents::onUseItem);

        // 持有着用刀：刀自身沿用上游 KnifeItem（右键举起蓄力捅人），左键攻击不额外拦截
        // 整局结束：上游此时还没结算（OnGameEnd → recordWinStats），只冻结当前阵营给结算用，不能清状态
        OnGameEnd.EVENT.register((level, game) -> freezeFactionsForSettlement(level));
        // 新一局初始化：上一局残留状态与结算快照全部清空
        GameInitializeEvent.EVENT.register((level, game, players) -> resetAll(level));
        // 结算后的玩家重置（以及开局重置）：这里才真正复位团子状态（含阵营）
        ResetPlayerEvent.EVENT.register(DangoEvents::resetPlayer);
        // 开局（角色/修饰符分配完之后、发初始物品之后）给团子挂上游“轻灵”修饰符（feather：不与其他玩家碰撞）
        OnGameStarted.EVENT.register(DangoEvents::grantDangoFeatherOnGameStart);

        // 团子不能拿平民专用词条：上游按 isInnocent() 判定 civilianOnly。未认主团子现在按特殊中立归类不会命中，
        // 但跟随平民阵营后 isInnocent() 为 true，仍可能被随机分到分裂人格/精力充沛/远征/内向等平民专属词条。
        // 服务器启动时把团子加入这些词条的不可应用名单，并监听兜底移除。
        excludeDangoFromCivilianOnlyModifiers();
        ServerLifecycleEvents.SERVER_STARTING.register(server -> excludeDangoFromCivilianOnlyModifiers());
        ModifierAssigned.EVENT.register(DangoEvents::stripCivilianOnlyModifierFromDango);

        // 玩家断线：立刻清理其团子状态 / 阵营主视图 / 抱持索引 / 按键限频记录，避免离线残留污染下一局
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler != null && handler.player != null) {
                onPlayerDisconnect(handler.player);
            }
        });

        registerConspiratorImmunity();
        registerInnocentHitExemption();
        registerDangoItemProtectionEvents();
        // 碎裂倒地状态仿上游脑震荡：禁开麦 / 禁死亡频道 / 禁听存活玩家 / 禁枪瞄准与刀击
        DangoDownedRules.register();
    }

    /**
     * 团子形态物品的跨载体防护（零 Mixin，全部复用 Fabric 事件 + 上游钩子）：
     *  - UseEntityCallback：手持团子物品右键物品展示框/盔甲架等会把手中物品“收进去”的世界对象直接拒绝；
     *  - UseBlockCallback：手持团子物品右键上游餐盘（创造模式会把主手物品收进餐盘）直接拒绝；
     *  - ServerEntityEvents.ENTITY_LOAD + 每 5 tick 巡检：清理信鸽附件与地面掉落物里夹带的团子物品；
     *  - DangoItems.sweepServer：每个 tick 统一扫描玩家背包/菜单/光标/末影箱/嵌套收纳袋与贪婪袋账本/
     *    信封附件/快递盒组件，非法或复制的团子物品直接清除，合法持有者被藏进载体的那份补回背包；
     *  - 收纳袋/贪婪袋插入拦截走 DangoInventoryRules.handleBundle（上游 BundleItemMixin 钩子），
     *    同时三个团子形态物品均覆写 canFitInsideContainerItems()=false 从原版层阻止装入。
     */
    private static void registerDangoItemProtectionEvents() {
        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (player == null || world == null || hand == null || entity == null) return InteractionResult.PASS;
            if (!(entity instanceof ItemFrame) && !(entity instanceof ArmorStand)) return InteractionResult.PASS;
            ItemStack held = player.getItemInHand(hand);
            if (!DangoItems.isDangoStack(held) && !DangoItems.containsDangoDeep(held)) return InteractionResult.PASS;
            // 客户端同样返回 FAIL，避免本地先预测把物品放进展示框/盔甲架再被服务端回滚
            if (!world.isClientSide() && player instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.translatable("message.pathsrole.dango.storage_blocked"), true);
            }
            return InteractionResult.FAIL;
        });
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (player == null || world == null || hand == null || hitResult == null) return InteractionResult.PASS;
            ItemStack held = player.getItemInHand(hand);
            if (!DangoItems.isDangoStack(held) && !DangoItems.containsDangoDeep(held)) return InteractionResult.PASS;
            BlockState state = world.getBlockState(hitResult.getBlockPos());
            // 上游餐盘（含食物/饮料托盘）会收走主手物品；垃圾桶会直接销毁可销毁物品
            // （团子形态物品被销毁不会触发脱离/清理链路，必须提前拦截）
            boolean takesHeldItem = state.getBlock() instanceof io.wifi.starrailexpress.content.block.PlatterBlock
                    || isClassName(state.getBlock().getClass(), TRASH_CAN_BLOCK_CLASS);
            if (!takesHeldItem) return InteractionResult.PASS;
            if (!world.isClientSide() && player instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.translatable("message.pathsrole.dango.storage_blocked"), true);
            }
            return InteractionResult.FAIL;
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity == null || world == null) return;
            try {
                DangoItems.sanitizeWorldEntity(entity, world.getServer());
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("[pathsrole] dango entity load sanitize failed", t);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                DangoItems.sweepServer(server);
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("[pathsrole] dango server sweep failed", t);
            }
        });
    }

    /** 上游未导出类的按类名判定（沿父类链，兼容子类；class 为 null 时安全返回 false）。 */
    private static boolean isClassName(@Nullable Class<?> cls, @Nullable String className) {
        if (cls == null || className == null) return false;
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            if (className.equals(c.getName())) return true;
        }
        return false;
    }

    /**
     * 刀/盾形态与抱着/手持阶段的团子不参与实体碰撞推动（替代 EntityPushMixin）：
     *  - CollisionRules.cantCollide：玩家与团子之间也不产生碰撞；
     *  - CollisionRules.notPushable：isPushable() 返回 false，别的实体不会推动团子；
     *  - CollisionRules.noPush：push(Entity) 在自身或对方为团子时双向取消，团子不挤压持有者或路人；
     *  - CollisionRules.cantPushableBy：把团子从持有者 pushEntities 候选里直接过滤掉，避免团子与持有者/
     *    其他玩家重叠站位时互相挤开、卡脚（READY 待拿起、CARRIED 被抱、HELD 被手持都登记，恢复普通形态自动失效）。
     *
     * 另外两条必须配套注册（否则上面的 CollisionRules 全被绕过）：
     *  - CanCollideWith.ENTITY（先于 CanCollideWith.PLAYER 求值）：上游 EntityMixin#canCollideWith 会先问
     *    CanCollideWith.PLAYER，默认开启的 PlayerMountainHandler 会对「垂直方向未双向重叠」的玩家对直接
     *    pushApart（Entity.push(double,double,double) 绕开 noPhysics 与所有 CollisionRules，且团子 0.05 格
     *    贴地小碰撞箱必然命中这个分支）——团子与持有人同坐标时就会被它每 tick 推来推去。这里像上游
     *    CarryEntityRuntime 一样在 ENTITY 这一层直接返回 FALSE：既不碰撞，也不触发 PlayerMountainHandler。
     *  - PlayerRuleEvents.SILENT_STEPS：团子变成刀/盾/开锁器后外观是道具（不再是会走路的团子），READY 待拿起
     *    期间仍可被玩家操控移动，脚步声由 Entity#playStepSound 经 SILENT_STEPS 静音。
     */
    private static void registerCarriedCollisionRules() {
        CollisionRules.cantCollide.add(CollisionRules.cacheable((Player player) -> isNonSolidDangoEntity(player)));
        CollisionRules.cantPushableBy.add(CollisionRules.cacheable((Entity entity) -> isNonSolidDangoEntity(entity)));
        CollisionRules.notPushable.add(CollisionRules.cacheable((Entity entity) -> isNonSolidDangoEntity(entity)));
        CollisionRules.noPush.add(CollisionRules.cacheable((Entity entity) -> isNonSolidDangoEntity(entity)));
        CanCollideWith.ENTITY.register((self, other) ->
                isNonSolidDangoEntity(self) || isNonSolidDangoEntity(other)
                        ? TrueFalseResult.FALSE : TrueFalseResult.PASS);
        PlayerRuleEvents.SILENT_STEPS.register(DangoEvents::isNonSolidDangoEntity);
    }

    /** 断线清理：不依赖对局仍在运行，直接复位组件状态并移除全局索引/阵营记录。 */
    private static void onPlayerDisconnect(@Nullable ServerPlayer sp) {
        if (sp == null) return;
        try {
            DangoPlayerComponent comp = peek(sp);
            if (comp != null) {
                // 已释放（死亡旁观/换角色）的组件不要再 forceReset：那会把 released 翻回 false，
                // 让 isDangoAppearance 把非团子玩家误判成团子外观。releaseDangoState 已做过完整清理。
                if (!comp.isReleased()) comp.forceResetForRound();
                comp.clearSettlementFaction();
            }
            DangoItems.clearAllDangoItems(sp);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] failed to reset dango state on disconnect for {}", sp.getUUID(), t);
        } finally {
            ModRoles.clearActiveDangoState(sp.getUUID());
            DangoPlayerComponent.clearHolderIndexesFor(sp.getUUID());
            DangoKeyPayload.clearPlayerRate(sp.getUUID());
            DangoDownedRules.clear(sp.getUUID());
        }
    }

    /** 无法被阴谋家猜测。 */
    private static void registerConspiratorImmunity() {
        TargetSelectionFilter.registerProtectedRolePredicate(roleId -> ModRoles.DANGO_ID.equals(roleId));
        final ResourceLocation conspiratorId = ResourceLocation.fromNamespaceAndPath("noellesroles", "conspirator");
        TargetSelectionFilter.registerServerTargetBlocker((caster, targetUuid) -> {
            if (caster == null || targetUuid == null || caster.level() == null) return false;
            SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(caster.level());
            if (gameWorld == null) return false;
            SRERole casterRole = gameWorld.getRole(caster);
            if (casterRole == null || casterRole.identifier() == null
                    || !conspiratorId.equals(casterRole.identifier())) return false;
            Player target = caster.level().getPlayerByUUID(targetUuid);
            return target != null && gameWorld.isRole(target, ModRoles.DANGO);
        });
    }

    // ============================================================
    // 无辜者阵营命中「无阵营 / 平民阵营」团子：只豁免，不施加任何惩罚
    // ============================================================

    /**
     * 上游 GunShootPayload 命中玩家时会调用 AllowShootRevolverDrop.EVENT（默认会对“命中无辜者”的
     * 非创造持枪者掉枪 + 清空理智 + setThrower 永久禁止投掷者拾取）。团子规则：
     * 只有“无辜者阵营持枪命中未释放的无阵营或跟随平民阵营团子”时返回 FALSE 抑制上游默认掉枪，
     * 且不再有任何替代惩罚（不掉枪、不清空理智、不加拾取锁定）；其余目标与情况一律 PASS，
     * 不干扰上游默认的 shouldDropRevolver 判定、其它模组的掉枪规则与非团子角色。
     */
    private static void registerInnocentHitExemption() {
        AllowShootRevolverDrop.EVENT.register(DangoEvents::dangoInnocentGunDrop);
    }

    private static TrueFalseResult dangoInnocentGunDrop(@Nullable Player shooter, @Nullable Player target) {
        if (shooter == null || target == null) return TrueFalseResult.PASS;
        try {
            if (!(shooter instanceof ServerPlayer gunner) || !(target instanceof ServerPlayer dangoPlayer)) {
                return TrueFalseResult.PASS;
            }
            if (!DangoInnocentExemption.shouldSuppressUpstreamGunDrop(gunner, dangoPlayer)) return TrueFalseResult.PASS;
            // 命中团子不施加任何惩罚：只抑制上游默认掉枪，后续也不再调度掉枪/清理智
            return TrueFalseResult.FALSE;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango innocent hit exemption check failed shooter={} target={}",
                    shooter.getUUID(), target.getUUID(), t);
            return TrueFalseResult.PASS;
        }
    }

    // ============================================================
    // 体型
    // ============================================================

    private static EntityDimensions dangoDimensions(@Nullable Player player, Pose pose, EntityDimensions current) {
        if (player == null) return current;
        try {
            return dangoDimensionsInternal(player, current);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dangoDimensions failed for {}", player.getUUID(), t);
            return current;
        }
    }

    private static EntityDimensions dangoDimensionsInternal(Player player, EntityDimensions current) {
        DangoPlayerComponent comp = peek(player);
        if (comp == null || comp.isReleased()) return current;
        int phase = comp.getPhase();
        if (phase == DangoPlayerComponent.PHASE_HELD || phase == DangoPlayerComponent.PHASE_CARRIED
                || phase == DangoPlayerComponent.PHASE_CONCUSSION) {
            // 被拿着 / 被抱着 / 碎裂状态倒下：极小碰撞箱（无物理体积，不挤压任何人、不挡路；视线高度保持原样）
            return EntityDimensions.scalable(0.05F, 0.05F).withEyeHeight(0.25F);
        }
        float side = comp.getBodySide();
        return EntityDimensions.scalable(side, side).withEyeHeight(side * 0.5F);
    }

    // ============================================================
    // 右键团子：摸（定阵营）/ 同阵营拿起
    // ============================================================

    public static InteractionResult useEntity(@Nullable ServerPlayer actor, @Nullable Entity target, @Nullable InteractionHand hand) {
        if (actor == null || target == null || hand == null) return InteractionResult.PASS;
        if (actor.isRemoved() || actor.level() == null || actor.level().isClientSide()) return InteractionResult.PASS;
        // 服务端防护：旁观者不能抚摸/抱起/拿起团子（避免旁观者伪造交互包干扰团子）
        if (actor.isSpectator()) return InteractionResult.PASS;
        try {
            return useEntityInternal(actor, target, hand);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango useEntity failed actor={} target={}",
                    actor.getUUID(), target.getUUID(), t);
            return InteractionResult.PASS;
        }
    }

    private static InteractionResult useEntityInternal(ServerPlayer actor, Entity target, InteractionHand hand) {
        if (!(target instanceof ServerPlayer dangoPlayer) || actor == dangoPlayer || dangoPlayer.isRemoved()) return InteractionResult.PASS;
        if (dangoPlayer.level() == null || dangoPlayer.level().isClientSide()) return InteractionResult.PASS;
        DangoPlayerComponent comp = peek(dangoPlayer);
        if (comp == null || comp.isReleased()) return InteractionResult.PASS;
        if (!isActiveDango(dangoPlayer)) return InteractionResult.PASS;

        // 0) 正被主人抱着：右键不再放下（放下统一改为按 Q 键，由客户端 DangoClientController（ClientRoleController 按键拦截）发送 DangoKeyPayload 触发）
        if (comp.getPhase() == DangoPlayerComponent.PHASE_CARRIED) {
            return InteractionResult.PASS;
        }
        // 1) 正在被抚摸（3 秒）：期间不能再次摸，也不能被抱起/拿起
        if (comp.isPetting()) {
            return InteractionResult.SUCCESS;
        }
        // 2) 还没人摸过：必须蹲下右键开始抚摸，持续 3 秒（60 tick）完成才认主归属
        if (comp.canBeTouched()) {
            if (!actor.isShiftKeyDown()) {
                if (actor.connection != null) {
                    actor.displayClientMessage(Component.translatable("message.pathsrole.dango.need_crouch"), true);
                }
                return InteractionResult.SUCCESS;
            }
            // 其他中立角色抚摸：只播抚摸动画，不进入认主机制（不计时/不定身/不改阵营）
            if (isNeutralRole(actor)) {
                comp.playPettingAnimationOnly(actor);
                return InteractionResult.SUCCESS;
            }
            if (comp.startPetting(actor)) {
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }
        // 3) 蹲下 + 右键：把普通团子抱在手上（不限阵营；主人按 Q 放下，团子玩家左键/空格挣脱视为放下）
        //    抱起 2 次后该抱起者个人进入 60 秒冷却；冷却只卡抱起者本人，其他人仍可抱起团子。
        if (actor.isShiftKeyDown()) {
            long cooldownSeconds = DangoCarryCooldowns.remainingSeconds(actor.getUUID());
            if (cooldownSeconds > 0L && comp.getPhase() == DangoPlayerComponent.PHASE_NORMAL) {
                if (actor.connection != null) {
                    actor.displayClientMessage(Component.translatable("message.pathsrole.dango.carry_cooldown",
                            String.valueOf(cooldownSeconds)), true);
                }
                return InteractionResult.SUCCESS;
            }
            if (comp.startCarried(actor)) {
                return InteractionResult.SUCCESS;
            }
        }
        // 4) READY 窗口内，只有团子当前跟随阵营的玩家右键 → 拿起变成刀/盾
        if (comp.getPhase() == DangoPlayerComponent.PHASE_READY && comp.canPickUpAsFactionMember(actor)) {
            return comp.pickUpBy(actor) ? InteractionResult.SUCCESS : InteractionResult.PASS;
        }
        return InteractionResult.PASS;
    }

    /**
     * 服务端判定抚摸者是否属于「其他中立角色」：
     * 与 setFactionFromToucher 里归入 FACTION_NEUTRAL 的口径对齐（isNeutrals / isVigilanteTeam），
     * 并额外覆盖杀手中立（isNeutralForKiller）与平民中立（isNeutralForInnocent）。
     * 必须用服务端角色表，不能用客户端按观察者裁剪过的角色视图。
     */
    private static boolean isNeutralRole(@Nullable ServerPlayer petter) {
        if (petter == null || petter.isRemoved() || petter.isSpectator()
                || petter.level() == null || petter.level().isClientSide()) return false;
        SREGameWorldComponent game = SREGameWorldComponent.KEY.getNullable(petter.level());
        SRERole role = game == null ? null : game.getRole(petter);
        if (role == null) return false;
        return role.isNeutrals() || role.isVigilanteTeam()
                || role.isNeutralForKiller() || role.isNeutralForInnocent();
    }

    // ============================================================
    // 死亡 / 伤害
    // ============================================================

    /** 上游 PlayerEliminationEvents.IS_RESTING：100s 死亡/碎裂状态期间团子严格算非存活。 */
    private static boolean isResting(@Nullable Player player) {
        if (player == null) return false;
        DangoPlayerComponent comp = peek(player);
        return comp != null && !comp.isReleased() && comp.getPhase() == DangoPlayerComponent.PHASE_CONCUSSION;
    }

    /**
     * 上游 PlayerEliminationEvents.BEFORE_KILL：所有处死请求（含 forceDeath 强制处死）先到这里。
     *  - 被拉下车 / 跳车出界（FELL_OUT_OF_TRAIN）：团子唯一会进入“真正死亡”判定的上游途径，
     *    无论当前什么阶段都转为 100s 碎裂状态（之后上游 IS_RESTING 接管，不会再被 forceKill 成旁观）。
     *  - 其它处死请求：普通/READY/粒子态转为 100s 碎裂状态；变硬/被拿/被抱阶段免疫直接拦下。
     */
    @Nullable
    private static PlayerEliminationEvents.Kill beforeKill(@Nullable PlayerEliminationEvents.Kill attempt) {
        if (attempt == null) return null;
        try {
            return beforeKillInternal(attempt);
        } catch (Throwable t) {
            Player v = attempt.victim();
            PathsRoleMod.LOGGER.warn("[pathsrole] dango beforeKill failed victim={} reason={}; passing kill through",
                    v != null ? v.getUUID() : null, attempt.reason(), t);
            return attempt;
        }
    }

    @Nullable
    private static PlayerEliminationEvents.Kill beforeKillInternal(PlayerEliminationEvents.Kill attempt) {
        Player victim = attempt.victim();
        if (!(victim instanceof ServerPlayer sp) || sp.isRemoved() || sp.level() == null || sp.level().isClientSide()) return attempt;
        DangoPlayerComponent comp = peek(sp);
        if (comp == null || comp.isReleased()) return attempt;
        // 服务端防护：只拦截进行中对局里当前角色仍是团子的玩家；对局结束/角色被替换后不再吞掉处死请求
        if (!isActiveDango(sp)) return attempt;
        if (comp.getPhase() == DangoPlayerComponent.PHASE_CONCUSSION) {
            // 已经处于 100s 碎裂状态：重复的处死请求直接忽略并留日志，便于排查重复击杀/强制处决
            PathsRoleMod.LOGGER.debug("Ignored duplicate kill request for downed dango {} (reason={}, forced={})",
                    sp.getUUID(), attempt.reason(), attempt.forced());
            return null;
        }

        boolean fellOutOfTrain = GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.equals(attempt.reason());
        if (fellOutOfTrain) {
            // 被拉下车/跳车出界：任何阶段都转为碎裂状态，并按统一生命周期补发击杀结算
            DangoLifecycle.down(sp,
                    attempt.killer() instanceof ServerPlayer killer && killer != sp ? killer : null,
                    attempt.reason());
            return null;
        }
        int phase = comp.getPhase();
        if (phase == DangoPlayerComponent.PHASE_NORMAL || phase == DangoPlayerComponent.PHASE_READY
                || phase == DangoPlayerComponent.PHASE_PARTICLE) {
            // BEFORE_KILL 被本模组拦截后上游 GameMode.killPlayer 不会执行，杀手会拿不到击杀金币/角色击杀奖励/加时；
            // 统一生命周期负责幂等转移 + 按上游 killPlayer 顺序补发一次结算。
            // 粒子态不再免疫伤害：捅刀/投掷刀/球棒等任何处死请求（含强制处决）同样直接散架进入碎裂。
            DangoLifecycle.down(sp,
                    attempt.killer() instanceof ServerPlayer killer && killer != sp ? killer : null,
                    attempt.reason());
        } else {
            // 被拿起 / 变硬 / 被抱着：角色机制免疫直接处死，但不再静默吞掉请求：
            // 记录日志并按上游“未死亡”口径回报回放/击杀缓存，便于排查强制处决来源。
            PathsRoleMod.LOGGER.info("Blocked kill request on phase-{} dango {} (reason={}, killer={}, forced={})",
                    phase, sp.getUUID(), attempt.reason(), attempt.killer() != null ? attempt.killer().getUUID() : null,
                    attempt.forced());
            DangoKillSettlement.recordPlayerNotKilledSafely(attempt.killer(), sp, attempt.reason());
            DangoUpstream.invokeUpstreamStatic(GameUtils.class, "recordPlayerKill", attempt.killer(), sp, attempt.reason(), false);
        }
        return null;
    }

    private static boolean allowDamage(net.minecraft.world.entity.LivingEntity entity, DamageSource source, float amount) {
        try {
            return allowDamageInternal(entity, source, amount);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango allowDamage failed entity={}; allowing damage",
                    entity != null ? entity.getUUID() : null, t);
            return true;
        }
    }

    private static boolean allowDamageInternal(net.minecraft.world.entity.LivingEntity entity, DamageSource source, float amount) {
        if (!(entity instanceof ServerPlayer sp) || source == null) return true;
        if (sp.isRemoved() || sp.level() == null || sp.level().isClientSide()) return true;
        if (sp.isSpectator() || sp.isDeadOrDying()) return true;
        // 服务端防护：对局未运行 / 当前角色已不是团子时，残留组件不得继续拦伤
        if (!isActiveDango(sp)) return true;
        DangoPlayerComponent comp = peek(sp);
        if (comp == null || comp.isReleased()) return true;
        // 变硬 / 被拿 / 被抱 / 碎裂阶段免疫一切伤害（包含卡墙窒息与挤压）；粒子态不再免伤。
        // 普通/READY 阶段不再永久免疫 IN_WALL/CRAMMING，避免团子卡进方块后永远不受伤；
        // 一旦伤害足以致死会走下方致命伤分支进入碎裂并拉回安全点，不会卡死。
        if (comp.isDamageImmune()) return false;
        ServerPlayer killer = source.getEntity() instanceof ServerPlayer k && k != sp ? k : null;
        final ResourceLocation deathReason = DangoUpstream.deathReasonFromDamage(source);
        // 粒子态不再免疫伤害：遭到任何攻击（玩家近战/弹射物/投掷物/爆炸等有攻击方的伤害）立刻散架进入碎裂状态，
        // 不看伤害数值；坠落/燃烧/窒息等无攻击方的环境伤害按普通伤害结算，致命才碎裂。
        if (comp.getPhase() == DangoPlayerComponent.PHASE_PARTICLE && isAttackDamage(source)) {
            scheduleDelayedDown(sp, killer, deathReason);
            return false;
        }
        if (amount >= sp.getHealth()) {
            // 致命伤路径（hurt() 致死）不走 BEFORE_KILL / GameMode.killPlayer：这里同样要给击杀者补发击杀结算。
            // 不在伤害回调栈内直接执行完整结算（避免在事件回调里再触发击杀事件导致重入/异常打断伤害流程），
            // 统一延迟到服务端主线程下一 tick 执行，并用 try/catch 兜底。
            scheduleDelayedDown(sp, killer, deathReason);
            return false;
        }
        return true;
    }

    /** 伤害是否来自攻击方（玩家/生物攻击、弹射物、投掷物、爆炸等）；坠落/燃烧/窒息等环境伤害不算。 */
    private static boolean isAttackDamage(@Nullable DamageSource source) {
        return source != null && (source.getEntity() != null || source.getDirectEntity() != null);
    }

    /** 把进入碎裂状态延迟到服务端主线程下一 tick 执行，避免在伤害回调栈内重入击杀事件。 */
    private static void scheduleDelayedDown(ServerPlayer sp, @Nullable ServerPlayer killer,
                                            @Nullable ResourceLocation deathReason) {
        var server = sp.getServer();
        if (server == null) return;
        try {
            server.execute(() -> {
                try {
                    if (sp.isRemoved() || sp.level() == null || sp.isSpectator() || sp.isDeadOrDying()) return;
                    // 统一生命周期：幂等进入碎裂状态 + 仅在真实转移时补发击杀结算（重复伤害不会重复发奖）
                    DangoLifecycle.down(sp, killer, deathReason);
                } catch (Throwable t) {
                    PathsRoleMod.LOGGER.warn("[pathsrole] dango delayed downing task failed for {}", sp.getUUID(), t);
                }
            });
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] failed to schedule dango downing task for {}", sp.getUUID(), t);
        }
    }

    private static boolean afterShieldAllowDeathWithKiller(Player victim, Player killer, ResourceLocation deathReason) {
        try {
            return afterShieldAllowDeathWithKillerInternal(victim, killer, deathReason);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango afterShieldAllowDeath failed victim={}; allowing death",
                    victim != null ? victim.getUUID() : null, t);
            return true;
        }
    }

    private static boolean afterShieldAllowDeathWithKillerInternal(Player victim, Player killer, ResourceLocation deathReason) {
        if (victim == null) return true;
        if (!(victim instanceof ServerPlayer sp)) return true;
        if (sp.isRemoved() || sp.level() == null || sp.level().isClientSide()) return true;
        if (sp.isSpectator() || sp.isDeadOrDying()) return true; // 已经真的死了：放行，别把人卡在假死/旁观里
        if (!isActiveDango(sp)) return true;
        DangoPlayerComponent comp = peek(sp);
        if (comp == null || comp.isReleased()) return true;
        int phase = comp.getPhase();
        if (phase == DangoPlayerComponent.PHASE_NORMAL || phase == DangoPlayerComponent.PHASE_READY
                || phase == DangoPlayerComponent.PHASE_PARTICLE) {
            DangoLifecycle.down(sp, killer instanceof ServerPlayer ks && ks != sp ? ks : null, deathReason);
        }
        return false;
    }

    @Override
    public Decision allowDeath(ServerPlayer player, ResourceLocation deathReason, RoleHookContext ctx) {
        return handleLethal(player, null, deathReason);
    }

    @Override
    public Decision allowDeathByKiller(ServerPlayer victim, @Nullable ServerPlayer killer, ResourceLocation deathReason, RoleHookContext ctx) {
        // 不再丢弃 killer：角色钩子路径同样走统一生命周期，杀手能拿到补发结算
        return handleLethal(victim, killer, deathReason);
    }

    private static Decision handleLethal(@Nullable ServerPlayer victim, @Nullable ServerPlayer killer,
                                         @Nullable ResourceLocation deathReason) {
        if (victim == null) return Decision.PASS;
        try {
            if (victim.isRemoved() || victim.isSpectator() || victim.isDeadOrDying()) return Decision.PASS;
            if (victim.level() == null || victim.level().isClientSide()) return Decision.PASS;
            if (!isActiveDango(victim)) return Decision.PASS;
            DangoPlayerComponent comp = peek(victim);
            if (comp == null || comp.isReleased()) return Decision.PASS;
            int phase = comp.getPhase();
            if (phase == DangoPlayerComponent.PHASE_NORMAL || phase == DangoPlayerComponent.PHASE_READY
                    || phase == DangoPlayerComponent.PHASE_PARTICLE) {
                DangoLifecycle.down(victim, killer, deathReason);
            }
            return Decision.DENY;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango handleLethal failed victim={}; passing",
                    victim.getUUID(), t);
            return Decision.PASS;
        }
    }


    // ============================================================
    // 持有者使用：保安盾式举盾格挡 / 上游小刀捅人 / 右键丢弃（潜行+右键）
    // ============================================================

    /** 团子刀/盾的持有者与目标都要兼容创造模式测试玩家（否则测试时刀找不到目标、盾举着也不格挡）。 */
    public static boolean isDangoCombatAlive(@Nullable Player player) {
        if (player == null || player.isRemoved() || player.level() == null || player.level().isClientSide()) return false;
        if (player.isSpectator() || player.isDeadOrDying() || !player.isAlive()) return false;
        if (GameUtils.isPlayerAliveAndSurvival(player)) return true;
        return player.isCreative() && !GameUtils.isPlayerSpectator(player);
    }

    /**
     * 对齐上游保安盾 RiotShieldHandler：
     * 持有者必须举着团子盾（isUsingItem，右键长按），攻击者在视线水平前方 60° 内，
     * 才消耗这面盾（一次性耐久 maxDamage=1，格挡一次即碎；团子进入 200s 粒子态）并取消这次致死；否则正常结算。
     * 注意：本回调的 victim 是“持有团子盾的玩家”（不是团子玩家本人）；团子玩家自身的处死请求由 allowDeath 拦截进碎裂状态。
     */
    private static boolean allowGuardShieldBlock(Player victim, @Nullable Player attacker, ResourceLocation deathReason) {
        if (victim == null || attacker == null) return true;
        try {
            return allowGuardShieldBlockInternal(victim, attacker, deathReason);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango shield block check failed victim={}; allowing death",
                    victim.getUUID(), t);
            return true;
        }
    }

    private static boolean allowGuardShieldBlockInternal(Player victim, Player attacker, ResourceLocation deathReason) {
        if (attacker.isRemoved() || attacker.isSpectator() || !isDangoCombatAlive(victim)) return true;
        if (deathReason == null || !SHIELD_BLOCKABLE_REASONS.contains(deathReason)) return true;
        if (!(victim instanceof ServerPlayer holder)) return true;
        if (holder.isRemoved() || holder.level() == null || holder.level().isClientSide()) return true;
        if (!victim.isUsingItem()) return true;
        // 服务端防护：正在使用的物品必须就是团子盾（不能拿着任意可“使用”的物品——食物/弓/药水等——冒充举盾），
        // 并且使用的物品必须与当前使用的那个手槽位一致
        if (!(holder.getUseItem().getItem() instanceof DangoShieldItem)) return true;
        boolean mainHand = holder.getUsedItemHand() == InteractionHand.MAIN_HAND;
        if (mainHand ? !(holder.getMainHandItem().getItem() instanceof DangoShieldItem)
                : !(holder.getOffhandItem().getItem() instanceof DangoShieldItem)) return true;
        ItemStack shieldStack = mainHand ? holder.getMainHandItem() : holder.getOffhandItem();
        if (shieldStack.isEmpty()) return true;
        UUID dangoId = readDangoUuid(shieldStack);
        if (dangoId == null) return true;
        DangoPlayerComponent comp = resolveHeldDango(holder, dangoId);
        if (comp == null || comp.getForm() != DangoPlayerComponent.FORM_SHIELD) return true;

        // 正面 60° 扇形判定（和保安盾一致）
        Vec3 look = victim.getLookAngle();
        Vec3 dir = attacker.position().subtract(victim.position());
        dir = new Vec3(dir.x, 0.0D, dir.z);
        double len = Math.sqrt(dir.x * dir.x + dir.z * dir.z);
        if (len == 0.0D) return true;
        dir = dir.scale(1.0D / len);
        Vec3 l2 = new Vec3(look.x, 0.0D, look.z);
        double llen = Math.sqrt(l2.x * l2.x + l2.z * l2.z);
        if (llen == 0.0D) return true;
        l2 = l2.scale(1.0D / llen);
        double dot = l2.x * dir.x + l2.z * dir.z;
        if (dot < Math.cos(Math.toRadians(60.0D))) return true;

        // 格挡成功：和上游保安盾同款音效 + 一次性耐久（非创造掉 1 点直接碎掉）→ 团子进入 200s 粒子态
        holder.level().playSound(null, holder.blockPosition(), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 1.0F, 1.0F);
        if (!holder.isCreative()) {
            shieldStack.hurtAndBreak(1, holder, mainHand ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
        }
        holder.stopUsingItem();
        holder.getInventory().setChanged();
        if (holder.containerMenu != null) {
            holder.containerMenu.broadcastChanges();
        }
        comp.onFormUsedByHolder();
        return false;
    }

    /** 该玩家是否正抱着团子（主人）。O(1) 反向索引 + 真实状态校验，不再全服遍历玩家。 */
    public static boolean isCarryingDango(Player player) {
        if (!(player instanceof ServerPlayer sp) || sp.serverLevel() == null || sp.isRemoved()) return false;
        return resolveIndexedDango(sp, true) != null;
    }

    /**
     * 双端通用的“该玩家是否正抱着团子”判断：服务端走反向索引，客户端按同步组件扫描在场玩家
     * （本地玩家在客户端不是 ServerPlayer，供 PlayerRuleEvents.ALLOW_USE_* 等 common 事件阻止客户端预测）。
     */
    public static boolean isCarryingDangoCommon(@Nullable Player player) {
        if (player == null) return false;
        if (player instanceof ServerPlayer sp) return isCarryingDango(sp);
        if (player.level() == null) return false;
        for (Player other : player.level().players()) {
            DangoPlayerComponent c = peek(other);
            if (c != null && !c.isReleased() && c.getPhase() == DangoPlayerComponent.PHASE_CARRIED
                    && player.getUUID().equals(c.getHolderUuid())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 该玩家是否为某个“正被手持（HELD）”团子的持有者。
     * 不依赖团子物品当前在快捷栏还是背包：只要团子状态仍绑定该持有者，按 Q 就应只放下团子、不丢手里物品。
     */
    public static boolean isHoldingDango(Player player) {
        if (!(player instanceof ServerPlayer sp) || sp.serverLevel() == null || sp.isRemoved()) return false;
        return resolveIndexedDango(sp, false) != null;
    }

    /**
     * 按反向索引解析正被该玩家抱着/手持的团子玩家，并做全量一致性校验；
     * 索引失效（玩家离线、阶段变化、holderUuid 不匹配、跨世界）时清理脏索引并返回 null。
     */
    @Nullable
    private static ServerPlayer resolveIndexedDango(@Nullable ServerPlayer holder, boolean carried) {
        if (holder == null || holder.isRemoved() || holder.level() == null || holder.level().isClientSide()
                || holder.getServer() == null) return null;
        UUID dangoId = carried ? DangoPlayerComponent.carriedDangoOf(holder.getUUID())
                : DangoPlayerComponent.heldDangoOf(holder.getUUID());
        if (dangoId == null) return null;
        ServerPlayer dango = holder.getServer().getPlayerList().getPlayer(dangoId);
        DangoPlayerComponent c = dango == null ? null : peek(dango);
        boolean valid = c != null && dango != null && !c.isReleased()
                && c.getPhase() == (carried ? DangoPlayerComponent.PHASE_CARRIED : DangoPlayerComponent.PHASE_HELD)
                && holder.getUUID().equals(c.getHolderUuid())
                && dango.level() == holder.level();
        if (!valid) {
            DangoPlayerComponent.forgetHolderIndex(holder.getUUID(), dangoId, carried);
            return null;
        }
        return dango;
    }

    /** 主人按 Q（丢弃键）：把抱着的团子放下（回到普通团子，阵营保留）。 */
    public static boolean releaseCarriedByQKey(@Nullable ServerPlayer carrier) {
        if (carrier == null || carrier.level() == null || carrier.level().isClientSide()
                || carrier.serverLevel() == null) return false;
        DangoPlayerComponent c = peek(resolveIndexedDango(carrier, true));
        return c != null && c.releaseCarriedByQ(carrier);
    }

    /** 团子专用按键包统一入口（客户端 DangoClientController 经 ClientRoleController 拦截 Q / 空格 后发出）。 */
    public static void handleKeyPayload(@Nullable ServerPlayer player, int action) {
        if (player == null || player.isRemoved() || player.level() == null
                || player.level().isClientSide() || player.serverLevel() == null) return;
        if (!DangoKeyPayload.isValidAction(action)) return;
        try {
            handleKeyPayloadInternal(player, action);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] handleKeyPayload failed player={} action={}",
                    player.getUUID(), action, t);
        }
    }

    private static void handleKeyPayloadInternal(ServerPlayer player, int action) {
        switch (action) {
            case DangoKeyPayload.ACTION_DROP -> {
                // 服务器防护：只处理确实抱着团子、正在持有团子（含物品被挪进背包）、或主/副手拿着团子物品的玩家，
                // 其余伪造包直接忽略；普通玩家按 Q 永远不会进入团子放下逻辑。
                if (isCarryingDango(player) || isHoldingDango(player) || holdingDangoItem(player)) {
                    handleDropKey(player);
                }
            }
            case DangoKeyPayload.ACTION_JUMP_RELEASE -> {
                // 服务器防护：只有当前确实处于被抱（CARRIED）状态的团子本人才能发送挣脱包，且当前角色仍必须是团子
                if (!isDangoRole(player)) return;
                DangoPlayerComponent selfComp = peek(player);
                if (selfComp != null && !selfComp.isReleased()
                        && selfComp.getPhase() == DangoPlayerComponent.PHASE_CARRIED) {
                    releaseCarriedByJump(player);
                }
            }
            default -> {
                // 未知 action：静默丢弃
            }
        }
    }

    /**
     * 团子 Q 丢弃键（绕过上游禁止丢弃限制）：
     *  - 抱着团子 → 放下（阵营保留）；
     *  - 手持团子刀/盾 → 团子脱离为普通形态，并清掉持有者身上/鼠标里/容器里的团子物品，绝不掉落盾牌或刀。
     */
    public static boolean handleDropKey(@Nullable ServerPlayer player) {
        if (player == null || player.isRemoved() || player.level() == null || player.level().isClientSide()) return false;
        if (releaseCarriedByQKey(player)) return true;
        return detachHeldDangoByDropKey(player);
    }

    /** 手持团子物品（HELD）时按 Q：团子脱落到持有者位置，物品全部清理不掉落。 */
    public static boolean detachHeldDangoByDropKey(@Nullable ServerPlayer holder) {
        if (holder == null || holder.isRemoved() || holder.level() == null
                || holder.level().isClientSide() || holder.serverLevel() == null) return false;
        ServerPlayer indexedDango = resolveIndexedDango(holder, false);
        if (indexedDango != null) {
            // detachToNormal 内部已按团子 UUID 清掉持有者身上的刀/盾物品，不再重复 strip
            DangoPlayerComponent c = peek(indexedDango);
            if (c != null) {
                c.detachToNormal(indexedDango);
                holder.stopUsingItem();
                return true;
            }
        }
        // 没有绑定到团子的残留团子物品（主手/副手）：也只清理、不掉落
        UUID stray = readDangoUuid(holder.getMainHandItem());
        if (stray == null) stray = readDangoUuid(holder.getOffhandItem());
        if (stray != null) {
            stripDangoItemFromHolder(holder, stray);
            holder.stopUsingItem();
            return true;
        }
        return false;
    }

    /** 被抱着的团子玩家自己按空格：主动挣脱落地（视为放下，与按 Q 放下同路径、不受阵营限制）。 */
    public static boolean releaseCarriedByJump(@Nullable ServerPlayer dangoPlayer) {
        if (dangoPlayer == null || dangoPlayer.isRemoved() || dangoPlayer.level() == null
                || dangoPlayer.level().isClientSide()) return false;
        DangoPlayerComponent comp = peek(dangoPlayer);
        if (comp == null || comp.isReleased() || comp.getPhase() != DangoPlayerComponent.PHASE_CARRIED) return false;
        return comp.escapeCarriedAsPutDown(dangoPlayer);
    }

    /** 把团子排除在所有 civilianOnly 平民专用词条的随机分配之外（对齐上游 NRModifiers.excludeLeonFromAllModifiers 的做法）。 */
    private static void excludeDangoFromCivilianOnlyModifiers() {
        try {
            for (SREModifier modifier : HMLModifiers.MODIFIERS) {
                if (modifier == null || !modifier.civilianOnly) continue;
                if (modifier.cannotBeAppliedTo == null) {
                    modifier.cannotBeAppliedTo = new HashSet<>();
                }
                modifier.cannotBeAppliedTo.add(ModRoles.DANGO);
            }
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] failed to exclude dango from civilian-only modifiers", t);
        }
    }

    /** 兜底：任何途径（强制分配/其它模组直接加词条）把平民专用词条分给团子时立即移除。 */
    private static void stripCivilianOnlyModifierFromDango(Player player, SREModifier modifier) {
        if (modifier == null || !modifier.civilianOnly) return;
        if (!(player instanceof ServerPlayer sp) || sp.isRemoved() || sp.level() == null
                || sp.level().isClientSide()) return;
        try {
            SREGameWorldComponent game = SREGameWorldComponent.KEY.getNullable(sp.level());
            SRERole role = game == null ? null : game.getRole(sp);
            boolean isDango = role != null && role.identifier() != null
                    && ModRoles.DANGO_ID.equals(role.identifier());
            if (!isDango) {
                // 角色表尚未同步时再看同步组件
                DangoPlayerComponent comp = peek(sp);
                isDango = comp != null && !comp.isReleased();
            }
            if (!isDango) return;
            WorldModifierComponent wmc = WorldModifierComponent.KEY.getNullable(sp.level());
            if (wmc == null || !wmc.isModifier(sp.getUUID(), modifier)) return;
            wmc.removeModifier(sp.getUUID(), modifier);
            ModifierRemoved.EVENT.invoker().removeModifier(sp, modifier);
            PathsRoleMod.LOGGER.info("[pathsrole] stripped civilian-only modifier {} from dango {}",
                    modifier.identifier(), sp.getUUID());
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] failed to strip civilian-only modifier from dango", t);
        }
    }

    /**
     * 开局给团子玩家授予上游“轻灵”修饰符（SEModifiers.FEATHER）：
     * 上游 CollisionRules.cantCollide 会让带此修饰符的玩家与其他玩家不产生推挤碰撞，
     * 团子 0.5 格小方块不会再把别人卡住/被挤走。
     */
    private static void grantDangoFeatherOnGameStart(@Nullable ServerLevel level) {
        if (level == null) return;
        SREGameWorldComponent game = SREGameWorldComponent.KEY.getNullable(level);
        WorldModifierComponent modifiers = WorldModifierComponent.KEY.getNullable(level);
        if (game == null || modifiers == null) return;
        for (ServerPlayer sp : level.players()) {
            if (sp == null || sp.isRemoved()) continue;
            try {
                SRERole role = game.getRole(sp);
                if (role == null || role.identifier() == null || !ModRoles.DANGO_ID.equals(role.identifier())) continue;
                if (modifiers.isModifier(sp.getUUID(), SEModifiers.FEATHER)) continue;
                modifiers.addModifier(sp.getUUID(), SEModifiers.FEATHER);
                ModifierAssigned.EVENT.invoker().assignModifier(sp, SEModifiers.FEATHER);
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("[pathsrole] failed to grant dango feather to {}", sp.getUUID(), t);
            }
        }
    }

    /** 实体是否为“正被抱在手上的团子玩家”（无碰撞/不被推动判断，双端可用）。 */
    public static boolean isCarriedDangoEntity(Entity entity) {
        if (!(entity instanceof Player player) || player.isRemoved()) return false;
        DangoPlayerComponent comp = peek(player);
        return comp != null && !comp.isReleased() && comp.getPhase() == DangoPlayerComponent.PHASE_CARRIED;
    }

    /**
     * 实体是否为“被抱着（CARRIED）或变成刀/盾被手持（HELD）的团子玩家”。
     * 两种阶段都必须不参与碰撞/推挤，尤其 HELD 团子与持有者同坐标重叠，若不屏蔽会把持有者挤开。
     * 双端可用（组件阶段已同步）；未释放且阶段匹配才生效，不影响其他玩家与普通团子。
     */
    public static boolean isCarriedOrHeldDangoEntity(Entity entity) {
        if (!(entity instanceof Player player) || player.isRemoved()) return false;
        DangoPlayerComponent comp = peek(player);
        if (comp == null || comp.isReleased()) return false;
        int phase = comp.getPhase();
        return phase == DangoPlayerComponent.PHASE_CARRIED || phase == DangoPlayerComponent.PHASE_HELD;
    }

    /**
     * 实体是否为“不参与碰撞/推挤的团子形态”：READY 待拿起的刀/盾、CARRIED 被抱、HELD 被手持。
     * READY 时团子外观已变成刀/盾预览，若仍保留玩家碰撞箱会把靠近/路过的玩家挤开或卡脚；
     * 三个阶段统一不参与实体碰撞与推挤，变回普通团子 / 碎裂 / 释放后自动失效。
     * 双端可用（组件阶段已同步），只匹配团子玩家本人，不影响其他玩家与其他角色。
     */
    public static boolean isNonSolidDangoEntity(Entity entity) {
        if (!(entity instanceof Player player) || player.isRemoved()) return false;
        DangoPlayerComponent comp = peek(player);
        if (comp == null || comp.isReleased()) return false;
        int phase = comp.getPhase();
        return phase == DangoPlayerComponent.PHASE_READY
                || phase == DangoPlayerComponent.PHASE_CARRIED
                || phase == DangoPlayerComponent.PHASE_HELD;
    }

    /**
     * 服务端兜底：任何路径试图 drop 一个团子物品时，团子直接脱离并清空所有团子物品，不产生掉落物。
     * （防止按 Q 丢弃盾牌后“团子掉落 + 盾牌也掉出来”、关闭背包/点击栏外等把团子物品丢出物品栏）
     */
    public static boolean handleDangoItemDrop(@Nullable ServerPlayer holder, @Nullable ItemStack stack) {
        if (holder == null || holder.isRemoved() || stack == null) return false;
        UUID dangoId = readDangoUuid(stack);
        if (dangoId == null) return false;
        try {
            if (holder.level() != null) {
                Player target = holder.level().getPlayerByUUID(dangoId);
                DangoPlayerComponent comp = resolveHeldDango(holder, dangoId);
                if (comp != null && target instanceof ServerPlayer dangoPlayer && !dangoPlayer.isRemoved()) {
                    comp.detachToNormal(dangoPlayer);
                }
            }
            stripDangoItemFromHolder(holder, dangoId);
            holder.stopUsingItem();
            return true;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] handleDangoItemDrop failed holder={} dango={}",
                    holder.getUUID(), dangoId, t);
            // 兜底：至少把残留团子物品清掉，避免无限复制/掉落
            try {
                stripDangoItemFromHolder(holder, dangoId);
            } catch (Throwable ignored) {
            }
            return true;
        }
    }

    private static InteractionResultHolder<ItemStack> onUseItem(@Nullable Player player, @Nullable Level world, @Nullable InteractionHand hand) {
        if (player == null || world == null || hand == null) {
            return InteractionResultHolder.pass(ItemStack.EMPTY);
        }
        try {
            return onUseItemInternal(player, world, hand);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango onUseItem failed player={}", player.getUUID(), t);
            return InteractionResultHolder.pass(ItemStack.EMPTY);
        }
    }

    private static InteractionResultHolder<ItemStack> onUseItemInternal(Player player, Level world, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (world.isClientSide() || !(player instanceof ServerPlayer sp)) {
            return InteractionResultHolder.pass(stack);
        }
        if (sp.isRemoved()) return InteractionResultHolder.pass(stack);
        // 抱着团子的主人不能使用任何物品（替代原 ServerCarryControlMixin 对 handleUseItem 的拦截）
        if (isCarryingDango(sp)) {
            return InteractionResultHolder.fail(stack);
        }
        // 抱在手上时的“放下”统一改为按 Q（客户端 ClientRoleController 拦截后发送 DangoKeyPayload），这里不再处理蹲下右键放下
        UUID dangoId = readDangoUuid(stack);
        if (dangoId == null || sp.level() == null) return InteractionResultHolder.pass(stack);
        Player target = sp.level().getPlayerByUUID(dangoId);
        if (!(target instanceof ServerPlayer dangoPlayer)) return InteractionResultHolder.pass(stack);
        DangoPlayerComponent comp = resolveHeldDango(sp, dangoId);
        if (comp == null) return InteractionResultHolder.pass(stack);
        // 潜行 + 右键 = 丢弃：团子脱落到持有者位置，同时清掉手上的团子工具（不会团子掉下来工具还在手上）
        if (sp.isShiftKeyDown()) {
            // 防护：拿着开锁器对着小门/可锁按钮潜行右键时，客户端预测可能额外回落发送“使用物品”包；
            // 若此时手中开锁器已被服务端消耗（清空）会提前返回，尚未处理时也不能误判成主动脱离团子。
            if (stack.getItem() instanceof DangoLockpickItem && DangoLockpickItem.isLookingAtLockpickTarget(sp)) {
                return InteractionResultHolder.pass(stack);
            }
            comp.detachToNormal(dangoPlayer);
            sp.stopUsingItem();
            // 旧 stack 已被 detachToNormal 从背包/菜单清除，返回 EMPTY 而不是失效的旧 stack，避免客户端保留幽灵物品
            return InteractionResultHolder.success(ItemStack.EMPTY);
        }
        // 非潜行右键：盾 → 原版盾牌举盾格挡；刀 → 交给 DangoKnifeItem（extends 上游 KnifeItem）举起蓄力 → 捅人；
        // 开锁器 → 潜行右键方块走 DangoLockpickItem.useOn 封锁小门/可锁按钮，潜行右键空中仍走上方丢弃（脱离）
        return InteractionResultHolder.pass(stack);
    }

    private static final ResourceLocation KNIFE_DEATH_REASON = GameConstants.DeathReasons.KNIFE;
    /** 上游小脑惩罚（误杀无辜者）处死原因：noellesroles:shot_innocent。 */
    private static final ResourceLocation SHOT_INNOCENT_REASON =
            ResourceLocation.fromNamespaceAndPath("noellesroles", "shot_innocent");

    /**
     * 团子刀在“举起后松手”时触发，按上游普通小刀的核心规则结算：
     *  - 只允许存活/非旁观持有者（测试用创造模式仍兼容）；与上游 KnifeStabPayload 一致，持有者处于
     *    SAFE_TIME / USED_BANED 效果时不可捅杀；
     *  - 目标必须存活、同世界、2 格内，且通过上游 WeaponRaycastUtils.hasWeaponLineOfSight 多取样视线校验；
     *  - 命中先调用上游 role.onUseKnife(holder) 与 role.onUseKnifeHit(holder, target)，均不拒绝才走
     *    GameUtils.killPlayer(target, true, holder, GameConstants.DeathReasons.KNIFE)（含击杀奖励/小脑惩罚）；
     *  - 用完后清刀/一次性耐久、结束使用并让团子进入 200 秒粒子态。
     * 致死原因用上游 GameConstants.DeathReasons.KNIFE（starrailexpress:knife_stab），
     * 使上游 XiaoNaoHandler 的 isXiaoNaoReason 正常命中；创造模式测试杀手会被上游首行存活判定跳过，
     * 额外走 applyCreativeInnocentKillFallback 复刻同款小脑惩罚。
     */
    public static boolean stabWithDangoKnife(ServerPlayer holder, @Nullable ServerPlayer target) {
        if (holder == null || target == null || holder == target || holder.isRemoved() || target.isRemoved()
                || holder.level() == null || holder.level().isClientSide()) return false;
        try {
            return stabWithDangoKnifeInternal(holder, target);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango knife stab failed holder={} target={}",
                    holder.getUUID(), target.getUUID(), t);
            return false;
        }
    }

    private static boolean stabWithDangoKnifeInternal(ServerPlayer holder, ServerPlayer target) {
        if (!isDangoCombatAlive(holder)) return false;
        ItemStack stack = holder.getMainHandItem();
        UUID dangoId = readDangoUuid(stack);
        if (dangoId == null) return false;
        DangoPlayerComponent comp = resolveHeldDango(holder, dangoId);
        if (comp == null || comp.getForm() != DangoPlayerComponent.FORM_KNIFE) return false;
        if (holder.hasEffect(ModEffects.SAFE_TIME) || holder.hasEffect(ModEffects.USED_BANED)) return false;
        if (target.level() != holder.level() || !isDangoCombatAlive(target)) return false;
        if (holder.distanceToSqr(target) > DANGO_KNIFE_REACH * DANGO_KNIFE_REACH
                || !DangoUpstream.hasWeaponLineOfSight(holder, target)) return false;
        holder.level().playSound(null, holder.getX(), holder.getY(), holder.getZ(),
                TMMSounds.ITEM_KNIFE_PREPARE, SoundSource.PLAYERS, 0.35F, 1.15F);
        // 与上游 KnifeItem/KnifeStabPayload 一致：先调用杀手角色 onUseKnife / onUseKnifeHit 钩子，再走上游致死（含杀人奖励/小脑惩罚）
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(holder.level());
        if (gameWorld != null) {
            SRERole holderRole = gameWorld.getRole(holder);
            if (holderRole != null) {
                Object knifeReadyHook = DangoUpstream.invokeUpstream(holderRole, "onUseKnife", holder);
                if (knifeReadyHook instanceof Boolean b && !b) return false;
                Object knifeHook = DangoUpstream.invokeUpstream(holderRole, "onUseKnifeHit", holder, target);
                if (knifeHook instanceof Boolean b && !b) return false;
            }
        }
        GameUtils.killPlayer(target, true, holder, KNIFE_DEATH_REASON);
        // 上游 KnifeStabPayload 在目标位置播同款捅刀音效：target.playSound(ITEM_KNIFE_STAB, 1.0F, 1.0F)
        holder.level().playSound(null, target.getX(), target.getY(), target.getZ(),
                TMMSounds.ITEM_KNIFE_STAB, SoundSource.PLAYERS, 0.8F, 1.0F);
        holder.swing(InteractionHand.MAIN_HAND, true);
        // 只有上游 XiaoNaoHandler 首行判定不通过（创造模式测试杀手）时才由本模组补小脑惩罚
        applyCreativeInnocentKillFallback(holder, target, KNIFE_DEATH_REASON);
        // 一次性耐久（maxDamage=1）：非创造模式捅出一刀即碎；创造模式由 onFormUsedByHolder 清理物品
        if (!holder.isCreative()) {
            stack.hurtAndBreak(1, holder, EquipmentSlot.MAINHAND);
        }
        holder.stopUsingItem();
        comp.onFormUsedByHolder();
        return true;
    }

    /**
     * 上游 XiaoNaoHandler 首行要求 GameUtils.isPlayerAliveAndSurvival(killer)，
     * 创造模式测试玩家用团子之刃误杀无辜者时会被整段跳过，看起来“无小脑惩罚”。
     * 这里只在 killer 不是上游认可的存活模式时补跑同款判定：
     *  - accidentalKillPunishment 配置（反射读取 NoellesRolesConfig，默认 true）；
     *  - 双方角色均为无辜者，且不属于 canBeXiaonao/canXiaonao 豁免角色；
     *  - 团子误杀豁免场景（团子跟随无辜者/无阵营）直接跳过，不算小脑惩罚；
     *  - 临时切回生存并交上游 GameUtils.killPlayer(killer, true, null, noellesroles:shot_innocent) 处死，
     *    创造模式测试也能看到真正的小脑惩罚（变旁观 + 死亡原因）。
     * 生存模式正常局完全交给上游 XiaoNaoHandler，不重复触发。
     */
    private static void applyCreativeInnocentKillFallback(ServerPlayer holder, ServerPlayer target,
                                                          ResourceLocation deathReason) {
        if (holder == null || target == null || holder == target) return;
        if (holder.level() == null || holder.level().isClientSide()) return;
        if (GameUtils.isPlayerAliveAndSurvival(holder)) return;
        if (!accidentalKillPunishmentEnabled()) return;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(holder.level());
        if (gameWorld == null) return;
        SRERole killerRole = gameWorld.getRole(holder);
        SRERole victimRole = gameWorld.getRole(target);
        if (killerRole == null || victimRole == null) return;
        // 团子跟随无辜者（或无阵营）时属于误杀豁免：击杀者不掉枪、不清空理智、不触发小脑处死、也不计小脑次数，
        // 即使击杀者处于创造模式也不能补跑小脑惩罚。
        if (DangoInnocentExemption.isInnocentDowningScenario(holder, target)) return;
        if (!killerRole.isInnocent() || !victimRole.isInnocent()) return;
        if (isInnocentKillExemptRole(victimRole) || isInnocentKillExemptRole(killerRole)) return;
        if (roleXiaonaoExempt(victimRole, target, holder, deathReason, "canBeXiaonao")
                || roleXiaonaoExempt(killerRole, target, holder, deathReason, "canXiaonao")) {
            return;
        }
        GameType originalMode = holder.gameMode.getGameModeForPlayer();
        holder.setGameMode(GameType.SURVIVAL);
        try {
            GameUtils.killPlayer(holder, true, null, SHOT_INNOCENT_REASON);
        } finally {
            // 处死成功会由上游切进旁观；若上游没有真正处死（被拦截/异常），恢复原来的游戏模式，避免创造玩家永久掉成生存
            if (!holder.isSpectator() && holder.isAlive() && !holder.isDeadOrDying()) {
                holder.setGameMode(originalMode);
            }
        }
    }

    private static final AtomicBoolean XIAONAO_METHOD_WARNED = new AtomicBoolean(false);

    /** 反射调用 SRERole#canBeXiaonao / canXiaonao（role-api 编译桩未导出这两个方法，运行时完整 SRE 里有）。 */
    private static boolean roleXiaonaoExempt(SRERole role, Player victim, Player killer,
                                             ResourceLocation deathReason, String methodName) {
        if (role == null) return false;
        try {
            var method = SRERole.class.getMethod(methodName, Player.class, Player.class, ResourceLocation.class);
            Object result = method.invoke(role, victim, killer, deathReason);
            return result instanceof Boolean b && b;
        } catch (NoSuchMethodException e) {
            if (XIAONAO_METHOD_WARNED.compareAndSet(false, true)) {
                PathsRoleMod.LOGGER.warn("SRERole#{} not found in runtime; treating roles as not exempt", methodName);
            }
            return false;
        } catch (Throwable t) {
            // 无法确认是否豁免时按“豁免”处理（fail-safe）：宁可漏一次小脑惩罚，也不误杀玩家
            PathsRoleMod.LOGGER.warn("Failed to invoke SRERole#{} for xiaonao exemption check; treating as exempt", methodName, t);
            return true;
        }
    }

    /** 与 XiaoNaoHandler 中显式排除的特殊无辜者角色对齐（按 role identifier path 判断，避免直接依赖 noellesroles 类）。 */
    private static boolean isInnocentKillExemptRole(@Nullable SRERole role) {
        if (role == null || role.identifier() == null) return false;
        String path = role.identifier().getPath();
        return "discovery_civilian".equals(path) || "magician".equals(path)
                || "voodoo".equals(path) || "avenger".equals(path);
    }

    /** 反射读取上游 NoellesRolesConfig.HANDLER.instance().accidentalKillPunishment；读取失败时 fail-safe 关闭惩罚，避免误杀。 */
    private static boolean accidentalKillPunishmentEnabled() {
        try {
            Class<?> cfg = Class.forName("org.agmas.noellesroles.config.NoellesRolesConfig");
            Object handler = cfg.getField("HANDLER").get(null);
            Object instance = handler.getClass().getMethod("instance").invoke(handler);
            return cfg.getField("accidentalKillPunishment").getBoolean(instance);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("Failed to read NoellesRolesConfig.accidentalKillPunishment; skipping creative-only punishment", t);
            return false;
        }
    }

    /** 该物品是不是一名正被该玩家拿着的团子（返回团子组件，否则 null）。 */
    @Nullable
    private static DangoPlayerComponent resolveHeldDango(@Nullable ServerPlayer holder, @Nullable UUID dangoId) {
        if (holder == null || dangoId == null || holder.isRemoved() || holder.level() == null
                || holder.level().isClientSide()) return null;
        Player target = holder.level().getPlayerByUUID(dangoId);
        if (!(target instanceof ServerPlayer dangoPlayer) || dangoPlayer.isRemoved()) return null;
        DangoPlayerComponent comp = peek(dangoPlayer);
        if (comp == null || comp.isReleased() || comp.getPhase() != DangoPlayerComponent.PHASE_HELD) return null;
        UUID h = comp.getHolderUuid();
        if (h == null || !h.equals(holder.getUUID())) return null;
        return comp;
    }

    // ============================================================
    // 团子物品（实现已迁移到 DangoItems；此处保留稳定入口，旧调用方/客户端/物品类无需改包）
    // ============================================================

    public static ItemStack createDangoStack(int form, @Nullable UUID dangoUuid, @Nullable ServerLevel level) {
        return DangoItems.createDangoStack(form, dangoUuid, level);
    }

    public static boolean isLiveHeldDangoItem(@Nullable ServerPlayer holder, @Nullable UUID dangoId) {
        return DangoItems.isLiveHeldDangoItem(holder, dangoId);
    }

    @Nullable
    public static UUID readDangoUuid(@Nullable ItemStack stack) {
        return DangoItems.readDangoUuid(stack);
    }

    public static boolean holderHasDangoItem(ServerPlayer holder, UUID dangoUuid) {
        return DangoItems.holderHasDangoItem(holder, dangoUuid);
    }

    public static void stripDangoItemFromHolder(ServerPlayer holder, UUID dangoUuid) {
        DangoItems.stripDangoItemFromHolder(holder, dangoUuid);
    }

    public static boolean replaceDangoStack(ServerPlayer holder, UUID dangoUuid, ItemStack replacement) {
        return DangoItems.replaceDangoStack(holder, dangoUuid, replacement);
    }

    public static boolean holdingDangoItem(Player player) {
        return DangoItems.holdingDangoItem(player);
    }

    // ============================================================
    // 整局重置
    // ============================================================

    /**
     * 整局结束、结算计算之前：把所有团子当前归属阵营冻结成快照，供结算的 didPlayerWin/followsWin 使用。
     * 不清任何状态，保证结算期间角色阵营（如最终角色分组）仍能读到本局阵营。
     */
    private static void freezeFactionsForSettlement(@Nullable ServerLevel level) {
        if (level == null) return;
        for (ServerPlayer sp : level.players()) {
            if (sp == null) continue;
            try {
                DangoPlayerComponent comp = peek(sp);
                if (comp != null) comp.freezeFactionForSettlement();
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("[pathsrole] failed to freeze dango faction for settlement for {}", sp.getUUID(), t);
            }
        }
    }

    private static void resetAll(@Nullable ServerLevel level) {
        // 新一局初始化：清空上一局残留的抱起者个人冷却与累计次数（个人冷却不跨局）
        DangoCarryCooldowns.clearAll();
        if (level == null) return;
        for (ServerPlayer sp : level.players()) {
            if (sp == null) continue;
            try {
                DangoPlayerComponent comp = peek(sp);
                if (comp != null) {
                    if (!comp.isReleased()) comp.forceResetForRound();
                    comp.clearSettlementFaction();
                }
                DangoItems.clearAllDangoItems(sp);
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("[pathsrole] failed to reset dango state for {}", sp.getUUID(), t);
            }
        }
    }

    private static void resetPlayer(@Nullable Player player) {
        if (player instanceof ServerPlayer sp) {
            try {
                DangoPlayerComponent comp = peek(sp);
                if (comp != null) {
                    comp.cancelPetting(false);
                    // 结算后的玩家复位：对局结束不再由 OnGameEnd 清理，这里补上完整复位与结算快照清理
                    if (!comp.isReleased()) comp.forceResetForRound();
                    comp.clearSettlementFaction();
                }
                DangoItems.clearAllDangoItems(sp);
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("[pathsrole] failed to reset dango player {}", sp.getUUID(), t);
            }
        }
    }

}
