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

    record SkinCacheEntry(ResourceLocation texture, PlayerSkin.Model model, String property, long retryAt) {}

    public static ResourceLocation getSkinTexture(GameProfile profile) {
        return profile == null ? null : lookup(profile).texture;
    }

    public static PlayerSkin.Model getSkinModel(GameProfile profile) {
        return profile == null ? PlayerSkin.Model.WIDE : lookup(profile).model;
    }

    // A profile can be completed asynchronously. Never pin its initial default skin.
    private static SkinCacheEntry lookup(GameProfile profile) {
        return lookup(profile, net.minecraft.Util.getMillis(),
                owner -> Minecraft.getInstance().getSkinManager().getInsecureSkin(owner));
    }

    static SkinCacheEntry lookup(GameProfile profile, long now, java.util.function.Function<GameProfile, PlayerSkin> resolve) {
        return lookup(profile, now, resolve, SkinCache::getTextureFromProfileUrl);
    }

    static SkinCacheEntry lookup(GameProfile profile, long now, java.util.function.Function<GameProfile, PlayerSkin> resolve,
                                 java.util.function.Function<GameProfile, ResourceLocation> fallback) {
        String key = getCacheKey(profile);
        SkinCacheEntry entry = cache.get(key);
        String property = isProfileComplete(profile) ? profile.getProperties().get("textures").iterator().next().value() : null;
        if (entry != null && now < entry.retryAt && java.util.Objects.equals(property, entry.property)) return entry;
        PlayerSkin skin = resolve.apply(profile);
        ResourceLocation texture = skin.texture();
        // A downloaded fallback has no model metadata. Keep checking until the skin manager is ready.
        boolean pending = isDefaultTexture(texture);
        if (property != null && pending) {
            ResourceLocation alternate = fallback.apply(profile);
            if (alternate != null) texture = alternate;
        }
        long retry = property == null || pending ? now + 250L : Long.MAX_VALUE;
        entry = new SkinCacheEntry(texture, skin.model(), property, retry);
        cache.put(key, entry);
        return entry;
    }

    public static void updateCache(GameProfile profile) {
        if (isProfileComplete(profile)) {
            invalidate(profile);
            lookup(profile);
        }
    }

    private static ResourceLocation getTextureFromProfileUrl(GameProfile profile) {
        String url = GameProfileHelper.extractSkinUrl(profile);
        if (!org.agmas.pathsrole.util.SkinUrlValidator.isValidMojangTextureUrl(url)) return null;
        ResourceLocation existing = urlToTexture.get(url);
        if (existing != null || failedUrls.contains(url) || !downloadingUrls.add(url)) return existing;
        int request = generation;
        Minecraft mc = Minecraft.getInstance();
        PlayerSkinImageLoader.downloadSkin(url).whenCompleteAsync((image, failure) -> {
            if (generation != request) {
                if (image != null) image.close();
                return;
            }
            downloadingUrls.remove(url);
            if (image == null) {
                failedUrls.add(url);
                return;
            }
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("pathsrole", "skin_cache_"
                    + UUID.nameUUIDFromBytes(url.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            mc.getTextureManager().register(id, new DynamicTexture(image));
            urlToTexture.put(url, id);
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
