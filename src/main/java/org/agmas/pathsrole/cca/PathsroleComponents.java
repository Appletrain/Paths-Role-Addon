package org.agmas.pathsrole.cca;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.SparseRoleSlotKey;
import io.wifi.starrailexpress.contract.state.SafeSparseRoleSlotKey;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.abundance.josuke.JosukePlayerComponent;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.elation.kira.KiraPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.equilibrium.reimu.ReimuPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.nihility.shion.ShionPlayerComponent;
import org.agmas.pathsrole.game.roles.paths.the_hunt.bountyhunter.BountyHunterPlayerComponent;
import org.agmas.pathsrole.init.ModRoles;
import org.ladysnake.cca.api.v3.component.sync.AutoSyncedComponent;

/**
 * 统一通过 SRE 5.1.0 {@link SafeSparseRoleSlotKey} 稀疏槽位按需挂载 6 个角色玩家组件，
 * 避免全服玩家在未持有本包职业时产生常驻内存与空转 tick 开销。
 */
public final class PathsroleComponents {
    public static final SafeSparseRoleSlotKey<ReimuPlayerComponent> REIMU_PLAYER_KEY =
            SparseRoleSlotKey.registerSafe(
                    ResourceLocation.fromNamespaceAndPath("pathsrole", "reimu_player"),
                    ReimuPlayerComponent.class,
                    ReimuPlayerComponent::new);
    public static final SafeSparseRoleSlotKey<KiraPlayerComponent> KIRA_PLAYER_KEY =
            SparseRoleSlotKey.registerSafe(
                    ResourceLocation.fromNamespaceAndPath("pathsrole", "kira_player"),
                    KiraPlayerComponent.class,
                    KiraPlayerComponent::new);
    public static final SafeSparseRoleSlotKey<BountyHunterPlayerComponent> BOUNTY_HUNTER_PLAYER_KEY =
            SparseRoleSlotKey.registerSafe(
                    ResourceLocation.fromNamespaceAndPath("pathsrole", "bounty_hunter_player"),
                    BountyHunterPlayerComponent.class,
                    BountyHunterPlayerComponent::new);
    public static final SafeSparseRoleSlotKey<ShionPlayerComponent> SHION_PLAYER_KEY =
            SparseRoleSlotKey.registerSafe(
                    ResourceLocation.fromNamespaceAndPath("pathsrole", "shion_player"),
                    ShionPlayerComponent.class,
                    ShionPlayerComponent::new);
    public static final SafeSparseRoleSlotKey<JosukePlayerComponent> JOSUKE_PLAYER_KEY =
            SparseRoleSlotKey.registerSafe(
                    ResourceLocation.fromNamespaceAndPath("pathsrole", "josuke_player"),
                    JosukePlayerComponent.class,
                    JosukePlayerComponent::new);
    public static final SafeSparseRoleSlotKey<PigPlayerComponent> PIG_PLAYER_KEY =
            SparseRoleSlotKey.registerSafe(
                    ResourceLocation.fromNamespaceAndPath("pathsrole", "pig_player"),
                    PigPlayerComponent.class,
                    PigPlayerComponent::new);
    public static final SafeSparseRoleSlotKey<DangoPlayerComponent> DANGO_PLAYER_KEY =
            SparseRoleSlotKey.registerSafe(
                    ResourceLocation.fromNamespaceAndPath("pathsrole", "dango_player"),
                    DangoPlayerComponent.class,
                    DangoPlayerComponent::new);

    private PathsroleComponents() {
    }

    public static void init() {
        // 触发静态字段初始化，确保双端在收到同步帧前已向 稀疏槽位表 注册完毕
    }

    private static <C extends AutoSyncedComponent> C getActiveOrRoleSlot(
            Player player, SafeSparseRoleSlotKey<C> key, SRERole expectedRole) {
        if (player == null) {
            return null;
        }
        C existing = key.peek(player);
        if (existing != null) {
            return existing;
        }
        if (player.level() == null || player.level().isClientSide()) {
            return null;
        }
        if (expectedRole != null) {
            SREGameWorldComponent gw = SREGameWorldComponent.KEY.getNullable(player.level());
            if (gw != null && gw.isRole(player, expectedRole)) {
                return player instanceof net.minecraft.server.level.ServerPlayer server ? key.getOrCreate(server) : null;
            }
        }
        return null;
    }

    public static ReimuPlayerComponent getReimuComponent(Player player) {
        return getActiveOrRoleSlot(player, REIMU_PLAYER_KEY, ModRoles.REIMU);
    }

    public static BountyHunterPlayerComponent getBountyHunterComponent(Player player) {
        return getActiveOrRoleSlot(player, BOUNTY_HUNTER_PLAYER_KEY, ModRoles.BOUNTY_HUNTER);
    }

    public static ShionPlayerComponent getShionComponent(Player player) {
        return getActiveOrRoleSlot(player, SHION_PLAYER_KEY, ModRoles.SHION);
    }

    public static KiraPlayerComponent getKiraComponent(Player player) {
        return getActiveOrRoleSlot(player, KIRA_PLAYER_KEY, ModRoles.KIRA);
    }

    public static JosukePlayerComponent getJosukeComponent(Player player) {
        return getActiveOrRoleSlot(player, JOSUKE_PLAYER_KEY, ModRoles.JOSUKE);
    }

    public static PigPlayerComponent getPigComponent(Player player) {
        return getActiveOrRoleSlot(player, PIG_PLAYER_KEY, ModRoles.PIG);
    }
}