package org.agmas.pathsrole.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import org.agmas.pathsrole.init.ModBlocks;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

/**
 * 在赛钱箱上方绘制提示文字。
 *
 * <p>原实现挂在 {@code AFTER_TRANSLUCENT}，<b>每一帧</b>都做
 * {@code [-14,14] × [-4,4] × [-14,14] = 7569} 次方块查询并新建 7569 个 {@link BlockPos}，
 * 120–240 FPS 下相当于每秒上百万次查询；而且最后调用无参 {@code endBatch()}
 * 会把其它模组的渲染批次一起强刷掉。
 *
 * <p>现在改为：扫描结果缓存，每 10 tick 或玩家移动超过 4 格才重扫一次；
 * 扫描用 {@link BlockPos.MutableBlockPos} 避免临时对象；绘制改用 {@code endLastBatch()}。
 */
@Environment(value = EnvType.CLIENT)
public final class ShrineDonationBoxTextRenderer {

    private static final Component SHRINE_HINT_TEXT = Component.translatable("block.pathsrole.shrine_donation_box.hint");
    private static final Component DONATION_HINT_TEXT = Component.translatable("block.pathsrole.donation_box.hint");

    private static final Direction[] HORIZONTAL_DIRS = {
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };

    private static final int RADIUS_H = 14;
    private static final int RADIUS_V = 4;
    private static final int REFRESH_TICKS = 10;
    private static final double MOVE_THRESHOLD_SQR = 16.0;

    private record Label(BlockPos pos, boolean shopBox, boolean large) {
    }

    private static long lastScanTick = Long.MIN_VALUE;
    private static BlockPos lastScanOrigin = null;
    private static Object lastScanLevel = null;
    private static List<Label> cachedLabels = List.of();

    public static void clear() {
        lastScanLevel = null;
        lastScanOrigin = null;
        lastScanTick = Long.MIN_VALUE;
        cachedLabels = List.of();
    }

    public static void render(WorldRenderContext context) {
        Minecraft client = Minecraft.getInstance();

        if (client.level == null || client.player == null) {
            return;
        }
        if (client.player.isSpectator()) {
            return;
        }

        PoseStack matrices = context.matrixStack();
        if (matrices == null || context.camera() == null || client.font == null || client.renderBuffers() == null) {
            return;
        }

        BlockPos playerPos = client.player.blockPosition();
        refreshIfNeeded(client, playerPos);
        if (cachedLabels.isEmpty()) {
            return;
        }

        double camX = context.camera().getPosition().x;
        double camY = context.camera().getPosition().y;
        double camZ = context.camera().getPosition().z;

        Font font = client.font;
        MultiBufferSource.BufferSource bufferSource = client.renderBuffers().bufferSource();

        for (Label label : cachedLabels) {
            BlockPos pos = label.pos();
            var blockState = client.level.getBlockState(pos);
            if (!blockState.is(ModBlocks.SHRINE_DONATION_BOX) && !blockState.is(ModBlocks.DONATION_BOX)) {
                continue;
            }

            Component hint = label.shopBox() ? SHRINE_HINT_TEXT : DONATION_HINT_TEXT;
            String text = hint.getString();
            int textWidth = font.width(text);

            float scale = label.large() ? 0.032f : 0.025f;
            double yOffset = label.large() ? 1.48 : 1.35;

            matrices.pushPose();
            try {
                matrices.translate(pos.getX() + 0.5 - camX, pos.getY() + yOffset - camY, pos.getZ() + 0.5 - camZ);
                matrices.mulPose(context.camera().rotation());
                matrices.scale(scale, -scale, scale);

                Matrix4f matrix = matrices.last().pose();
                font.drawInBatch(
                        text,
                        -textWidth / 2f, 0f,
                        0xFFFFFFFF, true,
                        matrix, bufferSource,
                        Font.DisplayMode.SEE_THROUGH,
                        0x40000000,
                        0xF000F0
                );
            } finally {
                matrices.popPose();
            }
        }

        // 只冲刷本渲染器自己提交的批次，不要动其它模组的批次
        bufferSource.endLastBatch();
    }

    private static void refreshIfNeeded(Minecraft client, BlockPos playerPos) {
        long tick = client.player == null ? 0L : client.player.tickCount;
        boolean stale = client.level != lastScanLevel
                || lastScanOrigin == null
                || tick - lastScanTick >= REFRESH_TICKS
                || lastScanOrigin.distSqr(playerPos) > MOVE_THRESHOLD_SQR;
        if (!stale) {
            return;
        }
        lastScanTick = tick;
        lastScanOrigin = playerPos.immutable();
        lastScanLevel = client.level;
        cachedLabels = scan(client, playerPos);
    }

    private static List<Label> scan(Minecraft client, BlockPos playerPos) {
        Set<BlockPos> allBoxes = new HashSet<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -RADIUS_H; dx <= RADIUS_H; dx++) {
            for (int dy = -RADIUS_V; dy <= RADIUS_V; dy++) {
                for (int dz = -RADIUS_H; dz <= RADIUS_H; dz++) {
                    cursor.set(playerPos.getX() + dx, playerPos.getY() + dy, playerPos.getZ() + dz);
                    if (client.level.getBlockState(cursor).is(ModBlocks.SHRINE_DONATION_BOX)
                            || client.level.getBlockState(cursor).is(ModBlocks.DONATION_BOX)) {
                        allBoxes.add(cursor.immutable());
                    }
                }
            }
        }
        if (allBoxes.isEmpty()) {
            return List.of();
        }

        Set<BlockPos> visited = new HashSet<>();
        List<Set<BlockPos>> clusters = new ArrayList<>();

        for (BlockPos pos : allBoxes) {
            if (visited.contains(pos)) continue;

            Set<BlockPos> cluster = new HashSet<>();
            Queue<BlockPos> queue = new LinkedList<>();
            queue.add(pos);

            while (!queue.isEmpty()) {
                BlockPos current = queue.poll();
                if (!allBoxes.contains(current) || !cluster.add(current)) continue;
                visited.add(current);
                for (Direction dir : HORIZONTAL_DIRS) {
                    BlockPos neighbor = current.relative(dir);
                    if (allBoxes.contains(neighbor) && !cluster.contains(neighbor)) {
                        queue.add(neighbor);
                    }
                }
            }
            clusters.add(cluster);
        }

        List<Label> labels = new ArrayList<>();
        for (Set<BlockPos> cluster : clusters) {
            boolean large = cluster.size() >= 3;
            if (large) {
                double sumX = 0, sumZ = 0;
                for (BlockPos p : cluster) {
                    sumX += p.getX();
                    sumZ += p.getZ();
                }
                double avgX = sumX / cluster.size();
                double avgZ = sumZ / cluster.size();

                BlockPos middle = null;
                double minDist = Double.MAX_VALUE;
                for (BlockPos p : cluster) {
                    double d = (p.getX() - avgX) * (p.getX() - avgX) + (p.getZ() - avgZ) * (p.getZ() - avgZ);
                    if (d < minDist) {
                        minDist = d;
                        middle = p;
                    }
                }
                if (middle != null) {
                    labels.add(new Label(middle, isShopBox(client, middle), true));
                }
            } else {
                for (BlockPos p : cluster) {
                    labels.add(new Label(p, isShopBox(client, p), false));
                }
            }
        }
        return labels;
    }

    private static boolean isShopBox(Minecraft client, BlockPos pos) {
        return client.level.getBlockState(pos).is(ModBlocks.SHRINE_DONATION_BOX);
    }
}
