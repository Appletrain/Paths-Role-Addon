package org.agmas.pathsrole.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.agmas.pathsrole.PathsRoleMod;
import org.agmas.pathsrole.PathsRoleModClient;
import org.agmas.pathsrole.cca.PathsroleComponents;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoPlayerComponent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 团子的客户端渲染：一个使用玩家自己的头颅皮肤的正方体（8×8×8 的头颅方块缩放到目标边长）。
 *  - 普通团子 / READY / 被抱着（CARRIED）：1 格立方体，带果冻呼吸、起跳拉伸、落地压扁、转向侧倾、被抱晃动
 *  - 变硬：当前体型 ×2（常态 0.5→1 格，膨胀 1→2 格），鼓胀弹出 + 缓慢脉动
 *  - 被拿起（HELD）：不绘制玩家模型（改成物品），只播“变成刀/盾”的皮肤像素粒子
 *  - 粒子态（PARTICLE）：Skin Deep 风格的“皮肤像素方块群”——480 颗与皮肤同色的小方块组成旋涡云，
 *    飞行时有倾斜、拖尾流光、蜂群波动；从高处坠落地面会“散落一地”再聚回来
 *  - 死亡 / 碎裂状态（CONCUSSION）：60s 全程皮肤像素粒子散落一地（缓慢起伏闪烁，不再画玩家/假尸体）
 *
 * 朝向：只按身体朝向做水平旋转；所有动画都在模型局部空间做，不改变头像的正立与皮肤镜像。
 */
public final class DangoRenderer {
    private static ModelPart headModel;
    /** 刀/盾预览渲染首次加载失败后停用（运行中替换 jar 会产生 ZipException / NoClassDefFoundError）。 */
    private static boolean weaponPreviewBroken = false;

    private DangoRenderer() {
    }

    public static ModelPart headModel() {
        if (headModel == null) {
            MeshDefinition mesh = new MeshDefinition();
            PartDefinition root = mesh.getRoot();
            root.addOrReplaceChild("head",
                    CubeListBuilder.create().texOffs(0, 0).addBox(-4.0F, -4.0F, -4.0F, 8, 8, 8),
                    PartPose.ZERO);
            root.addOrReplaceChild("hat",
                    CubeListBuilder.create().texOffs(32, 0).addBox(-4.0F, -4.0F, -4.0F, 8, 8, 8, new CubeDeformation(0.5F)),
                    PartPose.ZERO);
            headModel = LayerDefinition.create(mesh, 64, 64).bakeRoot();
        }
        return headModel;
    }

    // ============================================================
    // 每玩家客户端动画状态
    // ============================================================

    private static final class PlayerAnim {
        boolean hasLast;
        boolean lastOnGround;
        long landNanos;
        int lastPhase = -1;
        long phaseChangeNanos;
        int lastSplatSeq = -1;
        long splatNanos;
        float lastYaw;
        boolean hasYaw;
    }

    private static final Map<UUID, PlayerAnim> ANIM = new ConcurrentHashMap<>();

    /** 玩家离开世界/断线时移除其动画与爆发缓存，避免长期运行按历史 UUID 累积。 */
    public static void forgetPlayer(UUID playerId) {
        if (playerId == null) return;
        ANIM.remove(playerId);
        BURST_START_NANOS.remove(playerId);
    }

    private static PlayerAnim anim(AbstractClientPlayer player) {
        return ANIM.computeIfAbsent(player.getUUID(), id -> new PlayerAnim());
    }

    /** 每客户端 tick 调用一次：记录阶段变化、落地、粒子态坠地散落触发。 */
    public static void tickPlayerAnim(AbstractClientPlayer player) {
        DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(player);
        if (comp == null) return;
        PlayerAnim a = anim(player);
        long now = System.nanoTime();
        int phase = comp.getPhase();
        if (a.lastPhase != phase) {
            a.lastPhase = phase;
            a.phaseChangeNanos = now;
        }
        boolean onGround = player.onGround();
        if (a.hasLast && onGround && !a.lastOnGround) {
            a.landNanos = now;
        }
        a.lastOnGround = onGround;
        a.hasLast = true;

        int seq = comp.getSplatSeq();
        if (a.lastSplatSeq == -1) {
            a.lastSplatSeq = seq;
        } else if (seq != a.lastSplatSeq) {
            a.lastSplatSeq = seq;
            a.splatNanos = now;
        }
    }

