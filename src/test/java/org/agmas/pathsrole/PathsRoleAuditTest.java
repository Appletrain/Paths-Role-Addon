package org.agmas.pathsrole;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.agmas.pathsrole.util.SkinUrlValidator;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class PathsRoleAuditTest {

    private static Path getProjectDir() {
        String prop = System.getProperty("pathsrole.projectDir");
        assertNotNull(prop, "pathsrole.projectDir system property must be set");
        return Path.of(prop);
    }

    private static Path getCompiledMainRoot() throws URISyntaxException {
        URL marker = SkinUrlValidator.class.getProtectionDomain().getCodeSource().getLocation();
        assertNotNull(marker, "Compiled main output root should be resolvable");
        return Path.of(marker.toURI());
    }

    @Test
    void roleEquipmentUsesTheReclaimableInitialItemPath() throws IOException {
        Path root = getProjectDir().resolve("src/main/java/org/agmas/pathsrole");
        String roles = Files.readString(root.resolve("init/ModRoles.java"));
        for (String item : List.of("TMMItems.REVOLVER", "ModItems.REIMU_GOHEI",
                "ModItems.REIMU_SPELL_CARD", "ModItems.BAN_LIST", "ModItems.BEGGING_BOWL")) {
            assertTrue(roles.contains(item + ".getDefaultInstance()"), item);
        }
        for (String path : List.of("the_hunt/bountyhunter/BountyHunterEvents.java",
                "equilibrium/reimu/ReimuEvents.java", "nihility/shion/ShionEvents.java")) {
            String hooks = Files.readString(root.resolve("game/roles/paths").resolve(path));
            int start = hooks.indexOf("void onAssigned(");
            assertTrue(start >= 0);
            assertFalse(hooks.substring(start, hooks.indexOf("\n    }", start)).contains("player.addItem("), path);
        }
    }

    @Test
    void bountyHunterUnlocksNightVisionWithInstinct() throws IOException {
        String source = Files.readString(getProjectDir().resolve("src/main/java/org/agmas/pathsrole/init/ModRoles.java"));
        int start = source.indexOf("registered(PathsroleComponents.BOUNTY_HUNTER_PLAYER_KEY)");
        assertTrue(start > 0);
        assertTrue(source.substring(start, source.indexOf(';', start)).contains(".setCanUseInstinctAndNightVision(true)"));
    }

    @Test
    void testSkinUrlValidatorBlocksSsrfAndOversizedResponses() throws IOException {
        assertTrue(SkinUrlValidator.isValidPlayerName("Steve_123"));
        assertFalse(SkinUrlValidator.isValidPlayerName(""));
        assertFalse(SkinUrlValidator.isValidPlayerName("../etc/passwd"));
        assertFalse(SkinUrlValidator.isValidPlayerName("TooLongPlayerName123"));

        assertTrue(SkinUrlValidator.isValidMojangTextureUrl(
                "http://textures.minecraft.net/texture/0123456789abcdef0123456789abcdef"));
        assertTrue(SkinUrlValidator.isValidMojangTextureUrl(
                "https://textures.minecraft.net/texture/abcdef0123456789abcdef0123456789"));

        assertFalse(SkinUrlValidator.isValidMojangTextureUrl("http://127.0.0.1/texture/0123456789abcdef"));
        assertFalse(SkinUrlValidator.isValidMojangTextureUrl("http://169.254.169.254/latest/meta-data/"));
        assertFalse(SkinUrlValidator.isValidMojangTextureUrl("https://localhost/texture/0123456789abcdef"));
        assertFalse(SkinUrlValidator.isValidMojangTextureUrl(
                "https://textures.minecraft.net:8080/texture/0123456789abcdef"));
        assertFalse(SkinUrlValidator.isValidMojangTextureUrl(
                "https://user@textures.minecraft.net/texture/0123456789abcdef"));
        assertFalse(SkinUrlValidator.isValidMojangTextureUrl(
                "https://textures.minecraft.net/texture/0123456789abcdef?redirect=1"));
        assertFalse(SkinUrlValidator.isValidMojangTextureUrl(
                "https://textures.minecraft.net/texture/../admin"));
        assertFalse(SkinUrlValidator.isValidMojangTextureUrl("file:///etc/passwd"));
        assertFalse(SkinUrlValidator.isValidMojangTextureUrl(
                "https://evil.example.com/texture/0123456789abcdef"));

        assertTrue(SkinUrlValidator.isValidMojangApiUrl(
                "https://api.mojang.com/users/profiles/minecraft/Notch"));
        assertTrue(SkinUrlValidator.isValidMojangApiUrl(
                "https://sessionserver.mojang.com/session/minecraft/profile/069a79f444e94726a5befca90e38aaf5"));
        assertFalse(SkinUrlValidator.isValidMojangApiUrl(
                "http://api.mojang.com/users/profiles/minecraft/Notch"));
        assertFalse(SkinUrlValidator.isValidMojangApiUrl(
                "https://api.mojang.com:8443/users/profiles/minecraft/Notch"));
        assertFalse(SkinUrlValidator.isValidMojangApiUrl("https://127.0.0.1/session"));

        byte[] smallPayload = new byte[1024];
        byte[] readOk = SkinUrlValidator.readBoundedBytes(new ByteArrayInputStream(smallPayload), SkinUrlValidator.MAX_SKIN_BYTES);
        assertNotNull(readOk);
        assertEquals(1024, readOk.length);

        byte[] oversizedPayload = new byte[SkinUrlValidator.MAX_SKIN_BYTES + 1];
        assertThrows(IOException.class, () -> SkinUrlValidator.readBoundedBytes(
                new ByteArrayInputStream(oversizedPayload), SkinUrlValidator.MAX_SKIN_BYTES));
    }

    @Test
    void testDedicatedServerBytecodeIsolation() throws Exception {
        Path mainRoot = getCompiledMainRoot();
        assertTrue(Files.isDirectory(mainRoot), "Main classes directory should exist: " + mainRoot);

        List<String> violations = new ArrayList<>();
        List<String> forbiddenTokens = List.of(
                "net/minecraft/client/",
                "com/mojang/blaze3d/",
                "org/lwjgl/",
                "io/wifi/starrailexpress/client/",
                "org/agmas/pathsrole/client/",
                "java/awt/"
        );

        try (Stream<Path> walk = Files.walk(mainRoot)) {
            walk.filter(p -> p.toString().endsWith(".class")).forEach(classFile -> {
                String rel = mainRoot.relativize(classFile).toString().replace('\\', '/');
                if (rel.startsWith("org/agmas/pathsrole/client/")
                        || rel.startsWith("org/agmas/pathsrole/mixin/client/")
                        || rel.startsWith("org/agmas/pathsrole/input/")
                        || rel.equals("org/agmas/pathsrole/PathsRoleModClient.class")
                        || rel.startsWith("org/agmas/pathsrole/PathsRoleModClient$")) {
                    return;
                }
                try {
                    for (String utf : extractConstantPoolUtf8(classFile)) {
                        for (String forbidden : forbiddenTokens) {
                            if (utf.contains(forbidden)) {
                                violations.add(rel + " -> " + utf);
                            }
                        }
                    }
                } catch (IOException e) {
                    violations.add(rel + " -> failed to parse class file: " + e.getMessage());
                }
            });
        }

        assertTrue(violations.isEmpty(),
                "Server/common classes must not reference client-only or java.awt classes:\n"
                        + String.join("\n", violations));
    }

    @Test
    void testMixinConfigsAndResourcesIntegrity() throws Exception {
        Path projectDir = getProjectDir();
        Path resRoot = projectDir.resolve("src/main/resources");
        Path mainRoot = getCompiledMainRoot();

        assertFalse(Files.exists(projectDir.resolve("src/main/java/org/agmas/noellesroles")),
                "Foreign org.agmas.noellesroles source package must be removed");

        JsonObject fabricMod = JsonParser.parseString(
                Files.readString(resRoot.resolve("fabric.mod.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        String iconPath = fabricMod.get("icon").getAsString();
        assertTrue(Files.isRegularFile(resRoot.resolve(fabricMod.get("accessWidener").getAsString())));
        assertTrue(Files.isRegularFile(resRoot.resolve(iconPath)), "Mod icon must exist: " + iconPath);
        assertFalse(fabricMod.has("custom") && fabricMod.getAsJsonObject("custom").has("cardinal-components"),
                "Permanent player CCA entries must be removed after SparseRoleSlotKey migration");

        // 零 Mixin 契约：正式模组不注册任何 mixin 配置，主类常量池也不得引用 Mixin 注解。
        // 团子玩法原本的 13 个 Mixin 已全部改用上游 5.1.0 API
        // （InventoryRules / PlayerRuleEvents / RoleBehaviorEvents / CollisionRules / ClientRoleController /
        //   PlayerPoseRenderRegistry.AFTER_SETUP / UseItemCallback）。
        assertFalse(fabricMod.has("mixins"));
        assertEquals(">=2.2.0", fabricMod.getAsJsonObject("depends").get("habitrain_core").getAsString());
        var providers = fabricMod.getAsJsonObject("entrypoints").getAsJsonArray("sre:role_bootstrap");
        assertEquals(1, providers.size());
        assertTrue(Files.isRegularFile(mainRoot.resolve(providers.get(0).getAsString().replace('.', '/') + ".class")));
        try (var classes = Files.walk(mainRoot)) {
            for (Path file : classes.filter(path -> path.toString().endsWith(".class")).toList()) {
                for (String name : extractConstantPoolUtf8(file)) {
                    assertFalse(name.contains("com/cowboymod/") || name.contains("com/habi/roleport/")
                            || name.contains("org/spongepowered/asm/mixin/Mixin"), () -> file + " -> " + name);
                }
            }
        }

        JsonObject sounds = JsonParser.parseString(
                Files.readString(resRoot.resolve("assets/pathsrole/sounds.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(sounds.has("sheer_heart_step"));
        assertTrue(sounds.has("sheer_heart_bomb"));
        for (Map.Entry<String, JsonElement> entry : sounds.entrySet()) {
            JsonObject eventObj = entry.getValue().getAsJsonObject();
            for (JsonElement soundEl : eventObj.getAsJsonArray("sounds")) {
                if (soundEl.isJsonObject()) {
                    JsonObject soundObj = soundEl.getAsJsonObject();
                    if (soundObj.has("type") && "event".equals(soundObj.get("type").getAsString())) {
                        continue;
                    }
                    String soundName = soundObj.get("name").getAsString();
                    verifyLocalSoundExists(resRoot, soundName);
                } else {
                    verifyLocalSoundExists(resRoot, soundEl.getAsString());
                }
            }
        }
    }

    @Test
    void testLangFilesValidAndAlignedWithGameplayDecisions() throws IOException {
        Path resRoot = getProjectDir().resolve("src/main/resources");
        JsonObject zh = JsonParser.parseString(
                Files.readString(resRoot.resolve("assets/pathsrole/lang/zh_cn.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject en = JsonParser.parseString(
                Files.readString(resRoot.resolve("assets/pathsrole/lang/en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();

        String zhKiraDesc = zh.get("star.role.pathsrole.kira.desc").getAsString();
        String enKiraDesc = en.get("star.role.pathsrole.kira.desc").getAsString();
        assertTrue(zhKiraDesc.contains("30秒") && !zhKiraDesc.contains("3分钟"));
        assertTrue(enKiraDesc.contains("30 seconds") && !enKiraDesc.contains("3 minutes"));

        String zhKiraInfo = zh.get("info.screen.roleid.pathsrole.kira").getAsString();
        String enKiraInfo = en.get("info.screen.roleid.pathsrole.kira").getAsString();
        assertTrue(zhKiraInfo.contains("30秒") && !zhKiraInfo.contains("3分钟"));
        assertTrue(enKiraInfo.contains("30 seconds") && !enKiraInfo.contains("3 minutes"));

        for (String key : List.of("star.role.pathsrole.kira.desc", "info.screen.roleid.pathsrole.kira",
                "info.screen.roleid.kira", "role.pathsrole.kira.intro")) {
            assertTrue(zh.get(key).getAsString().contains("奖励 40 金币/人，冷却 10 秒"), key);
            assertTrue(en.get(key).getAsString().contains("+40 coins reward, 10s cooldown"), key);
        }

        String zhShionDetail = zh.get("role.pathsrole.shion.detail").getAsString();
        String enShionDetail = en.get("role.pathsrole.shion.detail").getAsString();
        assertTrue(zhShionDetail.contains("60 秒") && zhShionDetail.contains("4 格")
                && !zhShionDetail.contains("40秒") && !zhShionDetail.contains("40 秒"));
        assertTrue(enShionDetail.contains("60s") && enShionDetail.contains("4 blocks") && !enShionDetail.contains("40s"));

        String zhPigDetail = zh.get("role.pathsrole.pig.detail").getAsString();
        String enPigDetail = en.get("role.pathsrole.pig.detail").getAsString();
        assertTrue(zhPigDetail.contains("1块猪排") && !zhPigDetail.contains("三块猪排"));
        assertTrue(enPigDetail.contains("1 porkchop") && !enPigDetail.contains("3 porkchops"));

        assertTrue(zh.has("item.pathsrole.speed_cookie"));
        assertTrue(en.has("item.pathsrole.speed_cookie"));
        assertTrue(zh.has("hud.pathsrole.kira.bites_remaining"));
        assertTrue(en.has("hud.pathsrole.kira.bites_remaining"));
        assertTrue(zh.has("hud.pathsrole.kira.bites_used"));
        assertTrue(en.has("hud.pathsrole.kira.bites_used"));
    }

    @Test
    void rewardsAndImmunitiesUseSharedEvents() throws Exception {
        var symbols = extractConstantPoolUtf8(getCompiledMainRoot().resolve("org/agmas/pathsrole/PathsRules.class"));
        for (String event : List.of("MODIFY_QUEST_REWARD", "BEFORE_GUN_FIRE", "MODIFY_BALANCE_MUTATION",
                "DUEL", "DEVOUR", "CUPID_LINK", "OOB_FORCE_KILL")) assertTrue(symbols.contains(event), event);
        assertFalse(symbols.contains("addToBalance"));
    }

    @Test
    void josukeUsesStandardRevivalWithoutDuplicateEffects() throws IOException, URISyntaxException {
        Path roles = getCompiledMainRoot().resolve("org/agmas/pathsrole/game/roles/paths/abundance/josuke");
        var handler = extractConstantPoolUtf8(roles.resolve("JosukeSkillHandler.class"));
        assertTrue(handler.contains("io/wifi/starrailexpress/game/GameUtils"));
        assertTrue(handler.contains("revivePlayer"));
        for (String symbol : List.of("BEFORE_REVIVE", "AFTER_REVIVE", "setGameMode", "recordPlayerRevival",
                "io/wifi/starrailexpress/compat/TrainVoicePlugin", "java/lang/reflect/Method")) {
            assertFalse(handler.contains(symbol), symbol);
        }
    }

    @Test
    void kiraAndJosukeNeverRemoveSharedSilenceEffects() throws IOException, URISyntaxException {
        Path root = getCompiledMainRoot().resolve("org/agmas/pathsrole");
        for (String path : List.of("network/PacketHandler.class",
                "game/roles/paths/elation/kira/KiraPlayerComponent.class")) {
            assertFalse(extractConstantPoolUtf8(root.resolve(path)).contains("VOICE_SILENCE"), path);
        }
    }

    @Test
    void pigDimensionsOnlyLowerEyeHeight() throws Exception {
        var symbols = extractConstantPoolUtf8(getCompiledMainRoot().resolve("org/agmas/pathsrole/PathsRules.class"));
        assertTrue(symbols.contains("DIMENSIONS"));
        assertTrue(symbols.contains("net/minecraft/world/entity/EntityType"));
        assertTrue(symbols.contains("PIG"));
        assertTrue(symbols.contains("withEyeHeight"));
        assertFalse(symbols.contains("scale"));
    }

    @Test
    void testPigComponentImplementsClientTickingAndRestoresFormOnRevert() throws Exception {
        Class<?> pigCompClass = Class.forName(
                "org.agmas.pathsrole.game.roles.paths.abundance.pig.PigPlayerComponent",
                false,
                PathsRoleAuditTest.class.getClassLoader());
        boolean hasClientTick = java.util.Arrays.stream(pigCompClass.getInterfaces())
                .anyMatch(i -> i.getName().equals("org.ladysnake.cca.api.v3.component.tick.ClientTickingComponent"));
        assertTrue(hasClientTick, "PigPlayerComponent should implement ClientTickingComponent to keep eye height synced");

        Path pigEventsClassFile = getCompiledMainRoot()
                .resolve("org/agmas/pathsrole/game/roles/paths/abundance/pig/PigEvents.class");
        assertTrue(Files.isRegularFile(pigEventsClassFile), "Missing PigEvents.class");
        List<String> utf8 = extractConstantPoolUtf8(pigEventsClassFile);
        assertTrue(utf8.contains("restorePigFormAndState"),
                "PigEvents must restore pig form and state when reverting rejected role changes");
        assertTrue(utf8.contains("setPigForm"),
                "PigEvents must re-enable pig form on PigPlayerComponent");
        assertTrue(utf8.contains("onRemoveRole"),
                "PigEvents must clean up rejected role components before restoring pig form");
    }

    @Test
    void testPigSurvivalWinAndSleepSkillFollowUpstreamMechanics() throws Exception {
        Path projectDir = getProjectDir();
        Path mainRoot = getCompiledMainRoot();
        Path pigCompClass = mainRoot.resolve("org/agmas/pathsrole/game/roles/paths/abundance/pig/PigPlayerComponent.class");
        Path pigEventsClass = mainRoot.resolve("org/agmas/pathsrole/game/roles/paths/abundance/pig/PigEvents.class");
        Path modRolesClass = mainRoot.resolve("org/agmas/pathsrole/init/ModRoles.class");
        Path rendererClass = mainRoot.resolve("org/agmas/pathsrole/client/PigFormRenderer.class");

        // 存活到最后即胜利：仅通过 CustomWinnerRole.didPlayerWin 给猪自己补胜利，不改 WinStatus/不挡其他阵营
        String modRolesSource = Files.readString(
                projectDir.resolve("src/main/java/org/agmas/pathsrole/init/ModRoles.java"));
        assertTrue(modRolesSource.contains("new CustomWinnerRole(PIG_ID, 0xFFFFB4B4, false, false"));
        assertTrue(modRolesSource.contains("public boolean didPlayerWin(ServerPlayer player, boolean original, GameUtils.WinStatus winStatus)"));
        // PIG 的匿名子类必须继承 CustomWinnerRole 并覆写 didPlayerWin（读取组件胜利标记）
        boolean pigUsesCustomWinnerRole = false;
        try (var classes = Files.list(mainRoot.resolve("org/agmas/pathsrole/init"))) {
            for (Path classFile : classes.filter(path -> {
                String name = path.getFileName().toString();
                return name.startsWith("ModRoles$") && name.endsWith(".class");
            }).toList()) {
                List<String> anonymous = extractConstantPoolUtf8(classFile);
                if (anonymous.contains("io/wifi/starrailexpress/api/CustomWinnerRole")
                        && anonymous.contains("didPlayerWin")
                        && anonymous.contains("hasWinTriggered")
                        && anonymous.stream().anyMatch(symbol -> symbol.contains("paths/abundance/pig/PigPlayerComponent"))) {
                    pigUsesCustomWinnerRole = true;
                }
            }
        }
        assertTrue(pigUsesCustomWinnerRole,
                "PIG must be a CustomWinnerRole whose didPlayerWin reads the pig component win flag");
        List<String> roles = extractConstantPoolUtf8(modRolesClass);
        for (String symbol : List.of("pig_sleep", "skill.pathsrole.pig.sleep", "useSleepSkill",
                "cooldownSeconds")) {
            assertTrue(roles.contains(symbol), "ModRoles missing " + symbol);
        }
        assertTrue(roles.stream().anyMatch(symbol -> symbol.contains("message.pathsrole.pig.sleep_locked")),
                "ModRoles missing message.pathsrole.pig.sleep_locked");

        List<String> pigComp = extractConstantPoolUtf8(pigCompClass);
        for (String symbol : List.of("hasWinTriggered", "markWinTriggered", "persistentWinTriggered",
                "resetRoundState", "SLEEP_DURATION_TICKS", "SleepTask", "timer", "isSleeping",
                "isSleepLanded", "SleepLanded", "startSleep", "cancelSleeping", "tickSleep",
                "enforcePigTaskWhitelist", "isPigTaskRestricted",
                "isAllowedPigTaskName")) {
            assertTrue(pigComp.stream().anyMatch(value -> value.contains(symbol)),
                    "PigPlayerComponent missing " + symbol);
        }
        String pigCompSource = Files.readString(
                projectDir.resolve("src/main/java/org/agmas/pathsrole/game/roles/paths/abundance/pig/PigPlayerComponent.java"));
        assertTrue(pigCompSource.contains("SLEEP_DURATION_TICKS = 40 * 20"),
                "Pig sleep duration must be 40 seconds (800 ticks)");
        assertTrue(pigCompSource.contains("!sp.onGround() && !sp.isPassenger()"),
                "Pig sleep must wait until landing on the ground before counting down");

        List<String> pigEvents = extractConstantPoolUtf8(pigEventsClass);
        for (String symbol : List.of("OnGameEnd", "ALLOW_DAMAGE", "AllowPlayerDeath", "BEFORE_KILL",
                "LOCK_TRAVEL", "INPUT_FROZEN", "LOCK_INVENTORY", "IMMUNE_TO_MELEE",
                "allowDeath", "allowDeathByKiller", "afterShieldAllowDeath", "afterShieldAllowDeathByKiller",
                "useSleepSkill", "isSleepingPig", "isSleepLandedPig", "markWinTriggered", "cancelSleeping",
                "sleep_no_feed", "FELL_OUT_OF_TRAIN", "LOOSE_END", "SleepTask",
                "ALLOW_MINIGAME", "MODIFY_TASK_WEIGHT", "isPigTaskRestricted", "isAllowedPigTaskName",
                "PIG_ALLOWED_TASK_NAMES")) {
            assertTrue(pigEvents.stream().anyMatch(value -> value.contains(symbol)),
                    "PigEvents missing " + symbol);
        }
        // 丰饶猪任务只能从上游 QuestEvents 收口：权重白名单 + 禁小游戏轮换 + 服务端兜底清理
        String pigEventsSource = Files.readString(
                projectDir.resolve("src/main/java/org/agmas/pathsrole/game/roles/paths/abundance/pig/PigEvents.java"));
        assertTrue(pigEventsSource.contains("Set.of(\"SLEEP\", \"EAT\", \"DRINK\")"),
                "Pig task whitelist must only contain SLEEP/EAT/DRINK");
        assertTrue(pigEventsSource.contains("QuestEvents.ALLOW_MINIGAME.register(player -> !isPigTaskRestricted(player));"),
                "Pigs must never receive minigame rotation tasks");
        assertTrue(pigEventsSource.contains("QuestEvents.MODIFY_TASK_WEIGHT.register((player, task, current) ->"),
                "Non-whitelisted pig tasks (including DLC task full ids) must be zero-weighted");
        assertTrue(pigEventsSource.contains("isPigTaskRestricted(player) && !isAllowedPigTaskName(task) ? 0F : current"),
                "Pig weight filter must zero every task outside the whitelist");
        assertTrue(pigCompSource.contains("enforcePigTaskWhitelist();"),
                "PigPlayerComponent must sweep leaked tasks every server tick");
        assertTrue(pigCompSource.contains("taskComp.generateTask();")
                        && pigCompSource.contains("PigEvents.isAllowedPigTaskName(replacement.getType().name())"),
                "Pig fallback replacement must use the public generateTask() and re-check the whitelist");

        // 睡觉动画必须使用腿/头字段且保留原基准变换
        List<String> renderer = extractConstantPoolUtf8(rendererClass);
        for (String symbol : List.of("isSleepLanded", "SLEEP_LEG_SPLAY_RAD", "SLEEP_DROP_PX",
                "SLEEP_HEAD_PITCH_RAD", "rightFrontLeg", "leftFrontLeg", "rightHindLeg",
                "leftHindLeg", "PigFormOffsets", "SLEEP_ZZZ_HEIGHT", "SLEEP_ZZZ_FORWARD",
                "PigSleepZzzRenderer")) {
            assertTrue(renderer.stream().anyMatch(value -> value.contains(symbol)),
                    "PigFormRenderer missing " + symbol);
        }
        String rendererSource = Files.readString(
                projectDir.resolve("src/main/java/org/agmas/pathsrole/client/PigFormRenderer.java"));
        assertTrue(rendererSource.contains("comp.isSleepLanded()"),
                "PigFormRenderer must only show the lying pose after landing");
        // 睡姿必须按 PigModel 几何：前腿向前 90°（-π/2）、后腿向后 90°（+π/2），整体下沉 6px 让肚皮贴地
        assertTrue(rendererSource.contains("SLEEP_LEG_SPLAY_RAD = (float) (Math.PI / 2.0)"),
                "Sleep pose legs must splay out 90 degrees");
        assertTrue(rendererSource.contains("pm.rightFrontLeg.xRot = Mth.lerp(s, pm.rightFrontLeg.xRot, -SLEEP_LEG_SPLAY_RAD);"));
        assertTrue(rendererSource.contains("pm.leftFrontLeg.xRot = Mth.lerp(s, pm.leftFrontLeg.xRot, -SLEEP_LEG_SPLAY_RAD);"));
        assertTrue(rendererSource.contains("pm.rightHindLeg.xRot = Mth.lerp(s, pm.rightHindLeg.xRot, SLEEP_LEG_SPLAY_RAD);"));
        assertTrue(rendererSource.contains("pm.leftHindLeg.xRot = Mth.lerp(s, pm.leftHindLeg.xRot, SLEEP_LEG_SPLAY_RAD);"));
        assertTrue(rendererSource.contains("SLEEP_DROP_PX = 6.0F"),
                "Sleeping belly (y=18) must drop 6 model pixels onto the ground (y=24)");
        assertTrue(rendererSource.contains("PigSleepZzzRenderer.render(player.getUUID(), poseStack, bufferSource, packedLight, g,"),
                "Sleeping pig must render the GeckoLib ZZZ from the sleeping pose path");
        assertFalse(rendererSource.contains("drawInBatch"),
                "Font.drawInBatch ZZZ was invisible in-game; must use GeckoLib geometry");
        for (String baseline : List.of("poseStack.scale(bodyScale, bodyScale, bodyScale);",
                "poseStack.mulPose(Axis.XP.rotationDegrees(180));",
                "poseStack.translate(0, -1.4, 0);",
                "PigFormOffsets.invertBodyX", "PigFormOffsets.invertHeadX")) {
            assertTrue(rendererSource.contains(baseline), "PigFormRenderer baseline changed: " + baseline);
        }
        String accessWidener = Files.readString(projectDir.resolve("src/main/resources/pathsrole.accesswidener"));
        for (String field : List.of("head", "body", "rightHindLeg", "leftHindLeg", "rightFrontLeg", "leftFrontLeg")) {
            assertTrue(accessWidener.contains("QuadrupedModel " + field + " "),
                    "pathsrole.accesswidener missing QuadrupedModel " + field);
        }

        JsonObject pigJson = JsonParser.parseString(Files.readString(
                projectDir.resolve("src/main/resources/data/pathsrole/sre_roles/pig.json"),
                StandardCharsets.UTF_8)).getAsJsonObject();
        var skills = pigJson.getAsJsonArray("skills");
        assertEquals(3, skills.size(), "pig.json must keep fly/charge and add sleep in the same skill line");
        boolean foundSleepSkill = false;
        for (JsonElement element : skills) {
            JsonObject skill = element.getAsJsonObject();
            assertEquals("primary_g", skill.get("slot").getAsString());
            if ("pathsrole:pig_sleep".equals(skill.get("handler").getAsString())) {
                foundSleepSkill = true;
                assertEquals(1200, skill.get("cooldown_ticks").getAsInt());
                assertEquals(-1, skill.get("initial_charges").getAsInt());
                assertTrue(skill.get("show_on_hud").getAsBoolean());
            }
        }
        assertTrue(foundSleepSkill, "pig.json missing pathsrole:pig_sleep");

        Path langRoot = projectDir.resolve("src/main/resources/assets/pathsrole/lang");
        JsonObject zh = JsonParser.parseString(Files.readString(langRoot.resolve("zh_cn.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject en = JsonParser.parseString(Files.readString(langRoot.resolve("en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        for (String key : List.of("role.pathsrole.pig.detail", "announcement.star.goals.pathsrole.pig",
                "info.screen.roleid.pathsrole.pig", "info.screen.roleid.pig",
                "announcement.star.goals.pig", "role.pathsrole.pig.intro")) {
            assertTrue(zh.get(key).getAsString().contains("存活到最后"), key);
            assertTrue(en.get(key).getAsString().toLowerCase().contains("surviving to the end"), key);
        }
        for (String key : List.of("skill.pathsrole.pig.sleep", "message.pathsrole.pig.sleep_no_task",
                "message.pathsrole.pig.sleep_already",
                "message.pathsrole.pig.sleep_locked", "message.pathsrole.pig.sleep_no_feed")) {
            assertTrue(zh.has(key) && en.has(key), "missing lang key " + key);
        }
        String zhDetail = zh.get("role.pathsrole.pig.detail").getAsString();
        String enDetail = en.get("role.pathsrole.pig.detail").getAsString();
        assertTrue(zhDetail.contains("40秒") && zhDetail.contains("60秒") && zhDetail.contains("不限制护盾层数")
                        && zhDetail.contains("未满5层") && zhDetail.contains("落地"),
                "zh pig detail must describe the unrestricted 40s ground-landing sleep with a 5-layer shield cap");
        assertTrue(enDetail.contains("40s") && enDetail.contains("60s") && enDetail.contains("no shield-layer restriction")
                        && enDetail.contains("below 5 layers") && enDetail.contains("ground"),
                "en pig detail must describe the unrestricted 40s ground-landing sleep with a 5-layer shield cap");
        assertFalse(zhDetail.contains("睡30秒"), "zh pig detail still mentions 30s sleep");
        assertFalse(enDetail.contains("sleep for 30s"), "en pig detail still mentions 30s sleep");
    }

    @Test
    void testPigOutlineSuppressionAndGeckoLibSleepZzz() throws Exception {
        Path projectDir = getProjectDir();
        Path javaRoot = projectDir.resolve("src/main/java");
        Path resRoot = projectDir.resolve("src/main/resources");
        Path mainRoot = getCompiledMainRoot();

        // 1) 常驻蓝描边：客户端走上游 ClientRoleController.glow 短路，服务端走 RoleVisibilityService HIDE
        List<String> controller = extractConstantPoolUtf8(
                mainRoot.resolve("org/agmas/pathsrole/client/PigClientController.class"));
        for (String symbol : List.of("glow", "isInPigForm", "PIG_PLAYER_KEY", "ClientRoleController")) {
            assertTrue(controller.stream().anyMatch(value -> value.contains(symbol)),
                    "PigClientController missing " + symbol);
        }
        String controllerSource = Files.readString(
                javaRoot.resolve("org/agmas/pathsrole/client/PigClientController.java"));
        assertTrue(controllerSource.contains("public Boolean glow(Entity entity)"),
                "Pig glow must be decided through ClientRoleController.glow");
        assertTrue(controllerSource.contains("comp.isInPigForm() ? Boolean.FALSE : null"),
                "Pig form must force shouldEntityAppearGlowing to false and pass through otherwise");
        assertTrue(Files.readString(javaRoot.resolve("org/agmas/pathsrole/PathsRoleModClient.java"))
                        .contains("context.registerController(PathsRoleMod.id(\"pig_client\")"),
                "PigClientController must be registered in the SRE client bootstrap");

        String visibilitySource = Files.readString(
                javaRoot.resolve("org/agmas/pathsrole/game/roles/paths/abundance/pig/PigInstinctVisibility.java"));
        assertTrue(visibilitySource.contains("PROVIDER_PRIORITY = 100"),
                "Pig instinct HIDE must outrank upstream COLOR providers");
        assertTrue(visibilitySource.contains("ModRoles.PIG_ID.equals(targetRole.identifier())")
                        && visibilitySource.contains("InstinctOverride.hide()"),
                "Server must mark pig targets instinct-hidden");
        assertTrue(Files.readString(javaRoot.resolve("org/agmas/pathsrole/PathsRules.java"))
                        .contains("pig.PigInstinctVisibility.register();"),
                "PigInstinctVisibility must be registered from PathsRules");

        // 2) 头顶 ZZZ 改用 GeckoLib：资源齐全、动画循环、走实体阶段可 flush 的 RenderType
        Path geoPath = resRoot.resolve("assets/pathsrole/geo/entity/pig_sleep_zzz.geo.json");
        Path animPath = resRoot.resolve("assets/pathsrole/animations/entity/pig_sleep_zzz.animation.json");
        Path texturePath = resRoot.resolve("assets/pathsrole/textures/entity/pig_sleep_zzz.png");
        assertTrue(Files.isRegularFile(geoPath) && Files.isRegularFile(animPath) && Files.isRegularFile(texturePath),
                "GeckoLib ZZZ geo/animation/texture resources must exist");
        assertTrue(Files.size(texturePath) > 0, "ZZZ texture must not be empty");

        JsonObject geo = JsonParser.parseString(Files.readString(geoPath, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject geometry = geo.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        assertEquals("geometry.pig_sleep_zzz",
                geometry.getAsJsonObject("description").get("identifier").getAsString());
        var bones = geometry.getAsJsonArray("bones");
        int zBones = 0;
        int cubes = 0;
        for (JsonElement el : bones) {
            JsonObject bone = el.getAsJsonObject();
            String name = bone.get("name").getAsString();
            if (name.equals("z1") || name.equals("z2") || name.equals("z3")) {
                zBones++;
                assertEquals("zzz_root", bone.get("parent").getAsString());
                assertTrue(bone.getAsJsonArray("cubes").size() >= 6,
                        "Each voxel Z needs a top bar, bottom bar and diagonal steps");
                cubes += bone.getAsJsonArray("cubes").size();
            }
        }
        assertEquals(3, zBones, "ZZZ model must contain three separately animated Z bones");
        assertTrue(cubes >= 18, "ZZZ model must be built from voxel geometry");

        JsonObject anim = JsonParser.parseString(Files.readString(animPath, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject floating = anim.getAsJsonObject("animations").getAsJsonObject("float");
        assertTrue(floating.get("loop").getAsBoolean(), "ZZZ float animation must loop");
        assertEquals(2.0, floating.get("animation_length").getAsDouble());
        for (String boneName : List.of("z1", "z2", "z3")) {
            JsonObject boneAnim = floating.getAsJsonObject("bones").getAsJsonObject(boneName);
            assertTrue(boneAnim.has("position") && boneAnim.has("scale") && boneAnim.has("rotation"),
                    "ZZZ bone " + boneName + " must float, pulse and wobble");
        }

        List<String> zzz = extractConstantPoolUtf8(
                mainRoot.resolve("org/agmas/pathsrole/client/PigSleepZzzRenderer.class"));
        for (String symbol : List.of("GeoObjectRenderer", "RawAnimation", "entityTranslucent",
                "cameraOrientation", "withScale", "pig_sleep_zzz", "float")) {
            assertTrue(zzz.stream().anyMatch(value -> value.contains(symbol)),
                    "PigSleepZzzRenderer missing " + symbol);
        }
        List<String> zzzAnimatable = extractConstantPoolUtf8(
                mainRoot.resolve("org/agmas/pathsrole/client/PigSleepZzzRenderer$Zzz.class"));
        assertTrue(zzzAnimatable.stream().anyMatch(value -> value.contains("AnimationController")),
                "Each ZZZ needs its own GeckoLib AnimationController");
        List<String> zzzModel = extractConstantPoolUtf8(
                mainRoot.resolve("org/agmas/pathsrole/client/PigSleepZzzRenderer$ZzzModel.class"));
        assertTrue(zzzModel.stream().anyMatch(value -> value.contains("GeoModel")),
                "ZZZ model must be a GeoModel with geo/texture/animation resources");
        String zzzSource = Files.readString(javaRoot.resolve("org/agmas/pathsrole/client/PigSleepZzzRenderer.java"));
        assertTrue(zzzSource.contains("RawAnimation.begin().thenLoop(\"float\")"),
                "ZZZ must play the GeckoLib float loop animation");
        assertTrue(zzzSource.contains("renderer.render(poseStack, zzz, bufferSource, renderType, consumer, packedLight, partialTick);"),
                "ZZZ must be drawn through GeoObjectRenderer into the entity-stage buffer");
        assertTrue(Files.readString(resRoot.resolve("fabric.mod.json"), StandardCharsets.UTF_8)
                .contains("\"geckolib\""), "GeckoLib dependency must stay declared");
    }

    @Test
    void testPigDoorKickLeavesDoorsClosable() throws Exception {
        Path projectDir = getProjectDir();
        Path javaRoot = projectDir.resolve("src/main/java");
        Path mainRoot = getCompiledMainRoot();

        // 丰饶猪冲撞复刻上游撞门，但撞开后只保留普通开门状态：
        // 每次 blast() 之后必须清掉「永久撬开」标记，门仍可被正常关闭与自动关门。
        List<String> kicker = extractConstantPoolUtf8(
                mainRoot.resolve("org/agmas/pathsrole/game/roles/paths/abundance/pig/PigDoorKicker.class"));
        for (String symbol : List.of("kickOpenNearbyDoors", "breakOpenSmallDoor", "blast", "setBlasted",
                "resetForNewRound", "isBlasted", "sync", "DangoUpstream")) {
            assertTrue(kicker.stream().anyMatch(value -> value.contains(symbol)),
                    "PigDoorKicker missing " + symbol);
        }
        String kickerSource = Files.readString(
                javaRoot.resolve("org/agmas/pathsrole/game/roles/paths/abundance/pig/PigDoorKicker.java"));
        assertTrue(kickerSource.contains("clearPermanentBlasted(member);"),
                "Every small door blasted open by the pig kick must lose its permanent blasted mark");
        assertTrue(kickerSource.contains("DangoUpstream.invokeUpstream(door, \"setBlasted\", false);"),
                "Door blasted flag must be cleared through the public upstream bridge");
        assertTrue(kickerSource.contains("DangoUpstream.invokeUpstream(door, \"sync\");"),
                "Cleared blasted flag must be synced to clients");
        assertTrue(kickerSource.contains("clearPermanentBlasted(be);"),
                "Ticket gates must also lose their blasted flag after being kicked open");
        assertTrue(kickerSource.contains("DangoUpstream.invokeUpstream(be, \"resetForNewRound\");"),
                "Ticket gates are reset via upstream resetForNewRound");
        assertFalse(kickerSource.contains(".setAccessible("),
                "Pig door kicker must stay inside the reflection gate");
    }

    @Test
    void testFlowerDollResetsAfterEasterEggAndSupportsRepeatedCycles() {
        int clicks = 0;
        for (int cycle = 0; cycle < 2; cycle++) {
            for (int expected = 1; expected < org.agmas.pathsrole.content.block.FlowerDollBlockEntity.EASTER_CLICK_COUNT; expected++) {
                var step = org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computeClickStep(clicks, false);
                assertEquals(expected, step.triggeredClick());
                assertEquals(expected, step.nextClickCount());
                assertFalse(step.startCountdown());
                assertFalse(step.resetAfterEaster());
                clicks = step.nextClickCount();
            }

            var easterStep = org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computeClickStep(clicks, false);
            assertEquals(org.agmas.pathsrole.content.block.FlowerDollBlockEntity.EASTER_CLICK_COUNT, easterStep.triggeredClick());
            assertEquals(0, easterStep.nextClickCount(), "Click count must reset to 0 after easter egg");
            assertFalse(easterStep.startCountdown());
            assertTrue(easterStep.resetAfterEaster());
            clicks = easterStep.nextClickCount();
        }

        // Legacy world save recovery: already-stuck clickCount >= 42 resets on next click
        var legacyStep = org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computeClickStep(50, false);
        assertTrue(legacyStep.triggeredClick() >= org.agmas.pathsrole.content.block.FlowerDollBlockEntity.EASTER_CLICK_COUNT);
        assertEquals(0, legacyStep.nextClickCount());
        assertTrue(legacyStep.resetAfterEaster());

        // Explosion mode still starts countdown at 40 clicks without resetting
        var preExplode = org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computeClickStep(38, true);
        assertEquals(39, preExplode.nextClickCount());
        assertFalse(preExplode.startCountdown());
        var explode = org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computeClickStep(39, true);
        assertEquals(40, explode.nextClickCount());
        assertTrue(explode.startCountdown());
    }

    @Test
    void testFlowerDollPuffScaleAndContinuousSquashAnimation() {
        // Puff scale grows monotonically from 1.0x up to 4.0x (> 2x old 1.84x max) and returns to 1.0x at 0
        assertEquals(1.0f, org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computePuffScale(0), 1e-5f);
        float prevPuff = 1.0f;
        for (int c = 1; c <= org.agmas.pathsrole.content.block.FlowerDollBlockEntity.MAX_PUFF_CLICKS; c++) {
            float puff = org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computePuffScale(c);
            assertTrue(puff > prevPuff, "Puff scale should strictly increase at click " + c);
            prevPuff = puff;
        }
        assertEquals(4.0f, prevPuff, 1e-5f);
        assertTrue(prevPuff >= 1.84f * 2.0f, "Max puff scale must be at least 2x the previous 1.84x cap");
        assertEquals(4.0f, org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computePuffScale(99), 1e-5f);

        // Squash animation matches PlayerDoll/SREPlush exponential rebound and is C0 continuous across ticks
        double squash = 1.0;
        for (int tick = 0; tick < 5; tick++) {
            float startOfTick = org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computeSquashFactor(squash, 0.0f);
            float midOfTick = org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computeSquashFactor(squash, 0.5f);
            float endOfTick = org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computeSquashFactor(squash, 1.0f);
            assertTrue(startOfTick >= midOfTick && midOfTick >= endOfTick,
                    "Squash must monotonically rebound within each tick without sawtooth reversal");

            double nextSquash = org.agmas.pathsrole.content.block.FlowerDollBlockEntity.decaySquash(squash);
            if (nextSquash > 0.0) {
                float nextStart = org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computeSquashFactor(nextSquash, 0.0f);
                assertEquals(endOfTick, nextStart, 1e-5f,
                        "End of tick " + tick + " must match start of tick " + (tick + 1) + " seamlessly");
            }
            squash = nextSquash;
        }
        assertEquals(0.0, squash, 1e-9, "Squash should decay to 0 cleanly");
        assertEquals(0.0f, org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computeSquashFactor(0.0, 0.5f), 1e-6f);
        assertEquals(0.0f, org.agmas.pathsrole.content.block.FlowerDollBlockEntity.computeSquashFactor(Double.NaN, 0.5f), 1e-6f);
    }

    @Test
    void dangoDefaultsToSpecialNeutralUntilClaimed() throws IOException {
        String roles = Files.readString(getProjectDir().resolve("src/main/java/org/agmas/pathsrole/init/ModRoles.java"));
        int start = roles.indexOf("public static final SRERole DANGO");
        int end = roles.indexOf("public static void bindCommittedRoles", start);
        assertTrue(start > 0 && end > start, "DANGO role block should be discoverable");
        String block = roles.substring(start, end);

        int innocentStart = block.indexOf("public boolean isInnocent()");
        assertTrue(innocentStart > 0);
        String innocentBody = block.substring(innocentStart, block.indexOf('}', innocentStart));
        assertTrue(innocentBody.contains("dangoIsCivilianFaction()"));
        assertFalse(innocentBody.contains("dangoIsUndefinedFaction()"),
                "unclaimed dango must not be classified as innocent/civilian");

        int neutralStart = block.indexOf("public boolean isNeutrals()");
        assertTrue(neutralStart > 0);
        String neutralBody = block.substring(neutralStart, block.indexOf('}', neutralStart));
        assertTrue(neutralBody.contains("dangoIsUndefinedFaction()"),
                "unclaimed dango must be classified as special neutral");

        int survivingStart = block.indexOf("public boolean canIncreaseSurvivingInnocents()");
        assertTrue(survivingStart > 0);
        String survivingBody = block.substring(survivingStart, block.indexOf('}', survivingStart));
        assertTrue(survivingBody.contains("dangoIsCivilianFaction()"));
        assertFalse(survivingBody.contains("dangoIsUndefinedFaction()"),
                "unclaimed dango must not count as a surviving innocent");

        String json = Files.readString(getProjectDir().resolve("src/main/resources/data/pathsrole/sre_roles/dango.json"));
        assertTrue(json.contains("\"faction\": \"starrailexpress:loose_end\""));
    }

    @Test
    void dangoDownedIsolationInstinctBountyPickupAndCollisionAudit() throws IOException {
        Path root = getProjectDir().resolve("src/main/java/org/agmas/pathsrole");
        String clientRules = Files.readString(root.resolve("client/DangoClientIsolationRules.java"));
        assertTrue(clientRules.contains("ClientReceiveMessageEvents.ALLOW_GAME.register"),
                "downed dango must block server/system messages such as join messages");
        assertTrue(clientRules.contains("CommonHudRenderCallback"),
                "downed dango must gate common HUD callbacks such as MurderTimeHud");
        assertTrue(clientRules.contains("currentBroadcastMessage"),
                "downed dango must clear the broadcast banner buffer");
        assertTrue(clientRules.contains("HudVisibilityGate.Layer.CHAT")
                && clientRules.contains("HudVisibilityGate.Layer.INSTINCT")
                && clientRules.contains("HudVisibilityGate.Layer.TIMER"));

        String instinct = Files.readString(root.resolve(
                "game/roles/paths/abundance/dango/DangoInstinctVisibility.java"));
        assertTrue(instinct.contains("PURE_KILLER_INSTINCT_COLOR = 0xFFFF0000"));
        assertTrue(instinct.contains("NEUTRAL_FOR_KILLER_INSTINCT_COLOR = 0xFFFFC800"));
        assertTrue(instinct.contains("followsPureKillerFaction()"));
        String pathsRules = Files.readString(root.resolve("PathsRules.java"));
        assertTrue(pathsRules.contains("DangoInstinctVisibility.register();"));

        String settlement = Files.readString(root.resolve(
                "game/roles/paths/abundance/dango/DangoKillSettlement.java"));
        assertTrue(settlement.contains("DANGO_KILL_REWARD = 5"));
        assertTrue(settlement.contains("eventGift + DANGO_KILL_REWARD"));
        assertFalse(settlement.contains("\"getMoneyPerKill\""),
                "dango kill bounty must not depend on the global moneyPerKill value");
        assertFalse(settlement.contains("\"executionTarget\", killer, victim"));

        String component = Files.readString(root.resolve(
                "game/roles/paths/abundance/dango/DangoPlayerComponent.java"));
        assertTrue(component.contains("public boolean canPickUpAsFactionMember"));
        assertTrue(component.contains("followsNeutralForKillerFaction"));
        assertTrue(component.contains("if (!canPickUpAsFactionMember(holder)) return false;"));

        String events = Files.readString(root.resolve(
                "game/roles/paths/abundance/dango/DangoEvents.java"));
        assertTrue(events.contains("comp.getPhase() == DangoPlayerComponent.PHASE_READY && comp.canPickUpAsFactionMember(actor)"));
        assertTrue(events.contains("CollisionRules.cantPushableBy.add"));
        assertTrue(events.contains("isCarriedOrHeldDangoEntity"));
        assertTrue(events.contains("phase == DangoPlayerComponent.PHASE_CARRIED || phase == DangoPlayerComponent.PHASE_HELD"));
        assertTrue(events.contains("isNonSolidDangoEntity"),
                "knife/shield READY form must also be non-solid to avoid snagging feet");
        assertTrue(events.contains("phase == DangoPlayerComponent.PHASE_READY\n                || phase == DangoPlayerComponent.PHASE_CARRIED\n                || phase == DangoPlayerComponent.PHASE_HELD"));
        assertTrue(events.contains("CollisionRules.cantPushableBy.add(CollisionRules.cacheable((Entity entity) -> isNonSolidDangoEntity(entity)))"));
        // 上游 EntityMixin#canCollideWith 先问 CanCollideWith.ENTITY，再问 CanCollideWith.PLAYER（PlayerMountainHandler
        // 会在该层直接 pushApart，绕开 CollisionRules 与 noPhysics）：必须像 CarryEntityRuntime 一样在 ENTITY 层返回 FALSE
        assertTrue(events.contains("CanCollideWith.ENTITY.register((self, other) ->"),
                "Dango non-solid phases must short-circuit CanCollideWith.ENTITY before PlayerMountainHandler pushes apart");
        assertTrue(events.contains("? TrueFalseResult.FALSE : TrueFalseResult.PASS);"),
                "Dango non-solid pair must return FALSE from CanCollideWith.ENTITY");
        // 变成刀/盾/开锁器后（READY/HELD/CARRIED）由上游 SILENT_STEPS 静音脚步
        assertTrue(events.contains("PlayerRuleEvents.SILENT_STEPS.register(DangoEvents::isNonSolidDangoEntity);"),
                "Dango non-solid phases must register upstream SILENT_STEPS to silence footsteps");

        assertTrue(settlement.contains("boolean killerEligible = killerRole.canEarnKillerCoinAwardsFromKills();"),
                "dango kill bounty must only be paid to killers that originally earn kill rewards");
        assertTrue(settlement.contains("boolean shouldPay = killerEligible;"));
        assertTrue(settlement.contains("if (killerEligible && mode != null)"));
        assertFalse(settlement.contains("boolean shouldPay = true;"),
                "dango kill bounty must never fail open to non-killer factions");

        // 团子误杀惩罚已取消：只保留对无辜者的纯豁免（不掉枪、不清空理智、不触发小脑处死、不计小脑次数）
        assertFalse(Files.exists(root.resolve(
                        "game/roles/paths/abundance/dango/DangoGunDropPenalty.java")),
                "dango gun drop penalty must be removed");
        String exemption = Files.readString(root.resolve(
                "game/roles/paths/abundance/dango/DangoInnocentExemption.java"));
        assertTrue(exemption.contains("public static boolean isInnocentDowningScenario"),
                "dango exemption scenario must be decidable on its own");
        assertTrue(exemption.contains("public static boolean shouldSuppressUpstreamGunDrop"));
        assertFalse(exemption.contains("setMood"),
                "dango exemption must not empty the shooter's sanity");
        assertFalse(exemption.contains("setPickUpDelay"),
                "dango exemption must not lock the dropped gun pickup");
        assertTrue(exemption.contains("suppressExternalCerebellumRecord"));
        assertTrue(exemption.contains("takeLastXiaoNaoVictim"),
                "dango exemption must filter the western_cowboy small-brain pending victim record");
        assertTrue(events.contains("DangoInnocentExemption.shouldSuppressUpstreamGunDrop(gunner, dangoPlayer)"));
        assertFalse(events.contains("scheduleForShot"),
                "gun shot entry may only suppress the upstream drop, never schedule a penalty");
        assertFalse(settlement.contains("scheduleForDowning"),
                "dango downing settlement must not apply any gun drop penalty");
        assertTrue(settlement.contains("boolean dangoInnocentExemption = DangoInnocentExemption.isInnocentDowningScenario(killer, victim);"));
        assertTrue(settlement.contains("if (!dangoInnocentExemption) {"),
                "dango exemption must skip the teammate-killed-teammate small-brain execution");
        assertTrue(settlement.contains("DangoInnocentExemption.suppressExternalCerebellumRecord(killer, victim);"),
                "dango exemption must not count as a small-brain punishment");

        String archiveDisplay = Files.readString(root.resolve(
                "game/roles/paths/abundance/dango/DangoArchiveDisplay.java"));
        assertTrue(archiveDisplay.contains("Thread.currentThread() != thread"),
                "archive display override must only apply on the client UI thread");
        assertTrue(archiveDisplay.contains("RoleArchive"),
                "archive display override must only apply when called from the role archive UI stack");
        assertTrue(archiveDisplay.contains("AppleRoleArchiveScreen"));
        String archiveBridge = Files.readString(root.resolve("client/DangoRoleArchiveBridge.java"));
        assertTrue(archiveBridge.contains("DangoArchiveDisplay.setArchiveUiThread(Thread.currentThread())"));
        assertTrue(archiveBridge.contains("DangoArchiveDisplay.clearArchiveUiThread(Thread.currentThread())"));
        assertTrue(archiveBridge.contains("ScreenEvents.BEFORE_INIT.register"));
        assertTrue(archiveBridge.contains("AppleRoleArchiveScreen"));
        String clientEntry = Files.readString(root.resolve("PathsRoleModClient.java"));
        assertTrue(clientEntry.contains("DangoRoleArchiveBridge.register();"));

        String modRoles = Files.readString(root.resolve("init/ModRoles.java"));
        assertTrue(modRoles.contains("if (DangoArchiveDisplay.isActive()) return true;"),
                "role archive must display the dango as neutral regardless of current faction");
        assertTrue(modRoles.contains("if (DangoArchiveDisplay.isActive()) return 0xFFF48FB1;"),
                "role archive must display the dango in its base color regardless of current faction");
        assertTrue(modRoles.contains("public boolean isInnocent() {\n            // 职业介绍/角色图鉴内固定显示特殊中立"));
        assertFalse(modRoles.contains("public int getFixedRoleType()"),
                "role archive display override must not alter the global role type used by gameplay");
        assertFalse(modRoles.contains("public int getFixedRoleColor()"),
                "role archive display override must not alter the global role color used by gameplay");
        assertFalse(modRoles.contains("public Component getGoal()"),
                "dango role archive/goal must stay static special neutral instead of following the current faction");
        assertFalse(modRoles.contains("public Component getDescription()"));
        assertFalse(modRoles.contains("announcement.star.goals.dango.civilian"));
        assertFalse(modRoles.contains("role.pathsrole.dango.current_faction"));

        String lifecycle = Files.readString(root.resolve(
                "game/roles/paths/abundance/dango/DangoLifecycle.java"));
        assertTrue(lifecycle.contains("CONCUSSION_SLIME_BALL_CHANCE_PERCENT = 1"));
        assertTrue(lifecycle.contains("CONCUSSION_SLIME_BALL_COUNT = 3"));
        assertTrue(lifecycle.contains("nextInt(100) >= CONCUSSION_SLIME_BALL_CHANCE_PERCENT"));
        assertTrue(lifecycle.contains("new ItemStack(Items.SLIME_BALL, CONCUSSION_SLIME_BALL_COUNT)"));
        assertTrue(lifecycle.contains("victim.level().isClientSide()"));
        assertTrue(lifecycle.indexOf("rollConcussionSlimeBallDrop(victim);") > lifecycle.indexOf("if (!comp.startConcussion(victim))"),
                "slimeball drop must roll only after the dango actually enters the shattered state");

        String zh = Files.readString(getProjectDir().resolve("src/main/resources/assets/pathsrole/lang/zh_cn.json"));
        String en = Files.readString(getProjectDir().resolve("src/main/resources/assets/pathsrole/lang/en_us.json"));
        assertFalse(zh.contains("当前跟随：%s"));
        assertFalse(en.contains("Current faction: %s"));
        assertFalse(zh.contains("你已跟随杀手阵营"));
        assertFalse(en.contains("You now follow the Killer faction"));
        assertTrue(zh.contains("角色介绍固定显示为特殊中立"));
        assertTrue(en.contains("the role archive always shows Special Neutral"));
        assertTrue(zh.contains("固定获得 5 金币基础击杀赏金"));
        assertTrue(en.contains("fixed 5-coin base kill bounty"));
        assertTrue(zh.contains("仅对原本有击杀奖励资格的杀手阵营击杀者"));
        assertTrue(en.contains("only killers that originally qualify for kill rewards"));
        assertTrue(zh.contains("有 1% 概率掉落 3 个原版粘液球"));
        assertTrue(en.contains("1% chance to drop 3 vanilla slimeballs"));
        assertTrue(zh.contains("当前跟随阵营的玩家右键拿起"));
        assertTrue(en.contains("the faction you currently follow can right-click to pick you up"));
        assertTrue(zh.contains("击中或击倒无阵营或跟随平民阵营的团子时不会受到任何惩罚"));
        assertTrue(zh.contains("不掉枪、不清空理智、不计入小脑次数"));
        assertFalse(zh.contains("清空击杀者理智"));
        assertFalse(zh.contains("无法被拾取"));
        assertTrue(en.contains("hits or downs a factionless or civilian-following Dango"));
        assertTrue(en.contains("no gun drop, no sanity loss"));
        assertFalse(en.contains("cannot be picked up for 40 seconds"));
    }

    @Test
    void dangoLockpickFormAndShatterDurationAudit() throws IOException {
        Path root = getProjectDir().resolve("src/main/java/org/agmas/pathsrole");
        Path resRoot = getProjectDir().resolve("src/main/resources");

        String component = Files.readString(root.resolve(
                "game/roles/paths/abundance/dango/DangoPlayerComponent.java"));
        assertTrue(component.contains("public static final int FORM_LOCKPICK = 2;"));
        assertTrue(component.contains("CONCUSSION_TICKS = 100 * 20;"),
                "dango shattered state duration must be 100 seconds");
        assertTrue(component.contains("isValidForm(rawForm) ? rawForm : FORM_KNIFE"));
        assertTrue(component.contains("if (!isValidForm(form)) return false;"));
        assertTrue(component.contains("if (!isValidForm(newForm)) return false;"));
        assertTrue(component.contains("DANGO_BECOME_LOCKPICK_SKILL_ID, READY_TIMEOUT_COOLDOWN_TICKS"));
        assertTrue(component.contains("DANGO_BECOME_LOCKPICK_SKILL_ID, HELD_SWITCH_COOLDOWN_TICKS"));

        String items = Files.readString(root.resolve(
                "game/roles/paths/abundance/dango/DangoItems.java"));
        assertTrue(items.contains("ModItems.DANGO_LOCKPICK"));
        assertTrue(items.contains("\"item.pathsrole.dango_lockpick\""));
        assertTrue(items.contains("public static boolean isLiveHeldDangoForm"));
        assertTrue(items.contains("public static boolean consumeHeldDangoForm"));
        assertTrue(items.contains("comp.onFormUsedByHolder()"));

        String modItems = Files.readString(root.resolve("init/ModItems.java"));
        assertTrue(modItems.contains("DangoLockpickItem DANGO_LOCKPICK"));
        assertTrue(modItems.contains("\"dango_lockpick\"), DANGO_LOCKPICK"));

        String lockpick = Files.readString(root.resolve("item/DangoLockpickItem.java"));
        assertTrue(lockpick.contains("implements GeoItem, AdventureUsable, DoorCustomOpenItem"));
        assertTrue(lockpick.contains("public InteractionResult useOn(UseOnContext context)"));
        assertTrue(lockpick.contains("player.isShiftKeyDown()"));
        assertTrue(lockpick.contains("instanceof SmallDoorBlock"));
        assertTrue(lockpick.contains("BlockStateProperties.DOUBLE_BLOCK_HALF"));
        assertTrue(lockpick.contains("isLockableButtonBlock"));
        assertTrue(lockpick.contains("jamDoorEntity"));
        assertTrue(lockpick.contains("jamNearBy"));
        assertTrue(lockpick.contains("TMMSounds.ITEM_LOCKPICK_DOOR"));
        assertTrue(lockpick.contains("TMMSounds.BLOCK_DOOR_LOCKED"));
        assertTrue(lockpick.contains("recordDoorSeal"));
        assertTrue(lockpick.contains("recordItemUse"));
        assertTrue(lockpick.contains("GameConstants.ITEM_COOLDOWNS"));
        assertTrue(lockpick.contains("DangoPlayerComponent.FORM_LOCKPICK"));
        assertTrue(lockpick.contains("DangoItems.consumeHeldDangoForm"));
        // 开锁器普通开门 2 次才耗尽的标记逻辑
        assertTrue(lockpick.contains("markLockpickUsedOnce"));
        assertTrue(lockpick.contains("isLockpickUsedOnce"));
        assertTrue(component.contains("public boolean markLockpickUsedOnce()"));
        assertTrue(component.contains("public boolean isLockpickUsedOnce()"));
        // 已使用 1 次后：禁止切换形态 + 任何脱离都直接进粒子态（不走 30 秒冷却）
        assertTrue(component.contains("if (form == FORM_LOCKPICK && lockpickUsedOnce) return false;"));
        assertTrue(component.contains("if (form == FORM_LOCKPICK && lockpickUsedOnce) {"));
        assertTrue(component.contains("tag.putBoolean(\"LockpickUsedOnce\", lockpickUsedOnce)"));
        assertTrue(lockpick.contains("public void inventoryTick"));
        assertTrue(lockpick.contains("DangoItems.isLiveHeldDangoItem"));
        // 普通右键开门：接管上游 DoorCustomOpenItem 判定，只有“关 -> 开”成功才消耗；已封锁/已开不算使用
        assertTrue(lockpick.contains("openDoorWithLockpick"));
        assertTrue(lockpick.contains("boolean wasOpen = doorBlock.isOpen(lowerState);"));
        assertTrue(lockpick.contains("wasOpen && !bypassLock"));
        // 潜行锁门：只有从未封锁变封锁才算锁上，已封锁不算
        assertTrue(lockpick.contains("if (entity.isJammed()) return InteractionResult.FAIL;"));
        // 非潜行按按钮按原版按压且不消耗
        assertTrue(lockpick.contains("pressLockableButton"));
        // 防止客户端回落到使用物品包误触发潜行右键脱离
        assertTrue(lockpick.contains("isLookingAtLockpickTarget"));
        assertTrue(lockpick.contains("canFitInsideContainerItems"));

        String knife = Files.readString(root.resolve("item/DangoKnifeItem.java"));
        String shield = Files.readString(root.resolve("item/DangoShieldItem.java"));
        assertTrue(knife.contains("canFitInsideContainerItems"));
        assertTrue(shield.contains("canFitInsideContainerItems"));

        String rules = Files.readString(root.resolve(
                "game/roles/paths/abundance/dango/DangoInventoryRules.java"));
        assertTrue(rules.contains("public boolean handleBundle(ItemStack pouch, ItemStack other, Slot slot, Player player, SlotAccess cursor)"));
        assertTrue(rules.contains("DangoItems.containsDangoDeep"));
        assertTrue(rules.contains("DangoItems.sanitizeCarrierStack"));
        assertTrue(rules.contains("DangoItems.sanitizeExternalSlot"));

        assertTrue(items.contains("public static boolean containsDangoDeep"));
        assertTrue(items.contains("stripNestedDango"));
        assertTrue(items.contains("TAG_GREED_CONTENTS"));
        assertTrue(items.contains("TAG_COURIER_ATTACH_ITEM"));
        assertTrue(items.contains("PIGEON_ENTITY_CLASS"));
        assertTrue(items.contains("sanitizeCarrierStack"));
        assertTrue(items.contains("sanitizeExternalSlot"));
        assertTrue(items.contains("sanitizeWorldEntity"));
        assertTrue(items.contains("sweepServer"));

        String events = Files.readString(root.resolve(
                "game/roles/paths/abundance/dango/DangoEvents.java"));
        assertTrue(events.contains("registerDangoItemProtectionEvents"));
        assertTrue(events.contains("UseBlockCallback.EVENT.register"));
        assertTrue(events.contains("UseEntityCallback.EVENT.register"));
        assertTrue(events.contains("ServerEntityEvents.ENTITY_LOAD.register"));
        assertTrue(events.contains("ServerTickEvents.END_SERVER_TICK.register"));
        assertTrue(events.contains("DangoLockpickItem.isLookingAtLockpickTarget(sp)"));
        assertTrue(events.contains("PlatterBlock"));
        assertTrue(events.contains("instanceof ItemFrame"));
        assertTrue(events.contains("instanceof ArmorStand"));
        // 垃圾桶会直接销毁手持物品：提前拦截，避免团子形态物品被销毁后脱离链路未触发
        assertTrue(events.contains("TRASH_CAN_BLOCK_CLASS"));
        assertTrue(events.contains("org.agmas.noellesroles.content.block.scene.TrashCanBlock"));
        assertTrue(events.contains("isClassName(state.getBlock().getClass(), TRASH_CAN_BLOCK_CLASS)"));
        // 已有展示框/盔甲架/非玩家生物装备槽里的团子残留也要被巡检剥离
        assertTrue(items.contains("instanceof ItemFrame"));
        assertTrue(items.contains("instanceof LivingEntity"));
        assertTrue(items.contains("living.setItemSlot(slot"));

        String modRoles = Files.readString(root.resolve("init/ModRoles.java"));
        assertTrue(modRoles.contains("DANGO_BECOME_LOCKPICK_SKILL_ID = PathsRoleMod.id(\"dango_become_lockpick\")"));
        assertTrue(modRoles.contains("skill.pathsrole.dango.become_lockpick"));
        assertTrue(modRoles.contains("skill.pathsrole.dango.ready.lockpick"));
        assertTrue(modRoles.contains("skill.pathsrole.dango.held_switch.lockpick"));

        JsonObject dangoJson = JsonParser.parseString(
                Files.readString(resRoot.resolve("data/pathsrole/sre_roles/dango.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        var skills = dangoJson.getAsJsonArray("skills");
        assertEquals(5, skills.size());
        boolean hasLockpickSkill = false;
        for (JsonElement skill : skills) {
            if ("pathsrole:dango_become_lockpick".equals(skill.getAsJsonObject().get("handler").getAsString())) {
                hasLockpickSkill = true;
            }
        }
        assertTrue(hasLockpickSkill);

        String preview = Files.readString(root.resolve("client/DangoWeaponPreviewRenderer.java"));
        assertTrue(preview.contains("FORM_LOCKPICK) return \"dango_lockpick\""));
        String clientEntry = Files.readString(root.resolve("PathsRoleModClient.java"));
        assertTrue(clientEntry.contains("ModItems.DANGO_LOCKPICK"));
        assertTrue(clientEntry.contains("new DangoItemGeoRenderer<DangoLockpickItem>(PathsRoleMod.id(\"dango_lockpick\"))"));

        Path geoPath = resRoot.resolve("assets/pathsrole/geo/item/dango_lockpick.geo.json");
        Path animPath = resRoot.resolve("assets/pathsrole/animations/item/dango_lockpick.animation.json");
        Path modelPath = resRoot.resolve("assets/pathsrole/models/item/dango_lockpick.json");
        assertTrue(Files.isRegularFile(geoPath));
        assertTrue(Files.isRegularFile(animPath));
        assertTrue(Files.isRegularFile(modelPath));
        JsonObject geo = JsonParser.parseString(Files.readString(geoPath, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject geometry = geo.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        assertEquals("geometry.dango_lockpick", geometry.getAsJsonObject("description").get("identifier").getAsString());
        var bones = geometry.getAsJsonArray("bones");
        assertEquals(17, bones.size());
        for (int i = 1; i <= 16; i++) {
            assertEquals("p" + (i - 1), bones.get(i).getAsJsonObject().get("name").getAsString());
        }
        // 模型几何必须逐行还原上游 wathe 开锁器 16x16 贴图的斜向开锁针轮廓：
        // 每行一条水平像素条（高 1、厚 1），行宽与 x 区间和贴图每一行的像素列范围一致，
        // 模型正面朝 -Z（显示变换与预览都会绕 Y 转 180°），所以 x 取镜像后的 6.5 - maxCol。
        int[][] upstreamLockpickRows = {
                {3, 4}, {3, 5}, {4, 5}, {4, 6}, {5, 6}, {5, 7}, {6, 8}, {6, 9},
                {6, 9}, {6, 10}, {7, 10}, {7, 10}, {8, 11}, {8, 11}, {9, 11}, {9, 11}
        };
        for (int row = 0; row < 16; row++) {
            JsonObject cube = bones.get(row + 1).getAsJsonObject()
                    .getAsJsonArray("cubes").get(0).getAsJsonObject();
            JsonArray origin = cube.getAsJsonArray("origin");
            JsonArray size = cube.getAsJsonArray("size");
            int minCol = upstreamLockpickRows[row][0];
            int maxCol = upstreamLockpickRows[row][1];
            assertEquals(7.0F - row, origin.get(1).getAsFloat(), 0.001F, "lockpick row " + row + " y");
            assertEquals(1.0F, size.get(1).getAsFloat(), 0.001F, "lockpick row " + row + " height");
            assertEquals(1.0F, size.get(2).getAsFloat(), 0.001F, "lockpick row " + row + " thickness");
            assertEquals(6.5F - maxCol, origin.get(0).getAsFloat(), 0.001F, "lockpick row " + row + " x");
            assertEquals((float) (maxCol - minCol + 1), size.get(0).getAsFloat(), 0.001F,
                    "lockpick row " + row + " width");
        }
        JsonObject anim = JsonParser.parseString(Files.readString(animPath, StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(anim.getAsJsonObject("animations").has("idle"));
        assertTrue(anim.getAsJsonObject("animations").getAsJsonObject("materialize")
                .getAsJsonObject("bones").has("p15"));
        JsonObject model = JsonParser.parseString(Files.readString(modelPath, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("builtin/entity", model.get("parent").getAsString());

        JsonObject zh = JsonParser.parseString(
                Files.readString(resRoot.resolve("assets/pathsrole/lang/zh_cn.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        JsonObject en = JsonParser.parseString(
                Files.readString(resRoot.resolve("assets/pathsrole/lang/en_us.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        assertTrue(zh.has("item.pathsrole.dango_lockpick"));
        assertTrue(en.has("item.pathsrole.dango_lockpick"));
        assertTrue(zh.has("skill.pathsrole.dango.become_lockpick"));
        assertTrue(en.has("skill.pathsrole.dango.become_lockpick"));
        assertTrue(zh.has("skill.pathsrole.dango.ready.lockpick"));
        assertTrue(zh.has("message.pathsrole.dango.storage_blocked"));
        assertTrue(en.has("message.pathsrole.dango.storage_blocked"));
        assertTrue(zh.get("message.pathsrole.dango.storage_blocked").getAsString().contains("垃圾桶"));
        assertTrue(en.get("message.pathsrole.dango.storage_blocked").getAsString().contains("trash cans"));
        assertTrue(en.has("skill.pathsrole.dango.ready.lockpick"));
        assertTrue(zh.has("skill.pathsrole.dango.held_switch.lockpick"));
        assertTrue(en.has("skill.pathsrole.dango.held_switch.lockpick"));

        String zhIntro = zh.get("role.pathsrole.dango.intro").getAsString();
        String enIntro = en.get("role.pathsrole.dango.intro").getAsString();
        assertTrue(zhIntro.contains("变开锁器"));
        assertTrue(enIntro.contains("Lockpick:"));
        assertTrue(zhIntro.contains("碎裂状态：100 秒后复活并重置阵营"));
        assertFalse(zhIntro.contains("碎裂状态：60 秒后复活并重置阵营"));
        assertTrue(enIntro.contains("Shattered state: revives after 100s"));
        assertFalse(enIntro.contains("Shattered state: revives after 60s"));
        assertTrue(zhIntro.contains("100 秒后重生"));
        assertTrue(enIntro.contains("100s later it revives"));
        assertTrue(zh.get("message.pathsrole.dango.faction_wiped").getAsString().contains("100 秒后重生"));
        assertTrue(en.get("message.pathsrole.dango.faction_wiped").getAsString().contains("revives after 100s"));
        assertTrue(zh.get("message.pathsrole.dango.ready.timeout").getAsString().contains("开锁器"));
        assertTrue(en.get("message.pathsrole.dango.ready.timeout").getAsString().contains("lockpick"));
        assertTrue(zh.get("message.pathsrole.dango.detach_cooldown").getAsString().contains("30 秒"));
        assertTrue(en.get("message.pathsrole.dango.detach_cooldown").getAsString().contains("30s"));
        assertTrue(zh.get("message.pathsrole.dango.lockpick_open_once").getAsString().contains("1 次"));
        assertTrue(en.get("message.pathsrole.dango.lockpick_open_once").getAsString().contains("once"));
        assertTrue(zh.get("skill.pathsrole.dango.held_switch.lockpick_used").getAsString().contains("不能切换形态"));
        assertTrue(en.get("skill.pathsrole.dango.held_switch.lockpick_used").getAsString().contains("cannot switch form"));
    }

    private static void verifyLocalSoundExists(Path resRoot, String soundId) {
        if (soundId.startsWith("pathsrole:")) {
            String relPath = soundId.substring("pathsrole:".length());
            Path ogg = resRoot.resolve("assets/pathsrole/sounds/" + relPath + ".ogg");
            assertTrue(Files.isRegularFile(ogg), "Missing local .ogg sound file: " + ogg);
        }
    }

    private static List<String> extractConstantPoolUtf8(Path classFile) throws IOException {
        List<String> strings = new ArrayList<>();
        try (DataInputStream in = new DataInputStream(Files.newInputStream(classFile))) {
            int magic = in.readInt();
            assertEquals(0xCAFEBABE, magic, "Invalid class file magic: " + classFile);
            in.readUnsignedShort(); // minor
            in.readUnsignedShort(); // major
            int cpCount = in.readUnsignedShort();
            for (int i = 1; i < cpCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> strings.add(in.readUTF());
                    case 3, 4 -> in.skipBytes(4);
                    case 5, 6 -> {
                        in.skipBytes(8);
                        i++;
                    }
                    case 7, 8, 16, 19, 20 -> in.skipBytes(2);
                    case 9, 10, 11, 12, 17, 18 -> in.skipBytes(4);
                    case 15 -> in.skipBytes(3);
                    default -> throw new IOException("Unknown constant pool tag " + tag + " in " + classFile);
                }
            }
        }
        return strings;
    }
}
