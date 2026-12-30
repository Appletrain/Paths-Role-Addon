package org.agmas.pathsrole.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoItems;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoEvents;
import org.agmas.pathsrole.item.DangoShieldItem;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.renderer.GeoItemRenderer;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 团子刀 / 盾 / 开锁器的 GeckoLib 物品渲染器：
 *  - 模型不是“头按在物品上”，而是用 GeckoLib geo 模型把刀/盾/开锁器本身做成皮肤像素块；
 *  - 贴图动态取团子玩家当前皮肤（DangoItems.readDangoUuid）；
 *  - 第一次出现时播放 GeckoLib materialize 动画 + 触发 DangoRenderer 的皮肤粒子爆发。
 */
public class DangoItemGeoRenderer<T extends Item & GeoAnimatable> extends GeoItemRenderer<T>
        implements BuiltinItemRendererRegistry.DynamicItemRenderer {
    private static final Set<Long> MATERIALIZED = ConcurrentHashMap.newKeySet();

    public DangoItemGeoRenderer(ResourceLocation modelId) {
        super(new DangoItemGeoModel<>(modelId));
    }

    @Override
    public ResourceLocation getTextureLocation(T animatable) {
        return skinFor(DangoItems.readDangoUuid(this.currentItemStack));
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext transformType, PoseStack poseStack,
                             MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        // 只在实际手持/第三人称展示时触发“部件飞入拼接”动画与粒子爆发；
        // 背包/快捷栏 GUI 图标不消耗这次一次性动画，否则进了背包就播完、拿在手上反而没动画了。
        if (isHeldRenderContext(transformType)) {
            UUID owner = DangoItems.readDangoUuid(stack);
            long geoId = software.bernie.geckolib.animatable.GeoItem.getId(stack);
            long key = geoId != Long.MAX_VALUE ? geoId
                    : (owner == null ? stack.getItem().hashCode()
                    : owner.getMostSignificantBits() ^ owner.getLeastSignificantBits() ^ stack.getItem().hashCode());
            if (MATERIALIZED.add(key)) {
                if (owner != null) {
                    DangoRenderer.triggerTransformFx(owner);
                }
                T item = (T) stack.getItem();
                item.getAnimatableInstanceCache().getManagerForId(geoId).tryTriggerAnimation("main", "materialize");
            }
        }
        // 举盾格挡时的姿态：把展示变换从“平端”切换到原版盾牌 blocking 同款姿态
        if (stack.getItem() instanceof DangoShieldItem && isLocallyBlocking(stack, transformType)) {
            applyBlockingPose(poseStack, transformType);
        }
        // 盾牌手持变换直接沿用原版盾牌的 JSON（原版盾牌是 BEWLR 模型：ItemRenderer 会先 translate(-0.5) 再画它）；
        // GeckoLib 的 preRender(+0.5) 把这个 -0.5 抵消了，所以手持/第三人称要补回 -0.5，盾牌才会像原版盾那样贴在手臂上。
        if (stack.getItem() instanceof DangoShieldItem && isHeldRenderContext(transformType)) {
            poseStack.translate(-0.5F, -0.5F, -0.5F);
        }
        super.renderByItem(stack, transformType, poseStack, bufferSource, packedLight, packedOverlay);
    }

    /** 第一人称 / 第三人称手持或展示（不含 GUI 背包图标、展示框、掉落物）。 */
    private static boolean isHeldRenderContext(ItemDisplayContext context) {
        return context.firstPerson()
                || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
    }

    /** 本地玩家/所渲染的持有者正在举着这面团子盾（右键长按使用中）。 */
    private static boolean isLocallyBlocking(ItemStack stack, ItemDisplayContext context) {
        if (context != ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                && context != ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                && context != ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                && context != ItemDisplayContext.THIRD_PERSON_LEFT_HAND) {
            return false;
        }
        Player player = Minecraft.getInstance().player;
        if (player == null || !player.isUsingItem()) return false;
        ItemStack using = player.getUseItem();
        return using.getItem() == stack.getItem()
                && Objects.equals(DangoItems.readDangoUuid(using), DangoItems.readDangoUuid(stack));
    }

    // 注意：ItemTransform 构造器接收的是“格”单位（JSON 里的像素数值会被反序列化器 ×0.0625）
    private static Vector3f px(float x, float y, float z) {
        return new Vector3f(x * 0.0625F, y * 0.0625F, z * 0.0625F);
    }

    private static final ItemTransform NORMAL_RIGHT_FP = new ItemTransform(
            new Vector3f(0, 180, 5), px(-10, 2, -10), new Vector3f(1.25F, 1.25F, 1.25F));
    private static final ItemTransform NORMAL_LEFT_FP = new ItemTransform(
            new Vector3f(0, 180, 5), px(10, 0, -10), new Vector3f(1.25F, 1.25F, 1.25F));
    private static final ItemTransform NORMAL_RIGHT_TP = new ItemTransform(
            new Vector3f(0, 90, 0), px(10, 6, -4), new Vector3f(1, 1, 1));
    private static final ItemTransform NORMAL_LEFT_TP = new ItemTransform(
            new Vector3f(0, 90, 0), px(10, 6, 12), new Vector3f(1, 1, 1));

    private static final ItemTransform BLOCK_RIGHT_FP = new ItemTransform(
            new Vector3f(0, 180, -5), px(-15, 5, -11), new Vector3f(1.25F, 1.25F, 1.25F));
    private static final ItemTransform BLOCK_LEFT_FP = new ItemTransform(
            new Vector3f(0, 180, -5), px(5, 5, -11), new Vector3f(1.25F, 1.25F, 1.25F));
    private static final ItemTransform BLOCK_RIGHT_TP = new ItemTransform(
            new Vector3f(45, 155, 0), px(-3.49F, 11, -2), new Vector3f(1, 1, 1));
    private static final ItemTransform BLOCK_LEFT_TP = new ItemTransform(
            new Vector3f(45, 155, 0), px(11.51F, 7, 2.5F), new Vector3f(1, 1, 1));

    private static void applyBlockingPose(PoseStack poseStack, ItemDisplayContext context) {
        boolean leftHand = context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
        ItemTransform normal;
        ItemTransform blocking;
        switch (context) {
            case FIRST_PERSON_RIGHT_HAND -> { normal = NORMAL_RIGHT_FP; blocking = BLOCK_RIGHT_FP; }
            case FIRST_PERSON_LEFT_HAND -> { normal = NORMAL_LEFT_FP; blocking = BLOCK_LEFT_FP; }
            case THIRD_PERSON_RIGHT_HAND -> { normal = NORMAL_RIGHT_TP; blocking = BLOCK_RIGHT_TP; }
            case THIRD_PERSON_LEFT_HAND -> { normal = NORMAL_LEFT_TP; blocking = BLOCK_LEFT_TP; }
            default -> { return; }
        }
        PoseStack normalStack = new PoseStack();
        normal.apply(leftHand, normalStack);
        PoseStack blockStack = new PoseStack();
        blocking.apply(leftHand, blockStack);
        // ItemRenderer 已经应用了 normal 变换与 translate(-0.5)；右乘修正矩阵替换为 blocking 变换
        Matrix4f fix = new Matrix4f().translation(0.5F, 0.5F, 0.5F)
                .mul(new Matrix4f(normalStack.last().pose()).invert())
                .mul(blockStack.last().pose())
                .mul(new Matrix4f().translation(-0.5F, -0.5F, -0.5F));
        poseStack.mulPose(fix);
    }

    public static ResourceLocation skinFor(@Nullable UUID uuid) {
        if (uuid != null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() != null) {
                var info = mc.getConnection().getPlayerInfo(uuid);
                if (info != null && info.getSkin() != null) {
                    return info.getSkin().texture();
                }
            }
            return DefaultPlayerSkin.get(uuid).texture();
        }
        return DefaultPlayerSkin.getDefaultTexture();
    }

    @Override
    public void render(ItemStack stack, ItemDisplayContext transformType, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        renderByItem(stack, transformType, poseStack, bufferSource, packedLight, packedOverlay);
    }
}
