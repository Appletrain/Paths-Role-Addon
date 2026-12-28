package org.agmas.pathsrole.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoPlayerComponent;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/**
 * 团子粒子态的“真实实体”：
 *  - 跟随团子玩家，有碰撞箱（玩家本身恢复 noPhysics=false 正常撞墙，不再穿墙）；
 *  - 同步所属团子玩家 UUID，客户端渲染器据此取玩家头颅皮肤渲染 480 颗粒子方块；
 *  - 保留低空飞行 / 坠地散落（splatTicks 同步触发 1.9 秒散落-重聚动画）；
 *  - 不可被攻击、不可推挤、不能拾取。
 */
public class DangoParticleEntity extends Entity {
    private static final EntityDataAccessor<Optional<UUID>> OWNER_UUID =
            SynchedEntityData.defineId(DangoParticleEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Integer> SPLAT_TICKS =
            SynchedEntityData.defineId(DangoParticleEntity.class, EntityDataSerializers.INT);

    private int ownerEntityId = -1;

    public DangoParticleEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(OWNER_UUID, Optional.empty());
        builder.define(SPLAT_TICKS, 0);
    }

    public void setOwnerUuid(@Nullable UUID uuid) {
        this.entityData.set(OWNER_UUID, Optional.ofNullable(uuid));
    }

    @Nullable
    public UUID getOwnerUuid() {
        Optional<UUID> value = this.entityData.get(OWNER_UUID);
        return value != null ? value.orElse(null) : null;
    }

    public void setOwnerEntityId(int id) {
        this.ownerEntityId = id;
    }

    public int getSplatTicks() {
        return this.entityData.get(SPLAT_TICKS);
    }

    public void setSplatTicks(int ticks) {
        this.entityData.set(SPLAT_TICKS, Math.max(0, ticks));
    }

    public void triggerSplat(int ticks) {
        this.entityData.set(SPLAT_TICKS, Math.max(0, ticks));
    }

    /** 服务端：每 tick 贴到团子玩家位置（玩家移动已被正常碰撞限制，所以实体不会穿墙）。 */
    public void followOwner(@Nullable ServerPlayer owner) {
        if (owner == null) return;
        this.setPos(owner.getX(), owner.getY(), owner.getZ());
        this.setYRot(owner.getYRot());
        this.setXRot(0.0F);
    }

    @Override
    public void tick() {
        try {
            super.tick();
            if (this.level() == null || this.level().isClientSide()) return;
            if (this.isRemoved()) return;

            int splat = getSplatTicks();
            if (splat > 0) {
                setSplatTicks(splat - 1);
            }

            UUID uuid = getOwnerUuid();
            if (uuid == null || this.level().getServer() == null) {
                this.discard();
                return;
            }
            ServerPlayer owner = this.level().getServer().getPlayerList().getPlayer(uuid);
            if (owner == null || owner.isRemoved() || owner.isSpectator() || !owner.isAlive()) {
                this.discard();
                return;
            }
            DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(owner);
            if (comp == null || comp.isReleased() || comp.getPhase() != DangoPlayerComponent.PHASE_PARTICLE) {
                this.discard();
                return;
            }
            followOwner(owner);
        } catch (Throwable t) {
            // 粒子态投影实体出错时直接自毁，绝不能把服务端 tick 打崩
            try {
                this.discard();
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 128.0D * 128.0D;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag == null) return;
        try {
            if (tag.hasUUID("Owner")) {
                setOwnerUuid(tag.getUUID("Owner"));
            }
            setSplatTicks(tag.getInt("SplatTicks"));
        } catch (Throwable ignored) {
        }
    }

    /** 粒子实体是团子玩家状态的临时投影，不写入存档：重启后不会残留孤儿实体（首 tick 也自检自毁）。 */
    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (tag == null) return;
        try {
            UUID uuid = getOwnerUuid();
            if (uuid != null) {
                tag.putUUID("Owner", uuid);
            }
            tag.putInt("SplatTicks", getSplatTicks());
        } catch (Throwable ignored) {
        }
    }
}