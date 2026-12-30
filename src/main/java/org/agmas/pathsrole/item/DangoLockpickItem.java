package org.agmas.pathsrole.item;

import io.wifi.starrailexpress.content.block.SmallDoorBlock;
import io.wifi.starrailexpress.content.block_entity.SmallDoorBlockEntity;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.index.TMMItems;
import io.wifi.starrailexpress.index.TMMSounds;
import io.wifi.starrailexpress.util.AdventureUsable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoItems;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoUpstream;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.UUID;

/**
 * 团子变成的开锁器（第三形态，复刻上游 LockpickItem 的潜行右键逻辑）：
 *  - 与刀/盾同款 GeckoLib GeoItem + 皮肤粒子渲染（材质来自团子玩家皮肤），可被 READY 预览与 materialize 动画驱动；
 *  - 潜行 + 右键小门：封锁该小门（取下半块方块实体）并波及点击位置上下左右紧邻的小门，记录回放 recordDoorSeal，
 *    播上游 ITEM_LOCKPICK_DOOR 音效；非创造则按上游给 TMMItems.LOCKPICK 加物品冷却；
 *  - 潜行 + 右键可锁按钮：封锁按钮方块实体，非创造时记录回放 recordItemUse 并加同一冷却，同样播音效；
 *  - 不潜行时不拦截：交给小门/按钮原版逻辑（可正常开门/按按钮），与上游 LockpickItem 一致；
 *  - 真正封锁成功后按刀/盾同款“一次性形态物品”收尾：清掉持有者物品并让团子进入 200 秒粒子态；
 *  - 服务端防残留：团子脱离/碎裂/离线，或物品被复制到非持有者背包时，inventoryTick 自动清除且不掉落；
 *  - 潜行 + 右键空中 / 按 Q 仍走统一脱离清理（DangoEvents.onUseItem / handleDropKey）。
 */
public class DangoLockpickItem extends Item implements GeoItem, AdventureUsable {
    private static final String LOCKABLE_BUTTON_BLOCK_CLASS =
            "io.wifi.starrailexpress.content.block.LockableButtonBlock";
    private static final String UPSTREAM_SRE_CLASS = "io.wifi.starrailexpress.SRE";
    private static final String UPSTREAM_REPLAY_FIELD = "REPLAY_MANAGER";
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public DangoLockpickItem(Item.Properties properties) {
        super(properties);
        GeoItem.registerSyncedAnimatable(this);
    }

