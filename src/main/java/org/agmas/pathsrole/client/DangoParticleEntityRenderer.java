package org.agmas.pathsrole.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.entity.DangoParticleEntity;

/**
 * 粒子态实体的渲染器：实体只负责位置/碰撞/同步，真实外观由 DangoRenderer.renderSwarmEntity 用玩家头颅皮肤绘制。
 */
public class DangoParticleEntityRenderer extends EntityRenderer<DangoParticleEntity> {
    public DangoParticleEntityRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(DangoParticleEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight) {
        if (Minecraft.getInstance().level == null) return;
        java.util.UUID uuid = entity.getOwnerUuid();
        if (uuid == null) return;
        Player owner = Minecraft.getInstance().level.getPlayerByUUID(uuid);
        if (!(owner instanceof AbstractClientPlayer clientPlayer)) return;
        DangoRenderer.renderSwarmEntity(entity, clientPlayer, partialTick, poseStack, buffer, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(DangoParticleEntity entity) {
        return ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
    }
}