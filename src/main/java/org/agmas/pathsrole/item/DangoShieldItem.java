package org.agmas.pathsrole.item;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.level.Level;
import java.util.UUID;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoItems;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoEvents;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;


/**
 * 团子变成的盾：继承原版 ShieldItem（右键长按举盾格挡，和上游保安盾一致），
 * 使用 GeckoLib GeoItem 把盾牌本身渲染成团子玩家皮肤的样子（材质/动画来自团子玩家的皮肤）。
 */
public class DangoShieldItem extends ShieldItem implements GeoItem {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public DangoShieldItem(Item.Properties properties) {
        super(properties);
        GeoItem.registerSyncedAnimatable(this);
    }

    /** 团子形态物品不允许进入收纳袋/潜影盒等容器物品，避免脱离持有者保护。 */
    @Override
    public boolean canFitInsideContainerItems() {
        return false;
    }

    /**
     * 服务端防残留：如果团子已经脱离/碎裂/离线，或这面盾被复制到非持有者背包，自动清除物品堆，绝不掉落。
     */
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level == null || level.isClientSide || stack == null || stack.isEmpty()) return;
        if (!(entity instanceof ServerPlayer holder) || holder.isRemoved()) return;
        UUID dangoId = DangoItems.readDangoUuid(stack);
        if (dangoId == null) return;
        if (!DangoItems.isLiveHeldDangoItem(holder, dangoId)) {
            // 只停止“正在使用这面盾”的动作，不能无差别打断持有者正在使用的其他物品
            ItemStack using = holder.getUseItem();
            boolean usingThisStack = holder.isUsingItem()
                    && (using == stack || ItemStack.isSameItemSameComponents(using, stack));
            stack.setCount(0);
            if (usingThisStack) holder.stopUsingItem();
            if (holder.getInventory() != null) holder.getInventory().setChanged();
            if (holder.containerMenu != null) holder.containerMenu.broadcastChanges();
        }
    }

    /** 和上游 RiotShieldItem 一致：右键立刻 startUsingItem 举盾（getUseAnimation/时长沿用原版 ShieldItem 的 BLOCK/72000）。 */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (DangoItems.readDangoUuid(stack) == null) return InteractionResultHolder.pass(stack);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<DangoShieldItem>(this, "main", 0,
                state -> state.setAndContinue(RawAnimation.begin().thenLoop("idle")))
                .triggerableAnim("materialize", RawAnimation.begin().thenPlay("materialize")));
    }

}
