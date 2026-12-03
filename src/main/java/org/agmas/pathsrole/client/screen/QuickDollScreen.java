package org.agmas.pathsrole.client.screen;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.agmas.pathsrole.network.CraftDollPayload;

@Environment(value = EnvType.CLIENT)
public class QuickDollScreen extends Screen {

    private static final int PANEL_W = 176;
    private static final int PANEL_H = 58;
    private static final int PADDING = 8;

    private EditBox nameInput;

    public QuickDollScreen() {
        super(Component.translatable("screen.pathsrole.quick_doll"));
    }

    @Override
    protected void init() {
        int centerX = width / 2;
        int centerY = height / 2;
        int panelX = centerX - PANEL_W / 2;
        int panelY = centerY - PANEL_H / 2;

        String defaultName = "";
        if (minecraft != null && minecraft.player != null) {
            defaultName = minecraft.player.getGameProfile().getName();
        }
        String prevName = nameInput != null ? nameInput.getValue() : defaultName;

        nameInput = new EditBox(font, panelX + PADDING, panelY + PADDING,
                PANEL_W - PADDING * 2, 16, Component.literal(""));
        nameInput.setMaxLength(16);
        nameInput.setValue(prevName.isEmpty() ? defaultName : prevName);
        nameInput.setFocused(true);
        addRenderableWidget(nameInput);

        addRenderableWidget(Button.builder(Component.translatable("screen.pathsrole.quick_doll.craft"), btn -> onCraft())
                .pos(panelX + PANEL_W / 2 - 30, panelY + PADDING + 20)
                .size(60, 16)
                .build());
    }

    private void onCraft() {
        if (nameInput == null) return;
        String name = nameInput.getValue() != null ? nameInput.getValue().trim() : "";
        if (name.isEmpty()) return;

        float[] boneData = new float[22];
        boneData[21] = 1.0f;

        try {
            ClientPlayNetworking.send(new CraftDollPayload(name, boneData, null, null, null, null));
        } catch (Exception ignored) {
        }
        if (minecraft != null && minecraft.getSoundManager() != null) {
            minecraft.getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), 1.0F, 1.5F));
        }
        if (minecraft != null) {
            minecraft.setScreen(null);
        }
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float delta) {
        this.renderBackground(guiGraphics, mouseX, mouseY, delta);

        int centerX = width / 2;
        int centerY = height / 2;
        int panelX = centerX - PANEL_W / 2;
        int panelY = centerY - PANEL_H / 2;

        guiGraphics.fill(panelX, panelY, panelX + PANEL_W, panelY + PANEL_H, 0xCC000000);
        guiGraphics.renderOutline(panelX, panelY, PANEL_W, PANEL_H, 0xFFAAAAAA);

        super.render(guiGraphics, mouseX, mouseY, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        super.onClose();
    }
}