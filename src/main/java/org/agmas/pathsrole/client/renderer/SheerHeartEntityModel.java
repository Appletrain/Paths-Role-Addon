package org.agmas.pathsrole.client.renderer;

import net.minecraft.resources.ResourceLocation;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.content.entity.SheerHeartEntity;
import software.bernie.geckolib.model.GeoModel;

/**
 * 枯萎穿心（Sheer Heart Attack）的 GeckoLib 模型。
 *
 * <p>模型由 {@code 素材\第二版.bbmodel} 转换而来：
 * 17 个分组对应 17 个骨骼，90 个方块 1:1 保留（含逐面 UV 与旋转），
 * 34 个自由网格（圆柱轮子/滚轮、楔形挡泥板）用包围盒方块近似。
 * 贴图为模型自带的 128×128。
 */
public class SheerHeartEntityModel extends GeoModel<SheerHeartEntity> {

    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(PathsRoleMod.MOD_ID, "geo/sheer_heart.geo.json");
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(PathsRoleMod.MOD_ID, "textures/entity/sheer_heart.png");

    @Override
    public ResourceLocation getModelResource(SheerHeartEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(SheerHeartEntity animatable) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(SheerHeartEntity animatable) {
        // 模型没有动画；与玩偶模型一致，返回 null 即可
        return null;
    }
}
