package org.agmas.pathsrole.client;

import com.habitrain.core.api.role.v2.SkillTargetGuardApi;
import io.wifi.starrailexpress.client.SREClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.nihility.shion.ShionPlayerComponent;
import org.agmas.pathsrole.init.ModRoles;

/**
 * 客户端侧桥接 {@code habitrain_core} 的 {@link SkillTargetGuardApi}，
 * 与服务端 {@link org.agmas.pathsrole.compat.HabiCoreTargetGuardCompat} 物理隔离，避免服务端加载客户端类。
 */
public final class HabiCoreClientGuardCompat {

    private static final boolean CORE_LOADED = FabricLoader.getInstance().isModLoaded("habitrain_core");

    private HabiCoreClientGuardCompat() {
    }

    public static void registerClientGuards() {
        if (CORE_LOADED) {
            Impl.register();
        }
    }

    private static final class Impl {
        private static void register() {
            SkillTargetGuardApi.registerClientUuidGuard(targetUuid -> {
                if (targetUuid == null || SREClient.gameComponent == null || !SREClient.gameComponent.isRunning()) {
                    return false;
                }
                var role = SREClient.gameComponent.getRole(targetUuid);
                return role != null && ModRoles.REIMU != null && role.identifier().equals(ModRoles.REIMU.identifier());
            });
            SkillTargetGuardApi.registerClientEntityGuard((Entity entity) -> {
                if (!(entity instanceof Player player)) {
                    return false;
                }
                if (SREClient.gameComponent != null && SREClient.gameComponent.isRunning()
                        && ModRoles.REIMU != null && SREClient.gameComponent.isRole(player, ModRoles.REIMU)) {
                    return true;
                }
                ShionPlayerComponent shionComp = PathsroleComponents.getShionComponent(player);
                return shionComp != null && shionComp.isSitting();
            });
        }
    }
}
