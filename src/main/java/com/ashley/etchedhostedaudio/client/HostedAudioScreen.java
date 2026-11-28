package com.ashley.etchedhostedaudio.client;

import com.ashley.etchedhostedaudio.audio.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.network.chat.Component;
import java.util.Locale;

/** Settings persist on a worker and take effect next restart; no playback engine replacement. */
public final class HostedAudioScreen extends Screen {
    private final Screen parent;
    private EditBox prefixes, budget;
    private Button save, clear;
    private String prefixText = "", budgetText = "512";
    private Component message = text("loading"), usage = text("loading");
    private boolean loaded, busy;
    private int left, top, panelWidth;
    public HostedAudioScreen(Screen parent) { super(text("title")); this.parent = parent; }
    private static Component text(String key, Object... args) { return Component.translatable("etchedhostedaudio.config." + key, args); }
    @Override protected void init() {
        if (prefixes != null) { prefixText = prefixes.getValue(); budgetText = budget.getValue(); }
        panelWidth = Math.min(360, width - 24); left = (width - panelWidth) / 2; top = Math.max(36, (height - 220) / 2);
        prefixes = addRenderableWidget(new EditBox(font, left, top + 28, panelWidth, 20, text("prefixes")));
        prefixes.setMaxLength(8192); prefixes.setValue(prefixText);
        budget = addRenderableWidget(new EditBox(font, left, top + 78, 100, 20, text("budget")));
        budget.setMaxLength(5); budget.setValue(budgetText);
        clear = addRenderableWidget(Button.builder(text("clear"), button -> minecraft.setScreen(new ConfirmScreen(confirmed -> {
            minecraft.setScreen(this);
            if (confirmed) clearCache();
        }, text("clear"), text("confirm")))).bounds(left, top + 135, panelWidth, 20).build());
        save = addRenderableWidget(Button.builder(text("save"), button -> saveSettings()).bounds(left, top + 182, panelWidth / 2 - 3, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose()).bounds(left + panelWidth / 2 + 3, top + 182, panelWidth / 2 - 3, 20).build());
        buttons();
        if (!loaded) HostedAudio.settings().whenComplete((settings, error) -> minecraft.execute(() -> {
            loaded = true;
            if (error == null) {
                prefixText = settings.allowedPrefixes(); budgetText = Long.toString(settings.cacheMiB());
                prefixes.setValue(prefixText); budget.setValue(budgetText); message = text("restart");
            } else { message = text("loadFailed"); }
            buttons();
        }));
        refresh();
    }
    private void buttons() {
        prefixes.active = budget.active = loaded && !busy;
        save.active = loaded && !busy;
        clear.active = !busy && HostedAudio.state().equals("enabled");
    }
    private void refresh() {
        HostedAudio.status().whenComplete((status, error) -> minecraft.execute(() -> {
            usage = error == null ? text("usage", status.completedFiles(), String.format(Locale.ROOT, "%.1f", status.completedBytes() / 1048576.0), status.pendingDownloads()) : text("ioFailed");
        }));
    }
    private void saveSettings() {
        HostedSettings settings;
        try { settings = new HostedSettings(prefixes.getValue(), Long.parseLong(budget.getValue())); }
        catch (IllegalArgumentException e) { message = text("invalid"); return; }
        busy = true; message = text("saving"); buttons();
        HostedAudio.save(settings).whenComplete((result, error) -> minecraft.execute(() -> {
            busy = false; message = text(error == null ? "saved" : "ioFailed"); buttons();
        }));
    }
    private void clearCache() {
        busy = true; message = text("clearing"); buttons();
        HostedAudio.clearUnused().whenComplete((count, error) -> minecraft.execute(() -> {
            busy = false; message = error == null ? text("cleared", count) : text("ioFailed"); refresh(); buttons();
        }));
    }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, top - 24, 0xffffff);
        graphics.drawString(font, text("prefixes"), left, top + 14, 0xffffff);
        graphics.drawString(font, text("budget"), left, top + 64, 0xffffff);
        graphics.drawString(font, text("state." + HostedAudio.state()), left + 112, top + 84, 0xaad9ca);
        graphics.drawWordWrap(font, usage, left, top + 111, panelWidth, 0xcccccc);
        graphics.drawWordWrap(font, message, left, top + 160, panelWidth, 0xcccccc);
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
}
