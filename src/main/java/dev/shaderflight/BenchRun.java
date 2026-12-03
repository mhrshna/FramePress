package dev.shaderflight;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

final class BenchRun {
    private static final long SECOND = 1_000_000_000L;
    private static final long CHUNK_TIMEOUT = 60 * SECOND;
    private static final long CHUNK_POLL = SECOND / 5;
    private static final long FIRST_SETTLE = 5 * SECOND;
    private static final long SETTLE = 2 * SECOND;
    static final int POINT_SECONDS = 3;

    private enum Phase { SWITCH_PACK, WAIT_FLIGHT, FLIGHT, FLIGHT_FINISHED, WAIT_POINT, POINT, DONE }

    record Stats(int frames, double averageFps, double onePercentLow) {
        static Stats from(LongArrayList times) {
            if (times.isEmpty()) {
                return new Stats(0, 0, 0);
            }
            long[] ordered = times.toLongArray();
            java.util.Arrays.sort(ordered);
            long total = 0;
            for (long time : ordered) {
                total += time;
            }
            int slowFrames = (int) Math.ceil(ordered.length / 100.0);
            long slowTotal = 0;
            for (int i = ordered.length - slowFrames; i < ordered.length; i++) {
                slowTotal += ordered[i];
            }
            return new Stats(ordered.length, SECOND * (double) ordered.length / total,
                SECOND * (double) slowFrames / slowTotal);
        }
    }

    record Result(String shader, Stats flight, List<Stats> points, String error, int framesOutsideLoadedChunks) {}
    record Report(String dimension, int width, int height, int renderDistance, double flightSeconds,
                  int flightSections, boolean measurePoints, int secondsPerPoint, Route route,
                  List<Result> shaders, String status, String routeName, String speed, List<String> mods, Boolean voxy,
                  Boolean distantHorizons) {}

    final Minecraft game;
    final ClientLevel level;
    private final LocalPlayer player;
    private final Route route;
    private final List<ShaderPacks.Choice> packs;
    private final long flightDuration;
    private final FlightSpeed speed;
    private final String routeName;
    private final boolean measurePoints;
    private final BenchmarkTravel travel;
    private final CameraPath path;
    private final FlightRegion startArea;
    private final boolean followPlayer;
    private final int width;
    private final int height;
    private final int renderDistance;
    private final boolean voxy;
    private final boolean distantHorizons;
    private final int formerLimit;
    private final boolean formerVsync;
    private final boolean formerBobbing;
    private final InactivityFpsLimit formerInactivityLimit;
    private final ShaderPacks.State formerShader;

    private final List<Result> results = new ArrayList<>();
    private final LongArrayList flightSamples = new LongArrayList();
    private final LongArrayList pointSamples = new LongArrayList();
    private final List<Stats> pointStats = new ArrayList<>();

    private Phase phase = Phase.SWITCH_PACK;
    private boolean shaderChanged;
    private FlightRegion area;
    private BenchmarkTravel.Move move;
    private Vec3 settledPlayer;
    private int packIndex;
    private int pointIndex;
    private int framesOutsideLoadedChunks;
    private boolean renderedPoseLoaded;
    private long startedAt;
    private long lastFrame;
    private long readySince;
    private long nextCheck;
    private long lastStatus;
    Route.Pose pose;

    BenchRun(Minecraft game, Route route, String routeName, List<ShaderPacks.Choice> packs,
             FlightSpeed speed, boolean measurePoints) {
        this.game = game;
        level = game.level;
        player = game.player;
        this.route = route;
        this.packs = List.copyOf(packs);
        this.speed = speed;
        this.routeName = routeName;
        this.measurePoints = measurePoints;
        travel = new BenchmarkTravel(game);
        path = new CameraPath(route);
        flightDuration = Math.max(1, Math.round(speed.seconds(path) * SECOND));
        width = game.getWindow().getWidth();
        height = game.getWindow().getHeight();
        renderDistance = game.options.getEffectiveRenderDistance();
        voxy = voxyEnabled();
        distantHorizons = distantHorizonsEnabled();
        boolean mobile = travel.canMove();
        List<FlightRegion> initialAreas = FlightRegion.plan(path, renderDistance, mobile);
        if (!mobile && initialAreas.stream().anyMatch(region -> !region.ready(level))) {
            throw new IllegalStateException(Lang.t("run.server_permissions"));
        }
        startArea = initialAreas.getFirst();
        followPlayer = mobile && !startArea.coversRoute();
        formerLimit = game.options.framerateLimit().get();
        formerVsync = game.options.enableVsync().get();
        formerBobbing = game.options.bobView().get();
        formerInactivityLimit = game.options.inactivityFpsLimit().get();
        formerShader = ShaderPacks.current();
    }

    void configure() {
        game.options.enableVsync().set(false);
        game.options.framerateLimit().set(Options.UNLIMITED_FRAMERATE_CUTOFF);
        game.options.bobView().set(false);
        game.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
    }

