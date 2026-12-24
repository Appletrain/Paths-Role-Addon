package org.agmas.pathsrole.client.renderer;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.agmas.pathsrole.util.PlayerSkinUtil;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Preview textures owned by the crafting screen. Only the client thread mutates these maps. */
public class SkinTextureManager {
    private static final int MAX_CACHED_TEXTURES = 64;
    private static final LinkedHashMap<ResourceLocation, DynamicTexture> loadedTextures = new LinkedHashMap<>();
    private static final Map<String, CompletableFuture<ResourceLocation>> loadingTextures = new java.util.HashMap<>();
    private static final Map<String, Boolean> triedSkins = com.google.common.cache.CacheBuilder.newBuilder()
            .maximumSize(512).<String, Boolean>build().asMap();
    private static final Map<String, ResourceLocation> nameCache = com.google.common.cache.CacheBuilder.newBuilder()
            .maximumSize(512).<String, ResourceLocation>build().asMap();
    private static int generation;

    public static CompletableFuture<ResourceLocation> loadSkinForPlayer(String playerName) {
        return loadSkinForPlayer(playerName, null);
    }

    public static CompletableFuture<ResourceLocation> loadSkinForPlayer(String playerName, String skinUrl) {
        if (playerName == null || playerName.isEmpty()) return CompletableFuture.completedFuture(null);
        boolean explicit = skinUrl != null && !skinUrl.isEmpty();
        if (explicit && !org.agmas.pathsrole.util.SkinUrlValidator.isValidSkinTextureUrl(skinUrl)) {
            return CompletableFuture.completedFuture(null);
        }
        Minecraft mc = Minecraft.getInstance();
        String name = playerName.toLowerCase(Locale.ROOT);
        String key = explicit ? skinUrl : name;
        if (triedSkins.containsKey(key)) return CompletableFuture.completedFuture(nameCache.get(key));
        var pending = loadingTextures.get(key);
        if (pending != null) return pending;
        int request = generation;
        CompletableFuture<ResourceLocation> result = explicit
                ? load(PlayerSkinUtil.getSkinTextureIdFromUrl(skinUrl), CompletableFuture.completedFuture(skinUrl), request, mc)
                : PlayerSkinUtil.getSkinUrlForName(playerName).thenComposeAsync(resolvedUrl -> {
                    if (generation != request || resolvedUrl == null) return CompletableFuture.completedFuture(null);
                    ResourceLocation id = PlayerSkinUtil.getSkinTextureIdFromUrl(resolvedUrl);
                    if (loadedTextures.containsKey(id)) return CompletableFuture.completedFuture(id);
                    return load(id, CompletableFuture.completedFuture(resolvedUrl), request, mc);
                }, mc);
        var future = result.handleAsync((texture, error) -> {
            if (generation != request) return null;
            if (texture == null && !explicit) {
                texture = SkinCache.getSkinTexture(new GameProfile(PlayerSkinUtil.getOfflineUUID(playerName), playerName));
            }
            triedSkins.put(key, true);
            if (texture != null) {
                nameCache.put(key, texture);
                nameCache.put(name, texture);
            }
            return texture;
        }, mc);
        loadingTextures.put(key, future);
        future.whenComplete((texture, error) -> loadingTextures.remove(key, future));
        return future;
    }

    private static CompletableFuture<ResourceLocation> load(ResourceLocation id, CompletableFuture<String> url,
                                                             int request, Minecraft mc) {
        if (loadedTextures.containsKey(id)) return CompletableFuture.completedFuture(id);
        return url.thenCompose(link -> link == null ? CompletableFuture.<NativeImage>completedFuture(null)
                        : PlayerSkinImageLoader.downloadSkin(link))
                .thenApplyAsync(image -> {
                    if (image == null) return null;
                    if (request != generation) {
                        image.close();
                        return null;
                    }
                    registerTexture(id, image);
                    return id;
                }, mc);
    }

    public static boolean isTextureLoaded(ResourceLocation texId) {
        return loadedTextures.containsKey(texId);
    }

    public static boolean hasTriedSkin(String name) {
        return name == null || name.isEmpty() || triedSkins.containsKey(name.toLowerCase(Locale.ROOT));
    }

    public static ResourceLocation getCachedTexture(String name) {
        if (name == null || name.isEmpty()) return null;
        return nameCache.get(name.toLowerCase(Locale.ROOT));
    }

    public static void clearTriedSkin(String name) {
        if (name == null || name.isEmpty()) return;
        String lower = name.toLowerCase(Locale.ROOT);
        triedSkins.remove(lower);
        loadingTextures.remove(lower);
        nameCache.remove(lower);
    }

    public static void registerTexture(ResourceLocation texId, NativeImage image) {
        if (image == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (loadedTextures.containsKey(texId)) {
            image.close();
            return;
        }
        DynamicTexture texture = new DynamicTexture(image);
        mc.getTextureManager().register(texId, texture);
        loadedTextures.put(texId, texture);
        if (loadedTextures.size() > MAX_CACHED_TEXTURES) releaseTexture(loadedTextures.firstEntry().getKey());
    }

    public static void cleanupByPlayerName(String playerName) {
        clearTriedSkin(playerName);
    }

    public static void releaseTexture(ResourceLocation texId) {
        if (texId == null || loadedTextures.remove(texId) == null) return;
        nameCache.entrySet().removeIf(entry -> {
            if (!texId.equals(entry.getValue())) return false;
            triedSkins.remove(entry.getKey());
            return true;
        });
        Minecraft.getInstance().getTextureManager().release(texId);
    }

    public static void clear() {
        generation++;
        loadingTextures.clear();
        triedSkins.clear();
        nameCache.clear();
        for (ResourceLocation id : loadedTextures.keySet()) Minecraft.getInstance().getTextureManager().release(id);
        loadedTextures.clear();
    }
}