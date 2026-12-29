package org.agmas.pathsrole.game.roles.paths.abundance.dango;

import org.jetbrains.annotations.Nullable;

/**
 * 仅用于职业介绍/角色图鉴界面的团子展示状态。
 *
 * 团子的阵营、颜色等规则会随当前跟随阵营在游戏内动态变化；但职业介绍界面要求始终显示
 * “特殊中立 + 团子本色”，且不修改上游界面源码。客户端桥接器在角色图鉴界面打开时把
 * 当前客户端线程登记为 {@link #archiveUiThread}，这里再按调用栈确认确实来自角色图鉴
 * 相关类，才让 {@code ModRoles.DANGO} 的展示属性返回固定特殊中立值。
 *
 * 本类不引用任何客户端类（纯栈/线程判断），
 * 服务端、单人集成服务端线程以及其他界面都不会命中，游戏内机制不受影响。
 */
public final class DangoArchiveDisplay {
    private static final int MAX_STACK_DEPTH = 32;
    private static final StackWalker STACK_WALKER = StackWalker.getInstance();

    private static volatile Thread archiveUiThread;

    private DangoArchiveDisplay() {
    }

    /** 由客户端桥接器在角色图鉴界面打开时设置当前线程。 */
    public static void setArchiveUiThread(@Nullable Thread thread) {
        archiveUiThread = thread;
    }

    /** 仅在登记线程仍一致时清除，避免误清其他线程的状态。 */
    public static void clearArchiveUiThread(@Nullable Thread thread) {
        if (thread != null && archiveUiThread == thread) {
            archiveUiThread = null;
        }
    }

    /** 当前调用是否正在角色介绍/角色图鉴界面内读取团子的展示属性。 */
    public static boolean isActive() {
        Thread thread = archiveUiThread;
        if (thread == null || Thread.currentThread() != thread) return false;
        try {
            return STACK_WALKER.walk(frames -> frames.limit(MAX_STACK_DEPTH)
                    .map(StackWalker.StackFrame::getClassName)
                    .anyMatch(DangoArchiveDisplay::isRoleArchiveCaller));
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isRoleArchiveCaller(String className) {
        if (className == null) return false;
        return className.startsWith("com.habitrain.core.client.gui.RoleArchive")
                || className.startsWith("com.habitrain.core.client.gui.DecoArt")
                || className.equals("com.habitrain.core.client.gui.AppleRoleArchiveScreen")
                || className.startsWith("org.agmas.noellesroles.client.screen.RoleIntro");
    }
}
