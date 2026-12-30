package org.agmas.pathsrole.game.roles.paths.abundance.pig;

import io.wifi.starrailexpress.content.block_entity.SmallDoorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.agmas.pathsrole.PathsRoleMod;

import java.lang.reflect.Method;

/**
 * 丰饶猪冲撞的破门逻辑：直接复用上游宇将军（Jade General）的撞门实现，
 * 保证连上锁门、卡死门、爆破/冷却中的门、驾驶舱门、双开门、检票闸机以及被锁实体锁住的门，
 * 都能像宇将军冲撞一样被强行撞开，并同步清理锁与卡死/冷却状态。
 *
 * <p>上游类 {@code JadeGeneralDoorKicker} 是包级私有类，编译期 role-api 也未导出 noellesroles，
 * 因此这里按类名反射调用；解析/调用失败时退回本地安全兜底（只开未上锁的普通门），绝不让异常冒泡。</p>
 */
final class PigDoorKicker {
    private static final String UPSTREAM_CLASS =
            "org.agmas.noellesroles.game.roles.innocence.jade_general.JadeGeneralDoorKicker";
    private static final String UPSTREAM_METHOD = "kickOpenNearbyDoors";

    private static volatile Method upstreamKickMethod;
    private static volatile boolean resolved = false;
    private static volatile boolean resolveFailedWarned = false;
    private static volatile boolean invokeFailedWarned = false;

    private PigDoorKicker() {
    }

    static void kickOpenNearbyDoors(ServerPlayer sp) {
        if (sp == null || sp.level() == null || sp.level().isClientSide()) return;
        if (tryUpstreamKick(sp)) return;
        fallbackOpenNearbyDoors(sp);
    }

    private static boolean tryUpstreamKick(ServerPlayer sp) {
        Method method = resolveUpstreamMethod();
        if (method == null) return false;
        try {
            method.invoke(null, sp);
            invokeFailedWarned = false;
            return true;
        } catch (Throwable t) {
            if (!invokeFailedWarned) {
                invokeFailedWarned = true;
                PathsRoleMod.LOGGER.warn("[pathsrole] Upstream pig door kicker failed, using local fallback", t);
            }
            return false;
        }
    }

    private static Method resolveUpstreamMethod() {
        if (resolved) return upstreamKickMethod;
        synchronized (PigDoorKicker.class) {
            if (resolved) return upstreamKickMethod;
            try {
                Class<?> cls = Class.forName(UPSTREAM_CLASS);
                Method method = cls.getDeclaredMethod(UPSTREAM_METHOD, ServerPlayer.class);
                method.setAccessible(true);
                upstreamKickMethod = method;
            } catch (Throwable t) {
                upstreamKickMethod = null;
                if (!resolveFailedWarned) {
                    resolveFailedWarned = true;
                    PathsRoleMod.LOGGER.warn("[pathsrole] Upstream JadeGeneralDoorKicker unavailable, using local fallback: {}",
                            t.toString());
                }
            }
            resolved = true;
            return upstreamKickMethod;
        }
    }

    /** 兜底：反射不可用时只撞开周围未上锁/未卡死/未爆破/无冷却的普通门（与旧实现一致）。 */
    private static void fallbackOpenNearbyDoors(ServerPlayer sp) {
        if (!(sp.level() instanceof ServerLevel level)) return;
        BlockPos base = sp.blockPosition();
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                for (int dy = 0; dy <= 2; dy++)
                    openBlockFallback(level, base.offset(dx, dy, dz));
    }

    private static void openBlockFallback(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return;
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(BlockStateProperties.OPEN) || state.getValue(BlockStateProperties.OPEN)) return;

        BlockPos doorPos = pos;
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof SmallDoorBlockEntity)
                && state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            doorPos = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
                    ? pos.above()
                    : pos.below();
            be = level.getBlockEntity(doorPos);
        }
        if (be instanceof SmallDoorBlockEntity door) {
            String keyName = door.getKeyName();
            if (door.isBlasted() || door.isJammed() || door.isInCooldown()
                    || (keyName != null && !keyName.isEmpty())) {
                return;
            }
        }

        level.setBlockAndUpdate(pos, state.setValue(BlockStateProperties.OPEN, true));
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            BlockPos otherHalf = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
                    ? pos.above()
                    : pos.below();
            BlockState otherState = level.getBlockState(otherHalf);
            if (otherState.hasProperty(BlockStateProperties.OPEN) && !otherState.getValue(BlockStateProperties.OPEN)) {
                level.setBlockAndUpdate(otherHalf, otherState.setValue(BlockStateProperties.OPEN, true));
            }
        }
    }
}
