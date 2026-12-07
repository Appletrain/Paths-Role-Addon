package org.agmas.pathsrole.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import org.agmas.pathsrole.input.KeyBindings;
import org.agmas.pathsrole.network.JosukeSkillC2SPacket;
import org.agmas.pathsrole.network.RecallSheerHeartPacket;

import java.util.UUID;

public class KeyInputHandler {
    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (KeyBindings.RECALL_SHEER_HEART.consumeClick()) {
                if (client.player == null) {
                    continue;
                }
                // G 键同时承载「吉良蹲下收回穿心」和「仗助净化」，必须先确认自己是对应角色再发包，
                // 否则任何角色按一下都会往服务端发无效包（也会暴露按键行为）
                var gameComponent = io.wifi.starrailexpress.client.SREClient.gameComponent;
                if (gameComponent == null) {
                    continue;
                }
                UUID self = client.player.getUUID();
                if (client.player.isCrouching()) {
                    if (gameComponent.isRole(self, org.agmas.pathsrole.init.ModRoles.KIRA)) {
                        ClientPlayNetworking.send(new RecallSheerHeartPacket());
                    }
                } else {
                    if (gameComponent.isRole(self, org.agmas.pathsrole.init.ModRoles.JOSUKE)) {
                        ClientPlayNetworking.send(new JosukeSkillC2SPacket(new UUID(0, 0)));
                    }
                }
            }
        });
    }
}