package org.agmas.pathsrole.client.renderer;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import org.agmas.pathsrole.content.item.PlayerDollItem;

public class DollItemRenderer extends GeoItemRenderer<PlayerDollItem>
        implements BuiltinItemRendererRegistry.DynamicItemRenderer {

    public DollItemRenderer() {
        super(new DollItemModel());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poseStack,
                             MultiBufferSource buffer, int light, int overlay) {
        GameProfile profile = PlayerDollItem.getGameProfile(stack);
        DollItemModel itemModel = (DollItemModel) this.getGeoModel();
        itemModel.setProfile(profile);
        itemModel.setSkinUrl(PlayerDollItem.getSkinUrl(stack));

        float[] boneData = getBoneDataFromStack(stack);
        applyBoneData(boneData);

        if (boneData != null && boneData.length > 21 && boneData[21] > 0) {
            float scale = boneData[21];
            poseStack.pushPose();
            poseStack.scale(1f, scale, 1f);
            poseStack.translate(0.5f, 0f, 0.5f);
            poseStack.scale(scale, 1f, scale);
            poseStack.translate(-0.5f, 0f, -0.5f);
            super.renderByItem(stack, context, poseStack, buffer, light, overlay);
            poseStack.popPose();
        } else {
            super.renderByItem(stack, context, poseStack, buffer, light, overlay);
        }

        renderEquippedItems(stack, poseStack, buffer, light, overlay);
    }

    private float[] getBoneDataFromStack(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) return new float[0];
        CompoundTag tag = data.copyTag();
        if (!tag.contains("Poses")) return new float[0];
        CompoundTag poses = tag.getCompound("Poses");
        int maxIdx = -1;
        for (String key : poses.getAllKeys()) {
            try {
                int idx = Integer.parseInt(key.substring(1));
                if (idx > maxIdx) maxIdx = idx;
            } catch (Exception ignored) {
            }
        }
        if (maxIdx < 0) return new float[0];
        float[] result = new float[maxIdx + 1];
        for (String key : poses.getAllKeys()) {
            try {
                int idx = Integer.parseInt(key.substring(1));
                if (idx >= 0 && idx < result.length) {
                    float v = poses.getFloat(key);
                    if (Float.isNaN(v) || Float.isInfinite(v)) v = 0f;
                    result[idx] = v;
                }
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    private void applyBoneData(float[] boneData) {
        var model = getGeoModel().getBakedModel(
                getGeoModel().getModelResource((PlayerDollItem) null));
        DollBlockRenderer.resetAndApplyBones(model, boneData);
    }

    private void renderEquippedItems(ItemStack dollStack, PoseStack poseStack,
                                      MultiBufferSource bufferSource, int light, int overlay) {
        CustomData data = dollStack.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) return;
        CompoundTag tag = data.copyTag();
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;

        if (tag.contains("HatItem")) {
            String hatId = tag.getString("HatItem");
            ResourceLocation rl = ResourceLocation.tryParse(hatId);
            if (rl != null) {
                Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(rl);
                if (item != null && item != Items.AIR) {
                    ItemStack stack = new ItemStack(item);
                    poseStack.pushPose();
                    if (tag.contains("HatTransform")) {
                        CompoundTag ht = tag.getCompound("HatTransform");
                        poseStack.translate(0.5 + ht.getFloat("px"), 1.6 + ht.getFloat("py"), 0.5 + ht.getFloat("pz"));
                        poseStack.scale(0.6f, 0.6f, 0.6f);
                        poseStack.mulPose(new org.joml.Quaternionf().rotateX((float)Math.toRadians(ht.getFloat("rx"))));
                        poseStack.mulPose(new org.joml.Quaternionf().rotateY((float)Math.toRadians(ht.getFloat("ry"))));
                        poseStack.mulPose(new org.joml.Quaternionf().rotateZ((float)Math.toRadians(ht.getFloat("rz"))));
                    } else {
                        poseStack.translate(0.5, 1.6, 0.5);
                        poseStack.scale(0.6f, 0.6f, 0.6f);
                    }
                    mc.getItemRenderer().renderStatic(stack,
                            net.minecraft.world.item.ItemDisplayContext.HEAD,
                            light, overlay, poseStack, bufferSource, mc.level, 0);
                    poseStack.popPose();
                }
            }
        }

        if (tag.contains("HandItem")) {
            String handId = tag.getString("HandItem");
            ResourceLocation rl = ResourceLocation.tryParse(handId);
            if (rl != null) {
                Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(rl);
                if (item != null && item != Items.AIR) {
                    ItemStack stack = new ItemStack(item);
                    poseStack.pushPose();
                    if (tag.contains("HandTransform")) {
                        CompoundTag ht = tag.getCompound("HandTransform");
                        poseStack.translate(2.0 + ht.getFloat("px"), 2.2 + ht.getFloat("py"), ht.getFloat("pz"));
                        poseStack.scale(0.5f, 0.5f, 0.5f);
                        poseStack.mulPose(new org.joml.Quaternionf().rotateX((float)Math.toRadians(ht.getFloat("rx"))));
                        poseStack.mulPose(new org.joml.Quaternionf().rotateY((float)Math.toRadians(ht.getFloat("ry"))));
                        poseStack.mulPose(new org.joml.Quaternionf().rotateZ((float)Math.toRadians(ht.getFloat("rz"))));
                    } else {
                        poseStack.translate(2.0, 2.2, 0.0);
                        poseStack.scale(0.5f, 0.5f, 0.5f);
                    }
                    mc.getItemRenderer().renderStatic(stack,
                            net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                            light, overlay, poseStack, bufferSource, mc.level, 0);
                    poseStack.popPose();
                }
            }
        }
    }

    @Override
    public void render(ItemStack stack, ItemDisplayContext context, PoseStack matrices,
                       MultiBufferSource vertexConsumers, int light, int overlay) {
        renderByItem(stack, context, matrices, vertexConsumers, light, overlay);
    }
}