    /**
     * 挂在 OnRenderRoleName.RENDER_MODEL 上：返回 true 表示“已接管渲染，跳过原版玩家模型”。
     */
    public static boolean render(AbstractClientPlayer player, float yaw, float tickDelta,
                                 PoseStack poseStack, MultiBufferSource buffers, int light) {
        // 旁观/死亡/被变成其他角色：不再接管渲染（立刻释放团子方块与粒子群）
        // 外观判定不要求对局正在运行：大厅/对局外角色仍为团子时也渲染团子方块
        if (!PathsRoleModClient.isDangoAppearance(player)) return false;
        DangoPlayerComponent comp = PathsroleComponents.DANGO_PLAYER_KEY.peek(player);
        if (comp == null) return false;
        int phase = comp.getPhase();
        boolean petting = comp.isPetting();

        // 死亡 / 碎裂状态 60s：粒子散落一地
        if (phase == DangoPlayerComponent.PHASE_CONCUSSION) {
            renderGroundScatter(player, tickDelta, poseStack, buffers, light);
            return true;
        }

        // 被拿起（物品在手/背包里）：不画玩家模型，只播“变成刀/盾”的皮肤像素粒子动画
        if (phase == DangoPlayerComponent.PHASE_HELD) {
            renderTransformBurst(player, tickDelta, poseStack, buffers, light);
            return true;
        }

        // 粒子态：玩家模型完全隐藏，粒子群由真实的 DangoParticleEntity 实体渲染（见 renderSwarmEntity）
        if (phase == DangoPlayerComponent.PHASE_PARTICLE) {
            return true;
        }

        // 自己第一人称时不画自己
        Minecraft minecraft = Minecraft.getInstance();
        if (player == minecraft.player && minecraft.options.getCameraType().isFirstPerson()) {
            return true;
        }

        // 待拿起（刚按下技能变成刀/盾，10 秒窗口）：团子本体替换为刀/盾皮肤粒子重组动画预览
        // （GeckoLib materialize 粒子飞入拼合 + 皮肤像素爆发），不再等主人拿起来才播
        if (phase == DangoPlayerComponent.PHASE_READY) {
            renderWeaponPreviewSafe(player, comp.getForm(), poseStack, buffers, light, tickDelta);
            renderTransformBurst(player, tickDelta, poseStack, buffers, light);
            return true;
        }

        ResourceLocation texture = player.getSkin() != null ? player.getSkin().texture() : null;
        if (texture == null) return true;

        float side = comp.getBodySide();
        float bodyYaw;
        if (phase == DangoPlayerComponent.PHASE_CARRIED
                && comp.getHolderUuid() != null && minecraft.level != null
                && minecraft.level.getPlayerByUUID(comp.getHolderUuid()) instanceof LivingEntity carrier) {
            bodyYaw = Mth.rotLerp(tickDelta, carrier.yBodyRotO, carrier.yBodyRot);
        } else {
            bodyYaw = Mth.rotLerp(tickDelta, player.yBodyRotO, player.yBodyRot);
        }

        PlayerAnim a = anim(player);
        long now = System.nanoTime();
        double time = player.tickCount + tickDelta;
        Vec3 vel = player.getDeltaMovement();
        double hSpeed = Math.sqrt(vel.x * vel.x + vel.z * vel.z);
        boolean onGround = player.onGround();

        float sx = 1.0F, sy = 1.0F, sz = 1.0F;
        float rollDeg = 0.0F, pitchDeg = 0.0F, bobY = 0.0F;
        float phaseSeed = (player.getUUID().getLeastSignificantBits() & 0xFFFF) * 0.001F;

        // ---- 通用果冻呼吸 ----
        float breath = Mth.sin((float) (time * 0.11D) + phaseSeed);
        sx *= 1.0F + 0.032F * breath;
        sz *= 1.0F + 0.032F * breath;
        sy *= 1.0F - 0.040F * breath;
        bobY += 0.015F * breath;

        // ---- 落地压扁 ----
        double landAge = (now - a.landNanos) / 1.0E9D;
        if (landAge >= 0.0D && landAge < 0.30D) {
            float k = 1.0F - (float) (landAge / 0.30D);
            float squash = k * k * 0.30F;
            sx += squash;
            sz += squash;
            sy -= squash * 0.85F;
        }

        // ---- 空中拉伸 / 下落姿态 ----
        if (!onGround) {
            float airStretch = Mth.clamp(0.10F + (float) vel.y * 0.45F, -0.18F, 0.28F);
            sx -= airStretch * 0.55F;
            sz -= airStretch * 0.55F;
            sy += airStretch;
        }

        // 世界水平速度转到身体局部方向（用于前倾 / 侧倾）
        double theta = Math.toRadians(180.0F - bodyYaw);
        double cos = Math.cos(theta);
        double sin = Math.sin(theta);
        double vlx = vel.x * cos - vel.z * sin;
        double vlz = vel.x * sin + vel.z * cos;

        if (petting) {
            // 被抚摸（3 秒认主）：跟着抚摸者挥手的节奏 Q 弹压扁 / 回弹 + 小幅摇头晃脑，像被摸头的团子
            float pat = Math.abs(Mth.sin((float) (time * 0.785398D))); // 约 8 tick 一次 = 0.4 秒一拍
            float squish = 0.085F * pat;
            sx += squish;
            sz += squish;
            sy -= squish * 1.15F;
            bobY += 0.035F * pat;
            rollDeg += Mth.sin((float) (time * 0.392699D)) * 3.8F;
        } else if (phase == DangoPlayerComponent.PHASE_HARDENED) {
            // 变硬：弹出鼓胀 + 缓慢刚性脉动，不随移动大幅变形
            double phaseAge = (now - a.phaseChangeNanos) / 1.0E9D;
            if (phaseAge >= 0.0D && phaseAge < 0.40D) {
                float pop = Mth.sin((float) (phaseAge / 0.40D * Math.PI));
                sx += pop * 0.16F;
                sy += pop * 0.12F;
                sz += pop * 0.16F;
            }
            float rigidPulse = 1.0F + 0.025F * Mth.sin((float) (time * 0.16D));
            sx = (sx + 1.0F) * 0.5F * rigidPulse;
            sz = (sz + 1.0F) * 0.5F * rigidPulse;
            sy = (sy + 1.0F) * 0.5F * rigidPulse;
        } else if (phase == DangoPlayerComponent.PHASE_CARRIED) {
            // 被抱在手上：跟随主人移动左右摇摆 + 轻轻上下弹
            rollDeg += Mth.sin((float) (time * 0.20D)) * 6.0F + Mth.clamp((float) vlx * 90.0F, -10.0F, 10.0F);
            pitchDeg += Mth.clamp((float) vlz * 70.0F, -8.0F, 8.0F);
            bobY += Mth.sin((float) (time * 0.16D)) * 0.025F;
        } else if (phase == DangoPlayerComponent.PHASE_READY) {
            // 待拿起：紧张地小幅抖动 + 呼吸加快
            bobY += Mth.sin((float) (time * 0.35D)) * 0.03F;
            rollDeg += Mth.sin((float) (time * 1.9D)) * 2.4F;
            double phaseAge = (now - a.phaseChangeNanos) / 1.0E9D;
            if (phaseAge >= 0.0D && phaseAge < 0.35D) {
                float pulse = Mth.sin((float) (phaseAge / 0.35D * Math.PI));
                sx += pulse * 0.08F;
                sy += pulse * 0.08F;
                sz += pulse * 0.08F;
            }
        } else {
            // 普通团子：移动/跳跃时像史莱姆一样倾斜、蓄力压扁
            float moveAmt = Mth.clamp((float) hSpeed * 4.0F, 0.0F, 1.0F);
            pitchDeg += Mth.clamp((float) vlz * -150.0F, -18.0F, 18.0F);
            rollDeg += Mth.clamp((float) vlx * 120.0F, -14.0F, 14.0F);
            rollDeg += Mth.sin((float) (time * 0.09D) + phaseSeed) * (1.2F + 1.8F * moveAmt);
            if (onGround && moveAmt > 0.1F) {
                // 地面上准备跳时的轻微预压
                float pre = (float) (0.5D + 0.5D * Math.sin(time * 0.35D));
                sy *= 1.0F - 0.04F * pre * moveAmt;
                sx *= 1.0F + 0.03F * pre * moveAmt;
                sz *= 1.0F + 0.03F * pre * moveAmt;
            }
        }

        // 转向侧倾
        if (!a.hasYaw) {
            a.lastYaw = bodyYaw;
            a.hasYaw = true;
        }
        float dyaw = Mth.wrapDegrees(bodyYaw - a.lastYaw);
        a.lastYaw = bodyYaw;
        rollDeg += Mth.clamp(dyaw * 2.2F, -12.0F, 12.0F);

        // 主模型用 cutout 渲染（玩家皮肤透明像素走 alpha test，写深度、无半透明排序）：
        // 之前 entityTranslucent 两层头颅+外层帽层在第三人称/被抱时排序抖动，表现为“渲染自己会闪烁”。
        VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(texture));
        ModelPart model = headModel();

