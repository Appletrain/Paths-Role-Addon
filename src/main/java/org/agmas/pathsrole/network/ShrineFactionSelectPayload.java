package org.agmas.pathsrole.network;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameUtils;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.agmas.noellesroles.game.roles.innocence.fool.ShrineSequence;
import org.agmas.pathsrole.ShrineShopType;
import org.agmas.pathsrole.content.item.ShrineItem;
import org.agmas.pathsrole.init.ModItems;
import org.agmas.pathsrole.init.ModRoles;
import org.agmas.pathsrole.server.ShrinePurchaseTracker;
import org.jetbrains.annotations.NotNull;

public record ShrineFactionSelectPayload(Faction faction) implements CustomPacketPayload {

    public enum Faction {
        KILLER,
        INNOCENT
    }

    public static final CustomPacketPayload.Type<ShrineFactionSelectPayload> ID =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pathsrole", "shrine_faction_select"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ShrineFactionSelectPayload> CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeEnum(payload.faction()),
            (buf) -> new ShrineFactionSelectPayload(buf.readEnum(Faction.class))
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return ID;
    }

    private static boolean hasShrineBox(ServerPlayer player) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(ModItems.SHRINE_DONATION_BOX)) return true;
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.is(ModItems.SHRINE_DONATION_BOX)) return true;
        }
        return false;
    }

    private static void removeShrineBoxes(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(ModItems.SHRINE_DONATION_BOX)) {
                player.getInventory().setItem(i, ItemStack.EMPTY);
            }
        }
    }

    public static void handle(ShrineFactionSelectPayload payload, ServerPlayNetworking.Context context) {
        ServerPlayer player = context.player();
        if (player == null) return;

        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(player.serverLevel());
        if (game == null || !game.isRunning() || !game.isRole(player, ModRoles.REIMU)) {
            return;
        }
        // 死后/旁观的灵梦不能再发赛钱箱
        if (!GameUtils.isPlayerAliveAndSurvival(player)) {
            return;
        }

        ItemStack handItem = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (!handItem.is(ModItems.SHRINE)) {
            return;
        }

        long cooldownRemaining = ShrineItem.getReimuCooldownRemaining();
        if (cooldownRemaining > 0) {
            player.displayClientMessage(
                    Component.literal("§c神社冷却中，剩余 " + (cooldownRemaining / 1000) + " 秒"),
                    true);
            return;
        }

        int givenCount = 0;
        int alreadyHadCount = 0;
        int removedCount = 0;

        for (ServerPlayer target : player.server.getPlayerList().getPlayers()) {
            if (target == null || target.isSpectator()) continue;

            // 每个玩家要用「他自己所在维度」的对局组件查角色，否则跨维度的队友会被当成没有职业
            SREGameWorldComponent targetGame = SREGameWorldComponent.KEY.get(target.level());
            var role = targetGame != null ? targetGame.getRole(target) : null;
            if (role == null) continue;

            boolean matches = switch (payload.faction()) {
                case KILLER -> role.canUseKiller() || role.isNeutralForKiller();
                case INNOCENT -> role.isInnocent();
            };

            if (!matches) continue;

            if (ShrineSequence.isPlayerBanned(target.getUUID())) {
                if (hasShrineBox(target)) {
                    removeShrineBoxes(target);
                    removedCount++;
                }
                continue;
            }

            if (hasShrineBox(target)) {
                alreadyHadCount++;
            } else {
                ItemStack box = ModItems.SHRINE_DONATION_BOX.getDefaultInstance();
                if (!target.getInventory().add(box)) {
                    target.drop(box, false);
                }
                target.displayClientMessage(
                        Component.literal("§d巫女赐予了你一个神社赛钱箱"),
                        true);
                givenCount++;
            }
        }

        if (payload.faction() == Faction.KILLER) {
            ShrinePurchaseTracker.resetPurchasesForType(ShrineShopType.KILLER);
            ShrinePurchaseTracker.resetPurchasesForType(ShrineShopType.NEUTRAL_KILLER);
        } else {
            ShrinePurchaseTracker.resetPurchasesForType(ShrineShopType.INNOCENT);
        }

        player.getItemInHand(InteractionHand.MAIN_HAND).shrink(1);
        ShrineItem.setReimuCooldownEnd(System.currentTimeMillis() + 60000);

        String factionName = payload.faction() == Faction.KILLER ? "杀手阵营" : "无辜者阵营";
        StringBuilder msg = new StringBuilder("§a已向").append(factionName).append("发放 §e").append(givenCount).append(" §a个赛钱箱");
        if (alreadyHadCount > 0) {
            msg.append("（").append(alreadyHadCount).append(" 人已有，购买次数已重置）");
        } else {
            msg.append("，购买次数已重置");
        }
        if (removedCount > 0) {
            msg.append(" §c‖ 已收回 ").append(removedCount).append(" 个被拉黑玩家的赛钱箱");
        }
        player.displayClientMessage(Component.literal(msg.toString()), true);
    }
}