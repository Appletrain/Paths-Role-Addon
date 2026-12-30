package org.agmas.pathsrole.game.roles.paths.elation.kira;

import com.habitrain.core.api.role.v3.behavior.RoleHooks;
import com.habitrain.core.api.role.v3.behavior.RoleCombatHooks;
import com.habitrain.core.api.role.v3.behavior.RoleInteractionHooks;
import com.habitrain.core.api.role.v3.behavior.RoleHookContext;
import com.habitrain.core.api.role.v3.behavior.RoleWinHooks;
import com.habitrain.core.api.role.v3.behavior.Decision;
import com.habitrain.core.api.role.v3.behavior.WinPatch;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;

import io.wifi.starrailexpress.api.WorldInteractionRules;
import io.wifi.starrailexpress.cca.AreasWorldComponent;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import io.wifi.starrailexpress.cca.SREGameTimeComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.event.OnGameEnd;
import io.wifi.starrailexpress.event.OnGameTrueStarted;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.game.ServerTaskInfoClasses;
import org.agmas.noellesroles.Noellesroles;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.compat.HabiCoreTargetGuardCompat;
import org.agmas.pathsrole.game.roles.paths.abundance.josuke.JosukeFistPunchHandler;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigEvents;
import org.agmas.pathsrole.init.ModRoles;
import org.agmas.pathsrole.init.ModSounds;
import org.agmas.noellesroles.init.ModEffects;

