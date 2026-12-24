package org.agmas.pathsrole;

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

    /**
     * 检查指定玩家是否被当前客户端隐藏（受 {@link org.agmas.pathsrole.api.PlayerVisibilityAPI} 控制）。
     */
    public static boolean isPlayerHidden(UUID playerUuid) {
        return hiddenPlayerUuids.contains(playerUuid);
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
}
