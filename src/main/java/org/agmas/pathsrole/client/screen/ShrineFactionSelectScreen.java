package org.agmas.pathsrole.client.screen;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.agmas.pathsrole.network.ShrineFactionSelectPayload;

@Environment(EnvType.CLIENT)
public class ShrineFactionSelectScreen extends Screen {

    private static final int GUI_WIDTH = 200;
    private static final int GUI_HEIGHT = 120;
    private static final int BUTTON_WIDTH = 160;
    private static final int BUTTON_HEIGHT = 20;

    public ShrineFactionSelectScreen() {
        super(Component.translatable("gui.pathsrole.shrine_faction_select.title"));
    }

    @Override
    protected void init() {
        super.init();
        int centerX = this.width / 2;
        int startY = this.height / 2 - GUI_HEIGHT / 2;

        addRenderableWidget(Button.builder(
                Component.literal("杀手阵营（含中立偏杀手）"),
                btn -> {
                    ClientPlayNetworking.send(new ShrineFactionSelectPayload(ShrineFactionSelectPayload.Faction.KILLER));
                    onClose();
                })
                .pos(centerX - BUTTON_WIDTH / 2, startY + 35)
                .size(BUTTON_WIDTH, BUTTON_HEIGHT)
                .build());

        addRenderableWidget(Button.builder(
                Component.literal("无辜者阵营"),
                btn -> {
                    ClientPlayNetworking.send(new ShrineFactionSelectPayload(ShrineFactionSelectPayload.Faction.INNOCENT));
                    onClose();
                })
                .pos(centerX - BUTTON_WIDTH / 2, startY + 65)
                .size(BUTTON_WIDTH, BUTTON_HEIGHT)
                .build());
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        int centerX = this.width / 2;
        int startY = this.height / 2 - GUI_HEIGHT / 2;

        // 遮罩必须在画按钮之前：原来是先 super.render 画完按钮再铺一层 0xCC000000 黑，
        // 把按钮整个盖住，看起来像「灰掉点不了」。
        guiGraphics.fill(centerX - GUI_WIDTH / 2, startY, centerX + GUI_WIDTH / 2, startY + GUI_HEIGHT, 0xCC000000);

        super.render(guiGraphics, mouseX, mouseY, partialTick);

        guiGraphics.drawCenteredString(this.font, this.title, centerX, startY + 12, 0xFFDDAADD);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}