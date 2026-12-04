package org.agmas.pathsrole.voice;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.agmas.noellesroles.game.roles.innocence.fool.ShrineSequence;
import org.agmas.noellesroles.init.ModEffects;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class ShrineVoiceChatPlugin implements VoicechatPlugin {

    /**
     * 麦克风事件运行在 VoiceChat 的 UDP 音频线程上，而 ShrineSequence 的保护名单是主线程维护的普通
     * HashSet，LivingEntity 的药水表也不是线程安全的。这里每 tick 在主线程生成不可变快照，
     * 音频线程只读快照，避免跨线程读 HashMap。
     */
    private static volatile Set<UUID> shrineSnapshot = Set.of();
    private static volatile Set<UUID> silencedSnapshot = Set.of();

    @Override
    public String getPluginId() {
        return "pathsrole_shrine_voice";
    }

    @Override
    public void initialize(VoicechatApi api) {
        VoicechatPlugin.super.initialize(api);
        ServerTickEvents.END_SERVER_TICK.register(ShrineVoiceChatPlugin::refreshSnapshots);
    }

    private static void refreshSnapshots(MinecraftServer server) {
        if (server == null || !server.isRunning()) {
            shrineSnapshot = Set.of();
            silencedSnapshot = Set.of();
            return;
        }
        PlayerList playerList = server.getPlayerList();
        if (playerList == null) {
            return;
        }
        Set<UUID> shrine = new HashSet<>();
        Set<UUID> silenced = new HashSet<>();
        for (ServerPlayer sp : playerList.getPlayers()) {
            if (sp == null) continue;
            UUID uuid = sp.getUUID();
            if (ShrineSequence.isShrineProtected(uuid)) {
                shrine.add(uuid);
            }
            if (sp.hasEffect(ModEffects.VOICE_SILENCE)) {
                silenced.add(uuid);
            }
        }
        shrineSnapshot = Set.copyOf(shrine);
        silencedSnapshot = Set.copyOf(silenced);
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(MicrophonePacketEvent.class, this::onMicrophone);
    }

    private void onMicrophone(MicrophonePacketEvent event) {
        // 别的插件（会议禁言/鹈鹕吞噬/规则静音）已经取消的语音，这里绝不能再手动转发出去
        if (event.isCancelled()) {
            return;
        }

        VoicechatServerApi api = event.getVoicechat();
        if (api == null) {
            return;
        }

        var connection = event.getSenderConnection();
        if (connection == null || !connection.isInstalled() || !connection.isConnected()) {
            return;
        }

        var vcPlayer = connection.getPlayer();
        if (vcPlayer == null) {
            return;
        }

        var player = vcPlayer.getPlayer();
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }

        ServerLevel level = serverPlayer.serverLevel();
        if (level == null || level.isClientSide()) {
            return;
        }

        MinecraftServer server = level.getServer();
        if (server == null) {
            return;
        }

        UUID senderUuid = serverPlayer.getUUID();
        if (!shrineSnapshot.contains(senderUuid)) {
            return;
        }
        if (silencedSnapshot.contains(senderUuid)) {
            return;
        }

        if (!event.cancel()) {
            return;
        }

        PlayerList playerList = server.getPlayerList();
        if (playerList == null) {
            return;
        }

        Set<UUID> receivers = shrineSnapshot;
        for (ServerPlayer receiver : playerList.getPlayers()) {
            if (receiver == null) {
                continue;
            }
            UUID receiverUuid = receiver.getUUID();
            if (receiverUuid.equals(senderUuid)) {
                continue;
            }
            if (!receivers.contains(receiverUuid)) {
                continue;
            }

            VoicechatConnection con = api.getConnectionOf(receiverUuid);
            if (con == null || !con.isInstalled() || !con.isConnected()) {
                continue;
            }
            // 对方自己关了语音（deafen）就别硬塞
            if (con.isDisabled()) {
                continue;
            }
            api.sendLocationalSoundPacketTo(con, event.getPacket()
                    .locationalSoundPacketBuilder()
                    .position(api.createPosition(
                            receiver.getX(), receiver.getY(), receiver.getZ()))
                    .distance((float) api.getVoiceChatDistance())
                    .build());
        }
    }
}
