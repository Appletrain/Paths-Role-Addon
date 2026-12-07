package org.agmas.pathsrole.compat;

import com.habitrain.core.api.role.v2.SkillTargetGuardApi;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ReimuPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.nihility.shion.ShionPlayerComponent;
import org.agmas.pathsrole.init.ModRoles;

import java.util.UUID;

/**
 * 可选桥接 {@code habitrain_core} 的 {@link SkillTargetGuardApi}：
 * 1) 将灵梦与坐碗紫苑注册为全服技能免疫目标；
 * 2) 让本包有害指向技能同步尊重其他附属模组注册的目标保护规则。
 */
public final class HabiCoreTargetGuardCompat {

    private static final boolean CORE_LOADED = FabricLoader.getInstance().isModLoaded("habitrain_core");

    private HabiCoreTargetGuardCompat() {
    }

    public static void registerServerGuards() {
        if (CORE_LOADED) {
            Impl.registerServerGuards();
        }
    }

    public static boolean isHarmfulTargetBlocked(Player caster, Player target) {
        if (caster == null || target == null) {
            return true;
        }
        if (ReimuPlayerComponent.isPlayerInBarrier(caster) || ReimuPlayerComponent.isPlayerInBarrier(target)) {
            return true;
        }
        SREGameWorldComponent gw = SREGameWorldComponent.KEY.getNullable(target.level());
        if (gw != null && gw.isRunning()) {
            if (ModRoles.REIMU != null && gw.isRole(target, ModRoles.REIMU)) {
                return true;
            }
            ShionPlayerComponent shionComp = PathsroleComponents.getShionComponent(target);
            if (shionComp != null && shionComp.isSitting()) {
                return true;
            }
        }
        return CORE_LOADED && Impl.isBlocked(caster, target.getUUID());
    }

    private static final class Impl {
        private static void registerServerGuards() {
            SkillTargetGuardApi.registerServerGuard((caster, targetUuid) -> {
                if (caster == null || caster.level() == null || targetUuid == null) {
                    return false;
                }
                Player target = caster.level().getPlayerByUUID(targetUuid);
                if (target == null) {
                    return false;
                }
                if (ReimuPlayerComponent.isPlayerInBarrier(target)) {
                    return true;
                }
                SREGameWorldComponent gw = SREGameWorldComponent.KEY.getNullable(target.level());
                if (gw == null || !gw.isRunning()) {
                    return false;
                }
                if (ModRoles.REIMU != null && gw.isRole(target, ModRoles.REIMU)) {
                    return true;
                }
                ShionPlayerComponent shionComp = PathsroleComponents.getShionComponent(target);
                return shionComp != null && shionComp.isSitting();
            });
        }

        private static boolean isBlocked(Player caster, UUID targetUuid) {
            return SkillTargetGuardApi.isServerTargetBlocked(caster, targetUuid);
        }
    }
}
