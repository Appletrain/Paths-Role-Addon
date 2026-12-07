package org.agmas.pathsrole.content.item;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class HuahuaDollCouponItem extends Item {

    private static Runnable screenOpener;

    public HuahuaDollCouponItem(Item.Properties properties) {
        super(properties);
    }

    public static void setScreenOpener(Runnable opener) {
        screenOpener = opener;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level world, Player user, InteractionHand hand) {
        if (world == null || user == null || hand == null) {
            return InteractionResultHolder.pass(ItemStack.EMPTY);
        }
        ItemStack stack = user.getItemInHand(hand);
        if (stack == null || stack.isEmpty()) {
            return InteractionResultHolder.pass(ItemStack.EMPTY);
        }
        if (user.isSpectator()) {
            return InteractionResultHolder.pass(stack);
        }
        if (world.isClientSide() && screenOpener != null) {
            screenOpener.run();
        }
        return InteractionResultHolder.success(stack);
    }
}