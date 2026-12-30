package org.agmas.pathsrole.item;

import io.wifi.starrailexpress.content.block.SmallDoorBlock;
import io.wifi.starrailexpress.content.block_entity.SmallDoorBlockEntity;
import io.wifi.starrailexpress.content.item.api.SREItemProperties.DoorCustomOpenItem;
import io.wifi.starrailexpress.event.AllowPlayerOpenLockedDoor;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.index.TMMItems;
import io.wifi.starrailexpress.index.TMMSounds;
import io.wifi.starrailexpress.util.AdventureUsable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoItems;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoUpstream;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.UUID;

/**
 * 团子变成的开锁器（第三形态，复刻上游 LockpickItem 的潜行封锁逻辑并接管小门普通右键开门）：
 *  - 与刀/盾同款 GeckoLib GeoItem + 皮肤粒子渲染（材质来自团子玩家皮肤），可被 READY 预览与 materialize 动画驱动；
 *  - 实现上游 DoorCustomOpenItem：普通右键小门时接管上游 SmallDoorBlock.canOpenDoor 的判定顺序并实际开门，
 *    “关闭 -> 打开”成功才算使用（已开的门右键关闭、已封锁/爆炸/冷却/禁止开门都不算使用）；
 *  - 普通右键开门可开 2 次：第 1 次成功只标记团子“开锁器已使用 1 次”并保留开锁器，第 2 次成功才耗尽进入粒子态；
 *    已使用的开锁器禁止在手持状态切换形态，任何丢弃/丢失/持有者死亡脱离都按耗尽直接进入 200 秒粒子态；
 *  - 潜行 + 右键小门：仅当“之前未封锁 -> 本次 jam 后变为封锁”才算锁上；封锁该小门（取下半块方块实体）
 *    并波及点击位置上下左右紧邻的小门，记录回放 recordDoorSeal，播上游 ITEM_LOCKPICK_DOOR 音效；1 次即耗尽；
 *  - 潜行 + 右键可锁按钮：同样仅在从未封锁变封锁时算锁上，记录回放 recordItemUse 并加物品冷却；1 次即耗尽；
 *  - 非潜行右键可锁按钮保持原版按压（不消耗开锁器），与上游按钮交互一致；
 *  - 真正耗尽（第 2 次开门或潜行锁上成功）后按刀/盾同款“一次性形态物品”收尾：清掉持有者物品并让团子进入 200 秒粒子态；
 *  - 服务端防残留：团子脱离/碎裂/离线，或物品被复制到非持有者背包时，inventoryTick 自动清除且不掉落；
 *  - 不可放入收纳袋/容器物品（canFitInsideContainerItems=false），与上游禁止装入的绑定物品规则一致；
 *  - 潜行 + 右键空中 / 按 Q 仍走统一脱离清理（DangoEvents.onUseItem / handleDropKey）。
 */
public class DangoLockpickItem extends Item implements GeoItem, AdventureUsable, DoorCustomOpenItem {
    private static final String LOCKABLE_BUTTON_BLOCK_CLASS =
            "io.wifi.starrailexpress.content.block.LockableButtonBlock";
    private static final String UPSTREAM_SRE_CLASS = "io.wifi.starrailexpress.SRE";
    private static final String UPSTREAM_REPLAY_FIELD = "REPLAY_MANAGER";
    private static final String DISALLOW_OPEN_DOOR_CLASS = "io.wifi.starrailexpress.event.DisallowPlayerOpenDoor";
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public DangoLockpickItem(Item.Properties properties) {
        super(properties);
        GeoItem.registerSyncedAnimatable(this);
    }

    /** 团子形态物品不允许进入收纳袋/潜影盒等容器物品，避免脱离持有者保护。 */
    @Override
    public boolean canFitInsideContainerItems() {
        return false;
    }

