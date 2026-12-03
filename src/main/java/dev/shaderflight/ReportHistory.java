package dev.shaderflight;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

final class ReportHistory extends BenchScreen {
    private List<ReportArchive.Entry> entries = List.of();
    private final Set<Path> selected = new LinkedHashSet<>();
    private boolean loaded;
    private boolean loading;
    private boolean merging;
    private int page;
    private Button merge;

    ReportHistory() {
        super(Lang.t("title.history"));
    }

    @Override
    void layout() {
        if (!loaded && !loading) {
            reload();
        }
        int rows = Math.max(1, (height - 91) / 22);
        int last = Math.max(0, (entries.size() - 1) / rows);
        page = Math.min(page, last);
        for (int i = page * rows; i < Math.min(entries.size(), (page + 1) * rows); i++) {
            var entry = entries.get(i);
            int y = 36 + (i - page * rows) * 22;
            if (merging) {
                addRenderableWidget(Checkbox.builder(Component.literal(fit(entry.title(), bodyWidth - 24)), font)
                    .pos(left, y).selected(selected.contains(entry.file()))
                    .onValueChange((box, checked) -> {
                        if (checked) selected.add(entry.file());
                        else selected.remove(entry.file());
                        merge.active = selected.size() >= 2;
                    }).build());
            } else {
                button(fit(entry.title(), bodyWidth - 12), left, y, bodyWidth,
                    () -> minecraft.gui.setScreen(new BenchScreen.Results(entry)));
            }
        }
        int y = height - 25;
        button("‹", left, y, 26, () -> { page--; rebuildWidgets(); }).active = page > 0;
        button("›", left + bodyWidth - 26, y, 26, () -> { page++; rebuildWidgets(); }).active = page < last;
        int split = (bodyWidth - 64) / 2;
        button(merging ? Lang.t("action.cancel") : Lang.t("action.back"), left + 30, y, split, this::onClose);
        merge = button(merging ? Lang.t("history.merge_selected") : Lang.t("history.merge"), left + 34 + split, y,
            bodyWidth - 64 - split, this::merge);
        merge.active = merging ? selected.size() >= 2 : entries.size() >= 2;
    }

    private void reload() {
        loading = true;
        Util.ioPool().execute(() -> {
            try {
                var result = ReportArchive.history(minecraft);
                minecraft.execute(() -> {
                    entries = result;
                    loaded = true;
                    loading = false;
                    if (minecraft.gui.screen() == this) rebuildWidgets();
                });
            } catch (IOException | RuntimeException e) {
                FlightBench.LOG.error("Could not load report history", e);
                minecraft.execute(() -> {
                    error = Lang.t("history.read_failed");
                    loaded = true;
                    loading = false;
                });
            }
        });
    }

    private void merge() {
        if (!merging) {
            merging = true;
            rebuildWidgets();
            return;
        }
        var chosen = new ArrayList<ReportArchive.Entry>();
        for (Path path : selected) {
            entries.stream().filter(entry -> entry.file().equals(path)).findFirst().ifPresent(chosen::add);
        }
        minecraft.gui.setScreen(new ChartOptions(this, chosen));
    }

    @Override
    public void onClose() {
        if (merging) {
            merging = false;
            selected.clear();
            rebuildWidgets();
        } else {
            minecraft.gui.setScreen(new Editor());
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float tick) {
        super.extractRenderState(graphics, x, y, tick);
        String status = loading ? Lang.t("history.loading")
            : entries.isEmpty() ? Lang.t("history.empty")
            : merging ? Lang.t("history.selected", selected.size()) : Lang.t("history.count", entries.size());
        centered(graphics, status, 23, MUTED);
    }

    static final class ChartOptions extends BenchScreen {
        private final Screen back;
        private final List<ReportArchive.Entry> entries;
        private boolean chart;
        private boolean busy;
        private ReportChart.Theme theme = ReportChart.Theme.BLUE;

        ChartOptions(Screen back, List<ReportArchive.Entry> entries) {
            super(entries.size() > 1 ? Lang.t("history.merge") : Lang.t("chart.generate"));
            this.back = back;
            this.entries = List.copyOf(entries);
            chart = entries.size() == 1;
        }

        @Override
        void layout() {
            if (entries.size() > 1) {
                addRenderableWidget(Checkbox.builder(Component.literal(Lang.t("chart.generate")), font)
                    .pos(left, 45).selected(chart)
                    .onValueChange((box, checked) -> {
                        chart = checked;
                        rebuildWidgets();
                    }).build()).active = !busy;
            }
            if (chart) {
                button(Lang.t("chart.color", theme.label()), left, 72, bodyWidth, () -> {
                    theme = theme.next();
                    rebuildWidgets();
                }).active = !busy;
            }
            int half = (bodyWidth - 4) / 2;
            button(Lang.t("action.back"), left, height - 25, half, this::onClose).active = !busy;
            button(busy ? Lang.t("action.saving") : entries.size() > 1 ? Lang.t("history.merge_action") : Lang.t("chart.save"),
                left + half + 4, height - 25, bodyWidth - half - 4, this::save).active = !busy;
        }

        private void save() {
            busy = true;
            error = null;
            rebuildWidgets();
            var selectedTheme = chart ? theme : null;
            Util.ioPool().execute(() -> {
                try {
                    ReportArchive.Entry result;
                    if (entries.size() > 1) {
                        result = ReportArchive.merge(entries, selectedTheme);
                    } else {
                        result = entries.getFirst();
                        ReportChart.write(result.file(), result.runs(), selectedTheme);
                    }
                    minecraft.execute(() -> minecraft.gui.setScreen(new BenchScreen.Results(result)));
                } catch (IOException | RuntimeException e) {
                    FlightBench.LOG.error("Could not save chart or combined report", e);
                    minecraft.execute(() -> {
                        busy = false;
                        error = Lang.t("history.save_failed");
                        rebuildWidgets();
                    });
                }
            });
        }

        @Override
        public boolean shouldCloseOnEsc() { return !busy; }

        @Override
        public void onClose() { minecraft.gui.setScreen(back); }
    }
}
