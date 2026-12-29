package org.agmas.pathsrole.game.roles.paths.equilibrium.reimu;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;

import static io.wifi.starrailexpress.api.SparseRoleSlotKey.registered;

import io.wifi.starrailexpress.api.RoleComponent;
import io.wifi.starrailexpress.contract.state.SafeSparseRoleSlotKey;
import io.wifi.starrailexpress.cca.AreasWorldComponent;
import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.game.GameUtils;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.ChatFormatting;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.sounds.SoundSource;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.core.HolderLookup;
import org.agmas.noellesroles.Noellesroles;
import org.agmas.noellesroles.init.ModEffects;
import org.agmas.noellesroles.utils.RoleUtils;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.content.block.DonationBoxDataManager;
import org.agmas.pathsrole.init.ModItems;
import org.agmas.pathsrole.init.ModRoles;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3f;
import org.ladysnake.cca.api.v3.component.tick.ServerTickingComponent;

public class ReimuPlayerComponent
implements RoleComponent,
ServerTickingComponent {
    public static final SafeSparseRoleSlotKey<ReimuPlayerComponent> KEY = PathsroleComponents.REIMU_PLAYER_KEY;
    private static final int BARRIER_COST = 100;
    private static final int BARRIER_COOLDOWN = 1200;
    private static final int BARRIER_DURATION = 240;
    private static final double BARRIER_RADIUS = 35.0;
    public static final int FLY_COOLDOWN = 2400;
    public static final int MAX_DURATION = 700;
    public static final int SHIELD_REBUY_COOLDOWN = 900;
    public static final int SPELL_CARD_COOLDOWN = 200;
    private final Player player;
    private int barrierCooldown = 0;
    public int barrierActive = 0;
    public double barrierX;
    public double barrierY;
    public double barrierZ;
    private final Set<UUID> revealedPlayers = new HashSet<UUID>();
    private int stabilizationTimer = -1;
    /** 是否由平衡期逻辑设置过实体发光标记（只清理自己设置过的，避免误清其它系统的发光）。 */
    private boolean stabilizationGlowTag = false;
    private boolean winTriggered = false;
    private int civilianCount = -1;
    private int killerCount = -1;
    private int deadPlayerCount = 0;
    private int donationBoxCount = 0;
    private int flyingDuration = 0;
    private int jumpAllowedTicks = 0;
    public UUID shieldBreakerUUID = null;
    private int shieldRebuyCooldown = 0;
    private int spellCardCooldown = 0;

    public ReimuPlayerComponent(Player player) {
        this.player = player;
    }

    public Player getPlayer() {
        return this.player;
    }

    public void init() {
        this.barrierCooldown = 0;
        this.barrierActive = 0;
        this.barrierX = 0;
        this.barrierY = 0;
        this.barrierZ = 0;
        this.revealedPlayers.clear();
        this.stabilizationTimer = -1;
        this.stabilizationGlowTag = false;
        this.winTriggered = false;
        this.civilianCount = this.killerCount = -1;
        this.deadPlayerCount = 0;
        this.donationBoxCount = 0;
        this.flyingDuration = 0;
        this.jumpAllowedTicks = 0;
        this.shieldBreakerUUID = null;
        this.shieldRebuyCooldown = 0;
        this.spellCardCooldown = 0;
        this.sync();
    }

    public void clear() {
        this.player.noPhysics = false;
        this.player.setNoGravity(false);
        this.stopFlying(true);
        this.removeStabilizationEffects();
        this.init();
    }

    public boolean shouldSyncWith(ServerPlayer player) {
        return true;
    }

    /**
     * 按接收者裁剪同步内容。
     * <p>公开部分（结界状态/坐标/冷却/进入稳定期计时）所有人都要，其它客户端靠它画结界红圈；
     * 私密部分（破盾者、买盾冷却、飞行剩余、赛钱箱坐标）只发给灵梦本人，
     * 避免外挂直接透视出她的底牌。原来是把整个 NBT 无差别广播给全服。
     */
    @Override
    public void writeSyncPacket(net.minecraft.network.RegistryFriendlyByteBuf buf, ServerPlayer recipient) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("BarrierActive", this.barrierActive);
        tag.putDouble("BarrierX", this.barrierX);
        tag.putDouble("BarrierY", this.barrierY);
        tag.putDouble("BarrierZ", this.barrierZ);
        tag.putInt("BarrierCooldown", this.barrierCooldown);
        tag.putInt("StabilizationTimer", this.stabilizationTimer);
        tag.putInt("DeadPlayerCount", this.deadPlayerCount);

        if (recipient != null && recipient == this.player) {
            tag.putBoolean("Private", true);
            tag.putInt("Civilians", civilianCount);
            tag.putInt("Killers", killerCount);
            tag.putBoolean("WinTriggered", this.winTriggered);
            tag.putInt("DonationBoxCount", this.donationBoxCount);
            tag.putInt("FlyingDuration", this.flyingDuration);
            tag.putInt("JumpAllowedTicks", this.jumpAllowedTicks);
            tag.putInt("ShieldRebuyCooldown", this.shieldRebuyCooldown);
            tag.putInt("SpellCardCooldown", this.spellCardCooldown);
            if (this.shieldBreakerUUID != null) {
                tag.putUUID("ShieldBreakerUUID", this.shieldBreakerUUID);
            }
            if (this.player instanceof ServerPlayer sp) {
                DonationBoxDataManager.writeServerSync(tag, sp.getUUID());
            }
        }
        buf.writeNbt(tag);
    }

    @Override
    public void applySyncPacket(net.minecraft.network.RegistryFriendlyByteBuf buf) {
        CompoundTag tag = buf.readNbt();
        if (tag == null) {
            return;
        }
        this.barrierActive = tag.getInt("BarrierActive");
        this.barrierX = tag.getDouble("BarrierX");
        this.barrierY = tag.getDouble("BarrierY");
        this.barrierZ = tag.getDouble("BarrierZ");
        this.barrierCooldown = tag.getInt("BarrierCooldown");
        this.stabilizationTimer = tag.getInt("StabilizationTimer");
        this.deadPlayerCount = tag.getInt("DeadPlayerCount");
        if (!tag.getBoolean("Private")) {
            return;
        }
        civilianCount = tag.getInt("Civilians");
        killerCount = tag.getInt("Killers");
        this.winTriggered = tag.getBoolean("WinTriggered");
        this.donationBoxCount = tag.getInt("DonationBoxCount");
        this.flyingDuration = tag.getInt("FlyingDuration");
        this.jumpAllowedTicks = tag.getInt("JumpAllowedTicks");
        this.shieldRebuyCooldown = tag.getInt("ShieldRebuyCooldown");
        this.spellCardCooldown = tag.getInt("SpellCardCooldown");
        this.shieldBreakerUUID = tag.hasUUID("ShieldBreakerUUID") ? tag.getUUID("ShieldBreakerUUID") : null;
        if (tag.contains("DonationBoxes")) {
            DonationBoxDataManager.readClientSync(tag);
        }
    }

    public void sync() {
        registered(KEY).sync(this.player);
    }

    public int getBarrierCooldown() {
        return this.barrierCooldown;
    }

    public int getBarrierActive() {
        return this.barrierActive;
    }

    public double getBarrierX() {
        return this.barrierX;
    }

    public double getBarrierY() {
        return this.barrierY;
    }

    public double getBarrierZ() {
        return this.barrierZ;
    }

    public int getStabilizationTimer() {
        return this.stabilizationTimer;
    }

    public int getTargetCoins() {
        return 200 + this.deadPlayerCount * 10;
    }

    public int getDeadPlayerCount() {
        return this.deadPlayerCount;
    }

    public void setDeadPlayerCount(int count) {
        this.deadPlayerCount = count;
        this.sync();
    }

    public int getDonationBoxCount() {
        return this.donationBoxCount;
    }

    public void incrementDonationBoxCount() {
        ++this.donationBoxCount;
        this.sync();
    }

    public void decrementDonationBoxCount() {
        this.donationBoxCount = Math.max(0, this.donationBoxCount - 1);
        this.sync();
    }

    public void resetDonationBoxCount() {
        this.donationBoxCount = 0;
        this.sync();
    }

    public int getFlyingDuration() {
        return this.flyingDuration;
    }

    public void setFlyingDuration(int duration) {
        this.flyingDuration = duration;
        this.sync();
    }

    public int getJumpAllowedTicks() {
        return this.jumpAllowedTicks;
    }

    public int getShieldRebuyCooldown() {
        return this.shieldRebuyCooldown;
    }

    public void setShieldRebuyCooldown(int cooldown) {
        this.shieldRebuyCooldown = cooldown;
    }

    public int getSpellCardCooldown() {
        return this.spellCardCooldown;
    }

    public void setSpellCardCooldown(int cooldown) {
        this.spellCardCooldown = cooldown;
    }

    public void startFlying() {
        Player Player2 = this.player;
        if (!(Player2 instanceof ServerPlayer)) {
            return;
        }
        ServerPlayer sp = (ServerPlayer)Player2;
        sp.displayClientMessage(Component.translatable("skill.noellesroles.reimu.started").withStyle(ChatFormatting.GREEN), true);
        sp.getAbilities().mayfly = true;
        sp.getAbilities().flying = true;
        sp.getAbilities().setFlyingSpeed(0.018f);
        sp.onUpdateAbilities();
        this.jumpAllowedTicks = this.flyingDuration;
        this.sync();
    }

    public void stopFlying() {
        this.stopFlying(false);
    }

    public void stopFlying(boolean silent) {
        Player Player2 = this.player;
        if (!(Player2 instanceof ServerPlayer)) {
            return;
        }
        ServerPlayer sp = (ServerPlayer)Player2;
        if (!silent) {
            sp.displayClientMessage(Component.translatable("skill.noellesroles.reimu.stopped").withStyle(ChatFormatting.RED), true);
        }
        sp.getAbilities().mayfly = false;
        sp.getAbilities().flying = false;
        sp.getAbilities().setFlyingSpeed(0.05f);
        sp.fallDistance = 0.0f;
        sp.onUpdateAbilities();
        this.flyingDuration = 0;
        this.jumpAllowedTicks = 0;
        this.sync();
    }

    public boolean activateBarrier(ServerPlayer player, boolean checkCooldown) {
        if (checkCooldown && this.barrierCooldown > 0) {
            player.displayClientMessage(Component.translatable("message.reimu.barrier_cooldown", new Object[]{this.barrierCooldown / 20}).withStyle(ChatFormatting.RED), true);
            return false;
        }
        SREPlayerShopComponent shop = (SREPlayerShopComponent)SREPlayerShopComponent.KEY.get(player);
        if (shop == null) {
            return false;
        }
        if (shop.balance < BARRIER_COST) {
            player.displayClientMessage(Component.translatable("message.reimu.not_enough_coins", new Object[]{BARRIER_COST}).withStyle(ChatFormatting.RED), true);
            return false;
        }
        shop.award(-BARRIER_COST, LedgerCategory.MODIFIER_EFFECT);
        this.barrierCooldown = 1200;
        this.barrierActive = 240;
        this.barrierX = player.getX();
        this.barrierY = player.getY();
        this.barrierZ = player.getZ();
        this.sync();
        player.displayClientMessage(Component.translatable("message.reimu.barrier_activated").withStyle(ChatFormatting.GOLD), true);
        this.sendBarrierPacket(player.serverLevel(), true, 240);
        return true;
    }

    private void sendBarrierPacket(ServerLevel level, boolean active, int duration) {
        level.playSound(null, this.player.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 1.0f, 1.0f);
    }

    private boolean isInBarrier(Player target) {
        double dz;
        if (this.barrierActive <= 0) {
            return false;
        }
        double dx = target.getX() - this.barrierX;
        return Math.sqrt(dx * dx + (dz = target.getZ() - this.barrierZ) * dz) <= BARRIER_RADIUS;
    }

    /**
     * 关闭结界。换职业、死亡、对局结束、断线时必须调用，
     * 否则 barrierActive 会一直 > 0，isPlayerInBarrier 会让整张图留一个永久无敌区。
     */
    public void deactivateBarrier() {
        if (this.barrierActive <= 0) {
            return;
        }
        this.barrierActive = 0;
        if (this.player.level() instanceof ServerLevel serverLevel && !this.revealedPlayers.isEmpty()) {
            for (ServerPlayer sp : serverLevel.players()) {
                if (!this.revealedPlayers.contains(sp.getUUID())) continue;
                if (sp.hasEffect(MobEffects.INVISIBILITY)) {
                    sp.setInvisible(true);
                }
            }
        }
        this.revealedPlayers.clear();
        this.sync();
    }

    public static boolean isPlayerInBarrier(Player target) {        if (target == null || target.level().isClientSide()) {
            return false;
        }
        for (ServerPlayer sp : ((ServerLevel)target.level()).players()) {
            ReimuPlayerComponent comp = PathsroleComponents.getReimuComponent((Player)sp);
            if (comp == null || comp.barrierActive <= 0 || !comp.isInBarrier(target)) continue;
            return true;
        }
        return false;
    }

    public int getCivilianCount() { return civilianCount; }
    public int getKillerCount() { return killerCount; }

    private void refreshCounts(SREGameWorldComponent gameWorld) {
        var counts = gameWorld.getAlivePlayerRoleTeamInfo();
        int civilians = counts.innocent + counts.vigilante;
        int killers = counts.killer;
        if (civilians == civilianCount && killers == killerCount) return;
        civilianCount = civilians;
        killerCount = killers;
        registered(KEY).sync(player, this::writeSyncPacket, recipient -> recipient == player);
    }

    private void checkWinCondition() {
        SREGameWorldComponent gameWorld = (SREGameWorldComponent)SREGameWorldComponent.KEY.get(this.player.level());
        if (gameWorld == null || !gameWorld.isRunning() || !gameWorld.isRole(this.player, ModRoles.REIMU)) {
            return;
        }
        if (this.winTriggered) {
            return;
        }
        if (!PlayerParticipation.isActive((Player)this.player)) {
            return;
        }
        SREPlayerShopComponent shop = (SREPlayerShopComponent)SREPlayerShopComponent.KEY.get(this.player);
        if (shop == null) {
            this.stabilizeCancel();
            return;
        }
        int target = this.getTargetCoins();
        boolean coinsEnough = shop.balance >= target;
        boolean balanced = civilianCount == killerCount && civilianCount > 0;
        if (coinsEnough && balanced) {
            if (this.stabilizationTimer == -1) {
                this.stabilizationTimer = 500;
                this.sync();
            }
        } else if (this.stabilizationTimer > 0) {
            this.stabilizeCancel();
        }
    }

    private void tickStabilization() {
        if (this.stabilizationTimer <= 0 || this.winTriggered) {
            return;
        }
        SREGameWorldComponent gameWorld = (SREGameWorldComponent)SREGameWorldComponent.KEY.get(this.player.level());
        if (gameWorld == null || !gameWorld.isRunning()) {
            return;
        }
        if (!PlayerParticipation.isActive((Player)this.player)) {
            this.stabilizeCancel();
            return;
        }
        SREPlayerShopComponent shop = (SREPlayerShopComponent)SREPlayerShopComponent.KEY.get(this.player);
        if (shop == null || shop.balance < this.getTargetCoins()) {
            this.stabilizeCancel();
            return;
        }
        this.applyStabilizationEffects();
        if (civilianCount != killerCount || civilianCount == 0) {
            this.stabilizeCancel();
            return;
        }
        --this.stabilizationTimer;
        if (this.stabilizationTimer <= 0 || this.stabilizationTimer % 5 == 0) {
            this.sync();
        }
        if (this.stabilizationTimer <= 0) {
            this.triggerWin((ServerLevel)this.player.level());
        }
    }

    private void stabilizeCancel() {
        this.stabilizationTimer = -1;
        this.removeStabilizationEffects();
        this.sync();
    }

    private void applyStabilizationEffects() {
        this.player.addEffect(new MobEffectInstance(ModEffects.INVINCIBLE, 5, 0, false, false, true));
        this.player.addEffect(new MobEffectInstance(MobEffects.GLOWING, 100, 0, true, false, false));
        // 双保险：同时设置实体发光标记（随实体数据同步给所有客户端），避免仅依赖效果同步时部分客户端不描边。
        // 只在服务端写实体状态，避免客户端本地改共享标记造成表现不一致。
        if (this.player.level() != null && !this.player.level().isClientSide()) {
            this.player.setGlowingTag(true);
            this.stabilizationGlowTag = true;
        }
        if (this.player instanceof ServerPlayer sp) {
            Scoreboard scoreboard = sp.server.getScoreboard();
            PlayerTeam team = scoreboard.getPlayerTeam("reimu_glow");
            if (team == null) {
                team = scoreboard.addPlayerTeam("reimu_glow");
                team.setColor(ChatFormatting.RED);
            }
            if (scoreboard.getPlayersTeam(sp.getScoreboardName()) == null || !scoreboard.getPlayersTeam(sp.getScoreboardName()).getName().equals("reimu_glow")) {
                scoreboard.addPlayerToTeam(sp.getScoreboardName(), team);
            }
        }
    }

    private void removeStabilizationEffects() {
        this.player.noPhysics = false;
        this.player.setNoGravity(false);
        this.player.removeEffect(ModEffects.INVINCIBLE);
        this.player.removeEffect(ModEffects.MOVE_BANED);
        this.player.removeEffect(ModEffects.SKILL_BANED);
        this.player.removeEffect(ModEffects.TURN_BANED);
        this.player.removeEffect(ModEffects.USED_BANED);
        this.player.removeEffect(ModEffects.INVENTORY_BANED);
        this.player.removeEffect(MobEffects.GLOWING);
        if (this.stabilizationGlowTag) {
            this.stabilizationGlowTag = false;
            if (this.player.level() != null && !this.player.level().isClientSide()) {
                this.player.setGlowingTag(false);
            }
        }
        if (this.player instanceof ServerPlayer sp) {
            Scoreboard scoreboard = sp.server.getScoreboard();
            PlayerTeam team = scoreboard.getPlayerTeam("reimu_glow");
            if (team != null && team.getPlayers().contains(sp.getScoreboardName())) {
                scoreboard.removePlayerFromTeam(sp.getScoreboardName(), team);
            }
        }
    }

    private void triggerWin(ServerLevel level) {
        this.winTriggered = true;
        this.removeStabilizationEffects();
        this.sync();
        RoleUtils.customWinnerWin((ServerLevel)level, (GameUtils.WinStatus)GameUtils.WinStatus.CUSTOM, ModRoles.REIMU_ID.getPath(), (OptionalInt)OptionalInt.of(ModRoles.REIMU.color()));
    }

    public void serverTick() {
        SREPlayerShopComponent shop;
        SREGameWorldComponent gameWorldComponent = (SREGameWorldComponent)SREGameWorldComponent.KEY.get(this.player.level());
        if (gameWorldComponent == null || !gameWorldComponent.isRunning()) {
            return;
        }
        if (!gameWorldComponent.isRole(this.player, ModRoles.REIMU)) {
            // 换职业后结界必须立刻关掉，否则会留下一个整局永久无敌的区域
            this.deactivateBarrier();
            // 换职业时若仍处于神社复苏读条/发光中，也要一并收掉，避免读条和发光残留
            if (this.stabilizationTimer > 0 || this.stabilizationGlowTag) {
                this.stabilizeCancel();
            }
            // If Reimu started flying and was then changed to another role, the component
            // stops ticking here; revoke the flight it granted so it cannot persist forever.
            if ((this.flyingDuration > 0 || this.jumpAllowedTicks > 0)
                    && !this.player.isSpectator()
                    && !this.player.isCreative()) {
                this.stopFlying(true);
            }
            return;
        }
        if (!PlayerParticipation.isActive((Player)this.player)) {
            // 死亡/旁观：结界必须关掉，否则「被 forceDeath / 掉车」之后整局留下永久无敌区
            this.deactivateBarrier();
            if (this.player.isSpectator() && !this.player.getAbilities().mayfly) {
                this.player.getAbilities().mayfly = true;
                this.player.onUpdateAbilities();
            }
            return;
        }
        if (this.player.tickCount % 20 == 0 && (shop = (SREPlayerShopComponent)SREPlayerShopComponent.KEY.get(this.player)) != null) {
            int target = this.getTargetCoins();
            ((ServerPlayer)this.player).displayClientMessage(Component.translatable("message.reimu.coins_display", new Object[]{shop.balance, target}).withStyle(ChatFormatting.GOLD), true);
        }
        if (this.player.tickCount % 20 == 0) {
            SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.get(this.player);
            if (armor != null && armor.getArmor() == 0) {
                boolean usedSpellCard = false;
                for (int i = 0; i < this.player.getInventory().getContainerSize(); i++) {
                    ItemStack stack = this.player.getInventory().getItem(i);
                    if (!stack.isEmpty() && stack.is(ModItems.REIMU_SPELL_CARD)) {
                        stack.shrink(1);
                        armor.addArmor();
                        this.shieldRebuyCooldown = SHIELD_REBUY_COOLDOWN;
                        this.spellCardCooldown = SPELL_CARD_COOLDOWN;
                        this.sync();
                        usedSpellCard = true;
                        ((ServerPlayer)this.player).displayClientMessage(
                            Component.translatable("message.pathsrole.reimu.spell_card_consumed")
                                .withStyle(ChatFormatting.GOLD), true);
                        break;
                    }
                }
            }
        }
        boolean cooldownSyncNeeded = false;
        if (this.barrierCooldown > 0) {
            --this.barrierCooldown;
            if (this.barrierCooldown == 0 || this.barrierCooldown % 20 == 0) {
                cooldownSyncNeeded = true;
            }
        }
        if (this.shieldRebuyCooldown > 0) {
            --this.shieldRebuyCooldown;
            if (this.shieldRebuyCooldown == 0 || this.shieldRebuyCooldown % 20 == 0) {
                cooldownSyncNeeded = true;
            }
        }
        if (this.spellCardCooldown > 0) {
            --this.spellCardCooldown;
            if (this.spellCardCooldown == 0 || this.spellCardCooldown % 20 == 0) {
                cooldownSyncNeeded = true;
            }
        }
        if (cooldownSyncNeeded) {
            this.sync();
        }
        if (this.barrierActive > 0) {
            this.barrierX = this.player.getX();
            this.barrierY = this.player.getY();
            this.barrierZ = this.player.getZ();
            ServerLevel serverLevel = (ServerLevel)this.player.level();
            for (int i = 0; i < 36; ++i) {
                double angle = (double)i / 36.0 * Math.PI * 2.0;
                double px = this.barrierX + Math.cos(angle) * BARRIER_RADIUS;
                double pz = this.barrierZ + Math.sin(angle) * BARRIER_RADIUS;
                serverLevel.sendParticles((ParticleOptions)new DustParticleOptions(new Vector3f(1.0f, 0.0f, 0.0f), 1.2f), px, this.barrierY + 0.5, pz, 1, 0.0, 0.0, 0.0, 0.0);
            }
            for (ServerPlayer sp : serverLevel.players()) {
                if (this.isInBarrier((Player)sp)) {
                    sp.addEffect(new MobEffectInstance(ModEffects.SKILL_BANED, 10, 0, false, false, true));
                    sp.addEffect(new MobEffectInstance(ModEffects.INVINCIBLE, 10, 0, false, false, true));
                    serverLevel.sendParticles((ParticleOptions)new DustParticleOptions(new Vector3f(1.0f, 0.3f, 0.3f), 0.8f), sp.getX(), sp.getY() + 1.0, sp.getZ(), 3, 0.2, 0.4, 0.2, 0.01);
                    if (!sp.isInvisible() || this.revealedPlayers.contains(sp.getUUID())) continue;
                    sp.setInvisible(false);
                    this.revealedPlayers.add(sp.getUUID());
                    serverLevel.sendParticles((ParticleOptions)new DustParticleOptions(new Vector3f(1.0f, 0.2f, 0.2f), 1.5f), sp.getX(), sp.getY() + 1.0, sp.getZ(), 15, 0.3, 0.5, 0.3, 0.05);
                    sp.displayClientMessage(Component.translatable("message.reimu.barrier_revealed").withStyle(ChatFormatting.RED), true);
                    continue;
                }
                if (!this.revealedPlayers.contains(sp.getUUID())) continue;
                // 只有仍处于隐身效果中的玩家才恢复隐身，否则会把人「反向永久隐身」
                if (sp.hasEffect(MobEffects.INVISIBILITY)) {
                    sp.setInvisible(true);
                }
                this.revealedPlayers.remove(sp.getUUID());
            }
            --this.barrierActive;
            if (this.barrierActive == 0 && !this.revealedPlayers.isEmpty()) {
                for (ServerPlayer sp : serverLevel.players()) {
                    if (!this.revealedPlayers.contains(sp.getUUID())) continue;
                    if (sp.hasEffect(MobEffects.INVISIBILITY)) {
                        sp.setInvisible(true);
                    }
                }
                this.revealedPlayers.clear();
            }
            if (this.barrierActive == 0 || this.barrierActive % 5 == 0) {
                this.sync();
            }
        }
        refreshCounts(gameWorldComponent);
        this.checkWinCondition();
        this.tickStabilization();
        if (this.player.getAbilities().flying || this.player.getAbilities().mayfly) {
            Player i = this.player;
            if (!(i instanceof ServerPlayer)) {
                return;
            }
            ServerPlayer sp = (ServerPlayer)i;
            var jumpAttr = sp.getAttribute(Attributes.JUMP_STRENGTH);
            if (jumpAttr != null) {
                jumpAttr.removeModifier(Noellesroles.id("no_jumping"));
            }
            AreasWorldComponent areas = AreasWorldComponent.getInstance((Player)sp);
            if (areas != null) {
                AABB playArea = areas.getPlayArea();
                if (!playArea.contains(this.player.position())) {
                    this.stopFlying(true);
                    return;
                }
            }
            if (this.flyingDuration <= 0) {
                this.flyingDuration = 0;
            }
            boolean abilitiesChanged = false;
            if (!sp.getAbilities().mayfly) {
                sp.getAbilities().mayfly = true;
                abilitiesChanged = true;
            }
            if (!sp.getAbilities().flying) {
                sp.getAbilities().flying = true;
                abilitiesChanged = true;
            }
            if (abilitiesChanged) {
                sp.onUpdateAbilities();
            }
            if (this.flyingDuration > 0) {
                --this.flyingDuration;
            }
            if (this.jumpAllowedTicks > 0) {
                --this.jumpAllowedTicks;
            }
            if (this.jumpAllowedTicks <= 0 && this.flyingDuration <= 0) {
                this.stopFlying(true);
            }
        }
    }

    public void readFromNbt(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registryLookup) {
        this.barrierCooldown = tag.getInt("BarrierCooldown");
        this.barrierActive = tag.getInt("BarrierActive");
        this.barrierX = tag.getDouble("BarrierX");
        this.barrierY = tag.getDouble("BarrierY");
        this.barrierZ = tag.getDouble("BarrierZ");
        this.stabilizationTimer = tag.getInt("StabilizationTimer");
        this.winTriggered = tag.getBoolean("WinTriggered");
        this.deadPlayerCount = tag.getInt("DeadPlayerCount");
        this.donationBoxCount = tag.getInt("DonationBoxCount");
        this.flyingDuration = tag.getInt("FlyingDuration");
        this.jumpAllowedTicks = tag.getInt("JumpAllowedTicks");
        if (tag.hasUUID("ShieldBreakerUUID")) {
            this.shieldBreakerUUID = tag.getUUID("ShieldBreakerUUID");
        } else {
            this.shieldBreakerUUID = null;
        }
        this.shieldRebuyCooldown = tag.getInt("ShieldRebuyCooldown");
        this.spellCardCooldown = tag.getInt("SpellCardCooldown");
    }

    public void writeToNbt(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registryLookup) {
        tag.putInt("BarrierCooldown", this.barrierCooldown);
        tag.putInt("BarrierActive", this.barrierActive);
        tag.putDouble("BarrierX", this.barrierX);
        tag.putDouble("BarrierY", this.barrierY);
        tag.putDouble("BarrierZ", this.barrierZ);
        tag.putInt("StabilizationTimer", this.stabilizationTimer);
        tag.putBoolean("WinTriggered", this.winTriggered);
        tag.putInt("DeadPlayerCount", this.deadPlayerCount);
        tag.putInt("DonationBoxCount", this.donationBoxCount);
        tag.putInt("FlyingDuration", this.flyingDuration);
        tag.putInt("JumpAllowedTicks", this.jumpAllowedTicks);
        if (this.shieldBreakerUUID != null) {
            tag.putUUID("ShieldBreakerUUID", this.shieldBreakerUUID);
        }
        tag.putInt("ShieldRebuyCooldown", this.shieldRebuyCooldown);
        tag.putInt("SpellCardCooldown", this.spellCardCooldown);
    }

    public void readFromSyncNbt(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registryLookup) {
        this.barrierCooldown = tag.getInt("BarrierCooldown");
        this.barrierActive = tag.getInt("BarrierActive");
        this.barrierX = tag.getDouble("BarrierX");
        this.barrierY = tag.getDouble("BarrierY");
        this.barrierZ = tag.getDouble("BarrierZ");
        this.stabilizationTimer = tag.getInt("StabilizationTimer");
        this.winTriggered = tag.getBoolean("WinTriggered");
        this.deadPlayerCount = tag.getInt("DeadPlayerCount");
        this.donationBoxCount = tag.getInt("DonationBoxCount");
        this.flyingDuration = tag.getInt("FlyingDuration");
        this.jumpAllowedTicks = tag.getInt("JumpAllowedTicks");
        if (tag.hasUUID("ShieldBreakerUUID")) {
            this.shieldBreakerUUID = tag.getUUID("ShieldBreakerUUID");
        } else {
            this.shieldBreakerUUID = null;
        }
        this.shieldRebuyCooldown = tag.getInt("ShieldRebuyCooldown");
        this.spellCardCooldown = tag.getInt("SpellCardCooldown");
        // 只有真正带数据包时才覆盖客户端缓存，避免被其它玩家的同步清空
        if (tag.contains("DonationBoxes")) {
            DonationBoxDataManager.readClientSync(tag);
        }
    }

    public void writeToSyncNbt(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registryLookup) {
        tag.putInt("BarrierCooldown", this.barrierCooldown);
        tag.putInt("BarrierActive", this.barrierActive);
        tag.putDouble("BarrierX", this.barrierX);
        tag.putDouble("BarrierY", this.barrierY);
        tag.putDouble("BarrierZ", this.barrierZ);
        tag.putInt("StabilizationTimer", this.stabilizationTimer);
        tag.putBoolean("WinTriggered", this.winTriggered);
        tag.putInt("DeadPlayerCount", this.deadPlayerCount);
        tag.putInt("DonationBoxCount", this.donationBoxCount);
        tag.putInt("FlyingDuration", this.flyingDuration);
        tag.putInt("JumpAllowedTicks", this.jumpAllowedTicks);
        if (this.shieldBreakerUUID != null) {
            tag.putUUID("ShieldBreakerUUID", this.shieldBreakerUUID);
        }
        tag.putInt("ShieldRebuyCooldown", this.shieldRebuyCooldown);
        tag.putInt("SpellCardCooldown", this.spellCardCooldown);
        // 只有灵梦本人的组件才携带赛钱箱数据。
        // 原来每个玩家的组件都会写一份（全部 Owned=false），灵梦客户端收到别人的同步时
        // 会把 DonationBoxDataManager.readClientSync 里的高亮列表直接清空。
        if (this.player instanceof ServerPlayer sp && isReimuPlayer()) {
            DonationBoxDataManager.writeServerSync(tag, sp.getUUID());
        }
    }

    private boolean isReimuPlayer() {
        if (this.player == null || this.player.level() == null) {
            return false;
        }
        SREGameWorldComponent gw = SREGameWorldComponent.KEY.getNullable(this.player.level());
        return gw != null && gw.isRole(this.player, ModRoles.REIMU);
    }
}