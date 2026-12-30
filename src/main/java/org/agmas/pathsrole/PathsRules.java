package org.agmas.pathsrole;

import com.habitrain.core.api.role.v3.MechanicIds;
import com.habitrain.core.api.role.v3.WinPopulationFilterApi;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.contract.client.PlayerDimensionsAndRenderApi;
import io.wifi.starrailexpress.contract.combat.PlayerEliminationEvents;
import io.wifi.starrailexpress.contract.combat.WeaponCombatEvents;
import io.wifi.starrailexpress.contract.combat.WeaponCombatEvents.FireVerdict;
import io.wifi.starrailexpress.contract.economy.EconomyEvents;
import io.wifi.starrailexpress.contract.economy.QuestEvents;
import io.wifi.starrailexpress.game.GameConstants;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.content.entity.FlowerDollExplosionManager;
import org.agmas.pathsrole.content.item.TargetRevolverItem;
import org.agmas.pathsrole.game.roles.paths.abundance.josuke.JosukeSkillHandler;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ReimuInstinctVisibility;
import org.agmas.pathsrole.init.ModItems;
import org.agmas.pathsrole.init.ModRoles;

import java.util.Set;

final class PathsRules {
    private PathsRules() {}

    private static boolean active(Player player, SRERole role) {
        var game = SREGameWorldComponent.KEY.getNullable(player.level());
        return game != null && game.isRunning() && game.isRole(player, role);
    }

    static void register() {
        ReimuInstinctVisibility.register();
        org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoInstinctVisibility.register();
        org.agmas.pathsrole.game.roles.paths.abundance.pig.PigInstinctVisibility.register();
        PlayerEliminationEvents.CAN_REVIVE_IN_ROLE.register(JosukeSkillHandler::canStillRevive);
        MechanicIds.registerRoleImmunities(ModRoles.REIMU_ID, Set.of(MechanicIds.DUEL,
                MechanicIds.DEVOUR, MechanicIds.CUPID_LINK, MechanicIds.OOB_FORCE_KILL));
        WinPopulationFilterApi.register(player -> !active(player, ModRoles.REIMU));
        PlayerEliminationEvents.BEFORE_KILL.register(attempt -> {
            if (!GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.equals(attempt.reason())) return attempt;
            var victim = attempt.victim();
            if (FlowerDollExplosionManager.isDollInvulnerable(victim.getUUID())) return null;
            return active(victim, ModRoles.REIMU) && MechanicIds.isImmune(victim, ModRoles.REIMU_ID,
                    MechanicIds.OOB_FORCE_KILL) ? null : attempt;
        });
        QuestEvents.MODIFY_QUEST_REWARD.register((player, task, reward) ->
                active(player, ModRoles.REIMU) ? 60 : reward);
        EconomyEvents.MODIFY_BALANCE_MUTATION.register(EconomyEvents.PHASE_RESTRICTION, (ctx, plan) -> {
            if (ctx.player() == null || !active(ctx.player(), ModRoles.SHION)) return plan;
            var debt = plan.withMinFloor(-9999);
            if (plan.adjustedDelta() <= 0 || EconomyEvents.REPLACEMENT.equals(ctx.sourceId())
                    || ctx.category() == EconomyEvents.LedgerCategory.BANK_PASSBOOK_TRANSFER) return debt;
            var shion = PathsroleComponents.getShionComponent(ctx.player());
            return shion != null && !shion.isBegGoldPending() ? debt.withDelta(0) : debt;
        });
        WeaponCombatEvents.BEFORE_GUN_FIRE.register(WeaponCombatEvents.PHASE_ROLE_MECHANIC, (ctx, current) -> {
            var stack = ctx.weaponStack();
            if (!stack.is(ModItems.TARGET_REVOLVER)) return current;
            var hunter = TargetRevolverItem.getHunterUUID(stack);
            if (hunter == null || (stack.isDamageableItem() && stack.getDamageValue() >= stack.getMaxDamage())) {
                return FireVerdict.Cancel.silentBlock();
            }
            if (current.resolvedTarget() instanceof ServerPlayer target && !target.getUUID().equals(hunter)) {
                return new FireVerdict.Cancel(false, false, false, "message.pathsrole.target_revolver.wrong_target");
            }
            return current;
        });
        PlayerDimensionsAndRenderApi.DIMENSIONS.register((player, pose, base) -> {
            if (pose == Pose.SWIMMING || pose == Pose.SLEEPING || player.isSpectator()) return base;
            var pig = PathsroleComponents.PIG_PLAYER_KEY.peek(player);
            if (pig == null || !pig.isInPigForm()) return base;
            float height = EntityType.PIG.getDimensions().eyeHeight();
            return height < base.eyeHeight() ? base.withEyeHeight(height) : base;
        });
    }
}
