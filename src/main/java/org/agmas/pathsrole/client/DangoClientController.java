package org.agmas.pathsrole.client;

import io.wifi.starrailexpress.api.registry.ClientRoleController;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import org.agmas.pathsrole.PathsRoleModClient;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoEvents;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoPlayerComponent;
import org.agmas.pathsrole.network.DangoKeyPayload;
import org.jetbrains.annotations.Nullable;

/**
 * 团子客户端输入/界面控制（全部走上游 {@link ClientRoleController}）：
 *  - key/button：用上游 {@code isBoundKeyPressed / isBoundMousePressed} 在物理按下沿匹配当前 keyDrop / keyJump 绑定，
 *    绕过上游对 KeyMapping 的屏蔽，发送团子专用按键包（Q 放下/脱离、被抱时空格挣脱），并吞掉这次按键避免原版重复处理；
 *  - blockScreen：抱人时阻止打开任意容器界面，碎裂状态阻止打开聊天栏（Minecraft.setScreen 入口直接拦截，无闪屏）。
 *
 * 仍保留 tickCamera 里对“已经打开的界面”的关闭兜底（状态在界面打开期间发生变化时用）。
 */
public final class DangoClientController implements ClientRoleController {
    public static final DangoClientController INSTANCE = new DangoClientController();

    private DangoClientController() {
    }

    @Override
    public boolean key(long window, int key, int scanCode, int action) {
        if (action != ACTION_PRESS) return false;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null || client.screen != null || client.options == null) return false;
        if (ClientRoleController.isBoundKeyPressed(client.options.keyDrop, key, scanCode, action)) {
            return sendDropKey(client);
        }
        if (ClientRoleController.isBoundKeyPressed(client.options.keyJump, key, scanCode, action)) {
            return sendJumpRelease(client);
        }
        return false;
    }

    @Override
    public boolean button(long window, int button, int action, int modifiers) {
        if (action != ACTION_PRESS) return false;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null || client.screen != null || client.options == null) return false;
        if (ClientRoleController.isBoundMousePressed(client.options.keyDrop, button, action)) {
            return sendDropKey(client);
        }
        if (ClientRoleController.isBoundMousePressed(client.options.keyJump, button, action)) {
            return sendJumpRelease(client);
        }
        return false;
    }

    @Override
    public boolean blockScreen(@Nullable Screen screen) {
        if (screen == null) return false;
        Minecraft client = Minecraft.getInstance();
        LocalPlayer local = client == null ? null : client.player;
        if (local == null) return false;
        if (screen instanceof AbstractContainerScreen<?>) {
            return PathsRoleModClient.isCarryingDango(local);
        }
        if (screen instanceof ChatScreen) {
            DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(local);
            return comp != null && !comp.isReleased() && PathsRoleModClient.isActiveDango(local)
                    && comp.getPhase() == DangoPlayerComponent.PHASE_CONCUSSION;
        }
        return false;
    }

    private static boolean sendDropKey(Minecraft client) {
        LocalPlayer local = client.player;
        if (local == null || !ClientPlayNetworking.canSend(DangoKeyPayload.TYPE)) return false;
        if (PathsRoleModClient.isCarryingDango(local) || PathsRoleModClient.isHoldingDango(local)
                || DangoEvents.holdingDangoItem(local)) {
            ClientPlayNetworking.send(new DangoKeyPayload(DangoKeyPayload.ACTION_DROP));
            return true;
        }
        return false;
    }

    private static boolean sendJumpRelease(Minecraft client) {
        LocalPlayer local = client.player;
        if (local == null || !ClientPlayNetworking.canSend(DangoKeyPayload.TYPE)) return false;
        DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(local);
        if (comp != null && !comp.isReleased() && comp.getPhase() == DangoPlayerComponent.PHASE_CARRIED) {
            ClientPlayNetworking.send(new DangoKeyPayload(DangoKeyPayload.ACTION_JUMP_RELEASE));
            return true;
        }
        return false;
    }
}
