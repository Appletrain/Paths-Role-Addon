package org.agmas.pathsrole.game.roles.paths.the_hunt.bountyhunter;

import com.habitrain.core.api.role.v3.behavior.RoleHooks;
import com.habitrain.core.api.role.v3.behavior.RoleLifecycleHooks;
import com.habitrain.core.api.role.v3.behavior.RoleCombatHooks;
import com.habitrain.core.api.role.v3.behavior.RoleHookContext;
import com.habitrain.core.api.role.v3.behavior.Decision;
import net.minecraft.resources.ResourceLocation;
import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.event.AllowPlayerDeathWithKiller;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.content.item.TargetRevolverItem;
import org.agmas.pathsrole.init.ModItems;
import org.agmas.pathsrole.init.ModRoles;

public class BountyHunterEvents implements RoleCombatHooks, RoleLifecycleHooks {

    public static void registerEvents() {
        registerTargetRevolverEvents();
    }

    private static void registerTargetRevolverEvents() {
        AllowPlayerDeathWithKiller.EVENT.register((player, killer, deathReason) -> {
            if (killer == null) {
                return true;
            }
            // 只有「枪击」这种死因才由靶向左轮的规则接管。
            // 原来不查死因：目标拿着靶向左轮时，他先前下的毒、炸弹、陷阱的延迟击杀全被误挡。
            if (deathReason == null || !deathReason.equals(io.wifi.starrailexpress.game.GameConstants.DeathReasons.REVOLVER)) {
                return true;
            }
            if (!killer.getMainHandItem().is(ModItems.TARGET_REVOLVER)) {
                return true;
            }
            UUID hunterUUID = TargetRevolverItem.getHunterUUID(killer.getMainHandItem());
            if (hunterUUID == null) {
                return false;
            }
            if (!hunterUUID.equals(player.getUUID())) {
                return false;
            }
            return true;
        });
    }

