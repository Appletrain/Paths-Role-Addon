package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.api.registry.InventoryRules;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.agmas.pathsrole.PathsRoleMod;

/**
 * 团子刀/盾/开锁器的容器与丢弃防护（替代原 DangoSlotGuardMixin / DangoMenuTransferMixin / PlayerDropMixin / ServerPlayerDropMixin）。
 *
 * 通过上游 5.1.0 的 {@link InventoryRules} 接入 {@code RoleEquipment}：
 *  - {@link #protectsItem}：任意玩家（持有者）身上的团子形态物品以及夹带团子物品的嵌套载体都受保护；
 *  - {@link #handleBundle}：复用上游 BundleItemMixin 的收纳袋钩子，拦截把团子物品放入原版收纳袋/贪婪袋
 *    （含嵌套载体）以及从已有团子残留的袋子里取出/操作，并提示；
 *  - {@link #beforeClick}：禁止把团子物品（或夹带团子物品的载体）点进/快捷移动进非玩家背包容器；
 *  - {@link #afterClick}：兜底清理误入非玩家容器槽位的团子物品/嵌套载体（合法持有者补回背包，否则销毁）；
 *  - {@link #blockDrop}：任何试图丢弃团子形态物品的路径都改为团子脱离并清掉物品，不产生掉落物；
 *    试图丢弃夹带团子物品的载体时先原地剥离并回收团子物品，清理后再允许丢弃干净载体。
 */
public final class DangoInventoryRules implements InventoryRules {
    public static final DangoInventoryRules INSTANCE = new DangoInventoryRules();

    private DangoInventoryRules() {
    }

    private static boolean isDangoStack(ItemStack stack) {
        return stack != null && !stack.isEmpty() && DangoItems.isDangoStack(stack);
    }

    private static boolean involvesDango(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && (DangoItems.isDangoStack(stack) || DangoItems.containsDangoDeep(stack));
    }

    @Override
    public boolean protectsItem(ItemStack stack) {
        return involvesDango(stack);
    }

    @Override
    public boolean handleBundle(ItemStack pouch, ItemStack other, Slot slot, Player player, SlotAccess cursor) {
        if (pouch == null || player == null) return false;
        try {
            boolean otherDango = involvesDango(other);
            boolean pouchDango = involvesDango(pouch);
            if (!otherDango && !pouchDango) return false;
            if (!player.level().isClientSide()) {
                if (otherDango) {
                    player.displayClientMessage(Component.translatable("message.pathsrole.dango.storage_blocked"), true);
                }
                if (pouchDango && player instanceof ServerPlayer sp) {
                    if (DangoItems.sanitizeCarrierStack(sp, pouch) && sp.containerMenu != null) {
                        sp.containerMenu.broadcastChanges();
                    }
                }
            }
            return true;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango handleBundle failed player={}",
                    player != null ? player.getUUID() : null, t);
            return involvesDango(other) || involvesDango(pouch);
        }
    }

    @Override
    public boolean beforeClick(AbstractContainerMenu menu, Player player, int slotId, int button, ClickType type) {
        if (menu == null || player == null || type == null) return false;
        try {
            // 团子本人在对局中不能整理/移动容器物品（沿用旧 LOCK_INVENTORY 对容器点击的封锁；快捷栏切换不受影响）
            if (DangoEvents.isActiveDango(player)) return true;
            if (player.isRemoved() || player.level() == null || player.level().isClientSide()) return false;
            ItemStack carried = menu.getCarried();
            Slot slot = slotId >= 0 && slotId < menu.slots.size() ? menu.slots.get(slotId) : null;
            boolean dangoInvolved = involvesDango(carried) || (slot != null && involvesDango(slot.getItem()));
            // SWAP 点击：button 0..8 为快捷栏格、40 为副手格（对应 F 键交换），都要检查被换出的物品
            if (!dangoInvolved && type == ClickType.SWAP && (button >= 0 && button < 9 || button == 40)) {
                var inv = player.getInventory();
                if (inv != null && button >= 0 && button < inv.getContainerSize()) {
                    dangoInvolved = involvesDango(inv.getItem(button));
                }
            }
            if (!dangoInvolved) return false;
            // 非玩家背包容器（箱子/末影箱/合成格/熔炉等）的槽位：任何涉及团子物品的点击一律拒绝
            if (slot != null && !(slot.container instanceof Inventory)) return true;
            if (type == ClickType.QUICK_MOVE) {
                // 快捷移动（Shift 点击）：只要当前界面里存在非玩家背包容器就保守拒绝，团子物品只能在背包内整理
                for (Slot other : menu.slots) {
                    if (other != null && !(other.container instanceof Inventory)) return true;
                }
            }
            return false;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango beforeClick failed player={} slot={}",
                    player.getUUID(), slotId, t);
            // 出错时保守拒绝任何涉及团子物品的点击，普通点击放行
            return DangoEvents.isActiveDango(player);
        }
    }

    @Override
    public void afterClick(ServerPlayer player) {
        if (player == null || player.isRemoved() || player.containerMenu == null) return;
        try {
            AbstractContainerMenu menu = player.containerMenu;
            boolean changed = false;
            for (Slot slot : menu.slots) {
                if (slot == null || slot.container instanceof Inventory) continue;
                if (!involvesDango(slot.getItem())) continue;
                if (DangoItems.sanitizeExternalSlot(player, slot)) {
                    changed = true;
                }
            }
            if (changed) {
                menu.broadcastChanges();
            }
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango afterClick cleanup failed player={}",
                    player.getUUID(), t);
        }
    }

    @Override
    public boolean blockDrop(ServerPlayer player, ItemStack stack, boolean selected, boolean randomly, boolean retain) {
        if (player == null || stack == null) return false;
        try {
            return blockDropInternal(player, stack, selected);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango blockDrop failed player={}",
                    player.getUUID(), t);
            return involvesDango(stack) || DangoEvents.isActiveDango(player) || DangoEvents.isCarryingDango(player);
        }
    }

    private boolean blockDropInternal(ServerPlayer player, ItemStack stack, boolean selected) {
        // 团子形态物品任何路径都不掉落：改为团子脱离并清理物品
        if (isDangoStack(stack) && DangoEvents.handleDangoItemDrop(player, stack)) {
            return true;
        }
        // 夹带团子物品的嵌套载体（收纳袋/贪婪袋/信封等）：先原地剥离并回收团子物品，清理后的载体仍可正常丢弃
        if (!stack.isEmpty() && DangoItems.containsDangoDeep(stack)) {
            if (DangoItems.sanitizeCarrierStack(player, stack)) {
                return false;
            }
            return true;
        }
        // 团子/抱人主人期间主手物品不可丢弃（含直接调用 ServerPlayer.drop / Player.drop 的路径；死亡掉落不拦）
        if (!player.isDeadOrDying() && !stack.isEmpty()
                && (DangoEvents.isCarryingDango(player) || DangoEvents.isActiveDango(player))) {
            if (DangoEvents.isActiveDango(player)) return true;
            if (selected) return true;
            ItemStack mainHand = player.getMainHandItem();
            if (!mainHand.isEmpty()
                    && (mainHand == stack || ItemStack.isSameItemSameComponents(mainHand, stack))) {
                return true;
            }
        }
        return false;
    }
}
