package org.agmas.pathsrole.game.roles.paths.abundance.pig;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Utility class for pig form transform expiry management.
 * Used by PigEntityMixin internally and by non-mixin code (PigPlayerComponent, ModRoles).
 */
public class PigFormHelper {

    private static final Map<UUID, Long> TRANSFORM_EXPIRY = new HashMap<>();

    public static void markTransformExpiry(UUID uuid, long expiryTick) {
        if (uuid == null) return;
        TRANSFORM_EXPIRY.put(uuid, expiryTick);
    }

    public static void clearTransformExpiry(UUID uuid) {
        if (uuid == null) return;
        TRANSFORM_EXPIRY.remove(uuid);
    }

    public static Long getTransformExpiry(UUID uuid) {
        if (uuid == null) return null;
        return TRANSFORM_EXPIRY.get(uuid);
    }

    /**
     * 在服务器 tick 里统一处理猪形态到期。
     * <p>原实现挂在 {@code Entity.tick} 上（每个实体都要跑一遍），而且先 {@code cleanExpired}
     * 再查表：一旦跳 tick 导致条目先被清掉，猪形态就永远结束不了。这里改成先判断到期再清理。
     */
    public static void tickAll(net.minecraft.server.MinecraftServer server) {
        if (server == null || !server.isRunning()) {
            return;
        }
        long currentTick = server.overworld().getGameTime();
        for (var player : server.getPlayerList().getPlayers()) {
            PigPlayerComponent comp = org.agmas.pathsrole.cca.PathsroleComponents.PIG_PLAYER_KEY.getNullable(player);
            if (comp == null || !comp.isInPigForm()) {
                continue;
            }
            Long expiryTick = TRANSFORM_EXPIRY.get(player.getUUID());
            if (expiryTick == null) {
                continue;
            }
            if (currentTick >= expiryTick) {
                comp.setPigForm(false, net.minecraft.Util.NIL_UUID);
                TRANSFORM_EXPIRY.remove(player.getUUID());
                player.refreshDimensions();
            }
        }
        cleanExpired(currentTick);
    }

    /**
     * 清除所有已过期的条目，防止内存泄漏。
     */
    public static void cleanExpired(long currentTick) {
        TRANSFORM_EXPIRY.entrySet().removeIf(entry -> entry.getValue() == null || entry.getValue() < currentTick);
    }
}