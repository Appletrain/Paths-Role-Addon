package org.agmas.pathsrole.client.renderer;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import org.agmas.pathsrole.util.GameProfileHelper;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class SkinCache {

    private static final Map<String, SkinCacheEntry> cache = new ConcurrentHashMap<>();
    private static final Map<String, ResourceLocation> urlToTexture = new ConcurrentHashMap<>();
    private static final Set<String> downloadingUrls = ConcurrentHashMap.newKeySet();
    private static final Set<String> failedUrls = ConcurrentHashMap.newKeySet();

    private record SkinCacheEntry(ResourceLocation texture, PlayerSkin.Model model, boolean isComplete) {}

    public static ResourceLocation getSkinTexture(GameProfile profile) {
        if (profile == null) return null;
        String key = getCacheKey(profile);
        SkinCacheEntry entry = cache.get(key);
        boolean isComplete = isProfileComplete(profile);

        if (entry == null) {
            PlayerSkin skin = Minecraft.getInstance().getSkinManager().getInsecureSkin(profile);
            ResourceLocation tex = skin.texture();
            if (isComplete && isDefaultTexture(tex)) {
                ResourceLocation alt = getTextureFromProfileUrl(profile);
                if (alt != null) tex = alt;
            }
            entry = new SkinCacheEntry(tex, skin.model(), isComplete);
            if (isComplete) {
                cache.put(key, entry);
            }
            return entry.texture;
        }

        if (!entry.isComplete && isComplete) {
            PlayerSkin skin = Minecraft.getInstance().getSkinManager().getInsecureSkin(profile);
            ResourceLocation tex = skin.texture();
            if (isDefaultTexture(tex)) {
                ResourceLocation alt = getTextureFromProfileUrl(profile);
                if (alt != null) tex = alt;
            }
            entry = new SkinCacheEntry(tex, skin.model(), true);
            cache.put(key, entry);
            return entry.texture;
        }

        return entry.texture;
    }

    public static PlayerSkin.Model getSkinModel(GameProfile profile) {
        if (profile == null) return PlayerSkin.Model.WIDE;
        String key = getCacheKey(profile);
        SkinCacheEntry entry = cache.get(key);
        boolean isComplete = isProfileComplete(profile);

        if (entry == null) {
            PlayerSkin skin = Minecraft.getInstance().getSkinManager().getInsecureSkin(profile);
            entry = new SkinCacheEntry(skin.texture(), skin.model(), isComplete);
            if (isComplete) {
                cache.put(key, entry);
            }
            return entry.model;
        }

        if (!entry.isComplete && isComplete) {
            PlayerSkin skin = Minecraft.getInstance().getSkinManager().getInsecureSkin(profile);
            entry = new SkinCacheEntry(skin.texture(), skin.model(), true);
            cache.put(key, entry);
        }

        return entry.model;
    }

    public static void updateCache(GameProfile profile) {
        if (!isProfileComplete(profile)) return;
        String key = getCacheKey(profile);
        PlayerSkin skin = Minecraft.getInstance().getSkinManager().getInsecureSkin(profile);
        ResourceLocation tex = skin.texture();

        if (isDefaultTexture(tex)) {
            ResourceLocation alt = getTextureFromProfileUrl(profile);
            if (alt != null) tex = alt;
        }

        cache.put(key, new SkinCacheEntry(tex, skin.model(), true));
    }

    private static ResourceLocation getTextureFromProfileUrl(GameProfile profile) {
        String skinUrl = GameProfileHelper.extractSkinUrl(profile);
        if (!org.agmas.pathsrole.util.SkinUrlValidator.isValidMojangTextureUrl(skinUrl)) return null;

        ResourceLocation existing = urlToTexture.get(skinUrl);
        if (existing != null) return existing;

        if (!failedUrls.contains(skinUrl)) {
            triggerAsyncDownload(skinUrl);
        }
        return null;
    }

    private static void triggerAsyncDownload(String skinUrl) {
        if (skinUrl == null || !downloadingUrls.add(skinUrl)) return;

        CompletableFuture.runAsync(() -> {
            try {
                NativeImage img = PlayerSkinImageLoader.downloadSkin(skinUrl).get(10, java.util.concurrent.TimeUnit.SECONDS);
                if (img != null) {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc != null && mc.getTextureManager() != null) {
                        mc.execute(() -> {
                            ResourceLocation texId = ResourceLocation.fromNamespaceAndPath("pathsrole",
                                    "skin_cache_" + Integer.toHexString(skinUrl.hashCode()));
                            DynamicTexture dynamicTexture = new DynamicTexture(img);
                            Minecraft.getInstance().getTextureManager().register(texId, dynamicTexture);
                            urlToTexture.put(skinUrl, texId);
                        });
                    }
                } else {
                    failedUrls.add(skinUrl);
                }
            } catch (Exception ignored) {
                failedUrls.add(skinUrl);
            } finally {
                downloadingUrls.remove(skinUrl);
            }
        });
    }

    private static boolean isDefaultTexture(ResourceLocation tex) {
        if (tex == null) return true;
        String path = tex.getPath();
        return path.startsWith("textures/entity/player/");
    }

    public static void invalidate() {
        cache.clear();
        urlToTexture.clear();
        failedUrls.clear();
    }

    public static void invalidate(GameProfile profile) {
        if (profile == null) return;
        cache.remove(getCacheKey(profile));
    }

    public static boolean isProfileComplete(GameProfile profile) {
        if (profile == null) return false;
        if (profile.getId() == null) return false;
        return profile.getProperties().containsKey("textures");
    }

    private static String getCacheKey(GameProfile profile) {
        UUID id = profile.getId();
        if (id != null) return id.toString();
        String name = profile.getName();
        if (name != null) return "name:" + name;
        return "unknown:" + System.identityHashCode(profile);
    }
}