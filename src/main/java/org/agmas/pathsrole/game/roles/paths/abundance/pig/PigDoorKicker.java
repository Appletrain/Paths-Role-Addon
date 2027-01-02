package org.agmas.pathsrole.game.roles.paths.abundance.pig;

import io.wifi.starrailexpress.content.block.SmallDoorBlock;
import io.wifi.starrailexpress.content.block_entity.SmallDoorBlockEntity;
import io.wifi.starrailexpress.index.TMMSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoUpstream;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 丰饶猪冲撞的破门逻辑：复刻上游宇将军（Jade General）的强行破门行为，
 * 保证连上锁门、卡死门、警报陷阱/加固门、爆破/冷却中的门、向上驾驶舱门、双开门、检票闸机以及被锁实体锁住的门，
 * 都能被强行撞开，并同步清理锁与卡死/冷却状态。
 *
 * <p>严格遵守 L4 边界与反射门禁：不访问包级私有类，不调用 {@code setAccessible}/{@code trySetAccessible}，
 * 仅通过 {@link DangoUpstream} 调用运行时公开方法并在缺失时安全降级，绝不让异常冒泡。</p>
 *
 * <p>上游的 {@code blast()} 会把门标记为「永久撬开」（与撬棍一致，之后无法再关闭）。
 * 丰饶猪撞门只需要把门强行打开：这里在每次 {@code blast()} 之后立刻清掉本次写下的永久标记并同步客户端，
 * 门保持打开状态但恢复普通交互关闭与自动关门。</p>
 */
final class PigDoorKicker {
    private static final String UP_SMALL_DOOR_CLASS = "io.wifi.starrailexpress.content.block.UpSmallDoorBlock";
    private static final String TICKET_GATE_BLOCK_CLASS = "io.wifi.starrailexpress.content.block.TicketGateBlock";
    private static final String ALARM_TRAP_CLASS = "org.agmas.noellesroles.content.item.AlarmTrapItem";
    private static final String REINFORCEMENT_CLASS = "org.agmas.noellesroles.content.item.ReinforcementItem";
    private static final String LOCK_MANAGER_CLASS = "org.agmas.noellesroles.content.entity.LockEntityManager";
    private static final String UPSTREAM_SRE_CLASS = "io.wifi.starrailexpress.SRE";
    private static final String UPSTREAM_REPLAY_FIELD = "REPLAY_MANAGER";
    private static final int DEFAULT_UP_DOOR_EXPAND_MAX = 32;

    private PigDoorKicker() {
    }

