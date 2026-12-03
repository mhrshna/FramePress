package dev.shaderflight;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class FlightBench implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("FramePress");
    private static KeyMapping menu;
    private static KeyMapping add;
    private static BenchRun run;
    private static Path currentWorld;
    private static final List<Route.Pose> draft = new ArrayList<>();
    private static Route saved;
    private static final LinkedHashMap<String, Route> routes = new LinkedHashMap<>();
    private static String routeName;
    private static boolean recording;
    private static BenchRun.Report lastReport;
    private static Path lastReportPath;
    private static ReportChart.Theme autoChart;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("shaderflight", "keys"));
        menu = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.shaderflight.menu", InputConstants.KEY_F8, category));
        add = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.shaderflight.add", InputConstants.KEY_F9, category));
    }

    public static Route.Pose cameraPose() {
        return run == null ? null : run.pose;
    }

    public static boolean hideHud() {
        return run != null && run.hideHud();
    }

    public static boolean hideHand() {
        return run != null;
    }

    static String menuKeyName() {
        return menu.getTranslatedKeyMessage().getString();
    }

    static String addKeyName() {
        return add.getTranslatedKeyMessage().getString();
    }

    static void overlay(Minecraft game, String text) {
        game.gui.hud.setOverlayMessage(Component.literal(text), false);
    }

    public static void frame(Minecraft game) {
        if (menu == null) {
            return;
        }
        boolean open = menu.consumeClick();
        boolean addPoint = add.consumeClick();
        if (run != null) {
            String interrupted = open ? Lang.t("run.cancelled") : run.interruption();
            try {
                if (interrupted != null) {
                    finish(interrupted, true);
                } else if (run.advance(System.nanoTime())) {
                    finish(Lang.t("run.completed"), true);
                }
            } catch (RuntimeException e) {
                LOG.error("Benchmark interrupted", e);
                Throwable cause = e instanceof java.util.concurrent.CompletionException && e.getCause() != null
                    ? e.getCause() : e;
                finish(Lang.t("run.error", cause.getMessage()), true);
            }
            return;
        }
        if (game.level == null) {
            currentWorld = null;
            recording = false;
            return;
        }
        if (game.gui.screen() != null || (!open && !addPoint)) {
            return;
        }
        if (!syncWorld(game)) {
            overlay(game, Lang.t("route.unavailable"));
            return;
        }
        if (addPoint && recording) {
            capture(game);
        }
        if (open) {
            game.gui.setScreen(new BenchScreen.Editor());
        }
    }

    static boolean syncWorld(Minecraft game) {
        Path world = BenchFiles.routePath(game);
        if (world == null) {
            return false;
        }
        if (!world.equals(currentWorld)) {
            currentWorld = world;
            draft.clear();
            recording = false;
            saved = null;
            routes.clear();
            routeName = null;
            lastReport = null;
            lastReportPath = null;
            try {
                reloadRoutes(game, true);
            } catch (IOException | RuntimeException e) {
                LOG.warn("Could not read route {}", world, e);
                overlay(game, Lang.t("route.read_failed"));
            }
        }
        return true;
    }

    static void reloadRoutes(Minecraft game, boolean allowLegacy) throws IOException {
        if (currentWorld == null || !currentWorld.equals(BenchFiles.routePath(game))) {
            return;
        }
        var state = BenchFiles.readRoute(game, currentWorld, allowLegacy);
        saved = state.saved();
        routes.clear();
        routes.putAll(state.routes());
        routeName = state.selected();
        draft.clear();
        recording = state.draft() != null;
        if (recording) draft.addAll(state.draft());
    }

    static boolean hasCurrentRouteFile() {
        return currentWorld != null && java.nio.file.Files.isRegularFile(currentWorld);
    }

    static boolean recording() { return recording; }
    static int pointCount() { return draft.size(); }
    static Route saved() { return saved; }
    static String routeName() { return routeName; }
    static List<String> routeNames() { return List.copyOf(routes.keySet()); }
    static BenchRun.Report lastReport() { return lastReport; }
    static Path lastReportPath() { return lastReportPath; }

    static void record(Minecraft game) throws IOException {
        if (!recording) {
            persist(List.of());
            draft.clear();
            recording = true;
        }
        game.gui.setScreen(null);
        overlay(game, Lang.t("route.hint", addKeyName(), menuKeyName()));
    }

    private static void capture(Minecraft game) {
        if (draft.size() == Route.MAX_POINTS) {
            overlay(game, Lang.t("route.limit", Route.MAX_POINTS));
            return;
        }
        Camera camera = game.gameRenderer.mainCamera();
        if (!camera.isInitialized()) {
            return;
        }
        var position = camera.position();
        draft.add(new Route.Pose(position.x(), position.y(), position.z(), camera.yRot(), camera.xRot()));
        try {
            persist(draft);
            overlay(game, Lang.t("route.point_saved", draft.size()));
        } catch (IOException | RuntimeException e) {
            draft.removeLast();
            LOG.error("Could not save route point", e);
            overlay(game, Lang.t("route.point_failed"));
        }
    }

    static void undo() throws IOException {
        if (!draft.isEmpty()) {
            persist(draft.subList(0, draft.size() - 1));
            draft.removeLast();
        }
    }

    static void discard() throws IOException {
        persist(null);
        draft.clear();
        recording = false;
    }

    private static void persist(List<Route.Pose> pending) throws IOException {
        BenchFiles.saveRoute(currentWorld, new BenchFiles.RouteState(saved, pending, routes, routeName));
    }

    static void saveRoute(String name) throws IOException {
        name = name.strip();
        if (name.isEmpty() || routes.containsKey(name)) {
            throw new IllegalArgumentException(Lang.t("route.unique_name"));
        }
        Route route = new Route(draft);
        var updated = new LinkedHashMap<>(routes);
        updated.put(name, route);
        BenchFiles.saveRoute(currentWorld, new BenchFiles.RouteState(route, null, updated, name));
        routes.put(name, route);
        routeName = name;
        saved = route;
        draft.clear();
        recording = false;
    }

    static void selectRoute(String name) throws IOException {
        Route route = routes.get(name);
        if (route == null) {
            return;
        }
        BenchFiles.saveRoute(currentWorld, new BenchFiles.RouteState(route, recording ? draft : null, routes, name));
        saved = route;
        routeName = name;
    }

    static String start(Minecraft game, List<ShaderPacks.Choice> packs, FlightSpeed speed, boolean measurePoints,
                        ReportChart.Theme chart) {
        if (!syncWorld(game) || saved == null || packs.isEmpty()) {
            return Lang.t("setup.prerequisites");
        }
        if (game.player == null || game.getCameraEntity() != game.player) {
            return Lang.t("setup.camera");
        }
        if (game.player.isPassenger() || game.player.isVehicle() || game.player.isSleeping()) {
            return Lang.t("setup.mount");
        }

        try {
            run = new BenchRun(game, saved, routeName, packs, speed, measurePoints && saved.points().size() >= 4);
            autoChart = chart;
            run.configure();
            game.gui.setScreen(null);
            return null;
        } catch (RuntimeException e) {
            LOG.error("Could not start benchmark", e);
            finish(Lang.t("run.start_failed"), false);
            return Lang.t("run.start_error", e.getMessage());
        }
    }

    private static void finish(String status, boolean show) {
        BenchRun finished = run;
        if (finished == null) {
            return;
        }
        run = null;
        try {
            finished.restore();
        } catch (IOException | RuntimeException e) {
            LOG.error("Could not restore Iris settings", e);
            status += " · " + Lang.t("run.restore_failed");
        }

        lastReport = finished.report(status);
        lastReportPath = null;
        if (!lastReport.shaders().isEmpty()) {
            try {
                lastReportPath = BenchFiles.saveReport(finished.game, lastReport);
                LOG.info("Benchmark report saved to {}", lastReportPath);
                if (autoChart != null) {
                    ReportChart.write(lastReportPath, ReportArchive.load(lastReportPath).runs(), autoChart);
                }
            } catch (IOException | RuntimeException e) {
                LOG.error("Could not save benchmark report", e);
            }
        }
        if (show && finished.game.level == finished.level) {
            if (finished.game.gui.screen() == null) {
                finished.game.gui.setScreen(new BenchScreen.Results());
            } else {
                overlay(finished.game, status + " · " + Lang.t("run.report_menu", menuKeyName()));
            }
        }
    }

    public static void close() {
        finish(Lang.t("run.closed"), false);
    }

    public static void disconnect() {
        finish(Lang.t("run.disconnected"), false);
        currentWorld = null;
    }
}
