package org.agmas.pathsrole.network;

import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.util.ShopEntry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.agmas.noellesroles.init.ModEffects;
import org.agmas.pathsrole.ShrineShopType;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ShrineSequence;
import org.agmas.pathsrole.init.ModItems;
import org.agmas.pathsrole.init.ModRoles;
import org.agmas.pathsrole.server.ShrinePurchaseTracker;
import org.agmas.pathsrole.shop.ShrineShopCatalog;
import org.jetbrains.annotations.NotNull;

public record ShrinePurchasePayload(ItemStack item, int price, ShrineShopType shopType) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ShrinePurchasePayload> ID =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pathsrole", "shrine_purchase"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ShrinePurchasePayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                ItemStack.STREAM_CODEC.encode(buf, payload.item());
                buf.writeInt(payload.price());
                buf.writeEnum(payload.shopType());
            },
            (buf) -> new ShrinePurchasePayload(
                    ItemStack.STREAM_CODEC.decode(buf),
                    buf.readInt(),
                    buf.readEnum(ShrineShopType.class)
            )
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return ID;
    }

    public static void handle(ShrinePurchasePayload payload, ServerPlayNetworking.Context context) {
        ServerPlayer buyer = context.player();
        if (buyer == null) return;

        ItemStack requested = payload.item();
        ShrineShopType shopType = payload.shopType();
        if (requested == null || requested.isEmpty() || shopType == null) {
            return;
        }

        if (context.server() == null || !context.server().isRunning()) return;

        context.server().execute(() -> {
            if (!PlayerParticipation.isActive(buyer)) return;

            // 神社在开局安全时间内不营业，避免一开局就拿到刀/枪
            if (buyer.hasEffect(ModEffects.SAFE_TIME)) {
                buyer.displayClientMessage(
                        Component.translatable("message.pathsrole.shrine_shop.safe_time")
                                .withStyle(ChatFormatting.RED),
                        true);
                return;
            }

            // The shop is opened by holding the shrine donation box; the server must
            // enforce that prerequisite too, not only the client UI.
            if (!buyer.getMainHandItem().is(ModItems.SHRINE_DONATION_BOX)
                    && !buyer.getOffhandItem().is(ModItems.SHRINE_DONATION_BOX)) {
                buyer.displayClientMessage(
                        Component.translatable("message.pathsrole.shrine_shop.not_allowed")
                                .withStyle(ChatFormatting.RED),
                        true);
                return;
            }

            if (ShrineSequence.isPlayerBanned(buyer.getUUID())) {
                buyer.displayClientMessage(
                        Component.translatable("message.pathsrole.shrine_shop.not_allowed")
                                .withStyle(ChatFormatting.RED),
                        true);
                return;
            }

            SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(buyer.serverLevel());
            if (gameWorld == null || !gameWorld.isRunning()) return;

            SRERole role = gameWorld.getRole(buyer);
            if (role == null) return;

            boolean isReimu = gameWorld.isRole(buyer, ModRoles.REIMU);
            if (!isReimu && !isShopTypeForRole(shopType, role)) {
                return;
            }

            // The server catalog is authoritative. The client item is only used to
            // identify which entry the player clicked; the price and stack come from
            // the server, never from the payload.
            ShopEntry matchedEntry = findMatchingEntry(shopType, requested);
            if (matchedEntry == null) {
                buyer.displayClientMessage(
                        Component.translatable("message.pathsrole.shrine_shop.not_allowed")
                                .withStyle(ChatFormatting.RED),
                        true);
                return;
            }

            ItemStack item = matchedEntry.stack().copy();
            item.setCount(1);
            int price = matchedEntry.price();
            if (price <= 0) {
                return;
            }

            boolean isBroom = item.is(ModItems.BROOM);

            if (isBroom) {
                if (!ShrinePurchaseTracker.canPlayerBuyBroom(buyer.getUUID())) {
                    buyer.displayClientMessage(
                            Component.translatable("message.pathsrole.shrine_shop.broom_already_bought")
                                    .withStyle(ChatFormatting.RED),
                            true);
                    return;
                }
            } else if (shopType == ShrineShopType.SPECIAL_NEUTRAL) {
                if (!ShrinePurchaseTracker.canPlayerPurchase(buyer.getUUID())) {
                    buyer.displayClientMessage(
                            Component.translatable("message.pathsrole.shrine_shop.no_remaining_purchases")
                                    .withStyle(ChatFormatting.RED),
                            true);
                    return;
                }

                boolean isPotionItem = item.is(Items.POTION)
                        && item.has(DataComponents.POTION_CONTENTS);
                if (isPotionItem && !ShrinePurchaseTracker.isSpecialNeutralPotionAvailable(buyer.getUUID())) {
                    buyer.displayClientMessage(
                            Component.translatable("message.pathsrole.shrine_shop.potion_already_bought")
                                    .withStyle(ChatFormatting.RED),
                            true);
                    return;
                }
            } else {
                // === 普通阵营购买次数检查 ===
                // 灵梦作为神社巫女可自由采购，不受各阵营 3 次上限约束
                if (!isReimu && !ShrinePurchaseTracker.hasRemaining(shopType)) {
                    buyer.displayClientMessage(
                            Component.translatable("message.pathsrole.shrine_shop.no_remaining_purchases")
                                    .withStyle(ChatFormatting.RED),
                            true);
                    return;
                }
            }

            SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(buyer);
            if (shop == null) {
                return;
            }

            if (shop.balance < price) {
                buyer.displayClientMessage(
                        Component.translatable("message.pathsrole.shrine_shop.not_enough_money")
                                .withStyle(ChatFormatting.RED),
                        true);
                return;
            }

            // 扣除购买次数
            if (isBroom) {
                ShrinePurchaseTracker.recordBroomPurchase(buyer.getUUID());
            } else if (shopType == ShrineShopType.SPECIAL_NEUTRAL) {
                ShrinePurchaseTracker.recordPlayerPurchase(buyer.getUUID());

                boolean isPotionItem = item.is(Items.POTION)
                        && item.has(DataComponents.POTION_CONTENTS);
                if (isPotionItem) {
                    ShrinePurchaseTracker.markSpecialNeutralPotionPurchased(buyer.getUUID());
                }
            } else if (!isReimu) {
                // 灵梦的购买不占用其他阵营的共享次数
                ShrinePurchaseTracker.consume(shopType);
            }
            int remaining = shopType == ShrineShopType.SPECIAL_NEUTRAL
                    ? ShrinePurchaseTracker.getPlayerRemaining(buyer.getUUID())
                    : ShrinePurchaseTracker.getRemaining(shopType);

            shop.replaceBalance(shop.balance - price, LedgerCategory.MODIFIER_EFFECT);
            shop.sync();

            ItemStack toGive = item.copy();
            if (toGive.is(io.wifi.starrailexpress.index.TMMItems.KNIFE)
                    && io.wifi.starrailexpress.game.KillerKnifeDurability.isDurabilityModeEnabled(buyer.level())) {
                if (!io.wifi.starrailexpress.game.KillerKnifeDurability.refreshDepletedKnives(buyer)) {
                    io.wifi.starrailexpress.game.KillerKnifeDurability.applyFreshDurability(toGive);
                    org.agmas.noellesroles.utils.RoleUtils.giveOrDropItem(buyer, toGive);
                }
            } else {
                org.agmas.noellesroles.utils.RoleUtils.giveOrDropItem(buyer, toGive);
            }

            buyer.level().playSound(null, buyer.getX(), buyer.getY(), buyer.getZ(),
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.5f, 1.2f);

            buyer.displayClientMessage(
                    Component.translatable("message.pathsrole.shrine_shop.purchase_success",
                            item.getDisplayName().getString(), price)
                            .withStyle(ChatFormatting.GREEN),
                    false);

            // 提示该阵营剩余次数
            int remainingMax = shopType == ShrineShopType.SPECIAL_NEUTRAL
                    ? ShrinePurchaseTracker.getSpecialNeutralMaxPerPlayer()
                    : ShrinePurchaseTracker.getMaxPurchases();

            buyer.displayClientMessage(
                    Component.translatable("message.pathsrole.shrine_shop.remaining_count",
                            remaining, remainingMax)
                            .withStyle(ChatFormatting.AQUA),
                    true);

            // 购买后立即回发剩余次数，避免界面停留在打开时的旧数字
            sendCountSync(buyer);

            int tax = price / 5;
            if (tax <= 0) {
                return;
            }

            ServerLevel level = buyer.serverLevel();
            if (level == null) return;

            for (ServerPlayer sp : level.players()) {
                // 灵梦自己买东西不该把税金退给自己（否则等于永久 8 折）
                if (sp == buyer) {
                    continue;
                }
                if (!gameWorld.isRole(sp, ModRoles.REIMU)) {
                    continue;
                }
                SREPlayerShopComponent reimuShop = SREPlayerShopComponent.KEY.get(sp);
                if (reimuShop != null) {
                    reimuShop.award(tax, LedgerCategory.MODIFIER_EFFECT);
                }
                sp.displayClientMessage(
                        Component.translatable("message.pathsrole.shrine_tax.received",
                                buyer.getName().getString(), tax)
                                .withStyle(ChatFormatting.GOLD),
                        false);
                return;
            }
        });
    }

    private static void sendCountSync(ServerPlayer player) {
        if (player == null || player.hasDisconnected()) return;
        ShrinePurchaseCountSyncPayload countPayload = new ShrinePurchaseCountSyncPayload(
                ShrinePurchaseTracker.getRemaining(ShrineShopType.KILLER),
                ShrinePurchaseTracker.getRemaining(ShrineShopType.NEUTRAL_KILLER),
                ShrinePurchaseTracker.getPlayerRemaining(player.getUUID()),
                ShrinePurchaseTracker.getRemaining(ShrineShopType.INNOCENT),
                ShrinePurchaseTracker.isSpecialNeutralPotionPurchased(player.getUUID()),
                ShrinePurchaseTracker.hasPlayerBoughtBroom(player.getUUID())
        );
        ServerPlayNetworking.send(player, countPayload);
    }

    private static ShopEntry findMatchingEntry(ShrineShopType shopType, ItemStack requested) {
        for (ShopEntry entry : ShrineShopCatalog.getEntries(shopType)) {
            if (entry == null || entry.stack() == null) {
                continue;
            }
            if (ItemStack.isSameItemSameComponents(entry.stack(), requested)) {
                return entry;
            }
        }
        return null;
    }

    private static boolean isShopTypeForRole(ShrineShopType type, SRERole role) {
        return switch (type) {
            case KILLER -> role.canUseKiller();
            case NEUTRAL_KILLER -> role.isNeutralForKiller();
            case INNOCENT -> role.isInnocent();
            case SPECIAL_NEUTRAL -> role.isNeutrals();
        };
    }
}
