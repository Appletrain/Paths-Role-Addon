package org.agmas.pathsrole.network;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.game.roles.paths.nihility.shion.ShionEvents;
import org.jetbrains.annotations.NotNull;

/** C2S：玩家对紫苑的碗提交施舍金额。 */
public record BowlAlmsDonatePayload(BlockPos bowlPos, int amount) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<BowlAlmsDonatePayload> TYPE =
            new CustomPacketPayload.Type<>(PathsRoleMod.id("bowl_alms_donate"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BowlAlmsDonatePayload> CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeBlockPos(packet.bowlPos);
                buf.writeInt(packet.amount);
            },
            (buf) -> new BowlAlmsDonatePayload(buf.readBlockPos(), buf.readInt())
    );

    @Override
    public @NotNull CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BowlAlmsDonatePayload payload, ServerPlayNetworking.Context context) {
        ServerPlayer donor = context.player();
        if (donor == null) return;
        if (context.server() == null || !context.server().isRunning()) return;

        context.server().execute(() -> {
            if (!PlayerParticipation.isActive(donor)) return;
            ShionEvents.handleBowlDonation(donor, payload.bowlPos(), payload.amount());
        });
    }
}