        poseStack.pushPose();
        poseStack.translate(0.0D, side / 2.0D + bobY, 0.0D);
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - bodyYaw));
        if (Math.abs(rollDeg) > 0.01F) poseStack.mulPose(Axis.ZP.rotationDegrees(rollDeg));
        if (Math.abs(pitchDeg) > 0.01F) poseStack.mulPose(Axis.XP.rotationDegrees(pitchDeg));
        // 头颅模型 8 单位 = 0.5 格：scale = side × 2 → side 0.5=0.5 格、1=1 格、2=2 格、4=4 格；再叠加局部压扁/拉伸
        float scale = side * 2.0F;
        // 与 LivingEntityRenderer 一致做 (-1,-1,1) 镜像，保证头像正立、皮肤不左右翻转
        poseStack.scale(-scale * sx, -scale * sy, scale * sz);
        model.render(poseStack, consumer, light, OverlayTexture.NO_OVERLAY);
        poseStack.popPose();
        renderTransformBurst(player, tickDelta, poseStack, buffers, light);
        return true;
    }

    /** 刀/盾预览首次加载做异常兜底，避免运行中替换 jar 时客户端崩在类加载上。 */
    private static void renderWeaponPreviewSafe(AbstractClientPlayer player, int form, PoseStack poseStack,
                                                MultiBufferSource buffers, int light, float tickDelta) {
        if (weaponPreviewBroken) return;
        try {
            DangoWeaponPreviewRenderer.render(player, form, poseStack, buffers, light, tickDelta);
        } catch (Throwable t) {
            weaponPreviewBroken = true;
            PathsRoleMod.LOGGER.error("DangoWeaponPreviewRenderer 加载/渲染失败，已停用刀盾预览（若运行中替换过 jar，请完全重启游戏）", t);
        }
    }

    // ============================================================
    // 变成刀 / 变成盾：皮肤像素粒子旋涡炸开动画（0.8 秒）
    // ============================================================

    private static final Map<UUID, Long> BURST_START_NANOS = new ConcurrentHashMap<>();
    private static final long BURST_DURATION_NANOS = 800_000_000L;

    /** 阶段切到 READY（开始变成刀/盾）或 HELD（真正变成物品）时调用。 */
    public static void triggerTransformFx(UUID playerId) {
        BURST_START_NANOS.put(playerId, System.nanoTime());
    }

    private static void renderTransformBurst(AbstractClientPlayer player, float tickDelta, PoseStack poseStack,
                                             MultiBufferSource buffers, int light) {
        Long start = BURST_START_NANOS.get(player.getUUID());
        if (start == null) return;
        long now = System.nanoTime();
        long elapsed = now - start;
        if (elapsed < 0L || elapsed > BURST_DURATION_NANOS) {
            BURST_START_NANOS.remove(player.getUUID(), start);
            return;
        }
        ResourceLocation texture = player.getSkin() != null ? player.getSkin().texture() : null;
        if (texture == null) return;

        float progress = (float) elapsed / (float) BURST_DURATION_NANOS;
        float p = 1.0F - (1.0F - progress) * (1.0F - progress); // ease-out
        float alpha = Math.max(0.0F, 1.0F - progress * 0.9F);
        double time = now / 1.0E9D;

        VertexConsumer consumer = buffers.getBuffer(RenderType.entityTranslucent(texture));
        float bodyYaw = Mth.rotLerp(tickDelta, player.yBodyRotO, player.yBodyRot);
        poseStack.pushPose();
        poseStack.translate(0.0D, 0.55D, 0.0D);
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - bodyYaw));
        PoseStack.Pose pose = poseStack.last();

        int index = 0;
        for (Voxel v : voxels()) {
            boolean emit = (index % 3) == 0; // 约 160 颗小方块，控制顶点数
            int seed = index++;
            if (!emit) continue;
            float s1 = fract(seed * 0.7548777F);
            float s2 = fract(seed * 0.5698403F + 0.37F);
            float s3 = fract(seed * 0.3819660F + 0.73F);
            // 旋涡式炸开：绕 Y 轴旋转 + 向外扩散 + 上飘，缩小淡出
            float angle = (float) (time * 4.5D * (0.6F + 0.8F * s3)) * p + s1 * Mth.TWO_PI;
            float radius = (0.25F + 0.85F * p) * (0.7F + 0.6F * s2);
            float cx = Mth.cos(angle) * radius;
            float cz = Mth.sin(angle) * radius;
            float cy = v.y * (1.0F - 0.55F * p) + (0.10F + 0.55F * s2) * p;
            float h = 0.048F * (1.0F - 0.55F * progress);
            emitCube(consumer, pose, cx, cy, cz, h, v.u0, v.v0, v.u1, v.v1, light, alpha);
        }
        poseStack.popPose();
    }

    // ============================================================
    // 粒子态 / 碎裂状态：皮肤像素方块群
    // ============================================================

    /** 一颗小方块：立方体局部坐标（±0.5 格）中心 + 它在 64×64 皮肤贴图上的 1 像素 UV 区域。 */
    private record Voxel(float x, float y, float z, float u0, float v0, float u1, float v1) {
    }

    private static List<Voxel> voxels;

    private static List<Voxel> voxels() {
        if (voxels == null) {
            List<Voxel> list = new ArrayList<>(512);
            // 性能优化：内层改用 step=2（每面 4x4 颗），配合外层 4x4 共约 192 颗（原来 480 颗，每帧少渲染约 60% 方块/顶点）
            addLayer(list, 0, 1.0F, 2);
            addLayer(list, 32, 1.125F, 2);
            voxels = list;
        }
        return voxels;
    }

    private static void addLayer(List<Voxel> out, int texOffsetU, float expand, int step) {
        final int[][] faceUv = {
                {8, 8}, {24, 8}, {16, 8}, {0, 8}, {8, 0}, {16, 0}
        };
        for (int face = 0; face < 6; face++) {
            int baseU = texOffsetU + faceUv[face][0];
            int baseV = faceUv[face][1];
            for (int row = 0; row < 8; row += step) {
                for (int col = 0; col < 8; col += step) {
                    float a = (-0.5F + (col + step * 0.5F) * 0.125F) * expand;
                    float b = (0.5F - (row + step * 0.5F) * 0.125F) * expand;
                    float plane = 0.5F * expand;
                    float x, y, z;
                    switch (face) {
                        case 0 -> { x = a; y = b; z = -plane; }
                        case 1 -> { x = -a; y = b; z = plane; }
                        case 2 -> { x = -plane; y = b; z = a; }
                        case 3 -> { x = plane; y = b; z = -a; }
                        case 4 -> { x = a; y = plane; z = -b; }
                        default -> { x = a; y = -plane; z = b; }
                    }
                    int px = baseU + Math.min(7, col + step / 2);
                    int py = baseV + Math.min(7, row + step / 2);
                    float u0 = (px + 0.12F) / 64.0F;
                    float v0 = (py + 0.12F) / 64.0F;
                    float u1 = (px + 0.88F) / 64.0F;
                    float v1 = (py + 0.88F) / 64.0F;
                    out.add(new Voxel(x, y, z, u0, v0, u1, v1));
                }
            }
        }
    }

    // 粒子态实体渲染：旋涡云，带飞行倾斜、拖尾流光、蜂群波动；坠地时散落一地后重新聚拢。
    // 由 DangoParticleEntityRenderer 调用，位置来自真实实体（有碰撞、不能穿墙）。
    public static void renderSwarmEntity(org.agmas.pathsrole.entity.DangoParticleEntity entity,
                                         AbstractClientPlayer owner, float tickDelta, PoseStack poseStack,
                                         MultiBufferSource buffers, int light) {
        if (owner == null || owner.isSpectator() || !owner.isAlive()) return;
        ResourceLocation texture = owner.getSkin() != null ? owner.getSkin().texture() : null;
        if (texture == null) return;

        VertexConsumer consumer = buffers.getBuffer(RenderType.entityTranslucent(texture));
        float bodyYaw = Mth.rotLerp(tickDelta, owner.yBodyRotO, owner.yBodyRot);
        double time = entity.tickCount + tickDelta;
        Vec3 vel = owner.getDeltaMovement();
        double speed = Math.min(1.0D, vel.length() * 4.0D);
        boolean onGround = entity.onGround() || owner.onGround();

        // 坠落散落：实体记录 splatTicks（0→38 递减），换算成 0~1.9s 的散落-回落进度
        float splatBlend = 0.0F;
        int splatTicks = entity.getSplatTicks();
        if (splatTicks > 0) {
            double splatAge = (38 - splatTicks + tickDelta) / 20.0D;
            if (splatAge >= 0.0D && splatAge <= 1.9D) {
                float settle = Mth.clamp((float) (splatAge / 0.22D), 0.0F, 1.0F);
                settle = 1.0F - (1.0F - settle) * (1.0F - settle) * (1.0F - settle);
                float recover = splatAge < 1.25D ? 1.0F : 1.0F - Mth.clamp((float) ((splatAge - 1.25D) / 0.65D), 0.0F, 1.0F);
                splatBlend = settle * recover;
            }
        }

        // 世界速度转成模型局部方向
        double theta = Math.toRadians(180.0F - bodyYaw);
        double cos = Math.cos(theta);
        double sin = Math.sin(theta);
        double vlx = vel.x * cos - vel.z * sin;
        double vlz = vel.x * sin + vel.z * cos;
        double vly = vel.y;

        // 飞行姿态：整体朝速度方向倾斜 + 悬浮起伏
        float flyPitch = Mth.clamp((float) vlz * 120.0F, -26.0F, 26.0F) * (1.0F - splatBlend);
        float flyRoll = Mth.clamp((float) -vlx * 110.0F, -24.0F, 24.0F) * (1.0F - splatBlend);
        flyRoll += Mth.sin((float) (time * 0.075D)) * 5.0F * (1.0F - splatBlend);
        float hoverBob = (!onGround ? Mth.sin((float) (time * 0.12D)) * 0.05F : 0.0F) * (1.0F - splatBlend);
        double cloudPulse = 1.0D + 0.06D * Math.sin(time * 0.10D);

        poseStack.pushPose();
        poseStack.translate(0.0D, 0.5D + hoverBob, 0.0D);
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - bodyYaw));
        if (Math.abs(flyPitch) > 0.01F) poseStack.mulPose(Axis.XP.rotationDegrees(flyPitch));
        if (Math.abs(flyRoll) > 0.01F) poseStack.mulPose(Axis.ZP.rotationDegrees(flyRoll));
        PoseStack.Pose pose = poseStack.last();

        float half = 0.048F;
        double globalBob = Math.sin(time * 0.09D) * 0.05D;
        int index = 0;
        for (Voxel v : voxels()) {
            float s1 = fract(index * 0.7548777F);
            float s2 = fract(index * 0.5698403F + 0.37F);
            float s3 = fract(index * 0.3819660F + 0.73F);

            // ---- 旋涡云（正常粒子态） ----
            double swirl = time * (0.040D + 0.035D * s3) + s1 * 0.9D;
            double swCos = Math.cos(swirl + 0.30D * Math.sin(time * 0.05D + v.y * 3.0D));
            double swSin = Math.sin(swirl + 0.30D * Math.sin(time * 0.05D + v.y * 3.0D));
            double bx = v.x * cloudPulse;
            double bz = v.z * cloudPulse;
            double rx = bx * swCos - bz * swSin;
            double rz = bx * swSin + bz * swCos;
            double puff = 1.0D + 0.11D * Math.sin(time * 0.13D + s1 * 6.28318D + v.y * 2.2D);
            double oy = v.y + Math.sin(time * 0.16D + s2 * 6.28318D) * 0.075D
                    + Math.sin(time * 0.085D + v.x * 4.0D) * 0.045D + globalBob;
            double lag = (0.9D + 2.4D * s3) * speed;
            rx -= vlx * lag;
            oy -= vly * lag;
            rz -= vlz * lag;
            if (speed > 0.05D) {
                double strand = (index % 4) * 1.5708D;
                double tp = time * 0.24D + s1 * 6.28318D + strand;
                double ribbon = (0.10D + 0.13D * speed) * (0.4D + 0.8D * s2);
                rx += Math.cos(tp) * ribbon;
                oy += Math.sin(tp) * ribbon * 0.9D;
                rz += Math.sin(tp) * ribbon * 0.7D;
            }
            rx *= puff;
            rz *= puff;

            double fx = rx;
            double fy = oy;
            double fz = rz;
            float yaw = 0.0F;
            float ox = half, oyHalf = half, oz = half;

            if (splatBlend > 0.001F) {
                // ---- 坠落散落：不规则簇团+离群颗粒铺开（约 2.4 格），随机大小与偏转 ----
                Scatter sc = scatterFor(index, 2.4F);
                float tx = sc.x * splatBlend;
                float tz = sc.z * splatBlend;
                float bounce = Math.abs(Mth.sin((float) (time * 0.14D) + s1 * 9.0F)) * 0.05F * splatBlend;
                float ty = -0.46F + 0.055F * s3 * splatBlend + bounce;
                fx = Mth.lerp(splatBlend, fx, tx);
                fy = Mth.lerp(splatBlend, fy, ty);
                fz = Mth.lerp(splatBlend, fz, tz);
                yaw = sc.yaw * splatBlend;
                float size = Mth.lerp(splatBlend, 0.22F, sc.size * 0.85F);
                ox = half * (1.0F + size); oyHalf = half * (1.0F - 0.25F * splatBlend * sc.size);
                oz = half * (1.0F + 0.8F * size);
            }
            emitBox(consumer, pose, (float) fx, (float) fy, (float) fz, ox, oyHalf, oz, yaw,
                    v.u0, v.v0, v.u1, v.v1, light, 1.0F);
            index++;
        }
        poseStack.popPose();
    }

    /** 不规则散落目标：7 个随机簇团中心 + 少量离群颗粒，每个粒子随机偏转与大小。 */
    private record Scatter(float x, float z, float yaw, float size) {
    }

    // 性能优化：散落目标只依赖 index/半径，预计算缓存，避免每帧每颗粒子重复算 hash 与三角函数
    private static final Scatter[] SCATTER_SWARM = new Scatter[256];
    private static final Scatter[] SCATTER_GROUND = new Scatter[256];

    private static Scatter scatterFor(int index, float maxRadius) {
        Scatter[] cache = maxRadius <= 2.5F ? SCATTER_SWARM : SCATTER_GROUND;
        int slot = index & 255;
        Scatter sc = cache[slot];
        if (sc == null) {
            sc = scatterTarget(index, maxRadius);
            cache[slot] = sc;
        }
        return sc;
    }

    private static Scatter scatterTarget(int index, float maxRadius) {
        float clusterPick = hash01(index, 17);
        int cluster = (int) (clusterPick * 7.0F) % 7;
        float ca = hash01(cluster + 31, 3) * Mth.TWO_PI;
        float cd = (0.15F + 0.62F * hash01(cluster + 31, 5)) * maxRadius * 0.62F;
        float cx = Mth.cos(ca) * cd;
        float cz = Mth.sin(ca) * cd;
        float la = hash01(index, 23) * Mth.TWO_PI;
        float lr = (0.06F + 0.48F * (float) Math.sqrt(hash01(index, 29))) * (0.7F + 0.5F * hash01(cluster + 31, 7));
        float x = cx + Mth.cos(la) * lr;
        float z = cz + Mth.sin(la) * lr;
        if (hash01(index, 41) > 0.86F) {
            // 离群颗粒：随机方向甩得更远
            float oa = hash01(index, 43) * Mth.TWO_PI;
            float od = maxRadius * (0.55F + 0.45F * hash01(index, 47));
            x = Mth.cos(oa) * od;
            z = Mth.sin(oa) * od;
        }
        float yaw = (hash01(index, 53) - 0.5F) * 1.6F;
        float size = 0.55F + 0.95F * hash01(index, 59);
        return new Scatter(x, z, yaw, size);
    }

    private static float hash01(int index, int salt) {
        int h = index * 374761393 + salt * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        h = h ^ (h >>> 16);
        return (h & 0xFFFFFF) / 16777216.0F;
    }

    /** 死亡 / 碎裂状态 60s：粒子散落在地面，缓慢起伏闪烁，部分粒子向上飘散。 */
    private static void renderGroundScatter(AbstractClientPlayer player, float tickDelta, PoseStack poseStack,
                                            MultiBufferSource buffers, int light) {
        Minecraft minecraft = Minecraft.getInstance();
        if (player == minecraft.player && minecraft.options.getCameraType().isFirstPerson()) {
            return; // 自己第一人称看不到脚下，交给第三人称（死亡时客户端会自动切到第三人称）
        }
        ResourceLocation texture = player.getSkin() != null ? player.getSkin().texture() : null;
        if (texture == null) return;

        PlayerAnim a = anim(player);
        long now = System.nanoTime();
        double age = (now - a.phaseChangeNanos) / 1.0E9D;
        double time = player.tickCount + tickDelta;
        float expand = Mth.clamp((float) (age / 0.55D), 0.0F, 1.0F);
        expand = 1.0F - (1.0F - expand) * (1.0F - expand) * (1.0F - expand);

        VertexConsumer consumer = buffers.getBuffer(RenderType.entityTranslucent(texture));
        poseStack.pushPose();
        PoseStack.Pose pose = poseStack.last();

        int index = 0;
        for (Voxel v : voxels()) {
            float s1 = fract(index * 0.7548777F);
            float s2 = fract(index * 0.5698403F + 0.37F);
            float s3 = fract(index * 0.3819660F + 0.73F);
            Scatter sc = scatterFor(index, 2.6F);
            // 原地散开时从团子方块位置过渡到地面
            float bx = v.x * 0.85F;
            float by = 0.5F + v.y * 0.85F;
            float bz = v.z * 0.85F;
            float tx = sc.x * expand;
            float tz = sc.z * expand;
            float shimmer = Mth.sin((float) (time * 0.07D) + s1 * 6.28318F + s2 * 3.0F);
            float ty = 0.035F + 0.055F * s3 + Math.abs(shimmer) * 0.035F;
            float x = Mth.lerp(expand, bx, tx);
            float y = Mth.lerp(expand, by, ty);
            float z = Mth.lerp(expand, bz, tz);
            // 少量“余烬”粒子慢慢上飘
            float alpha = 0.72F + 0.28F * Mth.sin((float) (time * 0.09D) + s3 * 6.28318F);
            if (s3 > 0.93F && expand >= 1.0F) {
                float rise = (float) (((time * 0.012D) + s1) % 1.0D);
                y += rise * 0.75F;
                alpha *= 1.0F - rise * 0.85F;
            }
            // 不规则颗粒：随机大小 + 随机偏转
            float hs = 0.036F * sc.size;
            emitBox(consumer, pose, x, y, z, hs, hs * (0.65F + 0.55F * s3), hs * (0.75F + 0.45F * s1),
                    sc.yaw * expand + s2 * 0.6F,
                    v.u0, v.v0, v.u1, v.v1, light, alpha);
            index++;
        }
        poseStack.popPose();
    }

    private static float fract(float value) {
        return value - (float) Math.floor(value);
    }

    private static void emitCube(VertexConsumer consumer, PoseStack.Pose pose, float cx, float cy, float cz, float h,
                                 float u0, float v0, float u1, float v1, int light) {
        emitCube(consumer, pose, cx, cy, cz, h, u0, v0, u1, v1, light, 1.0F);
    }

    private static void emitCube(VertexConsumer consumer, PoseStack.Pose pose, float cx, float cy, float cz, float h,
                                 float u0, float v0, float u1, float v1, int light, float alpha) {
        emitBox(consumer, pose, cx, cy, cz, h, h, h, 0.0F, u0, v0, u1, v1, light, alpha);
    }

    // 性能优化：复用渲染线程上的角点临时数组，避免每帧上百个立方体各 new 3 个 float[8] 造成 GC 抖动
    private static final float[] BOX_XS = new float[8];
    private static final float[] BOX_YS = new float[8];
    private static final float[] BOX_ZS = new float[8];

    /** 支持绕 Y 轴偏转 yawRad 与自定义长宽的方块（散落颗粒不规则化用）。 */
    private static void emitBox(VertexConsumer consumer, PoseStack.Pose pose, float cx, float cy, float cz,
                                float hx, float hy, float hz, float yawRad,
                                float u0, float v0, float u1, float v1, int light, float alpha) {
        float c = (float) Math.cos(yawRad);
        float s = (float) Math.sin(yawRad);
        // 8 个角：bit0 = +x, bit1 = +y, bit2 = +z
        float[] xs = BOX_XS, ys = BOX_YS, zs = BOX_ZS;
        for (int i = 0; i < 8; i++) {
            float lx = (i & 1) != 0 ? hx : -hx;
            float ly = (i & 2) != 0 ? hy : -hy;
            float lz = (i & 4) != 0 ? hz : -hz;
            xs[i] = cx + lx * c - lz * s;
            ys[i] = cy + ly;
            zs[i] = cz + lx * s + lz * c;
        }
        float nx = c, nz = s; // 旋转后的 X 轴法线 / -Z? 下面按面分别算
        quadIdx(consumer, pose, xs, ys, zs, 5, 1, 3, 7, u0, v0, u1, v1, nx, 0, nz, light, alpha);       // +X
        quadIdx(consumer, pose, xs, ys, zs, 0, 4, 6, 2, u0, v0, u1, v1, -nx, 0, -nz, light, alpha);    // -X
        quadIdx(consumer, pose, xs, ys, zs, 6, 7, 3, 2, u0, v0, u1, v1, 0, 1, 0, light, alpha);        // +Y
        quadIdx(consumer, pose, xs, ys, zs, 0, 1, 5, 4, u0, v0, u1, v1, 0, -1, 0, light, alpha);       // -Y
        quadIdx(consumer, pose, xs, ys, zs, 4, 5, 7, 6, u0, v0, u1, v1, -s, 0, c, light, alpha);       // +Z
        quadIdx(consumer, pose, xs, ys, zs, 1, 0, 2, 3, u0, v0, u1, v1, s, 0, -c, light, alpha);       // -Z
    }

    private static void quadIdx(VertexConsumer consumer, PoseStack.Pose pose, float[] xs, float[] ys, float[] zs,
                                int a, int b, int c, int d,
                                float u0, float v0, float u1, float v1,
                                float nx, float ny, float nz, int light, float alpha) {
        quad(consumer, pose,
                xs[a], ys[a], zs[a], xs[b], ys[b], zs[b], xs[c], ys[c], zs[c], xs[d], ys[d], zs[d],
                u0, v0, u1, v1, nx, ny, nz, light, alpha);
    }

    private static void quad(VertexConsumer consumer, PoseStack.Pose pose,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx2, float cy2, float cz2, float dx, float dy, float dz,
                             float u0, float v0, float u1, float v1,
                             float nx, float ny, float nz, int light, float alpha) {
        vertex(consumer, pose, ax, ay, az, u0, v0, nx, ny, nz, light, alpha);
        vertex(consumer, pose, bx, by, bz, u1, v0, nx, ny, nz, light, alpha);
        vertex(consumer, pose, cx2, cy2, cz2, u1, v1, nx, ny, nz, light, alpha);
        vertex(consumer, pose, dx, dy, dz, u0, v1, nx, ny, nz, light, alpha);
    }

    private static void vertex(VertexConsumer consumer, PoseStack.Pose pose, float x, float y, float z,
                               float u, float v, float nx, float ny, float nz, int light, float alpha) {
        int a = Math.max(0, Math.min(255, (int) (alpha * 255.0F)));
        consumer.addVertex(pose, x, y, z)
                .setColor(255, 255, 255, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, nx, ny, nz);
    }
}