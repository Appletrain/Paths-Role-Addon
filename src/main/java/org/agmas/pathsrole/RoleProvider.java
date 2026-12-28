package org.agmas.pathsrole;

import com.habitrain.core.api.role.v3.RoleBehaviorBootstrap;
import com.habitrain.core.api.role.v3.RoleBindings;
import com.habitrain.core.api.role.v3.RoleKey;
import com.habitrain.core.api.role.v3.behavior.RoleCombatHooks;
import com.habitrain.core.api.role.v3.behavior.RoleHookContext;
import com.habitrain.core.api.role.v3.behavior.RoleHooks;
import com.habitrain.core.api.role.v3.behavior.RoleInteractionHooks;
import com.habitrain.core.api.role.v3.behavior.RoleScope;
import io.wifi.starrailexpress.event.OnGameEnd;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import org.agmas.harpymodloader.events.GameInitializeEvent;
import org.agmas.harpymodloader.events.ResetPlayerEvent;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoEvents;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoInventoryRules;
import org.agmas.pathsrole.game.roles.paths.abundance.josuke.JosukeEvents;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigEvents;
import org.agmas.pathsrole.game.roles.paths.elation.kira.KiraEvents;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ReimuEvents;
import org.agmas.pathsrole.game.roles.paths.nihility.shion.ShionEvents;
import org.agmas.pathsrole.game.roles.paths.the_hunt.bountyhunter.BountyHunterEvents;
import org.agmas.pathsrole.init.ModRoles;

public final class RoleProvider implements RoleBehaviorBootstrap {
    @Override public boolean requiresClient() { return true; }

    /**
     * 上游 RoleBootstrap.Context：注册本模组全局 InventoryRules（团子刀/盾的容器防护与禁丢弃）。
     * 与 CoreRoleExtensionProvider 相同写法：先注册规则，再把 RoleBindings 交给 v3 register。
     */
    @Override
    public void register(io.wifi.starrailexpress.api.registry.RoleBootstrap.Context context) {
        context.registerInventoryRules(PathsRoleMod.id("dango_inventory"), DangoInventoryRules.INSTANCE);
        RoleBehaviorBootstrap.super.register(context);
    }

    @Override
    public void register(RoleBindings registrar) {
        registrar.bind(ModRoles.REIMU);
        registrar.bind(ModRoles.BOUNTY_HUNTER);
        registrar.bind(ModRoles.SHION);
        registrar.bind(ModRoles.KIRA);
        registrar.bind(ModRoles.JOSUKE);
        registrar.bind(ModRoles.PIG);
        registrar.bind(ModRoles.DANGO);

        registrar.hooks(RoleKey.of(ModRoles.REIMU_ID), ReimuEvents.hooks());
        registrar.hooks(RoleKey.of(ModRoles.BOUNTY_HUNTER_ID), BountyHunterEvents.hooks());
        registrar.hooks(RoleKey.of(ModRoles.SHION_ID), ShionEvents.hooks());
        registrar.hooks(RoleKey.of(ModRoles.KIRA_ID), KiraEvents.hooks());
        registrar.hooks(RoleKey.of(ModRoles.JOSUKE_ID), JosukeEvents.hooks());
        registrar.hooks(RoleKey.of(ModRoles.PIG_ID), PigEvents.hooks());
        registrar.hooks(RoleKey.of(ModRoles.DANGO_ID), DangoEvents.hooks());

        // The other participant can be any role, including the same role as the target.
        registrar.hooks(RoleKey.of(ModRoles.PIG_ID), RoleScope.TARGET,
                RoleHooks.builder().interaction(new RoleInteractionHooks() {
                    @Override public InteractionResult useEntity(ServerPlayer player, Entity target,
                                                                  InteractionHand hand, RoleHookContext ctx) {
                        return PigEvents.feed(player, target, hand);
                    }
                }).build());
        // 团子的右键交互（摸 / 同阵营拿起）对任何右键它的人都生效，因此挂 TARGET 作用域
        registrar.hooks(RoleKey.of(ModRoles.DANGO_ID), RoleScope.TARGET,
                RoleHooks.builder().interaction(new RoleInteractionHooks() {
                    @Override public InteractionResult useEntity(ServerPlayer player, Entity target,
                                                                  InteractionHand hand, RoleHookContext ctx) {
                        return DangoEvents.useEntity(player, target, hand);
                    }
                }).build());
        registrar.hooks(RoleKey.of(ModRoles.SHION_ID), RoleScope.TARGET,
                RoleHooks.builder().interaction(new RoleInteractionHooks() {
                    @Override public InteractionResult attackEntity(ServerPlayer player, Entity target,
                                                                     InteractionHand hand, RoleHookContext ctx) {
                        return ShionEvents.protectSeatedTarget(target);
                    }
                }).build());
        // A third party can kill a marked player. Notify the hunters once for that death.
        registrar.hooks(RoleKey.of(ModRoles.BOUNTY_HUNTER_ID), RoleScope.ANY_ACTIVE_HOLDER,
                RoleHooks.builder().combat(new RoleCombatHooks() {
                    @Override public void onDeathByKiller(ServerPlayer victim, ServerPlayer killer,
                                                           ResourceLocation reason, RoleHookContext ctx) {
                        BountyHunterEvents.clearHuntOnDeath(victim, killer, reason);
                    }
                }).build());
    }

    @Override public void onCommitted() {
        ModRoles.bindCommittedRoles();
        ModRoles.SHION.setServerGameTickEvent(ShionEvents::clearHelmet);
        // Item ownership, persistent transformations and barriers also affect non-holders.
        KiraEvents.registerEvents();
        PigEvents.register();
        ReimuEvents.registerEvents();
        BountyHunterEvents.registerEvents();
        ShionEvents.registerEvents();
        DangoEvents.registerEvents();

        // Cleanup must run even after the last holder left, died or changed role.
        GameInitializeEvent.EVENT.register((level, game, ready) -> {
            PigEvents.initializeRound(level);
            ReimuEvents.initializeRound(level);
            BountyHunterEvents.initializeRound(level);
            ShionEvents.initializeRound(level);
        });
        ResetPlayerEvent.EVENT.register(player -> {
            ReimuEvents.resetPlayer(player);
            BountyHunterEvents.resetPlayer(player);
            ShionEvents.resetPlayer(player);
        });
        OnGameEnd.EVENT.register((level, game) -> {
            PigEvents.endRound(level);
            ReimuEvents.endRound(level);
            BountyHunterEvents.endRound(level);
            ShionEvents.endRound(level);
        });
    }
}
