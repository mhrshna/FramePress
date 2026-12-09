package dev.shaderflight;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

final class BenchmarkTravel {
    private final Minecraft game;
    private final LocalPlayer player;
    private final ClientLevel level;
    private final IntegratedServer server;
    private final ClientPacketListener connection;
    private final UUID playerId;
    private final Vec3 originalPosition;
    private final float originalYaw;
    private final float originalPitch;

    // Accessed by tasks on the integrated server thread.
    private PlayerState originalState;
    private boolean localRequested;
    private boolean remoteMoved;
    private Vec3 requestedAnchor;
    private CompletableFuture<Void> followTask;
    private long nextFollow;

    record Move(Vec3 destination, CompletableFuture<Void> serverTask, boolean requiresSpectator) {
        boolean arrived(LocalPlayer player) {
            if (serverTask != null) {
                if (!serverTask.isDone()) {
                    return false;
                }
                serverTask.join();
            }
            return (!requiresSpectator || player.isSpectator()) && player.position().distanceToSqr(destination) < 1;
        }
    }

    private record PlayerState(Vec3 position, Vec3 velocity, float yaw, float pitch, double fall, GameType mode,
                               boolean flying) {
        PlayerState(ServerPlayer player) {
            this(player.position(), player.getDeltaMovement(), player.getYRot(), player.getXRot(),
                player.fallDistance, player.gameMode(), player.getAbilities().flying);
        }
    }

    BenchmarkTravel(Minecraft game) {
        this.game = game;
        player = game.player;
        level = game.level;
        server = game.getSingleplayerServer();
        connection = game.getConnection();
        playerId = player.getUUID();
        originalPosition = player.position();
        originalYaw = player.getYRot();
        originalPitch = player.getXRot();
    }

    Move moveTo(FlightRegion region) {
        Vec3 anchor = region.anchor();
        requestedAnchor = anchor;
        nextFollow = 0;
        if (player.position().distanceToSqr(anchor) < 0.25 && (localRequested || remoteMoved)) {
            return new Move(anchor, null, true);
        }
        if (server != null) {
            localRequested = true;
            return new Move(anchor, relocateLocal(anchor), true);
        }

        if (canMove()) {
            remoteMoved = true;
            sendTeleport(anchor, null, null);
            return new Move(anchor, null, true);
        }
        if (!region.ready(level)) {
            throw new IllegalStateException(Lang.t("run.server_permissions"));
        }
        return new Move(player.position(), null, false);
    }

    boolean canMove() {
        return server != null || (player.isSpectator() && connection != null
            && (hasCommand("tp")
                || hasCommand("teleport")));
    }

    private boolean hasCommand(String name) {
        var parsed = connection.commandSuggestions().parse(name, connection.getSuggestionsProvider());
        return !parsed.parseResults().getContext().getNodes().isEmpty();
    }

    void follow(Vec3 anchor, long now) {
        if (followTask != null) {
            if (!followTask.isDone()) {
                return;
            }
            followTask.join();
            followTask = null;
        }
        double dx = anchor.x - requestedAnchor.x;
        double dz = anchor.z - requestedAnchor.z;
        if (now < nextFollow || dx * dx + dz * dz < 12 * 12 || !(localRequested || remoteMoved)) {
            return;
        }
        requestedAnchor = anchor;
        if (server != null) {
            nextFollow = now + 200_000_000L;
            followTask = relocateLocal(anchor);
        } else {
            nextFollow = now + 1_000_000_000L;
            sendTeleport(anchor, null, null);
        }
    }

    private CompletableFuture<Void> relocateLocal(Vec3 anchor) {
        var task = new CompletableFuture<Void>();
        server.execute(() -> {
            try {
                ServerPlayer local = server.getPlayerList().getPlayer(playerId);
                if (local == null || !local.level().dimension().equals(level.dimension())) {
                    throw new IllegalStateException(Lang.t("run.dimension"));
                }
                if (originalState == null) {
                    originalState = new PlayerState(local);
                    local.setGameMode(GameType.SPECTATOR);
                }
                teleport(local, anchor, Vec3.ZERO, local.getYRot(), local.getXRot());
                local.resetFallDistance();
                task.complete(null);
            } catch (RuntimeException e) {
                task.completeExceptionally(e);
            }
        });
        return task;
    }

    void restore() {
        if (server != null && localRequested) {
            server.execute(() -> {
                try {
                    ServerPlayer local = server.getPlayerList().getPlayer(playerId);
                    PlayerState state = originalState;
                    if (local != null && state != null && local.level().dimension().equals(level.dimension())) {
                        teleport(local, state.position(), state.velocity(), state.yaw(), state.pitch());
                        local.fallDistance = state.fall();
                        local.setGameMode(state.mode());
                        local.getAbilities().flying = state.flying();
                        local.onUpdateAbilities();
                    }
                } catch (RuntimeException e) {
                    FlightBench.LOG.error("Could not restore player after benchmark", e);
                }
            });
        } else if (remoteMoved && game.getConnection() == connection && game.level == level) {
            sendTeleport(originalPosition, originalYaw, originalPitch);
        }
    }

    private void sendTeleport(Vec3 position, Float yaw, Float pitch) {
        String command = !hasCommand("tp") ? "teleport" : "tp";
        String destination = String.format(Locale.ROOT, "%s @s %.6f %.6f %.6f",
            command, position.x, position.y, position.z);
        if (yaw != null && pitch != null) {
            destination += String.format(Locale.ROOT, " %.5f %.5f", yaw, pitch);
        }
        connection.sendCommand(destination);
    }

    private static void teleport(ServerPlayer player, Vec3 position, Vec3 velocity, float yaw, float pitch) {
        player.connection.teleport(new PositionMoveRotation(position, velocity, yaw, pitch), Set.of());
        player.setYHeadRot(yaw);
    }
}
