package dev.hoennascension.ui;

import dev.hoennascension.config.HoennConfig;
import dev.hoennascension.core.PaymentLedger;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Historial local consultable de pagos. */
public final class PaymentLedgerScreen extends Screen {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final int ROW_HEIGHT = 28;
    private final Screen parent;
    private TextFieldWidget noteField;
    private String selectedId;
    private int scroll;
    private int panelX, panelWidth, listTop, listBottom;

    public PaymentLedgerScreen(Screen parent) {
        super(Text.translatable("hoennascension.payments.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(640, width - 24);
        panelX = (width - panelWidth) / 2;
        listTop = 52;
        listBottom = Math.max(listTop + ROW_HEIGHT, height - 108);
        noteField = new TextFieldWidget(textRenderer, panelX + 8, height - 63,
                Math.max(100, panelWidth - 180), 18, Text.translatable("hoennascension.payments.note"));
        noteField.setMaxLength(240);
        noteField.setPlaceholder(Text.translatable("hoennascension.payments.note.hint"));
        addDrawableChild(noteField);
        List<PaymentLedger.Entry> entries = PaymentLedger.entries();
        if (!entries.isEmpty()) {
            selectedId = entries.get(0).id;
            noteField.setText(entries.get(0).note == null ? "" : entries.get(0).note);
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        Theme theme = Theme.byId(HoennConfig.get().theme);
        List<PaymentLedger.Entry> entries = PaymentLedger.entries();
        int rows = Math.max(1, (listBottom - listTop) / ROW_HEIGHT);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, entries.size() - rows)));

        context.fill(panelX, 20, panelX + panelWidth, height - 20, Gfx.alpha(theme.bgBottom, 0.96f));
        context.fillGradient(panelX, 20, panelX + panelWidth, 22,
                Gfx.alpha(theme.edgeA, 0.9f), Gfx.alpha(theme.edgeC, 0.9f));
        context.drawText(textRenderer, title, panelX + 10, 30, theme.text, !theme.light);
        drawButton(context, panelX + panelWidth - 174, 28, 72, 18,
                Text.translatable("hoennascension.payments.export").getString(), mouseX, mouseY, theme);
        drawButton(context, panelX + panelWidth - 94, 28, 84, 18,
                Text.translatable("hoennascension.payments.back").getString(), mouseX, mouseY, theme);

        if (entries.isEmpty()) {
            context.drawText(textRenderer, Text.translatable("hoennascension.payments.empty"),
                    panelX + 10, listTop + 8, theme.muted, false);
        } else {
            context.enableScissor(panelX + 4, listTop, panelX + panelWidth - 4, listBottom);
            for (int i = scroll; i < entries.size() && i < scroll + rows + 1; i++) {
                PaymentLedger.Entry entry = entries.get(i);
                int y = listTop + (i - scroll) * ROW_HEIGHT;
                boolean selected = entry.id.equals(selectedId);
                if (selected) context.fill(panelX + 4, y, panelX + panelWidth - 4, y + ROW_HEIGHT - 1,
                        Gfx.alpha(theme.edgeB, 0.45f));
                String date = DATE.format(Instant.ofEpochMilli(entry.time).atZone(ZoneId.systemDefault()));
                String first = date + "  " + Text.translatable("hoennascension.payments." + entry.direction).getString()
                        + " " + entry.peer + "  " + String.format("%,d", entry.amount);
                String second = Text.translatable("hoennascension.payments.status." + entry.status).getString();
                if (entry.note != null && !entry.note.isBlank()) second += "  ·  " + entry.note;
                context.drawText(textRenderer, textRenderer.trimToWidth(first, panelWidth - 20),
                        panelX + 10, y + 3, theme.text, !theme.light);
                context.drawText(textRenderer, textRenderer.trimToWidth(second, panelWidth - 20),
                        panelX + 10, y + 15, theme.muted, false);
            }
            context.disableScissor();
        }

        context.drawText(textRenderer, Text.translatable("hoennascension.payments.note"),
                panelX + 8, height - 79, theme.muted, false);
        drawButton(context, panelX + panelWidth - 94, height - 63, 84, 18,
                Text.translatable("hoennascension.payments.save").getString(), mouseX, mouseY, theme);
        super.render(context, mouseX, mouseY, delta);
    }

    private void drawButton(DrawContext context, int x, int y, int w, int h,
                            String label, int mouseX, int mouseY, Theme theme) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        context.fill(x, y, x + w, y + h, Gfx.alpha(hover ? theme.edgeC : theme.edgeB, 0.8f));
        context.drawText(textRenderer, textRenderer.trimToWidth(label, w - 8),
                x + (w - textRenderer.getWidth(textRenderer.trimToWidth(label, w - 8))) / 2,
                y + (h - 8) / 2, theme.text, !theme.light);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (inside(mouseX, mouseY, panelX + panelWidth - 174, 28, 72, 18)) {
                export();
                return true;
            }
            if (inside(mouseX, mouseY, panelX + panelWidth - 94, 28, 84, 18)) {
                if (!saveNote()) return true;
                client.setScreen(parent);
                return true;
            }
            if (inside(mouseX, mouseY, panelX + panelWidth - 94, height - 63, 84, 18)) {
                saveNote();
                return true;
            }
            if (inside(mouseX, mouseY, panelX + 4, listTop, panelWidth - 8, listBottom - listTop)) {
                int index = scroll + (int) ((mouseY - listTop) / ROW_HEIGHT);
                List<PaymentLedger.Entry> entries = PaymentLedger.entries();
                if (index >= 0 && index < entries.size()) {
                    if (!saveNote()) return true;
                    PaymentLedger.Entry entry = entries.get(index);
                    selectedId = entry.id;
                    noteField.setText(entry.note == null ? "" : entry.note);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean saveNote() {
        if (selectedId == null) return true;
        try {
            PaymentLedger.updateNote(selectedId, noteField.getText());
            return true;
        } catch (IOException e) {
            if (client.player != null) client.player.sendMessage(Text.translatable("hoennascension.payments.save.failed"), false);
            return false;
        }
    }

    private void export() {
        try {
            PaymentLedger.exportCsv();
            if (client.player != null) client.player.sendMessage(Text.translatable("hoennascension.payments.exported"), false);
        } catch (IOException e) {
            if (client.player != null) client.player.sendMessage(Text.translatable("hoennascension.payments.export.failed"), false);
        }
    }

    private static boolean inside(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (vertical != 0 && inside(mouseX, mouseY, panelX, listTop, panelWidth, listBottom - listTop)) {
            scroll = Math.max(0, Math.min(PaymentLedger.entries().size() - 1,
                    scroll - (int) Math.signum(vertical) * 3));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            saveNote();
            client.setScreen(parent);
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && noteField.isFocused()) {
            saveNote();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        saveNote();
        client.setScreen(parent);
    }
}
