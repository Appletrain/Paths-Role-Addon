package org.agmas.pathsrole.client.renderer;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import java.util.function.Function;
import static org.junit.jupiter.api.Assertions.*;

class SkinCacheTest {
    @Test void downloadedFallbackDoesNotPinTheDefaultArmModel() {
        GameProfile profile = new GameProfile(UUID.randomUUID(), "Doll");
        profile.getProperties().put("textures", new Property("textures", "complete"));
        ResourceLocation fallback = ResourceLocation.fromNamespaceAndPath("pathsrole", "skin_cache_test");
        PlayerSkin pending = new PlayerSkin(ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png"),
                null, null, null, PlayerSkin.Model.WIDE, false);
        PlayerSkin ready = new PlayerSkin(ResourceLocation.withDefaultNamespace("skins/ready"),
                null, null, null, PlayerSkin.Model.SLIM, false);
        try {
            var first = SkinCache.lookup(profile, 0, ignored -> pending, ignored -> fallback);
            assertEquals(fallback, first.texture());
            assertSame(first, SkinCache.lookup(profile, 100, ignored -> ready));
            var refreshed = SkinCache.lookup(profile, 250, ignored -> ready);
            assertEquals(ready.texture(), refreshed.texture());
            assertEquals(PlayerSkin.Model.SLIM, refreshed.model());
        } finally {
            SkinCache.invalidate(profile);
        }
    }

    @Test void incompleteProfilesShareLookupsButRefreshAndAcceptCompletedProfilesImmediately() {
        GameProfile profile = new GameProfile(UUID.randomUUID(), "Doll");
        int[] calls = {0};
        Function<GameProfile, PlayerSkin> resolve = ignored -> new PlayerSkin(
                ResourceLocation.withDefaultNamespace("skins/test" + ++calls[0]), null, null, null, PlayerSkin.Model.WIDE, false);
        try {
            var first = SkinCache.lookup(profile, 0, resolve);
            for (int i = 0; i < 200; i++) assertSame(first, SkinCache.lookup(profile, i, resolve));
            assertEquals(1, calls[0]);
            assertNotSame(first, SkinCache.lookup(profile, 250, resolve));
            profile.getProperties().put("textures", new Property("textures", "complete"));
            var complete = SkinCache.lookup(profile, 251, resolve);
            assertSame(complete, SkinCache.lookup(profile, 2000, resolve));
            assertEquals(3, calls[0]);
            SkinCache.invalidate(profile);
            assertNotSame(complete, SkinCache.lookup(profile, 2001, resolve));
        } finally {
            SkinCache.invalidate(profile);
        }
    }
}
