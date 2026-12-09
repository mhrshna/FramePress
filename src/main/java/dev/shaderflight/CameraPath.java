package dev.shaderflight;

import java.util.Arrays;
import java.util.List;

import dev.shaderflight.Route.Pose;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

final class CameraPath {
    private static final int SAMPLES = 160;
    private static final double TURN_WEIGHT = 0.10;
    private static final double MAX_RAMP_SECONDS = 0.55;
    private static final double EPSILON = 1e-7;
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Vec3 EAST = new Vec3(1, 0, 0);
    private final List<Pose> points;
    private final Curve[] position;
    private final Scalar[] yaw;
    private final Scalar[] pitch;
    private final double[] distance;

    CameraPath(Route route) {
        points = route.points();
        Vec3[] positions = points.stream().map(Pose::position).toArray(Vec3[]::new);
        int count = positions.length;
        Vec3[] direction = new Vec3[count - 1];
        double[] chord = new double[count - 1];
        Vec3[] velocity = new Vec3[count];
        Vec3[] acceleration = new Vec3[count];
        double[] yawValues = new double[count];
        double[] pitchValues = new double[count];
        for (int i = 0; i < count; i++) {
            Pose point = points.get(i);
            yawValues[i] = i == 0 ? Mth.wrapDegrees(point.yaw())
                : yawValues[i - 1] + Mth.wrapDegrees((double) point.yaw() - yawValues[i - 1]);
            pitchValues[i] = point.pitch();
            if (i > 0) {
                Vec3 delta = positions[i].subtract(positions[i - 1]);
                chord[i - 1] = delta.length();
                direction[i - 1] = chord[i - 1] > 0 ? delta.scale(1 / chord[i - 1]) : Vec3.ZERO;
            }
        }

        velocity[0] = direction[0];
        velocity[count - 1] = direction[count - 2];
        Arrays.fill(acceleration, Vec3.ZERO);
        for (int i = 1; i < count - 1; i++) {
            Vec3 incoming = direction[i - 1];
            Vec3 outgoing = direction[i];
            if (chord[i - 1] == 0 || chord[i] == 0) {
                velocity[i] = Vec3.ZERO;
                continue;
            }
            // The shared tangent follows the turn bisector. A U-turn gets a lateral arc.
            Vec3 bisector = incoming.add(outgoing);
            if (bisector.lengthSqr() < EPSILON) {
                bisector = UP.cross(incoming);
                if (bisector.lengthSqr() < EPSILON) bisector = EAST.cross(incoming);
            }
            velocity[i] = bisector.scale(1.15 / bisector.length());
            acceleration[i] = outgoing.subtract(incoming).scale(1.35 / Math.max(chord[i - 1], chord[i]));
        }

        position = new Curve[count - 1];
        yaw = new Scalar[count - 1];
        pitch = new Scalar[count - 1];
        distance = new double[(count - 1) * SAMPLES + 1];
        double[] spans = new double[count - 1];
        for (int i = 0; i < count - 1; i++) {
            double span = chord[i];
            position[i] = Curve.between(positions[i], positions[i + 1],
                velocity[i].scale(span), velocity[i + 1].scale(span),
                acceleration[i].scale(span * span), acceleration[i + 1].scale(span * span));
            Vec3 previous = positions[i];
            int first = i * SAMPLES;
            double turnLength = TURN_WEIGHT * Math.hypot(yawValues[i + 1] - yawValues[i], pitchValues[i + 1] - pitchValues[i]);
            for (int j = 1; j <= SAMPLES; j++) {
                Vec3 next = j == SAMPLES ? positions[i + 1] : position[i].at(j / (double) SAMPLES);
                double piece = span == 0 ? turnLength / SAMPLES : next.distanceTo(previous);
                distance[first + j] = distance[first + j - 1] + piece;
                previous = next;
            }
            spans[i] = distance[first + SAMPLES] - distance[first];
        }

        double[] yawVelocity = angleVelocities(yawValues, spans);
        double[] pitchVelocity = angleVelocities(pitchValues, spans);
        for (int i = 0; i < count - 1; i++) {
            yaw[i] = Scalar.between(yawValues[i], yawValues[i + 1],
                yawVelocity[i] * spans[i], yawVelocity[i + 1] * spans[i], 0, 0);
            pitch[i] = Scalar.between(pitchValues[i], pitchValues[i + 1],
                pitchVelocity[i] * spans[i], pitchVelocity[i + 1] * spans[i], 0, 0);
        }
    }

