package org.trostheide.gantry.plotter;

import java.util.Locale;
import org.trostheide.gantry.plotter.GcodeBackend.MachineState;

record GrblStatus(String token, MachineState state, double[] machine, double[] work, double[] offset, Integer feed) {
    static GrblStatus parse(String line) {
        if (line.length() < 2 || !line.endsWith(">")) return null;
        String[] fields = line.substring(1, line.length() - 1).split("\\|", -1);
        double[] machine = null, work = null, offset = null;
        Integer feed = null;
        for (String field : fields) {
            if (field.startsWith("MPos:")) machine = parseXY(field.substring(5));
            else if (field.startsWith("WPos:")) work = parseXY(field.substring(5));
            else if (field.startsWith("WCO:")) offset = parseXY(field.substring(4));
            else if (field.startsWith("Ov:")) {
                try { feed = Integer.parseInt(field.substring(3).split(",", -1)[0]); }
                catch (NumberFormatException ignored) { /* Optional malformed field. */ }
            }
        }
        return new GrblStatus(fields[0], parseMachineState(fields[0]), machine, work, offset, feed);
    }

    private static MachineState parseMachineState(String token) {
        String base = token.split(":", 2)[0].toLowerCase(Locale.ROOT);
        return switch (base) {
            case "idle" -> MachineState.IDLE;
            case "run" -> MachineState.RUN;
            case "hold" -> MachineState.HOLD;
            case "alarm" -> MachineState.ALARM;
            case "jog" -> MachineState.JOG;
            case "home" -> MachineState.HOME;
            case "check" -> MachineState.CHECK;
            case "door" -> MachineState.DOOR;
            case "sleep" -> MachineState.SLEEP;
            case "" -> MachineState.UNKNOWN;
            default -> MachineState.OTHER;
        };
    }

    private static double[] parseXY(String s) {
        try {
            String[] parts = s.split(",");
            return new double[] { Double.parseDouble(parts[0]), Double.parseDouble(parts[1]) };
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            return null;
        }
    }

}
