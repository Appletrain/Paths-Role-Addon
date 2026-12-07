package org.agmas.pathsrole.content.item;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class BanListItem extends Item {

    private static Runnable screenOpener;

    public BanListItem(Properties properties) {
        super(properties);
    }

    public static void setScreenOpener(Runnable opener) {
        screenOpener = opener;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player user, InteractionHand hand) {
        ItemStack stack = user.getItemInHand(hand);

        if (user.isSpectator()) {
            return InteractionResultHolder.pass(stack);
        }

        if (level.isClientSide()) {
            if (screenOpener != null) {
                screenOpener.run();
            }
            return InteractionResultHolder.success(stack);
        }

        return InteractionResultHolder.pass(stack);
    }
}