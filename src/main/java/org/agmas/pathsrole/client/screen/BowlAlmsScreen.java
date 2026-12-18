package org.agmas.pathsrole.client.screen;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.agmas.pathsrole.network.BowlAlmsDonatePayload;

import java.util.UUID;

/** 其他玩家右键紫苑的碗时打开的施舍界面。 */
@Environment(EnvType.CLIENT)
public class BowlAlmsScreen extends Screen {

    private final UUID shionUuid;
    private final String shionName;
    private final BlockPos bowlPos;

    private static final int GUI_WIDTH = 256;
    private static final int GUI_HEIGHT = 140;

    private EditBox amountField;
    private boolean submitted = false;

    public BowlAlmsScreen(UUID shionUuid, String shionName, BlockPos bowlPos) {
        super(Component.translatable("screen.pathsrole.bowl_alms.title"));
        this.shionUuid = shionUuid;
        this.shionName = shionName;
        this.bowlPos = bowlPos;
    }

    @Override
    protected void init() {
        super.init();
        int startX = (this.width - GUI_WIDTH) / 2;
        int startY = (this.height - GUI_HEIGHT) / 2;

        this.amountField = new EditBox(
                this.font,
                startX + 53, startY + 55,
                150, 18,
                Component.empty()
        );
        this.amountField.setValue("30");
        this.amountField.setMaxLength(2);
        this.amountField.setFilter(s -> {
            if (s.isEmpty()) return true;
            try {
                int val = Integer.parseInt(s);
                return val >= 1 && val <= 50;
            } catch (NumberFormatException e) {
                return false;
            }
        });
        this.addRenderableWidget(this.amountField);
        this.setInitialFocus(this.amountField);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(guiGraphics, mouseX, mouseY, partialTick);

        int startX = (this.width - GUI_WIDTH) / 2;
        int startY = (this.height - GUI_HEIGHT) / 2;

        guiGraphics.fill(startX, startY, startX + GUI_WIDTH, startY + GUI_HEIGHT, 0xCC333333);
        guiGraphics.renderOutline(startX, startY, GUI_WIDTH, GUI_HEIGHT, 0xFF888888);

        if (this.font != null) {
            String line1 = Component.translatable("screen.pathsrole.bowl_alms.prompt", this.shionName).getString();
            int line1Width = this.font.width(line1);
            guiGraphics.drawString(this.font, line1,
                    startX + (GUI_WIDTH - line1Width) / 2,
                    startY + 18, 0xFFFFAA00, false);

            String line2 = Component.translatable("screen.pathsrole.bowl_alms.amount").getString();
            int line2Width = this.font.width(line2);
            guiGraphics.drawString(this.font, line2,
                    startX + (GUI_WIDTH - line2Width) / 2,
                    startY + 40, 0xFFAAAAAA, false);

            int btnDonateX = startX + 38;
            int btnDonateY = startY + 90;
            int btnWidth = 80;
            int btnHeight = 20;

            boolean hoverDonate = mouseX >= btnDonateX && mouseX < btnDonateX + btnWidth
                    && mouseY >= btnDonateY && mouseY < btnDonateY + btnHeight;
            int donateColor = hoverDonate ? 0xFF66CC66 : 0xFF44AA44;
            guiGraphics.fill(btnDonateX, btnDonateY, btnDonateX + btnWidth, btnDonateY + btnHeight, donateColor);
            guiGraphics.renderOutline(btnDonateX, btnDonateY, btnWidth, btnHeight, 0xFF228822);

            String donateText = Component.translatable("screen.pathsrole.bowl_alms.donate").getString();
            int donateTextWidth = this.font.width(donateText);
            guiGraphics.drawString(this.font, donateText,
                    btnDonateX + (btnWidth - donateTextWidth) / 2,
                    btnDonateY + (btnHeight - 8) / 2, 0xFFFFFFFF, false);

            int btnCancelX = startX + 138;
            int btnCancelY = startY + 90;

            boolean hoverCancel = mouseX >= btnCancelX && mouseX < btnCancelX + btnWidth
                    && mouseY >= btnCancelY && mouseY < btnCancelY + btnHeight;
            int cancelColor = hoverCancel ? 0xFFCC6666 : 0xFFAA4444;
            guiGraphics.fill(btnCancelX, btnCancelY, btnCancelX + btnWidth, btnCancelY + btnHeight, cancelColor);
            guiGraphics.renderOutline(btnCancelX, btnCancelY, btnWidth, btnHeight, 0xFF882222);

            String cancelText = Component.translatable("screen.pathsrole.bowl_alms.cancel").getString();
            int cancelTextWidth = this.font.width(cancelText);
            guiGraphics.drawString(this.font, cancelText,
                    btnCancelX + (btnWidth - cancelTextWidth) / 2,
                    btnCancelY + (btnHeight - 8) / 2, 0xFFFFFFFF, false);
        }

        super.render(guiGraphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int startX = (this.width - GUI_WIDTH) / 2;
        int startY = (this.height - GUI_HEIGHT) / 2;

        int btnWidth = 80;
        int btnHeight = 20;

        int btnDonateX = startX + 38;
        int btnDonateY = startY + 90;
        if (mouseX >= btnDonateX && mouseX < btnDonateX + btnWidth
                && mouseY >= btnDonateY && mouseY < btnDonateY + btnHeight) {
            this.submitDonation();
            return true;
        }

        int btnCancelX = startX + 138;
        int btnCancelY = startY + 90;
        if (mouseX >= btnCancelX && mouseX < btnCancelX + btnWidth
                && mouseY >= btnCancelY && mouseY < btnCancelY + btnHeight) {
            this.onClose();
            return true;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void submitDonation() {
        if (submitted) return;
        String text = this.amountField != null ? this.amountField.getValue() : "";
        int amount;
        try {
            amount = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return;
        }

        if (amount < 20 || amount > 50) {
            return;
        }

        submitted = true;
        ClientPlayNetworking.send(new BowlAlmsDonatePayload(this.bowlPos, amount));
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 257 || keyCode == 335) {
            this.submitDonation();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
