package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import io.wifi.starrailexpress.event.OnPlayerKilledPlayer;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.util.WeaponRaycastUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.agmas.pathsrole.PathsRoleMod;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 上游（StarRailExpress / habitrain_core / NoellesRoles）高版本 API 的反射桥。
 *
 * 为什么存在：role-api 编译桩只导出角色 API 的最小子集，而团子需要复用上游 GameMode.killPlayer 的
 * 完整结算（悬赏、击杀金币、加时、心情、回放、语音等）与若干角色钩子；这些方法只在运行时完整版 jar 中。
 *
 * 设计约束：
 *  - 不修改上游，只反射调用；
 *  - 方法/字段解析结果缓存，避免每次击杀重复遍历 getMethods()；
 *  - 解析失败写 WARN（同签名只告警一次，避免刷屏），调用失败写 WARN 并返回 null，由调用方按保守策略处理；
 *  - 所有入参可空时安全返回 null，不向事件回调抛异常。
 */
public final class DangoUpstream {
    private static final Map<String, Method> METHOD_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Object> FIELD_CACHE = new ConcurrentHashMap<>();
    private static final Object NULL_FIELD = new Object();
    private static final Map<String, Boolean> WARNED = new ConcurrentHashMap<>();

    private DangoUpstream() {
    }

    private static void warnOnce(String key, String message, Object... args) {
        if (WARNED.putIfAbsent(key, Boolean.TRUE) == null) {
            PathsRoleMod.LOGGER.warn(message, args);
        }
    }

    /** 反射调用运行时完整版上游实例方法（按方法名+参数个数/类型匹配）。 */
    @Nullable
    public static Object invokeUpstream(@Nullable Object target, String methodName, Object... args) {
        if (target == null) return null;
        return invokeUpstreamMethod(target.getClass(), target, methodName, args);
    }

    @Nullable
    public static Object invokeUpstreamStatic(Class<?> cls, String methodName, Object... args) {
        return invokeUpstreamMethod(cls, null, methodName, args);
    }

    @Nullable
    public static Object invokeUpstreamStaticByClass(String className, String methodName, Object... args) {
        try {
            return invokeUpstreamStatic(Class.forName(className), methodName, args);
        } catch (Throwable t) {
            warnOnce("class:" + className, "Failed to resolve upstream class {} for reflection call {}: {}",
                    className, methodName, t.toString());
            return null;
        }
    }

    @Nullable
    private static Object invokeUpstreamMethod(@Nullable Class<?> cls, @Nullable Object target,
                                               @Nullable String methodName, @Nullable Object... args) {
        if (cls == null || methodName == null || args == null) return null;
        Method m = resolveMethod(cls, methodName, args);
        if (m == null) {
            warnOnce("method:" + cls.getName() + "#" + methodName + "#" + args.length,
                    "Reflection method not found: {}.{} with {} args", cls.getName(), methodName, args.length);
            return null;
        }
        try {
            return m.invoke(target, args);
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("Reflection call failed: {}.{}({})",
                    cls.getName(), methodName, args.length, t);
            return null;
        }
    }

    @Nullable
    private static Method resolveMethod(Class<?> cls, String methodName, Object[] args) {
        String key = cacheKey(cls, methodName, args);
        Method cached = METHOD_CACHE.get(key);
        if (cached != null) return cached;
        for (Method m : cls.getMethods()) {
            if (!m.getName().equals(methodName) || m.getParameterCount() != args.length) continue;
            Class<?>[] p = m.getParameterTypes();
            boolean compatible = true;
            for (int i = 0; i < args.length; i++) {
                if (!isReflectArgCompatible(p[i], args[i])) {
                    compatible = false;
                    break;
                }
            }
            if (!compatible) continue;
            // getMethods() 只返回公共方法，无需（也不允许在角色边界测试里）调用 setAccessible
            METHOD_CACHE.put(key, m);
            return m;
        }
        return null;
    }

    /** 缓存键：类名+方法名+参数个数+各参数运行时类型（null 用 * 占位，区分常见重载）。 */
    private static String cacheKey(Class<?> cls, String methodName, Object[] args) {
        StringBuilder sb = new StringBuilder(cls.getName()).append('#').append(methodName).append('#').append(args.length);
        for (Object arg : args) {
            sb.append(':').append(arg == null ? "*" : arg.getClass().getName());
        }
        return sb.toString();
    }

    /** 反射参数兼容判定（支持 int/boolean 等基本类型与包装类型）。 */
    private static boolean isReflectArgCompatible(Class<?> param, @Nullable Object arg) {
        if (arg == null) return !param.isPrimitive();
        if (param.isInstance(arg)) return true;
        if (param == int.class) return arg instanceof Integer;
        if (param == boolean.class) return arg instanceof Boolean;
        if (param == long.class) return arg instanceof Long;
        if (param == double.class) return arg instanceof Double;
        if (param == float.class) return arg instanceof Float;
        if (param == short.class) return arg instanceof Short;
        if (param == byte.class) return arg instanceof Byte;
        if (param == char.class) return arg instanceof Character;
        return false;
    }

