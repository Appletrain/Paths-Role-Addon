package org.agmas.pathsrole.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;

import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class PlayerProfileFetcher {

    private static final String MOJANG_API_URL = "https://api.mojang.com/users/profiles/minecraft/";
    private static final String SESSION_SERVER_URL = "https://sessionserver.mojang.com/session/minecraft/profile/";
    private static final String LITTLESKIN_CSL_URL = "https://littleskin.cn/csl/";
    private static final String LITTLESKIN_TEXTURE_BASE = "https://littleskin.cn/textures/";
    private static final String BLESSINGSKIN_CSL_URL = "http://skin.prinzeugen.net/";
    private static final String BLESSINGSKIN_TEXTURE_BASE = "http://skin.prinzeugen.net/textures/";
    private static final Map<String, GameProfile> PROFILE_CACHE = com.google.common.cache.CacheBuilder.newBuilder()
            .maximumSize(1024).<String, GameProfile>build().asMap();
    private static final long CACHE_TTL_MS = 300_000;
    private static final long NEGATIVE_CACHE_TTL_MS = 60_000;

    record CslSkin(String url, boolean slim) {}

    public static GameProfile fetchGameProfile(String playerName) {
        if (!SkinUrlValidator.isValidPlayerName(playerName)) {
            return null;
        }
        String lower = playerName.toLowerCase(Locale.ROOT);
        GameProfile cached = PROFILE_CACHE.get(lower);
        if (cached != null && !isExpired(cached)) {
            return cached;
        }

        try {
            GameProfile mojangProfile = fetchMojangProfile(playerName);
            if (mojangProfile != null && GameProfileHelper.extractSkinUrl(mojangProfile) != null) {
                return cacheProfile(lower, mojangProfile);
            }

            GameProfile cslProfile = fetchCslProfile(playerName, LITTLESKIN_CSL_URL, LITTLESKIN_TEXTURE_BASE);
            if (cslProfile != null) {
                return cacheProfile(lower, cslProfile);
            }

            cslProfile = fetchCslProfile(playerName, BLESSINGSKIN_CSL_URL, BLESSINGSKIN_TEXTURE_BASE);
            if (cslProfile != null) {
                return cacheProfile(lower, cslProfile);
            }

            if (mojangProfile != null) {
                return cacheProfile(lower, mojangProfile);
            }
            return createOfflineProfile(playerName, lower);
        } catch (Exception e) {
            return createOfflineProfile(playerName, lower);
        }
    }

    private static GameProfile fetchMojangProfile(String playerName) {
        String uuidJson = fetchUrl(MOJANG_API_URL + playerName);
        if (uuidJson == null || uuidJson.isEmpty()) {
            return null;
        }
        String uuidStr = extractUuidFromJson(uuidJson);
        if (uuidStr == null) {
            return null;
        }
        UUID uuid = parseUuid(uuidStr);
        GameProfile profile = new GameProfile(uuid, playerName);

        String profileJson = fetchUrl(SESSION_SERVER_URL + uuidStr + "?unsigned=false");
        Property textureProperty = parseTexturesProperty(profileJson);
        if (textureProperty != null) {
            profile.getProperties().put("textures", textureProperty);
        }
        return profile;
    }

    private static GameProfile fetchCslProfile(String playerName, String apiBaseUrl, String textureBaseUrl) {
        String cslJson = fetchUrl(apiBaseUrl + playerName + ".json");
        CslSkin skin = parseCslSkin(cslJson, textureBaseUrl);
        if (skin == null) {
            String lower = playerName.toLowerCase(Locale.ROOT);
            if (!lower.equals(playerName)) {
                cslJson = fetchUrl(apiBaseUrl + lower + ".json");
                skin = parseCslSkin(cslJson, textureBaseUrl);
            }
        }
        if (skin == null) {
            return null;
        }
        UUID offlineUuid = getOfflineUUID(playerName);
        Property property = GameProfileHelper.createTexturesProperty(offlineUuid, playerName, skin.url(), skin.slim());
        if (property == null) {
            return null;
        }
        GameProfile profile = new GameProfile(offlineUuid, playerName);
        profile.getProperties().put("textures", property);
        return profile;
    }

    private static GameProfile cacheProfile(String cacheKey, GameProfile profile) {
        profile.getProperties().put("_cached_at",
                new Property("_cached_at", String.valueOf(System.currentTimeMillis()), ""));
        PROFILE_CACHE.put(cacheKey, profile);
        return profile;
    }

    private static UUID getOfflineUUID(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    private static GameProfile createOfflineProfile(String playerName, String cacheKey) {
        UUID offlineUuid = getOfflineUUID(playerName);
        GameProfile profile = new GameProfile(offlineUuid, playerName);
        return cacheProfile(cacheKey, profile);
    }

    private static boolean isExpired(GameProfile profile) {
        if (profile == null) return true;
        if (!profile.getProperties().containsKey("_cached_at")) return true;
        try {
            String ts = profile.getProperties().get("_cached_at").iterator().next().value();
            long ttl = profile.getProperties().containsKey("textures") ? CACHE_TTL_MS : NEGATIVE_CACHE_TTL_MS;
            return System.currentTimeMillis() - Long.parseLong(ts) > ttl;
        } catch (Exception e) {
            return true;
        }
    }

    public static void clearCache() {
        PROFILE_CACHE.clear();
    }

    private static String fetchUrl(String url) {
        if (!SkinUrlValidator.isValidSkinApiUrl(url)) {
            return null;
        }
        HttpURLConnection con = null;
        try {
            URL obj = java.net.URI.create(url).toURL();
            con = (HttpURLConnection) obj.openConnection();
            con.setInstanceFollowRedirects(false);
            con.setRequestMethod("GET");
            con.setRequestProperty("User-Agent", "PathsRole/1.1.0");
            con.setConnectTimeout(5000);
            con.setReadTimeout(5000);

            int responseCode = con.getResponseCode();
            if (responseCode != 200) {
                return null;
            }

            byte[] bytes = SkinUrlValidator.readBoundedBytes(con.getInputStream(), SkinUrlValidator.MAX_JSON_BYTES);
            if (bytes == null) {
                return null;
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        } finally {
            if (con != null) {
                con.disconnect();
            }
        }
    }

    private static String extractUuidFromJson(String json) {
        try {
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            if (!obj.has("id") || !obj.get("id").isJsonPrimitive()) {
                return null;
            }
            String id = obj.get("id").getAsString();
            return id != null && id.length() == 32 ? id : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static UUID parseUuid(String uuidStr) {
        String formatted = uuidStr.substring(0, 8) + "-" +
                uuidStr.substring(8, 12) + "-" +
                uuidStr.substring(12, 16) + "-" +
                uuidStr.substring(16, 20) + "-" +
                uuidStr.substring(20);
        return UUID.fromString(formatted);
    }

    static Property parseTexturesProperty(String profileJson) {
        if (profileJson == null || profileJson.isEmpty()) {
            return null;
        }
        try {
            JsonElement rootEl = JsonParser.parseString(profileJson);
            if (!rootEl.isJsonObject()) {
                return null;
            }
            JsonObject root = rootEl.getAsJsonObject();
            if (!root.has("properties") || !root.get("properties").isJsonArray()) {
                return null;
            }
            JsonArray props = root.getAsJsonArray("properties");
            for (JsonElement el : props) {
                if (!el.isJsonObject()) continue;
                JsonObject prop = el.getAsJsonObject();
                if (!prop.has("name") || !prop.get("name").isJsonPrimitive()) continue;
                if (!"textures".equals(prop.get("name").getAsString())) continue;
                if (!prop.has("value") || !prop.get("value").isJsonPrimitive()) continue;
                String value = prop.get("value").getAsString();
                if (value == null || value.isEmpty()) continue;
                String signature = prop.has("signature") && prop.get("signature").isJsonPrimitive()
                        ? prop.get("signature").getAsString()
                        : null;
                return signature != null && !signature.isEmpty()
                        ? new Property("textures", value, signature)
                        : new Property("textures", value);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    static CslSkin parseCslSkin(String cslJson, String textureBaseUrl) {
        if (cslJson == null || cslJson.isEmpty() || textureBaseUrl == null || textureBaseUrl.isEmpty()) {
            return null;
        }
        try {
            JsonElement rootEl = JsonParser.parseString(cslJson);
            if (!rootEl.isJsonObject()) {
                return null;
            }
            JsonObject root = rootEl.getAsJsonObject();
            if (!root.has("skins") || !root.get("skins").isJsonObject()) {
                return null;
            }
            JsonObject skins = root.getAsJsonObject("skins");
            String hash = extractNonEmptyString(skins, "default");
            boolean slim = false;
            if (hash == null) {
                hash = extractNonEmptyString(skins, "slim");
                if (hash != null) {
                    slim = true;
                }
            }
            if (hash == null) {
                return null;
            }
            String url = textureBaseUrl + hash;
            return SkinUrlValidator.isValidSkinTextureUrl(url) ? new CslSkin(url, slim) : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String extractNonEmptyString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return null;
        }
        String val = obj.get(key).getAsString();
        return val != null && !val.isBlank() ? val.trim() : null;
    }
}