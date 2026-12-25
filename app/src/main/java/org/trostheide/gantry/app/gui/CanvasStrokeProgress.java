package org.trostheide.gantry.app.gui;

import java.util.HashMap;
import java.util.Map;
import org.trostheide.gantry.model.*;
import org.trostheide.gantry.model.command.*;
import org.trostheide.gantry.app.gui.VisualizationPanel.StrokeProgressState;

final class CanvasStrokeProgress {
    private record StrokeKey(String layerId, int commandId) { }
    private final Map<StrokeKey, Integer> expectedStrokePasses = new HashMap<>();
    private final Map<StrokeKey, Integer> acceptedStrokePasses = new HashMap<>();
    private StrokeKey activeStroke;

    public void beginPlotProgress(ProcessorOutput plotOutput) {
        expectedStrokePasses.clear();
        acceptedStrokePasses.clear();
        activeStroke = null;
        for (Layer layer : plotOutput.layers()) {
            for (Command command : layer.commands()) {
                if (command instanceof DrawCommand draw) {
                    expectedStrokePasses.merge(new StrokeKey(layer.id(), draw.id), 1, Integer::sum);
                }
            }
        }
    }

    public void updateStrokeProgress(String layerId, int commandId, boolean accepted) {
        StrokeKey key = new StrokeKey(layerId, commandId);
        if (accepted) {
            acceptedStrokePasses.merge(key, 1, Integer::sum);
            if (key.equals(activeStroke)) activeStroke = null;
        } else {
            activeStroke = key;
        }
    }

    /** Clears only the in-flight highlight, retaining strokes already accepted before a stop. */
    public void finishPlotProgress() {
        activeStroke = null;
    }

    public void resetPlotProgress() {
        expectedStrokePasses.clear();
        acceptedStrokePasses.clear();
        activeStroke = null;
    }

    StrokeProgressState strokeProgressState(String layerId, int commandId) {
        StrokeKey key = new StrokeKey(layerId, commandId);
        if (key.equals(activeStroke)) return StrokeProgressState.ACTIVE;
        int expected = expectedStrokePasses.getOrDefault(key, 0);
        int accepted = acceptedStrokePasses.getOrDefault(key, 0);
        return expected > 0 && accepted >= expected
                ? StrokeProgressState.COMPLETED : StrokeProgressState.PENDING;
    }

}
