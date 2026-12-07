package org.agmas.pathsrole.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public record PlayerVisibilityStatePayload(Set<UUID> hiddenPlayerUuids) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<PlayerVisibilityStatePayload> ID =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pathsrole", "player_visibility_state"));

    private static final int MAX_HIDDEN_PLAYERS = 512;

    public static final StreamCodec<RegistryFriendlyByteBuf, PlayerVisibilityStatePayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                int size = Math.min(payload.hiddenPlayerUuids().size(), MAX_HIDDEN_PLAYERS);
                buf.writeVarInt(size);
                int written = 0;
                for (UUID uuid : payload.hiddenPlayerUuids()) {
                    if (written++ >= size) break;
                    buf.writeUUID(uuid);
                }
            },
            (buf) -> {
                int count = buf.readVarInt();
                if (count < 0 || count > MAX_HIDDEN_PLAYERS) {
                    throw new io.netty.handler.codec.DecoderException("Invalid hiddenPlayerUuids count: " + count);
                }
                Set<UUID> uuids = new HashSet<>(Math.min(count, 64));
                for (int i = 0; i < count; i++) {
                    uuids.add(buf.readUUID());
                }
                return new PlayerVisibilityStatePayload(uuids);
            }
    );

    @Override
    public @NotNull CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}