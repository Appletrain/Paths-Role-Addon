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
        return role != null && role.identifier() != null && ModRoles.DANGO_ID.equals(role.identifier());
    }

    /**
     * 外观/表现判定（双端通用）：同步来的团子组件存在且未释放、非旁观即视为团子外观。
     *
     * 注意：这里绝不能查询 {@code gameWorld.getRole(player)}——客户端收到的角色表被上游“角色可见性”裁剪：
     * 对局外（Access.NONE）连自己的角色都不下发，对局内其他玩家的角色默认也不可见，
     * 会导致“局外显示人形 / 只有自己看自己是团子 / 主人客户端识别不到怀里团子而按 Q 放不下”。
     * 团子组件槽位随角色创建（经 SREGameWorld 的 state_slot / componentKey 挂载）、换角色即清除并同步给所有客户端，
     * 是跨端可靠的存在标记；玩法规则仍走 {@link #isActiveDango(Player)} 的服务端角色门控。
     */
    public static boolean isDangoAppearance(@Nullable Player player) {
        if (player == null || player.level() == null) return false;
        if (player.isSpectator()) return false;
        DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(player);
        return comp != null && !comp.isReleased();
    }

    /** 该玩家是否仍是团子角色（不要求对局运行；用于同一局内清场/退出路径）。 */
    public static boolean isDangoRole(@Nullable Player player) {
        if (player == null || player.level() == null) return false;
        DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(player);
        if (comp == null || comp.isReleased()) return false;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
        if (gameWorld == null) return false;
        SRERole role = gameWorld.getRole(player);
        return role != null && role.identifier() != null && ModRoles.DANGO_ID.equals(role.identifier());
    }
}
