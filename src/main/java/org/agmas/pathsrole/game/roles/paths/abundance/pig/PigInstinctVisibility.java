package org.agmas.pathsrole.game.roles.paths.abundance.pig;

import io.wifi.starrailexpress.api.RoleVisibilityService;
import io.wifi.starrailexpress.api.RoleVisibilityService.InstinctOverride;
import io.wifi.starrailexpress.api.SRERole;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.pathsrole.init.ModRoles;

/**
 * 服务端权威：丰饶猪不参与任何直觉高亮（Role View v2）。
 *
 * <p>丰饶猪在 {@code PigPlayerComponent#init} 里被赋予 5 点护甲，上游把“有护甲的玩家”按蓝色直觉描边
 * （酒保视角 {@code RoleInstinctEvents.OBSERVER_HIGHLIGHT_EVENT}），同时 {@code RoleVisibilityService}
 * 下发的 instinctColors 会被客户端 {@code InstinctManager.getDefaultKillerAliveInstinct} 直接采用。
 * 这里在服务端直觉提供者里把猪目标标记为 {@code hide()}，所有观察者都不会再收到猪的高亮颜色，
 * 与 {@link org.agmas.pathsrole.client.PigClientController} 的客户端兜底一起彻底消除常驻蓝描边。
 * 只影响直觉高亮（{@code isInstinctHidden}），不改变角色可见性、任务或战斗逻辑。
 */
public final class PigInstinctVisibility {
    /** 高于上游 NRInstinctVisibility(0) 与项目内其他提供者(10)，确保 HIDE 先于任何 COLOR 生效。 */
    public static final int PROVIDER_PRIORITY = 100;
    private static boolean registered;

    private PigInstinctVisibility() {
    }

    public static void register() {
        if (registered) return;
        registered = true;
        RoleVisibilityService.registerInstinctProvider(PROVIDER_PRIORITY, PigInstinctVisibility::evaluate);
    }

    static InstinctOverride evaluate(ServerLevel level, ServerPlayer viewer, SRERole viewerRole,
                                     ServerPlayer target, SRERole targetRole) {
        if (targetRole == null || targetRole.identifier() == null
                || !ModRoles.PIG_ID.equals(targetRole.identifier())) {
            return InstinctOverride.pass();
        }
        return InstinctOverride.hide();
    }
}
