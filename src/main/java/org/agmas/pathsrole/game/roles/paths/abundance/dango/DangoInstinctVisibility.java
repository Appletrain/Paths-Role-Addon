package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.api.RoleVisibilityService;
import io.wifi.starrailexpress.api.RoleVisibilityService.InstinctOverride;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.init.ModRoles;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 团子跟随杀手阵营时，对杀手阵营队友的直觉高亮颜色（服务端权威，配合 Role View v2）。
 *
 * <p>Role View v2 会把其他玩家的真实角色 ID 从客户端角色表中裁剪掉，客户端直觉默认把看不见角色的目标
 * 按平民绿色处理，导致杀手队友看跟随杀手的团子一直是绿色。这里在服务端直觉提供者里按团子当前跟随阵营
 * 直接下发颜色覆盖（与 {@code InstinctManager.getDefaultKillerAliveInstinct} 的优先级一致）：
 *  - 跟随纯杀手阵营 → 红（0xFFFF0000，同上游 Color.RED）；
 *  - 杀手中立（isNeutralForKiller）→ 橙（0xFFFFC800，同上游 Color.ORANGE）；
 *  - 跟随平民 / 未认主 / 不匹配 → 不干预（PASS），沿用上游默认展示。
 * 只对“能看见杀手直觉的杀手阵营观察者 + 目标确实是活跃团子”生效，不影响其他角色与其他目标的直觉。
 */
public final class DangoInstinctVisibility {
    public static final int PURE_KILLER_INSTINCT_COLOR = 0xFFFF0000;
    public static final int NEUTRAL_FOR_KILLER_INSTINCT_COLOR = 0xFFFFC800;
    public static final int PROVIDER_PRIORITY = 10;
    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
    private static final AtomicBoolean WARNED = new AtomicBoolean(false);

    private DangoInstinctVisibility() {
    }

    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) return;
        RoleVisibilityService.registerInstinctProvider(PROVIDER_PRIORITY, DangoInstinctVisibility::evaluate);
    }

    static InstinctOverride evaluate(
            ServerLevel level,
            ServerPlayer viewer,
            SRERole viewerRole,
            ServerPlayer target,
            SRERole targetRole) {
        try {
            if (level == null || level.isClientSide() || viewer == null || target == null
                    || viewer.getUUID().equals(target.getUUID())) {
                return InstinctOverride.pass();
            }
            if (viewerRole == null || targetRole == null || !isDangoRole(targetRole)) {
                return InstinctOverride.pass();
            }
            if (!DangoPredicates.isActiveDango(target)) {
                return InstinctOverride.pass();
            }
            DangoPlayerComponent comp = DangoEvents.peek(target);
            if (comp == null || comp.isReleased()
                    || comp.getPhase() == DangoPlayerComponent.PHASE_CONCUSSION) {
                return InstinctOverride.pass();
            }
            SREGameWorldComponent game = SREGameWorldComponent.KEY.getNullable(level);
            if (game == null) return InstinctOverride.pass();
            boolean convertedToKiller = !viewerRole.isKillerTeam() && game.isKillerTeam(viewer);
            boolean killerInstinctViewer = convertedToKiller
                    || ((viewerRole.isKillerTeam() || viewerRole.canUseKiller()) && viewerRole.canUseInstinct());
            if (!killerInstinctViewer) {
                return InstinctOverride.pass();
            }
            if (comp.followsPureKillerFaction()) {
                return InstinctOverride.color(PURE_KILLER_INSTINCT_COLOR);
            }
            if (comp.followsNeutralForKillerFaction()) {
                return InstinctOverride.color(NEUTRAL_FOR_KILLER_INSTINCT_COLOR);
            }
            return InstinctOverride.pass();
        } catch (Throwable t) {
            if (WARNED.compareAndSet(false, true)) {
                PathsRoleMod.LOGGER.warn("[pathsrole] dango instinct visibility provider failed; falling back to default", t);
            }
            return InstinctOverride.pass();
        }
    }

    private static boolean isDangoRole(SRERole role) {
        return role != null && role.identifier() != null && ModRoles.DANGO_ID.equals(role.identifier());
    }
}
