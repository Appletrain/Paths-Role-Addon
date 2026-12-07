package org.agmas.pathsrole.content.item;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.agmas.pathsrole.init.ModRoles;

public class ShrineItem extends Item {

    public static final int REIMU_COOLDOWN_TICKS = 60 * 20;
    private static long reimuCooldownEndTick = 0;
    private static Runnable screenOpener;

    public ShrineItem(Item.Properties properties) {
        super(properties);
    }

    public static void setScreenOpener(Runnable opener) {
        screenOpener = opener;
    }

    public static long getReimuCooldownRemainingTicks(long currentTick) {
        return Math.max(0L, reimuCooldownEndTick - currentTick);
    }

    public static void setReimuCooldownEndTick(long endTick) {
        reimuCooldownEndTick = endTick;
    }

    public static void resetReimuTracking() {
        reimuCooldownEndTick = 0;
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

        if (!(user instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.pass(stack);
        }

        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(serverPlayer.level());
        if (game == null || !game.isRole(serverPlayer, ModRoles.REIMU)) {
            return InteractionResultHolder.pass(stack);
        }

        return InteractionResultHolder.success(stack);
    }
}