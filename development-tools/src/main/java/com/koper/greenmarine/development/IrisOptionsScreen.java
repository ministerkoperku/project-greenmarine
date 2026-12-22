package com.koper.greenmarine.development;

import com.koper.greenmarine.development.iris.IrisOptions;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.*;
import net.minecraft.network.chat.Component;
import java.util.*;

/** The screens an Iris pack declares, or a plain list when it declares none. */
public final class IrisOptionsScreen extends Screen {
    private static final int ROW = 24;
    private final Screen parent;
    private final Deque<String> path = new ArrayDeque<>(List.of(""));
    private IrisPackSettings.Project project;
    private Map<String, String> chosen;
    private int scroll, rows, visible;
    private boolean busy;

    public IrisOptionsScreen(Screen parent, IrisPackSettings.Project project) {
        super(Component.literal("Pack settings")); this.parent = parent; this.project = project; chosen = new LinkedHashMap<>(project.applied());
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        if (path.size() > 1) { path.pop(); scroll = 0; rebuildWidgets(); } else minecraft.gui.setScreen(parent);
    }
    private IrisOptions options() { return project.options(); }

    private IrisOptions.Page page() {
        var page = options().pages().get(path.peek());
        if (page != null) return page;
        var all = new ArrayList<String>();
        if (!options().profiles().isEmpty()) all.add("<profile>");
        all.add("*"); return new IrisOptions.Page("", 2, all);
    }
    private List<String> entries() {
        var result = new ArrayList<String>();
        for (String entry : page().entries()) {
            if (!entry.equals("*")) { result.add(entry); continue; }
            var placed = new HashSet<String>(); options().pages().values().forEach(p -> placed.addAll(p.entries()));
            options().options().keySet().stream().filter(name -> !placed.contains(name)).forEach(result::add);
        }
        return result;
    }

