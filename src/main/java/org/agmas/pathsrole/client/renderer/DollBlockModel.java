package org.agmas.pathsrole.client.renderer;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;
import org.agmas.pathsrole.content.block.PlayerDollBlockEntity;

public class DollBlockModel extends GeoModel<PlayerDollBlockEntity> {

    private static final ResourceLocation STEVE_MODEL = ResourceLocation.fromNamespaceAndPath("pathsrole", "geo/steve.geo.json");
    private static final ResourceLocation ALEX_MODEL = ResourceLocation.fromNamespaceAndPath("pathsrole", "geo/steve.geo.json");

    @Override
    public ResourceLocation getModelResource(PlayerDollBlockEntity obj) {
        GameProfile profile = obj.getOwnerProfile();
        if (profile != null) {
            PlayerSkin.Model model = SkinCache.getSkinModel(profile, obj.getSkinUrl());
            if (model == PlayerSkin.Model.SLIM) {
                return ALEX_MODEL;
            }
        }
        return STEVE_MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(PlayerDollBlockEntity obj) {
        GameProfile profile = obj.getOwnerProfile();
        ResourceLocation tex = SkinCache.getSkinTexture(profile, obj.getSkinUrl());
        if (tex != null) {
            return tex;
        }
        return net.minecraft.client.resources.DefaultPlayerSkin.getDefaultTexture();
    }

    @Override
    public ResourceLocation getAnimationResource(PlayerDollBlockEntity obj) {
        return null;
    }
}