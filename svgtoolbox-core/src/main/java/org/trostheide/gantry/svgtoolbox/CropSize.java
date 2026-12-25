package org.trostheide.gantry.svgtoolbox;

import java.awt.geom.Rectangle2D;

/** Toolbox crop bounds in SVG pixels at 96 dpi. */
public final class CropSize {
    private CropSize() {}

    public static Rectangle2D parse(String value) {
        if (value == null) return null;
        if ("A4".equalsIgnoreCase(value)) return new Rectangle2D.Double(0, 0, 793.7, 1122.5);
        if ("Letter".equalsIgnoreCase(value)) return new Rectangle2D.Double(0, 0, 816, 1056);
        String[] parts = value.trim().split("[xX]", -1);
        if (parts.length == 2) {
            try {
                double width = Double.parseDouble(parts[0]);
                double height = Double.parseDouble(parts[1]);
                if (Double.isFinite(width) && width > 0 && Double.isFinite(height) && height > 0)
                    return new Rectangle2D.Double(0, 0, width, height);
            } catch (NumberFormatException ignored) {
                // Report the full input below.
            }
        }
        throw new IllegalArgumentException("Invalid crop '" + value + "'. Use A4, Letter or positive WxH in px, e.g. 800x600.");
    }
}