    void restore() throws IOException {
        try {
            travel.restore();
        } finally {
            game.options.bobView().set(formerBobbing);
            game.options.inactivityFpsLimit().set(formerInactivityLimit);
            game.options.framerateLimit().set(formerLimit);
            game.options.enableVsync().set(formerVsync);
            game.gui.hud.setOverlayMessage(Component.empty(), false);
            if (shaderChanged) {
                ShaderPacks.apply(formerShader);
            }
        }
    }

    boolean hideHud() {
        return phase == Phase.FLIGHT || phase == Phase.FLIGHT_FINISHED || phase == Phase.POINT;
    }

    String interruption() {
        if (game.level != level || game.player != player) {
            return Lang.t("run.world");
        }
        if (!game.isWindowActive()) {
            return Lang.t("run.focus");
        }
        if (game.gui.screen() != null || game.gui.overlay() != null || game.isPaused()) {
            return Lang.t("run.paused");
        }
        if (!player.isAlive() || (settledPlayer != null && player.position().distanceToSqr(settledPlayer) > 1)) {
            return Lang.t("run.moved");
        }
        if (game.getCameraEntity() != player) {
            return Lang.t("run.camera");
        }
        if (game.getWindow().getWidth() != width || game.getWindow().getHeight() != height
                || game.options.getEffectiveRenderDistance() != renderDistance) {
            return Lang.t("run.display");
        }
        return null;
    }

    boolean advance(long now) {
        if (phase == Phase.DONE) {
            return true;
        }
        if (phase == Phase.SWITCH_PACK) {
            loadPack();
            return phase == Phase.DONE;
        }
        if (!shaderActive()) {
            skipPack(Lang.t("run.iris_stopped"));
            return phase == Phase.DONE;
        }

        long elapsed = now - startedAt;
        switch (phase) {
            case WAIT_FLIGHT, WAIT_POINT -> waitForArea(now);
            case FLIGHT -> {
                if (now > lastFrame) {
                    if (!renderedPoseLoaded) {
                        framesOutsideLoadedChunks++;
                    }
                    sample(flightSamples, now);
                }
                followRoute(elapsed, now);
                    if (elapsed >= flightDuration) {
                    // Present the exact endpoint before changing to the next scene.
                    enter(Phase.FLIGHT_FINISHED, now);
                }
            }
            case FLIGHT_FINISHED -> {
                if (measurePoints) {
                    prepare(FlightRegion.point(route.points().getFirst()), Phase.WAIT_POINT, now);
                } else {
                    completePack();
                }
            }
            case POINT -> {
                if (!FlightRegion.loaded(level, pose)) {
                    pointSamples.clear();
                    prepare(area, Phase.WAIT_POINT, now);
                } else {
                    sample(pointSamples, now);
                    if (elapsed >= POINT_SECONDS * SECOND) {
                        pointStats.add(Stats.from(pointSamples));
                        pointSamples.clear();
                        pointIndex++;
                        if (pointIndex == route.points().size()) {
                            completePack();
                        } else {
                            prepare(FlightRegion.point(route.points().get(pointIndex)), Phase.WAIT_POINT, now);
                        }
                    }
                }
            }
            default -> throw new IllegalStateException("Unexpected benchmark phase " + phase);
        }
        return phase == Phase.DONE;
    }

    private void waitForArea(long now) {
        if (now - startedAt >= CHUNK_TIMEOUT) {
            throw new IllegalStateException(Lang.t("run.chunks_timeout"));
        }
        if (now < nextCheck) {
            return;
        }
        nextCheck = now + CHUNK_POLL;
        boolean arrived = move.arrived(player);
        boolean loaded = arrived && area.ready(level);
        boolean waitingForPoint = phase == Phase.WAIT_POINT;
        if (now - lastStatus >= SECOND / 2) {
            lastStatus = now;
            String target = waitingForPoint ? Lang.t("run.wait_point", pointIndex + 1, route.points().size())
                : Lang.t("run.preparing_flight");
            FlightBench.overlay(game, packs.get(packIndex).label() + " · " + target + " · "
                + (!arrived ? Lang.t("run.teleport") : loaded ? Lang.t("run.warmup") : Lang.t("run.loading_chunks"))
                + "   [" + Lang.t("run.cancel_hint", FlightBench.menuKeyName()) + "]");
        }
        if (!loaded) {
            readySince = 0;
            pose = null;
            return;
        }
        if (readySince == 0) {
            readySince = now;
            pose = waitingForPoint ? route.points().get(pointIndex) : path.at(0);
        }
        long settle = waitingForPoint ? SETTLE : FIRST_SETTLE;
        if (now - readySince < settle) {
            return;
        }

        settledPlayer = waitingForPoint || !followPlayer ? player.position() : null;
        if (waitingForPoint) {
            enter(Phase.POINT, now);
        } else {
            renderedPoseLoaded = true;
            enter(Phase.FLIGHT, now);
        }
    }

