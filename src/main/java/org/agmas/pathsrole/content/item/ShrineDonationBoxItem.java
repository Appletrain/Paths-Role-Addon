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
            sendCountSync(sp);
        }

        return InteractionResultHolder.success(stack);
    }

    /**
     * 这个物品的用途是「拿着右键打开神社商店」，不是建筑方块。
     * 它继承 {@link BlockItem}，默认的 useOn 会把方块放到地上——既会堵列车门，
     * 又和方块上方的「右键打开巫女的小商店」悬浮字矛盾（方块本身没有交互）。
     * 这里直接拦掉放置，右键方块等同于右键使用物品。
     */
    @Override
    public net.minecraft.world.InteractionResult useOn(net.minecraft.world.item.context.UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        InteractionResultHolder<ItemStack> result = use(context.getLevel(), player, context.getHand());
        return result.getResult();
    }

    private static void sendCountSync(ServerPlayer sp) {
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
}