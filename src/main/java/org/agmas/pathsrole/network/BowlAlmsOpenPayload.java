package org.agmas.pathsrole.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.agmas.pathsrole.PathsRoleMod;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/** S2C：通知其他玩家打开“对碗施舍”界面。 */
public record BowlAlmsOpenPayload(UUID shionUuid, String shionName, BlockPos bowlPos) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<BowlAlmsOpenPayload> ID =
            new CustomPacketPayload.Type<>(PathsRoleMod.id("bowl_alms_open"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BowlAlmsOpenPayload> CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeUUID(packet.shionUuid);
                buf.writeUtf(packet.shionName);
                buf.writeBlockPos(packet.bowlPos);
            },
            (buf) -> new BowlAlmsOpenPayload(buf.readUUID(), buf.readUtf(), buf.readBlockPos())
    );

    @Override
    public @NotNull CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