    static void kickOpenNearbyDoors(ServerPlayer sp) {
        if (sp == null || !(sp.level() instanceof ServerLevel level)) return;
        try {
            BlockPos base = sp.blockPosition();
            BlockPos.MutableBlockPos scanPos = new BlockPos.MutableBlockPos();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = 0; dy <= 2; dy++) {
                        scanPos.set(base.getX() + dx, base.getY() + dy, base.getZ() + dz);
                        openBlock(sp, level, scanPos);
                    }
                }
            }
            float yawRad = (float) Math.toRadians(sp.getYRot());
            double dirX = -Math.sin(yawRad);
            double dirZ = Math.cos(yawRad);
            for (double dist = 1.5D; dist <= 2.5D; dist += 0.5D) {
                int fx = Mth.floor(sp.getX() + dirX * dist);
                int fz = Mth.floor(sp.getZ() + dirZ * dist);
                for (int dy = 0; dy <= 2; dy++) {
                    scanPos.set(fx, base.getY() + dy, fz);
                    openBlock(sp, level, scanPos);
                }
            }
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] pig door kick failed player={}", sp.getUUID(), t);
        }
    }

    private static void openBlock(ServerPlayer sp, ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        Block block = state.getBlock();
        if (block instanceof SmallDoorBlock doorBlock) {
            breakOpenSmallDoor(sp, level, doorBlock, state, pos);
        } else if (block instanceof DoorBlock doorBlock) {
            breakOpenVanillaDoor(sp, level, doorBlock, state, pos);
        }
    }

    private static boolean needsForceBreakOpen(BlockState lowerState, SmallDoorBlockEntity doorEntity) {
        boolean stateOpen = lowerState.getOptionalValue(BlockStateProperties.OPEN).orElse(false);
        Object entityOpenObj = DangoUpstream.invokeUpstream(doorEntity, "isOpen");
        boolean entityOpen = entityOpenObj instanceof Boolean b ? b : stateOpen;
        return !(entityOpen && stateOpen);
    }

    private static BlockPos lowerHalfPos(BlockState state, BlockPos pos) {
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            return pos.below();
        }
        return pos.immutable();
    }

    private static void breakOpenSmallDoor(ServerPlayer sp, ServerLevel level, SmallDoorBlock doorBlock,
            BlockState state, BlockPos pos) {
        BlockPos lowerPos = lowerHalfPos(state, pos);
        BlockState lowerState = level.getBlockState(lowerPos);
        if (!(lowerState.getBlock() instanceof SmallDoorBlock lowerDoor)) return;
        if (!(level.getBlockEntity(lowerPos) instanceof SmallDoorBlockEntity doorEntity)) return;
        if (!needsForceBreakOpen(lowerState, doorEntity)) return;

        List<SmallDoorBlockEntity> linkedDoors = collectLinkedSmallDoors(level, lowerDoor, lowerState, lowerPos, doorEntity);
        for (int i = 0; i < linkedDoors.size(); i++) {
            SmallDoorBlockEntity member = linkedDoors.get(i);
            DangoUpstream.invokeUpstreamStaticByClass(ALARM_TRAP_CLASS, "triggerAlarmTrap", member, level);
            DangoUpstream.invokeUpstreamStaticByClass(REINFORCEMENT_CLASS, "consumeReinforcement", member);
            clearDoorLocks(level, member);
            DangoUpstream.invokeUpstream(member, "setJammed", 0);
            DangoUpstream.invokeUpstream(member, "setCooldown", 0);
            if (i == 0) {
                member.blast();
            } else {
                DangoUpstream.invokeUpstream(member, "blast", true);
                if (!member.isBlasted()) {
                    member.blast();
                }
            }
            // 撞门只保留「打开」效果：清掉 blast() 写下的永久撬开标记，门之后仍可正常关闭
            clearPermanentBlasted(member);
        }
        if (TMMSounds.ITEM_CROWBAR_PRY != null) {
            level.playSound(null, lowerPos, TMMSounds.ITEM_CROWBAR_PRY, SoundSource.BLOCKS, 2.5f, 1f);
        }
        recordDoorPry(sp, lowerPos);
    }

    private static List<SmallDoorBlockEntity> collectLinkedSmallDoors(ServerLevel level, SmallDoorBlock lowerDoor,
            BlockState lowerState, BlockPos lowerPos, SmallDoorBlockEntity primaryEntity) {
        List<SmallDoorBlockEntity> doors = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        doors.add(primaryEntity);
        seen.add(lowerPos.immutable());
        if (!lowerState.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return doors;

        Direction facing = lowerState.getValue(BlockStateProperties.HORIZONTAL_FACING);
        if (isInstanceOfClass(lowerDoor.getClass(), UP_SMALL_DOOR_CLASS)) {
            int expandMax = readUpDoorExpandMax();
            collectUpDoorLine(level, lowerDoor, lowerPos, facing.getCounterClockWise(), facing.getAxis(), expandMax, doors, seen);
            collectUpDoorLine(level, lowerDoor, lowerPos, facing.getClockWise(), facing.getAxis(), expandMax, doors, seen);
        } else {
            BlockPos neighborPos = lowerPos.relative(facing.getCounterClockWise());
            BlockState neighborState = level.getBlockState(neighborPos);
            if (neighborState.is(lowerDoor)
                    && neighborState.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    && neighborState.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
                    && neighborState.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                    && neighborState.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite() == facing
                    && level.getBlockEntity(neighborPos) instanceof SmallDoorBlockEntity neighborEntity
                    && seen.add(neighborPos.immutable())) {
                doors.add(neighborEntity);
            }
        }
        return doors;
    }

    private static void collectUpDoorLine(ServerLevel level, SmallDoorBlock lowerDoor, BlockPos startPos,
            Direction stepDir, Direction.Axis requiredAxis, int expandMax,
            List<SmallDoorBlockEntity> doors, Set<BlockPos> seen) {
        BlockPos currentPos = startPos.relative(stepDir);
        for (int count = 0; count <= expandMax; count++) {
            BlockState neighborState = level.getBlockState(currentPos);
            if (!neighborState.is(lowerDoor)
                    || !neighborState.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    || neighborState.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.LOWER
                    || !neighborState.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                    || neighborState.getValue(BlockStateProperties.HORIZONTAL_FACING).getAxis() != requiredAxis) {
                break;
            }
            if (level.getBlockEntity(currentPos) instanceof SmallDoorBlockEntity neighborEntity
                    && seen.add(currentPos.immutable())) {
                doors.add(neighborEntity);
            }
            currentPos = currentPos.relative(stepDir);
        }
    }

    private static int readUpDoorExpandMax() {
        Object val = DangoUpstream.readStaticField(UP_SMALL_DOOR_CLASS, "EXPAND_MAX");
        return val instanceof Integer i && i > 0 ? i : DEFAULT_UP_DOOR_EXPAND_MAX;
    }

    private static void clearDoorLocks(ServerLevel level, SmallDoorBlockEntity door) {
        Object locks = DangoUpstream.invokeUpstreamStaticByClass(LOCK_MANAGER_CLASS, "getInstance");
        if (locks != null) {
            BlockPos upperPos = door.getBlockPos().above();
            for (int guard = 0; guard < 16; guard++) {
                Object lockPosObj = DangoUpstream.invokeUpstream(locks, "getNearByLockPos", upperPos, level);
                if (!(lockPosObj instanceof BlockPos lockPos)) {
                    break;
                }
                DangoUpstream.invokeUpstream(locks, "removeLockEntity", lockPos);
            }
        }
        DangoUpstream.invokeUpstreamStaticByClass(LOCK_MANAGER_CLASS, "lockNearByDoors", door, level, false);
        String keyName = door.getKeyName();
        if (keyName != null && keyName.contains("locked:")) {
            DangoUpstream.invokeUpstream(door, "setKeyName", keyName.replace("locked:", ""));
            DangoUpstream.invokeUpstream(door, "sync");
        }
    }

    private static void breakOpenVanillaDoor(ServerPlayer sp, ServerLevel level, DoorBlock doorBlock,
            BlockState state, BlockPos pos) {
        BlockPos lowerPos = state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? pos.immutable() : pos.below();
        BlockState lowerState = level.getBlockState(lowerPos);
        if (!(lowerState.getBlock() instanceof DoorBlock lowerDoor)) return;
        if (lowerState.getValue(DoorBlock.OPEN)) return;

        List<BlockPos> targets = new ArrayList<>(2);
        targets.add(lowerPos);
        Direction facing = lowerState.getValue(DoorBlock.FACING);
        DoorHingeSide hinge = lowerState.getValue(DoorBlock.HINGE);
        for (Direction side : new Direction[]{ facing.getClockWise(), facing.getCounterClockWise() }) {
            BlockPos neighborPos = lowerPos.relative(side);
            BlockState neighborState = level.getBlockState(neighborPos);
            if (neighborState.is(lowerDoor)
                    && neighborState.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                    && neighborState.getValue(DoorBlock.FACING) == facing
                    && neighborState.getValue(DoorBlock.HINGE) != hinge
                    && !neighborState.getValue(DoorBlock.OPEN)) {
                targets.add(neighborPos.immutable());
            }
        }
        for (BlockPos targetPos : targets) {
            BlockState targetState = level.getBlockState(targetPos);
            if (!(targetState.getBlock() instanceof DoorBlock targetDoor) || targetState.getValue(DoorBlock.OPEN)) {
                continue;
            }
            if (isInstanceOfClass(targetDoor.getClass(), TICKET_GATE_BLOCK_CLASS)) {
                level.setBlock(targetPos, targetState.setValue(DoorBlock.OPEN, true),
                        Block.UPDATE_ALL | Block.UPDATE_KNOWN_SHAPE);
                BlockState upperState = level.getBlockState(targetPos.above());
                if (upperState.is(targetDoor)) {
                    level.setBlock(targetPos.above(), upperState.setValue(DoorBlock.OPEN, true),
                            Block.UPDATE_ALL | Block.UPDATE_KNOWN_SHAPE);
                }
                BlockEntity be = level.getBlockEntity(targetPos);
                if (be != null) {
                    DangoUpstream.invokeUpstream(be, "blast");
                    clearPermanentBlasted(be);
                }
            } else {
                targetDoor.setOpen(sp, level, targetState, targetPos, true);
                BlockState upperState = level.getBlockState(targetPos.above());
                if (upperState.is(targetDoor) && !upperState.getValue(DoorBlock.OPEN)) {
                    level.setBlock(targetPos.above(), upperState.setValue(DoorBlock.OPEN, true),
                            Block.UPDATE_ALL | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
        if (TMMSounds.ITEM_CROWBAR_PRY != null) {
            level.playSound(null, lowerPos, TMMSounds.ITEM_CROWBAR_PRY, SoundSource.BLOCKS, 2.5f, 1f);
        }
        recordDoorPry(sp, lowerPos);
    }

    private static void recordDoorPry(ServerPlayer sp, BlockPos lowerPos) {
        if (sp == null || lowerPos == null) return;
        Object replay = DangoUpstream.readStaticField(UPSTREAM_SRE_CLASS, UPSTREAM_REPLAY_FIELD);
        if (replay == null) return;
        DangoUpstream.invokeUpstream(replay, "recordDoorPry", sp.getUUID(), lowerPos);
    }

    /**
     * 清掉本次撞门 {@code blast()} 写下的「永久撬开」标记并同步客户端，只保留门已打开的状态，
     * 使门恢复普通交互关闭与自动关门。SmallDoor 系列走 {@code setBlasted(false)}，
     * 检票闸机（没有 setBlasted）走上游公开的 {@code resetForNewRound} 清掉 blasted/openTicks。
     */
    private static void clearPermanentBlasted(BlockEntity be) {
        if (be == null) return;
        if (be instanceof SmallDoorBlockEntity door) {
            if (!door.isBlasted()) return;
            DangoUpstream.invokeUpstream(door, "setBlasted", false);
            DangoUpstream.invokeUpstream(door, "sync");
            return;
        }
        Object blasted = DangoUpstream.invokeUpstream(be, "isBlasted");
        if (!(blasted instanceof Boolean b) || !b) return;
        DangoUpstream.invokeUpstream(be, "resetForNewRound");
        DangoUpstream.invokeUpstream(be, "sync");
    }

    private static boolean isInstanceOfClass(Class<?> cls, String className) {
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            if (className.equals(c.getName())) return true;
        }
        return false;
    }
}
