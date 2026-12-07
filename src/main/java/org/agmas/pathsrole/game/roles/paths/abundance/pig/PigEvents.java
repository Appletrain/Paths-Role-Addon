package org.agmas.pathsrole.game.roles.paths.abundance.pig;

import io.wifi.starrailexpress.SRE;
import io.wifi.starrailexpress.api.RoleMethodDispatcher;
import io.wifi.starrailexpress.rules.ArmorRules;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREAbilityPlayerComponent;
import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerPsychoComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.cca.SREPlayerTaskComponent;
import io.wifi.starrailexpress.cca.SRERoleDataPlayerComponent;
import io.wifi.starrailexpress.content.item.CocktailItem;
import io.wifi.starrailexpress.event.AfterShieldAllowPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.OnGameEnd;
import io.wifi.starrailexpress.event.OnPlayerDeath;
import io.wifi.starrailexpress.event.OnShieldBroken;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.HoneyBottleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PotionItem;
import org.agmas.harpymodloader.events.GameInitializeEvent;
import org.agmas.harpymodloader.events.ModdedRoleAssigned;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.init.ModRoles;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class PigEvents {

    private PigEvents() {
    }

    private static final Set<UUID> PIG_PLAYERS = new HashSet<>();
    private static final Map<UUID, Integer> PIG_SHIELD_BREAK_COUNT = new HashMap<>();
    private static final Map<UUID, Long> LAST_SHIELD_BREAK_TICK = new HashMap<>();
    private static final Set<UUID> CURSED_PIGS = new HashSet<>();
    private static final Map<UUID, PigStateSnapshot> SAVED_PIG_STATES = new HashMap<>();
    private static final int CURSE_BREAK_THRESHOLD = 5;
    private static final long SNAPSHOT_MAX_AGE_TICKS = 2L;

    private record PigStateSnapshot(
            int armor,
            int feedCompleteCount,
            Map<UUID, Integer> feedCooldowns,
            boolean wasInPigForm,
            UUID skinOwnerUuid,
            long capturedGameTime) {
    }

    public static void register() {
        // 护甲可被穿透的死亡原因：猪猪掉出列车和AFK死亡不保护
        ArmorRules.canStickArmor.add((deathInfo -> {
            if (deathInfo == null || deathInfo.deathReason() == null)
                return false;
            // 只对丰饶猪生效：原来这条规则会篡改全服所有职业的护盾规则
            if (!isPig(deathInfo.victim()))
                return false;
            String path = deathInfo.deathReason().getPath();
            return path.equals(GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.getPath())
                    || path.equals(GameConstants.DeathReasons.DEATH_AFK.getPath());
        }));

        // 护盾被击破时掉落 1 块猪排 + 施加反胃 + 累计诅咒计数
        OnShieldBroken.EVENT.register((victim, killer) -> {
            if (victim == null || victim.level() == null || victim.level().isClientSide())
                return;
            if (!isPig(victim) || isCursedPig(victim))
                return;
            if (!(victim instanceof ServerPlayer spVictim))
                return;
            LAST_SHIELD_BREAK_TICK.put(spVictim.getUUID(), spVictim.level().getGameTime());
            handlePigShieldBroken(spVictim, killer);
        });

        // 猪猪真正死亡时全服播放杀猪嚎叫
        OnPlayerDeath.EVENT.register((victim, deathReason) -> {
            if (victim == null || victim.level() == null)
                return;
            if (!isPig(victim))
                return;
            if (victim.level().isClientSide())
                return;
            var players = victim.level().players();
            if (players == null)
                return;
            players.forEach(p -> {
                if (p != null)
                    p.playNotifySound(SoundEvents.PIG_DEATH, SoundSource.PLAYERS, 3.0F, 1.0F);
            });

            // 猪死后必须退出猪形态：否则变旁观后仍然套用猪的碰撞箱/眼高，并且被
            // 「猪不能交互」的拦截锁死，无法换人观战。
            PigPlayerComponent deadComp = PathsroleComponents.PIG_PLAYER_KEY.getNullable(victim);
            if (deadComp != null && deadComp.isInPigForm()) {
                deadComp.setPigForm(false, net.minecraft.Util.NIL_UUID);
                if (victim instanceof ServerPlayer deadSp) {
                    deadSp.refreshDimensions();
                }
            }
            CURSED_PIGS.remove(victim.getUUID());
        });

        // 护盾拦截所有死因（包括无 killer 的巫毒/毒药与穿透击杀），排除掉落列车和AFK；
        // 并通过 LAST_SHIELD_BREAK_TICK 去重，防止 forceDeath 在 OnShieldBroken 后二次扣甲掉肉。
        AfterShieldAllowPlayerDeathWithKiller.EVENT.register((player, killer, deathReason) -> {
            if (player == null || player.level() == null)
                return true;
            if (!isPig(player) || isCursedPig(player) || player.level().isClientSide() || deathReason == null)
                return true;
            if (!(player instanceof ServerPlayer spVictim))
                return true;

            String path = deathReason.getPath();
            if (path == null)
                return true;

            if (path.equals(GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.getPath())
                    || path.equals(GameConstants.DeathReasons.DEATH_AFK.getPath())) {
                return true;
            }

            long nowTick = spVictim.level().getGameTime();
            Long lastBreakTick = LAST_SHIELD_BREAK_TICK.get(spVictim.getUUID());
            if (lastBreakTick != null && lastBreakTick == nowTick) {
                // 同一次 killPlayer 调用中 OnShieldBroken 已消耗 1 层护盾并掉落 1 块猪排，直接抵消死亡
                return false;
            }

            var armorKey = SREArmorPlayerComponent.KEY;
            if (armorKey == null)
                return true;
            SREArmorPlayerComponent armor = armorKey.getNullable(spVictim);
            if (armor == null || armor.getArmor() <= 0)
                return true;

            armor.removeArmor();
            LAST_SHIELD_BREAK_TICK.put(spVictim.getUUID(), nowTick);
            handlePigShieldBroken(spVictim, killer);
            return false;
        });

        // ==================== 阻止猪猪所有交互行为 ====================

        // 1. 阻止猪猪使用物品（空气右键）
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (world == null || player == null || hand == null)
                return InteractionResultHolder.pass(ItemStack.EMPTY);
            if (world.isClientSide() || !isPig(player))
                return InteractionResultHolder.pass(ItemStack.EMPTY);
            if (!GameUtils.isPlayerAliveAndSurvival(player) || !GameUtils.isGameRunning(player))
                return InteractionResultHolder.pass(ItemStack.EMPTY);
            ItemStack held = player.getItemInHand(hand);
            return InteractionResultHolder.consume(held != null ? held : ItemStack.EMPTY);
        });

        // 2. 阻止猪猪右键方块（放置/使用方块），但允许右键床睡觉
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world == null || player == null || hitResult == null)
                return InteractionResult.PASS;
            if (world.isClientSide() || !isPig(player))
                return InteractionResult.PASS;
            if (!GameUtils.isPlayerAliveAndSurvival(player) || !GameUtils.isGameRunning(player))
                return InteractionResult.PASS;
            if (world.getBlockState(hitResult.getBlockPos()).getBlock() instanceof net.minecraft.world.level.block.BedBlock)
                return InteractionResult.PASS;
            return InteractionResult.FAIL;
        });

        // 3. 阻止猪猪破坏方块
        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) -> {
            if (world == null || player == null || pos == null)
                return InteractionResult.PASS;
            if (world.isClientSide() || !isPig(player))
                return InteractionResult.PASS;
            if (!GameUtils.isPlayerAliveAndSurvival(player) || !GameUtils.isGameRunning(player))
                return InteractionResult.PASS;
            return InteractionResult.FAIL;
        });

        // 4. 阻止猪猪攻击实体
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world == null || player == null || entity == null)
                return InteractionResult.PASS;
            if (world.isClientSide() || !isPig(player))
                return InteractionResult.PASS;
            if (!GameUtils.isPlayerAliveAndSurvival(player) || !GameUtils.isGameRunning(player))
                return InteractionResult.PASS;
            return InteractionResult.FAIL;
        });

        // 猪猪不能右键实体（但其他玩家仍可喂食猪猪）
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world == null || player == null || hand == null || entity == null)
                return InteractionResult.PASS;
            // 猪猪自己右键任何实体都拦截（死后/局外不再拦截，否则旁观会被锁死）
            if (isPig(player) && !world.isClientSide()) {
                if (!GameUtils.isPlayerAliveAndSurvival(player) || !GameUtils.isGameRunning(player))
                    return InteractionResult.PASS;
                return InteractionResult.FAIL;
            }

            if (!(player instanceof ServerPlayer feeder))
                return InteractionResult.PASS;
            if (!(entity instanceof Player pigPlayer))
                return InteractionResult.PASS;
            if (!isPig(pigPlayer) || isCursedPig(pigPlayer))
                return InteractionResult.PASS;
            if (feeder == pigPlayer)
                return InteractionResult.PASS;
            if (!GameUtils.isPlayerAliveAndSurvival(pigPlayer))
                return InteractionResult.PASS;
            if (!GameUtils.isPlayerAliveAndSurvival(feeder))
                return InteractionResult.PASS;
            if (!GameUtils.isGameRunning(feeder))
                return InteractionResult.PASS;

            PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.getNullable(pigPlayer);
            if (comp == null)
                return InteractionResult.PASS;

            if (!comp.canFeed(feeder.getUUID()))
                return InteractionResult.PASS;

            ItemStack stack = feeder.getItemInHand(hand);
            if (stack == null || stack.isEmpty())
                return InteractionResult.PASS;

            boolean isFood = stack.get(DataComponents.FOOD) != null;
            boolean isDrink = stack.getItem() instanceof PotionItem
                    || stack.getItem() instanceof HoneyBottleItem
                    || stack.getItem() instanceof CocktailItem;

            if (!isFood && !isDrink)
                return InteractionResult.PASS;

            // 只认主手，避免主手/副手各触发一次
            if (hand != InteractionHand.MAIN_HAND)
                return InteractionResult.PASS;

            SREPlayerTaskComponent taskComp = SREPlayerTaskComponent.KEY.getNullable(pigPlayer);
            if (taskComp == null)
                return InteractionResult.PASS;

            if (taskComp.tasks.isEmpty())
                return InteractionResult.PASS;

            boolean taskCompleted = false;

            if (isFood) {
                SREPlayerTaskComponent.TrainTask eatTask = taskComp.tasks.get(SREPlayerTaskComponent.Task.EAT);
                if (eatTask instanceof SREPlayerTaskComponent.EatTask eat && !eat.fulfilled) {
                    eat.fulfilled = true;
                    taskCompleted = true;
                }
            } else if (isDrink) {
                // 用 else if：蜂蜜瓶既算食物又算饮料，原来一次喂食能同时完成 EAT + DRINK 两个任务
                SREPlayerTaskComponent.TrainTask drinkTask = taskComp.tasks.get(SREPlayerTaskComponent.Task.DRINK);
                if (drinkTask instanceof SREPlayerTaskComponent.DrinkTask drink && !drink.fulfilled) {
                    drink.fulfilled = true;
                    taskCompleted = true;
                }
            }

            if (!taskCompleted)
                return InteractionResult.PASS;

            comp.setFeedCooldown(feeder.getUUID());

            if (!feeder.isCreative()) {
                stack.shrink(1);
            }

            SREPlayerShopComponent feederShop = SREPlayerShopComponent.KEY.getNullable(feeder);
            if (feederShop != null) {
                feederShop.addToBalance(5);
            }

            comp.onFeedComplete();

            comp.sync();
            taskComp.sync();

            feeder.playNotifySound(SoundEvents.PLAYER_BURP, SoundSource.PLAYERS, 0.5F, 1.0F);

            return InteractionResult.CONSUME;
        });

        // 每局开始时清空追踪，防止上局猪的 UUID 残留到新局
        GameInitializeEvent.EVENT.register((level, gameWorldComponent, readyPlayerList) -> {
            PIG_PLAYERS.clear();
            CURSED_PIGS.clear();
            PIG_SHIELD_BREAK_COUNT.clear();
            LAST_SHIELD_BREAK_TICK.clear();
            SAVED_PIG_STATES.clear();
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PIG_PLAYERS.clear();
            CURSED_PIGS.clear();
            PIG_SHIELD_BREAK_COUNT.clear();
            LAST_SHIELD_BREAK_TICK.clear();
            SAVED_PIG_STATES.clear();
        });
        OnGameEnd.EVENT.register((level, gameWorldComponent) -> {
            if (level != null && level.getServer() != null) {
                for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                    if (CURSED_PIGS.contains(sp.getUUID())) {
                        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.getNullable(sp);
                        if (comp != null && comp.isInPigForm()) {
                            comp.setPigForm(false, net.minecraft.Util.NIL_UUID);
                        }
                        sp.refreshDimensions();
                    }
                }
            }
            PIG_PLAYERS.clear();
            CURSED_PIGS.clear();
            PIG_SHIELD_BREAK_COUNT.clear();
            LAST_SHIELD_BREAK_TICK.clear();
            SAVED_PIG_STATES.clear();
        });

        ModdedRoleAssigned.EVENT.register((player, role) -> {
            if (player == null || player.level() == null)
                return;
            if (role == null || ModRoles.PIG == null)
                return;
            if (role.equals(ModRoles.PIG)) {
                boolean wasAlreadyPig = PIG_PLAYERS.contains(player.getUUID());
                PIG_PLAYERS.add(player.getUUID());
                CURSED_PIGS.remove(player.getUUID());
                PIG_SHIELD_BREAK_COUNT.remove(player.getUUID());
                SAVED_PIG_STATES.remove(player.getUUID());
                // 猪被重新分配为猪（如德古拉血仆结束回退）时，也要清包并确保猪形态与视角生效
                if (!wasAlreadyPig || !(player instanceof ServerPlayer sp))
                    return;
                SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
                if (gameWorld == null)
                    return;
                restorePigFormAndState(sp, gameWorld, null);
                schedulePigRevertFollowup(sp, gameWorld, null, null);
                return;
            }
            if (!PIG_PLAYERS.contains(player.getUUID()))
                return;
            if (!(player instanceof ServerPlayer sp))
                return;
            SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
            if (gameWorld == null)
                return;
            if (gameWorld.getGameStatus() != SREGameWorldComponent.GameStatus.ACTIVE
                        && gameWorld.getGameStatus() != SREGameWorldComponent.GameStatus.INITIATING)
                return;

            gameWorld.removeRole(sp);
            gameWorld.addRole(sp, ModRoles.PIG);

            // 切职业时 ModdedRoleRemoved 已移除 PIG_PLAYER_KEY 并清空猪形态；
            // 这里先清理被拒绝职业刚刚初始化的组件/稀疏槽位，再重新挂载猪组件与特殊外形。
            cleanupRejectedRoleAllSlots(sp, role);
            PigStateSnapshot snapshot = consumeFreshSnapshot(sp);
            restorePigFormAndState(sp, gameWorld, snapshot);

            // 只有「死亡后被亡灵法师复活」这种场景才该返还次数；
            // 平时被 /changerole / 职业书换角色时不能凭空给亡灵法师加一次复活。
            if (!GameUtils.isPlayerAliveAndSurvival(sp)) {
                refundNecromancerRevive(sp, gameWorld);
            }

            schedulePigRevertFollowup(sp, gameWorld, role, snapshot);
        });
    }

    static boolean shouldPreservePigStateOnRoleRemoval(Player player) {
        if (player == null || player.level() == null || player.level().isClientSide()) {
            return false;
        }
        UUID id = player.getUUID();
        if (!PIG_PLAYERS.contains(id) || CURSED_PIGS.contains(id)) {
            return false;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
        if (gameWorld == null) {
            return false;
        }
        SREGameWorldComponent.GameStatus status = gameWorld.getGameStatus();
        return status == SREGameWorldComponent.GameStatus.ACTIVE
                || status == SREGameWorldComponent.GameStatus.INITIATING;
    }

    static void capturePigStateForRevert(
            Player player,
            int armor,
            int feedCompleteCount,
            Map<UUID, Integer> feedCooldowns,
            boolean wasInPigForm,
            UUID skinOwnerUuid) {
        if (player == null || player.level() == null) {
            return;
        }
        Map<UUID, Integer> cooldownCopy = feedCooldowns == null || feedCooldowns.isEmpty()
                ? Map.of()
                : new HashMap<>(feedCooldowns);
        SAVED_PIG_STATES.put(player.getUUID(), new PigStateSnapshot(
                Math.max(0, armor),
                Math.max(0, feedCompleteCount),
                cooldownCopy,
                wasInPigForm,
                skinOwnerUuid != null ? skinOwnerUuid : player.getUUID(),
                player.level().getGameTime()));
    }

    private static PigStateSnapshot consumeFreshSnapshot(ServerPlayer sp) {
        if (sp == null || sp.level() == null) {
            return null;
        }
        PigStateSnapshot snapshot = SAVED_PIG_STATES.remove(sp.getUUID());
        if (snapshot == null) {
            return null;
        }
        long nowTick = sp.level().getGameTime();
        if (Math.abs(nowTick - snapshot.capturedGameTime()) > SNAPSHOT_MAX_AGE_TICKS) {
            return null;
        }
        return snapshot;
    }

    private static boolean shouldPlayerBeInPigForm(ServerPlayer sp, SREGameWorldComponent gameWorld) {
        if (sp == null || gameWorld == null) {
            return false;
        }
        return gameWorld.getGameStatus() == SREGameWorldComponent.GameStatus.INITIATING
                || GameUtils.isPlayerAliveAndSurvival(sp);
    }

    private static void cleanupRejectedRoleAllSlots(ServerPlayer sp, SRERole rejectedRole) {
        if (sp == null || rejectedRole == null || rejectedRole.equals(ModRoles.PIG)) {
            return;
        }
        var server = sp.getServer();
        if (server != null) {
            try {
                RoleMethodDispatcher.onRemoveRole(rejectedRole, server, sp);
            } catch (Throwable ignored) {
            }
        }
        try {
            SRERoleDataPlayerComponent roleData = SRERoleDataPlayerComponent.KEY.getNullable(sp);
            if (roleData != null) {
                roleData.init();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void cleanupRejectedRoleSlotOnly(ServerPlayer sp, SRERole rejectedRole) {
        if (sp == null || rejectedRole == null || rejectedRole.equals(ModRoles.PIG)) {
            return;
        }
        try {
            var sparseKey = rejectedRole.getSparseSlotKey();
            if (sparseKey != null && !sparseKey.equals(PathsroleComponents.PIG_PLAYER_KEY)) {
                sparseKey.remove(sp);
            }
        } catch (Throwable ignored) {
        }
        try {
            var legacyKey = rejectedRole.getComponentKey();
            if (legacyKey != null) {
                var legacyComp = legacyKey.getNullable(sp);
                if (legacyComp != null) {
                    legacyComp.clear();
                    legacyKey.sync(sp);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void restorePigFormAndState(
            ServerPlayer sp, SREGameWorldComponent gameWorld, PigStateSnapshot snapshot) {
        if (sp == null || sp.isRemoved() || gameWorld == null) {
            return;
        }
        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.get(sp);
        if (comp == null) {
            return;
        }
        if (snapshot != null) {
            comp.restoreFeedState(snapshot.feedCompleteCount(), snapshot.feedCooldowns());
            if (!isCursedPig(sp)) {
                SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.getNullable(sp);
                if (armor != null) {
                    armor.setArmor(snapshot.armor());
                }
            }
        }
        if (shouldPlayerBeInPigForm(sp, gameWorld)) {
            PigFormHelper.clearTransformExpiry(sp.getUUID());
            UUID skinUuid = (snapshot != null
                    && snapshot.skinOwnerUuid() != null
                    && !snapshot.skinOwnerUuid().equals(net.minecraft.Util.NIL_UUID))
                    ? snapshot.skinOwnerUuid()
                    : sp.getUUID();
            comp.setPigForm(true, skinUuid);
        } else {
            comp.setPigForm(false, net.minecraft.Util.NIL_UUID);
        }
        comp.clearInventory();
    }

    private static void schedulePigRevertFollowup(
            ServerPlayer sp,
            SREGameWorldComponent gameWorld,
            SRERole rejectedRole,
            PigStateSnapshot snapshot) {
        if (sp == null || sp.level() == null)
            return;
        if (!(sp.level() instanceof ServerLevel sl))
            return;
        var server = sl.getServer();
        if (server == null || !server.isRunning())
            return;
        server.execute(() -> {
            if (!server.isRunning() || sp.isRemoved())
                return;
            if (!gameWorld.isRole(sp, ModRoles.PIG))
                return;
            if (rejectedRole != null && !rejectedRole.equals(ModRoles.PIG)) {
                cleanupRejectedRoleSlotOnly(sp, rejectedRole);
            }
            PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.get(sp);
            if (comp != null) {
                comp.clearInventory();
                if (shouldPlayerBeInPigForm(sp, gameWorld)) {
                    PigFormHelper.clearTransformExpiry(sp.getUUID());
                    UUID skinUuid = sp.getUUID();
                    if (!comp.isInPigForm() || !skinUuid.equals(comp.getSkinOwnerUuid())) {
                        comp.setPigForm(true, skinUuid);
                    } else {
                        sp.refreshDimensions();
                        comp.sync();
                    }
                } else if (comp.isInPigForm()) {
                    comp.setPigForm(false, net.minecraft.Util.NIL_UUID);
                }
            }
            if (snapshot != null && !isCursedPig(sp)) {
                Long lastBreakTick = LAST_SHIELD_BREAK_TICK.get(sp.getUUID());
                if (lastBreakTick == null || lastBreakTick < snapshot.capturedGameTime()) {
                    SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.getNullable(sp);
                    if (armor != null && armor.getArmor() != snapshot.armor()) {
                        armor.setArmor(snapshot.armor());
                    }
                }
            }
            try {
                var psychoCCA = SREPlayerPsychoComponent.KEY.get(sp);
                if (psychoCCA != null) {
                    psychoCCA.stopPsycho();
                    psychoCCA.sync();
                }
            } catch (Exception ignored) {
            }
            clearBloodServantComponent(sp);
        });
    }

    private static void clearBloodServantComponent(ServerPlayer sp) {
        if (sp == null)
            return;
        try {
            Class<?> portComponentsClass = Class.forName("com.habi.roleport.role.component.PortComponents");
            java.lang.reflect.Field field = portComponentsClass.getField("BLOOD_SERVANT");
            Object key = field.get(null);
            if (key instanceof org.ladysnake.cca.api.v3.component.ComponentKey<?> ck) {
                Object comp = ck.getNullable(sp);
                if (comp != null) {
                    comp.getClass().getMethod("clear").invoke(comp);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void refundNecromancerRevive(ServerPlayer pigPlayer, SREGameWorldComponent gameWorld) {
        if (pigPlayer == null || gameWorld == null)
            return;
        if (pigPlayer.level() == null || pigPlayer.level().isClientSide())
            return;

        try {
            Class<?> necroCompClass = Class.forName(
                    "pro.fazeclan.river.stupid_express.role.necromancer.cca.NecromancerComponent");
            Object key = necroCompClass.getField("KEY").get(null);
            if (key == null)
                return;
            Method getMethod = key.getClass().getMethod("get", Object.class);
            Object component = getMethod.invoke(key, pigPlayer.level());
            if (component != null) {
                Method increaseMethod = necroCompClass.getMethod("increaseAvailableRevives");
                increaseMethod.invoke(component);
                try {
                    Method syncMethod = necroCompClass.getMethod("sync");
                    syncMethod.invoke(component);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
            return;
        }

        java.util.Set<ResourceLocation> necroRoleIds = new HashSet<>();
        try {
            Class<?> seRolesClass = Class.forName("pro.fazeclan.river.stupid_express.constants.SERoles");
            Object necroRole = seRolesClass.getField("NECROMANCER").get(null);
            if (necroRole instanceof SRERole sre && sre.identifier() != null) {
                necroRoleIds.add(sre.identifier());
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> bonusRolesClass = Class.forName("org.agmas.noellesroles.role.BounsRoles");
            Object catNecroRole = bonusRolesClass.getField("CAT_NECROMANCER").get(null);
            if (catNecroRole instanceof SRERole sre && sre.identifier() != null) {
                necroRoleIds.add(sre.identifier());
            }
        } catch (Throwable ignored) {
        }
        if (necroRoleIds.isEmpty())
            return;

        var players = pigPlayer.level().players();
        if (players == null)
            return;

        for (Player onlinePlayer : players) {
            if (!(onlinePlayer instanceof ServerPlayer necroSp))
                continue;
            if (!GameUtils.isPlayerAliveAndSurvival(necroSp))
                continue;
            SRERole role = gameWorld.getRole(necroSp);
            if (role == null || role.identifier() == null)
                continue;
            if (!necroRoleIds.contains(role.identifier()))
                continue;
            try {
                SREAbilityPlayerComponent abilityComp = SREAbilityPlayerComponent.KEY.getNullable(necroSp);
                if (abilityComp != null && abilityComp.hasCooldown()) {
                    abilityComp.setCooldown(0);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean isPig(Player player) {
        if (player == null)
            return false;
        if (player.level() == null)
            return false;
        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.getNullable(player);
        if (comp != null && comp.isInPigForm())
            return true;
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.getNullable(player.level());
        return gameWorld != null && (gameWorld.isRole(player, ModRoles.PIG) || CURSED_PIGS.contains(player.getUUID()));
    }

    public static boolean isCursedPig(Player player) {
        return player != null && CURSED_PIGS.contains(player.getUUID());
    }

    private static void handlePigShieldBroken(ServerPlayer victim, Player killer) {
        ItemEntity porkEntity = new ItemEntity(victim.level(),
                victim.getX(), victim.getY() + 0.5, victim.getZ(),
                new ItemStack(Items.PORKCHOP));
        porkEntity.setPickUpDelay(10);
        victim.level().addFreshEntity(porkEntity);

        if (killer instanceof ServerPlayer sk) {
            sk.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.CONFUSION, 600, 1));
            if (!isPig(sk) && !CURSED_PIGS.contains(sk.getUUID())) {
                UUID killerId = sk.getUUID();
                int count = PIG_SHIELD_BREAK_COUNT.getOrDefault(killerId, 0) + 1;
                PIG_SHIELD_BREAK_COUNT.put(killerId, count);
                if (count >= CURSE_BREAK_THRESHOLD) {
                    applyPigCurse(sk);
                }
            }
        }

        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.getNullable(victim);
        if (comp != null) {
            comp.sync();
        }
    }

    private static void applyPigCurse(ServerPlayer player) {
        if (player == null || player.isRemoved() || player.level() == null || player.level().isClientSide())
            return;
        if (!(player.level() instanceof ServerLevel sl))
            return;
        var server = sl.getServer();
        if (server == null || !server.isRunning())
            return;
        if (CURSED_PIGS.contains(player.getUUID()))
            return;
        CURSED_PIGS.add(player.getUUID());

        PigPlayerComponent comp = PathsroleComponents.PIG_PLAYER_KEY.get(player);
        if (comp != null) {
            comp.clearInventory();
            comp.setPigForm(true, player.getUUID());
        }

        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("message.pathsrole.pig.cursed")
                        .withStyle(net.minecraft.ChatFormatting.RED),
                false);
    }
}