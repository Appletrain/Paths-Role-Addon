package org.agmas.pathsrole.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import org.agmas.pathsrole.network.KiraC2SPacket;

import java.util.UUID;

/**
 * 吉良引爆按钮的客户端动作。
 * 单独放在 client 包里，公共类只通过 Runnable 回调调用，避免专用服字节码里出现客户端类引用。
 */
@Environment(EnvType.CLIENT)
public final class KiraClientActions {

    private KiraClientActions() {
    }

    public static void requestDetonateAll() {
        ClientPlayNetworking.send(new KiraC2SPacket(new UUID(0, 0), KiraC2SPacket.ACTION_DETONATE));
    }
}
