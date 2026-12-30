package org.agmas.pathsrole;
import org.agmas.pathsrole.client.DangoClientController;
import io.wifi.starrailexpress.contract.client.PlayerPoseRenderRegistry;
import io.wifi.starrailexpress.event.AllowOtherCameraType;
import io.wifi.starrailexpress.event.client.OnRenderRoleName;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.agmas.pathsrole.client.DangoItemGeoRenderer;
import org.agmas.pathsrole.client.DangoParticleEntityRenderer;
import org.agmas.pathsrole.client.DangoRenderer;
import org.agmas.pathsrole.client.DangoWeaponPreviewRenderer;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoPredicates;
import org.agmas.pathsrole.item.DangoKnifeItem;
import org.agmas.pathsrole.item.DangoLockpickItem;
import org.agmas.pathsrole.item.DangoShieldItem;
import org.jetbrains.annotations.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.api.role.RoleClient;
import io.wifi.starrailexpress.event.AllowItemShowInHand;
import io.wifi.starrailexpress.event.client.CommonInstinctEvents;
import io.wifi.starrailexpress.util.TrueFalseAndCustomResult;
import io.wifi.starrailexpress.api.registry.RoleClientBootstrap;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.ChatFormatting;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import org.agmas.noellesroles.client.event.RoleHudRenderCallback;
import org.agmas.pathsrole.client.BarrierRenderer;
import org.agmas.pathsrole.client.BountyHunterClientHandler;
import org.agmas.pathsrole.game.roles.paths.the_hunt.bountyhunter.BountyHunterPlayerComponent;
import org.agmas.pathsrole.client.DonationBoxRenderer;
import org.agmas.pathsrole.client.ReimuStabilizationHud;
import org.agmas.pathsrole.client.ShrineDonationBoxTextRenderer;
import org.agmas.pathsrole.client.ReimuShieldBreakNotifier;

import org.agmas.pathsrole.client.renderer.FlowerDollBlockEntityRenderer;
import org.agmas.pathsrole.client.renderer.DollBlockRenderer;
import org.agmas.pathsrole.client.renderer.DollItemRenderer;
import org.agmas.pathsrole.client.renderer.YinYangOrbRenderer;
import org.agmas.pathsrole.client.renderer.ThrownFlowerDollRenderer;
import org.agmas.pathsrole.client.renderer.SheerHeartEntityRenderer;
import org.agmas.pathsrole.client.KiraHudRenderer;
import org.agmas.pathsrole.client.JosukeHudRenderer;
import org.agmas.pathsrole.client.KeyInputHandler;
import org.agmas.pathsrole.input.KeyBindings;
import org.agmas.noellesroles.client.GKeyRoleSkill;
import org.agmas.pathsrole.network.KiraC2SPacket;
import org.agmas.pathsrole.network.JosukeSkillC2SPacket;
import org.agmas.pathsrole.client.screen.WantedPosterScreen;
import org.agmas.pathsrole.content.item.WantedPosterItem;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigFormOffsets;

import org.agmas.pathsrole.init.ModBlockEntities;
import org.agmas.pathsrole.init.ModBlocks;
import org.agmas.pathsrole.init.ModEntities;

import org.agmas.pathsrole.init.ModItems;
import org.agmas.pathsrole.init.ModRoles;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ReimuPlayerComponent;
import org.agmas.pathsrole.network.ReimuShieldBreakPacket;
import org.agmas.pathsrole.network.ShrinePurchaseCountSyncPayload;
import org.agmas.pathsrole.network.BanListResponsePayload;
import org.agmas.pathsrole.network.PlayerVisibilityStatePayload;
import org.agmas.pathsrole.network.BeggingRequestPayload;
import org.agmas.pathsrole.client.screen.ShrineShopScreen;
import org.agmas.pathsrole.client.screen.BeggingScreen;
import org.agmas.pathsrole.ShrineShopType;
import org.agmas.pathsrole.content.item.ShrineDonationBoxItem;
import org.agmas.pathsrole.content.item.BanListItem;
import org.agmas.pathsrole.content.item.DollCraftTabletItem;
import org.agmas.pathsrole.content.item.HuahuaDollCouponItem;
import org.agmas.pathsrole.content.item.ShrineItem;
import org.agmas.pathsrole.content.item.DetonateButtonItem;
import org.agmas.pathsrole.content.item.TargetRevolverItem;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.client.KiraClientActions;
import org.agmas.pathsrole.client.TargetRevolverClient;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

