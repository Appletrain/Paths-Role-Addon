package org.agmas.pathsrole.network;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.agmas.pathsrole.ShrineShopType;
import org.agmas.pathsrole.content.item.ShrineItem;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ShrineSequence;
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
        if (payload == null || payload.faction() == null) return;
        var server = context.server();
        if (server == null || !server.isRunning()) return;

        server.execute(() -> {
            if (!server.isRunning()) return;
            ServerPlayer player = context.player();
            if (player == null) return;

            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(player.serverLevel());
            if (game == null || !game.isRunning() || !game.isRole(player, ModRoles.REIMU)) {
                return;
            }
            if (!PlayerParticipation.isActive(player)) {
                return;
            }
            if (player.hasEffect(org.agmas.noellesroles.init.ModEffects.SKILL_BANED)
                    || player.hasEffect(org.agmas.noellesroles.init.ModEffects.SAFE_TIME)) {
                return;
            }

            ItemStack handItem = player.getItemInHand(InteractionHand.MAIN_HAND);
            if (!handItem.is(ModItems.SHRINE)) {
                handItem = player.getItemInHand(InteractionHand.OFF_HAND);
                if (!handItem.is(ModItems.SHRINE)) {
                    return;
                }
            }

            long nowTick = server.getTickCount();
            long cooldownRemainingTicks = ShrineItem.getReimuCooldownRemainingTicks(nowTick);
            if (cooldownRemainingTicks > 0) {
                long seconds = (cooldownRemainingTicks + 19L) / 20L;
                player.displayClientMessage(
                        Component.translatable("message.pathsrole.shrine.cooldown", seconds),
                        true);
                return;
            }

            int givenCount = 0;
            int alreadyHadCount = 0;
            int removedCount = 0;

            for (ServerPlayer target : server.getPlayerList().getPlayers()) {
                if (target == null || !PlayerParticipation.isActive(target)) continue;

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
                            Component.translatable("message.pathsrole.shrine.box_granted"),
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

            handItem.shrink(1);
            ShrineItem.setReimuCooldownEndTick(nowTick + ShrineItem.REIMU_COOLDOWN_TICKS);

            Component factionComp = Component.translatable(payload.faction() == Faction.KILLER
                    ? "message.pathsrole.shrine.faction.killer"
                    : "message.pathsrole.shrine.faction.innocent");
            player.displayClientMessage(
                    Component.translatable("message.pathsrole.shrine.distributed",
                            factionComp, givenCount, alreadyHadCount, removedCount),
                    true);
        });
    }
}