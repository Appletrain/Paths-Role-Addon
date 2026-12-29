package org.agmas.pathsrole.client;

import io.wifi.starrailexpress.contract.client.HudVisibilityGate;
import io.wifi.starrailexpress.event.client.OnRenderRoleName;
import io.wifi.starrailexpress.rules.ChatHudRules;
import io.wifi.starrailexpress.util.TrueFalseResult;
import io.wifi.utils.client.betterrender.FakeGuiGraphics;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import org.agmas.noellesroles.client.event.CommonHudRenderCallback;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.PathsRoleModClient;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;

/**
 * 团子 60s 碎裂（{@code PHASE_CONCUSSION}）状态的客户端信息屏蔽。
 *
 * <p>背景：碎裂期间本模组通过上游 {@code PlayerEliminationEvents.IS_RESTING} 把团子判定为“非存活”，
 * 上游 {@code GameUtils.isPlayerSpectatingOrCreative(player)} 因此返回 true，客户端会按“死亡旁观者”
 * 给团子开放一整套旁观信息：聊天消息框 / Tab 玩家列表（{@code cachedRenderVanillaHud}）、直觉与直觉夜视、
 * 准星角色名/词缀/8 格识别距离、对局时钟、游戏事件日程（{@code MurderTimeHud}）、尸体提示、玩家加入/死亡播报、
 * 顶中广播横幅等。团子 60 秒后会复活并恢复为普通存活角色，碎裂期间不应获得旁观情报，
 * 复活后也不保留任何旁观信息；这里全部走现有扩展点屏蔽（项目契约零 Mixin，不写 Mixin）：
 * <ul>
 *   <li>{@link ChatHudRules#cantUseChatHud}：命中后上游 {@code SREClient} 将
 *       {@code cachedRenderVanillaHud} 与 {@code canRenderChatHud} 同时置 false，
 *       一次屏蔽聊天消息框 + Tab 玩家列表 + 原版 HUD；</li>
 *   <li>{@code ClientReceiveMessageEvents.ALLOW_CHAT} / {@code ALLOW_GAME}：碎裂期间不接收/不记录玩家聊天、
 *       服务器系统消息（含玩家加入/退出、尸体发现、死亡播报等）与 actionbar 游戏事件提示；</li>
 *   <li>{@link OnRenderRoleName#RENDER_ALL} 返回 FALSE + {@link OnRenderRoleName#suppressSpectatorRoleWhen}：
 *       整块跳过角色名/词缀/傀儡信息、旁观专属身份显示，以及挂在 RENDER_END 的尸体提示 HUD
 *       （{@code PlayerBodyHud} / {@code ForensicHud}）；</li>
 *   <li>{@link HudVisibilityGate}：屏蔽 CHAT / INSTINCT / TIMER 三层（聊天框、直觉高亮与直觉夜视、对局时钟）；</li>
 *   <li>{@link CommonHudRenderCallback}：给上游注册的公共 HUD 回调套一层本地门控，
 *       碎裂期间整块跳过（含游戏事件日程 {@code MurderTimeHud}、投票/地图/技能/词条等公共 HUD）；</li>
 *   <li>广播横幅缓冲（{@code NoellesrolesClient.currentBroadcastMessage}）：碎裂期间逐 tick 清空，
 *       避免顶中广播显示游戏事件/死亡播报。</li>
 * </ul>
 * 只对“本地玩家 = 进行中对局里正处于碎裂状态的团子”生效；复活后恢复常规存活角色 HUD，
 * 因 RENDER_ALL/聊天/系统消息等均为实时门控，不会补显碎裂期间错过的旁观情报。
 */
public final class DangoClientIsolationRules {

