package org.agmas.pathsrole.client;

import io.wifi.starrailexpress.contract.client.HudVisibilityGate;
import io.wifi.starrailexpress.event.client.OnRenderRoleName;
import io.wifi.starrailexpress.rules.ChatHudRules;
import io.wifi.starrailexpress.util.TrueFalseResult;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.PathsRoleModClient;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 团子 60s 碎裂（{@code PHASE_CONCUSSION}）状态的客户端信息屏蔽。
 *
 * <p>背景：碎裂期间本模组通过上游 {@code PlayerEliminationEvents.IS_RESTING} 把团子判定为“非存活”，
 * 上游 {@code GameUtils.isPlayerSpectatingOrCreative(player)} 因此返回 true，客户端会按“死亡旁观者”
 * 给团子开放一整套旁观信息：聊天消息框 / Tab 玩家列表（{@code cachedRenderVanillaHud}）、直觉与直觉夜视、
 * 准星角色名/词缀/8 格识别距离、对局时钟等。团子 60 秒后会复活并重新认主，碎裂期间不应获得旁观情报，
 * 这里全部走官方扩展点屏蔽（不写 Mixin）：
 * <ul>
 *   <li>{@link ChatHudRules#cantUseChatHud}：命中后上游 {@code SREClient} 将
 *       {@code cachedRenderVanillaHud} 与 {@code canRenderChatHud} 同时置 false，
 *       一次屏蔽聊天消息框 + Tab 玩家列表 + 原版 HUD；</li>
 *   <li>{@code ClientReceiveMessageEvents.ALLOW_CHAT}：碎裂期间不把玩家聊天写入聊天记录（复活后也不会补显）；</li>
 *   <li>{@link OnRenderRoleName#RENDER_ALL} 返回 FALSE + {@link OnRenderRoleName#suppressSpectatorRoleWhen}：
 *       屏蔽准星角色名/词缀/傀儡信息以及旁观专属的身份显示；</li>
 *   <li>{@link HudVisibilityGate}：屏蔽 CHAT / INSTINCT / TIMER 三层（聊天框、直觉高亮与直觉夜视、对局时钟）；</li>
 * </ul>
 * 只对“本地玩家 = 进行中对局里正处于碎裂状态的团子”生效，复活后自动恢复。
 */
public final class DangoClientIsolationRules {

    private DangoClientIsolationRules() {
    }

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) return;

        // 碎裂期间视为“不可使用聊天 HUD”：上游 SREClient 会同时关掉聊天框、Tab 列表与原版 HUD
        ChatHudRules.cantUseChatHud.add(DangoClientIsolationRules::isDownedDango);

        // 碎裂期间不接收/不记录玩家聊天（消息框已隐藏，同时避免复活后聊天记录补显）
        ClientReceiveMessageEvents.ALLOW_CHAT.register((message, signedMessage, sender, params, receptionTimestamp) ->
                !isDownedLocalDango());

        // 准星身份信息（角色名 / 词缀 / 傀儡信息）整块跳过；另兜底关闭旁观专属角色名显示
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
    }

    /** 该玩家是否是本地视角下正在进行对局、且处于 60s 碎裂状态的团子。 */
    public static boolean isDownedDango(@Nullable Player player) {
        if (!(player instanceof AbstractClientPlayer clientPlayer)) return false;
        return PathsRoleModClient.isDownedDango(clientPlayer);
    }

    private static boolean isDownedLocalDango() {
        Minecraft client = Minecraft.getInstance();
        if (client == null) return false;
        LocalPlayer player = client.player;
        return player != null && PathsRoleModClient.isDownedDango(player);
    }
}