public class PathsRoleModClient
implements RoleClientBootstrap.Initializer {

    private static final Set<UUID> hiddenPlayerUuids = new HashSet<>();

    private static final int BOUNTY_HUNTER_COLOR = 0xFFB22222;
    private static final int KILLER_TEAM_COLOR = 0xFF8B5A2B;
    private static final int REIMU_INSTINCT_COLOR = 0xFFFF00FF;

    private static final Map<UUID, Integer> LAST_PHASE = new HashMap<>();
    private static final Map<UUID, Integer> LAST_FORM = new HashMap<>();
    /** 当前客户端里正在抱着团子的玩家（用于把持有者双臂摆成“抱住团子”姿势）。 */
    private static final Set<UUID> CARRIERS = new HashSet<>();
    /** 客户端每 tick 快照的反向索引：主人 UUID → 被抱/被手持的团子 UUID，避免每帧全量遍历玩家。 */
    private static final Map<UUID, UUID> CLIENT_CARRIED_BY = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<UUID, UUID> CLIENT_HELD_BY = new java.util.concurrent.ConcurrentHashMap<>();
    /** 最近一次 tickCamera 是否已建立过快照（首 tick 前允许一次性兜底扫描）。 */
    private static boolean clientSnapshotReady = false;
    /** 被我们强制关闭剔除（EntityCulling / 原版视锥剔除）的团子玩家，离开团子状态时恢复。 */
    private static final Set<UUID> FORCED_NO_CULLING = new HashSet<>();
    /** 刀/盾预览类首次加载失败后停止重试（运行中替换 jar 会产生 ZipException/NoClassDefFoundError）。 */
    private static boolean weaponPreviewBroken = false;

    public static boolean isCarryingDango(@Nullable Player player) {
        if (player == null) return false;
        if (CARRIERS.contains(player.getUUID())) return true;
        if (CLIENT_CARRIED_BY.containsKey(player.getUUID())) return true;
        if (clientSnapshotReady) return false;
        // 兜底：仅首 tick 快照建立前，扫描一次客户端玩家
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.level == null) return false;
        for (AbstractClientPlayer p : client.level.players()) {
            DangoPlayerComponent c = PathsroleComponents.DANGO_PLAYER_KEY.peek(p);
            if (c != null && !c.isReleased() && c.getPhase() == DangoPlayerComponent.PHASE_CARRIED
                    && player.getUUID().equals(c.getHolderUuid())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 客户端兜底：本地玩家是否为某只 HELD 团子的持有者。
     * 团子物品可能被持有者挪进背包（不在主/副手），按 Q 仍只应放下团子而不是丢弃手里的普通物品。
     */
    public static boolean isHoldingDango(@Nullable Player player) {
        if (player == null) return false;
        if (CLIENT_HELD_BY.containsKey(player.getUUID())) return true;
        if (clientSnapshotReady) return false;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.level == null) return false;
        for (AbstractClientPlayer p : client.level.players()) {
            DangoPlayerComponent c = PathsroleComponents.DANGO_PLAYER_KEY.peek(p);
            if (c != null && !c.isReleased() && c.getPhase() == DangoPlayerComponent.PHASE_HELD
                    && player.getUUID().equals(c.getHolderUuid())) {
                return true;
            }
        }
        return false;
    }

    /** 当前这个玩家是否真的是“活着的团子角色”：与服务端共用 DangoPredicates，旁观/死亡/换角色/非对局一律不算。 */
    public static boolean isActiveDango(@Nullable AbstractClientPlayer player) {
        if (player == null) return false;
        if (player.isSpectator() || !player.isAlive()) return false;
        return DangoPredicates.isActiveDango(player);
    }

    /** 本地客户端判定：该玩家是否正处于团子 60s 碎裂（CONCUSSION）状态（进行中对局、未释放、未旁观/死亡）。 */
    public static boolean isDownedDango(@Nullable AbstractClientPlayer player) {
        if (player == null) return false;
        if (player.isSpectator() || !player.isAlive()) return false;
        if (!isActiveDango(player)) return false;
        DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(player);
        return comp != null && !comp.isReleased()
                && comp.getPhase() == DangoPlayerComponent.PHASE_CONCUSSION;
    }

    /** 外观判定：对局外/大厅只要角色仍是团子也按团子方块渲染（不锁玩法/镜头）。 */
    public static boolean isDangoAppearance(@Nullable AbstractClientPlayer player) {
        if (player == null) return false;
        if (player.isSpectator() || !player.isAlive()) return false;
        return DangoPredicates.isDangoAppearance(player);
    }

    /**
     * 检查指定玩家是否被当前客户端隐藏（受 {@link org.agmas.pathsrole.api.PlayerVisibilityAPI} 控制）。
     */
    public static boolean isPlayerHidden(UUID playerUuid) {
        return hiddenPlayerUuids.contains(playerUuid);
    }

    @Override
    public void register(RoleClientBootstrap.Context context) {
        onInitializeClient();
        context.registerController(PathsRoleMod.id("dango_client"), DangoClientController.INSTANCE);
        context.registerController(PathsRoleMod.id("pig_client"), org.agmas.pathsrole.client.PigClientController.INSTANCE);
    }

    public void onInitializeClient() {
        org.agmas.pathsrole.client.PathsPresentation.register();
        PathsroleComponents.init();
        org.agmas.pathsrole.client.HabiCoreClientGuardCompat.registerClientGuards();
        PigFormOffsets.loadFromJson();

        net.fabricmc.fabric.api.resource.ResourceManagerHelper.get(net.minecraft.server.packs.PackType.CLIENT_RESOURCES)
                .registerReloadListener(new net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener() {
                    @Override public net.minecraft.resources.ResourceLocation getFabricId() {
                        return net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("pathsrole", "doll_skins");
                    }
                    @Override public void onResourceManagerReload(net.minecraft.server.packs.resources.ResourceManager manager) {
                        org.agmas.pathsrole.client.renderer.SkinCache.invalidate();
                    }
                });

        // 断线/换服时必须清空所有会话态：隐藏名单、皮肤缓存、黑名单缓存、HUD 平滑值、人偶表单…
        // 原来一个 DISCONNECT 监听都没有，换服后会把上一个服务器/上一局的状态带过去。
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            try {
                hiddenPlayerUuids.clear();
                org.agmas.pathsrole.client.PigSleepZzzRenderer.clear();
                client.execute(() -> {
                    if (client.getConnection() != null && client.getConnection() != handler) return;
                    org.agmas.pathsrole.client.ShrineDonationBoxTextRenderer.clear();
                    org.agmas.pathsrole.client.renderer.SkinTextureManager.clear();
                    org.agmas.pathsrole.client.renderer.SkinCache.invalidate();
                });
                org.agmas.pathsrole.network.BanListResponsePayload.clearCache();
                org.agmas.pathsrole.client.screen.DollCraftScreen.clearPersistedData();
                org.agmas.pathsrole.client.ReimuStabilizationHud.resetClientCaches();
                org.agmas.pathsrole.client.ReimuShieldBreakNotifier.reset();
            } catch (Throwable ignored) {
            }
        });

        DetonateButtonItem.setClientDetonate(KiraClientActions::requestDetonateAll);
        TargetRevolverItem.setClientUseHandler(TargetRevolverClient::use);
        BanListItem.setScreenOpener(() -> Minecraft.getInstance().setScreen(
                new org.agmas.pathsrole.client.screen.BanListScreen()));
        DollCraftTabletItem.setScreenOpener(() -> Minecraft.getInstance().setScreen(
                new org.agmas.pathsrole.client.screen.DollCraftScreen()));
        HuahuaDollCouponItem.setScreenOpener(() -> Minecraft.getInstance().setScreen(
                new org.agmas.pathsrole.client.screen.QuickDollScreen()));
        ShrineItem.setScreenOpener(() -> Minecraft.getInstance().setScreen(
                new org.agmas.pathsrole.client.screen.ShrineFactionSelectScreen()));

        ShrineDonationBoxItem.setScreenOpener(level -> {
            Minecraft.getInstance().execute(() -> {
                try {
                    SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
                    if (gameWorld == null) return;

                    Player clientPlayer = Minecraft.getInstance().player;
                    if (clientPlayer == null) return;

                    SRERole role = gameWorld.getRole(clientPlayer);
                    if (role == null) {
                        clientPlayer.displayClientMessage(
                                Component.translatable("message.pathsrole.shrine_shop.no_role")
                                        .withStyle(ChatFormatting.RED), true);
                        return;
                    }

                    boolean isReimu = gameWorld.isRole(clientPlayer, ModRoles.REIMU);
                    ShrineShopType shopType;
                    if (isReimu) {
                        shopType = ShrineShopType.KILLER;
                    } else if (role.canUseKiller()) {
                        shopType = ShrineShopType.KILLER;
                    } else if (role.isNeutralForKiller()) {
                        shopType = ShrineShopType.NEUTRAL_KILLER;
                    } else if (role.isInnocent()) {
                        shopType = ShrineShopType.INNOCENT;
                    } else if (role.isNeutrals()) {
                        shopType = ShrineShopType.SPECIAL_NEUTRAL;
                    } else {
                        clientPlayer.displayClientMessage(
                                Component.translatable("message.pathsrole.shrine_shop.not_allowed")
                                        .withStyle(ChatFormatting.RED), true);
                        return;
                    }

                    Minecraft.getInstance().setScreen(new ShrineShopScreen(shopType, isReimu));
                } catch (Exception e) {
                    PathsRoleMod.LOGGER.error("[神社赛钱箱] 打开商店界面失败", e);
                }
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(ReimuShieldBreakPacket.ID, (payload, context) -> {
            context.client().execute(() -> ReimuShieldBreakNotifier.markShouldSkip());
        });

        ClientPlayNetworking.registerGlobalReceiver(BanListResponsePayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                BanListResponsePayload.updateCache(payload.playerNames(), payload.bannedPlayers());
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(ShrinePurchaseCountSyncPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                org.agmas.pathsrole.client.screen.ShrineShopScreen.KILLER_REMAINING = payload.killerRemaining();
                org.agmas.pathsrole.client.screen.ShrineShopScreen.NEUTRAL_KILLER_REMAINING = payload.neutralKillerRemaining();
                org.agmas.pathsrole.client.screen.ShrineShopScreen.SPECIAL_NEUTRAL_REMAINING = payload.specialNeutralRemaining();
                org.agmas.pathsrole.client.screen.ShrineShopScreen.INNOCENT_REMAINING = payload.innocentRemaining();
                org.agmas.pathsrole.client.screen.ShrineShopScreen.SPECIAL_NEUTRAL_POTION_PURCHASED = payload.specialNeutralPotionPurchased();
                org.agmas.pathsrole.client.screen.ShrineShopScreen.BROOM_PURCHASED = payload.broomPurchased();
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(PlayerVisibilityStatePayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                hiddenPlayerUuids.clear();
                hiddenPlayerUuids.addAll(payload.hiddenPlayerUuids());
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(BeggingRequestPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                Minecraft.getInstance().setScreen(new BeggingScreen(payload.beggarUuid(), payload.beggarName()));
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(org.agmas.pathsrole.network.BowlAlmsOpenPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                Minecraft.getInstance().setScreen(new org.agmas.pathsrole.client.screen.BowlAlmsScreen(
                        payload.shionUuid(), payload.shionName(), payload.bowlPos()));
            });
        });

        AllowItemShowInHand.EVENT.register((player, itemStack, mainHand) -> {
            if (itemStack.is(ModItems.PEEPING_EYE)) {
                return ItemStack.EMPTY;
            }
            return null;
        });
        AllowItemShowInHand.EVENT.register((player, itemStack, mainHand) -> {
            if (itemStack.is(ModItems.SHRINE_DONATION_BOX)) {
                return ItemStack.EMPTY;
            }
            return null;
        });

        WorldRenderEvents.AFTER_TRANSLUCENT.register(BarrierRenderer::render);
        WorldRenderEvents.AFTER_TRANSLUCENT.register(DonationBoxRenderer::render);

        WorldRenderEvents.AFTER_TRANSLUCENT.register(ShrineDonationBoxTextRenderer::render);

        ReimuStabilizationHud.register();
        BountyHunterClientHandler.register();
        WantedPosterItem.openGuiRunner = () -> {
            Minecraft client = Minecraft.getInstance();
            if (client.player == null)
                return;
            client.execute(() -> {
                client.setScreen(new WantedPosterScreen());
            });
        };
        EntityRendererRegistry.register(ModEntities.YIN_YANG_ORB, YinYangOrbRenderer::new);
        EntityRendererRegistry.register(ModEntities.THROWN_FLOWER_DOLL, ThrownFlowerDollRenderer::new);
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.FLOWER_DOLL, RenderType.cutout());
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.BOWL_BLOCK, RenderType.cutout());
        BlockEntityRendererRegistry.register(ModBlockEntities.FLOWER_DOLL, FlowerDollBlockEntityRenderer::new);
        BlockEntityRendererRegistry.register(ModBlockEntities.PLAYER_DOLL, DollBlockRenderer::new);
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.PLAYER_DOLL, new DollItemRenderer());

        // 枯萎穿心改用 GeckoLib：由 SheerHeartEntityModel 直接加载 geo 模型，不再注册原版模型层
        EntityRendererRegistry.register(ModEntities.SHEER_HEART, SheerHeartEntityRenderer::new);

        KeyBindings.init();

        // 枯萎穿心模型的手动调节配置（config/pathsrole/sheer_heart_model.json）
        KeyInputHandler.init();

        KiraHudRenderer.init();
        JosukeHudRenderer.init();
        org.agmas.pathsrole.game.roles.paths.abundance.josuke.JosukeFistPunchHandler.registerClientPrediction();

        registerGKeySkills();

        // ---- 团子（Dango）客户端注册：模型替换渲染 / 粒子实体 / 刀盾 GeckoLib 物品渲染 / Q 键与镜头 tick ----
        // 碎裂（CONCUSSION）期间屏蔽旁观信息：聊天框/Tab 列表/直觉/角色名/时钟
        org.agmas.pathsrole.client.DangoClientIsolationRules.register();
        org.agmas.pathsrole.client.DangoRoleArchiveBridge.register();
        OnRenderRoleName.RENDER_MODEL.register(DangoRenderer::render);
        // 抱着团子的主人：客户端渲染时把双臂抬到身前、略微内合（上游 PlayerPoseRenderRegistry.AFTER_SETUP，原 PlayerModelCarryPoseMixin）
        PlayerPoseRenderRegistry.AFTER_SETUP.register((model, entity, walk, speed, age, yaw, pitch) -> {
            if (!(entity instanceof Player player) || !isCarryingDango(player)) return;
            ModelPart rightArm = model.rightArm;
            ModelPart leftArm = model.leftArm;
            float bob = Mth.sin(age * 0.22F) * 0.04F;
            float lift = -1.18F + bob;
            rightArm.xRot = lift;
            leftArm.xRot = lift;
            rightArm.yRot = 0.0F;
            leftArm.yRot = 0.0F;
            rightArm.zRot = 0.20F;
            leftArm.zRot = -0.20F;
            // 玩家皮肤外层透明涂层（袖子）在 setupAnim 里更早从手臂旧姿态复制过，必须同步抬起才不会有外层垂着
            model.rightSleeve.copyFrom(rightArm);
            model.leftSleeve.copyFrom(leftArm);
        });
        EntityRendererRegistry.register(ModEntities.DANGO_PARTICLE, DangoParticleEntityRenderer::new);
        ClientTickEvents.END_CLIENT_TICK.register(PathsRoleModClient::tickCamera);
        AllowOtherCameraType.EVENT.register((cameraType, player) -> {
            if (!isActiveDango(player)) {
                return AllowOtherCameraType.ReturnCameraType.NO_CHANGE;
            }
            return switch (cameraType) {
                case FIRST_PERSON -> AllowOtherCameraType.ReturnCameraType.FIRST_PERSON;
                case THIRD_PERSON_BACK -> AllowOtherCameraType.ReturnCameraType.THIRD_PERSON_BACK;
                case THIRD_PERSON_FRONT -> AllowOtherCameraType.ReturnCameraType.THIRD_PERSON_FRONT;
            };
        });
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.DANGO_KNIFE,
                new DangoItemGeoRenderer<DangoKnifeItem>(PathsRoleMod.id("dango_knife")));
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.DANGO_SHIELD,
                new DangoItemGeoRenderer<DangoShieldItem>(PathsRoleMod.id("dango_shield")));
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.DANGO_LOCKPICK,
                new DangoItemGeoRenderer<DangoLockpickItem>(PathsRoleMod.id("dango_lockpick")));

        CommonInstinctEvents.ALIVE_COMMON_BEFORE_EVENT.register((self, target, hasInstinct) -> {
            if (target == null) {
                return TrueFalseAndCustomResult.pass();
            }
            if (target instanceof Player) {
                Player targetPlayer = (Player)target;
                if (isPlayerHidden(targetPlayer.getUUID())) {
                    return TrueFalseAndCustomResult.disallow();
                }
                // Role View v2 enforces Reimu's instinct visibility/color server-side via ReimuInstinctVisibility;
                // keep this client fallback using the synced Reimu component (or locally known role) so SRE 5.1 role
                // hiding does not break the magenta killer-instinct highlight.
                if (PathsroleComponents.REIMU_PLAYER_KEY.peek(targetPlayer) != null
                        || (RoleClient.game() != null && RoleClient.game().isRole(targetPlayer, ModRoles.REIMU))) {
                    SRERole selfRole = RoleClient.game() != null ? RoleClient.game().getRole(self) : null;
                    if (selfRole != null && (selfRole.isKillerTeam() || selfRole.isNeutralForKiller() || selfRole.isNeutrals())) {
                        return hasInstinct
                                ? TrueFalseAndCustomResult.custom(REIMU_INSTINCT_COLOR)
                                : TrueFalseAndCustomResult.disallow();
                    }
                    return TrueFalseAndCustomResult.disallow();
                }
            }
            return TrueFalseAndCustomResult.pass();
        });
        CommonInstinctEvents.ALIVE_COMMON_AFTER_EVENT.register((self, target, hasInstinct) -> {
            if (!(target instanceof Player targetPlayer)) {
                return TrueFalseAndCustomResult.pass();
            }
            if (!(self instanceof Player selfPlayer)) {
                return TrueFalseAndCustomResult.pass();
            }
            if (RoleClient.game() == null) {
                return TrueFalseAndCustomResult.pass();
            }
            if (!RoleClient.game().isRole(selfPlayer, ModRoles.BOUNTY_HUNTER)) {
                return TrueFalseAndCustomResult.pass();
            }
            if (!hasInstinct) {
                return TrueFalseAndCustomResult.pass();
            }
            BountyHunterPlayerComponent bhComp = BountyHunterPlayerComponent.KEY.peek(self);
            if (bhComp != null && bhComp.isHunting() && bhComp.getTargetUUID() != null
                    && bhComp.getTargetUUID().equals(targetPlayer.getUUID())) {
                return TrueFalseAndCustomResult.custom(BOUNTY_HUNTER_COLOR);
            }
            SRERole targetRole = RoleClient.game().getRole(targetPlayer);
            if (targetRole != null && targetRole.isKillerTeam()) {
                return TrueFalseAndCustomResult.custom(KILLER_TEAM_COLOR);
            }
            return TrueFalseAndCustomResult.disallow();
        });
        RoleHudRenderCallback.EVENT.register(ModRoles.REIMU.identifier(), (guiGraphics, deltaTracker) -> {
            var client = Minecraft.getInstance();
            if (client == null || client.player == null || client.level == null) {
                return;
            }
            if (RoleClient.game() == null || !RoleClient.game().isRole((Player)client.player, ModRoles.REIMU)) {
                return;
            }
            var reimu = ReimuPlayerComponent.KEY.peek(client.player);
            if (reimu == null || reimu.getCivilianCount() < 0 || reimu.getKillerCount() < 0) return;
            int civilianCount = reimu.getCivilianCount();
            int killerCount = reimu.getKillerCount();
            Font font = Minecraft.getInstance().font;
            if (font == null) {
                return;
            }
            Component text = Component.empty().append(Component.translatable("message.pathsrole.reimu.ratio.civilian").withStyle(ChatFormatting.GREEN)).append(Component.literal(" " + civilianCount + "  ").withStyle(ChatFormatting.GREEN)).append(Component.literal("|  ").withStyle(ChatFormatting.GRAY)).append(Component.translatable("message.pathsrole.reimu.ratio.killer").withStyle(ChatFormatting.RED)).append(Component.literal(" " + killerCount).withStyle(ChatFormatting.RED));
            int x = 10;
            int y = guiGraphics.guiHeight() - 48;
            guiGraphics.drawString(font, text, x, y, 0xFFFFFF, true);
        });
    }

    private static void registerGKeySkills() {
        GKeyRoleSkill.register(ModRoles.KIRA, true, (client, gameWorld) -> {
            ClientPlayNetworking.send(new KiraC2SPacket(new UUID(0, 0), KiraC2SPacket.ACTION_ANCHOR_MARK));
            return true;
        });

        GKeyRoleSkill.register(ModRoles.JOSUKE, true, (client, gameWorld) -> {
            UUID targetUuid = findLookedAtPlayer(client);
            ClientPlayNetworking.send(new JosukeSkillC2SPacket(targetUuid != null ? targetUuid : new UUID(0, 0)));
            return true;
        });
    }

    private static UUID findLookedAtPlayer(Minecraft client) {
        if (client.player == null) {
            return null;
        }
        double range = 6.0;
        Vec3 eyePos = client.player.getEyePosition();
        Vec3 look = client.player.getLookAngle();
        Vec3 targetPos = eyePos.add(look.x * range, look.y * range, look.z * range);
        AABB boundingBox = client.player.getBoundingBox()
            .expandTowards(look.scale(range))
            .inflate(1.0D);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(
            client.player.level(), client.player, eyePos, targetPos, boundingBox,
            entity -> entity instanceof Player && entity != client.player && entity.isAlive());
        if (hit != null && hit.getEntity() instanceof Player target) {
            return target.getUUID();
        }
        return null;
    }

    private static void tickCamera(Minecraft client) {
        // 离开世界/断线时清空缓存，避免用旧 UUID 误判（重进服务器第一 tick 按 Q 被错误拦截）
        if (client == null || client.level == null) {
            CARRIERS.clear();
            FORCED_NO_CULLING.clear();
            CLIENT_CARRIED_BY.clear();
            CLIENT_HELD_BY.clear();
            LAST_PHASE.clear();
            LAST_FORM.clear();
            clientSnapshotReady = false;
            return;
        }
        // 阶段切换检测：变成刀 / 变成盾（READY / HELD）时触发皮肤像素粒子动画
        if (client.level != null) {
            CARRIERS.clear();
            CLIENT_CARRIED_BY.clear();
            CLIENT_HELD_BY.clear();
            Set<UUID> present = new HashSet<>();
            for (AbstractClientPlayer p : client.level.players()) {
                present.add(p.getUUID());
                // 团子（及所有走 DIMENSIONS 钩子的变体）：客户端缓存视线高度不会随服务端 refreshDimensions 同步，
                // 每 tick 比对期望尺寸，不一致就 refreshDimensions()，避免镜头停在正常玩家 1.62 格眼高
                DangoPlayerComponent.refreshClientDimensions(p);
                DangoPlayerComponent c = PathsroleComponents.DANGO_PLAYER_KEY.peek(p);
                // 团子方块 0.5 格、碰撞箱极小：EntityCulling / 原版视锥剔除会把它剔除，表现为第三人称“闪烁”或模型直接消失。
                // 对活着的团子强制 noCulling，离开团子状态后恢复。
                if (c != null && !c.isReleased() && isDangoAppearance(p)) {
                    p.noCulling = true;
                    FORCED_NO_CULLING.add(p.getUUID());
                } else if (FORCED_NO_CULLING.remove(p.getUUID())) {
                    p.noCulling = false;
                }
                if (c == null) {
                    if (LAST_PHASE.remove(p.getUUID()) != null || FORCED_NO_CULLING.remove(p.getUUID())) {
                        LAST_FORM.remove(p.getUUID());
                        DangoRenderer.forgetPlayer(p.getUUID());
                    }
                    continue;
                }
                DangoRenderer.tickPlayerAnim(p);
                int phase = c.getPhase();
                // 注意用外观判定（组件存在即团子）而不是 isActiveDango：客户端角色表会把他人角色隐藏，
                // 若依赖 gameWorld.getRole(p)，主人客户端识别不到怀里团子 → CARRIERS 为空 → 按 Q 放不下团子。
                if (!c.isReleased() && isDangoAppearance(p)) {
                    if (phase == DangoPlayerComponent.PHASE_CARRIED && c.getHolderUuid() != null) {
                        CLIENT_CARRIED_BY.put(c.getHolderUuid(), p.getUUID());
                    } else if (phase == DangoPlayerComponent.PHASE_HELD && c.getHolderUuid() != null) {
                        CLIENT_HELD_BY.put(c.getHolderUuid(), p.getUUID());
                    }
                }
                if (!c.isReleased() && isDangoAppearance(p)
                        && phase == DangoPlayerComponent.PHASE_CARRIED && c.getHolderUuid() != null) {
                    CARRIERS.add(c.getHolderUuid());
                    // 远程玩家（包括抱着团子的主人）看到的被抱团子不做传送包，位置依赖服务端 setPos + 网络同步会落后；
                    // 客户端每 tick 用主人的当前/上一 tick 坐标直接重算团子 xo/x，让模型与主人手臂严格同步。
                    if (p != client.player) {
                        AbstractClientPlayer carrier = null;
                        for (AbstractClientPlayer other : client.level.players()) {
                            if (other.getUUID().equals(c.getHolderUuid())) {
                                carrier = other;
                                break;
                            }
                        }
                        if (carrier != null && carrier != p) {
                            syncCarriedDangoPosition(p, carrier);
                        }
                    }
                }
                Integer prev = LAST_PHASE.put(p.getUUID(), phase);
                Integer prevForm = LAST_FORM.put(p.getUUID(), c.getForm());
                boolean enteredReady = phase == DangoPlayerComponent.PHASE_READY
                        && (prev == null || prev != phase || prevForm == null || prevForm != c.getForm());
                if (enteredReady) {
                    // 刚按下“变成刀/变成盾”或 READY 窗口里切换形态：立即在团子位置播放刀/盾粒子重组动画
                    safeTriggerWeaponPreview(p, c.getForm());
                }
                if (phase == DangoPlayerComponent.PHASE_HELD && prevForm != null && prevForm != c.getForm()) {
                    // 被玩家手持时切换刀/盾形态：同样触发皮肤粒子重组爆发动画
                    DangoRenderer.triggerTransformFx(p.getUUID());
                }
                if (prev != null && prev != phase) {
                    if (phase == DangoPlayerComponent.PHASE_READY || phase == DangoPlayerComponent.PHASE_HELD
                            || phase == DangoPlayerComponent.PHASE_PARTICLE) {
                        DangoRenderer.triggerTransformFx(p.getUUID());
                    }
                    // 进入需要观看的阶段时自动切一次第三人称；之后不再每 tick 强制，团子玩家可按 F5 自由切视角
                    if (client.player != null && client.player.getUUID().equals(p.getUUID())
                            && (phase == DangoPlayerComponent.PHASE_READY
                            || phase == DangoPlayerComponent.PHASE_HELD
                            || phase == DangoPlayerComponent.PHASE_CARRIED
                            || phase == DangoPlayerComponent.PHASE_CONCUSSION)
                            && client.options != null
                            && client.options.getCameraType() == CameraType.FIRST_PERSON) {
                        client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    }
                }
            }
            clientSnapshotReady = true;
            // 清理已离开视野/断线的玩家缓存，避免 LAST_PHASE/LAST_FORM/渲染动画按历史 UUID 无限累积
            for (UUID id : new HashSet<>(LAST_PHASE.keySet())) {
                if (!present.contains(id)) {
                    LAST_PHASE.remove(id);
                    LAST_FORM.remove(id);
                    FORCED_NO_CULLING.remove(id);
                    DangoRenderer.forgetPlayer(id);
                }
            }
        }
        // 碎裂状态倒下期间（学习上游碎裂状态禁言）：T 键打不开聊天栏
        LocalPlayer local = client.player;
        if (local != null && client.screen instanceof ChatScreen) {
            DangoPlayerComponent lc = PathsroleComponents.DANGO_PLAYER_KEY.peek(local);
            if (lc != null && !lc.isReleased() && isActiveDango(local)
                    && lc.getPhase() == DangoPlayerComponent.PHASE_CONCUSSION) {
                client.setScreen(null);
            }
        }
        if (local != null) {
            // 抱着团子的主人：禁止打开任何容器界面（背包/创造背包/箱子等），已打开的也立即关闭
            // 新界面由 DangoClientController.blockScreen 在 Minecraft.setScreen 入口直接拦截（无闪屏），这里只兜底已打开的界面
            if (isCarryingDango(local) && client.screen instanceof AbstractContainerScreen<?>) {
                client.setScreen(null);
            }
            // 团子专用按键（Q 放下/脱离、被抱着时空格挣脱）已改由 DangoClientController.key/button
            // 在 GLFW 按下沿直接发送 DangoKeyPayload（绕过上游对 keyDrop/keyJump 的 consumeClick 屏蔽）。
        }
        lockDangoCamera(client);
    }

    /**
     * 被拿着（HELD）/ 被抱着（CARRIED）时的镜头：
     *  - 只锁位置、完全保留玩家自己的鼠标朝向（自由旋转视角，F5 自由切人称）；
     *  - 用持有者/抱人者的上一 tick 与本 tick 位置（插值坐标）同步本地玩家的 xo/x，镜头随持有者平滑移动不卡顿；
     *  - 被拿着时视点贴在持有者眼睛高度；被抱着时以团子自己（主人身前手上）位置为中心，可自由环顾。
     *  - 清零本地速度/坠落距离，避免客户端重力把镜头往下拽。
     */
    private static void lockDangoCamera(Minecraft client) {
        LocalPlayer self = client.player;
        if (client.level == null || self == null) return;
        DangoPlayerComponent c = PathsroleComponents.DANGO_PLAYER_KEY.peek(self);
        if (c == null || c.isReleased()) return;
        int phase = c.getPhase();
        if (phase != DangoPlayerComponent.PHASE_HELD && phase != DangoPlayerComponent.PHASE_CARRIED) return;
        UUID carrierId = c.getHolderUuid();
        if (carrierId == null) return;
        AbstractClientPlayer carrier = null;
        for (AbstractClientPlayer other : client.level.players()) {
            if (other.getUUID().equals(carrierId)) {
                carrier = other;
                break;
            }
        }
        if (carrier == null || carrier == self) return;

        self.noPhysics = true;
        self.setDeltaMovement(Vec3.ZERO);
        self.fallDistance = 0F;
        if (phase == DangoPlayerComponent.PHASE_HELD) {
            // 视点锁定在持有者眼睛高度（不再被团子 0.5 格的小身板拽到脚底）；自身 old/当前 坐标都匹配持有者插值
            double eyeOffset = carrier.getEyeHeight() - self.getEyeHeight();
            double tx = carrier.getX();
            double ty = carrier.getY() + eyeOffset;
            double tz = carrier.getZ();
            double ox = carrier.xo;
            double oy = carrier.yo + eyeOffset;
            double oz = carrier.zo;
            self.setPos(tx, ty, tz);
            self.xo = ox;
            self.yo = oy;
            self.zo = oz;
        } else {
            // 被抱着：团子在主人身前手上，视角以团子自己的位置为中心，可自由旋转移动（鼠标/人称均不受限）
            Vec3 cur = carriedHandPosition(carrier, false);
            Vec3 prev = carriedHandPosition(carrier, true);
            self.setPos(cur.x, cur.y, cur.z);
            self.xo = prev.x;
            self.yo = prev.y;
            self.zo = prev.z;
        }
    }

    /** 团子被抱着时，在主人身前手上的位置（与 DangoPlayerComponent.tickCarried 服务端公式一致）。 */
    private static Vec3 carriedHandPosition(AbstractClientPlayer carrier, boolean previousTick) {
        double reach = DangoPlayerComponent.carriedReach(carrier.getBbWidth());
        double baseX = previousTick ? carrier.xo : carrier.getX();
        double baseY = previousTick ? carrier.yo : carrier.getY();
        double baseZ = previousTick ? carrier.zo : carrier.getZ();
        double yawDeg = previousTick ? carrier.yBodyRotO : carrier.yBodyRot;
        double yawRad = Math.toRadians(yawDeg);
        double handY = DangoPlayerComponent.carriedHandY(baseY, carrier.getEyeHeight());
        return new Vec3(baseX - Math.sin(yawRad) * reach, handY, baseZ + Math.cos(yawRad) * reach);
    }

    /** 远程被抱团子：客户端本地把位置吸附到主人手部（含上一 tick 坐标用于渲染插值），消除网络延迟。 */
    private static void syncCarriedDangoPosition(AbstractClientPlayer dango, AbstractClientPlayer carrier) {
        Vec3 cur = carriedHandPosition(carrier, false);
        Vec3 prev = carriedHandPosition(carrier, true);
        dango.xo = prev.x;
        dango.yo = prev.y;
        dango.zo = prev.z;
        dango.setPos(cur.x, cur.y, cur.z);
    }

    /** 刀/盾 GeckoLib 预览首次加载做异常兜底：运行中替换 jar 导致类加载失败时不崩客户端。 */
    private static void safeTriggerWeaponPreview(AbstractClientPlayer player, int form) {
        if (weaponPreviewBroken) return;
        try {
            DangoWeaponPreviewRenderer.trigger(player, form);
        } catch (Throwable t) {
            weaponPreviewBroken = true;
            PathsRoleMod.LOGGER.error("DangoWeaponPreviewRenderer 加载/触发失败，已停用刀盾预览（若运行中替换过 jar，请完全重启游戏）", t);
        }
    }
}
