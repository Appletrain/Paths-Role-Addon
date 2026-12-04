package org.agmas.pathsrole.content.item;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class DetonateButtonItem extends Item {

    /**
     * 客户端动作由 PathsRoleModClient 注入，公共类不直接引用任何客户端类，
     * 避免专用服字节码里出现 ClientPlayNetworking 引用。
     */
    private static Runnable clientDetonate = () -> {};

    public DetonateButtonItem(Properties properties) {
        super(properties);
    }

    public static void setClientDetonate(Runnable action) {
        clientDetonate = action != null ? action : () -> {};
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (player.isSpectator()) {
            return InteractionResultHolder.pass(stack);
        }

        if (level.isClientSide) {
            clientDetonate.run();
        }

        return InteractionResultHolder.success(stack);
    }
}
