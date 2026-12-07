package org.agmas.pathsrole.mixin;

import com.habi.roleport.role.catalog.BloodServantRole;
import com.habi.roleport.role.catalog.CorruptCopRole;
import com.habi.roleport.role.catalog.VampireRole;
import com.habi.roleport.role.event.PortWinEvents;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.event.AllowGameEnd;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.noellesroles.utils.RoleUtils;
import org.agmas.pathsrole.init.ModRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.OptionalInt;

/**
 * 适配 habi_role_port 1.1.0 {@link PortWinEvents}：
 * 在腐败警长与吸血鬼/血仆结算人数统计中排除存活博丽灵梦，
 * 同时复用上游 {@code registerCustomWinnerPredicatesOnce()} 已注册的无状态胜利谓词，
 * 不再每局向 {@code GameUtils.CustomWinnersPredicates} 追加捕获 {@code ServerLevel} 的闭包。
 */
@Mixin(PortWinEvents.class)
public abstract class PortWinEventsMixin {

    @Inject(method = "registerCorruptCopWin", at = @At("HEAD"), cancellable = true)
    private static void pathsrole$excludeReimuFromCorruptCopWin(CallbackInfo ci) {
        ci.cancel();

        AllowGameEnd.EVENT.register((serverLevel, winStatus, isLooseEndsMode) -> {
            if (serverLevel == null || winStatus == null || isLooseEndsMode || CorruptCopRole.INSTANCE == null) {
                return GameUtils.WinStatus.NOT_MODIFY;
            }
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(serverLevel);
            if (game == null || !game.isRunning()) {
                return GameUtils.WinStatus.NOT_MODIFY;
            }
            ServerPlayer cop = null;
            int alive = 0;
            for (ServerPlayer p : serverLevel.players()) {
                if (!GameUtils.isPlayerAliveAndSurvival(p)) {
                    continue;
                }
                if (ModRoles.REIMU != null && game.isRole(p, ModRoles.REIMU)) {
                    continue;
                }
                alive++;
                if (game.isRole(p, CorruptCopRole.INSTANCE)) {
                    cop = p;
                }
            }
            if (cop != null && alive == 1) {
                RoleUtils.customWinnerWin(
                        serverLevel,
                        GameUtils.WinStatus.CUSTOM,
                        CorruptCopRole.ID.getPath(),
                        OptionalInt.of(CorruptCopRole.INSTANCE.color()));
                return GameUtils.WinStatus.CUSTOM;
            }
            if (cop != null
                    && (winStatus == GameUtils.WinStatus.KILLERS || winStatus == GameUtils.WinStatus.PASSENGERS)) {
                return GameUtils.WinStatus.NONE;
            }
            return GameUtils.WinStatus.NOT_MODIFY;
        });
    }

    @Inject(method = "registerVampireBloodServantWin", at = @At("HEAD"), cancellable = true)
    private static void pathsrole$excludeReimuFromVampireWin(CallbackInfo ci) {
        ci.cancel();

        AllowGameEnd.EVENT.register((serverLevel, winStatus, isLooseEndsMode) -> {
            if (serverLevel == null || winStatus == null || isLooseEndsMode || VampireRole.INSTANCE == null) {
                return GameUtils.WinStatus.NOT_MODIFY;
            }
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(serverLevel);
            if (game == null || !game.isRunning()) {
                return GameUtils.WinStatus.NOT_MODIFY;
            }

            int vampires = 0;
            int servants = 0;
            int others = 0;

            for (ServerPlayer p : serverLevel.players()) {
                if (p == null || !GameUtils.isPlayerAliveAndSurvival(p)) {
                    continue;
                }
                if (ModRoles.REIMU != null && game.isRole(p, ModRoles.REIMU)) {
                    continue;
                }
                if (game.isRole(p, VampireRole.INSTANCE)) {
                    vampires++;
                } else if (BloodServantRole.INSTANCE != null && game.isRole(p, BloodServantRole.INSTANCE)) {
                    servants++;
                } else {
                    others++;
                }
            }

            if (others == 0 && (vampires > 0 || servants > 0)) {
                RoleUtils.customWinnerWin(
                        serverLevel,
                        GameUtils.WinStatus.CUSTOM,
                        VampireRole.ID.getPath(),
                        OptionalInt.of(VampireRole.INSTANCE.color()));
                return GameUtils.WinStatus.CUSTOM;
            }

            if ((vampires > 0 || servants > 0)
                    && (winStatus == GameUtils.WinStatus.KILLERS || winStatus == GameUtils.WinStatus.PASSENGERS)) {
                return GameUtils.WinStatus.NONE;
            }

            return GameUtils.WinStatus.NOT_MODIFY;
        });
    }
}
