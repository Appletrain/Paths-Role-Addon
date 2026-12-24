package org.agmas.pathsrole.client.renderer;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;
import org.agmas.pathsrole.content.item.PlayerDollItem;

public class DollItemModel extends GeoModel<PlayerDollItem> {

    private static final ResourceLocation STEVE_MODEL = ResourceLocation.fromNamespaceAndPath("pathsrole", "geo/steve.geo.json");
    private static final ResourceLocation ALEX_MODEL = ResourceLocation.fromNamespaceAndPath("pathsrole", "geo/steve.geo.json");

    private GameProfile currentProfile;
    private String currentSkinUrl;

    public void setProfile(GameProfile profile) {
        this.currentProfile = profile;
    }

    public void setSkinUrl(String skinUrl) {
        this.currentSkinUrl = skinUrl;
    }

    @Override
    public ResourceLocation getModelResource(PlayerDollItem obj) {
        if (currentProfile != null) {
            PlayerSkin.Model model = SkinCache.getSkinModel(currentProfile, currentSkinUrl);
            if (model == PlayerSkin.Model.SLIM) {
                return ALEX_MODEL;
            }
            return STEVE_MODEL;
        }
        return STEVE_MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(PlayerDollItem obj) {
        ResourceLocation tex = SkinCache.getSkinTexture(currentProfile, currentSkinUrl);
        if (tex != null) {
            return tex;
        }
        return net.minecraft.client.resources.DefaultPlayerSkin.getDefaultTexture();
    }

    @Override
    public ResourceLocation getAnimationResource(PlayerDollItem obj) {
        return null;
    }
}