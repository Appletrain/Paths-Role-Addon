package org.agmas.pathsrole.client;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.model.DefaultedItemGeoModel;

/**
 * 团子刀 / 盾的 GeckoLib 模型：几何与动画来自 assets/pathsrole/{geo,animations}/item/，
 * 贴图不读本地 png —— 由 DangoItemGeoRenderer 动态返回团子玩家当前皮肤。
 */
public class DangoItemGeoModel<T extends Item & GeoAnimatable> extends DefaultedItemGeoModel<T> {
    public DangoItemGeoModel(ResourceLocation id) {
        super(id);
    }

    @Override
    public ResourceLocation getTextureResource(T animatable) {
        // 占位：实际渲染时 DangoItemGeoRenderer 会按当前物品栈里的团子 UUID 换成玩家皮肤
        return ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
    }
}