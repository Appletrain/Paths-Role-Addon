package org.agmas.pathsrole.content.item;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.content.entity.SheerHeartEntity;
import org.agmas.noellesroles.init.ModEffects;
import org.agmas.pathsrole.init.ModEntities;
import org.agmas.pathsrole.init.ModRoles;

public class SheerHeartAttackItem extends Item {
    private static final int COOLDOWN_TICKS = 600;

    public SheerHeartAttackItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, net.minecraft.world.InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        
        if (player.isSpectator()) {
            return InteractionResultHolder.pass(stack);
        }

        if (level.isClientSide) {
            return InteractionResultHolder.success(stack);
        }

        // 对局外/非吉良/技能封锁/安全时间/死亡旁观一律不能放
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
        if (gameWorld == null || !gameWorld.isRunning()) {
            return InteractionResultHolder.pass(stack);
        }
        if (!gameWorld.isRole(player, ModRoles.KIRA) || !gameWorld.isSkillAvailable) {
            return InteractionResultHolder.pass(stack);
        }
        if (!GameUtils.isPlayerAliveAndSurvival(player) || player.hasEffect(ModEffects.SAFE_TIME)) {
            return InteractionResultHolder.pass(stack);
        }

        if (player.getCooldowns().isOnCooldown(this)) {
            var kiraComp = org.agmas.pathsrole.cca.PathsroleComponents.KIRA_PLAYER_KEY.getNullable(player);
            int remainingSeconds;
            if (kiraComp != null && kiraComp.getSheerHeartCooldownEndTick() > level.getGameTime()) {
                long remTicks = kiraComp.getSheerHeartCooldownEndTick() - level.getGameTime();
                remainingSeconds = (int) Math.max(1L, (remTicks + 19L) / 20L);
            } else {
                remainingSeconds = (int) Math.ceil(
                        player.getCooldowns().getCooldownPercent(this, 0) * COOLDOWN_TICKS / 20.0);
            }
            player.displayClientMessage(
                Component.translatable("message.pathsrole.sheer_heart.cooldown", remainingSeconds),
                true
            );
            return InteractionResultHolder.fail(stack);
        }

        if (hasActiveSheerHeart(player, level)) {
            player.displayClientMessage(Component.translatable("message.pathsrole.sheer_heart.already_active"), true);
            return InteractionResultHolder.fail(stack);
        }
        
        if (ModEntities.SHEER_HEART == null) {
            PathsRoleMod.LOGGER.error("ModEntities.SHEER_HEART is NULL! Entity type not initialized!");
            return InteractionResultHolder.fail(stack);
        }

        double spawnX = player.getX();
        double spawnY = player.getY() + 0.85;
        double spawnZ = player.getZ();

        stack.shrink(1);

        try {
            SheerHeartEntity entity = new SheerHeartEntity(ModEntities.SHEER_HEART, level);
            entity.setPos(spawnX, spawnY, spawnZ);
            entity.setOwnerUUID(player.getUUID());
            
            boolean added = level.addFreshEntity(entity);
            
            if (added) {
                PathsRoleMod.LOGGER.info("Successfully spawned SheerHeart entity at ({}, {}, {})", spawnX, spawnY, spawnZ);
                
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.ENDER_EYE_DEATH, net.minecraft.sounds.SoundSource.PLAYERS, 1.0f, 1.0f);

                player.getCooldowns().addCooldown(this, COOLDOWN_TICKS);
                var kiraComp = org.agmas.pathsrole.cca.PathsroleComponents.KIRA_PLAYER_KEY.getNullable(player);
                if (kiraComp != null) {
                    kiraComp.setSheerHeartCooldownEndTick(level.getGameTime() + COOLDOWN_TICKS);
                }
            } else {
                PathsRoleMod.LOGGER.error("Failed to spawn SheerHeart entity! Level may not allow entity spawning.");
                stack.grow(1);
                return InteractionResultHolder.fail(stack);
            }
        } catch (Exception e) {
            PathsRoleMod.LOGGER.error("Error spawning SheerHeart entity: {}", e.getMessage());
            stack.grow(1);
            return InteractionResultHolder.fail(stack);
        }

        return InteractionResultHolder.success(stack);
    }

    private boolean hasActiveSheerHeart(Player player, Level level) {
        return level.getEntitiesOfClass(SheerHeartEntity.class, 
                player.getBoundingBox().inflate(200), 
                entity -> entity.getOwnerUUID() != null && entity.getOwnerUUID().equals(player.getUUID())).size() > 0;
    }
}