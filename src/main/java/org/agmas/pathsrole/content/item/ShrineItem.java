package org.agmas.pathsrole.content.item;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.world.level.Level;
import org.agmas.pathsrole.init.ModRoles;

public class ShrineItem extends Item {

    private static final long REIMU_COOLDOWN_MS = 60_000;
    private static long reimuCooldownEnd = 0;

    public ShrineItem(Item.Properties properties) {
        super(properties);
    }

    public static long getReimuCooldownRemaining() {
        return Math.max(0, reimuCooldownEnd - System.currentTimeMillis());
    }

    public static void setReimuCooldownEnd(long end) {
        reimuCooldownEnd = end;
    }

    public static void resetReimuTracking() {
        reimuCooldownEnd = 0;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player user, InteractionHand hand) {
        ItemStack stack = user.getItemInHand(hand);

        if (level.isClientSide()) {
            openFactionSelectScreen();
            return InteractionResultHolder.success(stack);
        }

        if (!(user instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.pass(stack);
        }

        if (user.isSpectator()) {
            return InteractionResultHolder.pass(stack);
        }

        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(serverPlayer.level());
        if (game == null || !game.isRole(serverPlayer, ModRoles.REIMU)) {
            return InteractionResultHolder.pass(stack);
        }

        return InteractionResultHolder.success(stack);
    }

    @Environment(EnvType.CLIENT)
    private void openFactionSelectScreen() {
        net.minecraft.client.Minecraft.getInstance().setScreen(
                new org.agmas.pathsrole.client.screen.ShrineFactionSelectScreen());
    }
}