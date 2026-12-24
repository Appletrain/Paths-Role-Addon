package org.agmas.pathsrole.client.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import org.agmas.pathsrole.util.SkinUrlValidator;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;

public class PlayerSkinImageLoader {
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(java.time.Duration.ofSeconds(10))
            .build();

    public static CompletableFuture<NativeImage> downloadSkin(String url) {
        if (!SkinUrlValidator.isValidSkinTextureUrl(url)) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url.trim()))
                        .header("User-Agent", "PathsRole/1.1.0")
                        .timeout(java.time.Duration.ofSeconds(10))
                        .GET().build();
                HttpResponse<InputStream> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
                if (resp.statusCode() == 200) {
                    byte[] bytes = SkinUrlValidator.readBoundedBytes(resp.body(), SkinUrlValidator.MAX_SKIN_BYTES);
                    if (bytes != null && bytes.length > 0) {
                        return NativeImage.read(new ByteArrayInputStream(bytes));
                    }
                } else if (resp.body() != null) {
                    resp.body().close();
                }
            } catch (Exception ignored) {
            }
            return null;
        });
    }
}