package org.agmas.pathsrole.game.roles.paths.nihility.shion;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;

import io.wifi.starrailexpress.api.RoleSkill;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.AreasWorldComponent;
import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.event.AfterShieldAllowPlayerDeath;
import io.wifi.starrailexpress.event.AfterShieldAllowPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.AllowGameEnd;
import io.wifi.starrailexpress.event.AllowPlayerDeath;
import io.wifi.starrailexpress.event.AllowPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.OnGameEnd;
import io.wifi.starrailexpress.event.OnGameStarted;
import io.wifi.starrailexpress.event.OnGameTrueStarted;
import io.wifi.starrailexpress.event.OnPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.ShouldGiveKillerBalance;
import io.wifi.starrailexpress.util.TrueFalseResult;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.index.TMMItems;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.state.BlockState;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import org.agmas.harpymodloader.component.WorldModifierComponent;
import org.agmas.harpymodloader.events.*;
import org.agmas.noellesroles.commands.BroadcastCommand;
import org.agmas.noellesroles.game.modifier.NRModifiers;
import org.agmas.noellesroles.utils.RoleUtils;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.init.ModItems;
import org.agmas.pathsrole.init.ModBlocks;
import org.agmas.pathsrole.init.ModRoles;
import org.agmas.pathsrole.network.BeggingRequestPayload;
import pro.fazeclan.river.stupid_express.constants.SEModifiers;

public class ShionEvents {

