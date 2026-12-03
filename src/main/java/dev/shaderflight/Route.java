package dev.shaderflight;

import java.util.List;

import net.minecraft.world.phys.Vec3;

public record Route(List<Pose> points) {
    public static final int MAX_POINTS = 64;

    public Route {
        points = List.copyOf(points);
        if (points.size() < 2 || points.size() > MAX_POINTS) {
            throw new IllegalArgumentException("Route must contain 2–64 camera points");
        }
    }

    public record Pose(double x, double y, double z, float yaw, float pitch) {
        public Pose {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000 || Math.abs(y) > 30_000_000
                    || !Float.isFinite(yaw) || !Float.isFinite(pitch) || Math.abs(pitch) > 90) {
                throw new IllegalArgumentException("Invalid camera pose");
            }
        }

        Vec3 position() {
            return new Vec3(x, y, z);
        }
    }
}