    @Nullable
    public static Object readStaticField(String className, String fieldName) {
        String key = className + "#" + fieldName;
        Object cached = FIELD_CACHE.get(key);
        if (cached == NULL_FIELD) return null;
        if (cached != null) return cached;
        try {
            Field f = Class.forName(className).getField(fieldName);
            Object value = f.get(null);
            FIELD_CACHE.put(key, value == null ? NULL_FIELD : value);
            return value;
        } catch (Throwable t) {
            warnOnce("field:" + key, "Failed to read upstream static field {}.{}: {}", className, fieldName, t.toString());
            FIELD_CACHE.put(key, NULL_FIELD);
            return null;
        }
    }

    @Nullable
    public static Object readEnumConstant(String className, String constantName) {
        try {
            Class<?> cls = Class.forName(className);
            if (cls.isEnum()) {
                @SuppressWarnings({"unchecked", "rawtypes"})
                Object value = Enum.valueOf((Class<? extends Enum>) cls, constantName);
                return value;
            }
            warnOnce("enum:" + className, "Upstream class {} is not an enum (wanted {})", className, constantName);
        } catch (Throwable t) {
            warnOnce("enum:" + className + "#" + constantName, "Failed to read upstream enum {}.{}: {}",
                    className, constantName, t.toString());
        }
        return null;
    }

    /** 反射读取 TrainVoicePlugin.isVoiceChatMissing()（缺失时按不可用处理，绝不误调用 addPlayer）。 */
    public static boolean isVoiceChatMissing() {
        try {
            Class<?> cls = Class.forName("io.wifi.starrailexpress.compat.TrainVoicePlugin");
            Object result = cls.getMethod("isVoiceChatMissing").invoke(null);
            return !(result instanceof Boolean available) || available;
        } catch (Throwable t) {
            return true;
        }
    }

    public static int invokeGiveKillerBalanceEvent(ServerPlayer victim, ServerPlayer killer, ResourceLocation reason) {
        try {
            Class<?> cls = Class.forName("io.wifi.starrailexpress.event.OnGiveKillerBalance");
            Object event = cls.getField("EVENT").get(null);
            Object invoker = invokeUpstream(event, "invoker");
            Object result = invokeUpstream(invoker, "onGiveKillerBalance", victim, killer, reason);
            return result instanceof Integer i ? i : 0;
        } catch (Throwable t) {
            PathsRoleMod.LOGGER.warn("Failed to invoke OnGiveKillerBalance for dango downing reward", t);
            return 0;
        }
    }

    /**
     * 上游 KnifeStabPayload 用 WeaponRaycastUtils.hasWeaponLineOfSight 做多采样点视线校验；
     * role-api 编译桩未导出该方法，运行时完整版 StarRailExpress 才有，因此反射调用并在缺失时回退原版视线。
     */
    public static boolean hasWeaponLineOfSight(ServerPlayer holder, ServerPlayer target) {
        if (holder == null || target == null || holder.level() == null) return false;
        Object result = invokeUpstreamStatic(WeaponRaycastUtils.class, "hasWeaponLineOfSight",
                holder.level(), holder, target, DangoEvents.DANGO_KNIFE_REACH, false);
        if (result instanceof Boolean b) return b;
        return holder.hasLineOfSight(target);
    }

    /** 从原版伤害来源取死亡原因 ResourceLocation（用于致命伤路径补发奖励；无法取得时返回 null）。 */
    @Nullable
    public static ResourceLocation deathReasonFromDamage(@Nullable DamageSource source) {
        if (source == null) return null;
        try {
            return source.typeHolder().unwrapKey().map(key -> key.location()).orElse(null);
        } catch (Throwable t) {
            return null;
        }
    }

    public static OnPlayerKilledPlayer.DeathReason mapKillEventReason(@Nullable ResourceLocation deathReason) {
        if (deathReason == null) return OnPlayerKilledPlayer.DeathReason.UNKNOWN;
        return switch (deathReason.getPath()) {
            case "knife_stab", "knife" -> OnPlayerKilledPlayer.DeathReason.KNIFE;
            // 上游将 derringer_shot / revolver_shot / gun_shot 统一映射为 GUN_SHOOT
            case "gun_shot", "gun", "derringer_shot", "revolver_shot" -> OnPlayerKilledPlayer.DeathReason.GUN_SHOOT;
            case "grenade" -> OnPlayerKilledPlayer.DeathReason.GRENADE;
            case "bat_hit" -> OnPlayerKilledPlayer.DeathReason.BAT;
            case "poison" -> OnPlayerKilledPlayer.DeathReason.POISON;
            case "arrow" -> OnPlayerKilledPlayer.DeathReason.ARROW;
            case "trident" -> OnPlayerKilledPlayer.DeathReason.TRIDENT;
            default -> OnPlayerKilledPlayer.DeathReason.UNKNOWN;
        };
    }

    /** 清空反射缓存（整局重置/热重载场景可调用，避免持有旧类引用）。 */
    public static void clearCaches() {
        METHOD_CACHE.clear();
        FIELD_CACHE.clear();
        WARNED.clear();
    }
}
