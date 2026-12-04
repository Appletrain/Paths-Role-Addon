package org.agmas.noellesroles.game.roles.innocence.fool;

import io.wifi.starrailexpress.cca.PlayerBodyEntityComponent;
import io.wifi.starrailexpress.content.entity.PlayerBodyEntity;
import io.wifi.starrailexpress.event.OnDeathWithBody;
import io.wifi.starrailexpress.event.OnGameEnd;
import net.minecraft.world.item.ItemStack;
import org.agmas.pathsrole.content.item.ShrineItem;
import org.agmas.pathsrole.init.ModItems;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 神社序列里「仍然在被使用」的那部分状态。
 *
 * <p>原来的「神社场景」整套（结构投影降落、全员传送、60 秒时限、保护名单、强制加载区块）
 * 已经全仓没有任何触发点（{@code startSequence} / {@code applyShrineEntranceEffects} 无调用者），
 * 且结构文件 `structures/shrine.json` 有 11 MB / 9.4 万方块，服务端主线程解析它会直接卡服，
 * 所以整块删除。这里只保留仍被引用的：
 * <ul>
 *   <li>巫女的拉黑名单（{@code isPlayerBanned} / {@code togglePlayerBan} / {@code getBannedPlayers}）</li>
 *   <li>死亡后清掉尸体背包里的御币</li>
 *   <li>对局结束时重置拉黑名单与神社道具冷却</li>
 * </ul>
 */
public final class ShrineSequence {

    /** 巫女拉黑的玩家（无法在神社赛钱箱购买物品） */
    private static final Set<UUID> shrineBannedPlayers = new HashSet<>();

    private static boolean eventsRegistered = false;

    private ShrineSequence() {
    }

    public static boolean isPlayerBanned(UUID uuid) {
        return uuid != null && shrineBannedPlayers.contains(uuid);
    }

    public static void togglePlayerBan(UUID uuid) {
        if (uuid == null) {
            return;
        }
        if (shrineBannedPlayers.contains(uuid)) {
            shrineBannedPlayers.remove(uuid);
        } else {
            shrineBannedPlayers.add(uuid);
        }
    }

    public static Set<UUID> getBannedPlayers() {
        return shrineBannedPlayers;
    }

    public static void registerEvents() {
        if (eventsRegistered) {
            return;
        }
        eventsRegistered = true;

        OnGameEnd.EVENT.register((level, gameWorldComponent) -> reset());

        // 神社道具（御币）的冷却原来是 static 墙钟，会跨局残留，这里在对局真正开始时清一次
        io.wifi.starrailexpress.event.OnGameTrueStarted.EVENT.register(level -> ShrineItem.resetReimuTracking());

        // 玩家死亡后清除尸体背包中的神社相关物品
        OnDeathWithBody.EVENT.register((victim, killer, deathReason, body) -> {
            if (body == null) {
                return;
            }
            PlayerBodyEntityComponent bodyComp = PlayerBodyEntityComponent.KEY.get(body);
            if (bodyComp == null) {
                return;
            }
            var inv = bodyComp.getCorpseInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack stack = inv.getItem(i);
                if (stack.getItem() == ModItems.SHRINE) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
            }
        });
    }

    /** 对局结束/中止时清理跨局状态 */
    public static void reset() {
        shrineBannedPlayers.clear();
        ShrineItem.resetReimuTracking();
    }
}
