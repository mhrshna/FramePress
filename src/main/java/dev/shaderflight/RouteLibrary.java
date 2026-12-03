package dev.shaderflight;

import java.io.IOException;
import java.nio.file.Files;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

final class RouteLibrary extends BenchScreen {
    private int page;
    private boolean folderOpened;
    private boolean allowLegacy = true;
    private boolean windowWasActive;

    RouteLibrary() {
        super(Lang.t("title.routes"));
    }

    @Override
    void layout() {
        var names = FlightBench.routeNames();
        int rows = Math.max(1, (height - 84) / 22);
        int last = Math.max(0, (names.size() - 1) / rows);
        page = Math.min(page, last);
        for (int i = page * rows; i < Math.min(names.size(), (page + 1) * rows); i++) {
            String name = names.get(i);
            String label = name.equals(FlightBench.routeName()) ? "✓ " + name : name;
            button(fit(label, bodyWidth - 12), left, 34 + (i - page * rows) * 22, bodyWidth, () -> choose(name));
        }
        button("‹", left, height - 25, 30, () -> { page--; rebuildWidgets(); }).active = page > 0;
        int inner = bodyWidth - 68;
        int half = (inner - 4) / 2;
        button(Lang.t("action.back"), left + 34, height - 25, half, this::onClose);
        button(Lang.t("route.open_folder"), left + 38 + half, height - 25, inner - 4 - half, this::openFolder);
        button("›", left + bodyWidth - 30, height - 25, 30, () -> { page++; rebuildWidgets(); }).active = page < last;
    }

    private void choose(String name) {
        try {
            if (folderOpened) FlightBench.reloadRoutes(minecraft, allowLegacy);
            FlightBench.selectRoute(name);
            minecraft.gui.setScreen(new BenchScreen.Editor());
        } catch (IOException e) {
            FlightBench.LOG.error("Could not select route", e);
            error = Lang.t("route.select_failed");
        }
    }

    private void openFolder() {
        var folder = BenchFiles.routesFolder(minecraft);
        error = null;
        folderOpened = true;
        allowLegacy &= !FlightBench.hasCurrentRouteFile();
        windowWasActive = minecraft.isWindowActive();
        Util.ioPool().execute(() -> {
            try {
                Files.createDirectories(folder);
                BenchFiles.openPath(folder);
            } catch (IOException | RuntimeException e) {
                FlightBench.LOG.error("Could not open saved routes folder", e);
                minecraft.execute(() -> {
                    minecraft.keyboardHandler.setClipboard(folder.toAbsolutePath().toString());
                    error = Lang.t("action.open_failed");
                });
            }
        });
    }

    @Override
    public void tick() {
        boolean active = minecraft.isWindowActive();
        if (folderOpened && active && !windowWasActive) {
            reload();
            rebuildWidgets();
        }
        windowWasActive = active;
    }

    private void reload() {
        try {
            FlightBench.reloadRoutes(minecraft, allowLegacy);
        } catch (IOException | RuntimeException e) {
            FlightBench.LOG.warn("Could not refresh saved routes", e);
            error = Lang.t("route.read_failed");
        }
    }

    @Override
    public void onClose() {
        if (folderOpened) reload();
        minecraft.gui.setScreen(new BenchScreen.Editor());
    }

    static final class NameRoute extends BenchScreen {
        private final Screen back;
        private EditBox name;
        private String value;

        NameRoute(Screen back) {
            super(Lang.t("route.save_points"));
            this.back = back;
            int suffix = FlightBench.routeNames().size() + 1;
            while (FlightBench.routeNames().contains(Lang.t("route.number", suffix))) {
                suffix++;
            }
            value = Lang.t("route.number", suffix);
        }

        @Override
        void layout() {
            name = addRenderableWidget(new EditBox(font, left, 45, bodyWidth, 20, Component.literal(Lang.t("route.name"))));
            name.setMaxLength(64);
            name.setValue(value);
            name.setResponder(text -> value = text);
            int half = (bodyWidth - 4) / 2;
            button(Lang.t("action.back"), left, height - 25, half, this::onClose);
            button(Lang.t("action.save"), left + half + 4, height - 25, bodyWidth - half - 4, this::save);
            setInitialFocus(name);
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float tick) {
            super.extractRenderState(graphics, x, y, tick);
            centered(graphics, Lang.t("route.name_summary", FlightBench.pointCount()), 29, MUTED);
        }

        private void save() {
            try {
                FlightBench.saveRoute(name.getValue());
                minecraft.gui.setScreen(new BenchScreen.Editor());
            } catch (IllegalArgumentException e) {
                error = e.getMessage();
            } catch (IOException e) {
                FlightBench.LOG.error("Could not save named route", e);
                error = Lang.t("route.save_failed");
            }
        }

        @Override
        public void onClose() { minecraft.gui.setScreen(back); }
    }
}
