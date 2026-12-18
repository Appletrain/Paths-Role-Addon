package org.agmas.pathsrole.client.widget;

import io.wifi.starrailexpress.contract.client.PlayerSeat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.agmas.pathsrole.client.screen.WantedPosterScreen;

import java.util.UUID;

public class WantedPosterPlayerWidget extends Button implements PlayerSeat {
    private final WantedPosterScreen screen;
    private final UUID playerUuid;
    private final String playerName;
    private final ResourceLocation skinTexture;
    private final int size;

    public WantedPosterPlayerWidget(
            WantedPosterScreen screen,
            int x,
            int y,
            int size,
            UUID playerUuid,
            String playerName,
            ResourceLocation skinTexture
    ) {
        super(x, y, size, size, Component.literal(playerName), b -> screen.onPlayerSelected(playerUuid, playerName), DEFAULT_NARRATION);
        this.screen = screen;
        this.playerUuid = playerUuid;
        this.playerName = playerName;
        this.skinTexture = skinTexture;
        this.size = size;
    }

    @Override
    protected void renderWidget(GuiGraphics context, int mouseX, int mouseY, float delta) {
        int bgColor = this.isHovered() ? 0xD26E4B28 : 0xAA412D19;
        context.fill(getX() - 2, getY() - 2, getX() + size + 2, getY() + size + 2, bgColor);

        int borderColor = this.isHovered() ? 0xFFDCD478 : 0xFF9B7346;
        context.renderOutline(getX() - 2, getY() - 2, size + 4, size + 4, borderColor);

        if (skinTexture != null) {
            PlayerFaceRenderer.draw(context, skinTexture, getX(), getY(), size);
        }

        if (this.isHovered()) {
            drawHighlight(context, getX(), getY(), 0);
            Font font = Minecraft.getInstance().font;
            if (font == null) return;
            context.renderTooltip(font, Component.literal(playerName), getX(), getY() - 12);
        }
    }

    private void drawHighlight(GuiGraphics context, int x, int y, int z) {
        int color = 0x64FFD778;
        context.fillGradient(RenderType.guiOverlay(), x, y, x + size, y + size, color, color, z);
    }

    @Override
    public void renderString(GuiGraphics context, Font textRenderer, int color) {
    }

    @Override public UUID seatId() { return playerUuid; }
}