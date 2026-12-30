package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.init.ModItems;
import org.agmas.pathsrole.init.ModRoles;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoItem;

import java.util.UUID;

/**
 * 团子刀/盾物品的纯工具层：NBT 标记、创建、存活性校验、背包/菜单/末影箱清理与替换。
 *
 * 从 DangoEvents 拆出，客户端（物品渲染/提示）与服务端（事件/网络/物品 tick）都只依赖本类，
 * 不再为了读一个 NBT 就初始化整个事件与战斗注册类。所有方法对空输入安全，且只操作带
 * {@code pathsrole_dango_uuid} 标记的物品，绝不触碰钥匙/信等其它物品。
 */
public final class DangoItems {
    private static final String TAG_DANGO_UUID = "pathsrole_dango_uuid";
    private static final String TAG_DANGO_FORM = "pathsrole_dango_form";

    private DangoItems() {
    }

    public static ItemStack createDangoStack(int form, @Nullable UUID dangoUuid, @Nullable ServerLevel level) {
        if (dangoUuid == null) return ItemStack.EMPTY;
        try {
            Item item;
            String nameKey;
            if (form == DangoPlayerComponent.FORM_SHIELD) {
                item = ModItems.DANGO_SHIELD;
                nameKey = "item.pathsrole.dango_shield";
            } else if (form == DangoPlayerComponent.FORM_LOCKPICK) {
                item = ModItems.DANGO_LOCKPICK;
                nameKey = "item.pathsrole.dango_lockpick";
            } else {
                item = ModItems.DANGO_KNIFE;
                nameKey = "item.pathsrole.dango_knife";
            }
            if (item == null) return ItemStack.EMPTY;
            ItemStack stack = new ItemStack(item);
            CompoundTag tag = new CompoundTag();
            tag.putString(TAG_DANGO_UUID, dangoUuid.toString());
            tag.putInt(TAG_DANGO_FORM, form);
            CustomData.set(DataComponents.CUSTOM_DATA, stack, tag);
            stack.set(DataComponents.CUSTOM_NAME, Component.translatable(nameKey));
            // GeckoLib GeoItem 实例 id（动画/材质实例用）：服务端给每个团子物品分配唯一 id
            if (level != null) {
                try {
                    GeoItem.getOrAssignId(stack, level);
                } catch (Throwable ignored) {
                    // 渲染 id 分配失败不影响服务端物品逻辑
                }
            }
            return stack;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] failed to create dango stack form={} uuid={}", form, dangoUuid, t);
            return ItemStack.EMPTY;
        }
    }

    /**
     * 服务端防残留：该团子刀/盾物品是否仍属于当前在线且确实 HELD、持有者匹配的团子。
     * 持有者离线/团子碎裂/团子脱离/物品被复制到别人背包时返回 false，调用方应直接清掉物品而不生成掉落物。
     */
    public static boolean isLiveHeldDangoItem(@Nullable ServerPlayer holder, @Nullable UUID dangoId) {
        if (holder == null || dangoId == null || holder.isRemoved() || holder.level() == null
                || holder.level().isClientSide() || holder.getServer() == null) return false;
        ServerPlayer dangoPlayer = holder.getServer().getPlayerList().getPlayer(dangoId);
        if (dangoPlayer == null || dangoPlayer.isRemoved()) return false;
        DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(dangoPlayer);
        return comp != null && !comp.isReleased() && comp.getPhase() == DangoPlayerComponent.PHASE_HELD
                && holder.getUUID().equals(comp.getHolderUuid());
    }

    /**
     * 服务端防残留：该团子物品是否仍属于当前在线且确实 HELD、持有者匹配、形态一致的团子。
     * 供三个形态物品在真正生效前做最终校验（复制/伪造/切换瞬间残留的旧形态物品不能生效）。
     */
    public static boolean isLiveHeldDangoForm(@Nullable ServerPlayer holder, @Nullable UUID dangoId, int form) {
        if (!isLiveHeldDangoItem(holder, dangoId)) return false;
        ServerPlayer dangoPlayer = holder.getServer().getPlayerList().getPlayer(dangoId);
        DangoPlayerComponent comp = dangoPlayer == null ? null : PathsroleComponents.DANGO_PLAYER_KEY.peek(dangoPlayer);
        return comp != null && !comp.isReleased() && comp.getPhase() == DangoPlayerComponent.PHASE_HELD
                && comp.getForm() == form && holder.getUUID().equals(comp.getHolderUuid());
    }

    /**
     * 一次性形态物品（刀/盾/开锁器）生效后的统一收尾：
     * 停掉使用动作 → 清掉持有者身上该团子物品 → 团子进入 200 秒粒子态（与刀/盾同款）。
     */
    public static boolean consumeHeldDangoForm(@Nullable ServerPlayer holder, @Nullable UUID dangoId, int expectedForm) {
        if (holder == null || dangoId == null || holder.isRemoved() || holder.level() == null
                || holder.level().isClientSide() || holder.getServer() == null) return false;
        if (!isLiveHeldDangoForm(holder, dangoId, expectedForm)) return false;
        ServerPlayer dangoPlayer = holder.getServer().getPlayerList().getPlayer(dangoId);
        DangoPlayerComponent comp = dangoPlayer == null ? null : PathsroleComponents.DANGO_PLAYER_KEY.peek(dangoPlayer);
        if (comp == null) return false;
        try {
            holder.stopUsingItem();
            comp.onFormUsedByHolder();
            if (holder.getInventory() != null) holder.getInventory().setChanged();
            if (holder.containerMenu != null) holder.containerMenu.broadcastChanges();
            return true;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] consumeHeldDangoForm failed holder={} dango={}",
                    holder.getUUID(), dangoId, t);
            return false;
        }
    }

    @Nullable
    public static UUID readDangoUuid(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        try {
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            if (data == null) return null;
            CompoundTag tag = data.copyTag();
            if (tag == null || !tag.contains(TAG_DANGO_UUID)) return null;
            String raw = tag.getString(TAG_DANGO_UUID);
            if (raw == null || raw.isEmpty()) return null;
            return UUID.fromString(raw);
        } catch (Throwable e) {
            return null;
        }
    }

    /** 物品是否带团子 UUID 标记（任何调用方通用的安全判定）。 */
    public static boolean isDangoStack(@Nullable ItemStack stack) {
        return readDangoUuid(stack) != null;
    }

    /** 当前主手或副手是否拿着团子刀/盾（客户端 Q 拦截判断用；盾也允许副手持握）。 */
    public static boolean holdingDangoItem(@Nullable net.minecraft.world.entity.player.Player player) {
        return player != null
                && (readDangoUuid(player.getMainHandItem()) != null
                || readDangoUuid(player.getOffhandItem()) != null);
    }

    /** 持有者身上是否还有该团子的物品：背包槽位 + 当前容器菜单槽位（合成格/盔甲格/箱子）+ 鼠标光标里的物品 + 末影箱。 */
    public static boolean holderHasDangoItem(@Nullable ServerPlayer holder, @Nullable UUID dangoUuid) {
        if (holder == null || dangoUuid == null) return false;
        try {
            return holderHasDangoItemInternal(holder, dangoUuid);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] holderHasDangoItem failed holder={} dango={}",
                    holder.getUUID(), dangoUuid, t);
            return false;
        }
    }

    private static boolean holderHasDangoItemInternal(ServerPlayer holder, UUID dangoUuid) {
        Inventory inv = holder.getInventory();
        if (inv == null) return false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (dangoUuid.equals(readDangoUuid(inv.getItem(i)))) return true;
        }
        if (holder.containerMenu != null) {
            var carried = holder.containerMenu.getCarried();
            if (carried != null && dangoUuid.equals(readDangoUuid(carried))) return true;
            for (var slot : holder.containerMenu.slots) {
                if (slot != null && dangoUuid.equals(readDangoUuid(slot.getItem()))) return true;
            }
        }
        if (holder.inventoryMenu != null) {
            var invCarried = holder.inventoryMenu.getCarried();
            if (invCarried != null && dangoUuid.equals(readDangoUuid(invCarried))) {
                return true;
            }
        }
        // 末影箱兜底：正常情况下容器转移已被上游 InventoryRules 拦截，这里仍扫描一遍防止历史残留/其它模组搬运
        if (hasDangoInContainer(holder.getEnderChestInventory(), dangoUuid)) return true;
        return false;
    }

    private static boolean hasDangoInContainer(@Nullable net.minecraft.world.Container container, UUID dangoUuid) {
        if (container == null || dangoUuid == null) return false;
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (dangoUuid.equals(readDangoUuid(container.getItem(i)))) return true;
        }
        return false;
    }

    private static boolean stripDangoFromContainer(@Nullable net.minecraft.world.Container container, UUID dangoUuid) {
        if (container == null || dangoUuid == null) return false;
        boolean changed = false;
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (dangoUuid.equals(readDangoUuid(container.getItem(i)))) {
                container.setItem(i, ItemStack.EMPTY);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * 清掉持有者身上所有该团子的物品：背包 + 鼠标光标/容器槽位 + 末影箱。
     * 鼠标把团子物品抓在手里、拖进合成格、点到栏外/退出界面时都以这里为准，绝不留下第二个盾牌/刀。
     */
    public static void stripDangoItemFromHolder(@Nullable ServerPlayer holder, @Nullable UUID dangoUuid) {
        if (holder == null || holder.isRemoved() || dangoUuid == null) return;
        try {
            stripDangoItemFromHolderInternal(holder, dangoUuid);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] stripDangoItemFromHolder failed holder={} dango={}",
                    holder.getUUID(), dangoUuid, t);
        }
    }

    private static void stripDangoItemFromHolderInternal(ServerPlayer holder, UUID dangoUuid) {
        Inventory inv = holder.getInventory();
        if (inv == null) return;
        boolean changed = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (dangoUuid.equals(readDangoUuid(s))) {
                inv.setItem(i, ItemStack.EMPTY);
                changed = true;
            }
        }
        changed |= stripDangoFromMenu(holder.containerMenu, dangoUuid);
        if (holder.inventoryMenu != null && holder.inventoryMenu != holder.containerMenu) {
            changed |= stripDangoFromMenu(holder.inventoryMenu, dangoUuid);
        }
        changed |= stripDangoFromContainer(holder.getEnderChestInventory(), dangoUuid);
        if (changed) {
            inv.setChanged();
            if (holder.containerMenu != null) {
                holder.containerMenu.broadcastChanges();
            }
            if (holder.inventoryMenu != null) {
                holder.inventoryMenu.broadcastChanges();
            }
        }
    }

    private static boolean stripDangoFromMenu(@Nullable net.minecraft.world.inventory.AbstractContainerMenu menu,
                                              UUID dangoUuid) {
        if (menu == null) return false;
        boolean changed = false;
        if (menu.getCarried() != null && dangoUuid.equals(readDangoUuid(menu.getCarried()))) {
            menu.setCarried(ItemStack.EMPTY);
            changed = true;
        }
        for (var slot : menu.slots) {
            if (slot != null && dangoUuid.equals(readDangoUuid(slot.getItem()))) {
                slot.set(ItemStack.EMPTY);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * 把持有者身上（背包/光标/容器槽位/末影箱）该团子的物品栈替换成新形态的团子物品栈。
     * HELD 状态下切换刀/盾时使用；会返回是否有至少一处被替换。
     */
    public static boolean replaceDangoStack(@Nullable ServerPlayer holder, @Nullable UUID dangoUuid,
                                            @Nullable ItemStack replacement) {
        if (holder == null || holder.isRemoved() || dangoUuid == null || replacement == null || replacement.isEmpty()) return false;
        try {
            return replaceDangoStackInternal(holder, dangoUuid, replacement);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] replaceDangoStack failed holder={} dango={}",
                    holder.getUUID(), dangoUuid, t);
            return false;
        }
    }

    private static boolean replaceDangoStackInternal(ServerPlayer holder, UUID dangoUuid, ItemStack replacement) {
        boolean changed = false;
        Inventory inv = holder.getInventory();
        if (inv == null) return false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (dangoUuid.equals(readDangoUuid(inv.getItem(i)))) {
                inv.setItem(i, replacement.copy());
                changed = true;
            }
        }
        changed |= replaceDangoInMenu(holder.containerMenu, dangoUuid, replacement);
        if (holder.inventoryMenu != null && holder.inventoryMenu != holder.containerMenu) {
            changed |= replaceDangoInMenu(holder.inventoryMenu, dangoUuid, replacement);
        }
        changed |= replaceDangoInContainer(holder.getEnderChestInventory(), dangoUuid, replacement);
        if (changed) {
            inv.setChanged();
            if (holder.containerMenu != null) {
                holder.containerMenu.broadcastChanges();
            }
            if (holder.inventoryMenu != null) {
                holder.inventoryMenu.broadcastChanges();
            }
        }
        return changed;
    }

    private static boolean replaceDangoInMenu(@Nullable net.minecraft.world.inventory.AbstractContainerMenu menu,
                                              UUID dangoUuid, ItemStack replacement) {
        if (menu == null) return false;
        boolean changed = false;
        if (menu.getCarried() != null && dangoUuid.equals(readDangoUuid(menu.getCarried()))) {
            menu.setCarried(replacement.copy());
            changed = true;
        }
        for (var slot : menu.slots) {
            if (slot != null && dangoUuid.equals(readDangoUuid(slot.getItem()))) {
                slot.set(replacement.copy());
                changed = true;
            }
        }
        return changed;
    }

    private static boolean replaceDangoInContainer(@Nullable net.minecraft.world.Container container,
                                                   UUID dangoUuid, ItemStack replacement) {
        if (container == null || dangoUuid == null || replacement == null || replacement.isEmpty()) return false;
        boolean changed = false;
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (dangoUuid.equals(readDangoUuid(container.getItem(i)))) {
                container.setItem(i, replacement.copy());
                changed = true;
            }
        }
        return changed;
    }

    /** 清掉该玩家身上所有带团子标记的物品（整局重置/退出清理）；保留其它物品。 */
    public static void clearAllDangoItems(@Nullable ServerPlayer sp) {
        if (sp == null) return;
        try {
            clearAllDangoItemsInternal(sp);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] clearAllDangoItems failed player={}", sp.getUUID(), t);
        }
    }

    private static void clearAllDangoItemsInternal(ServerPlayer sp) {
        Inventory inv = sp.getInventory();
        if (inv == null) return;
        boolean changed = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (readDangoUuid(inv.getItem(i)) != null) {
                inv.setItem(i, ItemStack.EMPTY);
                changed = true;
            }
        }
        changed |= clearAnyDangoFromMenu(sp.containerMenu);
        if (sp.inventoryMenu != null && sp.inventoryMenu != sp.containerMenu) {
            changed |= clearAnyDangoFromMenu(sp.inventoryMenu);
        }
        var ender = sp.getEnderChestInventory();
        if (ender != null) {
            for (int i = 0; i < ender.getContainerSize(); i++) {
                if (readDangoUuid(ender.getItem(i)) != null) {
                    ender.setItem(i, ItemStack.EMPTY);
                    changed = true;
                }
            }
        }
        if (changed) {
            inv.setChanged();
            if (sp.containerMenu != null) {
                sp.containerMenu.broadcastChanges();
            }
            if (sp.inventoryMenu != null) {
                sp.inventoryMenu.broadcastChanges();
            }
        }
    }

    /** 只移除背包里的团子刀/盾物品（带 pathsrole_dango_uuid 标记），不动钥匙/信等其它物品。 */
    public static void clearDangoItemsOnly(@Nullable ServerPlayer sp) {
        if (sp == null) return;
        try {
            var inv = sp.getInventory();
            if (inv == null) return;
            boolean changed = false;
            for (int i = 0; i < inv.getContainerSize(); i++) {
                if (readDangoUuid(inv.getItem(i)) != null) {
                    inv.setItem(i, ItemStack.EMPTY);
                    changed = true;
                }
            }
            if (changed) {
                inv.setChanged();
                if (sp.containerMenu != null) {
                    sp.containerMenu.broadcastChanges();
                }
            }
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] clearDangoItemsOnly failed player={}", sp.getUUID(), t);
        }
    }

    private static boolean clearAnyDangoFromMenu(@Nullable net.minecraft.world.inventory.AbstractContainerMenu menu) {
        if (menu == null) return false;
        boolean changed = false;
        if (menu.getCarried() != null && readDangoUuid(menu.getCarried()) != null) {
            menu.setCarried(ItemStack.EMPTY);
            changed = true;
        }
        for (var slot : menu.slots) {
            if (slot != null && readDangoUuid(slot.getItem()) != null) {
                slot.set(ItemStack.EMPTY);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * 该物品栈是否属于某个“活跃团子”的合法刀/盾（用于容器防护规则（InventoryRules））：
     * 带团子 UUID，且对应团子在线、未释放、处于 HELD 阶段且 holderUuid 匹配该玩家。
     * 非活跃团子的残留物品也会被判定为 dango stack（需要拦截搬运），所以另提供带标记判定。
     */
    public static boolean isHeldBy(@Nullable ServerPlayer holder, @Nullable ItemStack stack) {
        UUID dangoId = readDangoUuid(stack);
        return holder != null && dangoId != null && isLiveHeldDangoItem(holder, dangoId);
    }

    /** 供服务端启动/自检日志用：确认当前团子玩家仍是对局中的 dango 角色（不依赖 DangoEvents 门控）。 */
    public static boolean isActiveDangoRole(@Nullable ServerPlayer player) {
        if (player == null || player.level() == null || player.level().isClientSide()) return false;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
        if (gameWorld == null || !gameWorld.isRunning()) return false;
        var role = gameWorld.getRole(player);
        return role != null && role.identifier() != null && ModRoles.DANGO_ID.equals(role.identifier());
    }
}
