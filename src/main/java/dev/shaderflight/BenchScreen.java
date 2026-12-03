package dev.shaderflight;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

abstract class BenchScreen extends Screen {
    static final int WHITE = 0xFFFFFFFF;
    static final int MUTED = 0xFFBCC9D5;
    private static final int ORANGE = 0xFFFFBD82;
    private static final int ROW = 22;
    int bodyWidth;
    int left;
    String error;

    BenchScreen(String title) {
        super(Component.literal(title));
    }

    @Override
    protected void init() {
        bodyWidth = Math.min(width - 20, 420);
        left = (width - bodyWidth) / 2;
        layout();
    }

    abstract void layout();

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tick) {
        super.extractRenderState(graphics, mouseX, mouseY, tick);
        centered(graphics, title.getString(), 8, WHITE);
        if (error != null) {
            centered(graphics, error, height - 39, ORANGE);
        }
    }

    final void centered(GuiGraphicsExtractor graphics, String text, int y, int color) {
        graphics.centeredText(font, fit(text, Math.max(width - 16, 1)), width / 2, y, color);
    }

    final String fit(String text, int pixels) {
        return font.width(text) <= pixels ? text : font.plainSubstrByWidth(text, Math.max(0, pixels - font.width("…"))) + "…";
    }

    final Button button(String label, int x, int y, int buttonWidth, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label), button -> action.run())
            .bounds(x, y, buttonWidth, 20).build());
    }

    static final class Editor extends BenchScreen {
        Editor() { super(Lang.t("title.route")); }

        @Override
        void layout() {
            if (FlightBench.recording()) {
                button(Lang.t("route.resume"), left, 42, bodyWidth, () -> changeRoute(() -> FlightBench.record(minecraft)));
                button(Lang.t("route.undo"), left, 65, bodyWidth, () -> {
                    changeRoute(FlightBench::undo);
                }).active = FlightBench.pointCount() > 0;
                button(Lang.t("route.save_points"), left, 88, bodyWidth,
                    () -> minecraft.gui.setScreen(new RouteLibrary.NameRoute(this)))
                    .active = FlightBench.pointCount() >= 2;
                button(Lang.t("route.cancel"), left, 111, bodyWidth, () -> changeRoute(FlightBench::discard));
            } else {
                button(Lang.t("route.record"), left, 42, bodyWidth, () -> changeRoute(() -> FlightBench.record(minecraft)));
                button(Lang.t("setup.title"), left, 65, bodyWidth,
                    () -> minecraft.gui.setScreen(new Packs())).active = FlightBench.saved() != null;
                button(Lang.t("route.saved"), left, 88, bodyWidth,
                    () -> minecraft.gui.setScreen(new RouteLibrary()));
                button(Lang.t("history.title"), left, 111, bodyWidth,
                    () -> minecraft.gui.setScreen(new ReportHistory()));
            }
            button(Lang.t("action.resume"), left, height - 25, bodyWidth, this::onClose);
        }

        @FunctionalInterface
        private interface RouteChange {
            void apply() throws IOException;
        }

        private void changeRoute(RouteChange change) {
            try {
                change.apply();
                error = null;
                if (minecraft.gui.screen() == this) {
                    rebuildWidgets();
                }
            } catch (IOException | RuntimeException e) {
                FlightBench.LOG.error("Could not update route draft", e);
                error = Lang.t("route.change_failed");
            }
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float tick) {
            super.extractRenderState(graphics, x, y, tick);
            String status = FlightBench.recording()
                ? Lang.t("route.recorded", FlightBench.pointCount(), FlightBench.addKeyName())
                : FlightBench.saved() == null ? Lang.t("route.need_points")
                : Lang.t("route.summary", FlightBench.routeName(), FlightBench.saved().points().size());
            centered(graphics, status, 26, MUTED);
        }
    }

    static final class Packs extends BenchScreen {
        private final Set<ShaderPacks.Choice> selected = new LinkedHashSet<>();
        private final List<ShaderPacks.Choice> packs;
        private final CameraPath path;
        private FlightSpeed speed = FlightSpeed.MODERATE;
        private int page;
        private boolean points;
        private boolean chart;
        private ReportChart.Theme theme = ReportChart.Theme.BLUE;

        Packs() {
            super(Lang.t("title.setup"));
            path = new CameraPath(FlightBench.saved());
            List<ShaderPacks.Choice> available = new ArrayList<>();
            available.add(ShaderPacks.OFF);
            try {
                available.addAll(ShaderPacks.installed());
            } catch (IOException | RuntimeException e) {
                FlightBench.LOG.error("Could not list shader packs", e);
                error = Lang.t("setup.packs_failed");
            }
            packs = List.copyOf(available);
            if (packs.size() == 1) {
                selected.add(ShaderPacks.OFF);
            }
        }

        private int rows() { return Math.max(1, (height - 144) / ROW); }

        @Override
        void layout() {
            int rows = rows();
            int last = Math.max(0, (packs.size() - 1) / rows);
            page = Math.min(page, last);
            for (int i = page * rows; i < Math.min(packs.size(), (page + 1) * rows); i++) {
                var pack = packs.get(i);
                Checkbox box = addRenderableWidget(Checkbox.builder(Component.literal(fit(pack.label(), bodyWidth - 25)), font)
                    .pos(left, 35 + (i - page * rows) * ROW)
                    .selected(selected.contains(pack))
                    .onValueChange((widget, checked) -> {
                        if (checked) {
                            selected.add(pack);
                        } else {
                            selected.remove(pack);
                        }
                        startButton.active = !selected.isEmpty();
                    }).build());
                box.setTooltip(Tooltip.create(Component.literal(pack.label())));
            }
            int nav = height - 114;
            button("‹", left, nav, 30, () -> { page--; rebuildWidgets(); }).active = page > 0;
            button("›", left + bodyWidth - 30, nav, 30, () -> { page++; rebuildWidgets(); }).active = page < last;

            int half = (bodyWidth - 4) / 2;
            Button time = button(speed.label(), left, height - 89, half, () -> {
                speed = speed.next();
                rebuildWidgets();
            });
            time.setTooltip(Tooltip.create(Component.literal(Lang.t("setup.speed_hint"))));

            Checkbox perPoint = addRenderableWidget(Checkbox.builder(Component.literal(Lang.t("setup.points")), font)
                .pos(left + half + 4, height - 88).selected(points)
                .onValueChange((box, checked) -> points = checked).build());
            perPoint.active = FlightBench.saved() != null && FlightBench.saved().points().size() >= 4;
            perPoint.setTooltip(Tooltip.create(Component.literal(perPoint.active
                ? Lang.t("setup.points_hint") : Lang.t("setup.points_disabled"))));

            addRenderableWidget(Checkbox.builder(Component.literal(Lang.t("chart.generate")), font)
                .pos(left, height - 62).selected(chart)
                .onValueChange((box, checked) -> {
                    chart = checked;
                    rebuildWidgets();
                }).build());
            if (chart) {
                button(theme.label(), left + half + 4, height - 63, bodyWidth - half - 4, () -> {
                    theme = theme.next();
                    rebuildWidgets();
                });
            }
            button(Lang.t("action.back"), left, height - 25, half, this::onClose);
            startButton = button(Lang.t("setup.start"), left + half + 4, height - 25, bodyWidth - half - 4, this::start);
            startButton.active = !selected.isEmpty();
        }

        private Button startButton;

        private void start() {
            error = FlightBench.start(minecraft, List.copyOf(selected), speed, points, chart ? theme : null);
        }

        @Override
        public void onClose() { minecraft.gui.setScreen(new Editor()); }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float tick) {
            super.extractRenderState(graphics, x, y, tick);
            centered(graphics, Lang.t("setup.summary", selected.size(),
                String.format(Locale.ROOT, "%.1f", speed.seconds(path))), 22, MUTED);
            centered(graphics, (page + 1) + " / " + Math.max(1, (packs.size() + rows() - 1) / rows()), height - 108, MUTED);
        }
    }

    static final class Results extends BenchScreen {
        private final Path file;
        private final List<ReportArchive.Run> runs;
        private final String summary;
        private final List<Line> lines = new ArrayList<>();
        private int page;

        record Line(String label, int color) {}

        Results() {
            this(FlightBench.lastReportPath(), FlightBench.lastReport() == null ? List.of()
                : List.of(new ReportArchive.Run("", FlightBench.routeName(), FlightBench.lastReport())),
                FlightBench.lastReport() == null ? "" : FlightBench.lastReport().status());
        }

        Results(ReportArchive.Entry entry) {
            this(entry.file(), entry.runs(), entry.title());
        }

        private Results(Path file, List<ReportArchive.Run> runs, String summary) {
            super(Lang.t("title.results"));
            this.file = file;
            this.runs = runs;
            this.summary = summary;
            for (var run : runs) {
                if (runs.size() > 1) lines.add(new Line(run.label(), WHITE));
                addResults(run.report());
            }
            if (lines.isEmpty()) lines.add(new Line(Lang.t("report.empty"), MUTED));
        }

        private void addResults(BenchRun.Report report) {
            for (BenchRun.Result result : report.shaders()) {
                lines.add(new Line(ShaderPacks.localizedLabel(result.shader()), WHITE));
                if (result.error() != null || result.flight() == null) {
                    lines.add(new Line("  " + (result.error() == null ? Lang.t("report.no_sample") : result.error()), ORANGE));
                    continue;
                }
                lines.add(new Line("  " + Lang.t("report.flight") + "   " + stats(result.flight()), MUTED));
                if (result.framesOutsideLoadedChunks() > 0) {
                    lines.add(new Line("  " + Lang.t("report.unloaded", result.framesOutsideLoadedChunks()), ORANGE));
                }
                for (int i = 0; i < result.points().size(); i++) {
                    lines.add(new Line("  " + Lang.t("report.point", i + 1) + "   " + stats(result.points().get(i)), MUTED));
                }
            }
        }

        private static String stats(BenchRun.Stats stats) {
            return String.format(Locale.ROOT, "%.1f FPS   ·   1%% low %.1f", stats.averageFps(), stats.onePercentLow());
        }

        private int rows() { return Math.max(1, (height - 77) / 12); }

        @Override
        void layout() {
            int last = Math.max(0, (lines.size() - 1) / rows());
            page = Math.min(page, last);
            button("‹", left, height - 25, 30, () -> { page--; rebuildWidgets(); }).active = page > 0;
            button("›", left + bodyWidth - 30, height - 25, 30, () -> { page++; rebuildWidgets(); }).active = page < last;
            int centerWidth = bodyWidth - 68;
            int part = (centerWidth - 8) / 3;
            button(Lang.t("history.back"), left + 34, height - 25, part, this::onClose);
            Button open = button(Lang.t("report.open"), left + 38 + part, height - 25, part, () -> openFile(file, true));
            open.active = file != null;
            open.setTooltip(Tooltip.create(Component.literal(Lang.t("report.open_hint"))));
            button(Lang.t("chart.button"), left + 42 + 2 * part, height - 25, centerWidth - 8 - 2 * part, this::chart)
                .active = file != null;
        }

        private void chart() {
            Path chart = ReportChart.path(file);
            if (Files.isRegularFile(chart)) {
                openFile(chart, false);
            } else {
                var entry = new ReportArchive.Entry(file, java.time.Instant.now(), runs, Set.of());
                minecraft.gui.setScreen(new ReportHistory.ChartOptions(this, List.of(entry)));
            }
        }

        private void openFile(Path path, boolean folder) {
            if (path == null) {
                return;
            }
            error = null;
            Util.ioPool().execute(() -> {
                try {
                    if (!Files.isRegularFile(path)) {
                        throw new IOException("Report is missing: " + path);
                    }
                    if (folder) BenchFiles.openReportFolder(path);
                    else BenchFiles.openPath(ReportChart.refresh(file));
                } catch (IOException | RuntimeException e) {
                    FlightBench.LOG.error("Could not open report folder", e);
                    minecraft.execute(() -> {
                        minecraft.keyboardHandler.setClipboard(path.toAbsolutePath().toString());
                        error = Lang.t("action.open_failed");
                    });
                }
            });
        }

        @Override
        public void onClose() { minecraft.gui.setScreen(new ReportHistory()); }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float tick) {
            super.extractRenderState(graphics, x, y, tick);
            centered(graphics, summary, 22, WHITE);
            for (int i = page * rows(); i < Math.min(lines.size(), (page + 1) * rows()); i++) {
                Line line = lines.get(i);
                graphics.text(font, fit(line.label, bodyWidth), left, 36 + (i - page * rows()) * 12, line.color);
            }
            if (file != null && error == null) {
                centered(graphics, "results/" + file.getFileName(), height - 37, MUTED);
            } else if (error == null && runs.stream().anyMatch(run -> !run.report().shaders().isEmpty())) {
                centered(graphics, Lang.t("report.save_failed"), height - 37, ORANGE);
            }
        }
    }
}
