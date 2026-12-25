package org.trostheide.gantry.plotter;

import java.util.Map;
import java.util.function.Consumer;

/** Watercolor operations shared by desktop execution and headless G-code export. */
public final class StationMotion {
    public static final int DEFAULT_DWELL_MS = 500;
    public static final double DEFAULT_SWIRL_RADIUS = 2;
    private static final int SWIRL_SEGMENTS = 16;
    private StationMotion() {}

    public static <T> T resolve(Map<String, T> stations, String id) {
        T station = stations.get(id);
        return station != null ? station : stations.get("default_station");
    }

    public static <T> T resolveForExecution(Map<String, T> stations, String id, Consumer<String> log) {
        T result = resolve(stations, id);
        if (stations.get(id) == null) {
            log.accept("WARNING: Unknown station '" + id + "'. " +
                    (result == null ? "Skipping refill." : "Using default_station."));
        }
        return result;
    }

    public static String behavior(String override, String configured) {
        return override == null || override.isBlank() ? configured : override;
    }

    public static void dip(PlotterBackend backend, double x, double y, long dwellMillis,
                           double radius, String behavior, Runnable check) {
        check.run();
        backend.moveto(x, y);
        boolean swirl = "dip_swirl".equals(behavior) || "rinse".equals(behavior);
        for (int cycle = 0; cycle < 2; cycle++) {
            check.run();
            backend.pendown();
            backend.dwell(dwellMillis);
            check.run();
            if (swirl) {
                double direction = cycle == 0 ? 1 : -1;
                for (int i = 0; i <= SWIRL_SEGMENTS; i++) {
                    check.run();
                    double angle = direction * 2 * Math.PI * i / SWIRL_SEGMENTS;
                    backend.lineto(x + radius * Math.cos(angle), y + radius * Math.sin(angle));
                }
                backend.lineto(x, y);
            }
            backend.penup();
            backend.dwell(1);
        }
    }

}