    public static void registerEvents() {
        ShionEvents.registerSkills();

        // ============================================================
        //  角色分配
        // ============================================================
        ModdedRoleAssigned.EVENT.register((player, role) -> {
            if (role.identifier().equals(ModRoles.SHION_ID)) {
                player.addItem(ModItems.BEGGING_BOWL.getDefaultInstance());

                if (player.getInventory() != null && player.getInventory().armor != null
                        && !player.getInventory().armor.get(3).isEmpty()) {
                    player.getInventory().armor.set(3, ItemStack.EMPTY);
                }

                ShionPlayerComponent comp = PathsroleComponents.getShionComponent(player);
                if (comp != null) {
                    int playerCount = player.level().players().size();
                    int target = playerCount * 50 / 3;
                    comp.setDebtTarget(target);
                }
            }
        });

        ModdedRoleRemoved.EVENT.register((player, role) -> {
            if (role.identifier().equals(ModRoles.SHION_ID)) {
                ShionPlayerComponent comp = PathsroleComponents.getShionComponent(player);
                if (comp != null && comp.isSitting()) {
                    BlockPos bowlPos = comp.getPlacedBowlPos();
                    if (bowlPos != null
                            && player.level().getBlockState(bowlPos).is(ModBlocks.BOWL_BLOCK)) {
                        player.level().removeBlock(bowlPos, false);
                    }
                    comp.stopBowlSitting();
                    player.setPose(net.minecraft.world.entity.Pose.STANDING);
                    player.removeEffect(MobEffects.GLOWING);
                    if (player instanceof ServerPlayer sp) {
                        sp.displayClientMessage(
                                Component.translatable("message.pathsrole.shion.bowl_end")
                                        .withStyle(ChatFormatting.GOLD),
                                true);
                    }
                }
            }
        });

        // ============================================================
        //  游戏初始化
        // ============================================================
        GameInitializeEvent.EVENT.register((level, gameWorldComponent, readyPlayerList) -> {
            for (ServerPlayer sp : level.players()) {
                ShionPlayerComponent comp = PathsroleComponents.getShionComponent(sp);
                if (comp == null) continue;
                comp.init();
                int playerCount = level.players().size();
                int target = playerCount * 50 / 3;
                comp.setDebtTarget(target);
            }
        });

        // ============================================================
        //  游戏正式开始 —— 分配诅咒/羽毛修饰符
        //  放在 OnGameStarted（assignModifiers 之后）确保不被清除
        // ============================================================
        OnGameStarted.EVENT.register((serverLevel) -> {
            WorldModifierComponent wmc = WorldModifierComponent.KEY.get(serverLevel);
            if (wmc == null) return;

            SREGameWorldComponent gw = SREGameWorldComponent.KEY.get(serverLevel);
            if (gw == null || !gw.isRunning()) return;

            for (ServerPlayer p : serverLevel.players()) {
                if (gw.isRole(p, ModRoles.SHION)) {
                    wmc.addModifier(p.getUUID(), SEModifiers.CURSED, false);
                    wmc.addModifier(p.getUUID(), SEModifiers.FEATHER, false);
                    wmc.addModifier(p.getUUID(), NRModifiers.TAXED, false);
                    // 上游的诅咒是 CursedComponent 驱动的，只写 WorldModifierComponent 是个空壳
                    try {
                        var cursed = pro.fazeclan.river.stupid_express.modifier.cursed.cca.CursedComponent.KEY.get(p);
                        if (cursed != null && !cursed.isCursed()) {
                            cursed.setCursed(p.getUUID());
                            cursed.sync();
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            wmc.sync();
        });

        

        // ============================================================
        //  玩家重置
        // ============================================================
        ResetPlayerEvent.EVENT.register(player -> {
            ShionPlayerComponent comp = PathsroleComponents.getShionComponent(player);
            if (comp != null) {
                comp.clear();
            }
        });

        // ============================================================
        //  玩家断开连接 —— 清理碗坐状态
        // ============================================================
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer sp = handler.getPlayer();
            ShionPlayerComponent comp = PathsroleComponents.getShionComponent(sp);
            if (comp != null && comp.isSitting()) {
                comp.exitBowlSitting(true);
                GameUtils.teleportBackToRoom(sp);
            }
        });

        // ============================================================
        //  游戏结束
        // ============================================================
        OnGameEnd.EVENT.register((level, gameWorldComponent) -> {
            for (ServerPlayer sp : level.players()) {
                ShionPlayerComponent comp = PathsroleComponents.getShionComponent(sp);
                if (comp == null) continue;
                if (comp.isSitting()) {
                    comp.exitBowlSitting(true);
                    GameUtils.teleportBackToRoom(sp);
                }
            }
        });

        // ============================================================
        //  死亡事件 —— 诅咒转移
        // ============================================================
        OnPlayerDeathWithKiller.EVENT.register((player, killer, deathReason) -> {
            if (player.level().isClientSide()) return;

            SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(player.level());
            if (gameWorld == null || !gameWorld.isRunning()) return;
            if (!gameWorld.isRole(player, ModRoles.SHION)) return;

            WorldModifierComponent wmc = WorldModifierComponent.KEY.get(player.level());
            if (wmc == null) return;

            if (killer instanceof ServerPlayer sk) {
                wmc.addModifier(sk.getUUID(), SEModifiers.CURSED);
                wmc.sync();
                // 真正让诅咒生效的是 CursedComponent，光加修饰符没有任何效果
                try {
                    var cursed = pro.fazeclan.river.stupid_express.modifier.cursed.cca.CursedComponent.KEY.get(sk);
                    if (cursed != null && !cursed.isCursed()) {
                        cursed.setCursed(sk.getUUID());
                        cursed.sync();
                    }
                } catch (Throwable ignored) {
                }
                sk.displayClientMessage(
                        Component.translatable("message.pathsrole.shion.curse_transfer")
                                .withStyle(ChatFormatting.DARK_PURPLE),
                        true);
            }

            if (killer instanceof ServerPlayer sk2
                    && gameWorld.getRole(sk2) != null && gameWorld.getRole(sk2).isInnocent()) {
                for (ServerPlayer p : ((ServerLevel) player.level()).players()) {
                    if (gameWorld.getRole(p) != null && gameWorld.getRole(p).isKillerTeam()) {
                        SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(p);
                        if (shop != null) {
                            shop.award(100, LedgerCategory.MODIFIER_EFFECT);
                            shop.sync();
                            p.displayClientMessage(
                                    Component.translatable("message.pathsrole.shion.killer_bounty")
                                            .withStyle(ChatFormatting.GOLD),
                                    true);
                        }
                    }
                }
            }

            if (player instanceof ServerPlayer sp) {
                sp.displayClientMessage(
                        Component.translatable("message.pathsrole.shion.no_kill_reward")
                                .withStyle(ChatFormatting.GRAY),
                        true);
            }
        });

        // ============================================================
        //  乞讨交互 —— 手持乞讨之碗右键玩家
        // ============================================================
        UseEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
            if (level.isClientSide()) return InteractionResult.PASS;
            if (!(player instanceof ServerPlayer shion)) return InteractionResult.PASS;
            if (!(entity instanceof Player target)) return InteractionResult.PASS;
            if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;

            SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
            if (gameWorld == null || !gameWorld.isRunning()) return InteractionResult.PASS;
            if (!gameWorld.isRole(shion, ModRoles.SHION)) return InteractionResult.PASS;

            if (!PlayerParticipation.isActive(shion)
                    || shion.hasEffect(org.agmas.noellesroles.init.ModEffects.SKILL_BANED)) {
                return InteractionResult.PASS;
            }

            ShionPlayerComponent comp = PathsroleComponents.getShionComponent(shion);
            if (comp == null) return InteractionResult.PASS;

            if (!comp.isSitting() && !shion.getMainHandItem().is(ModItems.BEGGING_BOWL)) return InteractionResult.PASS;
            if (comp.isSitting() && shion.distanceToSqr(target) > 64.0) return InteractionResult.PASS;

            if (shion == target) {
                shion.displayClientMessage(
                        Component.translatable("message.pathsrole.shion.no_self_beg")
                                .withStyle(ChatFormatting.RED),
                        true);
                return InteractionResult.FAIL;
            }


            if (comp.isSitting()) {
                if (comp.isBegPendingForTarget(target.getUUID())) {
                    shion.displayClientMessage(
                            Component.translatable("message.pathsrole.shion.beg_already_waiting")
                                    .withStyle(ChatFormatting.RED),
                            true);
                    return InteractionResult.FAIL;
                }
            } else {
                if (comp.getBegTarget() != null) {
                    shion.displayClientMessage(
                            Component.translatable("message.pathsrole.shion.beg_already_waiting")
                                    .withStyle(ChatFormatting.RED),
                            true);
                    return InteractionResult.FAIL;
                }
            }

            if (!comp.canBegTarget(target.getUUID())) {
                int perPlayerCd = comp.getPerPlayerBegCooldown(target.getUUID());
                if (perPlayerCd > 0) {
                    int remaining = perPlayerCd / 20;
                    shion.displayClientMessage(
                            Component.translatable("message.pathsrole.shion.beg_cooldown", remaining)
                                    .withStyle(ChatFormatting.RED),
                            true);
                } else {
                    int remaining = comp.getBegCooldown() / 20;
                    shion.displayClientMessage(
                            Component.translatable("message.pathsrole.shion.beg_cooldown", remaining)
                                    .withStyle(ChatFormatting.RED),
                            true);
                }
                return InteractionResult.FAIL;
            }

            if (!PlayerParticipation.isActive(target)) return InteractionResult.PASS;

            comp.setBegPendingTarget(target.getUUID());

            BeggingRequestPayload payload = new BeggingRequestPayload(
                    shion.getUUID(), shion.getName().getString());
            ServerPlayNetworking.send((ServerPlayer) target, payload);

            shion.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.beg_sent",
                                    target.getName().getString())
                            .withStyle(ChatFormatting.GOLD),
                    true);

            return InteractionResult.FAIL;
        });

        // ============================================================
        //  掉落物过滤 —— 无法捡起非碗物品
        // ============================================================
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            // 坐碗时无敌 —— 参考神社免疫写法
            if (entity.level().isClientSide()) return true;
            if (entity instanceof Player player && isSittingShion(player)) return false;
            if (source.getDirectEntity() instanceof Player atk && isSittingShion(atk)) return false;
            if (source.getEntity() instanceof Player src && isSittingShion(src)) return false;
            return true;
        });

        // ============================================================
        //  攻击限制 —— 他人无法攻击坐碗紫菀（参考神社免疫写法）
        // ============================================================
        AttackEntityCallback.EVENT.register((player, level, hand, target, hitResult) -> {
            if (level.isClientSide()) return InteractionResult.PASS;

            if (target instanceof Player targetPlayer) {
                ShionPlayerComponent comp = PathsroleComponents.getShionComponent(targetPlayer);
                if (comp != null && comp.isSitting()) {
                    return InteractionResult.FAIL;
                }
            }
            return InteractionResult.PASS;
        });

        // ============================================================
        //  击杀紫菀无金币奖励
        // ============================================================
        ShouldGiveKillerBalance.EVENT.register((victim, killer, deathReason) -> {
            if (victim == null) return TrueFalseResult.PASS;
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(victim.level());
            if (game == null) return TrueFalseResult.PASS;
            if (game.isRole(victim, ModRoles.SHION)) {
                return TrueFalseResult.FALSE;
            }
            return TrueFalseResult.PASS;
        });

        // —— 创造模式测试：手持碗右键直接坐下 ——
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide()) return InteractionResultHolder.pass(player.getItemInHand(hand));
            if (!(player instanceof ServerPlayer sp)) return InteractionResultHolder.pass(player.getItemInHand(hand));
            if (!sp.isCreative()) return InteractionResultHolder.pass(player.getItemInHand(hand));
            if (!sp.getMainHandItem().is(ModItems.BOWL)) return InteractionResultHolder.pass(player.getItemInHand(hand));
            placeBowl(sp);
            return InteractionResultHolder.success(player.getItemInHand(hand));
        });

        // 每 40 tick 清理紫菀头盔槽，防止 HabiTrain 帽子重新应用
        ServerTickEvents.START_SERVER_TICK.register(server -> {
            if (server == null || server.getTickCount() % 40 != 0) return;
            var players = server.getPlayerList();
            if (players == null) return;
            for (ServerPlayer p : players.getPlayers()) {
                if (p == null) continue;
                SREGameWorldComponent gw = SREGameWorldComponent.KEY.get(p.level());
                if (gw == null || !gw.isRunning()) continue;
                if (!gw.isRole(p, ModRoles.SHION)) continue;
                if (p.getInventory() == null || p.getInventory().armor == null) continue;
                if (!p.getInventory().armor.get(3).isEmpty()) {
                    p.getInventory().armor.set(3, ItemStack.EMPTY);
                }
            }
        });

        // ============================================================
        //  1% 庇护（施舍者）—— 对齐主模组「算命大师」的保命效果
        // ============================================================
        AllowPlayerDeath.EVENT.register((player, deathReason) -> {
            if (player == null || player.level() == null || player.level().isClientSide() || deathReason == null) {
                return true;
            }
            // 与算命大师一致：掉车 / AFK / 枪杀无辜 不吃庇护
            if (deathReason.equals(io.wifi.starrailexpress.game.GameConstants.DeathReasons.FELL_OUT_OF_TRAIN)
                    || deathReason.getPath().equals("death_afk")
                    || deathReason.getPath().equals("shot_innocent")) {
                return true;
            }
            SREGameWorldComponent shelterWorld = SREGameWorldComponent.KEY.get(player.level());
            if (shelterWorld == null || !shelterWorld.isRunning()) {
                return true;
            }
            for (ServerPlayer shion : ((ServerLevel) player.level()).players()) {
                if (!shelterWorld.isRole(shion, ModRoles.SHION)
                        || !PlayerParticipation.isActive(shion)) {
                    continue;
                }
                ShionPlayerComponent comp = PathsroleComponents.getShionComponent(shion);
                if (comp == null || comp.getShelterTicks() <= 0
                        || !player.getUUID().equals(comp.getShelteredPlayer())) {
                    continue;
                }
                // 消耗这次庇护：免死一次 + 传送到紫苑身边
                comp.setShelteredPlayer(null);
                comp.setShelterTicks(0);
                comp.sync();
                player.removeEffect(MobEffects.GLOWING);
                if (player instanceof ServerPlayer savedPlayer) {
                    savedPlayer.teleportTo(shion.getX(), shion.getY(), shion.getZ());
                    savedPlayer.displayClientMessage(
                            Component.translatable("message.pathsrole.shion.shelter_saved_self")
                                    .withStyle(ChatFormatting.LIGHT_PURPLE),
                            true);
                }
                shion.displayClientMessage(
                        Component.translatable("message.pathsrole.shion.shelter_saved_shion", player.getName())
                                .withStyle(ChatFormatting.LIGHT_PURPLE),
                        true);
                return false;
            }
            return true;
        });

        // ============================================================
        //  坐碗时无敌 —— 覆盖所有死亡路径
        // ============================================================

        AllowPlayerDeath.EVENT.register((player, deathReason) ->
                !isSittingShion(player) || isSittingBypassReason(deathReason));

        AllowPlayerDeathWithKiller.EVENT.register((player, killer, deathReason) ->
                !isSittingShion(player) || isSittingBypassReason(deathReason));

        AfterShieldAllowPlayerDeath.EVENT.register((player, deathReason) ->
                !isSittingShion(player) || isSittingBypassReason(deathReason));

        AfterShieldAllowPlayerDeathWithKiller.EVENT.register((player, killer, deathReason) ->
                !isSittingShion(player) || isSittingBypassReason(deathReason));

        // 坐碗时不能主动打人：原来只拦了「紫苑作为受害者」，她坐着还能打别人
        AttackEntityCallback.EVENT.register((player, level, hand, target, hitResult) -> {
            if (level.isClientSide() || player == null) {
                return InteractionResult.PASS;
            }
            if (isSittingShion(player) && target instanceof Player) {
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
    }

    /** 坐碗时的无敌不覆盖掉出列车/亡命徒结局，否则会卡在虚空里 */
    private static boolean isSittingBypassReason(net.minecraft.resources.ResourceLocation reason) {
        if (reason == null) {
            return false;
        }
        String path = reason.getPath();
        return path.equals(io.wifi.starrailexpress.game.GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.getPath())
                || path.equals(io.wifi.starrailexpress.game.GameConstants.DeathReasons.LOOSE_END.getPath());
    }

    // ============================================================
    //  技能注册
    // ============================================================

    public static void registerSkills() {
        RoleSkill.register(ModRoles.SHION,
                new RoleSkill.Definition[]{
                        RoleSkill.skill(PathsRoleMod.id("shion_bowl_sit"), "skill.pathsrole.shion_bowl_sit", context -> {
                            ServerPlayer player = context.player();
                            ShionPlayerComponent comp = PathsroleComponents.getShionComponent(player);
                            if (comp != null && comp.isSitting()) {
                                BlockPos bowlPos = comp.getPlacedBowlPos();
                                if (bowlPos != null && player.level().getBlockState(bowlPos)
                                        .is(ModBlocks.BOWL_BLOCK)) {
                                    player.level().removeBlock(bowlPos, false);
                                }
                                comp.stopBowlSitting();
                                player.setPose(net.minecraft.world.entity.Pose.STANDING);
                                player.removeEffect(net.minecraft.world.effect.MobEffects.GLOWING);
                                player.displayClientMessage(
                                        Component.translatable("message.pathsrole.shion.bowl_end")
                                                .withStyle(ChatFormatting.GOLD),
                                        true);
                                return true;
                            }

                            if (!player.isShiftKeyDown()) return false;

                            if (player.getMainHandItem().is(ModItems.BOWL)) {
                                return placeBowl(player);
                            }

                            return false;
                        }).cooldownTicks(0).shifted(false).showOnHud(false).announceToSelf(false).build()
                });
    }

    // ============================================================
    //  乞讨结果（供 C2S 网络包调用）
    // ============================================================

    public static void handleBegResponse(ServerPlayer beggar, ServerPlayer donor, boolean accepted, int amount) {
        if (beggar.getUUID().equals(donor.getUUID())) return;

        ShionPlayerComponent comp = PathsroleComponents.getShionComponent(beggar);
        if (comp == null) return;

        if (!PlayerParticipation.isActive(beggar)) return;
        if (!PlayerParticipation.isActive(donor)) return;
        if (beggar.level() != donor.level()) return;
        if (beggar.distanceToSqr(donor) > 256.0) return;

        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(beggar.level());
        if (gameWorld == null || !gameWorld.isRunning()) return;
        if (!gameWorld.isRole(beggar, ModRoles.SHION)) return;

        // Only accept a response for a request that is actually pending. Without this,
        // any modified client can forge "accept/reject" without the Shion ever asking.
        if (comp.isSitting()) {
            if (!comp.isBegPendingForTarget(donor.getUUID())) return;
        } else if (!donor.getUUID().equals(comp.getBegTarget())) {
            return;
        }
        comp.clearBegPendingTarget(donor.getUUID());

        completeBegResponse(beggar, donor, comp, accepted, amount);
    }

    /** 其他玩家对着紫苑的碗右键后提交的施舍（碗施舍路径，不依赖待回应请求）。 */
    public static void handleBowlDonation(ServerPlayer donor, BlockPos bowlPos, int amount) {
        if (donor == null || bowlPos == null) return;
        if (!PlayerParticipation.isActive(donor)) return;
        if (!(donor.level() instanceof ServerLevel level)) return;

        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
        if (gameWorld == null || !gameWorld.isRunning()) return;
        if (!level.getBlockState(bowlPos).is(ModBlocks.BOWL_BLOCK)) return;

        ServerPlayer beggar = findSittingBowlOwner(level, bowlPos);
        if (beggar == null || beggar == donor) return;
        ShionPlayerComponent comp = PathsroleComponents.getShionComponent(beggar);
        if (comp == null || !comp.isSitting() || !bowlPos.equals(comp.getPlacedBowlPos())) return;
        if (!gameWorld.isRole(beggar, ModRoles.SHION)) return;
        if (!PlayerParticipation.isActive(beggar)) return;
        if (beggar.level() != donor.level()) return;
        if (donor.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(bowlPos)) > 64.0) return;

        if (!comp.canBegTarget(donor.getUUID())) {
            int perPlayerCd = comp.getPerPlayerBegCooldown(donor.getUUID());
            int remaining = (perPlayerCd > 0 ? perPlayerCd : comp.getBegCooldown()) / 20;
            donor.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.beg_cooldown", remaining)
                            .withStyle(ChatFormatting.RED),
                    true);
            return;
        }

        completeBegResponse(beggar, donor, comp, true, amount);
    }

    /** 找到正在坐着 pos 这个碗的紫苑（没有则返回 null）。 */
    public static ServerPlayer findSittingBowlOwner(ServerLevel level, BlockPos bowlPos) {
        if (level == null || bowlPos == null) return null;
        for (ServerPlayer p : level.players()) {
            ShionPlayerComponent comp = PathsroleComponents.getShionComponent(p);
            if (comp != null && comp.isSitting() && bowlPos.equals(comp.getPlacedBowlPos())) {
                return p;
            }
        }
        return null;
    }

    private static void completeBegResponse(ServerPlayer beggar, ServerPlayer donor,
                                            ShionPlayerComponent comp, boolean accepted, int amount) {
        if (accepted) {
            SREPlayerShopComponent donorShop = SREPlayerShopComponent.KEY.get(donor);
            if (donorShop == null) {
                comp.onBegRejected();
                comp.applyBegCooldown(donor.getUUID(), false);
                return;
            }

            if (donorShop.balance <= ShionPlayerComponent.MIN_DEBT) {
                donor.displayClientMessage(
                        Component.translatable("message.pathsrole.shion.donor_poor")
                                .withStyle(ChatFormatting.RED),
                        true);
                beggar.displayClientMessage(
                        Component.translatable("message.pathsrole.shion.beg_no_gold")
                                .withStyle(ChatFormatting.RED),
                        true);
                comp.onBegRejected();
                comp.applyBegCooldown(donor.getUUID(), true);
                return;
            }

            int donateAmount = Math.clamp(amount, 20, 50);

            if (donorShop.balance - donateAmount <= ShionPlayerComponent.MIN_DEBT) {
                donor.displayClientMessage(
                        Component.translatable("message.pathsrole.shion.donor_limit")
                                .withStyle(ChatFormatting.RED),
                        true);
                beggar.displayClientMessage(
                        Component.translatable("message.pathsrole.shion.beg_no_gold")
                                .withStyle(ChatFormatting.RED),
                        true);
                comp.onBegRejected();
                comp.applyBegCooldown(donor.getUUID(), true);
                return;
            }

            boolean isFirstBeg = !comp.hasBeggedBefore();
            int ziyuanGain = isFirstBeg ? 50 : donateAmount;

            SREPlayerShopComponent beggarShop = SREPlayerShopComponent.KEY.get(beggar);
            if (beggarShop != null) {
                comp.setBegGoldPending(true);
                beggarShop.award(ziyuanGain, LedgerCategory.MODIFIER_EFFECT);
                comp.setBegGoldPending(false);
                beggarShop.sync();
            }

            donorShop.award(-donateAmount, LedgerCategory.MODIFIER_EFFECT);
            if (donorShop.balance < ShionPlayerComponent.MIN_DEBT) {
                donorShop.replaceBalance(ShionPlayerComponent.MIN_DEBT, LedgerCategory.MODIFIER_EFFECT);
            }
            donorShop.sync();
            donor.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.donor_deducted", donateAmount)
                            .withStyle(ChatFormatting.GOLD),
                    true);

            comp.onBegSuccess();
            comp.applyBegCooldown(donor.getUUID(), true);

            beggar.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.beg_success")
                            .withStyle(ChatFormatting.GREEN),
                    true);

            grantDonorEffect(donor, beggar, donateAmount);
        } else {
            comp.onBegRejected();
            comp.applyBegCooldown(donor.getUUID(), false);
        }
    }

    // ============================================================
    //  碗逻辑
    // ============================================================

    public static boolean placeBowl(ServerPlayer player) {
        ShionPlayerComponent comp = PathsroleComponents.getShionComponent(player);
        if (comp != null && comp.isSitting()) {
            player.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.already_sitting")
                            .withStyle(ChatFormatting.RED),
                    true);
            return true;
        }

        // 前置校验：对局运行中 + 是紫苑 + 存活 + 不在安全时间 + 冷却已结束
        SREGameWorldComponent bowlGame = SREGameWorldComponent.KEY.getNullable(player.level());
        if (bowlGame == null || !bowlGame.isRunning()
                || !bowlGame.isRole(player, ModRoles.SHION)
                || !PlayerParticipation.isActive(player)
                || player.hasEffect(org.agmas.noellesroles.init.ModEffects.SAFE_TIME)) {
            return true;
        }
        if (comp != null && comp.getBowlCooldown() > 0) {
            player.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.bowl_cooldown", comp.getBowlCooldown() / 20)
                            .withStyle(ChatFormatting.RED),
                    true);
            return true;
        }

        var hitResult = player.pick(5.0, 0.0f, false);
        if (hitResult.getType() != HitResult.Type.BLOCK) {
            player.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.cannot_place_bowl")
                            .withStyle(ChatFormatting.RED),
                    true);
            return true;
        }

        BlockHitResult blockHit = (BlockHitResult) hitResult;
        BlockPos placePos = blockHit.getBlockPos().relative(blockHit.getDirection());
        BlockState existing = player.level().getBlockState(placePos);

        if (!existing.canBeReplaced()) {
            player.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.cannot_place_bowl")
                            .withStyle(ChatFormatting.RED),
                    true);
            return true;
        }

        // 必须放在 3×3 同高实心平地（以碗底座为中心），且上方两格可以放碗/坐人
        if (blockHit.getDirection() != Direction.UP || !isFlat3x3Ground(player.level(), placePos.below())) {
            player.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.not_flat_ground")
                            .withStyle(ChatFormatting.RED),
                    true);
            return true;
        }

        player.level().setBlock(placePos, ModBlocks.BOWL_BLOCK.defaultBlockState(), 3);
        player.level().playSound(null, placePos, SoundEvents.STONE_PLACE,
                SoundSource.BLOCKS, 1.0f, 1.0f);

        if (!player.isCreative()) {
            player.getMainHandItem().shrink(1);
        }

        // —— 在碗前后左右找空地坐下 ——
        BlockPos[] offsets = {
                placePos.north(), placePos.south(),
                placePos.east(), placePos.west()
        };
        BlockPos sitPos = null;
        for (BlockPos check : offsets) {
            if (player.level().getBlockState(check).isAir()
                    && player.level().getBlockState(check.above()).isAir()
                    && player.level().getBlockState(check.below()).isSolid()) {
                sitPos = check;
                break;
            }
        }
        if (sitPos == null) {
            // 找不到能坐的位置：把刚放的碗撤掉、物品退回，别留一个永久方块
            player.level().removeBlock(placePos, false);
            if (!player.isCreative()) {
                if (!player.getInventory().add(ModItems.BOWL.getDefaultInstance())) {
                    player.drop(ModItems.BOWL.getDefaultInstance(), false);
                }
            }
            player.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.no_ground_nearby")
                            .withStyle(ChatFormatting.RED),
                    true);
            return true;
        }

        player.teleportTo(sitPos.getX() + 0.5, sitPos.getY(), sitPos.getZ() + 0.5);

        if (comp != null) {
            comp.startBowlSitting(placePos);
        }

        player.displayClientMessage(
                Component.translatable("message.pathsrole.shion.bowl_sitting")
                        .withStyle(ChatFormatting.DARK_PURPLE),
                true);
        return true;
    }

    /** 以 centerBase 为中心的 3×3 必须是同高（同一 Y）实心方块，且每格上方两格为空/可替换。 */
    private static boolean isFlat3x3Ground(Level level, BlockPos centerBase) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                pos.set(centerBase.getX() + dx, centerBase.getY(), centerBase.getZ() + dz);
                if (!level.isLoaded(pos)) {
                    return false;
                }
                BlockState ground = level.getBlockState(pos);
                if (!ground.isFaceSturdy(level, pos, Direction.UP)) {
                    return false;
                }
                BlockState above1 = level.getBlockState(pos.above());
                BlockState above2 = level.getBlockState(pos.above(2));
                if (!(above1.isAir() || above1.canBeReplaced())) {
                    return false;
                }
                if (!(above2.isAir() || above2.canBeReplaced())) {
                    return false;
                }
            }
        }
        return true;
    }

    // ============================================================
    //  施舍者随机效果
    // ============================================================

    private static ItemStack createSpeedCookie() {
        ItemStack cookie = new ItemStack(Items.COOKIE);
        cookie.set(DataComponents.ITEM_NAME, Component.translatable("item.pathsrole.speed_cookie"));
        cookie.set(DataComponents.FOOD,
                new net.minecraft.world.food.FoodProperties.Builder()
                        .nutrition(2)
                        .saturationModifier(0.1F)
                        .alwaysEdible()
                        .effect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 1), 1.0F)
                        .build());
        return cookie;
    }

    private static void giveOrDropDonorItem(ServerPlayer donor, ItemStack stack) {
        if (!donor.getInventory().add(stack)) {
            donor.drop(stack, false);
        }
    }

    private static void grantDonorEffect(ServerPlayer donor, ServerPlayer beggar, int amount) {
        int roll = donor.getRandom().nextInt(100);

        if (roll < 31) {
            donor.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.donor_nothing")
                            .withStyle(ChatFormatting.GRAY),
                    true);
        } else if (roll < 61) {
            giveOrDropDonorItem(donor, createSpeedCookie());
            donor.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.donor_speed")
                            .withStyle(ChatFormatting.AQUA),
                    true);
        } else if (roll < 71) {
            giveOrDropDonorItem(donor, ModItems.CANE.getDefaultInstance());
            donor.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.donor_cane")
                            .withStyle(ChatFormatting.GOLD),
                    true);
        } else if (roll < 91) {
            donor.forceAddEffect(new MobEffectInstance(MobEffects.CONFUSION, 600, 0), null);
            donor.forceAddEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 600, 1), null);
            donor.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.donor_confusion")
                            .withStyle(ChatFormatting.DARK_GREEN),
                    true);
        } else if (roll < 99) {
            ItemStack invisPotion = new ItemStack(Items.POTION);
            invisPotion.set(DataComponents.POTION_CONTENTS,
                    new PotionContents(
                            Optional.empty(),
                            Optional.empty(),
                            List.of(new MobEffectInstance(
                                    MobEffects.INVISIBILITY, 240, 0, false, false, true))));
            giveOrDropDonorItem(donor, invisPotion);
            donor.displayClientMessage(
                    Component.translatable("message.pathsrole.shion.donor_invisibility")
                            .withStyle(ChatFormatting.DARK_PURPLE),
                    true);
        } else {
            ShionPlayerComponent shionComp = PathsroleComponents.getShionComponent(beggar);
            if (amount >= 40 && shionComp != null) {
                shionComp.setShelteredPlayer(donor.getUUID());
                shionComp.setShelterTicks(3000);
                donor.addEffect(new MobEffectInstance(MobEffects.GLOWING, 3000, 0, true, false, false));
                donor.displayClientMessage(
                        Component.translatable("message.pathsrole.shion.donor_shelter")
                                .withStyle(ChatFormatting.LIGHT_PURPLE),
                        true);
            } else {
                // 未满 40 金币无法触发 1% 庇护时，兜底给予加速曲奇，绝不静默轮空
                giveOrDropDonorItem(donor, createSpeedCookie());
                donor.displayClientMessage(
                        Component.translatable("message.pathsrole.shion.donor_speed")
                                .withStyle(ChatFormatting.AQUA),
                        true);
            }
        }
    }

    // ============================================================
    //  辅助方法
    // ============================================================

    private static boolean isSittingShion(Player player) {
        ShionPlayerComponent comp = PathsroleComponents.getShionComponent(player);
        return comp != null && comp.isSitting();
    }
}