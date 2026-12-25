package org.trostheide.gantry.cli;

import org.trostheide.gantry.model.Layer;
import org.trostheide.gantry.model.Point;
import org.trostheide.gantry.model.ProcessorOutput;
import org.trostheide.gantry.model.command.Command;
import org.trostheide.gantry.model.command.DrawCommand;
import org.trostheide.gantry.model.command.MoveCommand;
import org.trostheide.gantry.model.command.RefillCommand;
import org.trostheide.gantry.plotter.GcodeFileBackend;

import java.io.File;
import org.trostheide.gantry.plotter.StationMotion;
import org.trostheide.gantry.watercolor.PaintStation;

final class CliGcodeExporter {

    private CliGcodeExporter() { }

    static void export(ProcessorOutput output, CliBatchConfig config, File file) throws java.io.IOException {
        org.trostheide.gantry.model.io.AtomicFiles.write(file, temp -> write(output, config, temp));
    }

    private static void write(ProcessorOutput output, CliBatchConfig config, File file) {
        GcodeFileBackend backend = new GcodeFileBackend(config.gcode, file);
        if (!backend.connect()) {
            throw new IllegalStateException("Could not create G-code file " + file);
        }
        try {
            var rinse = config.stations.entrySet().stream()
                    .filter(entry -> PaintStation.isRinse(entry.getKey(), entry.getValue().behavior))
                    .map(java.util.Map.Entry::getValue).findFirst().orElse(null);
            boolean first = true;
            for (Layer layer : output.layers()) {
                if (!first && rinse != null) dip(backend, rinse, null);
                first = false;
                for (Command command : layer.commands()) {
                    if (command instanceof MoveCommand move) {
                        backend.moveto(move.x, move.y);
                    } else if (command instanceof DrawCommand draw) {
                        for (Point point : draw.points) {
                            backend.lineto(point.x(), point.y());
                        }
                    } else if (command instanceof RefillCommand refill) {
                        var station = StationMotion.resolveForExecution(config.stations, refill.stationId, System.err::println);
                        if (station != null) dip(backend, station, layer.dipBehavior());
                    }
                }
            }
        } finally {
            backend.disconnect();
        }
    }

    private static void dip(GcodeFileBackend backend, CliBatchConfig.Station station, String override) {
        StationMotion.dip(backend, station.x, station.y, station.dwellMs > 0 ? station.dwellMs : StationMotion.DEFAULT_DWELL_MS,
                station.swirlRadius > 0 ? station.swirlRadius : StationMotion.DEFAULT_SWIRL_RADIUS,
                StationMotion.behavior(override, station.behavior), () -> {});
    }
}
