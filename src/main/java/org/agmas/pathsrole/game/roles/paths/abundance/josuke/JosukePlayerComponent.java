package org.agmas.pathsrole.game.roles.paths.abundance.josuke;

import static io.wifi.starrailexpress.api.SparseRoleSlotKey.registered;

import io.wifi.starrailexpress.api.RoleComponent;
import io.wifi.starrailexpress.contract.state.SafeSparseRoleSlotKey;
import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.init.ModRoles;
import org.agmas.noellesroles.init.ModEffects;
import org.jetbrains.annotations.NotNull;
import org.ladysnake.cca.api.v3.component.tick.ClientTickingComponent;
import org.ladysnake.cca.api.v3.component.tick.ServerTickingComponent;

public class JosukePlayerComponent
        implements RoleComponent, ServerTickingComponent, ClientTickingComponent {

    public static final SafeSparseRoleSlotKey<JosukePlayerComponent> KEY = PathsroleComponents.JOSUKE_PLAYER_KEY;

    @Override
    public Player getPlayer() {
        return player;
    }

    private final Player player;
    private int reviveCooldown;
    private boolean kiraWarnActive;
    /** 吉良感应半径（格）。 */
    private static final double KIRA_WARN_RADIUS = 5.0D;
    /** 感应提示的发送间隔（tick），避免每 tick 刷屏。 */
    private static final int KIRA_WARN_INTERVAL = 10;
    /** serverTick 异常日志节流（避免故障时每 tick 刷屏）。 */
    private static final java.util.concurrent.atomic.AtomicLong LAST_TICK_ERROR_LOG_MS =
            new java.util.concurrent.atomic.AtomicLong(0L);

    public JosukePlayerComponent(Player player) {
        this.player = player;
    }

    @Override
    public void init() {
        reviveCooldown = 0;
        kiraWarnActive = false;
        if (!player.level().isClientSide()) {
            SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.getNullable(player);
            if (armor != null) {
                armor.setArmor(1);
            }
        }
        this.sync();
    }

    public int getReviveCooldown() {
        return reviveCooldown;
    }

    public boolean isReviveReady() {
        return reviveCooldown <= 0;
    }

    public void startReviveCooldown() {
        reviveCooldown = 2 * 60 * 20;
        sync();
    }

    @Override
    public void clear() {
        if (player.level() != null && !player.level().isClientSide()) {
            SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.getNullable(player);
            if (armor != null) {
                armor.setArmor(0);
            }
        }
        player.removeEffect(MobEffects.DIG_SPEED);
        reviveCooldown = 0;
        if (kiraWarnActive) {
            kiraWarnActive = false;
            clearKiraWarnMessage();
        }
        this.sync();
    }

    public void sync() {
        registered(KEY).sync(this.player);
    }

    @Override
    public void serverTick() {
        try {
            tickServer();
        } catch (Throwable t) {
            // 上游组件 tick 循环没有异常保护，这里兜底避免单个异常打断服务端玩家 tick
            long now = System.currentTimeMillis();
            long last = LAST_TICK_ERROR_LOG_MS.get();
            if (now - last > 5000L && LAST_TICK_ERROR_LOG_MS.compareAndSet(last, now)) {
                org.agmas.pathsrole.PathsRoleMod.LOGGER.warn("[pathsrole] Josuke serverTick failed for {}",
                        player != null ? player.getUUID() : null, t);
            }
        }
    }

    private void tickServer() {
        if (player == null || player.level() == null || player.level().isClientSide()) {
            return;
        }
        if (!(player instanceof ServerPlayer self) || self.isRemoved() || self.hasDisconnected()) {
            return;
        }
        SREGameWorldComponent gameWorldComponent = SREGameWorldComponent.KEY.getNullable(player.level());
        if (gameWorldComponent == null || !gameWorldComponent.isRunning())
            return;
        if (!gameWorldComponent.isRole(player, ModRoles.JOSUKE))
            return;

        if (reviveCooldown > 0) {
            reviveCooldown--;
            if (reviveCooldown == 0 || reviveCooldown % 20 == 0) {
                sync();
            }
        }

        if (!player.hasEffect(MobEffects.DIG_SPEED)) {
            player.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, -1, 1, false, false, true));
        }

        // 吉良感应必须在服务端做：客户端角色表按观察者裁剪，看不到别人的杀手角色（isRole 恒 false）。
        if (self.tickCount % KIRA_WARN_INTERVAL == 0) {
            boolean warn = !self.isSpectator()
                    && !self.hasEffect(ModEffects.SAFE_TIME)
                    && hasKiraNearby(gameWorldComponent, self);
            if (warn) {
                sendActionBar(self, Component.translatable("message.pathsrole.josuke.kira_nearby")
                        .withStyle(ChatFormatting.RED));
            } else if (kiraWarnActive) {
                // 离开范围后清掉残留的动作栏提示
                clearKiraWarnMessage();
            }
            kiraWarnActive = warn;
        }
    }

    /** 服务端判定：5 格内存活的吉良吉影。 */
    private boolean hasKiraNearby(SREGameWorldComponent gameWorldComponent, ServerPlayer self) {
        if (!(self.level() instanceof ServerLevel serverLevel)) {
            return false;
        }
        double radiusSqr = KIRA_WARN_RADIUS * KIRA_WARN_RADIUS;
        for (ServerPlayer other : serverLevel.players()) {
            if (other == null || other == self || other.isRemoved() || other.hasDisconnected() || !other.isAlive()) {
                continue;
            }
            // 与上游存活判定保持一致：旁观/创造/休息等特殊状态不算存活
            if (!GameUtils.isPlayerAliveAndSurvival(other)) {
                continue;
            }
            if (gameWorldComponent.isRole(other, ModRoles.KIRA) && other.distanceToSqr(self) <= radiusSqr) {
                return true;
            }
        }
        return false;
    }

    private void sendActionBar(ServerPlayer self, Component message) {
        if (self.isRemoved() || self.hasDisconnected()) {
            return;
        }
        self.displayClientMessage(message, true);
    }

    private void clearKiraWarnMessage() {
        if (player instanceof ServerPlayer sp && !sp.isRemoved() && !sp.hasDisconnected()) {
            sp.displayClientMessage(Component.empty(), true);
        }
    }

    @Override
    public boolean shouldSyncWith(ServerPlayer player) {
        // 只同步给本人：复活冷却/击杀记录这些是私密数据，原来默认同步给全服
        return this.player == player;
    }

    @Override
    public void clientTick() {
        var gameWorldComponent = SREGameWorldComponent.KEY.get(player.level());
        if (gameWorldComponent == null || !gameWorldComponent.isRunning()) {
            return;
        }
        if (!gameWorldComponent.isRole(player, ModRoles.JOSUKE)) {
            return;
        }

        if (reviveCooldown > 0) {
            reviveCooldown--;
        }
        // 吉良感应已移到服务端 serverTick（客户端看不到他人的隐藏角色）。
    }

    @Override
    public void writeToSyncNbt(@NotNull CompoundTag tag, HolderLookup.Provider registryLookup) {
        tag.putInt("ReviveCooldown", reviveCooldown);
    }

    @Override
    public void readFromSyncNbt(@NotNull CompoundTag tag, HolderLookup.Provider registryLookup) {
        reviveCooldown = tag.getInt("ReviveCooldown");
    }
    
    @Override
    public void writeToNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        tag.putInt("ReviveCooldown", reviveCooldown);
    }

    @Override
    public void readFromNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        reviveCooldown = tag.getInt("ReviveCooldown");
    }
}