    @Override
    public void onShieldBroken(ServerPlayer holder, ServerPlayer killer, RoleHookContext ctx) {
        Player victim = holder;
        if (victim == null || killer == null || victim.level() == null) {
            return;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(victim.level());
        if (gameWorld == null || !gameWorld.isRunning()) {
            return;
        }
        if (!gameWorld.isRole(victim, ModRoles.BOUNTY_HUNTER)) {
            return;
        }
        if (!PlayerParticipation.isActive(victim)) {
            return;
        }
        BountyHunterPlayerComponent comp = PathsroleComponents.getBountyHunterComponent(victim);
        if (comp == null) {
            return;
        }
        // 临时护盾被敌人打碎了：标志必须立刻清掉，
        // 否则追捕结束时 clearTarget() 会误扣玩家自己花钱买的普通盾
        if (comp.hasTempShield()) {
            comp.setTempShield(false);
        }
        comp.setForcedTarget(killer.getUUID(), killer.getGameProfile().getName());
        victim.displayClientMessage(
            Component.translatable("message.pathsrole.bounty_hunter.shield_broken_forced_target", killer.getGameProfile().getName()).withStyle(ChatFormatting.RED),
            true);
    }

    private static boolean canHunt(Player player, Player killer, ResourceLocation deathReason) {
        if (killer == null) {
            return true;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(player.level());
        if (gameWorld == null || !gameWorld.isRunning()) {
            return true;
        }
        if (!gameWorld.isRole(killer, ModRoles.BOUNTY_HUNTER)) {
            return true;
        }
        BountyHunterPlayerComponent comp = PathsroleComponents.getBountyHunterComponent(killer);
        if (comp == null) {
            return true;
        }
        if (!comp.isHunting()) {
            return false;
        }
        if (!comp.isTarget(player)) {
            return false;
        }
        return true;
    }

    @Override
    public Decision allowKillByKiller(ServerPlayer victim, ServerPlayer killer, ResourceLocation reason, RoleHookContext ctx) {
        return canHunt(victim, killer, reason) ? Decision.PASS : Decision.DENY;
    }

    public static void clearHuntOnDeath(ServerPlayer holder, ServerPlayer killer, ResourceLocation deathReason) {
        Player player = holder;
        if (player == null || player.level() == null) {
            return;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(player.level());
        if (gameWorld == null || !gameWorld.isRunning()) {
            return;
        }
        if (killer != null && gameWorld.isRole(killer, ModRoles.BOUNTY_HUNTER)) {
            BountyHunterPlayerComponent comp = PathsroleComponents.getBountyHunterComponent(killer);
            if (comp != null && comp.isHunting()) {
                if (comp.isMainTarget(player)) {
                    comp.startCooldown();
                } else if (comp.isForcedTarget(player)) {
                    comp.clearForcedTarget();
                }
            }
        }
        if (player.level() instanceof ServerLevel serverLevel) {
            for (ServerPlayer sp : serverLevel.players()) {
                if (sp == null) {
                    continue;
                }
                BountyHunterPlayerComponent comp = PathsroleComponents.getBountyHunterComponent(sp);
                if (comp == null) {
                    continue;
                }
                UUID targetUUID = comp.getTargetUUID();
                if (targetUUID != null && targetUUID.equals(player.getUUID())) {
                    if (killer == null || !killer.getUUID().equals(sp.getUUID())) {
                        comp.clearTarget();
                    }
                }
                UUID forcedUUID = comp.getForcedTargetUUID();
                if (forcedUUID != null && forcedUUID.equals(player.getUUID())) {
                    if (killer == null || !killer.getUUID().equals(sp.getUUID())) {
                        comp.clearForcedTarget();
                    }
                }
            }
        }
        if (gameWorld.isRole(player, ModRoles.BOUNTY_HUNTER)) {
            BountyHunterPlayerComponent comp = PathsroleComponents.getBountyHunterComponent(player);
            if (comp != null) {
                comp.clearTarget();
                comp.clearForcedTarget();
            }
        }
    }

    @Override
    public void onDeath(ServerPlayer holder, ResourceLocation deathReason, RoleHookContext ctx) {
        Player player = holder;
        if (player == null || player.level() == null) {
            return;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(player.level());
        if (gameWorld == null || !gameWorld.isRunning()) {
            return;
        }
        if (gameWorld.isRole(player, ModRoles.BOUNTY_HUNTER)) {
            BountyHunterPlayerComponent comp = PathsroleComponents.getBountyHunterComponent(player);
            if (comp != null) {
                comp.clearTarget();
                comp.clearForcedTarget();
            }
            if (player.level() instanceof ServerLevel serverLevel) {
                for (ServerPlayer sp : serverLevel.players()) {
                    if (sp == null || sp.getInventory() == null) {
                        continue;
                    }
                    for (int i = 0; i < sp.getInventory().getContainerSize(); i++) {
                        ItemStack stack = sp.getInventory().getItem(i);
                        if (stack.is(ModItems.TARGET_REVOLVER)) {
                            UUID hunterUUID = TargetRevolverItem.getHunterUUID(stack);
                            if (hunterUUID != null && hunterUUID.equals(player.getUUID())) {
                                sp.getInventory().setItem(i, ItemStack.EMPTY);
                            }
                        }
                    }
                }
            }
        }
    }

    @Override
    public void onAssigned(ServerPlayer player, RoleHookContext ctx) {
        SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(player);
        if (shop != null) {
            shop.replaceBalance(100, LedgerCategory.MODIFIER_EFFECT);
        }
    }

    @Override
    public void onLost(ServerPlayer holder, RoleHookContext ctx) {
        var component = PathsroleComponents.BOUNTY_HUNTER_PLAYER_KEY.peek(holder);
        if (component != null) component.releaseVision();
    }

    public static void initializeRound(ServerLevel level) {
        for (ServerPlayer sp : level.players()) {
            BountyHunterPlayerComponent comp = PathsroleComponents.getBountyHunterComponent(sp);
            if (comp == null) {
                continue;
            }
            comp.init();
        }
    }

    public static void resetPlayer(Player player) {
        BountyHunterPlayerComponent comp = PathsroleComponents.getBountyHunterComponent(player);
        if (comp != null) {
            comp.clear();
        }
    }

    public static void endRound(ServerLevel level) {
        for (ServerPlayer sp : level.players()) {
            BountyHunterPlayerComponent comp = PathsroleComponents.getBountyHunterComponent(sp);
            if (comp == null) {
                continue;
            }
            comp.init();
        }
    }

    public static RoleHooks hooks() {
        var handler = new BountyHunterEvents();
        return RoleHooks.builder().combat(handler).lifecycle(handler).build();
    }
}
