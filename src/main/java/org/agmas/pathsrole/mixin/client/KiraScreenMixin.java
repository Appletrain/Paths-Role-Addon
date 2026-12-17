package org.agmas.pathsrole.mixin.client;

import io.wifi.starrailexpress.client.gui.screen.ingame.LimitedInventoryScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.client.gui.components.Button;
import org.agmas.pathsrole.client.HabiCoreInventoryCompat;
import org.agmas.pathsrole.client.PlayerPaginationHelper;
import org.agmas.pathsrole.client.RoleScreenHelper;
import org.agmas.pathsrole.client.widget.KiraPlayerWidget;
import org.agmas.pathsrole.init.ModRoles;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Mixin(value = LimitedInventoryScreen.class, priority = 500)
public abstract class KiraScreenMixin
        extends io.wifi.starrailexpress.client.gui.screen.ingame.LimitedHandledScreen<InventoryMenu>
        implements PlayerPaginationHelper.ScreenWithChildren {
    @Unique
    private static final PlayerPaginationHelper.PaginationTextProvider TEXT_PROVIDER = new PlayerPaginationHelper.PaginationTextProvider() {
        @Override
        public String getPageTranslationKey() {
            return "hud.pagination.page";
        }

        @Override
        public String getPrevTranslationKey() {
            return "hud.pagination.prev";
        }

        @Override
        public String getNextTranslationKey() {
            return "hud.pagination.next";
        }
    };

    @Shadow @Final
    public LocalPlayer player;

    @Unique
    private RoleScreenHelper<PlayerInfo> roleScreenHelper;

    public KiraScreenMixin(InventoryMenu handler, Inventory inventory, Component title) {
        super(handler, inventory, title);
    }

    @Unique
    private RoleScreenHelper<PlayerInfo> getRoleScreenHelper() {
        if (roleScreenHelper == null) {
            roleScreenHelper = new RoleScreenHelper<>(
                    player,
                    ModRoles.KIRA,
                    this::createKiraWidget,
                    TEXT_PROVIDER,
                    this::drawKiraSelectionHint,
                    this::getEligiblePlayers
            );
        }
        return roleScreenHelper;
    }

    @Unique
    private KiraPlayerWidget createKiraWidget(int x, int y, PlayerInfo playerEntity, int index) {
        KiraPlayerWidget widget = new KiraPlayerWidget(
                (LimitedInventoryScreen) (Object) this,
                x, y, playerEntity
        );
        addDrawableChild(widget);
        return widget;
    }

    @Unique
    private void drawKiraSelectionHint(GuiGraphics context, int centerX, int centerY) {
        Component text = Component.translatable("hud.pathsrole.kira.player_selection");
        if (HabiCoreInventoryCompat.isStripManaged(this)) {
            HabiCoreInventoryCompat.registerSelectionHint(this, text, 0xFF5AD2E6);
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.font == null) return;
        int textWidth = client.font.width(text);
        context.drawString(client.font, text, centerX - textWidth / 2, centerY + 40, 0xFF00FFFF);
    }

    @Unique
    private List<PlayerInfo> getEligiblePlayers() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null || client.getConnection() == null) {
            return List.of();
        }

        // 吉良吉影可以对自己切换静音（JEB），所以自己的头像也要显示，并排在第一页首位。
        java.util.UUID selfId = player.getUUID();
        List<PlayerInfo> eligible = new java.util.ArrayList<>(client.getConnection().getListedOnlinePlayers());
        PlayerInfo selfInfo = client.getConnection().getPlayerInfo(selfId);
        if (selfInfo != null && eligible.stream().noneMatch(a -> Objects.equals(a.getProfile().getId(), selfId))) {
            eligible.add(selfInfo);
        }
        eligible.sort(java.util.Comparator.comparingInt(
                (PlayerInfo a) -> Objects.equals(a.getProfile().getId(), selfId) ? 0 : 1));
        return eligible;
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void kiraaddon$onRender(GuiGraphics context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        kiraaddon$syncSeatStates();
        getRoleScreenHelper().onRender(context, this);
    }

    @Unique
    private void kiraaddon$syncSeatStates() {
        if (roleScreenHelper != null && roleScreenHelper.isRoleActive()) {
            for (Button btn : roleScreenHelper.getPaginationHelper().getManagedPlayerWidgets()) {
                if (btn instanceof KiraPlayerWidget kpw) {
                    kpw.syncCustomSeatState();
                }
            }
        }
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void kiraaddon$onInit(CallbackInfo ci) {
        if (roleScreenHelper != null) {
            roleScreenHelper.getPaginationHelper().clearManagedWidgets(this);
        }
        roleScreenHelper = null;
        RoleScreenHelper<PlayerInfo> helper = getRoleScreenHelper();
        helper.onInit(this);
        if (helper.isRoleActive() && HabiCoreInventoryCompat.isStripManaged(this)) {
            HabiCoreInventoryCompat.registerSelectionHint(
                    this, Component.translatable("hud.pathsrole.kira.player_selection"), 0xFF5AD2E6);
            kiraaddon$syncSeatStates();
        }
    }
}
