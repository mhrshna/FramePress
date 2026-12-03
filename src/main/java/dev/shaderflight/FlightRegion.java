package dev.shaderflight;

import java.util.ArrayList;
import java.util.List;

import dev.shaderflight.Route.Pose;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

record FlightRegion(Vec3 anchor, LongOpenHashSet chunks, boolean coversRoute) {
    private static final int SAMPLE_SPACING = 4;
    private static final int MAX_REGIONS = 256;

    static List<FlightRegion> plan(CameraPath path, int renderDistance, boolean firstOnly) {
        int span = Math.max(1, (renderDistance - 1) / 2);
        int steps = Math.max(1, (int) Math.ceil(path.length() / SAMPLE_SPACING));
        List<FlightRegion> regions = new ArrayList<>();
        Bounds bounds = new Bounds(path.at(0));
        int first = 0;
        for (int i = 1; i <= steps; i++) {
            Pose pose = path.at((double) i / steps);
            if (!bounds.canInclude(pose, span)) {
                if (regions.size() >= MAX_REGIONS - 1) {
                    throw new IllegalArgumentException(Lang.t("route.too_long"));
                }
                int boundary = i - 1;
                regions.add(region(path, bounds, first, boundary, steps));
                if (firstOnly) {
                    return List.copyOf(regions);
                }
                first = boundary;
                bounds = new Bounds(path.at((double) boundary / steps));
            }
            bounds.add(pose);
        }
        regions.add(region(path, bounds, first, steps, steps));
        return List.copyOf(regions);
    }

    private static FlightRegion region(CameraPath path, Bounds bounds, int first, int last, int steps) {
        double from = (double) first / steps;
        double to = (double) last / steps;
        Pose middle = path.at((from + to) / 2);
        Vec3 anchor = new Vec3((bounds.minX + bounds.maxX + 1) * 8.0, middle.y(),
            (bounds.minZ + bounds.maxZ + 1) * 8.0);
        return new FlightRegion(anchor, bounds.chunks, first == 0 && last == steps);
    }

    static FlightRegion point(Pose pose) {
        Bounds bounds = new Bounds(pose);
        return new FlightRegion(pose.position(), bounds.chunks, false);
    }

    boolean ready(ClientLevel level) {
        for (long chunk : chunks) {
            if (level.getChunkSource().getChunk(ChunkPos.getX(chunk), ChunkPos.getZ(chunk), ChunkStatus.FULL, false) == null) {
                return false;
            }
        }
        return true;
    }

    static boolean loaded(ClientLevel level, Pose pose) {
        return level.getChunkSource().getChunk(chunk(pose.x()), chunk(pose.z()), ChunkStatus.FULL, false) != null;
    }

    private static int chunk(double coordinate) {
        return ((int) Math.floor(coordinate)) >> 4;
    }

    private static final class Bounds {
        final LongOpenHashSet chunks = new LongOpenHashSet();
        int minX, maxX, minZ, maxZ;

        Bounds(Pose pose) {
            minX = maxX = chunk(pose.x());
            minZ = maxZ = chunk(pose.z());
            add(pose);
        }

        boolean canInclude(Pose pose, int span) {
            int x = chunk(pose.x());
            int z = chunk(pose.z());
            return Math.max(maxX, x) - Math.min(minX, x) <= span
                && Math.max(maxZ, z) - Math.min(minZ, z) <= span;
        }

        void add(Pose pose) {
            int x = chunk(pose.x());
            int z = chunk(pose.z());
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    chunks.add(ChunkPos.pack(x + dx, z + dz));
                }
            }
        }
    }
}
