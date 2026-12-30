package org.agmas.pathsrole.game.roles.paths.abundance.pig;

import static io.wifi.starrailexpress.api.SparseRoleSlotKey.registered;

import io.wifi.starrailexpress.api.RoleComponent;
import io.wifi.starrailexpress.contract.state.SafeSparseRoleSlotKey;
import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerTaskComponent;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.util.PlayerStaminaGetter;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.init.ModRoles;
import org.jetbrains.annotations.NotNull;
import org.ladysnake.cca.api.v3.component.tick.ClientTickingComponent;
import org.ladysnake.cca.api.v3.component.tick.ServerTickingComponent;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class PigPlayerComponent implements RoleComponent, ServerTickingComponent, ClientTickingComponent {

    public static final SafeSparseRoleSlotKey<PigPlayerComponent> KEY = PathsroleComponents.PIG_PLAYER_KEY;

    private static final int DASH_TICKS = 5;
    private static final int INV_CHECK_INTERVAL = 100;
    private static final double TARGET_RANGE = 2.5D;
    private static final double KNOCKBACK_PER_BLOCK = 0.5D;
    /** 丰饶猪睡觉技能持续时间：40 秒。空中触发时会先落到地面再开始计时；期间锁定移动/交互/喂食并无敌，结束后才完成 SLEEP 任务。 */
    public static final int SLEEP_DURATION_TICKS = 40 * 20;
    private static Field sleepTaskTimerField;
    private static boolean sleepTaskTimerResolved = false;

    private final Player player;
    private int dashTicks = 0;
    private boolean hitThisDash = false;
    private int feedCompleteCount = 0;
    private final Map<UUID, Integer> feedCooldowns = new HashMap<>();

    private boolean isInPigForm = false;
    private UUID skinOwnerUuid = Util.NIL_UUID;
    private int invCheckTick = 0;
    private int sleepTicks = 0;
    private boolean sleepLanded = false;
    private boolean winTriggered = false;
    private boolean persistentWinTriggered = false;

    public PigPlayerComponent(Player player) {
        this.player = player;
    }

    @Override
    public Player getPlayer() {
        return player;
    }

    @Override
    public boolean shouldSyncWith(ServerPlayer p) {
        return true;
    }

    public void sync() {
        registered(KEY).sync(player);
    }

    public boolean isInPigForm() {
        return isInPigForm;
    }

    public UUID getSkinOwnerUuid() {
        return skinOwnerUuid;
    }

    public boolean isSleeping() {
        return sleepTicks > 0;
    }

    /** 是否已落地并进入正式睡眠（空中触发后先下落，落地才开始计时与趴睡姿态）。 */
    public boolean isSleepLanded() {
        return sleepTicks > 0 && sleepLanded;
    }

    public int getSleepTicks() {
        return sleepTicks;
    }

    public boolean hasWinTriggered() {
        return winTriggered || persistentWinTriggered;
    }

    public void markWinTriggered() {
        if (winTriggered) return;
        winTriggered = true;
        sync();
    }

    public void resetRoundState() {
        winTriggered = false;
        persistentWinTriggered = false;
        sleepTicks = 0;
        sleepLanded = false;
    }

    public boolean startSleep() {
        if (player == null || player.level() == null || player.level().isClientSide()) return false;
        if (sleepTicks > 0) return false;
        sleepTicks = SLEEP_DURATION_TICKS;
        // 已站在地面/坐在载具上直接进入睡眠；空中则由服务端 tick 等落地后再开始计时
        sleepLanded = player.onGround() || player.isPassenger();
        dashTicks = 0;
        hitThisDash = false;
        sync();
        return true;
    }

    public void cancelSleeping() {
        if (sleepTicks <= 0 && !sleepLanded) return;
        sleepTicks = 0;
        sleepLanded = false;
        sync();
    }

    public static boolean setSleepTaskTimer(SREPlayerTaskComponent.SleepTask task, int ticks) {
        if (task == null) return false;
        Field field = resolveSleepTaskTimerField();
        if (field == null) return false;
        try {
            field.setInt(task, Math.max(0, ticks));
            return true;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("[pathsrole] Failed to write pig sleep task timer", t);
            return false;
        }
    }

    private static Field resolveSleepTaskTimerField() {
        if (!sleepTaskTimerResolved) {
            sleepTaskTimerResolved = true;
            try {
                Field field = SREPlayerTaskComponent.SleepTask.class.getDeclaredField("timer");
                if (field.trySetAccessible()) {
                    sleepTaskTimerField = field;
                }
            } catch (Throwable t) {
                PathsRoleMod.LOGGER.warn("[pathsrole] Cannot resolve SleepTask.timer for pig sleep skill", t);
            }
        }
        return sleepTaskTimerField;
    }

    public void setPigForm(boolean form, UUID skinUuid) {
        this.isInPigForm = form;
        this.skinOwnerUuid = skinUuid != null ? skinUuid : Util.NIL_UUID;
        if (!form) {
            this.sleepTicks = 0;
            this.sleepLanded = false;
        }
        // 碰撞箱/眼高/相机高度都依赖 dimensions，形态一变必须刷新，否则服务端一直是人类体型。
        if (player != null && player.level() != null) {
            player.refreshDimensions();
        }
        sync();
    }

    @Override
    public void init() {
        dashTicks = 0;
        hitThisDash = false;
        feedCompleteCount = 0;
        feedCooldowns.clear();
        sleepTicks = 0;
        sleepLanded = false;
        winTriggered = false;
        persistentWinTriggered = false;

        if (!player.level().isClientSide() && !PigEvents.isCursedPig(player)) {
            SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.getNullable(player);
            if (armor != null) {
                armor.setArmor(5);
            }
        }

        this.isInPigForm = true;
        this.skinOwnerUuid = player.getUUID();
        PigFormHelper.clearTransformExpiry(player.getUUID());
        if (player != null && player.level() != null) {
            player.refreshDimensions();
        }

        sync();
    }

    @Override
    public void clear() {
        boolean wasWinTriggered = this.winTriggered;
        if (player != null && PigEvents.shouldPreservePigStateOnRoleRemoval(player)) {
            int currentArmor = 0;
            SREArmorPlayerComponent armorComp = SREArmorPlayerComponent.KEY.getNullable(player);
            if (armorComp != null) {
                currentArmor = armorComp.getArmor();
            }
            PigEvents.capturePigStateForRevert(
                    player, currentArmor, feedCompleteCount, feedCooldowns, isInPigForm, skinOwnerUuid);
        }
        if (player != null && player.level() != null && !player.level().isClientSide() && !PigEvents.isCursedPig(player)) {
            SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.getNullable(player);
            if (armor != null) {
                armor.setArmor(0);
            }
        }
        dashTicks = 0;
        hitThisDash = false;
        feedCompleteCount = 0;
        feedCooldowns.clear();
        sleepTicks = 0;
        sleepLanded = false;
        winTriggered = false;
        if (wasWinTriggered) {
            persistentWinTriggered = true;
        }

        this.isInPigForm = false;
        this.skinOwnerUuid = Util.NIL_UUID;
        PigFormHelper.clearTransformExpiry(player.getUUID());
        if (player != null && player.level() != null) {
            player.refreshDimensions();
        }

        sync();
    }

    void restoreFeedState(int feedCount, Map<UUID, Integer> cooldowns) {
        this.feedCompleteCount = Math.max(0, feedCount);
        this.feedCooldowns.clear();
        if (cooldowns != null && !cooldowns.isEmpty()) {
            this.feedCooldowns.putAll(cooldowns);
        }
    }

    @Override
    public void clientTick() {
        if (player == null || player.level() == null) {
            return;
        }
        float expectedEyeHeight = player.getDimensions(player.getPose()).eyeHeight();
        if (Math.abs(player.getEyeHeight() - expectedEyeHeight) > 1.0e-3F) {
            player.refreshDimensions();
        }
        // 睡觉计时由服务端权威维护（落地后每 tick 同步一次剩余 tick）；客户端只在已落地时本地递减用于动画/输入锁插值。
        if (sleepTicks > 0 && sleepLanded) {
            sleepTicks--;
        }
    }

    public boolean useChargeSkill() {
        if (player.level() == null)
            return false;
        if (isSleeping())
            return false;
        if (!(player instanceof ServerPlayer sp) || !PlayerParticipation.isActive(player))
            return false;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
        if (gameWorld == null || !gameWorld.isRole(player, ModRoles.PIG) || !gameWorld.isSkillAvailable)
            return false;

        dashTicks = DASH_TICKS;
        hitThisDash = false;

        sp.swing(InteractionHand.MAIN_HAND, true);

        Player pointBlank = findTargetInFront(sp);
        if (pointBlank != null) {
            performCharge(sp, pointBlank);
            hitThisDash = true;
            dashTicks = 0;
        } else {
            applyDashVelocity(sp);
        }

        sp.setSprinting(false);
        if (player instanceof PlayerStaminaGetter stamina) {
            stamina.starrailexpress$setStamina(0f);
        }
        ServerLevel level = sp.serverLevel();
        if (level != null) {
            level.playSound(null, sp.getX(), sp.getY(), sp.getZ(),
                    SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0f, 0.8f);
        }
        sync();
        return true;
    }

    @Override
    public void serverTick() {
        if (player == null || player.level() == null) return;

        if (player instanceof ServerPlayer sp
                && !PigEvents.isCursedPig(sp)
                && PigFormHelper.getTransformExpiry(sp.getUUID()) == null) {
            SREGameWorldComponent gw = SREGameWorldComponent.KEY.getNullable(sp.level());
            if (gw != null && gw.isRole(sp, ModRoles.PIG)) {
                boolean expectedPigForm = gw.getGameStatus() == SREGameWorldComponent.GameStatus.INITIATING
                        || (gw.isRunning() && PlayerParticipation.isActive(sp));
                if (expectedPigForm != isInPigForm) {
                    setPigForm(expectedPigForm, expectedPigForm ? sp.getUUID() : Util.NIL_UUID);
                }
            }
        }

        if (sleepTicks > 0) {
            tickSleep();
        }

        if (isCurrentlyPig()) {
            enforcePigTaskWhitelist();
        }

        for (Map.Entry<UUID, Integer> entry : feedCooldowns.entrySet()) {
            if (entry.getValue() > 0) {
                entry.setValue(entry.getValue() - 1);
            }
        }

        if (++invCheckTick >= INV_CHECK_INTERVAL) {
            invCheckTick = 0;
            if (isCurrentlyPig()) {
                boolean hasItem = false;
                try {
                    var inv = player.getInventory();
                    for (int i = 0; i < inv.getContainerSize(); i++) {
                        if (!inv.getItem(i).isEmpty()) {
                            hasItem = true;
                            break;
                        }
                    }
                } catch (Exception ignored) {
                }
                if (hasItem) {
                    clearInventory();
                }
            }
        }

        if (dashTicks <= 0)
            return;
        if (!(player instanceof ServerPlayer sp) || !PlayerParticipation.isActive(player)) {
            dashTicks = 0;
            return;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
        if (gameWorld != null && !gameWorld.isSkillAvailable) {
            dashTicks = 0;
            return;
        }

        applyDashVelocity(sp);
        kickOpenNearbyDoors(sp);

        if (!hitThisDash) {
            Player target = findTargetInFront(sp);
            if (target != null) {
                performCharge(sp, target);
                hitThisDash = true;
                dashTicks = 0;
                Vec3 v = sp.getDeltaMovement();
                Vec3 stopped = new Vec3(0, v.y, 0);
                sp.setDeltaMovement(stopped);
                if (sp.connection != null) {
                    sp.connection.send(new ClientboundSetEntityMotionPacket(sp.getId(), stopped));
                }
                return;
            }
        }
        dashTicks--;
    }

    /**
     * 服务端兜底：丰饶猪只允许 SLEEP / EAT / DRINK 三类任务。任何非白名单任务（MANIC 修饰符的 ManicTask、
     * DLC 任务、小游戏轮换任务、被 preferred/bias 替换或换职业残留的任务）一出现就移除；
     * 移除后若没有任务，立即通过公开的 generateTask() 补一个（走正常生成策略/权重白名单；若结果仍非白名单，
     * 例如 MANIC 修饰符强制返回 ManicTask，则丢弃并在 1 秒后重试，避免每 tick 空转）。
     * 正常情况下 QuestEvents 的权重白名单已拦住生成，这里只处理绕过事件或历史残留。
     */
    private void enforcePigTaskWhitelist() {
        if (!(player instanceof ServerPlayer sp) || sp.isRemoved()) return;
        if (!PigEvents.isPigTaskRestricted(sp)) return;
        SREPlayerTaskComponent taskComp = SREPlayerTaskComponent.KEY.getNullable(sp);
        if (taskComp == null || taskComp.tasks.isEmpty()) return;
        boolean removed = false;
        var it = taskComp.tasks.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (!PigEvents.isAllowedPigTaskName(entry.getKey().name())) {
                it.remove();
                taskComp.parallelTaskTypes.remove(entry.getKey());
                removed = true;
            }
        }
        if (!removed) return;
        if (taskComp.tasks.isEmpty() && taskComp.nextTaskTimer <= 0) {
            // generateTask() 仅在 tasks 为空时生效；MANIC 会直接返回 ManicTask，此时保持空任务并推迟重试
            SREPlayerTaskComponent.TrainTask replacement = taskComp.generateTask();
            if (replacement != null && PigEvents.isAllowedPigTaskName(replacement.getType().name())) {
                taskComp.tasks.put(replacement.getType(), replacement);
                taskComp.timesGotten.put(replacement.getType(),
                        taskComp.timesGotten.getOrDefault(replacement.getType(), 0) + 1);
                taskComp.parallelTaskGenerated = false;
                taskComp.currentTaskAge = 0;
            } else {
                taskComp.nextTaskTimer = 20;
            }
        }
        taskComp.sync();
    }

    private void tickSleep() {
        if (!(player instanceof ServerPlayer sp)) {
            sleepTicks = 0;
            return;
        }
        if (sp.isRemoved() || !sp.isAlive() || sp.isSpectator() || PigEvents.isCursedPig(sp)
                || !PlayerParticipation.isActive(sp)) {
            cancelSleeping();
            return;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(sp.level());
        if (gameWorld == null || !gameWorld.isRole(sp, ModRoles.PIG)) {
            cancelSleeping();
            return;
        }
        SREPlayerTaskComponent taskComp = SREPlayerTaskComponent.KEY.getNullable(sp);
        SREPlayerTaskComponent.TrainTask task = taskComp != null
                ? taskComp.tasks.get(SREPlayerTaskComponent.Task.SLEEP) : null;
        if (!(task instanceof SREPlayerTaskComponent.SleepTask sleepTask) || task.isFulfilled(sp)) {
            cancelSleeping();
            return;
        }
        if (!sleepLanded) {
            // 睡觉不得悬在空中：关闭飞行并保持重力，等落到地面/载具后再开始 40 秒计时与趴睡姿态
            sp.fallDistance = 0.0F;
            if (sp.getAbilities().flying) {
                sp.getAbilities().flying = false;
                sp.onUpdateAbilities();
            }
            if (!sp.onGround() && !sp.isPassenger()) {
                return;
            }
            sleepLanded = true;
            sp.setDeltaMovement(Vec3.ZERO);
            sp.hurtMarked = true;
            if (sp.connection != null) {
                sp.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(
                        sp.getId(), Vec3.ZERO));
            }
            sync();
        }
        sleepTicks--;
        int remaining = Math.max(0, sleepTicks);
        if (!setSleepTaskTimer(sleepTask, remaining)) {
            PathsRoleMod.LOGGER.warn("[pathsrole] Failed to update pig sleep task timer for {}", sp.getUUID());
        }
        if (sleepTicks <= 0) {
            sleepTicks = 0;
            sync();
        } else if (sleepTicks % 20 == 0) {
            // 每秒校准一次客户端睡眠计时（同步剩余 tick 会重置本地倒计时），避免两端动画/输入锁错位
            sync();
        }
    }

    public void onFeedComplete() {
        if (player == null || player.isRemoved())
            return;
        if (player.level() == null || player.level().isClientSide())
            return;
        if (!isCurrentlyPig() || PigEvents.isCursedPig(player))
            return;

        feedCompleteCount++;
        if (feedCompleteCount >= 4) {
            feedCompleteCount = 0;
            SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.getNullable(player);
            if (armor != null) {
                armor.addArmor(1);
            }
        }
        sync();
    }

    public boolean canFeed(UUID feederId) {
        return feedCooldowns.getOrDefault(feederId, 0) <= 0;
    }

    public void setFeedCooldown(UUID feederId) {
        feedCooldowns.put(feederId, 30 * 20);
    }

    private void applyDashVelocity(ServerPlayer sp) {
        float yawRad = (float) Math.toRadians(sp.getYRot());
        double dirX = -Math.sin(yawRad);
        double dirZ = Math.cos(yawRad);
        double perTick = 5.0 / DASH_TICKS;
        Vec3 motion = new Vec3(dirX * perTick, Math.max(sp.getDeltaMovement().y, 0.05D), dirZ * perTick);
        sp.setDeltaMovement(motion);
        sp.hurtMarked = true;
        if (sp.connection != null) {
            sp.connection.send(new ClientboundSetEntityMotionPacket(sp.getId(), motion));
        }
    }

    private Player findTargetInFront(ServerPlayer sp) {
        if (sp == null || sp.level() == null)
            return null;
        Vec3 selfPos = sp.position();
        float yawRad = (float) Math.toRadians(sp.getYRot());
        Vec3 forward = new Vec3(-Math.sin(yawRad), 0, Math.cos(yawRad));

        Player best = null;
        double bestDist = Double.MAX_VALUE;
        for (Player p : sp.level().players()) {
            if (p == sp || !PlayerParticipation.isActive(p))
                continue;
            Vec3 to = flatten(p.position().subtract(selfPos));
            double dist = to.length();
            if (dist > TARGET_RANGE)
                continue;
            if (Math.abs(p.getY() - selfPos.y) > 2.0)
                continue;
            if (dist > 1.0e-4 && forward.dot(to.normalize()) < 0.3D)
                continue;
            if (dist < bestDist) {
                bestDist = dist;
                best = p;
            }
        }
        return best;
    }

    private void performCharge(ServerPlayer sp, Player target) {
        if (sp == null || target == null)
            return;
        Vec3 dir = flatten(target.position().subtract(sp.position()));
        if (dir.lengthSqr() < 1.0e-4)
            dir = flatten(sp.getLookAngle());
        dir = dir.normalize();

        double strength = 5.0 * KNOCKBACK_PER_BLOCK;
        target.push(dir.x * strength, 0.168D, dir.z * strength);
        if (target instanceof ServerPlayer stp) {
            stp.hurtMarked = true;
            stp.connection.send(new ClientboundSetEntityMotionPacket(stp.getId(), stp.getDeltaMovement()));
        }

        target.setLastHurtByMob(sp);
        target.setLastHurtByPlayer(sp);

        ServerLevel level = sp.serverLevel();
        if (level != null) {
            level.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 1.0f, 1.0f);
        }
    }

    private void kickOpenNearbyDoors(ServerPlayer sp) {
        if (!(sp.level() instanceof ServerLevel level))
            return;
        BlockPos base = sp.blockPosition();
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                for (int dy = 0; dy <= 2; dy++)
                    openBlock(level, base.offset(dx, dy, dz));
    }

    private static void openBlock(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null)
            return;
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(BlockStateProperties.OPEN) || state.getValue(BlockStateProperties.OPEN))
            return;

        // 上锁/被卡死/爆破中的列车门不能被冲刺硬撞开（原来只要带 OPEN 属性就一律置 true，
        // 会直接开驾驶舱门、上锁客房门，并把 SmallDoorBlockEntity 的状态撕裂）
        BlockPos doorPos = pos;
        net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof io.wifi.starrailexpress.content.block_entity.SmallDoorBlockEntity)
                && state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            doorPos = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
                    ? pos.above()
                    : pos.below();
            be = level.getBlockEntity(doorPos);
        }
        if (be instanceof io.wifi.starrailexpress.content.block_entity.SmallDoorBlockEntity door) {
            String keyName = door.getKeyName();
            if (door.isBlasted() || door.isJammed() || door.isInCooldown()
                    || (keyName != null && !keyName.isEmpty())) {
                return;
            }
        }

        level.setBlockAndUpdate(pos, state.setValue(BlockStateProperties.OPEN, true));
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            BlockPos otherHalf = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
                    ? pos.above()
                    : pos.below();
            BlockState otherState = level.getBlockState(otherHalf);
            if (otherState.hasProperty(BlockStateProperties.OPEN) && !otherState.getValue(BlockStateProperties.OPEN)) {
                level.setBlockAndUpdate(otherHalf, otherState.setValue(BlockStateProperties.OPEN, true));
            }
        }
    }

    private static Vec3 flatten(Vec3 v) {
        if (v == null)
            return Vec3.ZERO;
        return new Vec3(v.x, 0, v.z);
    }

    @Override
    public void readFromSyncNbt(@NotNull CompoundTag tag, HolderLookup.Provider p) {
        readFromNbt(tag, p);
        if (tag.contains("IsInPigForm")) {
            isInPigForm = tag.getBoolean("IsInPigForm");
        }
        if (tag.contains("SkinOwnerUuid")) {
            skinOwnerUuid = tag.getUUID("SkinOwnerUuid");
        }
        if (tag.contains("SleepTicks")) {
            sleepTicks = Math.max(0, tag.getInt("SleepTicks"));
        }
        if (tag.contains("SleepLanded")) {
            sleepLanded = tag.getBoolean("SleepLanded");
        }
        // 客户端收到同步后也要刷新尺寸，否则相机高度/判定一直是人类体型
        if (player != null && player.level() != null) {
            player.refreshDimensions();
        }
    }

    @Override
    public void writeToNbt(CompoundTag tag, HolderLookup.Provider p) {
        // 只落盘真正需要跨存档保留的喂食进度与胜利标记；
        // IsInPigForm / SkinOwnerUuid / SleepTicks 是局内瞬态，落盘会导致异常重启后大厅卡猪或卡睡眠。
        tag.putInt("FeedCompleteCount", feedCompleteCount);
        tag.putBoolean("WinTriggered", winTriggered);
        tag.putBoolean("PersistentWinTriggered", persistentWinTriggered);
    }

    @Override
    public void writeToSyncNbt(CompoundTag tag, HolderLookup.Provider p) {
        tag.putInt("FeedCompleteCount", feedCompleteCount);
        tag.putBoolean("IsInPigForm", isInPigForm);
        tag.putUUID("SkinOwnerUuid", skinOwnerUuid);
        tag.putInt("SleepTicks", sleepTicks);
        tag.putBoolean("SleepLanded", sleepLanded);
        tag.putBoolean("WinTriggered", winTriggered);
        tag.putBoolean("PersistentWinTriggered", persistentWinTriggered);
    }

    @Override
    public void readFromNbt(CompoundTag tag, HolderLookup.Provider p) {
        feedCompleteCount = tag.getInt("FeedCompleteCount");
        winTriggered = tag.getBoolean("WinTriggered");
        persistentWinTriggered = tag.getBoolean("PersistentWinTriggered");
    }

    private boolean isCurrentlyPig() {
        if (player == null || player.level() == null)
            return false;
        if (PigEvents.isCursedPig(player))
            return true;
        SREGameWorldComponent gw = SREGameWorldComponent.KEY.getNullable(player.level());
        return gw != null && gw.isRole(player, ModRoles.PIG);
    }

    public void clearInventory() {
        if (player.isRemoved())
            return;
        if (player.level() == null || player.level().isClientSide())
            return;
        if (!isCurrentlyPig())
            return;
        var inv = player.getInventory();
        try {
            for (int i = 0; i < inv.getContainerSize(); i++) {
                if (!inv.getItem(i).isEmpty()) {
                    inv.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
                }
            }
            inv.setChanged();
        } catch (Exception ignored) {
        }
        if (player.containerMenu != null) {
            try {
                player.containerMenu.broadcastChanges();
            } catch (Exception ignored) {
            }
        }
    }
}