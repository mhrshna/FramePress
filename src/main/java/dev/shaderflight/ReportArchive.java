package dev.shaderflight;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class ReportArchive {
    static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss");
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss");

    record Run(String source, String label, BenchRun.Report report) {}
    record Combined(List<Run> runs, Set<String> superseded) {}
    record Entry(Path file, Instant created, List<Run> runs, Set<String> superseded) {
        String title() {
            return superseded.isEmpty() ? runs.getFirst().label()
                : Lang.t("history.combined", runs.size(), DATE.format(created.atZone(ZoneId.systemDefault())));
        }
    }

    static List<Entry> history(Minecraft game) throws IOException {
        return history(BenchFiles.root(game).resolve("results"));
    }

    static List<Entry> history(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        List<Entry> entries = new ArrayList<>();
        Set<String> hidden = new LinkedHashSet<>();
        try (var files = Files.list(folder)) {
            for (Path file : files.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().endsWith(".json")).toList()) {
                try {
                    Entry entry = load(file);
                    entries.add(entry);
                    hidden.addAll(entry.superseded());
                } catch (IOException | RuntimeException e) {
                    FlightBench.LOG.warn("Could not read report {}", file, e);
                }
            }
        }
        return entries.stream().filter(entry -> !hidden.contains(entry.file().getFileName().toString()))
            .sorted(Comparator.comparing(Entry::created).reversed().thenComparing(entry -> entry.file().toString())).toList();
    }

    static Entry load(Path file) throws IOException {
        var object = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        Instant created = Files.getLastModifiedTime(file).toInstant();
        if (object.has("runs")) {
            Combined combined = JSON.fromJson(object, Combined.class);
            if (combined.runs() == null || combined.runs().isEmpty() || combined.superseded() == null) {
                throw new IOException("Invalid combined report");
            }
            for (Run run : combined.runs()) {
                if (run.source() == null || run.label() == null) {
                    throw new IOException("Invalid source in combined report");
                }
                validate(run.report());
            }
            return new Entry(file, created, List.copyOf(combined.runs()), Set.copyOf(combined.superseded()));
        }
        BenchRun.Report report = JSON.fromJson(object, BenchRun.Report.class);
        validate(report);
        String name = report.routeName() == null ? report.dimension() : report.routeName();
        String label = name + " · " + DATE.format(created.atZone(ZoneId.systemDefault()));
        return new Entry(file, created, List.of(new Run(file.getFileName().toString(), label, report)), Set.of());
    }

    private static void validate(BenchRun.Report report) throws IOException {
        if (report == null || report.dimension() == null || report.shaders() == null
                || report.shaders().stream().anyMatch(result -> result == null || result.shader() == null || result.points() == null)) {
            throw new IOException("Invalid benchmark report");
        }
    }

    static Entry merge(List<Entry> entries, ReportChart.Theme theme) throws IOException {
        if (entries.size() < 2) {
            throw new IllegalArgumentException(Lang.t("history.minimum"));
        }
        var runs = new LinkedHashMap<String, Run>();
        var superseded = new LinkedHashSet<String>();
        Path folder = entries.getFirst().file().toAbsolutePath().normalize().getParent();
        for (Entry entry : entries) {
            Path file = entry.file().toAbsolutePath().normalize();
            if (!folder.equals(file.getParent())) {
                throw new IOException("Reports must be in the same folder");
            }
            Entry current = load(file);
            superseded.add(file.getFileName().toString());
            superseded.addAll(current.superseded());
            current.runs().forEach(run -> runs.putIfAbsent(run.source(), run));
        }
        List<Run> combined = List.copyOf(runs.values());
        Path file = folder.resolve("combined-" + LocalDateTime.now().format(FILE_DATE)
            + "-" + UUID.randomUUID().toString().substring(0, 8) + ".json");
        Path chart = null;
        try {
            if (theme != null) {
                chart = ReportChart.write(file, combined, theme);
            }
            BenchFiles.writeAtomic(file, JSON.toJson(new Combined(combined, superseded)));
        } catch (IOException | RuntimeException e) {
            if (chart != null) {
                try {
                    Files.deleteIfExists(chart);
                } catch (IOException cleanup) {
                    e.addSuppressed(cleanup);
                }
            }
            throw e;
        }
        return load(file);
    }
}
