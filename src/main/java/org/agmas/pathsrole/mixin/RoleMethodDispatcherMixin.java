package org.agmas.pathsrole.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.wifi.starrailexpress.api.RoleMethodDispatcher;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.init.ModRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 灵梦完成任务时，把「平民/中立任务奖励」换成固定 60 金币。
 * <p>原实现用 {@code @Inject(HEAD) + ci.cancel()} 直接截断整个 {@code callOnFinishQuest}，
 * 会连带跳过：
 * <ul>
 *   <li>SRE 自己的 {@code ProgressionDataManager.onRoundQuestFinished}（任务进度统计）</li>
 *   <li>角色自己的 {@code onFinishQuest}</li>
 *   <li>实装模组 {@code habitrain_core} / {@code habitrain_lottery} / {@code fengliang} /
 *       {@code xiaoyu} 挂在这个方法上的任务回调</li>
 * </ul>
 * 现在使用 {@code @WrapOperation}（{@code priority = 1500}，兼容 {@code xiaoyu} 的 {@code @Redirect}）
 * 只改写 civilian/neutral 分支那一次 {@code addToBalance(int)} 的实参，其余逻辑全部保留。
 */
@Mixin(value = RoleMethodDispatcher.class, priority = 1500)
public class RoleMethodDispatcherMixin {

    private static final int REIMU_TASK_REWARD = 60;

    @WrapOperation(
            method = "callOnFinishQuest(Lnet/minecraft/world/entity/player/Player;Ljava/lang/String;IZ)V",
            at = @At(value = "INVOKE",
                    target = "Lio/wifi/starrailexpress/cca/SREPlayerShopComponent;addToBalance(I)V",
                    ordinal = 0),
            require = 1)
    private static void pathsrole$reimuTaskReward(
            SREPlayerShopComponent shop, int amount, Operation<Void> original) {
        if (shop != null && ModRoles.REIMU != null) {
            Player player = shop.getPlayer();
            if (player != null && player.level() != null) {
                SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(player.level());
                if (gameWorld != null && gameWorld.isRunning() && gameWorld.isRole(player, ModRoles.REIMU)) {
                    amount = REIMU_TASK_REWARD;
                }
            }
        }
        original.call(shop, amount);
    }
}
