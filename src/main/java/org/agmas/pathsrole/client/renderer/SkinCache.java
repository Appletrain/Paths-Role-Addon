package org.agmas.pathsrole.client.renderer;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import org.agmas.pathsrole.util.GameProfileHelper;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class SkinCache {
    private static final Map<String, SkinCacheEntry> cache = com.google.common.cache.CacheBuilder.newBuilder()
            .maximumSize(1024).<String, SkinCacheEntry>build().asMap();
    private static final java.util.LinkedHashMap<String, ResourceLocation> urlToTexture =
            new java.util.LinkedHashMap<>(16, 0.75f, true);
    private static final Set<String> downloadingUrls = new java.util.HashSet<>();
    private static final Set<String> failedUrls = java.util.Collections.newSetFromMap(
            com.google.common.cache.CacheBuilder.newBuilder().maximumSize(512).<String, Boolean>build().asMap());
    private static int generation;

    record SkinCacheEntry(ResourceLocation texture, PlayerSkin.Model model, String property, String skinUrl, long retryAt) {}

    public static ResourceLocation getSkinTexture(GameProfile profile) {
        return getSkinTexture(profile, null);
    }

    public static ResourceLocation getSkinTexture(GameProfile profile, String fallbackSkinUrl) {
        if (profile == null) {
            return getTextureFromUrl(fallbackSkinUrl);
        }
        return lookup(profile, fallbackSkinUrl).texture;
    }

    public static PlayerSkin.Model getSkinModel(GameProfile profile) {
        return getSkinModel(profile, null);
    }

    public static PlayerSkin.Model getSkinModel(GameProfile profile, String fallbackSkinUrl) {
        return profile == null ? PlayerSkin.Model.WIDE : lookup(profile, fallbackSkinUrl).model;
    }

    // A profile can be completed asynchronously. Never pin its initial default skin.
    private static SkinCacheEntry lookup(GameProfile profile, String fallbackSkinUrl) {
        return lookup(profile, fallbackSkinUrl, net.minecraft.Util.getMillis(),
                owner -> Minecraft.getInstance().getSkinManager().getInsecureSkin(owner),
                SkinCache::getTextureFromUrl);
    }

    static SkinCacheEntry lookup(GameProfile profile, long now, java.util.function.Function<GameProfile, PlayerSkin> resolve) {
        return lookup(profile, null, now, resolve, SkinCache::getTextureFromUrl);
    }

    static SkinCacheEntry lookup(GameProfile profile, long now, java.util.function.Function<GameProfile, PlayerSkin> resolve,
                                 java.util.function.Function<GameProfile, ResourceLocation> fallback) {
        return lookup(profile, null, now, resolve, ignoredUrl -> fallback.apply(profile));
    }

    static SkinCacheEntry lookup(GameProfile profile, String fallbackSkinUrl, long now,
                                 java.util.function.Function<GameProfile, PlayerSkin> resolve,
                                 java.util.function.Function<String, ResourceLocation> urlFallback) {
        String key = getCacheKey(profile);
        SkinCacheEntry entry = cache.get(key);
        String property = isProfileComplete(profile) ? profile.getProperties().get("textures").iterator().next().value() : null;
        String profileUrl = GameProfileHelper.extractSkinUrl(profile);
        String validFallback = org.agmas.pathsrole.util.SkinUrlValidator.isValidSkinTextureUrl(fallbackSkinUrl)
                ? fallbackSkinUrl.trim() : null;
        String effectiveUrl = profileUrl != null ? profileUrl : validFallback;

        if (entry != null && now < entry.retryAt
                && java.util.Objects.equals(property, entry.property)
                && java.util.Objects.equals(effectiveUrl, entry.skinUrl)) {
            return entry;
        }
        PlayerSkin skin = resolve.apply(profile);
        ResourceLocation texture = skin.texture();
        PlayerSkin.Model model = skin.model();
        // A downloaded fallback has no model metadata. Keep checking until the skin manager is ready.
        boolean pending = isDefaultTexture(texture);
        if ((property != null || effectiveUrl != null) && pending) {
            ResourceLocation alternate = urlFallback.apply(effectiveUrl);
            if (alternate != null) {
                texture = alternate;
                String profileModel = GameProfileHelper.extractSkinModel(profile);
                if ("slim".equalsIgnoreCase(profileModel)) {
                    model = PlayerSkin.Model.SLIM;
                } else if ("default".equalsIgnoreCase(profileModel)) {
                    model = PlayerSkin.Model.WIDE;
                }
            }
        }
        boolean nonMojangUrl = effectiveUrl != null && !org.agmas.pathsrole.util.SkinUrlValidator.isValidMojangTextureUrl(effectiveUrl);
        long retry = (property == null && effectiveUrl == null) || (pending && !(nonMojangUrl && !isDefaultTexture(texture)))
                ? now + 250L : Long.MAX_VALUE;
        entry = new SkinCacheEntry(texture, model, property, effectiveUrl, retry);
        cache.put(key, entry);
        return entry;
    }

    public static void updateCache(GameProfile profile) {
        if (isProfileComplete(profile)) {
            invalidate(profile);
            lookup(profile, null);
        }
    }

    private static ResourceLocation getTextureFromUrl(String url) {
        if (!org.agmas.pathsrole.util.SkinUrlValidator.isValidSkinTextureUrl(url)) return null;
        String cleanUrl = url.trim();
        ResourceLocation existing = urlToTexture.get(cleanUrl);
        if (existing != null || failedUrls.contains(cleanUrl) || !downloadingUrls.add(cleanUrl)) return existing;
        int request = generation;
        Minecraft mc = Minecraft.getInstance();
        PlayerSkinImageLoader.downloadSkin(cleanUrl).whenCompleteAsync((image, failure) -> {
            if (generation != request) {
                if (image != null) image.close();
                return;
            }
            downloadingUrls.remove(cleanUrl);
            if (image == null) {
                failedUrls.add(cleanUrl);
                return;
            }
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("pathsrole", "skin_cache_"
                    + UUID.nameUUIDFromBytes(cleanUrl.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            mc.getTextureManager().register(id, new DynamicTexture(image));
            urlToTexture.put(cleanUrl, id);
            if (urlToTexture.size() > 256) {
                ResourceLocation old = urlToTexture.pollFirstEntry().getValue();
                cache.values().removeIf(entry -> old.equals(entry.texture));
                SkinLayers3DIntegration.forget(old);
                mc.getTextureManager().release(old);
            }
        }, mc);
        return null;
    }

    private static boolean isDefaultTexture(ResourceLocation tex) {
        return tex == null || tex.getPath().startsWith("textures/entity/player/");
    }

    public static void invalidate() {
        generation++;
        cache.clear();
        downloadingUrls.clear();
        failedUrls.clear();
        SkinLayers3DIntegration.clearMeshes();
        for (ResourceLocation id : urlToTexture.values()) Minecraft.getInstance().getTextureManager().release(id);
        urlToTexture.clear();
    }

    public static void invalidate(GameProfile profile) {
        if (profile != null) cache.remove(getCacheKey(profile));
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
