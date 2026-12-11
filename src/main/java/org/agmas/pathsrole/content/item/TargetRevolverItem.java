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
        if (tag.contains(HUNTER_UUID_KEY) && tag.hasUUID(HUNTER_UUID_KEY)) {
            return tag.getUUID(HUNTER_UUID_KEY);
        }
        return null;
    }

    /**
     * 注册「开枪后是否掉落真左轮」的纵深防御：靶向左轮永远不该被当成真左轮掉在地上。
     * 原来只靠 {@code TargetRevolverGunShootMixin}（require = 0）拦截，Mixin 一失效，
     * 朝无辜队友开枪就会把靶向左轮原地置换为无限制真左轮。
     */
    public static void registerEvents() {
        io.wifi.starrailexpress.event.AllowShootRevolverDrop.EVENT.register((shooter, target) -> {
            if (shooter != null && shooter.getMainHandItem().is(org.agmas.pathsrole.init.ModItems.TARGET_REVOLVER)) {
                return io.wifi.starrailexpress.util.TrueFalseResult.FALSE;
            }
            return io.wifi.starrailexpress.util.TrueFalseResult.PASS;
        });
        io.wifi.starrailexpress.event.OnRevolverUsed.EVENT.register((shooter, target) -> {
            if (shooter instanceof net.minecraft.server.level.ServerPlayer sp && !sp.isCreative()) {
                ItemStack stack = sp.getMainHandItem();
                if (stack.is(org.agmas.pathsrole.init.ModItems.TARGET_REVOLVER)) {
                    stack.hurtAndBreak(1, sp, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
                }
            }
        });
    }

    @Override
    public InteractionResultHolder<ItemStack> use(@NotNull Level world, @NotNull Player user, InteractionHand hand) {
        ItemStack stack = user.getItemInHand(hand);

        if (user.isSpectator()) {
            return InteractionResultHolder.pass(stack);
        }
        if (stack.isDamageableItem() && stack.getDamageValue() >= stack.getMaxDamage()) {
            return InteractionResultHolder.fail(stack);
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
