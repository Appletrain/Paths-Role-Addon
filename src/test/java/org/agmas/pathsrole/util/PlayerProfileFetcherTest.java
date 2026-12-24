package org.agmas.pathsrole.util;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlayerProfileFetcherTest {

    @Test
    void parsesMojangPrettyPrintedSpacedSessionJson() {
        String spacedJson = """
                {
                  "id" : "ead44e523b674888a3b7e92e97743c69",
                  "name" : "LunaSplendour",
                  "properties" : [ {
                    "name" : "textures",
                    "value" : "eyJ0ZXh0dXJlcyI6e319",
                    "signature" : "sigValue123=="
                  } ]
                }
                """;
        Property prop = PlayerProfileFetcher.parseTexturesProperty(spacedJson);
        assertNotNull(prop);
        assertEquals("textures", prop.name());
        assertEquals("eyJ0ZXh0dXJlcyI6e319", prop.value());
        assertEquals("sigValue123==", prop.signature());
    }

    @Test
    void parsesLittleSkinCslProfilesAndSkipsNullEntries() {
        var slim = PlayerProfileFetcher.parseCslSkin(
                "{\"username\":\"liulaichifanmie\",\"skins\":{\"slim\":\"44d56dfc8f02854c7bcc85deb2f92185fb1397d66907068b5e049ea4f16a9cb0\"},\"cape\":null}",
                "https://littleskin.cn/textures/");
        assertNotNull(slim);
        assertTrue(slim.slim());
        assertEquals("https://littleskin.cn/textures/44d56dfc8f02854c7bcc85deb2f92185fb1397d66907068b5e049ea4f16a9cb0", slim.url());

        var wide = PlayerProfileFetcher.parseCslSkin(
                "{\"username\":\"Steve\",\"skins\":{\"default\":\"0123456789abcdef0123456789abcdef\"}}",
                "https://littleskin.cn/textures/");
        assertNotNull(wide);
        assertFalse(wide.slim());

        assertNull(PlayerProfileFetcher.parseCslSkin(
                "{\"username\":\"LunaSplendour\",\"skins\":{\"default\":null},\"cape\":null}",
                "https://littleskin.cn/textures/"));
        assertNull(PlayerProfileFetcher.parseCslSkin("{}", "https://littleskin.cn/textures/"));
        assertNull(PlayerProfileFetcher.parseCslSkin(
                "{\"skins\":{\"slim\":\"../etc/passwd\"}}",
                "https://littleskin.cn/textures/"));
    }

    @Test
    void skinUrlValidatorAllowsControlledCslDomainsAndBlocksSsrf() {
        assertTrue(SkinUrlValidator.isValidSkinTextureUrl(
                "http://textures.minecraft.net/texture/0123456789abcdef0123456789abcdef"));
        assertTrue(SkinUrlValidator.isValidSkinTextureUrl(
                "https://littleskin.cn/textures/44d56dfc8f02854c7bcc85deb2f92185fb1397d66907068b5e049ea4f16a9cb0"));
        assertTrue(SkinUrlValidator.isValidSkinTextureUrl(
                "http://skin.prinzeugen.net/textures/44d56dfc8f02854c7bcc85deb2f92185fb1397d66907068b5e049ea4f16a9cb0"));

        assertFalse(SkinUrlValidator.isValidSkinTextureUrl(
                "http://littleskin.cn/textures/44d56dfc8f02854c7bcc85deb2f92185fb1397d66907068b5e049ea4f16a9cb0"));
        assertFalse(SkinUrlValidator.isValidSkinTextureUrl(
                "https://littleskin.cn:8443/textures/44d56dfc8f02854c7bcc85deb2f92185fb1397d66907068b5e049ea4f16a9cb0"));
        assertFalse(SkinUrlValidator.isValidSkinTextureUrl(
                "https://littleskin.cn/textures/not-hex-zzzzzzzzzzzzzzzz"));
        assertFalse(SkinUrlValidator.isValidSkinTextureUrl(
                "https://127.0.0.1/textures/44d56dfc8f02854c7bcc85deb2f92185fb1397d66907068b5e049ea4f16a9cb0"));

        assertTrue(SkinUrlValidator.isValidSkinApiUrl("https://littleskin.cn/csl/liulaichifanmie.json"));
        assertTrue(SkinUrlValidator.isValidSkinApiUrl("http://skin.prinzeugen.net/liulaichifanmie.json"));
        assertFalse(SkinUrlValidator.isValidSkinApiUrl("http://littleskin.cn/csl/liulaichifanmie.json"));
        assertFalse(SkinUrlValidator.isValidSkinApiUrl("https://littleskin.cn/csl/../admin.json"));
    }

    @Test
    void gameProfileHelperCreatesAndExtractsCslTextureProperty() {
        UUID id = UUID.randomUUID();
        String url = "https://littleskin.cn/textures/44d56dfc8f02854c7bcc85deb2f92185fb1397d66907068b5e049ea4f16a9cb0";
        Property prop = GameProfileHelper.createTexturesProperty(id, "liulaichifanmie", url, true);
        assertNotNull(prop);
        GameProfile profile = new GameProfile(id, "liulaichifanmie");
        profile.getProperties().put("textures", prop);
        assertEquals(url, GameProfileHelper.extractSkinUrl(profile));
        assertEquals("slim", GameProfileHelper.extractSkinModel(profile));
    }
}
