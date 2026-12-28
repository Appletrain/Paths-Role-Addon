package org.agmas.pathsrole.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoEvents;

/**
 * 团子专用按键包（C2S）：
 *  - ACTION_DROP：团子玩家按 Q。绕过上游“禁止丢弃物品”的拦截，单独通知服务端：
 *    抱着团子 → 放下；持有团子刀/盾 → 团子脱离并清掉物品（不掉落盾牌/刀）。
 *  - ACTION_JUMP_RELEASE：被抱着的团子玩家按空格 → 主动挣脱落地。
 *
 * 服务器防护：只接受白名单 action；玩家为空直接丢弃；处理函数包 try/catch，
 * 异常只记日志不会把服务端主线程打崩；真正的状态校验仍在 DangoEvents.handleKeyPayload 内。
 */
public record DangoKeyPayload(int action) implements CustomPacketPayload {
    public static final int ACTION_DROP = 0;
    public static final int ACTION_JUMP_RELEASE = 1;

    public static final CustomPacketPayload.Type<DangoKeyPayload> TYPE =
            new CustomPacketPayload.Type<>(PathsRoleMod.id("dango_key"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DangoKeyPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeByte(payload == null ? -1 : payload.action),
            buf -> new DangoKeyPayload(buf.readByte() & 0xFF));

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static boolean isValidAction(int action) {
        return action == ACTION_DROP || action == ACTION_JUMP_RELEASE;
    }

    /** 同一玩家同一 action 的最小发送间隔（50ms ≈ 1 tick）；防止伪造客户端刷包触发高频状态处理。 */
    private static final long MIN_INTERVAL_NANOS = 50_000_000L;
    private static final java.util.Map<String, Long> LAST_ACTION_NANOS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 限频记录保留时长：超过该时间的旧条目会被清理，避免长期运行 Map 无限增长。 */
    private static final long RATE_ENTRY_TTL_NANOS = 60_000_000_000L;

    /** 服务端对按键包按“玩家+action”做轻量速率限制；超出间隔的请求直接丢弃。 */
    public static boolean allowKeyRate(ServerPlayer player, int action) {
        if (player == null || !isValidAction(action)) return false;
        long now = System.nanoTime();
        String key = player.getUUID() + ":" + action;
        boolean[] allowed = {false};
        LAST_ACTION_NANOS.compute(key, (k, last) -> {
            if (last == null || last > now || now - last >= MIN_INTERVAL_NANOS) {
                allowed[0] = true;
                return now;
            }
            return last;
        });
        // 按 TTL 精确清理过期条目（不再全表清空导致所有玩家限频被重置）
        if (LAST_ACTION_NANOS.size() > 4096) {
            long cutoff = now - RATE_ENTRY_TTL_NANOS;
            LAST_ACTION_NANOS.entrySet().removeIf(e -> e.getValue() == null || e.getValue() < cutoff);
        }
        return allowed[0];
    }

    /** 玩家断线时移除其限频记录。 */
    public static void clearPlayerRate(java.util.UUID playerId) {
        if (playerId == null) return;
        String prefix = playerId + ":";
        LAST_ACTION_NANOS.keySet().removeIf(k -> k != null && k.startsWith(prefix));
    }

    public static void register() {
        PayloadTypeRegistry.playC2S().register(TYPE, STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TYPE, (payload, context) -> {
            if (payload == null || context == null || context.player() == null || context.server() == null) return;
            int action = payload.action();
            if (!isValidAction(action)) return;
            ServerPlayer player = context.player();
            if (player.isRemoved()) return;
            if (!allowKeyRate(player, action)) return;
            try {
                context.server().execute(() -> {
                    try {
                        if (player.isRemoved() || player.hasDisconnected() || player.level() == null
                                || player.level().isClientSide() || player.serverLevel() == null) return;
                        DangoEvents.handleKeyPayload(player, action);
                    } catch (Throwable t) {
                        PathsRoleMod.LOGGER.warn("[pathsrole] 处理团子按键包失败 action={} player={}",
                                action, player.getUUID(), t);
                    }
                });
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("[pathsrole] 调度团子按键包失败 action={} player={}",
                        action, player.getUUID(), t);
            }
        });
    }
}