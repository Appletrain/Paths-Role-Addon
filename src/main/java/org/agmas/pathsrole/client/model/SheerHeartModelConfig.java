package org.agmas.pathsrole.client.model;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;
import org.agmas.pathsrole.PathsRoleMod;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 枯萎穿心模型的手动调节配置。
 *
 * <p>文件位置：{@code config/pathsrole/sheer_heart_model.json}
 * <p>改完保存后游戏内 1 秒内自动生效（也可以按 F6 强制重载）。
 */
public final class SheerHeartModelConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Path FILE = FabricLoader.getInstance()
            .getConfigDir().resolve("pathsrole").resolve("sheer_heart_model.json");

    private static SheerHeartModelConfig instance = new SheerHeartModelConfig();
    private static long lastModified = -1L;

    // ===== 可编辑字段 =====

    /** 总开关：false 时使用代码里的默认外观 */
    public boolean enabled = true;

    /** 整体缩放（1.0 = 模型原始大小；默认 0.20 保持旧模型的视觉大小） */
    public double scale = 0.20D;

    /** 整体位移，单位格（x 左右、y 上下、z 前后） */
    public double[] offset = {0.0D, 0.045D, 0.0D};

    /** 整体旋转，单位度：[俯仰 pitch、偏航 yaw、翻滚 roll] */
    public double[] rotation = {0.0D, 0.0D, 0.0D};

    /** true = 一次性隐藏所有网格近似块（34 个 approx_ 开头的骨骼） */
    public boolean hideAllApproximatedMeshes = false;

    /** 单个骨骼的微调，键是骨骼名；缺失的会自动补全 */
    public Map<String, BoneTuning> bones = new LinkedHashMap<>();

    /** 写在文件里的说明，改不改都行 */
    public List<String> help = defaultHelp();

    public static final class BoneTuning {
        public boolean hidden = false;
        public double[] offset = {0.0D, 0.0D, 0.0D};
        public double[] rotation = {0.0D, 0.0D, 0.0D};
        public double[] scale = {1.0D, 1.0D, 1.0D};

        public static BoneTuning of() {
            return new BoneTuning();
        }
    }

    private SheerHeartModelConfig() {
    }

    public static SheerHeartModelConfig get() {
        return instance;
    }

    public static Path file() {
        return FILE;
    }

    private static List<String> defaultHelp() {
        List<String> list = new ArrayList<>();
        list.add("enabled: 总开关，false 时用代码默认外观");
        list.add("scale: 整体缩放，1.0 是模型原始大小，0.20 约等于旧模型大小");
        list.add("offset: [x, y, z] 整体位移，单位格");
        list.add("rotation: [pitch, yaw, roll] 整体旋转，单位度");
        list.add("hideAllApproximatedMeshes: true 会隐藏全部 34 个网格近似块");
        list.add("bones: 按骨骼名微调，每项支持 hidden / offset / rotation / scale");
        list.add("骨骼名可以在本文件的 bones 里看到，例如 hull、skull、approx_lower_armour");
        list.add("改完保存，游戏内约 1 秒自动生效；也可以按 F6 立即重载");
        return list;
    }

    public static void load() {
        try {
            if (!Files.exists(FILE)) {
                instance = new SheerHeartModelConfig();
                save();
                lastModified = Files.getLastModifiedTime(FILE).toMillis();
                return;
            }
            String text = Files.readString(FILE, StandardCharsets.UTF_8);
            SheerHeartModelConfig parsed = GSON.fromJson(text, SheerHeartModelConfig.class);
            if (parsed == null) {
                throw new JsonParseException("空文件");
            }
            parsed.normalize();
            instance = parsed;
            lastModified = Files.getLastModifiedTime(FILE).toMillis();
        } catch (Exception e) {
            PathsRoleMod.LOGGER.warn("[枯萎穿心] 读取模型配置失败，改用默认外观: {}", e.getMessage());
            instance = new SheerHeartModelConfig();
            instance.normalize();
        }
    }

    public static void reload() {
        load();
    }

    public static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(instance), StandardCharsets.UTF_8);
            lastModified = Files.getLastModifiedTime(FILE).toMillis();
        } catch (IOException e) {
            PathsRoleMod.LOGGER.error("[枯萎穿心] 保存模型配置失败", e);
        }
    }

    /** 每秒调用一次：文件被改动就自动重载 */
    public static void tick() {
        try {
            if (!Files.exists(FILE)) {
                return;
            }
            long m = Files.getLastModifiedTime(FILE).toMillis();
            if (m != lastModified) {
                load();
            }
        } catch (IOException ignored) {
        }
    }

    private void normalize() {
        if (offset == null || offset.length != 3) {
            offset = new double[]{0.0D, 0.045D, 0.0D};
        }
        if (rotation == null || rotation.length != 3) {
            rotation = new double[]{0.0D, 0.0D, 0.0D};
        }
        if (bones == null) {
            bones = new LinkedHashMap<>();
        }
        if (help == null) {
            help = defaultHelp();
        }
        for (BoneTuning tuning : bones.values()) {
            if (tuning.offset == null || tuning.offset.length != 3) {
                tuning.offset = new double[]{0.0D, 0.0D, 0.0D};
            }
            if (tuning.rotation == null || tuning.rotation.length != 3) {
                tuning.rotation = new double[]{0.0D, 0.0D, 0.0D};
            }
            if (tuning.scale == null || tuning.scale.length != 3) {
                tuning.scale = new double[]{1.0D, 1.0D, 1.0D};
            }
        }
    }

    /** 给模型里出现的骨骼自动补一条配置（第一次渲染时写入文件） */
    public void ensureBones(BakedGeoModel model) {
        boolean added = false;
        Deque<GeoBone> stack = new ArrayDeque<>(model.topLevelBones());
        while (!stack.isEmpty()) {
            GeoBone bone = stack.pop();
            stack.addAll(bone.getChildBones());
            if (!bones.containsKey(bone.getName())) {
                bones.put(bone.getName(), BoneTuning.of());
                added = true;
            }
        }
        if (added) {
            save();
        }
    }

    public BoneTuning bone(String name) {
        return bones.get(name);
    }
}
