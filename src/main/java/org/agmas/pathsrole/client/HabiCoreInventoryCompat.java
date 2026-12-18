package org.agmas.pathsrole.client;

import com.habitrain.core.api.client.menu.InventoryShopLayoutAccess;
import com.habitrain.core.api.client.menu.InventoryShopLayoutAccess.CustomSeatState;
import com.habitrain.core.api.client.menu.InventoryShopLayoutAccess.SeatBadgeKind;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Soft-dependency bridge to {@code habitrain_core}'s horizontal player seat strip and inventory layout coordinates.
 * Safe when {@code habitrain_core} is absent at runtime.
 */
public final class HabiCoreInventoryCompat {
    private static final boolean LOADED = FabricLoader.getInstance().isModLoaded("habitrain_core");

    private HabiCoreInventoryCompat() {
    }

    public static boolean isStripManaged(Screen screen) {
        return LOADED && Impl.isStripManaged(screen);
    }

    public static int centerY(Screen screen) {
        return LOADED ? Impl.centerY(screen) : (screen.height - 32) / 2;
    }

    public static int playerStripTop(Screen screen) {
        return LOADED ? Impl.playerStripTop(screen) : centerY(screen) + 40;
    }

    public static void reserveRoleSelection(Screen screen) {
        if (LOADED) {
            Impl.reserveRoleSelection(screen);
        }
    }

    public static void registerSelectionHint(Screen screen, @Nullable Component hint, int accentColor) {
        if (LOADED) {
            Impl.registerSelectionHint(screen, hint, accentColor);
        }
    }

    public static void trackRoleWidgets(Screen screen, List<? extends Button> widgets) {
        if (LOADED) {
            Impl.trackRoleWidgets(screen, widgets);
        }
    }

    public static void untrackRoleWidgets(Screen screen, List<? extends Button> widgets) {
        if (LOADED) {
            Impl.untrackRoleWidgets(screen, widgets);
        }
    }

    public static void clearSeatState(Button widget) {
        if (LOADED) {
            Impl.clearSeatState(widget);
        }
    }

    public static void setKiraSeatState(Button widget, boolean marked, @Nullable Component extraTooltip, boolean dimmed) {
        if (LOADED) {
            Impl.setKiraSeatState(widget, marked, extraTooltip, dimmed);
        }
    }

    private static final class Impl {
        static boolean isStripManaged(Screen screen) {
            return InventoryShopLayoutAccess.isStripManagedScreen(screen);
        }

        static int centerY(Screen screen) {
            return InventoryShopLayoutAccess.centerY(screen);
        }

        static int playerStripTop(Screen screen) {
            return InventoryShopLayoutAccess.playerStripTop(screen);
        }

        static void reserveRoleSelection(Screen screen) {
            InventoryShopLayoutAccess.reserveRoleSelection(screen);
        }

        static void registerSelectionHint(Screen screen, @Nullable Component hint, int accentColor) {
            InventoryShopLayoutAccess.registerSelectionHint(screen, hint, accentColor);
        }

        static void trackRoleWidgets(Screen screen, List<? extends Button> widgets) {
            InventoryShopLayoutAccess.trackRoleWidgets(screen, widgets);
        }

        static void untrackRoleWidgets(Screen screen, List<? extends Button> widgets) {
            InventoryShopLayoutAccess.untrackRoleWidgets(screen, widgets);
        }

        static void clearSeatState(Button widget) {
            InventoryShopLayoutAccess.setCustomSeatState(widget, null);
        }

        static void setKiraSeatState(Button widget, boolean marked, @Nullable Component extraTooltip, boolean dimmed) {
            InventoryShopLayoutAccess.setCustomSeatState(widget, new CustomSeatState(
                    marked ? SeatBadgeKind.MARKED : SeatBadgeKind.NONE,
                    null,
                    extraTooltip,
                    dimmed
            ));
        }
    }
}
