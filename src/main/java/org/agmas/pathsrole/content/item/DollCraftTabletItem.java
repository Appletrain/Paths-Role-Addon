package org.agmas.pathsrole.content.item;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class DollCraftTabletItem extends Item {

    public DollCraftTabletItem(Item.Properties properties) {
        super(properties);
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
        if (world.isClientSide()) {
            openDollCraftScreen();
        }
        return InteractionResultHolder.consume(stack);
    }

    @Environment(EnvType.CLIENT)
    private void openDollCraftScreen() {
        net.minecraft.client.Minecraft.getInstance().setScreen(
                new org.agmas.pathsrole.client.screen.DollCraftScreen());
    }
}