    double length() {
        return distance[distance.length - 1];
    }

    double seconds(double cruiseSpeed) {
        if (length() == 0) return 5;
        double cruiseTime = length() / cruiseSpeed;
        return cruiseTime + ramp(cruiseTime);
    }

    double progressAtTime(double time, double cruiseSpeed) {
        if (length() == 0 || time <= 0) return 0;
        double cruiseTime = length() / cruiseSpeed;
        double ramp = ramp(cruiseTime);
        double total = cruiseTime + ramp;
        if (time >= total) return 1;
        if (time < ramp) return rampDistance(time, ramp) / cruiseTime;
        if (total - time < ramp) return 1 - rampDistance(total - time, ramp) / cruiseTime;
        return (time - ramp / 2) / cruiseTime;
    }

    private static double ramp(double cruiseTime) {
        return Math.min(MAX_RAMP_SECONDS, cruiseTime * 0.2);
    }

    // Integral of smoothstep velocity, so acceleration also joins the cruise smoothly.
    private static double rampDistance(double time, double ramp) {
        double t = time / ramp;
        return ramp * t * t * t * (1 - t / 2);
    }

    Pose at(double progress) {
        if (progress <= 0 || length() == 0) return points.getFirst();
        if (progress >= 1) return points.getLast();
        double target = progress * length();
        int index = Arrays.binarySearch(distance, target);
        double parameter;
        if (index >= 0) {
            parameter = (double) index / SAMPLES;
        } else {
            int right = -index - 1;
            double fraction = (target - distance[right - 1]) / (distance[right] - distance[right - 1]);
            parameter = (right - 1 + fraction) / SAMPLES;
        }
        int i = Math.min((int) parameter, position.length - 1);
        Vec3 point = position[i].at(parameter - i);
        double start = distance[i * SAMPLES];
        double span = distance[(i + 1) * SAMPLES] - start;
        double angleTime = span == 0 ? 0 : Math.clamp((target - start) / span, 0, 1);
        return new Pose(Math.clamp(point.x, -30_000_000, 30_000_000),
            Math.clamp(point.y, -30_000_000, 30_000_000), Math.clamp(point.z, -30_000_000, 30_000_000),
            (float) Mth.wrapDegrees(yaw[i].at(angleTime)), (float) Math.clamp(pitch[i].at(angleTime), -90, 90));
    }

    private static double[] angleVelocities(double[] angle, double[] spans) {
        double[] velocity = new double[angle.length];
        for (int i = 1; i < velocity.length - 1; i++) {
            if (spans[i - 1] == 0 || spans[i] == 0) continue;
            double incoming = (angle[i] - angle[i - 1]) / spans[i - 1];
            double outgoing = (angle[i + 1] - angle[i]) / spans[i];
            if (incoming * outgoing > 0) {
                velocity[i] = Math.copySign(Math.min(Math.abs(incoming), Math.abs(outgoing)) * 1.2, incoming);
            }
        }
        return velocity;
    }

    private record Curve(Scalar x, Scalar y, Scalar z) {
        static Curve between(Vec3 start, Vec3 end, Vec3 v0, Vec3 v1, Vec3 a0, Vec3 a1) {
            return new Curve(Scalar.between(start.x, end.x, v0.x, v1.x, a0.x, a1.x),
                Scalar.between(start.y, end.y, v0.y, v1.y, a0.y, a1.y),
                Scalar.between(start.z, end.z, v0.z, v1.z, a0.z, a1.z));
        }

        Vec3 at(double t) {
            return new Vec3(x.at(t), y.at(t), z.at(t));
        }
    }

    // Quintic Hermite segment with position, velocity and acceleration specified at both ends.
    private record Scalar(double c0, double c1, double c2, double c3, double c4, double c5) {
        static Scalar between(double start, double end, double v0, double v1, double a0, double a1) {
            double delta = end - start;
            return new Scalar(start, v0, a0 / 2,
                10 * delta - 6 * v0 - 4 * v1 - 1.5 * a0 + 0.5 * a1,
                -15 * delta + 8 * v0 + 7 * v1 + 1.5 * a0 - a1,
                6 * delta - 3 * (v0 + v1) - 0.5 * a0 + 0.5 * a1);
        }

        double at(double t) {
            return ((((c5 * t + c4) * t + c3) * t + c2) * t + c1) * t + c0;
        }
    }
}
