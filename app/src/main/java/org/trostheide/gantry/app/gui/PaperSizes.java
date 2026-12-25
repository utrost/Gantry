package org.trostheide.gantry.app.gui;

import org.trostheide.gantry.svgtoolbox.CropSize;
import java.awt.geom.Rectangle2D;

/** Shared paper-size presets (in px, at 96dpi) for the SVGToolBox "crop" option, used by both
 * {@link SvgImportDialog} and {@link EditProcessDialog}. */
final class PaperSizes {

    static final double A4_WIDTH = CropSize.parse("A4").getWidth();
    static final double A4_HEIGHT = CropSize.parse("A4").getHeight();
    static final double LETTER_WIDTH = CropSize.parse("Letter").getWidth();
    static final double LETTER_HEIGHT = CropSize.parse("Letter").getHeight();

    private PaperSizes() {
    }

    /** Resolves a "None"/"A4"/"Letter"/"Custom" crop selection, parsing {@code customField} for "Custom". */
    static Rectangle2D resolve(String selection, String customField) {
        return switch (selection) {
            case "Custom" -> CropSize.parse(customField);
            case "A4", "Letter" -> CropSize.parse(selection);
            default -> null;
        };
    }
}
