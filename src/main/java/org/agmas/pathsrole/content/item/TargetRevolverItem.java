package org.agmas.pathsrole.content.item;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class TargetRevolverItem extends Item {

    private static final String HUNTER_UUID_KEY = "hunter_uuid";

    /**
     * 客户端开火逻辑（准星、枪声、粒子）由 PathsRoleModClient 注入。
     * 公共类不直接引用 SREClient / HandParticle / ClientPlayNetworking，
     * 专用服字节码里就不会出现客户端类引用。
     */
    @FunctionalInterface
    public interface ClientUseHandler {
        InteractionResultHolder<ItemStack> use(Level world, Player user, ItemStack stack);
    }

    private static ClientUseHandler clientUse = (world, user, stack) -> InteractionResultHolder.pass(stack);

    public TargetRevolverItem(Properties settings) {
        super(settings.durability(4));
    }

    public static void setClientUseHandler(ClientUseHandler handler) {
        clientUse = handler != null ? handler : (world, user, stack) -> InteractionResultHolder.pass(stack);
    }

    public static void setHunterUUID(ItemStack stack, UUID hunterUUID) {
        if (hunterUUID == null) {
            return;
        }
        stack.update(DataComponents.CUSTOM_DATA, CustomData.EMPTY, data -> {
            CompoundTag tag = data.copyTag();
            tag.putUUID(HUNTER_UUID_KEY, hunterUUID);
            return CustomData.of(tag);
        });
    }

    @Nullable
    public static UUID getHunterUUID(ItemStack stack) {
        CustomData data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = data.copyTag();
        if (tag.contains(HUNTER_UUID_KEY)) {
            return tag.getUUID(HUNTER_UUID_KEY);
        }
        return null;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(@NotNull Level world, @NotNull Player user, InteractionHand hand) {
        ItemStack stack = user.getItemInHand(hand);

        if (user.isSpectator()) {
            return InteractionResultHolder.pass(stack);
        }

        if (world.isClientSide) {
            return clientUse.use(world, user, stack);
        }

        SREGameWorldComponent gameWorldComponent = SREGameWorldComponent.KEY.get(world);
        if (gameWorldComponent != null) {
            final var role = gameWorldComponent.getRole(user);
            if (role != null && !role.onUseGun(user)) {
                return InteractionResultHolder.fail(stack);
            }
        }
        return InteractionResultHolder.consume(stack);
    }
}