    /**
     * 服务端防残留：如果团子已经脱离/碎裂/离线，或这个开锁器被复制到非持有者背包，自动清除物品堆，绝不掉落。
     */
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        try {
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
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango lockpick inventoryTick failed",
                    entity != null ? entity.getUUID() : null, t);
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
            if (pos == null) return InteractionResult.PASS;
            BlockState state = world.getBlockState(pos);
            if (state == null) return InteractionResult.PASS;
            boolean door = state.getBlock() instanceof SmallDoorBlock;
            boolean button = !door && isLockableButtonBlock(state.getBlock());
            // 非小门/可锁按钮：交回默认逻辑（潜行右键其它方块仍可回落到 DangoEvents 的统一脱离）
            if (!door && !button) return super.useOn(context);
            // 客户端预测统一返回 SUCCESS 消费本次方块交互，避免客户端因未消费而回落发送“使用物品”包，
            // 误触发 DangoEvents.onUseItem 的潜行右键脱离团子；真实成败、消耗与状态变化只由服务端判定。
            if (world.isClientSide) return InteractionResult.SUCCESS;
            if (!(player instanceof ServerPlayer holder)) return InteractionResult.FAIL;
            if (player.isShiftKeyDown()) {
                return jamDoorOrButton(holder, world, pos, state, door, stack, dangoId);
            }
            return door
                    ? openDoorWithLockpick(holder, world, pos, state, dangoId)
                    : pressLockableButton(holder, world, pos, state);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango lockpick useOn failed player={}",
                    player != null ? player.getUUID() : null, t);
            return InteractionResult.FAIL;
        }
    }

    /**
     * 潜行右键小门/可锁按钮：复刻上游 LockpickItem 的封锁逻辑。
     * 只有“之前未封锁 -> 本次 jam 后确实封锁”才算真正锁上并消耗开锁器；已封锁/无效目标返回 FAIL 不消耗也不脱离团子。
     */
    private static InteractionResult jamDoorOrButton(ServerPlayer holder, Level world, BlockPos pos, BlockState state,
                                                     boolean door, ItemStack stack, UUID dangoId) {
        if (holder == null || world == null || pos == null || state == null || stack == null || dangoId == null) {
            return InteractionResult.FAIL;
        }
        BlockPos entityPos = door ? doorLowerPos(state, pos) : pos;
        if (entityPos == null || !(world.getBlockEntity(entityPos) instanceof SmallDoorBlockEntity entity)) {
            return InteractionResult.FAIL;
        }
        if (!DangoItems.isLiveHeldDangoForm(holder, dangoId, DangoPlayerComponent.FORM_LOCKPICK)) {
            return InteractionResult.FAIL;
        }
        if (entity.isJammed()) return InteractionResult.FAIL;
        if (!jamDoorEntity(entity)) return InteractionResult.FAIL;
        if (door) {
            jamNearBy(world, pos);
            recordDoorSeal(holder, entityPos);
        } else if (!holder.isCreative()) {
            recordItemUse(holder, stack.getItem());
        }
        if (!holder.isCreative()) {
            applyUpstreamLockpickCooldown(holder);
        }
        playSoundSafe(world, entityPos.getX() + 0.5F, entityPos.getY() + 1.0F, entityPos.getZ() + 0.5F,
                TMMSounds.ITEM_LOCKPICK_DOOR, SoundSource.BLOCKS, 1.0F, 1.0F);
        return DangoItems.consumeHeldDangoForm(holder, dangoId, DangoPlayerComponent.FORM_LOCKPICK)
                ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }

    /**
     * 普通右键小门：实现上游 DoorCustomOpenItem 后接管原 canOpenDoor 判定，
     * 复刻上游顺序（冷却/爆炸/禁止开门 → 已开的门切换关闭 → 封锁/需要钥匙 → 打开）：
     * 仅当门从“关”真正变为“开”时才消耗开锁器；已开的门被右键关闭不算使用。
     */
    private static InteractionResult openDoorWithLockpick(ServerPlayer holder, Level world, BlockPos pos,
                                                          BlockState state, UUID dangoId) {
        if (holder == null || world == null || pos == null || state == null || dangoId == null) {
            return InteractionResult.FAIL;
        }
        BlockPos lowerPos = doorLowerPos(state, pos);
        if (lowerPos == null) return InteractionResult.FAIL;
        BlockState lowerState = world.getBlockState(lowerPos);
        if (lowerState == null || !(lowerState.getBlock() instanceof SmallDoorBlock doorBlock)) return InteractionResult.FAIL;
        if (!(world.getBlockEntity(lowerPos) instanceof SmallDoorBlockEntity entity)) return InteractionResult.FAIL;
        if (!DangoItems.isLiveHeldDangoForm(holder, dangoId, DangoPlayerComponent.FORM_LOCKPICK)) {
            return InteractionResult.FAIL;
        }
        if (entity.isInCooldown() || entity.isBlasted()) return InteractionResult.FAIL;
        if (!holder.isCreative() && disallowPlayerOpenDoor(holder)) return InteractionResult.FAIL;
        boolean wasOpen = doorBlock.isOpen(lowerState);
        boolean bypassLock = holder.isCreative() || AllowPlayerOpenLockedDoor.EVENT.invoker().allowOpen(holder);
        if (wasOpen && !bypassLock) {
            doorBlock.open(lowerState, world, entity, lowerPos);
            return InteractionResult.SUCCESS;
        }
        if (!bypassLock) {
            if (entity.isJammed()) {
                playSoundSafe(world, lowerPos.getX() + 0.5F, lowerPos.getY() + 1.0F, lowerPos.getZ() + 0.5F,
                        TMMSounds.BLOCK_DOOR_LOCKED, SoundSource.BLOCKS, 1.0F, 1.0F);
                holder.displayClientMessage(Component.translatable("tip.door.jammed"), true);
                return InteractionResult.FAIL;
            }
            boolean requiresKey = entity.getKeyName() != null && !entity.getKeyName().isEmpty();
            if (requiresKey) {
                // 开锁器视作上游 hasLockpick：可打开需要钥匙的门
                playSoundSafe(world, lowerPos.getX() + 0.5F, lowerPos.getY() + 1.0F, lowerPos.getZ() + 0.5F,
                        TMMSounds.ITEM_LOCKPICK_DOOR, SoundSource.BLOCKS, 1.0F, 1.0F);
            }
        }
        InteractionResult opened = doorBlock.open(lowerState, world, entity, lowerPos);
        if (opened == null || !opened.consumesAction()) return InteractionResult.FAIL;
        if (wasOpen) return InteractionResult.SUCCESS;
        // 普通右键开门可开 2 次：第 1 次成功只标记“已使用 1 次”并保留开锁器，第 2 次成功才耗尽进入粒子态；
        // 已使用的开锁器禁止切换形态，任何丢弃/丢失/持有者死亡脱离也按耗尽直接进粒子态（见 DangoPlayerComponent.detachToNormal）。
        DangoPlayerComponent comp = DangoItems.liveHeldDangoComponent(holder, dangoId,
                DangoPlayerComponent.FORM_LOCKPICK);
        if (comp == null) return InteractionResult.FAIL;
        if (!comp.isLockpickUsedOnce() && comp.markLockpickUsedOnce()) {
            holder.displayClientMessage(Component.translatable("message.pathsrole.dango.lockpick_open_once"), true);
            return InteractionResult.SUCCESS;
        }
        return DangoItems.consumeHeldDangoForm(holder, dangoId, DangoPlayerComponent.FORM_LOCKPICK)
                ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }

    /**
     * 非潜行右键可锁按钮：本物品实现 DoorCustomOpenItem 会让上游 canOpenDoor 返回 PASS，
     * 因此这里复刻 LockableButtonBlock 的普通按压（ACTIVE/已按下/封锁判定 + ButtonBlock.press 原生按压），
     * 与用户确认一致：普通按按钮不算使用开锁器，不消耗、不进入粒子态。
     */
    private static InteractionResult pressLockableButton(ServerPlayer holder, Level world, BlockPos pos,
                                                         BlockState state) {
        if (holder == null || world == null || pos == null || state == null) return InteractionResult.FAIL;
        if (state.hasProperty(ButtonBlock.POWERED) && state.getValue(ButtonBlock.POWERED)) {
            return InteractionResult.FAIL;
        }
        if (world.getBlockEntity(pos) instanceof SmallDoorBlockEntity entity && entity.isJammed()) {
            playSoundSafe(world, pos.getX() + 0.5F, pos.getY() + 0.5F, pos.getZ() + 0.5F,
                    TMMSounds.BLOCK_DOOR_LOCKED, SoundSource.BLOCKS, 0.5F, 1.0F);
            return InteractionResult.FAIL;
        }
        Block block = state.getBlock();
        if (block == null) return InteractionResult.FAIL;
        try {
            try {
                Object active = block.getClass().getMethod("canOpen", Level.class, BlockPos.class)
                        .invoke(block, world, pos);
                if (active instanceof Boolean b && !b) return InteractionResult.FAIL;
            } catch (NoSuchMethodException ignored) {
                // 非 LockableButtonBlock 子类时跳过该判定，继续原版按压
            }
            block.getClass().getMethod("press", BlockState.class, Level.class, BlockPos.class, Player.class)
                    .invoke(block, state, world, pos, holder);
            return InteractionResult.SUCCESS;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango lockpick press button failed player={}",
                    holder.getUUID(), t);
            return InteractionResult.FAIL;
        }
    }

    /** 上游静态音效字段可能因版本差异为空：空值或播放异常都只跳过音效，绝不让服务端交互抛异常。 */
    private static void playSoundSafe(@Nullable Level world, double x, double y, double z,
                                      @Nullable SoundEvent sound, SoundSource source, float volume, float pitch) {
        if (world == null || sound == null) return;
        try {
            world.playSound(null, x, y, z, sound, source, volume, pitch);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango lockpick playSound failed", t);
        }
    }

    /** 复刻上游 canOpenDoor 的 DisallowPlayerOpenDoor 事件检查（该类未导出到 role-api，运行时反射调用）。 */
    private static boolean disallowPlayerOpenDoor(ServerPlayer player) {
        if (player == null) return false;
        Object event = DangoUpstream.readStaticField(DISALLOW_OPEN_DOOR_CLASS, "EVENT");
        if (event == null) return false;
        Object invoker = DangoUpstream.invokeUpstream(event, "invoker");
        Object result = DangoUpstream.invokeUpstream(invoker, "cantOpen", player);
        return result instanceof Boolean b && b;
    }

    /** 取小门下半块坐标（SmallDoorBlock.HALF 与 BlockStateProperties.DOUBLE_BLOCK_HALF 是同一属性）。 */
    private static BlockPos doorLowerPos(BlockState state, BlockPos pos) {
        if (pos == null) return null;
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

    /** 目标方块是否为本开锁器接管交互的小门/可锁按钮（供 DangoEvents 识别潜行右键不误触发脱离）。 */
    public static boolean isLockpickTarget(@Nullable BlockState state) {
        return state != null
                && (state.getBlock() instanceof SmallDoorBlock || isLockableButtonBlock(state.getBlock()));
    }

    /** 玩家当前准星是否正对着小门/可锁按钮（服务端射线校验，防止客户端回落的使用物品包误触发脱离）。 */
    public static boolean isLookingAtLockpickTarget(@Nullable ServerPlayer player) {
        if (player == null || player.level() == null || player.isRemoved()) return false;
        try {
            double reach = Math.max(2.0D, player.blockInteractionRange());
            HitResult hit = player.pick(reach, 1.0F, false);
            return hit instanceof BlockHitResult blockHit
                    && isLockpickTarget(player.level().getBlockState(blockHit.getBlockPos()));
        } catch (Throwable t) {
            return false;
        }
    }

    /** 复刻上游 LockpickItem：非创造使用后给上游开锁器物品加冷却（GameConstants.ITEM_COOLDOWNS，默认 40 tick）。 */
    private static void applyUpstreamLockpickCooldown(ServerPlayer holder) {
        if (holder == null) return;
        try {
            if (TMMItems.LOCKPICK == null || GameConstants.ITEM_COOLDOWNS == null) return;
            holder.getCooldowns().addCooldown(TMMItems.LOCKPICK,
                    GameConstants.ITEM_COOLDOWNS.getOrDefault(TMMItems.LOCKPICK, 40));
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango lockpick cooldown failed player={}", holder.getUUID(), t);
        }
    }

    private static void recordDoorSeal(ServerPlayer holder, BlockPos lowerPos) {
        if (holder == null || lowerPos == null) return;
        Object replay = DangoUpstream.readStaticField(UPSTREAM_SRE_CLASS, UPSTREAM_REPLAY_FIELD);
        if (replay == null) return;
        DangoUpstream.invokeUpstream(replay, "recordDoorSeal", holder.getUUID(), lowerPos);
    }

    private static void recordItemUse(ServerPlayer holder, Item item) {
        if (holder == null || item == null) return;
        Object replay = DangoUpstream.readStaticField(UPSTREAM_SRE_CLASS, UPSTREAM_REPLAY_FIELD);
        if (replay == null) return;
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
