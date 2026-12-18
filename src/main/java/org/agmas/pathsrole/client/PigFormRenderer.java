package org.agmas.pathsrole.client;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PigModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import com.mojang.math.Axis;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigFormOffsets;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigPlayerComponent;

import java.util.UUID;

final class PigFormRenderer {

    private static final ResourceLocation PIG_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/entity/pig/pig.png");

    private static PigModel pigModel;

    private static PigModel getPigModel() {
        if (pigModel == null) {
            LayerDefinition layer = PigModel.createBodyLayer(CubeDeformation.NONE);
            pigModel = new PigModel(layer.bakeRoot());
        }
        return pigModel;
    }

    static boolean render(AbstractClientPlayer player, float g, PoseStack poseStack,
                          MultiBufferSource bufferSource, int packedLight) {
        var comp = PathsroleComponents.PIG_PLAYER_KEY.peek(player);
        if (comp == null || !comp.isInPigForm() || player.isSpectator()) return false;
        var client = Minecraft.getInstance();
        if (player == client.player && client.options.getCameraType().isFirstPerson()) return true;
        if (!(client.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return false;
        renderAsPig(renderer, player, g, poseStack, bufferSource, packedLight);
        return true;
    }

    private static void renderAsPig(PlayerRenderer renderer, AbstractClientPlayer player, float g,
                                    PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        PlayerModel<AbstractClientPlayer> playerModel = renderer.getModel();

        float limbSwing = player.walkAnimation.position(g);
        float limbSwingAmount = player.walkAnimation.speed(g);
        float ageInTicks = player.tickCount + g;
        float netHeadYaw = Mth.rotLerp(g, player.yHeadRotO, player.yHeadRot);
        float headPitch = Mth.lerp(g, player.xRotO, player.getXRot());

        playerModel.attackTime = player.getAttackAnim(g);
        playerModel.riding = player.isPassenger();
        playerModel.young = player.isBaby();
        playerModel.setupAnim(player, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);

        PigModel pm = getPigModel();
        pm.riding = player.isPassenger();
        pm.young = player.isBaby();
        pm.setupAnim(null, limbSwing, limbSwingAmount, ageInTicks, 0, 0);

        poseStack.pushPose();

        ModelPart pigHead = null;
        ModelPart playerHead = null;
        ModelPart playerHat = null;
        float origX = 0f;
        float origY = 0f;
        float origZ = 0f;
        float origYRot = 0f;
        float origXRot = 0f;
        float origHatX = 0f;
        float origHatY = 0f;
        float origHatZ = 0f;
        float origHatYRot = 0f;
        float origHatXRot = 0f;
        boolean headSaved = false;
        boolean hatSaved = false;

        // pushPose 与共享骨骼的改写必须无条件还原，否则会污染后续渲染（甚至会抛 Pose stack not empty）
        try {
            float bodyScale = 0.9375F;
            poseStack.scale(bodyScale, bodyScale, bodyScale);
            poseStack.mulPose(Axis.XP.rotationDegrees(180));
            poseStack.translate(0, -1.4, 0);

            float bodyYaw = Mth.rotLerp(g, player.yBodyRotO, player.yBodyRot);
            poseStack.mulPose(Axis.YP.rotationDegrees(bodyYaw));

            poseStack.translate(
                    PigFormOffsets.invertBodyX ? -PigFormOffsets.bodyX : PigFormOffsets.bodyX,
                    PigFormOffsets.invertBodyY ? -PigFormOffsets.bodyY : PigFormOffsets.bodyY,
                    PigFormOffsets.invertBodyZ ? -PigFormOffsets.bodyZ : PigFormOffsets.bodyZ
            );

            pigHead = pm.head;
            pigHead.visible = false;

            poseStack.pushPose();
            try {
                poseStack.translate(0, -0.2, 0);
                VertexConsumer pigConsumer = bufferSource.getBuffer(pm.renderType(PIG_TEXTURE));
                pm.renderToBuffer(poseStack, pigConsumer, packedLight, OverlayTexture.NO_OVERLAY, -1);
            } finally {
                poseStack.popPose();
            }

            pigHead.visible = true;

            playerHead = playerModel.head;
            origX = playerHead.x;
            origY = playerHead.y;
            origZ = playerHead.z;
            origYRot = playerHead.yRot;
            origXRot = playerHead.xRot;
            headSaved = true;

            playerHead.x = pigHead.x + (PigFormOffsets.invertHeadX ? -PigFormOffsets.headX : PigFormOffsets.headX);
            playerHead.y = pigHead.y + (PigFormOffsets.invertHeadY ? -PigFormOffsets.headY : PigFormOffsets.headY);
            playerHead.z = pigHead.z + (PigFormOffsets.invertHeadZ ? -PigFormOffsets.headZ : PigFormOffsets.headZ) + 0.6F;

            playerHead.yRot = (float) Math.toRadians(netHeadYaw - bodyYaw);
            playerHead.xRot = (float) Math.toRadians(Mth.clamp(headPitch, -80, 80));

            PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(player);
            UUID lookupUuid = (comp != null) ? comp.getSkinOwnerUuid() : player.getUUID();
            if (lookupUuid == null || lookupUuid.equals(Util.NIL_UUID))
                lookupUuid = player.getUUID();

            var skinManager = Minecraft.getInstance().getSkinManager();
            if (skinManager == null) {
                return;
            }
            var skin = skinManager.getInsecureSkin(new GameProfile(lookupUuid, player.getGameProfile().getName()));
            if (skin == null) {
                return;
            }
            ResourceLocation skinTexture = skin.texture();

            VertexConsumer headConsumer = bufferSource.getBuffer(RenderType.entityTranslucent(skinTexture));
            playerHead.render(poseStack, headConsumer, packedLight, OverlayTexture.NO_OVERLAY, -1);

            playerHat = playerModel.hat;
            origHatX = playerHat.x;
            origHatY = playerHat.y;
            origHatZ = playerHat.z;
            origHatYRot = playerHat.yRot;
            origHatXRot = playerHat.xRot;
            hatSaved = true;

            playerHat.x = playerHead.x;
            playerHat.y = playerHead.y;
            playerHat.z = playerHead.z;
            playerHat.yRot = playerHead.yRot;
            playerHat.xRot = playerHead.xRot;

            playerHat.render(poseStack, headConsumer, packedLight, OverlayTexture.NO_OVERLAY, -1);
        } finally {
            if (pigHead != null) {
                pigHead.visible = true;
            }
            if (playerHead != null && headSaved) {
                playerHead.x = origX;
                playerHead.y = origY;
                playerHead.z = origZ;
                playerHead.yRot = origYRot;
                playerHead.xRot = origXRot;
            }
            if (playerHat != null && hatSaved) {
                playerHat.x = origHatX;
                playerHat.y = origHatY;
                playerHat.z = origHatZ;
                playerHat.yRot = origHatYRot;
                playerHat.xRot = origHatXRot;
            }
            poseStack.popPose();
        }
    }
}
