package org.agmas.pathsrole.network;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameUtils;
import org.agmas.noellesroles.init.ModEffects;
import java.util.HashMap;
import java.util.HashSet;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.noellesroles.game.roles.innocence.fool.ShrineSequence;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ReimuPlayerComponent;
import org.agmas.pathsrole.init.ModRoles;
import org.agmas.pathsrole.network.ReimuBarrierPacket;
import org.agmas.pathsrole.network.MimiRequestPacket;
import org.agmas.pathsrole.network.MimiResponsePacket;
import org.agmas.pathsrole.network.BanListRequestPayload;
import org.agmas.pathsrole.network.BanListResponsePayload;
import org.agmas.pathsrole.network.BanTogglePayload;
import org.agmas.pathsrole.messaging.MimiAccessManager;

public class ReimuPacketHandler {

    public static void register() {
        PayloadTypeRegistry.playC2S().register(ReimuBarrierPacket.ID, ReimuBarrierPacket.CODEC);
        PayloadTypeRegistry.playC2S().register(MimiRequestPacket.ID, MimiRequestPacket.CODEC);
        PayloadTypeRegistry.playS2C().register(MimiResponsePacket.ID, MimiResponsePacket.CODEC);
        PayloadTypeRegistry.playC2S().register(BanListRequestPayload.ID, BanListRequestPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BanListResponsePayload.ID, BanListResponsePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(BanTogglePayload.ID, BanTogglePayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ReimuBarrierPacket.ID, (payload, context) -> {
            if (context.server() == null || !context.server().isRunning()) return;
            context.server().execute(() -> {
            if (!context.server().isRunning()) return;
            ServerPlayer player = context.player();
            if (player == null || player.level().isClientSide()) {
                return;
            }
            SREGameWorldComponent gameWorld = (SREGameWorldComponent)SREGameWorldComponent.KEY.get(player.level());
            if (gameWorld == null || !gameWorld.isRunning() || !gameWorld.isRole((Player)player, ModRoles.REIMU)) {
                return;
            }
            // 死后/旁观灵梦不能开结界；技能被封或安全时间内也不行
            if (!GameUtils.isPlayerAliveAndSurvival(player)) {
                return;
            }
            if (player.hasEffect(ModEffects.SKILL_BANED) || player.hasEffect(ModEffects.SAFE_TIME)) {
                return;
            }
            ReimuPlayerComponent comp = PathsroleComponents.getReimuComponent((Player)player);
            if (comp == null) {
                return;
            }
            comp.activateBarrier(player, true);
        });
        });

        ServerPlayNetworking.registerGlobalReceiver(MimiRequestPacket.ID, (payload, context) -> {
            if (context.server() == null || !context.server().isRunning()) return;
            context.server().execute(() -> {
            if (!context.server().isRunning()) return;
            ServerPlayer player = context.player();
            if (player == null || player.level().isClientSide()) {
                return;
            }
            // 先鉴权、再读盘：原来每个非 OP 玩家发一次包就会触发主线程同步读一次配置文件
            boolean isOp = player.hasPermissions(2);
            if (!isOp) {
                ServerPlayNetworking.send(player, new MimiResponsePacket(false, false));
                return;
            }
            MimiAccessManager.load();
            boolean canOpen = MimiAccessManager.canPlayerOpen(player.getUUID());
            ServerPlayNetworking.send(player, new MimiResponsePacket(canOpen, MimiAccessManager.isLocked()));
        });
        });

        ServerPlayNetworking.registerGlobalReceiver(BanListRequestPayload.ID, (payload, context) -> {
            if (context.server() == null || !context.server().isRunning()) return;
            context.server().execute(() -> {
            if (!context.server().isRunning()) return;
            ServerPlayer player = context.player();
            if (player == null || player.level().isClientSide() || player.getServer() == null) {
                return;
            }
            // 玩家存活名单是灵梦的专属情报，必须校验角色与存活，否则任何玩家都能当雷达用
            SREGameWorldComponent gameWorld = (SREGameWorldComponent) SREGameWorldComponent.KEY.get(player.level());
            if (gameWorld == null || !gameWorld.isRunning()
                    || !gameWorld.isRole((Player) player, ModRoles.REIMU)
                    || !GameUtils.isPlayerAliveAndSurvival(player)) {
                return;
            }
            HashMap<UUID, String> playerNames = new HashMap<>();
            for (ServerPlayer sp : player.getServer().getPlayerList().getPlayers()) {
                if (sp.isAlive()) {
                    playerNames.put(sp.getUUID(), sp.getName().getString());
                }
            }
            HashSet<UUID> banned = new HashSet<>(ShrineSequence.getBannedPlayers());
            ServerPlayNetworking.send(player, new BanListResponsePayload(playerNames, banned));
        });
        });

        ServerPlayNetworking.registerGlobalReceiver(BanTogglePayload.ID, (payload, context) -> {
            if (context.server() == null || !context.server().isRunning()) return;
            context.server().execute(() -> {
            if (!context.server().isRunning()) return;
            ServerPlayer player = context.player();
            if (player == null || player.level().isClientSide()) {
                return;
            }
            SREGameWorldComponent gameWorld = (SREGameWorldComponent) SREGameWorldComponent.KEY.get( player.level());
            if (gameWorld == null || !gameWorld.isRunning() || !gameWorld.isRole((Player) player, ModRoles.REIMU)) {
                return;
            }
            // 只允许拉黑「在线玩家」：原来可以对任意 UUID 反复投喂，把静态 Set 撑爆
            java.util.UUID targetUuid = payload.playerUuid();
            if (targetUuid == null || player.getServer() == null) {
                return;
            }
            if (player.getServer().getPlayerList().getPlayer(targetUuid) == null) {
                return;
            }
            ShrineSequence.togglePlayerBan(targetUuid);
        });
        });
    }
}