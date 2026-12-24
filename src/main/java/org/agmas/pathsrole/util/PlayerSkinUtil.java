package org.agmas.pathsrole.util;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public class PlayerSkinUtil {
    private static final Gson GSON = new Gson();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .build();

    private static final String MOJANG_API = "https://api.mojang.com";
    private static final String SESSION_SERVER = "https://sessionserver.mojang.com";
    private static final String LITTLESKIN_CSL = "https://littleskin.cn/csl/";
    private static final String LITTLESKIN_TEXTURES = "https://littleskin.cn/textures/";
    private static final String BLESSINGSKIN_CSL = "http://skin.prinzeugen.net/";
    private static final String BLESSINGSKIN_TEXTURES = "http://skin.prinzeugen.net/textures/";

    public static UUID getOfflineUUID(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    public static CompletableFuture<UUID> getUUIDFromName(String name) {
        return CompletableFuture.supplyAsync(() -> {
            UUID mojang = fetchMojangUuidSync(name);
            return mojang != null ? mojang : (SkinUrlValidator.isValidPlayerName(name) ? getOfflineUUID(name) : null);
        });
    }

    private static UUID fetchMojangUuidSync(String name) {
        if (!SkinUrlValidator.isValidPlayerName(name)) {
            return null;
        }
        String url = MOJANG_API + "/users/profiles/minecraft/" + name;
        if (!SkinUrlValidator.isValidMojangApiUrl(url)) {
            return null;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(java.time.Duration.ofSeconds(5))
                    .GET().build();
            HttpResponse<InputStream> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() == 200) {
                byte[] bodyBytes = SkinUrlValidator.readBoundedBytes(resp.body(), SkinUrlValidator.MAX_JSON_BYTES);
                if (bodyBytes != null && bodyBytes.length > 0) {
                    JsonObject json = GSON.fromJson(new String(bodyBytes, StandardCharsets.UTF_8), JsonObject.class);
                    if (json != null && json.has("id")) {
                        return uuidFromString(json.get("id").getAsString());
                    }
                }
            } else if (resp.body() != null) {
                resp.body().close();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static CompletableFuture<String> getSkinUrlForName(String name) {
        return CompletableFuture.supplyAsync(() -> {
            if (!SkinUrlValidator.isValidPlayerName(name)) {
                return null;
            }
            UUID mojangUuid = fetchMojangUuidSync(name);
            if (mojangUuid != null) {
                String mojangUrl = getSkinUrl(mojangUuid).join();
                if (mojangUrl != null) {
                    return mojangUrl;
                }
            }
            String lsUrl = fetchCslSkinUrlWithCaseFallback(name, LITTLESKIN_CSL, LITTLESKIN_TEXTURES);
            if (lsUrl != null) {
                return lsUrl;
            }
            return fetchCslSkinUrlWithCaseFallback(name, BLESSINGSKIN_CSL, BLESSINGSKIN_TEXTURES);
        });
    }

    private static String fetchCslSkinUrlWithCaseFallback(String name, String apiBaseUrl, String textureBaseUrl) {
        String url = fetchCslSkinUrlSync(apiBaseUrl + name + ".json", textureBaseUrl);
        if (url != null) {
            return url;
        }
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        if (!lower.equals(name)) {
            return fetchCslSkinUrlSync(apiBaseUrl + lower + ".json", textureBaseUrl);
        }
        return null;
    }

    private static String fetchCslSkinUrlSync(String apiUrl, String textureBaseUrl) {
        if (!SkinUrlValidator.isValidSkinApiUrl(apiUrl)) {
            return null;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .header("User-Agent", "PathsRole/1.1.0")
                    .timeout(java.time.Duration.ofSeconds(5))
                    .GET().build();
            HttpResponse<InputStream> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() == 200) {
                byte[] bodyBytes = SkinUrlValidator.readBoundedBytes(resp.body(), SkinUrlValidator.MAX_JSON_BYTES);
                if (bodyBytes != null && bodyBytes.length > 0) {
                    var skin = PlayerProfileFetcher.parseCslSkin(new String(bodyBytes, StandardCharsets.UTF_8), textureBaseUrl);
                    return skin != null ? skin.url() : null;
                }
            } else if (resp.body() != null) {
                resp.body().close();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static CompletableFuture<String> getSkinUrl(UUID uuid) {
        return CompletableFuture.supplyAsync(() -> {
            if (uuid == null) {
                return null;
            }
            String url = SESSION_SERVER + "/session/minecraft/profile/" + uuid.toString().replace("-", "");
            if (!SkinUrlValidator.isValidMojangApiUrl(url)) {
                return null;
            }
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(java.time.Duration.ofSeconds(5))
                        .GET().build();
                HttpResponse<InputStream> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
                if (resp.statusCode() == 200) {
                    byte[] bodyBytes = SkinUrlValidator.readBoundedBytes(resp.body(), SkinUrlValidator.MAX_JSON_BYTES);
                    if (bodyBytes == null || bodyBytes.length == 0) {
                        return null;
                    }
                    JsonObject json = GSON.fromJson(new String(bodyBytes, StandardCharsets.UTF_8), JsonObject.class);
                    if (json == null || !json.has("properties")) {
                        return null;
                    }
                    var props = json.getAsJsonArray("properties");
                    for (int i = 0; i < props.size(); i++) {
                        JsonObject prop = props.get(i).getAsJsonObject();
                        if ("textures".equals(prop.get("name").getAsString())) {
                            String value = prop.get("value").getAsString();
                            byte[] decoded = java.util.Base64.getDecoder().decode(value);
                            String decodedJson = new String(decoded, StandardCharsets.UTF_8);
                            JsonObject textures = GSON.fromJson(decodedJson, JsonObject.class);
                            JsonObject texObj = textures.getAsJsonObject("textures");
                            if (texObj != null && texObj.has("SKIN")) {
                                String skinUrl = texObj.getAsJsonObject("SKIN").get("url").getAsString();
                                return SkinUrlValidator.isValidSkinTextureUrl(skinUrl) ? skinUrl : null;
                            }
                        }
                    }
                } else if (resp.body() != null) {
                    resp.body().close();
                }
            } catch (Exception ignored) {
            }
            return null;
        });
    }

    public static CompletableFuture<byte[]> downloadSkinBytes(String url) {
        if (!SkinUrlValidator.isValidSkinTextureUrl(url)) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url.trim()))
                        .timeout(java.time.Duration.ofSeconds(10))
                        .GET().build();
                HttpResponse<InputStream> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
                if (resp.statusCode() == 200) {
                    return SkinUrlValidator.readBoundedBytes(resp.body(), SkinUrlValidator.MAX_SKIN_BYTES);
                } else if (resp.body() != null) {
                    resp.body().close();
                }
            } catch (Exception ignored) {
            }
            return null;
        });
    }

    private static UUID uuidFromString(String str) {
        if (str.length() == 32) {
            str = str.substring(0, 8) + "-" + str.substring(8, 12) + "-" + str.substring(12, 16) + "-"
                    + str.substring(16, 20) + "-" + str.substring(20);
        }
        return UUID.fromString(str);
    }

    public static ResourceLocation getSkinTextureId(UUID uuid) {
        return ResourceLocation.fromNamespaceAndPath("pathsrole", "skins/" + uuid.toString());
    }

    public static ResourceLocation getSkinTextureIdFromUrl(String url) {
        String hash = Integer.toHexString(url.hashCode());
        return ResourceLocation.fromNamespaceAndPath("pathsrole", "skins/url_" + hash);
    }
}