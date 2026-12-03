package dev.shaderflight;

enum FlightSpeed {
    FASTEST(32),
    FAST(16),
    MODERATE(8),
    SLOW(4),
    SLOWEST(2);

    final int blocksPerSecond;

    FlightSpeed(int blocksPerSecond) {
        this.blocksPerSecond = blocksPerSecond;
    }

    String label() {
        return Lang.t("setup.speed", Lang.t("speed." + name().toLowerCase(java.util.Locale.ROOT)), blocksPerSecond);
    }

    double seconds(CameraPath path) {
        return path.seconds(blocksPerSecond);
    }

    FlightSpeed next() {
        return values()[(ordinal() + 1) % values().length];
    }
}
