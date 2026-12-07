package org.agmas.pathsrole.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.agmas.pathsrole.content.block.FlowerDollBlockEntity;
import org.agmas.pathsrole.content.entity.FlowerDollConfig;

public class FlowerDollBlockEntityRenderer implements BlockEntityRenderer<FlowerDollBlockEntity> {

    private final BlockRenderDispatcher blockRenderDispatcher;

    public FlowerDollBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
        this.blockRenderDispatcher = context.getBlockRenderDispatcher();
    }

    @Override
    public boolean shouldRenderOffScreen(FlowerDollBlockEntity blockEntity) {
        return !FlowerDollConfig.isExplosionsEnabled() && blockEntity.getClickCount() > 0;
    }

    @Override
    public void render(FlowerDollBlockEntity entity, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        BlockState state = entity.getBlockState();
        BakedModel model;
        try {
            model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        } catch (Exception e) {
            return;
        }

        // 与正常玩家玩偶（PlayerDoll / SREPlush）一致的连续弹性挤压算法
        float squash = FlowerDollBlockEntity.computeSquashFactor(entity.getSquash(), partialTick);
        float scaleY = 1.0f - squash;
        float scaleXZ = 1.0f + squash / 2.0f;

        // 爆炸关闭时，玩偶每次被点击都会膨胀（第 41 次达到最大 4.0 倍，第 42 次触发彩蛋并恢复原样）
        if (!FlowerDollConfig.isExplosionsEnabled()) {
            float puff = FlowerDollBlockEntity.computePuffScale(entity.getClickCount());
            scaleXZ *= puff;
            scaleY *= puff;
        }

        poseStack.pushPose();
        poseStack.translate(0.5, 0.0, 0.5);
        poseStack.scale(scaleXZ, scaleY, scaleXZ);
        poseStack.translate(-0.5, 0.0, -0.5);

        Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        float angle = switch (facing) {
            case NORTH -> 180;
            case WEST -> 270;
            case EAST -> 90;
            default -> 0;
        };
        poseStack.translate(0.5, 0.0, 0.5);
        poseStack.mulPose(Axis.YP.rotationDegrees(angle));
        poseStack.translate(-0.5, 0.0, -0.5);

        this.blockRenderDispatcher.getModelRenderer().renderModel(poseStack.last(),
                bufferSource.getBuffer(RenderType.cutout()),
                state, model, 1f, 1f, 1f, packedLight, packedOverlay);

        poseStack.popPose();
    }
}