    @Override protected void init() {
        busy = IrisPackSettings.busy();
        var entries = entries(); int columns = width < 380 ? 1 : page().columns(), top = 52, bottom = height - 40;
        int area = Math.min(width - 28, 760), x = (width - area) / 2, cell = (area - 4 * (columns - 1)) / columns;
        rows = (entries.size() + columns - 1) / columns; visible = Math.max(1, (bottom - top) / ROW);
        scroll = Math.clamp(scroll, 0, Math.max(0, rows - visible));
        for (int i = scroll * columns; i < Math.min(entries.size(), (scroll + visible) * columns); i++)
            add(entries.get(i), x + i % columns * (cell + 4), top + (i / columns - scroll) * ROW, cell);
        int third = (area - 8) / 3, y = height - 30;
        addRenderableWidget(StudioUi.button(x, y, third, 22, "Back", "Return without losing choices on other screens.", this::onClose));
        var defaults = addRenderableWidget(StudioUi.button(x + third + 4, y, third, 22, "Pack defaults", "Put every option back to the value the pack ships with.", () -> { chosen.clear(); rebuildWidgets(); }));
        defaults.active = !busy && !chosen.isEmpty();
        boolean changed = !chosen.equals(project.applied());
        var apply = addRenderableWidget(StudioUi.button(x + 2 * (third + 4), y, third, 22, busy ? "Rebuilding..." : "Apply", "Rebuild the pack with these choices. The game keeps running meanwhile.", () -> {
            IrisPackSettings.apply(project, new LinkedHashMap<>(chosen)); rebuildWidgets();
        }));
        apply.active = !busy && changed;
    }
    private void add(String entry, int x, int y, int w) {
        if (entry.equals("<empty>")) return;
        if (entry.equals("<profile>")) {
            var names = List.copyOf(options().profiles()); if (names.isEmpty()) return;
            String current = options().matching(chosen);
            addRenderableWidget(new Choice(x, y, w, "Preset: " + (current == null ? "Custom" : options().profileTitle(current)), "Left click: next preset. Right click: previous.", step -> {
                int at = current == null ? (step > 0 ? -1 : 0) : names.indexOf(current);
                chosen = options().choose(merged("profile=" + names.get(Math.floorMod(at + step, names.size()))));
            }));
            return;
        }
        if (entry.startsWith("[") && entry.endsWith("]")) {
            String name = entry.substring(1, entry.length() - 1);
            var button = addRenderableWidget(StudioUi.button(x, y, w, ROW - 4, options().pageTitle(name) + "§r  >", options().pageHelp(name), () -> { path.push(name); scroll = 0; rebuildWidgets(); }));
            button.active = options().pages().containsKey(name); return;
        }
        var option = options().options().get(entry);
        if (option == null) return;
        String value = options().value(chosen, entry), help = options().help(entry);
        int at = Math.max(0, option.values().indexOf(value));
        if (options().slider(entry) && option.values().size() > 2) { addRenderableWidget(new Slider(x, y, w, option, at, help)); return; }
        boolean edited = !value.equals(project.options().value(project.applied(), entry));
        addRenderableWidget(new Choice(x, y, w, (edited ? "§e*§r " : "") + options().title(entry) + "§r: " + options().valueTitle(entry, value), help,
            step -> set(option, Math.floorMod(at + step, option.values().size()))));
    }
    private List<String> merged(String added) {
        var list = new ArrayList<String>(); chosen.forEach((key, value) -> list.add(key + "=" + value)); list.add(added); return list;
    }
    private void set(IrisOptions.Option option, int index) { chosen = options().choose(merged(option.name() + "=" + option.values().get(index))); }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        int next = Math.clamp(scroll - (int)Math.signum(dy), 0, Math.max(0, rows - visible));
        if (next == scroll) return super.mouseScrolled(mouseX, mouseY, dx, dy);
        scroll = next; rebuildWidgets(); return true;
    }
    @Override public void tick() {
        if (busy == IrisPackSettings.busy()) return;
        // The swap may have produced a new pack id; the folder stays the same.
        try { var next = IrisPackSettings.find(com.koper.greenmarine.client.ShaderRuntime.settings().pack()); if (next != null && next.folder().equals(project.folder())) project = next; }
        catch (java.io.IOException keepShown) { }
        rebuildWidgets();
    }
    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        String where = path.peek().isEmpty() ? project.folder().getFileName().toString() : options().pageTitle(path.peek());
        StudioUi.background(graphics, width, height, title.getString(), where + (rows > visible ? "   scroll " + (scroll + 1) + "-" + Math.min(rows, scroll + visible) + " / " + rows : ""));
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        graphics.text(font, font.plainSubstrByWidth(IrisPackSettings.status(), width - 200), 170, 10, 0xffffdd99, false);
    }

    private final class Choice extends StudioUi.FlatButton {
        private final java.util.function.IntConsumer change;
        Choice(int x, int y, int w, String text, String help, java.util.function.IntConsumer change) {
            super(x, y, w, ROW - 4, text, () -> {}); this.change = change; active = !busy;
            if (!help.isBlank()) setTooltip(Tooltip.create(Component.literal(text + "\n§7" + help)));
        }
        @Override protected boolean isValidClickButton(MouseButtonInfo info) { return super.isValidClickButton(info) || info.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT; }
        @Override public void onPress(InputWithModifiers input) {
            boolean back = input instanceof MouseButtonEvent event && event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT || input.hasShiftDown();
            change.accept(back ? -1 : 1); rebuildWidgets();
        }
    }
    private final class Slider extends AbstractSliderButton {
        private final IrisOptions.Option option;
        Slider(int x, int y, int w, IrisOptions.Option option, int at, String help) {
            super(x, y, w, ROW - 4, Component.empty(), at / (double)(option.values().size() - 1)); this.option = option; active = !busy; updateMessage();
            if (!help.isBlank()) setTooltip(Tooltip.create(Component.literal(options().title(option.name()) + "\n§7" + help)));
        }
        private int index() { return (int)Math.round(value * (option.values().size() - 1)); }
        @Override protected void updateMessage() { setMessage(Component.literal(options().title(option.name()) + "§r: " + options().valueTitle(option.name(), option.values().get(index())))); }
        @Override protected void applyValue() { set(option, index()); }
        @Override public void onRelease(MouseButtonEvent event) { super.onRelease(event); rebuildWidgets(); }
    }
}
