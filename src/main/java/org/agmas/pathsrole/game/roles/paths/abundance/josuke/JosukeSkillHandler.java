package org.agmas.pathsrole.game.roles.paths.abundance.josuke;

import io.wifi.starrailexpress.contract.combat.PlayerEliminationEvents;
import io.wifi.starrailexpress.game.GameUtils;
import org.agmas.pathsrole.init.ModRoles;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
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
        if (!revived.isSpectator()) {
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

        // 统一处理复活事件、除颤器定时器、死亡惩罚、语音及回放，避免同一玩家留有旧的复活任务。
        GameUtils.revivePlayer(revived, body.getX(), body.getY(), body.getZ());
        // 休息区的 BEFORE_REVIVE 可能恢复暂存背包，仗助原有的清包必须在这之后执行。
        revived.getInventory().clearContent();
        body.remove(Entity.RemovalReason.DISCARDED);
        josukeState.startReviveCooldown();
        josuke.getCooldowns().addCooldown(Items.CLOCK, REVIVE_COOLDOWN);
        serverLevel.players().forEach(p -> {
            p.playNotifySound(SoundEvents.TOTEM_USE, revived.getSoundSource(), 1.2f, 1.5f);
            p.playNotifySound(ModSounds.JOSUKE_REVIVE, revived.getSoundSource(), 1.0f, 1.0f);
            p.displayClientMessage(Component.translatable("message.pathsrole.josuke.revived", revived.getDisplayName())
                    .withStyle(ChatFormatting.GREEN), true);
        });
        return InteractionResult.CONSUME;
    }
}
