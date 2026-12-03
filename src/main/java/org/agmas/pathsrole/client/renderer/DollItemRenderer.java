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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class DollItemRenderer extends GeoItemRenderer<PlayerDollItem>
        implements BuiltinItemRendererRegistry.DynamicItemRenderer {

    private static final Map<ResourceLocation, SkinLayers3DIntegration.SkinMeshes> meshCache = new ConcurrentHashMap<>();

    public DollItemRenderer() {
        super(new DollItemModel());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poseStack,
                             MultiBufferSource buffer, int light, int overlay) {
        GameProfile profile = PlayerDollItem.getGameProfile(stack);
        if (profile != null && SkinCache.isProfileComplete(profile)) {
            SkinCache.updateCache(profile);
        }
        ((DollItemModel) this.getGeoModel()).setProfile(profile);

        ResourceLocation tex = null;
        if (profile != null) {
            tex = SkinCache.getSkinTexture(profile);
        }

        float[] boneData = getBoneDataFromStack(stack);
        if (boneData != null && boneData.length > 0) {
            applyBoneData(boneData);
        }

        if (boneData != null && boneData.length > 21 && boneData[21] > 0) {
            float scale = boneData[21];
            poseStack.pushPose();
            poseStack.scale(1f, scale, 1f);
            poseStack.translate(0.5f, 0f, 0.5f);
            poseStack.scale(scale, 1f, scale);
            poseStack.translate(-0.5f, 0f, -0.5f);
            super.renderByItem(stack, context, poseStack, buffer, light, overlay);
            render3DOverlay(poseStack, buffer, tex, boneData, light, overlay);
            poseStack.popPose();
        } else {
            super.renderByItem(stack, context, poseStack, buffer, light, overlay);
            render3DOverlay(poseStack, buffer, tex, boneData, light, overlay);
        }

        renderEquippedItems(stack, poseStack, buffer, light, overlay);
    }

    private void render3DOverlay(PoseStack ps, MultiBufferSource buffer,
                                  ResourceLocation tex, float[] boneData,
                                  int light, int overlay) {
        if (!SkinLayers3DIntegration.isEnabled()) return;
        if (tex == null) return;

        SkinLayers3DIntegration.SkinMeshes meshes = meshCache.computeIfAbsent(tex, id -> {
            com.mojang.blaze3d.platform.NativeImage img = SkinLayers3DIntegration.getSkinImage(id);
            return SkinLayers3DIntegration.generateMeshes(img);
        });
        if (meshes == null || meshes.isEmpty()) return;

        SkinLayers3DIntegration.renderOverlay(ps, buffer, tex, meshes, boneData, light, overlay);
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
        if (model == null) return;
        if (boneData.length > 2) {
            model.getBone("Head").ifPresent(b -> { b.setRotX(safe(boneData[0])); b.setRotY(safe(boneData[1])); b.setRotZ(safe(boneData[2])); });
        }
        if (boneData.length > 5) {
            model.getBone("RightArm").ifPresent(b -> { b.setRotX(safe(boneData[3])); b.setRotY(safe(boneData[4])); b.setRotZ(safe(boneData[5])); });
        }
        if (boneData.length > 8) {
            model.getBone("LeftArm").ifPresent(b -> { b.setRotX(safe(boneData[6])); b.setRotY(safe(boneData[7])); b.setRotZ(safe(boneData[8])); });
        }
        if (boneData.length > 11) {
            model.getBone("RightLeg").ifPresent(b -> { b.setRotX(safe(boneData[9])); b.setRotY(safe(boneData[10])); b.setRotZ(safe(boneData[11])); });
        }
        if (boneData.length > 14) {
            model.getBone("RightLeg").ifPresent(b -> { b.setPosX(safe(boneData[12])); b.setPosY(safe(boneData[13])); b.setPosZ(safe(boneData[14])); });
        }
        if (boneData.length > 17) {
            model.getBone("LeftLeg").ifPresent(b -> { b.setRotX(safe(boneData[15])); b.setRotY(safe(boneData[16])); b.setRotZ(safe(boneData[17])); });
        }
        if (boneData.length > 20) {
            model.getBone("LeftLeg").ifPresent(b -> { b.setPosX(safe(boneData[18])); b.setPosY(safe(boneData[19])); b.setPosZ(safe(boneData[20])); });
        }
    }

    private static float safe(float v) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return 0f;
        return v;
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