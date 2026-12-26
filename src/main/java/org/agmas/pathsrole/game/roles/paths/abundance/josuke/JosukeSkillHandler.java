package org.agmas.pathsrole.game.roles.paths.abundance.josuke;

import io.wifi.starrailexpress.contract.combat.PlayerEliminationEvents;
import io.wifi.starrailexpress.api.role.RoleRuntime;
import io.wifi.starrailexpress.game.GameUtils;
import org.agmas.pathsrole.init.ModRoles;
import io.wifi.starrailexpress.compat.TrainVoicePlugin;
import net.fabricmc.loader.api.FabricLoader;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import net.minecraft.world.level.GameType;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.content.entity.PlayerBodyEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.init.ModSounds;
import org.agmas.pathsrole.cca.PathsroleComponents;
import net.minecraft.world.item.Items;

public final class JosukeSkillHandler {
    private static final int REVIVE_COOLDOWN = 120 * 20;
    private static final int MAX_DEATH_TIME_TICKS = 10 * 20;

    private JosukeSkillHandler() {
    }

    public static boolean canStillRevive(Player victim) {
        if (!(victim instanceof ServerPlayer target)
                || !(target.isSpectator() || PlayerEliminationEvents.IS_RESTING.invoker().matches(target))) return false;
        var game = SREGameWorldComponent.KEY.get(target.level());
        for (var caster : target.serverLevel().players()) {
            if (!game.isRole(caster, ModRoles.JOSUKE) || !PlayerParticipation.isActive(caster)) continue;
            var state = PathsroleComponents.JOSUKE_PLAYER_KEY.peek(caster);
            if (state == null) continue;
            var body = GameUtils.findPlayerBodyEntity(target);
            if (body == null || body.tickCount > MAX_DEATH_TIME_TICKS) return false;
            if (state.getReviveCooldown() <= MAX_DEATH_TIME_TICKS - body.tickCount) return true;
        }
        return false;
    }

    static InteractionResult revive(ServerPlayer josuke, Entity entity) {
        if (!(entity instanceof PlayerBodyEntity body) || !PlayerParticipation.isActive(josuke)) {
            return InteractionResult.PASS;
        }
        if (josuke.hasEffect(org.agmas.noellesroles.init.ModEffects.SKILL_BANED)
                || josuke.hasEffect(org.agmas.noellesroles.init.ModEffects.SKILL_FREEZED)
                || (josuke.hasEffect(org.agmas.noellesroles.init.ModEffects.TIME_STOP)
                    && !org.agmas.noellesroles.content.effects.TimeStopEffect.canMovePlayers.contains(josuke.getUUID()))) {
            return InteractionResult.PASS;
        }
        ServerLevel serverLevel = josuke.serverLevel();
        if (body.getPlayerUuid() == null) {
            return InteractionResult.PASS;
        }
        Player revivedPlayer = serverLevel.getPlayerByUUID(body.getPlayerUuid());
        if (!(revivedPlayer instanceof ServerPlayer revived)) {
            return InteractionResult.PASS;
        }
        if (revived == null || !revived.isSpectator()) {
            return InteractionResult.PASS;
        }
        JosukePlayerComponent josukeState = PathsroleComponents.JOSUKE_PLAYER_KEY.peek(josuke);
        if (josukeState == null || !josukeState.isReviveReady()) {
            return InteractionResult.PASS;
        }
        if (body.tickCount > MAX_DEATH_TIME_TICKS) {
            josuke.displayClientMessage(Component.translatable("message.pathsrole.josuke.death_too_old")
                    .withStyle(ChatFormatting.RED), true);
            return InteractionResult.PASS;
        }

        PlayerEliminationEvents.BEFORE_REVIVE.invoker().revive(revived);
        revived.getInventory().clearContent();
        revived.teleportTo(body.getX(), body.getY(), body.getZ());
        revived.setGameMode(GameType.ADVENTURE);
        PlayerEliminationEvents.AFTER_REVIVE.invoker().revive(revived);
        if (FabricLoader.getInstance().isModLoaded("voicechat")) {
            VoiceChat.reset(revived);
        }
        body.remove(Entity.RemovalReason.DISCARDED);
        josukeState.startReviveCooldown();
        josuke.getCooldowns().addCooldown(Items.CLOCK, REVIVE_COOLDOWN);
        serverLevel.players().forEach(p -> {
            p.playNotifySound(SoundEvents.TOTEM_USE, revived.getSoundSource(), 1.2f, 1.5f);
            p.playNotifySound(ModSounds.JOSUKE_REVIVE, revived.getSoundSource(), 1.0f, 1.0f);
            p.displayClientMessage(Component.translatable("message.pathsrole.josuke.revived", revived.getDisplayName())
                    .withStyle(ChatFormatting.GREEN), true);
        });
        if (RoleRuntime.replay() != null) {
            var replayGameWorld = SREGameWorldComponent.KEY.get(serverLevel);
            RoleRuntime.replay().recordPlayerRevival(revived.getUUID(),
                    replayGameWorld != null ? replayGameWorld.getRole(revived) : null);
        }
        return InteractionResult.CONSUME;
    }

    private static final class VoiceChat {
        private static void reset(ServerPlayer player) {
            TrainVoicePlugin.resetPlayerVoiceState(player);
        }
    }

}
