package org.agmas.pathsrole.client.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;

/**
 * Disabled for PlayerDoll models: geo/steve.geo.json already provides chibi second-layer cubes
 * with inflate (0.3 / 0.15), whereas skinlayers3d generates full-scale standing-player meshes in
 * EntityModel (+Y down) coordinates that do not match the sitting chibi doll geometry or facing.
 */
public class SkinLayers3DIntegration {

    static SkinMeshes meshes(ResourceLocation texture) {
        return SkinMeshes.EMPTY;
    }

    static void clearMeshes() {
    }

    static void forget(ResourceLocation texture) {
    }

    public static boolean isEnabled() {
        return false;
    }

    public static SkinMeshes generateMeshes(NativeImage skinImage) {
        return SkinMeshes.EMPTY;
    }

    public static void renderOverlay(PoseStack poseStack, MultiBufferSource bufferSource,
                                     ResourceLocation skinTexture, SkinMeshes meshes,
                                     float[] boneData, int light, int overlay) {
    }

    public static class SkinMeshes {
        public static final SkinMeshes EMPTY = new SkinMeshes();

        boolean isEmpty() {
            return true;
        }
    }
}