    private DangoClientIsolationRules() {
    }

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
    private static final AtomicBoolean COMMON_HUD_WRAP_WARNED = new AtomicBoolean(false);
    private static final AtomicBoolean BROADCAST_WARNED = new AtomicBoolean(false);
    private static volatile Field broadcastBufferField;
    private static volatile Method commonHudConsumerMethod;
    private static volatile boolean broadcastBufferUnavailable;

    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) return;

        // 碎裂期间视为“不可使用聊天 HUD”：上游 SREClient 会同时关掉聊天框、Tab 列表与原版 HUD
        ChatHudRules.cantUseChatHud.add(DangoClientIsolationRules::isDownedDango);

        // 碎裂期间不接收/不记录玩家聊天（消息框已隐藏，同时避免复活后聊天记录补显）
        ClientReceiveMessageEvents.ALLOW_CHAT.register((message, signedMessage, sender, params, receptionTimestamp) ->
                !isDownedLocalDango());
        // 碎裂期间同样不接收服务器系统消息/actionbar 提示：玩家加入/离开、尸体发现、死亡播报、游戏事件提示等
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> !isDownedLocalDango());

        // 准星身份信息（角色名 / 词缀 / 傀儡信息）整块跳过；同时阻断挂在 RENDER_END 的尸体提示/验尸 HUD
        // 另兜底关闭旁观专属角色名显示
        OnRenderRoleName.RENDER_ALL.register((player, context, tickCounter, font) ->
                isDownedDango(player) ? TrueFalseResult.FALSE : TrueFalseResult.PASS);
        OnRenderRoleName.suppressSpectatorRoleWhen(DangoClientIsolationRules::isDownedLocalDango);

        // 聊天层 / 直觉（含直觉夜视与高亮）/ 对局时钟层
        HudVisibilityGate.register(layer -> {
            if (layer != HudVisibilityGate.Layer.CHAT
                    && layer != HudVisibilityGate.Layer.INSTINCT
                    && layer != HudVisibilityGate.Layer.TIMER) {
                return false;
            }
            return isDownedLocalDango();
        });

        // 公共 HUD 回调（游戏事件日程 / 广播等）不是可取消事件：首次及逐 tick 幂等包装为本地门控回调
        gateCommonHudConsumers();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            gateCommonHudConsumers();
            suppressBroadcastBannerWhileDowned();
        });
    }

    /** 该玩家是否是本地视角下正在进行对局、且处于 60s 碎裂状态的团子。 */
    public static boolean isDownedDango(@Nullable Player player) {
        if (!(player instanceof AbstractClientPlayer clientPlayer)) return false;
        return PathsRoleModClient.isDownedDango(clientPlayer);
    }

    /** 本地玩家当前是否正处于团子 60s 碎裂状态（实时读取，不缓存）。 */
    public static boolean isDownedLocalDango() {
        Minecraft client = Minecraft.getInstance();
        if (client == null) return false;
        LocalPlayer player = client.player;
        return player != null && PathsRoleModClient.isDownedDango(player);
    }

    /**
     * 给 {@link CommonHudRenderCallback} 里已注册的所有公共 HUD 回调套一层门控包装。
     * 上游的公共 HUD 回调列表是普通 ArrayList 且没有取消机制，这里只做幂等替换（不会重复包装），
     * 碎裂期间跳过渲染，复活后按原样委托。只影响本地客户端渲染，不触碰任何服务端状态。
     */
    @SuppressWarnings("unchecked")
    private static void gateCommonHudConsumers() {
        try {
            Method getConsumer = commonHudConsumerMethod;
            if (getConsumer == null) {
                getConsumer = CommonHudRenderCallback.EVENT.getClass().getMethod("getConsumer");
                commonHudConsumerMethod = getConsumer;
            }
            Object raw = getConsumer.invoke(CommonHudRenderCallback.EVENT);
            if (!(raw instanceof List<?>)) return;
            List<Object> consumers = (List<Object>) raw;
            if (consumers.isEmpty()) return;
            synchronized (consumers) {
                for (int i = 0; i < consumers.size(); i++) {
                    Object original = consumers.get(i);
                    if (!(original instanceof BiConsumer<?, ?>) || original instanceof DownedDangoGatedHud) continue;
                    consumers.set(i, new DownedDangoGatedHud((BiConsumer<FakeGuiGraphics, DeltaTracker>) original));
                }
            }
        } catch (Throwable t) {
            if (COMMON_HUD_WRAP_WARNED.compareAndSet(false, true)) {
                PathsRoleMod.LOGGER.warn("[pathsrole] failed to gate common HUD while dango is downed", t);
            }
        }
    }

    /**
     * 碎裂期间清空顶中广播横幅缓冲（{@code NoellesrolesClient.currentBroadcastMessage}）。
     * 该缓冲由上游广播包直接写入且渲染时不做存活判定，不清理会让碎裂团子看到死亡播报/公共广播。
     * 字段不在 role-api 编译桩里，反射一次后缓存；失败只告警一次并按无广播缓冲处理。
     */
    private static void suppressBroadcastBannerWhileDowned() {
        if (!isDownedLocalDango() || broadcastBufferUnavailable) return;
        try {
            Field field = broadcastBufferField;
            if (field == null) {
                Class<?> clientClass = Class.forName("org.agmas.noellesroles.client.NoellesrolesClient");
                field = clientClass.getField("currentBroadcastMessage");
                broadcastBufferField = field;
            }
            Object raw = field.get(null);
            if (raw instanceof List<?> list && !list.isEmpty()) {
                synchronized (list) {
                    list.clear();
                }
            }
        } catch (Throwable t) {
            broadcastBufferUnavailable = true;
            if (BROADCAST_WARNED.compareAndSet(false, true)) {
                PathsRoleMod.LOGGER.warn("[pathsrole] failed to clear downed dango broadcast banner buffer", t);
            }
        }
    }

    /** 本地门控包装：团子碎裂期间跳过被包装的公共 HUD 回调，其余时间原样委托。 */
    private static final class DownedDangoGatedHud implements BiConsumer<FakeGuiGraphics, DeltaTracker> {
        private final BiConsumer<FakeGuiGraphics, DeltaTracker> delegate;

        private DownedDangoGatedHud(BiConsumer<FakeGuiGraphics, DeltaTracker> delegate) {
            this.delegate = delegate;
        }

        @Override
        public void accept(FakeGuiGraphics graphics, DeltaTracker deltaTracker) {
            if (isDownedLocalDango()) return;
            delegate.accept(graphics, deltaTracker);
        }
    }
}
