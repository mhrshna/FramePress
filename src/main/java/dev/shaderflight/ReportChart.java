package dev.shaderflight;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;

final class ReportChart {
    private static final String CURRENT_TEMPLATE = "<meta name=\"shaderflight-chart\" content=\"6\">";
    private static final List<String> HTML_KEYS = List.of("tools", "runs", "scope", "metric", "compare", "empty",
        "conditions", "all", "mixed", "flight", "point", "frames", "seconds", "mods", "unloaded");

    enum Theme {
        BLUE("#6d7592", "#1c345c"),
        GREEN("#647d72", "#183f31"),
        PURPLE("#78698d", "#3d245c"),
        RED("#946e75", "#602232"),
        ORANGE("#8e7465", "#553020"),
        GRAY("#696f80", "#252c3a");

        final String background;
        final String bars;

        Theme(String background, String bars) {
            this.background = background;
            this.bars = bars;
        }

        String label() {
            return Lang.t("theme." + name().toLowerCase(Locale.ROOT));
        }

        Theme next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    static Path path(Path report) {
        String name = report.getFileName().toString();
        return report.resolveSibling(name.substring(0, name.lastIndexOf('.')) + ".html");
    }

    static Path refresh(Path report) throws IOException {
        Path chart = path(report);
        String html = Files.readString(chart);
        if ((html.contains(CURRENT_TEMPLATE) && html.contains("<html lang=\"" + Lang.code() + "\">"))
                || !(html.contains("<title>FramePress</title>")
                    || html.contains("<title>Shader Flight Bench</title>"))
                || !html.contains("<script type=\"application/json\" id=\"data\">")) {
            return chart;
        }
        var theme = Arrays.stream(Theme.values())
            .filter(color -> html.contains("--background:" + color.background + ";--columns:" + color.bars + ";"))
            .findFirst();
        return theme.isPresent() ? write(report, ReportArchive.load(report).runs(), theme.get()) : chart;
    }

    static Path write(Path report, List<ReportArchive.Run> runs, Theme theme) throws IOException {
        String template;
        try (var input = ReportChart.class.getResourceAsStream("/assets/shaderflight/report.html")) {
            if (input == null) {
                throw new IOException("Missing chart template");
            }
            template = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        Path output = path(report);
        var labels = new LinkedHashMap<String, String>();
        for (String key : HTML_KEYS) labels.put(key, Lang.t("html." + key));
        labels.put("noShaders", Lang.t("run.no_shaders"));
        for (FlightSpeed speed : FlightSpeed.values()) labels.put("speed." + speed.blocksPerSecond, speed.label());
        String page = template.replace("__BENCH_LANG__", Lang.code())
            .replace("__BENCH_BACKGROUND__", theme.background)
            .replace("__BENCH_COLUMNS__", theme.bars)
            .replace("__BENCH_LABELS__", ReportArchive.JSON.toJson(labels))
            .replace("__BENCH_DATA__", ReportArchive.JSON.toJson(runs));
        BenchFiles.writeAtomic(output, page);
        return output;
    }
}
