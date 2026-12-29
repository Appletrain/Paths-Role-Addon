package org.agmas.pathsrole.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.screens.Screen;
import org.agmas.pathsrole.game.roles.paths.abundance.dango.DangoArchiveDisplay;

/**
 * 客户端桥接：职业介绍/角色图鉴界面（habitrain_core 的 AppleRoleArchiveScreen，或任何
 * RoleArchive/RoleIntro 屏幕）打开时登记客户端线程，关闭后清除，供 {@link DangoArchiveDisplay}
 * 只在介绍界面渲染栈内把团子显示固定为特殊中立/粉色。
 */
public final class DangoRoleArchiveBridge {
    private DangoRoleArchiveBridge() {
    }

    public static void register() {
        ScreenEvents.BEFORE_INIT.register((client, screen, scaledWidth, scaledHeight) -> updateFor(screen));
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> updateFor(screen));
        ClientTickEvents.START_CLIENT_TICK.register(client -> updateFor(client != null ? client.screen : null));
        ClientTickEvents.END_CLIENT_TICK.register(client -> updateFor(client != null ? client.screen : null));
    }

    private static void updateFor(Screen screen) {
        if (isRoleArchiveScreen(screen)) {
            DangoArchiveDisplay.setArchiveUiThread(Thread.currentThread());
        } else {
            DangoArchiveDisplay.clearArchiveUiThread(Thread.currentThread());
        }
    }

    private static boolean isRoleArchiveScreen(Screen screen) {
        if (screen == null) return false;
        for (Class<?> type = screen.getClass(); type != null && Screen.class.isAssignableFrom(type); type = type.getSuperclass()) {
            String name = type.getName();
            if (name.equals("com.habitrain.core.client.gui.AppleRoleArchiveScreen")
                    || name.startsWith("com.habitrain.core.client.gui.RoleArchive")
                    || name.startsWith("org.agmas.noellesroles.client.screen.RoleIntro")) {
                return true;
            }
        }
        return false;
    }
}
