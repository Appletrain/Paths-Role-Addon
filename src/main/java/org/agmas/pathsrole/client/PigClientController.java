package org.agmas.pathsrole.client;

import io.wifi.starrailexpress.api.registry.ClientRoleController;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.abundance.pig.PigPlayerComponent;

/**
 * 丰饶猪客户端描边控制：猪形态玩家永远不发光。
 *
 * <p>上游 {@code MinecraftClientMixin#tmm$hasInstinctOutline} 在 {@code Minecraft.shouldEntityAppearGlowing}
 * 的返回值上依次遍历 {@code RoleClientAssets.controllers()}，第一个返回非 null 的 {@link #glow} 直接决定结果；
 * 之后才是 {@code PlayerDimensionsAndRenderApi.GLOW_PLAYER}、{@code SREClient.getCachedInstinctHighlight}
 * （杀手直觉 / 服务端下发的 instinctColors / 酒保看到护甲值时的蓝描边等）以及原版 GLOWING 效果。
 * 丰饶猪在 {@code PigPlayerComponent#init} 里被赋予 5 点护甲，因此会被上游按“有护甲的玩家”下发蓝色直觉描边，
 * 表现成一直挂着蓝色发光轮廓。这里直接走官方控制器扩展点返回 {@code FALSE}，从源头短路整条描边链路，
 * 不写 Mixin、不改上游、也不影响其他实体与其他角色的直觉/发光表现。
 */
public final class PigClientController implements ClientRoleController {
    public static final PigClientController INSTANCE = new PigClientController();

    private PigClientController() {
    }

    @Override
    public Boolean glow(Entity entity) {
        if (!(entity instanceof Player player)) return null;
        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.peek(player);
        return comp != null && comp.isInPigForm() ? Boolean.FALSE : null;
    }
}
