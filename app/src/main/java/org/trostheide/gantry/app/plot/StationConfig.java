package org.trostheide.gantry.app.plot;

import org.trostheide.gantry.plotter.StationMotion;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A refill station's position, reserved dip depth, refill behavior and paint colour.
 *
 * @param x station X in mm.
 * @param y station Y in mm.
 * @param zDown reserved depth for custom patterns; built-ins use the normal machine pen-down height.
 * @param behavior "simple_dip" (two dips using the machine's default pen heights),
 *                 "dip_swirl" (dip, then swirl the brush in a
 *                 circle of {@code swirlRadius} before lifting), or "rinse" (a water/clean pot
 *                 visited between colours to clean the brush).
 * @param color the paint colour at this station as a {@code #rrggbb} hex string, or {@code null}.
 *              Used to map a drawing layer's colour to the nearest physical pot.
 * @param dwellMs how long to hold the brush down in the pot, in milliseconds.
 * @param swirlRadius radius of the circular swirl, in mm, for "dip_swirl"/"rinse" behaviours.
 */
public record StationConfig(double x, double y,
        @JsonProperty("z_down") @JsonAlias("zDown") int zDown, String behavior,
        String color, @JsonProperty("dwell_ms") @JsonAlias("dwellMs") int dwellMs,
        @JsonProperty("swirl_radius") @JsonAlias("swirlRadius") double swirlRadius) {

    /** Default dwell when none is configured (matches the legacy hard-coded value). */
    public static final int DEFAULT_DWELL_MS = StationMotion.DEFAULT_DWELL_MS;
    /** Default swirl radius when none is configured (matches the legacy hard-coded value). */
    public static final double DEFAULT_SWIRL_RADIUS = StationMotion.DEFAULT_SWIRL_RADIUS;

    @JsonCreator
    public StationConfig(
            @JsonProperty("x") double x,
            @JsonProperty("y") double y,
            @JsonProperty("z_down") @JsonAlias("zDown") int zDown,
            @JsonProperty("behavior") String behavior,
            @JsonProperty("color") String color,
            @JsonProperty("dwell_ms") @JsonAlias("dwellMs") int dwellMs,
            @JsonProperty("swirl_radius") @JsonAlias("swirlRadius") double swirlRadius) {
        this.x = x;
        this.y = y;
        this.zDown = zDown;
        this.behavior = behavior;
        this.color = color;
        // Normalise so old config.json entries (missing these fields -> 0) get sensible defaults.
        this.dwellMs = dwellMs > 0 ? dwellMs : DEFAULT_DWELL_MS;
        this.swirlRadius = swirlRadius > 0 ? swirlRadius : DEFAULT_SWIRL_RADIUS;
    }

    /** Backward-compatible constructor: no colour, default dwell and swirl radius. */
    public StationConfig(double x, double y, int zDown, String behavior) {
        this(x, y, zDown, behavior, null, DEFAULT_DWELL_MS, DEFAULT_SWIRL_RADIUS);
    }
}