    private void followRoute(long elapsed, long now) {
        double seconds = (double) elapsed / SECOND;
        double cruiseSpeed = speed.blocksPerSecond;
        pose = elapsed >= flightDuration ? route.points().getLast() : path.at(path.progressAtTime(seconds, cruiseSpeed));
        renderedPoseLoaded = FlightRegion.loaded(level, pose);
        if (followPlayer && elapsed < flightDuration) {
            Vec3 camera = pose.position();
            Vec3 ahead = path.at(path.progressAtTime(seconds + 0.65, cruiseSpeed)).position();
            double horizontal = Math.hypot(ahead.x - camera.x, ahead.z - camera.z);
            double maximumLead = Math.max(0, (renderDistance - 2) * 8.0);
            Vec3 anchor = horizontal > maximumLead ? camera.lerp(ahead, maximumLead / horizontal) : ahead;
            travel.follow(anchor, now);
        }
    }

    private void prepare(FlightRegion area, Phase waiting, long now) {
        this.area = area;
        pose = null;
        settledPlayer = null;
        move = travel.moveTo(area);
        readySince = 0;
        nextCheck = now;
        lastStatus = 0;
        enter(waiting, now);
    }

    private void loadPack() {
        var pack = packs.get(packIndex);
        FlightBench.overlay(game, Lang.t("run.preparing", pack.label()));
        try {
            if (!shaderActive()) {
                shaderChanged = ShaderPacks.available();
                ShaderPacks.apply(new ShaderPacks.State(pack.pack(), pack.pack() != null));
            }
            if (!shaderActive()) {
                throw new IOException(Lang.t("run.iris_mode_failed"));
            }
        } catch (IOException | RuntimeException e) {
            FlightBench.LOG.warn("Could not load shader mode {}", pack.label(), e);
            skipPack(Lang.t("run.iris_error", e.getMessage()));
            return;
        }
        prepare(startArea, Phase.WAIT_FLIGHT, System.nanoTime());
    }

    private boolean shaderActive() {
        return ShaderPacks.active(packs.get(packIndex));
    }

    private void enter(Phase next, long now) {
        phase = next;
        startedAt = now;
        lastFrame = now;
    }

    private void sample(LongArrayList samples, long now) {
        if (now > lastFrame) {
            samples.add(now - lastFrame);
        }
        lastFrame = now;
    }

    private void completePack() {
        results.add(new Result(packs.get(packIndex).label(), Stats.from(flightSamples), List.copyOf(pointStats), null,
            framesOutsideLoadedChunks));
        nextPack();
    }

    private void skipPack(String error) {
        results.add(new Result(packs.get(packIndex).label(), null, List.of(), error, framesOutsideLoadedChunks));
        nextPack();
    }

    private void nextPack() {
        packIndex++;
        framesOutsideLoadedChunks = 0;
        pointIndex = 0;
        flightSamples.clear();
        pointSamples.clear();
        pointStats.clear();
        settledPlayer = null;
        pose = null;
        enter(packIndex == packs.size() ? Phase.DONE : Phase.SWITCH_PACK, 0);
    }

    Report report(String status) {
        List<String> mods = FabricLoader.getInstance().getAllMods().stream()
            .filter(mod -> mod.getContainingMod().isEmpty())
            .map(mod -> mod.getMetadata().getId() + " " + mod.getMetadata().getVersion().getFriendlyString())
            .sorted().toList();
        return new Report(level.dimension().identifier().toString(), width, height, renderDistance,
            (double) flightDuration / SECOND, 1, measurePoints, POINT_SECONDS, route, List.copyOf(results),
            status, routeName, speed.label(), mods, voxy, distantHorizons);
    }

    private static boolean voxyEnabled() {
        if (!FabricLoader.getInstance().isModLoaded("voxy")) {
            return false;
        }
        try {
            Class<?> config = Class.forName("me.cortex.voxy.client.config.VoxyConfig");
            Object settings = config.getField("CONFIG").get(null);
            return settings != null && Boolean.TRUE.equals(config.getMethod("isRenderingEnabled").invoke(settings));
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    private static boolean distantHorizonsEnabled() {
        if (!FabricLoader.getInstance().isModLoaded("distanthorizons")) {
            return false;
        }
        try {
            String prefix = "com.seibel.distanthorizons.api.";
            Object configs = Class.forName(prefix + "DhApi$Delayed").getField("configs").get(null);
            if (configs == null) {
                return false;
            }
            Object graphics = Class.forName(prefix + "interfaces.config.IDhApiConfig")
                .getMethod("graphics").invoke(configs);
            Object enabled = Class.forName(prefix + "interfaces.config.client.IDhApiGraphicsConfig")
                .getMethod("renderingEnabled").invoke(graphics);
            return Boolean.TRUE.equals(Class.forName(prefix + "interfaces.config.IDhApiConfigValue")
                .getMethod("getValue").invoke(enabled));
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }
}
