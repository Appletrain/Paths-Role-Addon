package org.agmas.pathsrole.content.item;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.agmas.pathsrole.ShrineShopType;
import org.agmas.pathsrole.network.ShrinePurchaseCountSyncPayload;
import org.agmas.pathsrole.server.ShrinePurchaseTracker;

import java.util.function.Consumer;

public class ShrineDonationBoxItem extends BlockItem {
    private static Consumer<Level> screenOpener = level -> {};

    public ShrineDonationBoxItem(Block block, Properties properties) {
        super(block, properties);
    }

    public static void setScreenOpener(Consumer<Level> opener) {
        screenOpener = opener;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (level.isClientSide()) {
            screenOpener.accept(level);
            return InteractionResultHolder.success(stack);
        }

        if (player instanceof ServerPlayer sp) {
            ShrinePurchaseCountSyncPayload countPayload = new ShrinePurchaseCountSyncPayload(
                    ShrinePurchaseTracker.getRemaining(ShrineShopType.KILLER),
                    ShrinePurchaseTracker.getRemaining(ShrineShopType.NEUTRAL_KILLER),
                    ShrinePurchaseTracker.getPlayerRemaining(sp.getUUID()),
                    ShrinePurchaseTracker.getRemaining(ShrineShopType.INNOCENT),
                    ShrinePurchaseTracker.isSpecialNeutralPotionPurchased(sp.getUUID()),
                    ShrinePurchaseTracker.hasPlayerBoughtBroom(sp.getUUID())
            );
            ServerPlayNetworking.send(sp, countPayload);
        }

        return InteractionResultHolder.success(stack);
    }
}