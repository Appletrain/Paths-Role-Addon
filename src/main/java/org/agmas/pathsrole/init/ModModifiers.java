package org.agmas.pathsrole.init;

import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.event.OnGameEnd;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import org.agmas.harpymodloader.component.WorldModifierComponent;
import org.agmas.harpymodloader.modifiers.HMLModifiers;
import org.agmas.harpymodloader.modifiers.SREModifier;
import org.agmas.pathsrole.PathsRoleMod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class ModModifiers {

    public static SREModifier REIMU_CURSE;
    public static final Map<UUID, Long> LAST_COIN_DEDUCT_TICK = new HashMap<>();
    public static final Set<UUID> BLINDNESS_APPLIED_PLAYERS = new HashSet<>();

    public static void init() {
        REIMU_CURSE = HMLModifiers.registerModifier(new SREModifier(
                PathsRoleMod.id("reimu_curse"), 0xFF8B0000, null, null, false, true))
                .setDefaultEnableChance(0);
        PathsRoleMod.LOGGER.info("Registered modifier: {}", REIMU_CURSE.identifier());

        // 局末无条件清理：上游在结算时会先清空 WorldModifierComponent，
        // 导致下面 tick 里「是否还带着诅咒修饰符」的判断永远不成立，静态表会跨局泄漏。
        OnGameEnd.EVENT.register((level, gameWorldComponent) -> {
            LAST_COIN_DEDUCT_TICK.clear();
            BLINDNESS_APPLIED_PLAYERS.clear();
            if (level == null) {
                return;
            }
            for (ServerPlayer player : level.players()) {
                player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                player.removeEffect(MobEffects.UNLUCK);
            }
        });

        // 每 tick 维持诅咒效果（丢了才补），用服务端 tick 计时避免 TPS 波动导致加速扣款
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            long nowTick = server.getTickCount();
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (!PlayerParticipation.isActive(player)) {
                    continue;
                }
                SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(player.serverLevel());
                if (gameWorld == null || !gameWorld.isRunning()) {
                    continue;
                }
                WorldModifierComponent modifiers = WorldModifierComponent.KEY.get(player.serverLevel());
                if (modifiers == null || !modifiers.isModifier(player.getUUID(), REIMU_CURSE)) {
                    continue;
                }
                if (!player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)) {
                    player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 999999, 2, false, false, true));
                }
                if (!BLINDNESS_APPLIED_PLAYERS.contains(player.getUUID())) {
                    player.addEffect(new MobEffectInstance(MobEffects.UNLUCK, 200, 0, false, false, true));
                    BLINDNESS_APPLIED_PLAYERS.add(player.getUUID());
                }
                Long lastTick = LAST_COIN_DEDUCT_TICK.get(player.getUUID());
                if (lastTick != null && nowTick - lastTick < 1200L) {
                    continue;
                }
                SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(player);
                if (shop == null) {
                    continue;
                }
                shop.replaceBalance(Math.max(0, shop.balance - 10), LedgerCategory.MODIFIER_EFFECT);
                shop.sync();
                LAST_COIN_DEDUCT_TICK.put(player.getUUID(), nowTick);
                player.displayClientMessage(
                        Component.translatable("message.pathsrole.reimu_curse.coin_deduct")
                                .withStyle(ChatFormatting.RED),
                        true);
            }
        });

        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            LAST_COIN_DEDUCT_TICK.clear();
            BLINDNESS_APPLIED_PLAYERS.clear();
        });
    }
}