    /**
     * 服务端防残留：如果团子已经脱离/碎裂/离线，或这个开锁器被复制到非持有者背包，自动清除物品堆，绝不掉落。
     */
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level == null || level.isClientSide || stack == null || stack.isEmpty()) return;
        if (!(entity instanceof ServerPlayer holder) || holder.isRemoved()) return;
        UUID dangoId = DangoItems.readDangoUuid(stack);
        if (dangoId == null) return;
        if (!DangoItems.isLiveHeldDangoItem(holder, dangoId)) {
            // 只停止“正在使用的这个开锁器”，不能无差别打断持有者正在使用的其他物品
            ItemStack using = holder.getUseItem();
            boolean usingThisStack = holder.isUsingItem()
                    && (using == stack || ItemStack.isSameItemSameComponents(using, stack));
            stack.setCount(0);
            if (usingThisStack) holder.stopUsingItem();
            if (holder.getInventory() != null) holder.getInventory().setChanged();
            if (holder.containerMenu != null) holder.containerMenu.broadcastChanges();
        }
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context == null ? null : context.getPlayer();
        Level world = context == null ? null : context.getLevel();
        if (player == null || world == null) return InteractionResult.PASS;
        ItemStack stack = context.getItemInHand();
        UUID dangoId = DangoItems.readDangoUuid(stack);
        if (dangoId == null) return InteractionResult.PASS;
        try {
            BlockPos pos = context.getClickedPos();
            BlockState state = world.getBlockState(pos);
            // 1) 小门：只在潜行右键时封锁；不潜行时返回 PASS，由原版/上游门的正常交互决定是否开门
            if (state.getBlock() instanceof SmallDoorBlock) {
                if (!player.isShiftKeyDown()) return InteractionResult.PASS;
                BlockPos lowerPos = doorLowerPos(state, pos);
                if (!(world.getBlockEntity(lowerPos) instanceof SmallDoorBlockEntity entity)) {
                    return InteractionResult.PASS;
                }
                if (!world.isClientSide) {
                    if (!(player instanceof ServerPlayer holder)) return InteractionResult.PASS;
                    if (!DangoItems.isLiveHeldDangoForm(holder, dangoId, DangoPlayerComponent.FORM_LOCKPICK)) {
                        return InteractionResult.PASS;
                    }
                    if (!jamDoorEntity(entity)) return InteractionResult.PASS;
                    jamNearBy(world, pos);
                    recordDoorSeal(holder, lowerPos);
                    if (!holder.isCreative()) {
                        applyUpstreamLockpickCooldown(holder);
                    }
                    world.playSound(null, lowerPos.getX() + 0.5F, lowerPos.getY() + 1.0F, lowerPos.getZ() + 0.5F,
                            TMMSounds.ITEM_LOCKPICK_DOOR, SoundSource.BLOCKS, 1.0F, 1.0F);
                    DangoItems.consumeHeldDangoForm(holder, dangoId, DangoPlayerComponent.FORM_LOCKPICK);
                }
                return InteractionResult.SUCCESS;
            }
            // 2) 可锁按钮：运行时不导出到 role-api，按上游类名判定；同样只在潜行右键时封锁
            if (isLockableButtonBlock(state.getBlock())) {
                if (!player.isShiftKeyDown()) return InteractionResult.PASS;
                if (!(world.getBlockEntity(pos) instanceof SmallDoorBlockEntity entity)) {
                    return InteractionResult.PASS;
                }
                if (!world.isClientSide) {
                    if (!(player instanceof ServerPlayer holder)) return InteractionResult.PASS;
                    if (!DangoItems.isLiveHeldDangoForm(holder, dangoId, DangoPlayerComponent.FORM_LOCKPICK)) {
                        return InteractionResult.PASS;
                    }
                    if (!jamDoorEntity(entity)) return InteractionResult.PASS;
                    if (!holder.isCreative()) {
                        recordItemUse(holder, stack.getItem());
                        applyUpstreamLockpickCooldown(holder);
                    }
                    world.playSound(null, pos.getX() + 0.5F, pos.getY() + 1.0F, pos.getZ() + 0.5F,
                            TMMSounds.ITEM_LOCKPICK_DOOR, SoundSource.BLOCKS, 1.0F, 1.0F);
                    DangoItems.consumeHeldDangoForm(holder, dangoId, DangoPlayerComponent.FORM_LOCKPICK);
                }
                return InteractionResult.SUCCESS;
            }
            return super.useOn(context);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango lockpick useOn failed player={}",
                    player.getUUID(), t);
            return InteractionResult.PASS;
        }
    }

    /** 取小门下半块坐标（SmallDoorBlock.HALF 与 BlockStateProperties.DOUBLE_BLOCK_HALF 是同一属性）。 */
    private static BlockPos doorLowerPos(BlockState state, BlockPos pos) {
        if (state != null && state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            return pos.below();
        }
        return pos;
    }

    /**
     * 封锁方块实体：上游 DoorBlockEntity#jam()/LockableButtonBlockEntity#jam() 在 role-api 编译桩里没有导出，
     * 运行时完整 jar 里存在，用反射调用并读 isJammed() 验证确实生效。
     */
    private static boolean jamDoorEntity(SmallDoorBlockEntity entity) {
        if (entity == null) return false;
        DangoUpstream.invokeUpstream(entity, "jam");
        return entity.isJammed();
    }

    /** 与上游 LockpickItem#jamNearBy 完全一致：点击位置水平四邻的小门（下半块实体）一并封锁。 */
    private static void jamNearBy(Level world, BlockPos clickedPos) {
        if (world == null || clickedPos == null) return;
        Vec3i[] offsets = {
                new Vec3i(0, 0, -1), new Vec3i(0, 0, 1),
                new Vec3i(-1, 0, 0), new Vec3i(1, 0, 0)
        };
        for (Vec3i offset : offsets) {
            BlockPos pos = clickedPos.offset(offset);
            BlockState state = world.getBlockState(pos);
            if (state.getBlock() instanceof SmallDoorBlock) {
                BlockPos lowerPos = doorLowerPos(state, pos);
                if (world.getBlockEntity(lowerPos) instanceof SmallDoorBlockEntity entity) {
                    jamDoorEntity(entity);
                }
            }
        }
    }

    /** 上游可锁按钮类不在 role-api 中，按父类链类名判定（兼容其子类）。 */
    private static boolean isLockableButtonBlock(Block block) {
        if (block == null) return false;
        for (Class<?> c = block.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (LOCKABLE_BUTTON_BLOCK_CLASS.equals(c.getName())) return true;
        }
        return false;
    }

    /** 复刻上游 LockpickItem：非创造使用后给上游开锁器物品加冷却（GameConstants.ITEM_COOLDOWNS，默认 40 tick）。 */
    private static void applyUpstreamLockpickCooldown(ServerPlayer holder) {
        if (holder == null) return;
        if (TMMItems.LOCKPICK == null || GameConstants.ITEM_COOLDOWNS == null) return;
        holder.getCooldowns().addCooldown(TMMItems.LOCKPICK,
                GameConstants.ITEM_COOLDOWNS.getOrDefault(TMMItems.LOCKPICK, 40));
    }

    private static void recordDoorSeal(ServerPlayer holder, BlockPos lowerPos) {
        Object replay = DangoUpstream.readStaticField(UPSTREAM_SRE_CLASS, UPSTREAM_REPLAY_FIELD);
        if (replay == null) return;
        DangoUpstream.invokeUpstream(replay, "recordDoorSeal", holder.getUUID(), lowerPos);
    }

    private static void recordItemUse(ServerPlayer holder, Item item) {
        Object replay = DangoUpstream.readStaticField(UPSTREAM_SRE_CLASS, UPSTREAM_REPLAY_FIELD);
        if (replay == null || item == null) return;
        DangoUpstream.invokeUpstream(replay, "recordItemUse", holder.getUUID(),
                BuiltInRegistries.ITEM.getKey(item));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<DangoLockpickItem>(this, "main", 0,
                state -> state.setAndContinue(RawAnimation.begin().thenLoop("idle")))
                .triggerableAnim("materialize", RawAnimation.begin().thenPlay("materialize")));
    }
}
