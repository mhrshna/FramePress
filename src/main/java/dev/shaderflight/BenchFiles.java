package dev.shaderflight;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import net.minecraft.world.level.storage.LevelResource;

final class BenchFiles {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss-SSS");

    record RouteState(Route saved, List<Route.Pose> draft, Map<String, Route> routes, String selected) {
        RouteState(Route saved, List<Route.Pose> draft) {
            this(saved, draft, null, null);
        }

        RouteState {
            draft = draft == null ? null : List.copyOf(draft);
            if (draft != null && draft.size() > Route.MAX_POINTS) {
                throw new IllegalArgumentException("Too many draft points");
            }
            var names = new LinkedHashMap<String, Route>();
            if (routes != null) {
                names.putAll(routes);
            }
            if (names.isEmpty() && saved != null) {
                selected = Lang.t("route.default");
                names.put(selected, saved);
            }
            if (!names.isEmpty() && !names.containsKey(selected)) {
                selected = names.keySet().iterator().next();
            }
            routes = Collections.unmodifiableMap(names);
            saved = names.get(selected);
        }
    }

    private static Path routePath(Minecraft game, boolean legacy) {
        if (game.level == null || game.player == null) {
            return null;
        }
        String world;
        if (game.getSingleplayerServer() != null) {
            Path save = game.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
            Path profile = game.gameDirectory.toPath().toAbsolutePath().normalize();
            world = legacy ? save.toString() : "save:" + (save.startsWith(profile) ? profile.relativize(save) : save)
                .toString().replace('\\', '/');
        } else if (game.getCurrentServer() != null) {
            world = (legacy ? "" : "server:") + game.getCurrentServer().ip;
        } else {
            return null;
        }
        String key = world + "\n" + game.level.dimension().identifier();
        UUID id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        return routesFolder(game).resolve(id + ".json");
    }

    static Path routePath(Minecraft game) {
        return routePath(game, false);
    }

    static Path routesFolder(Minecraft game) {
        return root(game).resolve("routes");
    }

    static RouteState readRoute(Minecraft game, Path path, boolean allowLegacy) throws IOException {
        Path source = Files.isRegularFile(path) ? path : allowLegacy ? routePath(game, true) : null;
        if (source == null || !Files.isRegularFile(source)) {
            return new RouteState(null, null);
        }
        var document = JsonParser.parseString(Files.readString(source)).getAsJsonObject();
        return document.has("points") ? new RouteState(JSON.fromJson(document, Route.class), null)
            : JSON.fromJson(document, RouteState.class);
    }

    static void saveRoute(Path path, RouteState state) throws IOException {
        writeAtomic(path, JSON.toJson(state));
    }

    static void writeAtomic(Path path, String content) throws IOException {
        Path folder = path.toAbsolutePath().getParent();
        Files.createDirectories(folder);
        Path temporary = Files.createTempFile(folder, "shaderflight-", ".tmp");
        try {
            Files.writeString(temporary, content);
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static Path saveReport(Minecraft game, BenchRun.Report report) throws IOException {
        Path folder = root(game).resolve("results");
        Files.createDirectories(folder);
        Path json = folder.resolve("flight-" + LocalDateTime.now().format(TIMESTAMP) + ".json");
        writeAtomic(json, JSON.toJson(report));
        return json;
    }

    static void openReportFolder(Path report) throws IOException {
        openPath(report.toAbsolutePath().normalize().getParent());
    }

    static void openPath(Path path) throws IOException {
        String target = path.toAbsolutePath().normalize().toString();
        Util.OS os = Util.getPlatform();
        ProcessBuilder launcher = switch (os) {
            case WINDOWS -> new ProcessBuilder("explorer.exe", target);
            case OSX -> new ProcessBuilder("open", target);
            default -> new ProcessBuilder("xdg-open", target);
        };
        Process process = launcher.redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        // Explorer can hand the request to an existing window and return a nonzero status.
        if (os != Util.OS.WINDOWS) {
            try {
                if (process.waitFor(3, TimeUnit.SECONDS) && process.exitValue() != 0) {
                    throw new IOException("File manager exited with code " + process.exitValue());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while opening the report", e);
            }
        }
    }

    static Path root(Minecraft game) {
        return game.gameDirectory.toPath().resolve("shader-flight-bench");
    }
}
