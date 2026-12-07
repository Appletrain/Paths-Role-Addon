package org.agmas.pathsrole.content.entity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;
import org.agmas.pathsrole.PathsRoleMod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 花花玩偶的爆炸总开关。
 *
 * <p>默认关闭：关闭时玩偶只是装饰物，点它只会膨胀、放提示词、第 42 次响一声并把点击者击退两格后恢复原样可重新触发，
 * 不会破坏任何方块、不会传送玩家、不会炸人，也不会产生延迟击杀等对局影响。
 *
 * <p>保存在 {@code config/pathsrole/flower_doll.json}，重启后保持。
 */
public final class FlowerDollConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance()
            .getConfigDir().resolve("pathsrole").resolve("flower_doll.json");

    private static boolean explosionsEnabled = false;

    private FlowerDollConfig() {
    }

    public static boolean isExplosionsEnabled() {
        return explosionsEnabled;
    }

    public static void setExplosionsEnabled(boolean enabled) {
        explosionsEnabled = enabled;
        save();
    }

    public static void load() {
        try {
            if (!Files.exists(FILE)) {
                save();
                return;
            }
            String text = Files.readString(FILE, StandardCharsets.UTF_8);
            JsonObject obj = GSON.fromJson(text, JsonObject.class);
            if (obj != null && obj.has("explosionsEnabled")) {
                explosionsEnabled = obj.get("explosionsEnabled").getAsBoolean();
            }
        } catch (Exception e) {
            // 配置损坏时回到安全值：关闭
            explosionsEnabled = false;
            PathsRoleMod.LOGGER.warn("[花花玩偶] 读取配置失败，已回退为「爆炸关闭」: {}", e.getMessage());
        }
    }

    private static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            JsonObject obj = new JsonObject();
            obj.addProperty("explosionsEnabled", explosionsEnabled);
            Files.writeString(FILE, GSON.toJson(obj), StandardCharsets.UTF_8);
        } catch (IOException e) {
            PathsRoleMod.LOGGER.error("[花花玩偶] 保存配置失败", e);
        }
    }
}
