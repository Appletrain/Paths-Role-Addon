package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.init.ModRoles;
import org.jetbrains.annotations.Nullable;
import net.minecraft.world.entity.player.Player;

/**
 * 团子双端统一谓词：服务端行为拦截、客户端渲染/输入/界面判断都走同一套判据。
 *
 * 规则：组件存在且未释放、玩家存活非旁观、对局正在运行、当前角色仍是团子。
 * 只有“不要求对局运行”的同一局内清场路径（isDangoRole）例外。
 */
public final class DangoPredicates {
    private DangoPredicates() {
    }

    /** 该玩家当前是否仍是“进行中对局里的团子角色”（双端可用）。 */
    public static boolean isActiveDango(@Nullable Player player) {
        if (player == null || player.level() == null) return false;
        // 注意：不在这里检查 isAlive()/getHealth()——BEFORE_KILL 在致死结算栈中可能已扣到 0 血；
        // 客户端入口（PathsRoleModClient.isActiveDango）会额外排除死亡/旁观，服务端各调用点自行判空死亡态。
        if (player.isSpectator()) return false;
        DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(player);
        if (comp == null || comp.isReleased()) return false;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
        if (gameWorld == null || !gameWorld.isRunning()) return false;
        SRERole role = gameWorld.getRole(player);
        return role != null && ModRoles.DANGO_ID.equals(role.identifier());
    }

    /** 该玩家是否仍是团子角色（不要求对局运行；用于同一局内清场/退出路径）。 */
    public static boolean isDangoRole(@Nullable Player player) {
        if (player == null || player.level() == null) return false;
        DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(player);
        if (comp == null || comp.isReleased()) return false;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
        if (gameWorld == null) return false;
        SRERole role = gameWorld.getRole(player);
        return role != null && ModRoles.DANGO_ID.equals(role.identifier());
    }
}
