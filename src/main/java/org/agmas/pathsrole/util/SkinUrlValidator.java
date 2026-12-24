package org.agmas.pathsrole.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 皮肤与正版档案外部 HTTP 请求的 SSRF 白名单与响应大小上限守护。
 */
public final class SkinUrlValidator {

    public static final int MAX_SKIN_BYTES = 65_536;
    public static final int MAX_JSON_BYTES = 65_536;

    private static final String TEXTURE_HOST = "textures.minecraft.net";
    private static final String MOJANG_API_HOST = "api.mojang.com";
    private static final String SESSION_SERVER_HOST = "sessionserver.mojang.com";
    private static final String LITTLESKIN_HOST = "littleskin.cn";
    private static final String BLESSINGSKIN_HOST = "skin.prinzeugen.net";
    private static final Pattern TEXTURE_PATH_PATTERN = Pattern.compile("^/texture/[A-Za-z0-9_-]{16,128}$");
    private static final Pattern CSL_TEXTURE_PATH_PATTERN = Pattern.compile("^/textures/[0-9A-Fa-f]{16,128}$");
    private static final Pattern LITTLESKIN_API_PATH_PATTERN = Pattern.compile("^/csl/[A-Za-z0-9_]{1,16}\\.json$");
    private static final Pattern BLESSINGSKIN_API_PATH_PATTERN = Pattern.compile("^/[A-Za-z0-9_]{1,16}\\.json$");
    private static final Pattern PLAYER_NAME_PATTERN = Pattern.compile("^[A-Za-z0-9_]{1,16}$");

    private SkinUrlValidator() {
    }

    public static boolean isValidPlayerName(String name) {
        return name != null && PLAYER_NAME_PATTERN.matcher(name).matches();
    }

    public static boolean isValidMojangTextureUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty() || rawUrl.length() > 256) {
            return false;
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme();
            if (scheme == null) {
                return false;
            }
            String lowerScheme = scheme.toLowerCase(Locale.ROOT);
            if (!"http".equals(lowerScheme) && !"https".equals(lowerScheme)) {
                return false;
            }
            if (uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                return false;
            }
            if (uri.getPort() != -1) {
                return false;
            }
            String host = uri.getHost();
            if (host == null || !TEXTURE_HOST.equalsIgnoreCase(host)) {
                return false;
            }
            String path = uri.getRawPath();
            return path != null && TEXTURE_PATH_PATTERN.matcher(path).matches();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static boolean isValidMojangApiUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty() || rawUrl.length() > 256) {
            return false;
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme();
            if (!"https".equalsIgnoreCase(scheme)) {
                return false;
            }
            if (uri.getRawUserInfo() != null || uri.getRawFragment() != null || uri.getPort() != -1) {
                return false;
            }
            String host = uri.getHost();
            if (host == null) {
                return false;
            }
            return MOJANG_API_HOST.equalsIgnoreCase(host) || SESSION_SERVER_HOST.equalsIgnoreCase(host);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * 允许的皮肤纹理 URL 白名单：Mojang 官方纹理站 + 服务端配置的受控第三方皮肤站（LittleSkin / BlessingSkin）。
     */
    public static boolean isValidSkinTextureUrl(String rawUrl) {
        if (isValidMojangTextureUrl(rawUrl)) {
            return true;
        }
        if (rawUrl == null || rawUrl.isEmpty() || rawUrl.length() > 256) {
            return false;
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme();
            if (scheme == null || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getPort() != -1) {
                return false;
            }
            String lowerScheme = scheme.toLowerCase(Locale.ROOT);
            String host = uri.getHost();
            String path = uri.getRawPath();
            if (host == null || path == null || !CSL_TEXTURE_PATH_PATTERN.matcher(path).matches()) {
                return false;
            }
            if (LITTLESKIN_HOST.equalsIgnoreCase(host)) {
                return "https".equals(lowerScheme);
            }
            if (BLESSINGSKIN_HOST.equalsIgnoreCase(host)) {
                return "https".equals(lowerScheme) || "http".equals(lowerScheme);
            }
            return false;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * 允许的皮肤查询 API 白名单：Mojang API + LittleSkin / BlessingSkin CSL 接口。
     */
    public static boolean isValidSkinApiUrl(String rawUrl) {
        if (isValidMojangApiUrl(rawUrl)) {
            return true;
        }
        if (rawUrl == null || rawUrl.isEmpty() || rawUrl.length() > 256) {
            return false;
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme();
            if (scheme == null || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getPort() != -1) {
                return false;
            }
            String lowerScheme = scheme.toLowerCase(Locale.ROOT);
            String host = uri.getHost();
            String path = uri.getRawPath();
            if (host == null || path == null) {
                return false;
            }
            if (LITTLESKIN_HOST.equalsIgnoreCase(host)) {
                return "https".equals(lowerScheme) && LITTLESKIN_API_PATH_PATTERN.matcher(path).matches();
            }
            if (BLESSINGSKIN_HOST.equalsIgnoreCase(host)) {
                return ("https".equals(lowerScheme) || "http".equals(lowerScheme))
                        && BLESSINGSKIN_API_PATH_PATTERN.matcher(path).matches();
            }
            return false;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static byte[] readBoundedBytes(InputStream in, int maxBytes) throws IOException {
        if (in == null || maxBytes <= 0) {
            return null;
        }
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(maxBytes, 8192))) {
            byte[] buf = new byte[4096];
            int total = 0;
            int read;
            while ((read = stream.read(buf)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("Response exceeds maximum allowed size of " + maxBytes + " bytes");
                }
                out.write(buf, 0, read);
            }
            return out.toByteArray();
        }
    }
}
