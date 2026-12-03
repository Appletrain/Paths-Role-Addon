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

@Environment(value = EnvType.CLIENT)
public final class ShrineDonationBoxTextRenderer {

    private static final Component SHRINE_HINT_TEXT = Component.literal("右键打开巫女的小商店");
    private static final Component DONATION_HINT_TEXT = Component.literal("破坏塞钱箱会激怒巫女哦");

    private static final Direction[] HORIZONTAL_DIRS = {
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };

    public static void render(WorldRenderContext context) {
        Minecraft client = Minecraft.getInstance();

        if (client.level == null || client.player == null) {
            return;
        }
        if (client.player.isSpectator()) {
            return;
        }

        PoseStack matrices = context.matrixStack();
        if (matrices == null) {
            return;
        }

        if (context.camera() == null) {
            return;
        }

        if (client.font == null) {
            return;
        }

        if (client.renderBuffers() == null) {
            return;
        }

        BlockPos playerPos = client.player.blockPosition();

        Set<BlockPos> allBoxes = new HashSet<>();
        for (int dx = -14; dx <= 14; dx++) {
            for (int dy = -4; dy <= 4; dy++) {
                for (int dz = -14; dz <= 14; dz++) {
                    BlockPos pos = playerPos.offset(dx, dy, dz);
                    if (client.level.getBlockState(pos).is(ModBlocks.SHRINE_DONATION_BOX)
                            || client.level.getBlockState(pos).is(ModBlocks.DONATION_BOX)) {
                        allBoxes.add(pos);
                    }
                }
            }
        }

        if (allBoxes.isEmpty()) {
            return;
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

        Map<BlockPos, Integer> toRender = new HashMap<>();

        for (Set<BlockPos> cluster : clusters) {
            if (cluster.size() >= 3) {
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
                toRender.put(middle, cluster.size());
            } else {
                for (BlockPos p : cluster) {
                    toRender.put(p, cluster.size());
                }
            }
        }

        double camX = context.camera().getPosition().x;
        double camY = context.camera().getPosition().y;
        double camZ = context.camera().getPosition().z;

        Font font = client.font;
        MultiBufferSource.BufferSource bufferSource = client.renderBuffers().bufferSource();

        for (Map.Entry<BlockPos, Integer> entry : toRender.entrySet()) {
            BlockPos pos = entry.getKey();
            boolean isLarge = entry.getValue() >= 3;

            // re-verify block state — skip if block was already destroyed
            var blockState = client.level.getBlockState(pos);
            if (!blockState.is(ModBlocks.SHRINE_DONATION_BOX)
                    && !blockState.is(ModBlocks.DONATION_BOX)) {
                continue;
            }

            Component hint = blockState.is(ModBlocks.SHRINE_DONATION_BOX)
                    ? SHRINE_HINT_TEXT : DONATION_HINT_TEXT;
            String text = hint.getString();
            int textWidth = font.width(text);

            float scale = isLarge ? 0.05f : 0.025f;
            double yOffset = isLarge ? 1.65 : 1.35;

            double textX = pos.getX() + 0.5 - camX;
            double textY = pos.getY() + yOffset - camY;
            double textZ = pos.getZ() + 0.5 - camZ;

            matrices.pushPose();
            matrices.translate(textX, textY, textZ);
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

            matrices.popPose();
        }

        bufferSource.endBatch();
    }
}