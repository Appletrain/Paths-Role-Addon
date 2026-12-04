package org.agmas.pathsrole.mixin;

import io.wifi.starrailexpress.api.RoleMethodDispatcher;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.world.entity.player.Player;
import org.agmas.pathsrole.init.ModRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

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
 * 现在只改写 civilian 分支那一次 {@code addToBalance(int)} 的实参，其余逻辑全部保留。
 */
@Mixin(RoleMethodDispatcher.class)
public class RoleMethodDispatcherMixin {

    private static final int REIMU_TASK_REWARD = 60;

    @ModifyArg(
            method = "callOnFinishQuest(Lnet/minecraft/world/entity/player/Player;Ljava/lang/String;IZ)V",
            at = @At(value = "INVOKE",
                    target = "Lio/wifi/starrailexpress/cca/SREPlayerShopComponent;addToBalance(I)V",
                    ordinal = 0),
            index = 0,
            require = 1)
    private static int pathsrole$reimuTaskReward(int amount, Player player, String quest,
                                                 int taskStreak, boolean isParallelTask) {
        if (player == null || player.level() == null) {
            return amount;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(player.level());
        if (gameWorld == null || !gameWorld.isRunning()) {
            return amount;
        }
        if (ModRoles.REIMU == null || !gameWorld.isRole(player, ModRoles.REIMU)) {
            return amount;
        }
        return REIMU_TASK_REWARD;
    }
}
