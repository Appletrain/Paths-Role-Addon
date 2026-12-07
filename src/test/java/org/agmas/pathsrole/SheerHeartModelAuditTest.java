package org.agmas.pathsrole;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import software.bernie.geckolib.loading.json.FormatVersion;
import software.bernie.geckolib.loading.json.raw.Bone;
import software.bernie.geckolib.loading.json.raw.Cube;
import software.bernie.geckolib.loading.json.raw.FaceUV;
import software.bernie.geckolib.loading.json.raw.MinecraftGeometry;
import software.bernie.geckolib.loading.json.raw.Model;
import software.bernie.geckolib.loading.json.raw.ModelProperties;
import software.bernie.geckolib.loading.json.raw.UVFaces;
import software.bernie.geckolib.loading.json.raw.UVUnion;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 枯萎穿心的 GeckoLib 模型审计：
 * 用 GeckoLib 自己的反序列化器解析 geo 文件，确保进游戏不会因为格式问题加载失败。
 */
class SheerHeartModelAuditTest {

    private static Path projectDir() {
        String prop = System.getProperty("pathsrole.projectDir");
        assertNotNull(prop, "pathsrole.projectDir system property must be set");
        return Path.of(prop);
    }

    private static Model loadModel() throws Exception {
        Path geo = projectDir().resolve("src/main/resources/assets/pathsrole/geo/sheer_heart.geo.json");
        assertTrue(Files.exists(geo), "geo 文件不存在: " + geo);
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(Model.class, Model.deserializer())
                .registerTypeAdapter(MinecraftGeometry.class, MinecraftGeometry.deserializer())
                .registerTypeAdapter(ModelProperties.class, ModelProperties.deserializer())
                .registerTypeAdapter(Bone.class, Bone.deserializer())
                .registerTypeAdapter(Cube.class, Cube.deserializer())
                .registerTypeAdapter(UVUnion.class, UVUnion.deserializer())
                .registerTypeAdapter(UVFaces.class, UVFaces.deserializer())
                .registerTypeAdapter(FaceUV.class, FaceUV.deserializer())
                .create();
        try (Reader reader = Files.newBufferedReader(geo)) {
            return gson.fromJson(reader, Model.class);
        }
    }

    @Test
    void testGeometryLoadsWithGeckoLibDeserializers() throws Exception {
        Model model = loadModel();
        assertNotNull(model);
        assertEquals(FormatVersion.V_1_12_0, model.formatVersion(), "格式版本应为 1.12.0");

        MinecraftGeometry[] geometries = model.minecraftGeometry();
        assertNotNull(geometries);
        assertEquals(1, geometries.length);

        ModelProperties props = geometries[0].modelProperties();
        assertNotNull(props, "description 解析失败");
        assertEquals(128.0, props.textureWidth(), "贴图宽应为 128");
        assertEquals(128.0, props.textureHeight(), "贴图高应为 128");
        assertEquals("geometry.sheer_heart", props.identifier());
    }

    @Test
    void testBoneTreeAndCubeCounts() throws Exception {
        Model model = loadModel();
        Bone[] bones = model.minecraftGeometry()[0].bones();
        assertNotNull(bones);
        assertEquals(18, bones.length, "应为 root + 17 个分组");

        Set<String> names = new HashSet<>();
        for (Bone bone : bones) {
            assertNotNull(bone.name(), "骨骼必须有名字");
            assertTrue(names.add(bone.name()), "骨骼名重复: " + bone.name());
        }
        for (Bone bone : bones) {
            if (bone.parent() != null) {
                assertTrue(names.contains(bone.parent()), "父骨骼不存在: " + bone.parent());
            }
        }

        int cubes = 0;
        for (Bone bone : bones) {
            Cube[] arr = bone.cubes();
            if (arr == null) {
                continue;
            }
            for (Cube cube : arr) {
                cubes++;
                assertNotNull(cube.origin());
                assertNotNull(cube.size());
                assertNotNull(cube.uv(), "cube 缺少 UV");
                UVUnion uv = cube.uv();
                if (uv.isBoxUV()) {
                    assertNotNull(uv.boxUVCoords());
                } else {
                    UVFaces faces = uv.faceUV();
                    assertNotNull(faces);
                    assertNotNull(faces.north());
                    assertNotNull(faces.south());
                    assertNotNull(faces.east());
                    assertNotNull(faces.west());
                    assertNotNull(faces.up());
                    assertNotNull(faces.down());
                }
                for (double v : cube.size()) {
                    assertTrue(v > 0, "cube 尺寸必须为正: " + bone.name());
                }
            }
        }
        // 90 个原方块 + 34 个网格近似块
        assertEquals(124, cubes, "cube 总数应为 124");
    }
}
