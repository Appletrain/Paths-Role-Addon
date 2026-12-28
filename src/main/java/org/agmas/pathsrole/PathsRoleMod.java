package org.agmas.pathsrole;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.event.OnGameEnd;
import io.wifi.starrailexpress.index.TMMItems;
import io.wifi.starrailexpress.rules.DropRules;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.Vec3;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ShrineSequence;
import org.agmas.pathsrole.command.ClearDonationBoxesCommand;
import org.agmas.pathsrole.command.FlowerDollCommand;
import org.agmas.pathsrole.command.ForceReadyAreaCommand;
import org.agmas.pathsrole.command.ForceSpawnPosCommand;
import org.agmas.pathsrole.command.HiddenRoleCommand;
import org.agmas.pathsrole.command.PigFormCommand;
import org.agmas.pathsrole.command.ShionBowlCommand;
import org.agmas.pathsrole.command.ShionDebtCommand;
import org.agmas.pathsrole.content.block.DonationBoxTickHandler;
import org.agmas.pathsrole.content.entity.FlowerDollExplosionManager;
import org.agmas.pathsrole.content.item.BroomItem;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigFormHelper;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.PeepingEyeEvents;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ReimuShopHandler;

import org.agmas.pathsrole.game.roles.paths.elation.kira.KiraShopHandler;
import org.agmas.pathsrole.game.roles.paths.the_hunt.bountyhunter.BountyHunterShopHandler;
import org.agmas.pathsrole.game.roles.paths.nihility.shion.ShionShopHandler;
import org.agmas.pathsrole.init.ModBlockEntities;
import org.agmas.pathsrole.init.ModBlocks;
import org.agmas.pathsrole.init.ModEntities;
import org.agmas.pathsrole.init.ModItems;
import org.agmas.pathsrole.init.ModModifiers;
import org.agmas.pathsrole.init.ModRoles;
import org.agmas.pathsrole.init.ModSounds;
import org.agmas.pathsrole.util.GameProfileHelper;
import org.agmas.pathsrole.util.PlayerProfileFetcher;
import org.agmas.pathsrole.network.PlayerVisibilityStatePayload;
import org.agmas.pathsrole.network.PacketHandler;
import org.agmas.pathsrole.network.ReimuPacketHandler;
import org.agmas.pathsrole.network.ReimuShieldBreakPacket;
import org.agmas.pathsrole.network.ShrinePurchasePayload;
import org.agmas.pathsrole.network.ShrineFactionSelectPayload;
import org.agmas.pathsrole.network.ShrinePurchaseCountSyncPayload;
import org.agmas.pathsrole.network.WantedPosterSignC2SPacket;
import org.agmas.pathsrole.network.BeggingRequestPayload;
import org.agmas.pathsrole.network.BeggingResponsePayload;
import org.agmas.pathsrole.network.CraftDollPayload;
import org.agmas.pathsrole.util.SkinUrlValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pro.fazeclan.river.stupid_express.constants.SEModifiers;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PathsRoleMod
implements ModInitializer {
    public static final String MOD_ID = "pathsrole";
    public static final Logger LOGGER = LoggerFactory.getLogger("pathsrole");
    public static final boolean SPARKITEM_LOADED = FabricLoader.getInstance().isModLoaded("litte_huaitem");
    private static final ConcurrentHashMap<java.util.UUID, Long> craftCooldowns = new ConcurrentHashMap<>();
    private static final long CRAFT_COOLDOWN_MS = 500;
    private static final ExecutorService CRAFT_EXECUTOR = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "pathsrole-doll-craft");
        thread.setDaemon(true);
        return thread;
    });

    public void onInitialize() {
        LOGGER.info("Paths Role Mod loading...");

        if (SPARKITEM_LOADED) {
            LOGGER.warn("===========================================");
            LOGGER.warn("[PathsRole] 检测到自制玩偶模组旧版本（litte_huaitem）模组已安装！");
            LOGGER.warn("[PathsRole] 两个模组同时存在会导致玩偶功能冲突，可能出现BUG！");
            LOGGER.warn("[PathsRole] 建议移出 litte_huaitem 以确保稳定性。");
            LOGGER.warn("===========================================");
        }
        ModModifiers.init();
        PathsroleComponents.init();
        PathsRules.register();
        org.agmas.pathsrole.compat.HabiCoreTargetGuardCompat.registerServerGuards();
        registerShionConspiratorImmunity();
        org.agmas.pathsrole.content.entity.FlowerDollConfig.load();
        ModBlocks.init();
        ModBlockEntities.init();
        ModItems.init();
        DropRules.canDropItem.add("pathsrole:wanted_poster");
        TMMItems.INVISIBLE_ITEMS.add(ModItems.HUNT_TEMP_SHIELD);
        TMMItems.INVISIBLE_ITEMS.add(ModItems.PEEPING_EYE);
        TMMItems.INVISIBLE_ITEMS.add(ModItems.KIRA_SHEER_HEART_ATTACK);
        TMMItems.INVISIBLE_ITEMS.add(ModItems.DETONATE_BUTTON);
        ModEntities.init();
        ModSounds.init();
        ReimuShopHandler.init();
        ReimuPacketHandler.register();
        PacketHandler.register();
        org.agmas.pathsrole.network.DangoKeyPayload.register();
        PayloadTypeRegistry.playS2C().register(ReimuShieldBreakPacket.ID, ReimuShieldBreakPacket.CODEC);
        PayloadTypeRegistry.playS2C().register(ShrinePurchaseCountSyncPayload.ID, ShrinePurchaseCountSyncPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(PlayerVisibilityStatePayload.ID, PlayerVisibilityStatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BeggingRequestPayload.ID, BeggingRequestPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(BeggingResponsePayload.TYPE, BeggingResponsePayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(BeggingResponsePayload.TYPE, BeggingResponsePayload::handle);
        PayloadTypeRegistry.playS2C().register(org.agmas.pathsrole.network.BowlAlmsOpenPayload.ID, org.agmas.pathsrole.network.BowlAlmsOpenPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(org.agmas.pathsrole.network.BowlAlmsDonatePayload.TYPE, org.agmas.pathsrole.network.BowlAlmsDonatePayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(org.agmas.pathsrole.network.BowlAlmsDonatePayload.TYPE, org.agmas.pathsrole.network.BowlAlmsDonatePayload::handle);
        PayloadTypeRegistry.playC2S().register(WantedPosterSignC2SPacket.TYPE, WantedPosterSignC2SPacket.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(WantedPosterSignC2SPacket.TYPE, WantedPosterSignC2SPacket::handle);
        PayloadTypeRegistry.playC2S().register(ShrinePurchasePayload.ID, ShrinePurchasePayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ShrinePurchasePayload.ID, ShrinePurchasePayload::handle);
        PayloadTypeRegistry.playC2S().register(ShrineFactionSelectPayload.ID, ShrineFactionSelectPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ShrineFactionSelectPayload.ID, ShrineFactionSelectPayload::handle);
        PayloadTypeRegistry.playC2S().register(CraftDollPayload.TYPE, CraftDollPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(CraftDollPayload.TYPE, (payload, context) -> {
            var server = context.server();
            if (server == null || !server.isRunning()) return;

            String playerName = payload.playerName();
            if (!SkinUrlValidator.isValidPlayerName(playerName)) return;

            float[] boneData = payload.boneData();
            String hatItemId = payload.hatItemId();
            float[] hatTransform = payload.hatTransform();
            String handItemId = payload.handItemId();
            float[] handTransform = payload.handTransform();

            server.execute(() -> {
                var player = context.player();
                if (player == null || !server.isRunning()) return;
                if (player.isRemoved() || player.hasDisconnected()
                        || !player.isAlive() || player.isSpectator()) {
                    return;
                }

                long now = System.currentTimeMillis();
                Long last = craftCooldowns.get(player.getUUID());
                if (last != null && now - last < CRAFT_COOLDOWN_MS) {
                    return;
                }

                // 在服务端主线程上安全检查并当场扣除玩偶券，杜绝跨线程读写背包
                boolean freeCraft = hasItem(player, ModItems.DOLL_CRAFT_TABLET);
                if (!freeCraft) {
                    ItemStack coupon = findItem(player, ModItems.HUAHUA_DOLL_COUPON);
                    if (coupon == null) {
                        player.displayClientMessage(
                                Component.translatable("message.pathsrole.doll_craft.no_coupon"), true);
                        return;
                    }
                    coupon.shrink(1);
                }
                craftCooldowns.put(player.getUUID(), now);
                final boolean couponPaid = !freeCraft;

                ServerPlayer targetPlayer = server.getPlayerList().getPlayerByName(playerName);
                var onlineProfile = targetPlayer != null ? targetPlayer.getGameProfile() : null;
                String existingOnlineSkinUrl = onlineProfile != null
                        ? GameProfileHelper.extractSkinUrl(onlineProfile)
                        : null;

                java.util.concurrent.CompletableFuture.runAsync(() -> {
                    var resolvedProfile = onlineProfile;
                    if (resolvedProfile == null || !resolvedProfile.getProperties().containsKey("textures")) {
                        var fetched = PlayerProfileFetcher.fetchGameProfile(playerName);
                        if (fetched != null && (resolvedProfile == null || fetched.getProperties().containsKey("textures"))) {
                            resolvedProfile = fetched;
                        }
                    }
                    final var finalProfile = resolvedProfile;

                    String skinUrl = existingOnlineSkinUrl;
                    if (skinUrl == null && finalProfile != null) {
                        skinUrl = GameProfileHelper.extractSkinUrl(finalProfile);
                    }
                    final String finalSkinUrl = SkinUrlValidator.isValidSkinTextureUrl(skinUrl) ? skinUrl : null;

                    if (!server.isRunning()) {
                        return;
                    }

                    server.execute(() -> {
                        boolean delivered = false;
                        try {
                            if (!server.isRunning()) return;
                            if (player.hasDisconnected() || player.isRemoved()) return;
                            if (!player.isAlive() || player.isSpectator()) return;

                            ItemStack doll = new ItemStack(ModItems.PLAYER_DOLL);
                            if (doll.isEmpty()) return;

                            GameProfileHelper.savePlayerInfoToStack(doll, playerName, finalProfile);

                            CustomData existingCustomData = doll.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
                            CompoundTag tag = existingCustomData != null ? existingCustomData.copyTag() : new CompoundTag();
                            if (tag == null) {
                                tag = new CompoundTag();
                            }

                            if (finalSkinUrl != null) {
                                tag.putString("SkinUrl", finalSkinUrl);
                            }

                            if (boneData != null && boneData.length > 0 && boneData.length <= 30) {
                                CompoundTag poses = new CompoundTag();
                                for (int i = 0; i < boneData.length; i++) {
                                    float v = boneData[i];
                                    if (Float.isNaN(v) || Float.isInfinite(v)) v = 0f;
                                    v = net.minecraft.util.Mth.clamp(v, -1000f, 1000f);
                                    poses.putFloat("b" + i, v);
                                }
                                tag.put("Poses", poses);
                            }

                            if (hatItemId != null && !hatItemId.isEmpty() && hatItemId.length() <= 256
                                    && ResourceLocation.tryParse(hatItemId) != null) {
                                tag.putString("HatItem", hatItemId);
                                if (hatTransform != null && hatTransform.length >= 6) {
                                    CompoundTag ht = writeTransformTag(hatTransform);
                                    if (ht != null) tag.put("HatTransform", ht);
                                }
                            }
                            if (handItemId != null && !handItemId.isEmpty() && handItemId.length() <= 256
                                    && ResourceLocation.tryParse(handItemId) != null) {
                                tag.putString("HandItem", handItemId);
                                if (handTransform != null && handTransform.length >= 6) {
                                    CompoundTag ht = writeTransformTag(handTransform);
                                    if (ht != null) tag.put("HandTransform", ht);
                                }
                            }

                            doll.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));

                            if (!player.getInventory().add(doll)) {
                                player.drop(doll, false);
                            }
                            delivered = true;
                            player.displayClientMessage(Component.translatable("message.pathsrole.doll_craft.success", playerName), false);
                        } catch (Exception e) {
                            LOGGER.error("Failed to craft doll for player {}", playerName, e);
                        } finally {
                            if (couponPaid && !delivered) {
                                refundDollCoupon(player);
                            }
                        }
                    });
                }, CRAFT_EXECUTOR);
            });
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server == null || !server.isRunning()) return;
            FlowerDollExplosionManager.tick(server);
            PigFormHelper.tickAll(server);
            if (server.getTickCount() % 1200 == 0) {
                cleanupCraftCooldowns();
            }
        });
        OnGameEnd.EVENT.register((serverLevel, gameWorldComponent) -> {
            if (serverLevel == null || gameWorldComponent == null) return;
            FlowerDollExplosionManager.onGameEnd(serverLevel);
            org.agmas.pathsrole.api.PlayerVisibilityAPI.clearAllAndSync(serverLevel.getServer());
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            org.agmas.pathsrole.api.PlayerVisibilityAPI.clearAll();
            craftCooldowns.clear();
            PlayerProfileFetcher.clearCache();
            org.agmas.pathsrole.util.ForcedSpawnPosStorage.clear();
            org.agmas.pathsrole.util.ForcedReadyAreaStorage.clear();
        });
        FlowerDollExplosionManager.registerEvents();
        org.agmas.pathsrole.content.item.TargetRevolverItem.registerEvents();
        KiraShopHandler.init();
        BountyHunterShopHandler.init();
        ShionShopHandler.init();
        ClearDonationBoxesCommand.register();
        FlowerDollCommand.register();
        ForceReadyAreaCommand.register();
        ForceSpawnPosCommand.register();
        HiddenRoleCommand.register();
        PigFormCommand.register();
        ShionBowlCommand.register();
        ShionDebtCommand.register();

        DonationBoxTickHandler.register();
        PeepingEyeEvents.init();
        ShrineSequence.registerEvents();
        excludeFromLoversModifier();
        registerBroomAttack();
        registerSparkitemWarning();
        LOGGER.info("Paths Role Mod loaded!");
    }

    /**
     * 紫苑不被阴谋家（noellesroles:conspirator）猜测：
     * - 注册受保护职业：猜职业列表与服务端校验都不允许选择“紫苑”这个职业；
     * - 注册目标拦截（仅阴谋家 → 紫苑）：阴谋家不能把紫苑选为猜测目标；
     * - 客户端名单过滤见 PathsPresentation（阴谋家选人界面不显示紫苑）。
     */
    private static void registerShionConspiratorImmunity() {
        io.wifi.starrailexpress.api.TargetSelectionFilter.registerProtectedRolePredicate(
                roleId -> ModRoles.SHION_ID.equals(roleId));
        final ResourceLocation conspiratorId = ResourceLocation.fromNamespaceAndPath("noellesroles", "conspirator");
        io.wifi.starrailexpress.api.TargetSelectionFilter.registerServerTargetBlocker((caster, targetUuid) -> {
            if (caster == null || targetUuid == null || caster.level() == null) {
                return false;
            }
            io.wifi.starrailexpress.cca.SREGameWorldComponent gameWorld =
                    io.wifi.starrailexpress.cca.SREGameWorldComponent.KEY.getNullable(caster.level());
            if (gameWorld == null) {
                return false;
            }
            io.wifi.starrailexpress.api.SRERole casterRole = gameWorld.getRole(caster);
            if (casterRole == null || !conspiratorId.equals(casterRole.identifier())) {
                return false;
            }
            Player target = caster.level().getPlayerByUUID(targetUuid);
            return target != null && gameWorld.isRole(target, ModRoles.SHION);
        });
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private static CompoundTag writeTransformTag(float[] transform) {
        if (transform == null || transform.length < 6) return null;
        CompoundTag ht = new CompoundTag();
        for (int i = 0; i < 6; i++) {
            float v = transform[i];
            if (Float.isNaN(v) || Float.isInfinite(v)) v = 0f;
            v = net.minecraft.util.Mth.clamp(v, -1000f, 1000f);
            switch (i) {
                case 0 -> ht.putFloat("rx", v);
                case 1 -> ht.putFloat("ry", v);
                case 2 -> ht.putFloat("rz", v);
                case 3 -> ht.putFloat("px", v);
                case 4 -> ht.putFloat("py", v);
                case 5 -> ht.putFloat("pz", v);
            }
        }
        return ht;
    }

    private static void cleanupCraftCooldowns() {
        long threshold = System.currentTimeMillis() - CRAFT_COOLDOWN_MS;
        craftCooldowns.values().removeIf(v -> v == null || v < threshold);
    }

    private static boolean hasItem(ServerPlayer player, net.minecraft.world.item.Item item) {
        return findItem(player, item) != null;
    }

    private static ItemStack findItem(ServerPlayer player, net.minecraft.world.item.Item item) {
        if (player == null || item == null) return null;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack != null && !stack.isEmpty() && stack.getItem() == item) {
                return stack;
            }
        }
        return null;
    }

    private static void refundDollCoupon(ServerPlayer player) {
        if (player == null || player.hasDisconnected() || player.isRemoved()) return;
        ItemStack coupon = new ItemStack(ModItems.HUAHUA_DOLL_COUPON);
        if (!player.getInventory().add(coupon)) {
            player.drop(coupon, false);
        }
    }

    private static void registerSparkitemWarning() {
        if (!SPARKITEM_LOADED) return;
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (handler == null || server == null) return;
            var player = handler.getPlayer();
            if (player != null) {
                server.execute(() -> {
                    if (!server.isRunning()) return;
                    player.displayClientMessage(
                        Component.literal("§c§l[§ePathsRole§c§l] §c⚠ 警告：检测到自制玩偶模组旧版本（litte_huaitem）模组已安装！")
                            .append(Component.literal("\n§7两个模组的玩偶功能会相互冲突，可能导致物品丢失、渲染错误等问题。"))
                            .append(Component.literal("\n§7建议联系服主移出 litte_huaitem 模组。")),
                        false
                    );
                });
            }
        });
    }

    private static void excludeFromLoversModifier() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            if (SEModifiers.LOVERS != null && SEModifiers.LOVERS.cannotBeAppliedTo != null) {
                SEModifiers.LOVERS.cannotBeAppliedTo.add(ModRoles.REIMU);
                LOGGER.info("已将灵梦加入恋人修饰符的排除名单");
            } else {
                LOGGER.warn("恋人修饰符不存在或无法排除灵梦，可能模组加载顺序异常");
            }
        });
    }

    private static void registerBroomAttack() {
        AttackEntityCallback.EVENT.register((player, level, hand, target, hitResult) -> {
            if (player == null || level == null) return InteractionResult.PASS;
            if (level.isClientSide()) {
                return InteractionResult.PASS;
            }
            if (!(player.getItemInHand(hand).getItem() instanceof BroomItem)) {
                return InteractionResult.PASS;
            }
            if (player.getCooldowns().isOnCooldown(ModItems.BROOM)) {
                return InteractionResult.PASS;
            }
            // 对局外 / 死亡旁观 / 安全时间内不许用扫帚击飞别人
            io.wifi.starrailexpress.cca.SREGameWorldComponent broomGame =
                    io.wifi.starrailexpress.cca.SREGameWorldComponent.KEY.getNullable(level);
            if (broomGame == null || !broomGame.isRunning()) {
                return InteractionResult.PASS;
            }
            if (!PlayerParticipation.isActive(player)) {
                return InteractionResult.PASS;
            }
            if (player.hasEffect(org.agmas.noellesroles.init.ModEffects.SAFE_TIME)) {
                return InteractionResult.PASS;
            }
            Vec3 lookDir = player.getLookAngle().normalize();
            Vec3 eyePos = player.getEyePosition();
            boolean hitAny = false;
            for (Player other : level.players()) {
                if (other == player || other.isSpectator() || !other.isAlive()) {
                    continue;
                }
                // 安全时间内、结界里的玩家不能被扫帚推走
                if (other.hasEffect(org.agmas.noellesroles.init.ModEffects.SAFE_TIME)) {
                    continue;
                }
                if (org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ReimuPlayerComponent.isPlayerInBarrier(other)) {
                    continue;
                }
                Vec3 toOther = other.getEyePosition().subtract(eyePos);
                double dist = toOther.length();
                if (dist > 4.0) {
                    continue;
                }
                if (!player.hasLineOfSight(other)) {
                    continue;
                }
                toOther = toOther.normalize();
                double dot = toOther.dot(lookDir);
                // 玩家视角前方 180° 范围 (dot >= 0)
                if (dot < 0.0) {
                    continue;
                }
                // 将该玩家击飞
                Vec3 pushDir = other.position().subtract(player.position()).normalize().multiply(2.5, 1.2, 2.5);
                other.setDeltaMovement(pushDir);
                other.hurtMarked = true;
                hitAny = true;
            }
            if (hitAny) {
                player.getCooldowns().addCooldown(ModItems.BROOM, 20);
                player.getItemInHand(hand).hurtAndBreak(1, player,
                        hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
    }
}
