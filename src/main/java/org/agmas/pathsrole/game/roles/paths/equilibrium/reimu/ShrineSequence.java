package org.agmas.pathsrole.game.roles.paths.equilibrium.reimu;

import io.wifi.starrailexpress.cca.PlayerBodyEntityComponent;
import io.wifi.starrailexpress.event.OnDeathWithBody;
import io.wifi.starrailexpress.event.OnGameEnd;
import io.wifi.starrailexpress.event.OnGameTrueStarted;
import net.minecraft.world.item.ItemStack;
import org.agmas.pathsrole.content.item.ShrineItem;
import org.agmas.pathsrole.init.ModItems;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 博丽灵梦神社拉黑名单与局内状态清理。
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
        if (!shrineBannedPlayers.remove(uuid)) {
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
        OnGameTrueStarted.EVENT.register(level -> ShrineItem.resetReimuTracking());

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

    public static void reset() {
        shrineBannedPlayers.clear();
        ShrineItem.resetReimuTracking();
    }
}
