package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.CustomData;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.init.ModItems;
import org.agmas.pathsrole.init.ModRoles;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoItem;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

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
        try {
            ServerPlayer dangoPlayer = holder.getServer().getPlayerList().getPlayer(dangoId);
            if (dangoPlayer == null || dangoPlayer.isRemoved()) return false;
            DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(dangoPlayer);
            return comp != null && !comp.isReleased() && comp.getPhase() == DangoPlayerComponent.PHASE_HELD
                    && holder.getUUID().equals(comp.getHolderUuid());
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] isLiveHeldDangoItem failed holder={} dango={}",
                    holder.getUUID(), dangoId, t);
            return false;
        }
    }

    /**
     * 服务端防残留：该团子物品是否仍属于当前在线且确实 HELD、持有者匹配、形态一致的团子。
     * 供三个形态物品在真正生效前做最终校验（复制/伪造/切换瞬间残留的旧形态物品不能生效）。
     */
    public static boolean isLiveHeldDangoForm(@Nullable ServerPlayer holder, @Nullable UUID dangoId, int form) {
        return liveHeldDangoComponent(holder, dangoId, form) != null;
    }

    /**
     * 取当前仍在线、HELD、形态匹配且持有者一致的团子组件；任一条件不满足返回 null。
     * 供开锁器“已使用一次”标记等需要读取/更新团子状态的形态物品使用。
     */
    @Nullable
    public static DangoPlayerComponent liveHeldDangoComponent(@Nullable ServerPlayer holder, @Nullable UUID dangoId,
                                                              int form) {
        if (!isLiveHeldDangoItem(holder, dangoId)) return null;
        try {
            var server = holder.getServer();
            if (server == null || server.getPlayerList() == null) return null;
            ServerPlayer dangoPlayer = server.getPlayerList().getPlayer(dangoId);
            DangoPlayerComponent comp = dangoPlayer == null ? null : PathsroleComponents.DANGO_PLAYER_KEY.peek(dangoPlayer);
            if (comp == null || comp.isReleased() || comp.getPhase() != DangoPlayerComponent.PHASE_HELD
                    || comp.getForm() != form || !holder.getUUID().equals(comp.getHolderUuid())) {
                return null;
            }
            return comp;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] liveHeldDangoComponent failed holder={} dango={}",
                    holder.getUUID(), dangoId, t);
            return null;
        }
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

    // ============================================================
    // 收纳袋 / 贪婪袋 / 信封 / 信鸽 / 快递盒 / 世界对象的团子物品防护
    // ============================================================

    private static final String TAG_GREED_CONTENTS = "habitrain_greed_contents";
    private static final String TAG_COURIER_ATTACH_ITEM = "CourierAttachmentItem";
    private static final String TAG_COURIER_ATTACHED = "CourierAttached";
    private static final String TAG_COURIER_ATTACH_NAME = "CourierAttachName";
    private static final String PIGEON_ENTITY_CLASS = "org.agmas.noellesroles.content.entity.PigeonEntity";
    private static final String PIGEON_ATTACHMENT_FIELD = "attachmentItemTag";
    private static final String DELIVERY_MOD_COMPONENTS_CLASS = "org.agmas.noellesroles.component.ModComponents";
    private static final int MAX_NEST_DEPTH = 8;
    private static final Map<String, Optional<Field>> REFLECT_FIELDS = new ConcurrentHashMap<>();
    private static int sweepTick;

    /** 物品本身是其形态物品时返回对应形态；否则 -1。 */
    private static int dangoFormOf(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return -1;
        Item item = stack.getItem();
        if (item == ModItems.DANGO_SHIELD) return DangoPlayerComponent.FORM_SHIELD;
        if (item == ModItems.DANGO_LOCKPICK) return DangoPlayerComponent.FORM_LOCKPICK;
        if (item == ModItems.DANGO_KNIFE) return DangoPlayerComponent.FORM_KNIFE;
        return -1;
    }

    private static int readDangoFormTag(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return -1;
        try {
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            if (data == null) return -1;
            CompoundTag tag = data.copyTag();
            return tag != null && tag.contains(TAG_DANGO_FORM) ? tag.getInt(TAG_DANGO_FORM) : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static boolean isCanonicalDangoForm(@Nullable ItemStack stack, int form) {
        if (stack == null || stack.isEmpty() || form < 0 || dangoFormOf(stack) != form) return false;
        int tagForm = readDangoFormTag(stack);
        return tagForm < 0 || tagForm == form;
    }

    /**
     * 物品栈是否直接是团子刀/盾/开锁器，或在其嵌套载体（收纳袋 BUNDLE_CONTENTS、贪婪袋账本、
     * 信封附件 CourierAttachmentItem 以及其中再次嵌套的载体）里夹带了团子物品。
     * 只做组件/原始 NBT 扫描，不依赖服务端registry，客户端与服务端都可安全调用。
     */
    public static boolean containsDangoDeep(@Nullable ItemStack stack) {
        return containsDangoDeep(stack, 0);
    }

    private static boolean containsDangoDeep(@Nullable ItemStack stack, int depth) {
        if (stack == null || stack.isEmpty() || depth > MAX_NEST_DEPTH) return false;
        if (isDangoStack(stack)) return true;
        try {
            if (stack.has(DataComponents.BUNDLE_CONTENTS)) {
                BundleContents contents = stack.get(DataComponents.BUNDLE_CONTENTS);
                if (contents != null) {
                    for (ItemStack inner : contents.itemsCopy()) {
                        if (containsDangoDeep(inner, depth + 1)) return true;
                    }
                }
            }
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            if (data != null
                    && (data.contains(TAG_GREED_CONTENTS) || data.contains(TAG_COURIER_ATTACH_ITEM))
                    && rawTagContainsDango(data.copyTag(), depth + 1)) {
                return true;
            }
        } catch (Throwable ignored) {
            // 损坏的物品数据视为不含团子，避免巡检异常影响正常物品
        }
        return false;
    }

    private static boolean rawTagContainsDango(@Nullable CompoundTag tag, int depth) {
        if (tag == null || depth > MAX_NEST_DEPTH * 2) return false;
        try {
            if (tag.contains(TAG_DANGO_UUID)) return true;
            for (String key : tag.getAllKeys()) {
                Tag child = tag.get(key);
                if (child instanceof CompoundTag ct) {
                    if (rawTagContainsDango(ct, depth + 1)) return true;
                } else if (child instanceof ListTag list) {
                    for (int i = 0; i < list.size(); i++) {
                        Tag el = list.get(i);
                        if (el instanceof CompoundTag ect && rawTagContainsDango(ect, depth + 1)) return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * 递归剥离载体内的团子物品（顶层是团子物品则整份取出置空），提取出的副本追加到 extracted。
     * 返回载体是否被修改。
     */
    private static boolean stripNestedDango(@Nullable ItemStack carrier, @Nullable HolderLookup.Provider registries,
                                            List<ItemStack> extracted, int depth) {
        if (carrier == null || carrier.isEmpty() || registries == null || depth > MAX_NEST_DEPTH) return false;
        if (isDangoStack(carrier)) {
            extracted.add(carrier.copy());
            carrier.setCount(0);
            return true;
        }
        boolean changed = false;
        try {
            // 1) 原版收纳袋 / 贪婪袋可视内容 / 其它模组使用 BUNDLE_CONTENTS 的载体
            if (carrier.has(DataComponents.BUNDLE_CONTENTS)) {
                BundleContents contents = carrier.get(DataComponents.BUNDLE_CONTENTS);
                if (contents != null) {
                    List<ItemStack> cleaned = new ArrayList<>();
                    boolean bundleChanged = false;
                    for (ItemStack inner : contents.itemsCopy()) {
                        if (inner == null || inner.isEmpty()) continue;
                        if (isDangoStack(inner)) {
                            extracted.add(inner.copy());
                            bundleChanged = true;
                            continue;
                        }
                        ItemStack copy = inner.copy();
                        if (stripNestedDango(copy, registries, extracted, depth + 1)) {
                            bundleChanged = true;
                            if (copy.isEmpty()) continue;
                        }
                        cleaned.add(copy);
                    }
                    if (bundleChanged) {
                        carrier.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(cleaned));
                        changed = true;
                    }
                }
            }
            // 2) CUSTOM_DATA：贪婪袋完整账本 + 信封附件（含回复邮件）
            CustomData data = carrier.get(DataComponents.CUSTOM_DATA);
            if (data != null) {
                CompoundTag tag = data.copyTag();
                boolean tagChanged = false;
                if (tag != null && tag.contains(TAG_GREED_CONTENTS, Tag.TAG_LIST)) {
                    ListTag list = tag.getList(TAG_GREED_CONTENTS, Tag.TAG_COMPOUND);
                    ListTag cleanedList = new ListTag();
                    boolean ledgerChanged = false;
                    for (int i = 0; i < list.size(); i++) {
                        CompoundTag entry = list.getCompound(i);
                        ItemStack parsed = ItemStack.parseOptional(registries, entry);
                        if (parsed.isEmpty()) {
                            cleanedList.add(entry.copy());
                            continue;
                        }
                        if (isDangoStack(parsed)) {
                            extracted.add(parsed.copy());
                            ledgerChanged = true;
                            continue;
                        }
                        if (stripNestedDango(parsed, registries, extracted, depth + 1)) {
                            ledgerChanged = true;
                            if (parsed.isEmpty()) continue;
                        }
                        if (ledgerChanged) {
                            Tag saved = parsed.save(registries);
                            cleanedList.add(saved instanceof CompoundTag ct ? ct : entry.copy());
                        } else {
                            cleanedList.add(entry.copy());
                        }
                    }
                    if (ledgerChanged) {
                        tag.put(TAG_GREED_CONTENTS, cleanedList);
                        tagChanged = true;
                    }
                }
                if (tag != null && tag.contains(TAG_COURIER_ATTACH_ITEM, Tag.TAG_COMPOUND)) {
                    CompoundTag attachTag = tag.getCompound(TAG_COURIER_ATTACH_ITEM);
                    ItemStack attached = ItemStack.parseOptional(registries, attachTag);
                    if (attached.isEmpty()) {
                        tag.remove(TAG_COURIER_ATTACH_ITEM);
                        tag.putBoolean(TAG_COURIER_ATTACHED, false);
                        tag.putString(TAG_COURIER_ATTACH_NAME, "");
                        tagChanged = true;
                    } else if (isDangoStack(attached)) {
                        extracted.add(attached.copy());
                        tag.remove(TAG_COURIER_ATTACH_ITEM);
                        tag.putBoolean(TAG_COURIER_ATTACHED, false);
                        tag.putString(TAG_COURIER_ATTACH_NAME, "");
                        tagChanged = true;
                    } else if (stripNestedDango(attached, registries, extracted, depth + 1)) {
                        tagChanged = true;
                        if (attached.isEmpty()) {
                            tag.remove(TAG_COURIER_ATTACH_ITEM);
                            tag.putBoolean(TAG_COURIER_ATTACHED, false);
                            tag.putString(TAG_COURIER_ATTACH_NAME, "");
                        } else {
                            Tag saved = attached.save(registries);
                            if (saved instanceof CompoundTag ct) tag.put(TAG_COURIER_ATTACH_ITEM, ct);
                            tag.putBoolean(TAG_COURIER_ATTACHED, true);
                            tag.putString(TAG_COURIER_ATTACH_NAME, attached.getHoverName().getString());
                        }
                    }
                }
                if (tagChanged) {
                    carrier.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                    changed = true;
                }
            }
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango stripNestedDango failed", t);
        }
        return changed;
    }

    private static boolean holderHasAnyDangoForm(ServerPlayer holder, UUID dangoId, int form) {
        if (holder == null || dangoId == null || form < 0) return false;
        Inventory inv = holder.getInventory();
        if (inv != null) {
            for (int i = 0; i < inv.getContainerSize(); i++) {
                if (matchesDango(inv.getItem(i), dangoId, form)) return true;
            }
        }
        if (holder.containerMenu != null) {
            if (matchesDango(holder.containerMenu.getCarried(), dangoId, form)) return true;
            for (Slot slot : holder.containerMenu.slots) {
                if (slot != null && matchesDango(slot.getItem(), dangoId, form)) return true;
            }
        }
        if (holder.inventoryMenu != null && holder.inventoryMenu != holder.containerMenu) {
            if (matchesDango(holder.inventoryMenu.getCarried(), dangoId, form)) return true;
            for (Slot slot : holder.inventoryMenu.slots) {
                if (slot != null && matchesDango(slot.getItem(), dangoId, form)) return true;
            }
        }
        var ender = holder.getEnderChestInventory();
        if (ender != null) {
            for (int i = 0; i < ender.getContainerSize(); i++) {
                if (matchesDango(ender.getItem(i), dangoId, form)) return true;
            }
        }
        return false;
    }

    private static boolean matchesDango(@Nullable ItemStack stack, UUID dangoId, int form) {
        return stack != null && !stack.isEmpty() && dangoFormOf(stack) == form
                && dangoId.equals(readDangoUuid(stack));
    }

    /** 解析该团子物品当前唯一合法的持有者：必须在线、未释放、HELD、形态一致且 holderUuid 在线。 */
    @Nullable
    private static ServerPlayer resolveLegitimateHolder(@Nullable MinecraftServer server, @Nullable UUID dangoId, int form) {
        if (server == null || dangoId == null || form < 0) return null;
        ServerPlayer dangoPlayer = server.getPlayerList().getPlayer(dangoId);
        if (dangoPlayer == null || dangoPlayer.isRemoved()) return null;
        DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(dangoPlayer);
        if (comp == null || comp.isReleased() || comp.getPhase() != DangoPlayerComponent.PHASE_HELD
                || comp.getForm() != form) return null;
        UUID holderId = comp.getHolderUuid();
        if (holderId == null) return null;
        ServerPlayer holder = server.getPlayerList().getPlayer(holderId);
        if (holder == null || holder.isRemoved()) return null;
        return holder;
    }

    /**
     * 处置一份被剥离/发现的团子物品：
     *  - 属于当前合法持有者且其身上还没有同 UUID/形态的合法物品 → 放回持有者背包（补回）；
     *  - 非法残留/复制品/团子已不是 HELD 或形态不一致 → 直接销毁且绝不掉落；
     *  - 合法持有者背包满且 allowDrop=false 时保留原处等待重试（返回 false）。
     * 返回 true 表示该物品已被处置（恢复或销毁）。
     */
    private static boolean restoreOrDestroyDango(@Nullable MinecraftServer server, @Nullable ItemStack stack,
                                                 boolean allowDrop) {
        if (server == null || stack == null || stack.isEmpty()) return true;
        UUID dangoId = readDangoUuid(stack);
        if (dangoId == null) return true;
        int form = dangoFormOf(stack);
        ServerPlayer holder = resolveLegitimateHolder(server, dangoId, form);
        if (holder == null || holderHasAnyDangoForm(holder, dangoId, form)) {
            stack.setCount(0);
            return true;
        }
        ItemStack restored = createDangoStack(form, dangoId, holder.serverLevel());
        if (restored.isEmpty()) {
            stack.setCount(0);
            return true;
        }
        Inventory inv = holder.getInventory();
        boolean stored = inv != null && inv.add(restored);
        if (!stored && inv != null && holder.getMainHandItem().isEmpty()) {
            holder.setItemInHand(InteractionHand.MAIN_HAND, restored);
            stored = true;
        }
        if (stored) {
            inv.setChanged();
            if (holder.containerMenu != null) holder.containerMenu.broadcastChanges();
            if (holder.inventoryMenu != null) holder.inventoryMenu.broadcastChanges();
            stack.setCount(0);
            return true;
        }
        if (allowDrop) {
            holder.drop(restored, false);
            stack.setCount(0);
            return true;
        }
        return false;
    }

    private static void recoverOrDiscardAll(@Nullable MinecraftServer server, @Nullable List<ItemStack> extracted) {
        if (server == null || extracted == null || extracted.isEmpty()) return;
        for (ItemStack stack : extracted) {
            try {
                restoreOrDestroyDango(server, stack, true);
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("[pathsrole] dango recoverOrDiscard failed", t);
            }
        }
    }

    /** 立即清理某个载体物品栈内嵌套的团子物品；由容器点击/丢弃防护调用。 */
    public static boolean sanitizeCarrierStack(@Nullable ServerPlayer context, @Nullable ItemStack stack) {
        if (context == null || stack == null || stack.isEmpty() || context.level() == null
                || context.level().isClientSide()) return false;
        if (!containsDangoDeep(stack)) return false;
        try {
            List<ItemStack> extracted = new ArrayList<>();
            boolean changed = stripNestedDango(stack, context.level().registryAccess(), extracted, 0);
            recoverOrDiscardAll(context.getServer(), extracted);
            return changed;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango sanitizeCarrierStack failed player={}",
                    context.getUUID(), t);
            return false;
        }
    }

    /** 清理非玩家背包槽位（容器/合成格等）里误入的团子物品或含团子的载体，返回是否有改动。 */
    public static boolean sanitizeExternalSlot(@Nullable ServerPlayer owner, @Nullable Slot slot) {
        if (owner == null || slot == null || owner.level() == null || owner.level().isClientSide()) return false;
        try {
            if (slot.container instanceof Inventory) return false;
            ItemStack stack = slot.getItem();
            if (stack == null || stack.isEmpty()) return false;
            if (!isDangoStack(stack) && !containsDangoDeep(stack)) return false;
            List<ItemStack> extracted = new ArrayList<>();
            boolean changed = stripNestedDango(stack, owner.level().registryAccess(), extracted, 0);
            recoverOrDiscardAll(owner.getServer(), extracted);
            if (!changed) return false;
            slot.set(stack.isEmpty() ? ItemStack.EMPTY : stack);
            slot.setChanged();
            return true;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango sanitizeExternalSlot failed player={}",
                    owner.getUUID(), t);
            return false;
        }
    }

    /** 清理快递盒组件（AyayayaPlayerComponent.putItem/targetItem）里夹带的团子物品，返回是否有改动。 */
    private static boolean sanitizeDeliveryComponent(ServerPlayer player, HolderLookup.Provider registries) {
        try {
            Object key = DangoUpstream.readStaticField(DELIVERY_MOD_COMPONENTS_CLASS, "AYAYAYA");
            if (key == null) return false;
            Object component = DangoUpstream.invokeUpstream(key, "peek", player);
            if (component == null) return false;
            boolean changed = false;
            for (String fieldName : new String[]{"putItem", "targetItem"}) {
                Object value = readPublicField(component, fieldName);
                if (!(value instanceof ItemStack stack) || stack.isEmpty()) continue;
                if (!isDangoStack(stack) && !containsDangoDeep(stack)) continue;
                List<ItemStack> extracted = new ArrayList<>();
                boolean stripped = stripNestedDango(stack, registries, extracted, 0);
                if (stripped) {
                    writePublicField(component, fieldName, stack.isEmpty() ? ItemStack.EMPTY : stack);
                    changed = true;
                }
                if (!extracted.isEmpty()) recoverOrDiscardAll(player.getServer(), extracted);
            }
            if (changed) {
                DangoUpstream.invokeUpstream(component, "sync");
            }
            return changed;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango delivery sweep failed player={}", player.getUUID(), t);
            return false;
        }
    }

    private static boolean sweepMenu(ServerPlayer player, @Nullable AbstractContainerMenu menu,
                                     HolderLookup.Provider registries) {
        if (menu == null) return false;
        boolean changed = false;
        ItemStack carried = menu.getCarried();
        if (carried != null && !carried.isEmpty() && (isDangoStack(carried) || containsDangoDeep(carried))) {
            if (isDangoStack(carried)) {
                UUID id = readDangoUuid(carried);
                int form = dangoFormOf(carried);
                if (id == null || !isCanonicalDangoForm(carried, form)
                        || !isLiveHeldDangoForm(player, id, form)) {
                    menu.setCarried(ItemStack.EMPTY);
                    restoreOrDestroyDango(player.getServer(), carried.copy(), true);
                    changed = true;
                }
            } else {
                List<ItemStack> extracted = new ArrayList<>();
                if (stripNestedDango(carried, registries, extracted, 0)) {
                    menu.setCarried(carried.isEmpty() ? ItemStack.EMPTY : carried);
                    changed = true;
                }
                if (!extracted.isEmpty()) recoverOrDiscardAll(player.getServer(), extracted);
            }
        }
        for (Slot slot : menu.slots) {
            if (slot == null || slot.container instanceof Inventory) continue;
            ItemStack stack = slot.getItem();
            if (stack == null || stack.isEmpty()) continue;
            if (!isDangoStack(stack) && !containsDangoDeep(stack)) continue;
            List<ItemStack> extracted = new ArrayList<>();
            boolean stripped = stripNestedDango(stack, registries, extracted, 0);
            if (stripped) {
                slot.set(stack.isEmpty() ? ItemStack.EMPTY : stack);
                slot.setChanged();
                changed = true;
            }
            if (!extracted.isEmpty()) recoverOrDiscardAll(player.getServer(), extracted);
        }
        return changed;
    }

    /** 同一玩家直接持有区（背包/光标）内同 UUID 的团子物品只保留一份，多余副本直接销毁。 */
    private static boolean dedupeDirectDango(ServerPlayer player) {
        Inventory inv = player.getInventory();
        if (inv == null) return false;
        Set<UUID> seen = new HashSet<>();
        boolean changed = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack == null || stack.isEmpty() || !isDangoStack(stack)) continue;
            UUID id = readDangoUuid(stack);
            if (id == null) continue;
            if (!seen.add(id)) {
                inv.setItem(i, ItemStack.EMPTY);
                changed = true;
            }
        }
        if (player.containerMenu != null) {
            ItemStack carried = player.containerMenu.getCarried();
            if (carried != null && !carried.isEmpty() && isDangoStack(carried)) {
                UUID id = readDangoUuid(carried);
                if (id != null && !seen.add(id)) {
                    player.containerMenu.setCarried(ItemStack.EMPTY);
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static void sweepPlayer(ServerPlayer player, HolderLookup.Provider registries) {
        boolean changed = false;
        Inventory inv = player.getInventory();
        if (inv != null) {
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack stack = inv.getItem(i);
                if (stack == null || stack.isEmpty()) continue;
                if (isDangoStack(stack)) {
                    UUID id = readDangoUuid(stack);
                    int form = dangoFormOf(stack);
                    if (id == null || !isCanonicalDangoForm(stack, form)
                            || !isLiveHeldDangoForm(player, id, form)) {
                        inv.setItem(i, ItemStack.EMPTY);
                        changed = true;
                        restoreOrDestroyDango(player.getServer(), stack.copy(), true);
                    }
                } else if (containsDangoDeep(stack)) {
                    List<ItemStack> extracted = new ArrayList<>();
                    boolean stripped = stripNestedDango(stack, registries, extracted, 0);
                    if (stripped) {
                        inv.setItem(i, stack.isEmpty() ? ItemStack.EMPTY : stack);
                        changed = true;
                    }
                    if (!extracted.isEmpty()) recoverOrDiscardAll(player.getServer(), extracted);
                }
            }
        }
        changed |= sweepMenu(player, player.containerMenu, registries);
        if (player.inventoryMenu != null && player.inventoryMenu != player.containerMenu) {
            changed |= sweepMenu(player, player.inventoryMenu, registries);
        }
        var ender = player.getEnderChestInventory();
        if (ender != null) {
            for (int i = 0; i < ender.getContainerSize(); i++) {
                ItemStack stack = ender.getItem(i);
                if (stack == null || stack.isEmpty()) continue;
                if (!isDangoStack(stack) && !containsDangoDeep(stack)) continue;
                List<ItemStack> extracted = new ArrayList<>();
                boolean stripped = stripNestedDango(stack, registries, extracted, 0);
                if (stripped) {
                    ender.setItem(i, stack.isEmpty() ? ItemStack.EMPTY : stack);
                    changed = true;
                }
                if (!extracted.isEmpty()) recoverOrDiscardAll(player.getServer(), extracted);
            }
        }
        changed |= sanitizeDeliveryComponent(player, registries);
        changed |= dedupeDirectDango(player);
        if (changed) {
            if (inv != null) inv.setChanged();
            if (player.containerMenu != null) player.containerMenu.broadcastChanges();
            if (player.inventoryMenu != null) player.inventoryMenu.broadcastChanges();
        }
    }

    private static void sanitizeWorldEntityInternal(Entity entity, MinecraftServer server,
                                                     HolderLookup.Provider registries) {
        if (entity == null || entity.isRemoved()) return;
        if (entity instanceof ItemEntity itemEntity) {
            ItemStack stack = itemEntity.getItem();
            if (stack == null || stack.isEmpty()) return;
            if (isDangoStack(stack)) {
                // 合法持有者仍缺这份物品则归还；归还失败（背包满）时保留地面等待重试，否则销毁
                if (restoreOrDestroyDango(server, stack.copy(), false)) {
                    itemEntity.setItem(ItemStack.EMPTY);
                    itemEntity.discard();
                }
                return;
            }
            if (containsDangoDeep(stack)) {
                List<ItemStack> extracted = new ArrayList<>();
                boolean changed = stripNestedDango(stack, registries, extracted, 0);
                if (!extracted.isEmpty()) recoverOrDiscardAll(server, extracted);
                if (stack.isEmpty()) {
                    itemEntity.setItem(ItemStack.EMPTY);
                    itemEntity.discard();
                } else if (changed) {
                    itemEntity.setItem(stack);
                }
            }
            return;
        }
        if (isInstanceOfClass(entity.getClass(), PIGEON_ENTITY_CLASS)) {
            Object raw = readFieldCached(entity, PIGEON_ATTACHMENT_FIELD);
            if (!(raw instanceof CompoundTag attachTag) || attachTag.isEmpty()) return;
            ItemStack attached = ItemStack.parseOptional(registries, attachTag);
            if (attached.isEmpty()) return;
            if (!isDangoStack(attached) && !containsDangoDeep(attached)) return;
            List<ItemStack> extracted = new ArrayList<>();
            boolean changed = stripNestedDango(attached, registries, extracted, 0);
            if (!extracted.isEmpty()) recoverOrDiscardAll(server, extracted);
            if (!changed) return;
            if (attached.isEmpty()) {
                writeFieldCached(entity, PIGEON_ATTACHMENT_FIELD, null);
            } else {
                Tag saved = attached.save(registries);
                writeFieldCached(entity, PIGEON_ATTACHMENT_FIELD, saved instanceof CompoundTag ct ? ct : null);
            }
            return;
        }
        // 展示框（含荧光展示框）里已放入的团子物品/夹带团子的载体：剥离并补回合法持有者或销毁
        if (entity instanceof ItemFrame frame) {
            ItemStack frameStack = frame.getItem();
            if (frameStack == null || frameStack.isEmpty()) return;
            if (!isDangoStack(frameStack) && !containsDangoDeep(frameStack)) return;
            List<ItemStack> extracted = new ArrayList<>();
            boolean changed = stripNestedDango(frameStack, registries, extracted, 0);
            if (!extracted.isEmpty()) recoverOrDiscardAll(server, extracted);
            if (changed) frame.setItem(frameStack.isEmpty() ? ItemStack.EMPTY : frameStack);
            return;
        }
        // 盔甲架以及会拾取/叼走物品的生物：装备槽里直接持有或夹带团子物品时剥离回收（玩家由 sweepPlayer 处理）
        if (entity instanceof LivingEntity living && !(entity instanceof Player)) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                ItemStack equipped = living.getItemBySlot(slot);
                if (equipped == null || equipped.isEmpty()) continue;
                if (!isDangoStack(equipped) && !containsDangoDeep(equipped)) continue;
                List<ItemStack> extracted = new ArrayList<>();
                boolean changed = stripNestedDango(equipped, registries, extracted, 0);
                if (!extracted.isEmpty()) recoverOrDiscardAll(server, extracted);
                if (changed) living.setItemSlot(slot, equipped.isEmpty() ? ItemStack.EMPTY : equipped);
            }
        }
    }

    /** 清理单个世界实体（信鸽附件 / 地面掉落物）里夹带的团子物品；由实体加载事件与巡检调用。 */
    public static void sanitizeWorldEntity(@Nullable Entity entity, @Nullable MinecraftServer server) {
        if (entity == null || server == null) return;
        try {
            sanitizeWorldEntityInternal(entity, server, server.registryAccess());
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango sanitizeWorldEntity failed", t);
        }
    }

    /**
     * 服务端统一兜底巡检（每个服务器 tick 调用）：
     *  - 每个 tick 扫描在线玩家的背包、菜单槽位、光标、末影箱、嵌套收纳袋/信封附件、快递盒组件，
     *    不合法/形态不匹配/复制出的团子物品直接清除不掉落；合法持有者被藏进载体的那份补回背包；
     *  - 每 5 tick 扫描已加载世界的信鸽附件与地面掉落物，剥离/回收/销毁夹带的团子物品。
     */
    public static void sweepServer(@Nullable MinecraftServer server) {
        if (server == null) return;
        try {
            sweepTick++;
            HolderLookup.Provider registries = server.registryAccess();
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (player == null || player.isRemoved() || player.level() == null
                        || player.level().isClientSide()) continue;
                try {
                    sweepPlayer(player, registries);
                } catch (Throwable t) {
                    PathsRoleMod.LOGGER.warn("[pathsrole] dango player sweep failed player={}",
                            player.getUUID(), t);
                }
            }
            if (sweepTick % 5 == 0) {
                for (ServerLevel level : server.getAllLevels()) {
                    try {
                        for (Entity entity : level.getAllEntities()) {
                            sanitizeWorldEntityInternal(entity, server, registries);
                        }
                    } catch (Throwable t) {
                        PathsRoleMod.LOGGER.warn("[pathsrole] dango world sweep failed level={}",
                                level.dimension().location(), t);
                    }
                }
            }
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] dango sweepServer failed", t);
        }
    }

    private static boolean isInstanceOfClass(Class<?> cls, String className) {
        if (cls == null || className == null) return false;
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            if (className.equals(c.getName())) return true;
        }
        return false;
    }

    @Nullable
    private static Object readPublicField(Object target, String name) {
        if (target == null || name == null) return null;
        try {
            return target.getClass().getField(name).get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void writePublicField(Object target, String name, @Nullable Object value) {
        if (target == null || name == null) return;
        try {
            target.getClass().getField(name).set(target, value);
        } catch (Throwable ignored) {
        }
    }

    @Nullable
    private static Field resolveField(Class<?> cls, String name) {
        if (cls == null || name == null) return null;
        String cacheKey = cls.getName() + "#" + name;
        Optional<Field> cached = REFLECT_FIELDS.get(cacheKey);
        if (cached != null) return cached.orElse(null);
        Field found = null;
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                // PigeonEntity 的 attachmentItemTag 无公共访问器且不写入存档，只能反射读取/清空；
                // trySetAccessible 失败时降级依赖信封物品的嵌套扫描（投递到玩家背包后仍会被清理）。
                if (f.trySetAccessible()) found = f;
                break;
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable ignored) {
                break;
            }
        }
        REFLECT_FIELDS.put(cacheKey, Optional.ofNullable(found));
        return found;
    }

    @Nullable
    private static Object readFieldCached(Object target, String name) {
        Field f = resolveField(target.getClass(), name);
        if (f == null) return null;
        try {
            return f.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean writeFieldCached(Object target, String name, @Nullable Object value) {
        Field f = resolveField(target.getClass(), name);
        if (f == null) return false;
        try {
            f.set(target, value);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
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
