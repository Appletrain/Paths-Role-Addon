package org.agmas.pathsrole.content.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.agmas.pathsrole.content.entity.FlowerDollConfig;
import org.agmas.pathsrole.content.entity.FlowerDollExplosionManager;
import org.agmas.pathsrole.content.entity.FlowerDollSavedData;
import org.agmas.pathsrole.init.ModBlockEntities;
import org.jetbrains.annotations.Nullable;

public class FlowerDollBlockEntity extends BlockEntity {

    /** 爆炸关闭时触发最终彩蛋并重置循环所需的点击次数 */
    public static final int EASTER_CLICK_COUNT = 42;
    /** 达到最大膨胀倍率所需的点击次数（第 42 次触发彩蛋并恢复原样） */
    public static final int MAX_PUFF_CLICKS = EASTER_CLICK_COUNT - 1;
    /** 爆炸关闭时玩偶膨胀的最大倍率（从 1.0x 线性增长至 4.0x） */
    public static final float MAX_PUFF_SCALE = 4.0f;

    private static final int MAX_CLICKS = 40;
    private static final int COUNTDOWN_TICKS = 200;
    private static final double SQUASH_DECAY = 3.0;
    private static final double SQUASH_EPSILON = 0.01;
    private static final double MAX_SQUASH = 1000.0;

    private int clickCount;
    public double squash;
    private boolean countingDown;
    private int countdownTicks;
    private int lastBroadcastSecond = -1;

    public FlowerDollBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.FLOWER_DOLL, pos, state);
    }

    public record ClickStep(int triggeredClick, int nextClickCount, boolean startCountdown, boolean resetAfterEaster) {
    }

    public static ClickStep computeClickStep(int currentClicks, boolean explosionsEnabled) {
        int triggeredClick = Math.max(0, currentClicks) + 1;
        if (explosionsEnabled) {
            boolean startCountdown = triggeredClick >= MAX_CLICKS;
            return new ClickStep(triggeredClick, triggeredClick, startCountdown, false);
        }
        if (triggeredClick >= EASTER_CLICK_COUNT) {
            // 爆炸关闭时：第 42 次触发最终彩蛋后立即归零，回归原样以便重新触发
            return new ClickStep(triggeredClick, 0, false, true);
        }
        return new ClickStep(triggeredClick, triggeredClick, false, false);
    }

    public int addClick() {
        if (countingDown) {
            return clickCount;
        }
        ClickStep step = computeClickStep(clickCount, FlowerDollConfig.isExplosionsEnabled());
        clickCount = step.nextClickCount();
        squash = Math.min(squash + 1.0, MAX_SQUASH);
        if (step.startCountdown()) {
            countingDown = true;
            countdownTicks = COUNTDOWN_TICKS;
            lastBroadcastSecond = COUNTDOWN_TICKS / 20;
        }
        setChanged();
        syncToClient();
        return step.triggeredClick();
    }

    public void squish(int amount) {
        if (amount <= 0) {
            return;
        }
        this.squash = Math.min(this.squash + amount, MAX_SQUASH);
        setChanged();
        syncToClient();
    }

    public static double decaySquash(double currentSquash) {
        if (Double.isNaN(currentSquash) || Double.isInfinite(currentSquash) || currentSquash <= 0.0) {
            return 0.0;
        }
        double next = currentSquash / SQUASH_DECAY;
        return next < SQUASH_EPSILON ? 0.0 : next;
    }

    public static float computeSquashFactor(double currentSquash, float partialTick) {
        if (Double.isNaN(currentSquash) || Double.isInfinite(currentSquash) || currentSquash <= 0.0) {
            return 0.0f;
        }
        float clampedPartial = Mth.clamp(partialTick, 0.0f, 1.0f);
        double lastSquish = currentSquash * SQUASH_DECAY;
        double interpolated = Mth.lerp((double) clampedPartial, lastSquish, currentSquash);
        return (float) Math.pow(1.0 - 1.0 / (1.0 + interpolated), 2.0);
    }

    public static float computePuffScale(int clicks) {
        if (clicks <= 0) {
            return 1.0f;
        }
        int clamped = Math.min(clicks, MAX_PUFF_CLICKS);
        return 1.0f + (MAX_PUFF_SCALE - 1.0f) * ((float) clamped / (float) MAX_PUFF_CLICKS);
    }

    public boolean isCountingDown() {
        return countingDown;
    }

    public int getCountdownTicks() {
        return countdownTicks;
    }

    public int getClickCount() {
        return clickCount;
    }

    public double getSquash() {
        return squash;
    }

    private void syncToClient() {
        if (level instanceof ServerLevel serverLevel) {
            // 用 sendBlockUpdated 才会把方块实体数据（点击次数与挤压值）真正推给客户端
            serverLevel.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 3);
        }
    }

    public static void tick(Level level, BlockPos pos, BlockState state, FlowerDollBlockEntity entity) {
        if (entity.squash > 0.0) {
            entity.squash = decaySquash(entity.squash);
        }

        if (entity.countingDown) {
            entity.countdownTicks--;

            int currentSecond = entity.countdownTicks / 20;
            if (currentSecond != entity.lastBroadcastSecond && currentSecond >= 0) {
                entity.lastBroadcastSecond = currentSecond;

                if (level instanceof ServerLevel serverLevel) {
                    Component countdownMsg = Component.literal(String.valueOf(currentSecond + 1));
                    for (ServerPlayer sp : serverLevel.getServer().getPlayerList().getPlayers()) {
                        if (sp.connection != null) {
                            sp.displayClientMessage(countdownMsg, true);
                        }
                    }
                    level.playSound(null, pos,
                            SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.BLOCKS,
                            0.6f, 1.0f);
                }
            }

            if (entity.countdownTicks <= 0) {
                if (level instanceof ServerLevel serverLevel) {
                    if (serverLevel.getServer() == null || !serverLevel.getServer().isRunning()) {
                        return;
                    }
                    FlowerDollExplosionManager.explode(serverLevel, pos, null, true);
                    try {
                        FlowerDollSavedData savedData = FlowerDollSavedData.get(serverLevel.getServer());
                        long restoreAt = FlowerDollExplosionManager.getRestoreTime(serverLevel);
                        savedData.add(new FlowerDollSavedData.Entry(
                                serverLevel.dimension().location(), pos.immutable(), state, restoreAt));
                    } catch (IllegalStateException e) {
                        return;
                    }
                    level.removeBlock(pos, false);
                }
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("ClickCount", clickCount);
        tag.putDouble("squash", squash);
        tag.putBoolean("CountingDown", countingDown);
        tag.putInt("CountdownTicks", countdownTicks);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        clickCount = Math.max(0, tag.getInt("ClickCount"));
        double loadedSquash = tag.getDouble("squash");
        if (Double.isNaN(loadedSquash) || Double.isInfinite(loadedSquash) || loadedSquash < 0.0) {
            loadedSquash = 0.0;
        }
        squash = Math.min(loadedSquash, MAX_SQUASH);
        countingDown = tag.getBoolean("CountingDown");
        countdownTicks = tag.getInt("CountdownTicks");
    }
}