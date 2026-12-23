package org.agmas.pathsrole.client;

import com.habitrain.core.api.client.input.ClientInputLockApi;
import io.wifi.starrailexpress.contract.client.PlayerPoseRenderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.client.render.ShionButterflyHatLayer;
import org.agmas.pathsrole.init.ModItems;
import org.lwjgl.glfw.GLFW;
import org.agmas.pathsrole.init.ModRoles;
import org.agmas.pathsrole.client.widget.KiraPlayerWidget;
import io.wifi.starrailexpress.client.gui.screen.ingame.LimitedInventoryScreen;
import io.wifi.starrailexpress.client.gui.HudMoodRenderer;
import io.wifi.starrailexpress.contract.client.BalanceDisplayMaskApi;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import com.habitrain.core.api.role.v3.client.RoleInventoryPanelSpec;
import net.minecraft.network.chat.Component;

public final class PathsPresentation {
    private PathsPresentation() {}

    public static void register() {
        HudMoodRenderer.registerRoleIcon(ModRoles.REIMU_ID, PathsRoleMod.id("hud/mood_reimu"));
        HudMoodRenderer.registerRoleIcon(ModRoles.PIG_ID, PathsRoleMod.id("hud/mood_pig"));
        BalanceDisplayMaskApi.registerDebtFormatter(balance ->
                Component.translatable("hud.pathsrole.money_debt", -balance).getString());
        RoleInventoryPanelSpec.Registry.register(new RoleInventoryPanelSpec.PlayerAvatarGridSpec(
                PathsRoleMod.id("kira"), 100, Component.translatable("hud.pathsrole.kira.player_selection"),
                player -> SREGameWorldComponent.KEY.get(player.level()).isRole(player, ModRoles.KIRA),
                (player, id, alive) -> player.getUUID().equals(id) || (player.connection.getPlayerInfo(id) != null
                        && player.connection.getListedOnlinePlayers().contains(player.connection.getPlayerInfo(id))),
                RoleInventoryPanelSpec.AvatarBadgeRenderer.NONE, (player, id) -> {}),
                (screen, x, y, info) -> new KiraPlayerWidget((LimitedInventoryScreen) screen, x, y, info));
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
            if (renderer instanceof PlayerRenderer players) helper.register(new ShionButterflyHatLayer(players));
        });
        // 阴谋家选目标时客户端名单里不显示紫苑（用同步过来的紫苑组件判断，无需知道她的职业）
        io.wifi.starrailexpress.api.TargetSelectionFilter.registerClientUuidBlocker(uuid -> {
            if (uuid == null) return false;
            Minecraft client = Minecraft.getInstance();
            if (client == null || client.level == null) return false;
            var target = client.level.getPlayerByUUID(uuid);
            return target != null && PathsroleComponents.SHION_PLAYER_KEY.peek(target) != null;
        });
        PlayerPoseRenderRegistry.BEFORE_PLAYER.register(PigFormRenderer::render);
        PlayerPoseRenderRegistry.ARM_POSE.register((player, hand, pose) -> {
            var stack = player.getItemInHand(hand);
            return stack.is(ModItems.BOWL) || stack.is(ModItems.BEGGING_BOWL)
                    ? HumanoidModel.ArmPose.CROSSBOW_CHARGE : pose;
        });
        PlayerPoseRenderRegistry.AFTER_SETUP.register((model, entity, walk, speed, age, yaw, pitch) -> {
            if (!(entity instanceof AbstractClientPlayer player)) return;
            var shion = PathsroleComponents.SHION_PLAYER_KEY.peek(player);
            if (shion == null || !shion.isSitting()) return;
            model.leftLeg.xRot = model.rightLeg.xRot = -1.57f;
            model.leftLeg.yRot = -0.3f;
            model.rightLeg.yRot = 0.3f;
            model.body.xRot = 0.2f;
        });
        ClientInputLockApi.registerInputLock(PathsRoleMod.id("movement"), player -> {
            var shion = PathsroleComponents.SHION_PLAYER_KEY.peek(player);
            if (shion != null && shion.isSitting() && !player.isSpectator() && player.isAlive()) {
                return ClientInputLockApi.LOCK_MOVEMENT | ClientInputLockApi.LOCK_JUMP | ClientInputLockApi.LOCK_SNEAK;
            }
            var reimu = PathsroleComponents.REIMU_PLAYER_KEY.peek(player);
            if (reimu != null && reimu.getJumpAllowedTicks() > 0 && player.getAbilities().mayfly
                    && GLFW.glfwGetKey(Minecraft.getInstance().getWindow().getWindow(), GLFW.GLFW_KEY_SPACE) == GLFW.GLFW_PRESS) {
                return ClientInputLockApi.FORCE_JUMP;
            }
            return 0;
        });
    }
}
