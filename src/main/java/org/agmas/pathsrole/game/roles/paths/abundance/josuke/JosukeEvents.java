package org.agmas.pathsrole.game.roles.paths.abundance.josuke;

import com.habitrain.core.api.role.v3.behavior.RoleHooks;
import com.habitrain.core.api.role.v3.behavior.RoleLifecycleHooks;
import com.habitrain.core.api.role.v3.behavior.RoleCombatHooks;
import com.habitrain.core.api.role.v3.behavior.RoleInteractionHooks;
import com.habitrain.core.api.role.v3.behavior.RoleHookContext;
import com.habitrain.core.api.role.v3.behavior.Decision;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.agmas.noellesroles.component.DeathPenaltyComponent;
import org.agmas.noellesroles.component.ModComponents;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigEvents;

public class JosukeEvents implements RoleCombatHooks, RoleInteractionHooks, RoleLifecycleHooks {
    private static final int PENALTY_DURATION_TICKS = 30 * 20;

    public static RoleHooks hooks() {
        var handler = new JosukeEvents();
        return RoleHooks.builder().combat(handler).interaction(handler).lifecycle(handler).build();
    }

    @Override public void onAssigned(ServerPlayer player, RoleHookContext ctx) {
        applyPenaltyToAllSpectators(player);
    }

    @Override public void onAnyDeath(ServerPlayer victim, ResourceLocation reason, RoleHookContext ctx) {
        if (ctx.holder() != null && PlayerParticipation.isActive(ctx.holder())) applyJosukePenalty(victim);
    }

    @Override public void onShieldBroken(ServerPlayer player, ServerPlayer killer, RoleHookContext ctx) {
        JosukeFistPunchHandler.applyShockwave(player);
    }

    @Override public Decision allowPunching(ServerPlayer player, RoleHookContext ctx) {
        return !PigEvents.isCursedPig(player) && JosukeFistPunchHandler.canPunch(player) ? Decision.ALLOW : Decision.PASS;
    }

    @Override public InteractionResult attackEntity(ServerPlayer player, Entity target, InteractionHand hand, RoleHookContext ctx) {
        if (PigEvents.isCursedPig(player)) return InteractionResult.PASS;
        return JosukeFistPunchHandler.onEntityDamaged(player, player.level(), hand, target, null);
    }

    @Override public InteractionResult useEntity(ServerPlayer player, Entity target, InteractionHand hand, RoleHookContext ctx) {
        if (PigEvents.isCursedPig(player)) return InteractionResult.PASS;
        return JosukeSkillHandler.revive(player, target);
    }

    private static void applyJosukePenalty(Player victim) {
        if (victim == null || victim.level().isClientSide()) return;

        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(victim.level());
        if (gameWorld == null || !gameWorld.isRunning()) return;

        DeathPenaltyComponent penalty = ModComponents.DEATH_PENALTY.get(victim);
        if (penalty.hasPenalty()) {
            return;
        }

        penalty.setPenalty(PENALTY_DURATION_TICKS, true);

        if (victim instanceof ServerPlayer sp) {
            sp.displayClientMessage(
                    Component.translatable("message.pathsrole.josuke.penalty").withStyle(ChatFormatting.RED),
                    true);
        }
    }

    private static void applyPenaltyToAllSpectators(ServerPlayer josuke) {
        if (josuke == null || !PlayerParticipation.isActive(josuke)) return;

        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(josuke.level());
        if (gameWorld == null || !gameWorld.isRunning()) return;

        for (Player p : josuke.level().players()) {
            if (p == josuke) continue;
            if (GameUtils.isPlayerSpectator(p)) {
                applyJosukePenalty(p);
            }
        }
    }
}
