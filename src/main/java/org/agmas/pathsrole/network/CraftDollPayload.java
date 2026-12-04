package org.agmas.pathsrole.network;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record CraftDollPayload(String playerName, float[] boneData,
                                String hatItemId, float[] hatTransform,
                                String handItemId, float[] handTransform) implements CustomPacketPayload {

    public static final Type<CraftDollPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("pathsrole", "craft_doll"));

    private static void writeFloatArray(RegistryFriendlyByteBuf buf, float[] arr) {
        if (arr == null) {
            buf.writeVarInt(0);
        } else {
            buf.writeVarInt(arr.length);
            for (float f : arr) buf.writeFloat(f);
        }
    }

    private static final int MAX_FLOATS = 30;
    private static final int MAX_NAME_LENGTH = 16;
    private static final int MAX_ID_LENGTH = 256;

    private static void writeBoundedUtf(RegistryFriendlyByteBuf buf, String value, int maxLength) {
        if (value == null) {
            buf.writeUtf("");
            return;
        }
        buf.writeUtf(value.length() > maxLength ? value.substring(0, maxLength) : value);
    }

    private static float[] readFloatArray(RegistryFriendlyByteBuf buf) {
        int len = buf.readVarInt();
        // 负数会直接触发 NegativeArraySizeException；超长会拖垮解码线程，一律按非法包处理。
        if (len < 0 || len > MAX_FLOATS) {
            throw new DecoderException("Invalid float array length: " + len);
        }
        float[] arr = new float[len];
        for (int i = 0; i < len; i++) arr[i] = buf.readFloat();
        return arr;
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, CraftDollPayload> CODEC = StreamCodec.of(
            (buf, packet) -> {
                writeBoundedUtf(buf, packet.playerName, MAX_NAME_LENGTH);
                writeFloatArray(buf, packet.boneData);
                writeBoundedUtf(buf, packet.hatItemId, MAX_ID_LENGTH);
                writeFloatArray(buf, packet.hatTransform);
                writeBoundedUtf(buf, packet.handItemId, MAX_ID_LENGTH);
                writeFloatArray(buf, packet.handTransform);
            },
            (buf) -> {
                String name = buf.readUtf(MAX_NAME_LENGTH);
                float[] boneData = readFloatArray(buf);
                String hatItemId = buf.readUtf(MAX_ID_LENGTH);
                float[] hatTransform = readFloatArray(buf);
                String handItemId = buf.readUtf(MAX_ID_LENGTH);
                float[] handTransform = readFloatArray(buf);
                return new CraftDollPayload(name, boneData,
                        hatItemId.isEmpty() ? null : hatItemId,
                        hatTransform,
                        handItemId.isEmpty() ? null : handItemId,
                        handTransform);
            }
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}