package org.agmas.pathsrole.content.item;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.content.item.api.SREItemProperties;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.agmas.noellesroles.init.ModEffects;

public class CaneItem extends Item implements SREItemProperties.LeftClickHurtable {

    private static final double KNOCKBACK_STRENGTH = 1.2;

    public CaneItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult onTryHurt(Player attacker, Entity target, ItemStack mainhandItem) {
        if (attacker == null || target == null || mainhandItem == null) return InteractionResult.PASS;
        if (attacker.level().isClientSide() || attacker.isSpectator()) return InteractionResult.PASS;
        if (!(attacker instanceof ServerPlayer sp) || !(target instanceof ServerPlayer tgt))
            return InteractionResult.PASS;

        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(sp.level());
        if (gameWorld == null || !gameWorld.isRunning()) {
            return InteractionResult.PASS;
        }
        if (!PlayerParticipation.isActive(sp) || !PlayerParticipation.isActive(tgt)) {
            return InteractionResult.PASS;
        }
        if (sp.hasEffect(ModEffects.SAFE_TIME) || tgt.hasEffect(ModEffects.SAFE_TIME)) {
            return InteractionResult.PASS;
        }
        if (sp.getCooldowns().isOnCooldown(this)) {
            return InteractionResult.PASS;
        }

        double dx = sp.getX() - tgt.getX();
        double dz = sp.getZ() - tgt.getZ();

        // 先看这一下伤害是否真的生效（无敌/结界/坐碗/护盾都会让 hurt 返回 false）。
        // 原来是先 hurt 再无条件击退，结果可以把坐碗的紫苑打出碗外、把无敌玩家推下车。
        boolean hurtAccepted = tgt.hurt(sp.damageSources().playerAttack(sp), 0.01f);
        if (!hurtAccepted) {
            return InteractionResult.PASS;
        }

        tgt.knockback(KNOCKBACK_STRENGTH, dx, dz);
        tgt.hurtMarked = true;
        if (tgt.connection != null) {
            tgt.connection.send(new ClientboundSetEntityMotionPacket(tgt.getId(), tgt.getDeltaMovement()));
        }
        tgt.level().playSound(null, tgt.blockPosition(),
                SoundEvents.PLAYER_ATTACK_KNOCKBACK,
                SoundSource.PLAYERS, 1.0f, 1.2f);

        mainhandItem.hurtAndBreak(1, sp.serverLevel(), sp, (item) -> {});

        return InteractionResult.CONSUME;
    }
}
