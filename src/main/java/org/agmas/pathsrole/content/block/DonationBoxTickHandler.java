package org.agmas.pathsrole.content.block;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import java.util.Iterator;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.server.MinecraftServer;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ReimuPlayerComponent;
import org.agmas.pathsrole.init.ModBlocks;
import org.agmas.pathsrole.init.ModRoles;

public class DonationBoxTickHandler {
    private static final int COIN_INTERVAL = 20;
    private static final int COINS_PER_INTERVAL = 1;
    private static final int DESTROY_TICKS = 100;
    private static final double BREAK_DISTANCE = 2.0;

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(DonationBoxTickHandler::tick);
    }

    private static void tick(MinecraftServer server) {
        if (DonationBoxDataManager.getAllBoxes().isEmpty()) {
            return;
        }
        Iterator<Map.Entry<BlockPos, DonationBoxDataManager.BoxInfo>> iter = DonationBoxDataManager.getAllBoxes().entrySet().iterator();
        while (iter.hasNext()) {
            Map.Entry<BlockPos, DonationBoxDataManager.BoxInfo> entry = iter.next();
            BlockPos pos = entry.getKey();
            DonationBoxDataManager.BoxInfo info = entry.getValue();
            ServerLevel serverLevel = server.getLevel(info.dimension);
            if (serverLevel == null) {
                continue;
            }
            SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(serverLevel);
            if (gameWorld == null || !gameWorld.isRunning()) {
                continue;
            }
            // 区块没加载就直接跳过，绝不为了产金币把区块强加载起来
            if (!serverLevel.isLoaded(pos)) {
                continue;
            }
            BlockState state = serverLevel.getBlockState(pos);
            if (!state.is(ModBlocks.DONATION_BOX)) {
                iter.remove();
                continue;
            }
            tickCoinGeneration(serverLevel, info, gameWorld);
            tickDestruction(serverLevel, pos, info, iter);
        }
    }

    private static void tickCoinGeneration(ServerLevel level, DonationBoxDataManager.BoxInfo info, SREGameWorldComponent gameWorld) {
        if (info.ownerUuid == null) {
            return;
        }
        ++info.tickCounter;
        if (info.tickCounter >= 20) {
            info.tickCounter = 0;
            Player owner = level.getPlayerByUUID(info.ownerUuid);
            if (owner == null) {
                // Offline owners are normal; do not spam WARN once per second.
                PathsRoleMod.LOGGER.debug("[赛钱箱] 无法找到玩家 UUID: {}", info.ownerUuid);
                return;
            }
            if (!gameWorld.isRole(owner, ModRoles.REIMU)) {
                PathsRoleMod.LOGGER.debug("[赛钱箱] 玩家 {} 不是灵梦角色", owner.getName().getString());
                return;
            }
            // 死掉的灵梦不该继续印钞（原来只校验角色，尸体也在每秒产金币）
            if (!PlayerParticipation.isActive(owner)) {
                return;
            }
            SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(owner);
            if (shop == null) {
                PathsRoleMod.LOGGER.debug("[赛钱箱] 玩家 {} 的商店组件为空！", owner.getName().getString());
                return;
            }
            shop.award(1, LedgerCategory.MODIFIER_EFFECT);
        }
    }

    private static boolean tickDestruction(ServerLevel level, BlockPos pos, DonationBoxDataManager.BoxInfo info, Iterator<Map.Entry<BlockPos, DonationBoxDataManager.BoxInfo>> iter) {
        AABB checkArea = new AABB(pos).inflate(2.0);
        net.minecraft.world.phys.Vec3 boxCenter = new net.minecraft.world.phys.Vec3(
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        Player currentDestroyer = null;
        for (Player player : level.players()) {
            if (player.isSpectator() || !player.isAlive() || !player.getBoundingBox().intersects(checkArea)) continue;
            if (!player.isCrouching()) continue;
            if (!isPlayerLookingAt(player, pos)) continue;
            // 必须真的能看见箱子：隔着墙/地板不能拆
            BlockHitResult sight = level.clip(new net.minecraft.world.level.ClipContext(
                    player.getEyePosition(), boxCenter,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, player));
            if (sight.getType() != net.minecraft.world.phys.HitResult.Type.MISS
                    && !sight.getBlockPos().equals(pos)) {
                continue;
            }
            // 灵梦本人 / 被标记的玩家不再「占位阻断」别人拆箱，只在开始时提示一次
            if (player instanceof ServerPlayer sp) {
                if (info.ownerUuid != null && info.ownerUuid.equals(sp.getUUID())) {
                    if (info.destructionProgress == 0) {
                        sp.displayClientMessage(
                                Component.translatable("message.reimu.cannot_destroy_own_box")
                                        .withStyle(ChatFormatting.RED), true);
                    }
                    continue;
                }
                if (DonationBoxDataManager.isMarked(sp.getUUID())) {
                    if (info.destructionProgress == 0) {
                        sp.displayClientMessage(
                                Component.translatable("message.reimu.marked_cannot_destroy")
                                        .withStyle(ChatFormatting.RED), true);
                    }
                    continue;
                }
            }
            currentDestroyer = player;
            break;
        }
        if (currentDestroyer != null) {
            if (info.lastDestroyer == null || !info.lastDestroyer.equals(currentDestroyer.getUUID())) {
                info.destructionProgress = 0;
                info.lastDestroyer = currentDestroyer.getUUID();
            }
            ++info.destructionProgress;
            if (currentDestroyer instanceof ServerPlayer) {
                ServerPlayer sp = (ServerPlayer)currentDestroyer;
                int secondsLeft = Math.max(1, (100 - info.destructionProgress) / 20 + 1);
                if (info.destructionProgress % 20 == 0) {
                    sp.displayClientMessage(Component.translatable("message.reimu.destroying_box", new Object[]{secondsLeft}).withStyle(ChatFormatting.YELLOW), true);
                }
            }
            if (info.destructionProgress >= 100) {
                destroyBox(level, pos, info, iter);
                return true;
            }
        } else {
            info.destructionProgress = 0;
        }
        return false;
    }

    private static boolean isPlayerLookingAt(Player player, BlockPos pos) {
        Vec3 eyePos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle();
        Vec3 boxCenter = new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        Vec3 toBox = boxCenter.subtract(eyePos);
        double distance = toBox.length();
        if (distance > 5.0) {
            return false;
        }
        toBox = toBox.normalize();
        double dot = lookVec.dot(toBox);
        return dot > 0.9;
    }

    private static void destroyBox(ServerLevel level, BlockPos pos, DonationBoxDataManager.BoxInfo info, Iterator<Map.Entry<BlockPos, DonationBoxDataManager.BoxInfo>> iter) {
        if (info.ownerUuid != null) {
            ReimuPlayerComponent comp;
            Player owner = level.getPlayerByUUID(info.ownerUuid);
            if (owner != null && (comp = PathsroleComponents.getReimuComponent(owner)) != null) {
                comp.decrementDonationBoxCount();
                if (info.lastDestroyer != null) {
                    comp.shieldBreakerUUID = info.lastDestroyer;
                    comp.sync();
                }
            }
            level.playSound(null, pos, SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 1.0f, 1.0f);
        }
        iter.remove();
        level.destroyBlock(pos, false);
    }
}