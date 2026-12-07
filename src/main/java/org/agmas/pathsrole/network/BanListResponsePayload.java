package org.agmas.pathsrole.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.HashSet;
import java.util.UUID;

public record BanListResponsePayload(HashMap<UUID, String> playerNames, HashSet<UUID> bannedPlayers) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<BanListResponsePayload> ID =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pathsrole", "ban_list_response"));

    private static final int MAX_ENTRIES = 512;
    private static final int MAX_NAME_LENGTH = 64;

    public static final StreamCodec<RegistryFriendlyByteBuf, BanListResponsePayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                int nameSize = Math.min(payload.playerNames().size(), MAX_ENTRIES);
                buf.writeVarInt(nameSize);
                int writtenNames = 0;
                for (var entry : payload.playerNames().entrySet()) {
                    if (writtenNames++ >= nameSize) break;
                    buf.writeUUID(entry.getKey());
                    String name = entry.getValue() != null ? entry.getValue() : "";
                    buf.writeUtf(name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name);
                }
                int banSize = Math.min(payload.bannedPlayers().size(), MAX_ENTRIES);
                buf.writeVarInt(banSize);
                int writtenBans = 0;
                for (UUID uuid : payload.bannedPlayers()) {
                    if (writtenBans++ >= banSize) break;
                    buf.writeUUID(uuid);
                }
            },
            (buf) -> {
                int nameCount = buf.readVarInt();
                if (nameCount < 0 || nameCount > MAX_ENTRIES) {
                    throw new io.netty.handler.codec.DecoderException("Invalid playerNames count: " + nameCount);
                }
                HashMap<UUID, String> names = new HashMap<>(Math.min(nameCount, 64));
                for (int i = 0; i < nameCount; i++) {
                    names.put(buf.readUUID(), buf.readUtf(MAX_NAME_LENGTH));
                }
                int banCount = buf.readVarInt();
                if (banCount < 0 || banCount > MAX_ENTRIES) {
                    throw new io.netty.handler.codec.DecoderException("Invalid bannedPlayers count: " + banCount);
                }
                HashSet<UUID> banned = new HashSet<>(Math.min(banCount, 64));
                for (int i = 0; i < banCount; i++) {
                    banned.add(buf.readUUID());
                }
                return new BanListResponsePayload(names, banned);
            }
    );

    private static HashMap<UUID, String> cachedPlayerNames = new HashMap<>();
    private static HashSet<UUID> cachedBannedPlayers = new HashSet<>();
    private static boolean hasData = false;

    public static HashMap<UUID, String> getCachedPlayerNames() {
        return cachedPlayerNames;
    }

    public static HashSet<UUID> getCachedBannedPlayers() {
        return cachedBannedPlayers;
    }

    public static boolean hasData() {
        return hasData;
    }

    public static void updateCache(HashMap<UUID, String> names, HashSet<UUID> banned) {
        cachedPlayerNames = names;
        cachedBannedPlayers = banned;
        hasData = true;
    }

    /** 请求前清缓存，避免读到上一次打开界面留下的旧表 / 空表 */
    public static void clearCache() {
        cachedPlayerNames = new HashMap<>();
        cachedBannedPlayers = new HashSet<>();
        hasData = false;
    }

    @Override
    public @NotNull CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}