public class KiraEvents implements RoleCombatHooks, RoleInteractionHooks, RoleWinHooks {
    public static void registerEvents() {
        WorldInteractionRules.registerMicrophoneMute(KiraPlayerComponent.MARK_EFFECTS::isMuted);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> KiraPlayerComponent.MARK_EFFECTS.clear());
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer leaving = handler.getPlayer();
            var own = PathsroleComponents.KIRA_PLAYER_KEY.peek(leaving);
            if (own != null) own.clearKiraState();
            if (!KiraPlayerComponent.MARK_EFFECTS.isMuted(leaving.getUUID())) return;
            for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                var state = PathsroleComponents.KIRA_PLAYER_KEY.peek(other);
                if (state != null) state.removeMark(leaving.getUUID());
            }
        });
        OnGameEnd.EVENT.register((serverLevel, gameWorldComponent) -> {
            for (ServerPlayer player : serverLevel.players()) {
                var state = PathsroleComponents.KIRA_PLAYER_KEY.peek(player);
                if (state != null) state.clearKiraState();
            }
            KiraPlayerComponent.MARK_EFFECTS.clear();
            JosukeFistPunchHandler.PUNCH_RECORDS.clear();
        });

        OnGameTrueStarted.EVENT.register((serverLevel) -> {
            JosukeFistPunchHandler.PUNCH_RECORDS.clear();
        });

    }

    private static boolean isKiraExplosionReason(net.minecraft.resources.ResourceLocation reason) {
        return org.agmas.pathsrole.content.entity.SheerHeartEntity.SHEER_HEART_DEATH_REASON.equals(reason);
    }

    @Override
    public WinPatch evaluateWin(ServerLevel serverLevel, String proposed, boolean isLooseEndsMode, RoleHookContext ctx) {
        if (isLooseEndsMode || "TIME".equals(proposed)) {
            return WinPatch.noChange();
        }

        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(serverLevel);
        if (gameWorld == null || !gameWorld.isRunning()) {
            return WinPatch.noChange();
        }

        boolean kiraAlive = false;
        boolean otherAlive = false;
        for (ServerPlayer player : serverLevel.players()) {
            if (!PlayerParticipation.isActive(player)) {
                continue;
            }
            if (gameWorld.isRole(player, ModRoles.KIRA)) {
                kiraAlive = true;
            } else if (!gameWorld.isRole(player, ModRoles.REIMU)
                    && !gameWorld.isRole(player, ModRoles.PIG)
                    && !gameWorld.isRole(player, ModRoles.SHION)
                    && !gameWorld.isKillerTeam(player)) {
                otherAlive = true;
            }
        }

        if (kiraAlive && !otherAlive) {
            return WinPatch.declareFaction("KILLERS");
        }
        return WinPatch.noChange();
    }

    @Override
    public InteractionResult useEntity(ServerPlayer holder, Entity entity, InteractionHand hand, RoleHookContext ctx) {
        Player player = holder;
        Level level = holder.level();
        if (!(player instanceof ServerPlayer serverPlayer)) return net.minecraft.world.InteractionResult.PASS;
        if (level.isClientSide()) return net.minecraft.world.InteractionResult.PASS;
        if (hand != net.minecraft.world.InteractionHand.MAIN_HAND || !player.getMainHandItem().isEmpty()) {
            return net.minecraft.world.InteractionResult.PASS;
        }

        // 被诅咒成猪：原职业技能（贴炸弹标记）禁用，交回猪的交互拦截继续处理
        if (PigEvents.isCursedPig(player)) {
            return net.minecraft.world.InteractionResult.PASS;
        }

        if (!PlayerParticipation.isActive(player) || player.hasEffect(ModEffects.SKILL_BANED)) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        if (!(entity instanceof Player targetPlayer)) return net.minecraft.world.InteractionResult.PASS;
        if (!PlayerParticipation.isActive(targetPlayer)) return net.minecraft.world.InteractionResult.PASS;

        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
        if (gameWorld == null || !gameWorld.isRunning() || !gameWorld.isRole(player, ModRoles.KIRA)) return net.minecraft.world.InteractionResult.PASS;

        if (HabiCoreTargetGuardCompat.isHarmfulTargetBlocked(serverPlayer, targetPlayer)) {
            player.displayClientMessage(
                Component.translatable("message.pathsrole.kira.cannot_mark_target").withStyle(ChatFormatting.RED),
                true
            );
            return net.minecraft.world.InteractionResult.FAIL;
        }

        if (player.hasEffect(ModEffects.SAFE_TIME)) {
            player.displayClientMessage(
                Component.translatable("message.pathsrole.kira.safe_time_cannot_mark").withStyle(ChatFormatting.RED),
                true
            );
            return net.minecraft.world.InteractionResult.PASS;
        }

        KiraPlayerComponent kiraComp = PathsroleComponents.getKiraComponent(player);
        SREPlayerShopComponent shopComp = SREPlayerShopComponent.KEY.get(player);
        if (kiraComp == null || shopComp == null || targetPlayer == player) {
            return net.minecraft.world.InteractionResult.PASS;
        }

        if (kiraComp.isMarked(targetPlayer.getUUID())) {
            player.displayClientMessage(
                Component.translatable("message.pathsrole.kira.already_marked"),
                true
            );
            return net.minecraft.world.InteractionResult.PASS;
        }

        if (kiraComp.getMarkCooldown() > 0) {
            int seconds = (kiraComp.getMarkCooldown() + 19) / 20;
            player.displayClientMessage(
                Component.translatable("message.pathsrole.kira.mark_cooldown", seconds)
                    .withStyle(ChatFormatting.RED),
                true
            );
            return net.minecraft.world.InteractionResult.PASS;
        }

        if (!kiraComp.canAddMark()) {
            player.displayClientMessage(
                Component.translatable("message.pathsrole.kira.max_marks_reached", kiraComp.getMarkCount(), KiraPlayerComponent.MAX_MARKS)
                    .withStyle(ChatFormatting.RED),
                true
            );
            return net.minecraft.world.InteractionResult.PASS;
        }

        if (shopComp == null || kiraComp == null || shopComp.balance < 10) {
            player.displayClientMessage(
                Component.translatable("message.noellesroles.insufficient_funds"),
                true
            );
            return net.minecraft.world.InteractionResult.PASS;
        }

        shopComp.award(-10, LedgerCategory.MODIFIER_EFFECT);
        kiraComp.addMark(targetPlayer.getUUID());

        player.displayClientMessage(
            Component.translatable("message.pathsrole.kira.marked_success", targetPlayer.getName(), kiraComp.getMarkCount(), KiraPlayerComponent.MAX_MARKS)
                .withStyle(ChatFormatting.GREEN),
            true
        );

        return net.minecraft.world.InteractionResult.SUCCESS;
    }

    @Override
    public void onKillAttributed(ServerPlayer victim, ServerPlayer killer, ResourceLocation reason, RoleHookContext ctx) {
        if (killer == null || killer.level().isClientSide()) return;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(killer.level());
        if (gameWorld != null && gameWorld.isRunning() && gameWorld.isRole(killer, ModRoles.KIRA)) {
            KiraPlayerComponent kiraComp = PathsroleComponents.getKiraComponent(killer);
            if (kiraComp != null && !isKiraExplosionReason(reason)) {
                kiraComp.incrementKillCount();
            }
        }
    }

    private static boolean allowAfterShield(Player victim, Player killer, ResourceLocation deathReason) {
        if (victim == null || victim.level().isClientSide())
            return true;

        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(victim.level());
        if (gameWorld == null || !gameWorld.isRunning() || !gameWorld.isRole(victim, ModRoles.KIRA))
            return true;

        KiraPlayerComponent kiraComp = PathsroleComponents.getKiraComponent(victim);
        if (kiraComp == null || !kiraComp.isBitesTheDustUnlocked() || kiraComp.isBitesTheDustUsed())
            return true;

        if (killer == null
            || deathReason.equals(GameConstants.DeathReasons.BROKEN_HEART)
            || deathReason.equals(GameConstants.DeathReasons.GOD_COMMAND)
            || deathReason.equals(Noellesroles.id("voodoo"))) {
            return true;
        }

        if (victim instanceof ServerPlayer sp) {
            ServerLevel level = sp.serverLevel();

            for (ServerPlayer p : level.players()) {
                p.connection.send(new ClientboundSoundPacket(
                    net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(ModSounds.KIRA_BITES_THE_DUST),
                    net.minecraft.sounds.SoundSource.MASTER,
                    p.getX(), p.getY(), p.getZ(), 5.0f, 1.0f, p.getRandom().nextLong()));
            }

            if (!kiraComp.useBitesTheDust()) {
                return true;
            }
            int remaining = kiraComp.getRemainingBitesTheDust();

            sp.setHealth(sp.getMaxHealth());
            sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 40, 255, false, false));
            sp.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 40, 255, false, false));

            for (Player p : level.players()) {
                p.displayClientMessage(
                    Component.translatable("message.pathsrole.kira.bites_the_dust_activated", remaining)
                        .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD),
                    true
                );
            }

            GameUtils.serverAsynTaskLists.add(new ServerTaskInfoClasses.SchedulerTask(20, () -> {
                // 延迟回调里必须重新确认对局还在跑、玩家还在，否则会「假复活」已结算的玩家
                SREGameWorldComponent delayedWorld = SREGameWorldComponent.KEY.get(sp.level());
                if (delayedWorld == null || !delayedWorld.isRunning()) {
                    return;
                }
                if (sp.isRemoved() || !sp.isAlive() || sp.hasDisconnected()) {
                    return;
                }

                sp.setHealth(sp.getMaxHealth());

                // 只清负面效果：原来 removeAllEffects() 会把护盾/无敌/保护类效果一起清掉
                for (MobEffectInstance effect : new java.util.ArrayList<>(sp.getActiveEffects())) {
                    if (!effect.getEffect().value().isBeneficial()) {
                        sp.removeEffect(effect.getEffect());
                    }
                }

                if (kiraComp.hasMarkedPosition()) {
                    net.minecraft.world.phys.Vec3 pos = kiraComp.getMarkedPosition();
                    sp.teleportTo(pos.x, pos.y, pos.z);
                } else {
                    net.minecraft.world.phys.Vec3 spawnPos = GameUtils.getSpawnPos(
                        AreasWorldComponent.KEY.get(level),
                        GameUtils.roomToPlayer.getOrDefault(sp.getUUID(), 1)
                    );
                    if (spawnPos != null) {
                        sp.teleportTo(spawnPos.x, spawnPos.y + 1, spawnPos.z);
                    }
                }

                AreasWorldComponent areas = AreasWorldComponent.KEY.get(level);
                if (areas != null) {
                    for (ServerPlayer player : level.players()) {
                        if (player != sp && PlayerParticipation.isActive(player)) {
                            net.minecraft.world.phys.Vec3 spawnPos = GameUtils.getSpawnPos(
                                areas,
                                GameUtils.roomToPlayer.getOrDefault(player.getUUID(), 1)
                            );
                            if (spawnPos != null) {
                                player.teleportTo(spawnPos.x, spawnPos.y + 1, spawnPos.z);
                            }
                        }
                    }
                }

                if (sp.isRemoved()) {
                    return;
                }
                SREGameTimeComponent gameTimeComponent = SREGameTimeComponent.KEY.get(level);
                if (gameTimeComponent != null) {
                    gameTimeComponent.addTime(KiraPlayerComponent.BITES_THE_DUST_ROLLBACK_TICKS);
                }
            }));

        }

        return false;
    }

    @Override
    public Decision afterShieldAllowDeathByKiller(ServerPlayer victim, ServerPlayer killer, ResourceLocation reason, RoleHookContext ctx) {
        return allowAfterShield(victim, killer, reason) ? Decision.PASS : Decision.DENY;
    }

    public static RoleHooks hooks() {
        var handler = new KiraEvents();
        return RoleHooks.builder().combat(handler).interaction(handler).win(handler).build();
    }
}
