package org.trostheide.gantry.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.trostheide.gantry.model.ProcessorOutput;
import org.trostheide.gantry.model.command.DrawCommand;
import org.trostheide.gantry.pipeline.io.ProcessorOutputIO;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SvgImportCliTest {

    @TempDir
    Path tmp;

    @Test
    void fallbackRefillUsesTwoSwirlsAndConfiguredMachineDepth() throws Exception {
        var config = new CliBatchConfig();
        config.gcode.penMode = "zaxis";
        config.gcode.zDown = -2;
        var station = new CliBatchConfig.Station();
        station.zDown = -8;
        station.x = 5;
        station.y = 6;
        station.dwellMs = 321;
        config.stations.put("default_station", station);
        var layer = new org.trostheide.gantry.model.Layer("ink", "missing", null, 0, "dip_swirl",
                java.util.List.of(new org.trostheide.gantry.model.command.RefillCommand(1, "missing")));
        var dest = tmp.resolve("water.gcode");
        CliGcodeExporter.export(new ProcessorOutput(null, java.util.List.of(layer)), config, dest.toFile());
        var lines = Files.readAllLines(dest);
        assertEquals(2, lines.stream().filter("G4 P0.321"::equals).count());
        assertEquals(2, lines.stream().filter(line -> line.startsWith("G1 Z-2.00 ")).count());
        assertEquals(4, lines.stream().filter(line -> line.startsWith("G1 X7.000 Y6.000 ")).count());
        assertTrue(lines.stream().noneMatch(line -> line.startsWith("G1 Z-8.")));

        // Failure after the temporary file has been opened must preserve an earlier export.
        config.gcode.penMode = null;
        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () ->
                CliGcodeExporter.export(new ProcessorOutput(null, java.util.List.of(layer)), config, dest.toFile()));
        assertEquals(lines, Files.readAllLines(dest));
    }

    @Test
    void helpDoesNotRequireInputOrOutput() {
        SvgImportCli.main(new String[] {"--help"});
    }

    @Test
    void passesRepeatsImportedStrokesAndUpdatesMetadata() throws Exception {
        Path input = writeSvg("""
                <path d="M10,10 L90,10" fill="none" stroke="#000000"/>
                <path d="M10,30 L90,30" fill="none" stroke="#000000"/>
                """);
        Path singleFile = tmp.resolve("single.json");
        Path tripleFile = tmp.resolve("triple.json");

        SvgImportCli.main(new String[] {"-i", input.toString(), "-o", singleFile.toString()});
        SvgImportCli.main(new String[] {
                "-i", input.toString(), "-o", tripleFile.toString(), "--passes", "3"});

        ProcessorOutput single = ProcessorOutputIO.load(singleFile.toFile());
        ProcessorOutput triple = ProcessorOutputIO.load(tripleFile.toFile());
        int singleDraws = drawCount(single);
        int tripleDraws = drawCount(triple);

        assertTrue(singleDraws > 0, "fixture should import at least one stroke");
        assertEquals(singleDraws * 3, tripleDraws);
        assertEquals(commandCount(triple), triple.metadata().totalCommands());
    }

    @Test
    void styleAppliesPerColorHatchOverride() throws Exception {
        Path input = writeSvg("""
                <rect x="10" y="10" width="80" height="80" fill="#ff0000"/>
                """);
        Path linearFile = tmp.resolve("linear.json");
        Path overrideFile = tmp.resolve("override.json");

        SvgImportCli.main(new String[] {
                "-i", input.toString(), "-o", linearFile.toString(),
                "--toolbox", "--hatch", "--pattern", "linear", "--hatch-gap", "20"});
        SvgImportCli.main(new String[] {
                "-i", input.toString(), "-o", overrideFile.toString(),
                "--toolbox", "--hatch", "--pattern", "linear", "--hatch-gap", "20",
                "--style", "#ff0000:0:20:cross"});

        int linearDraws = drawCount(ProcessorOutputIO.load(linearFile.toFile()));
        int overrideDraws = drawCount(ProcessorOutputIO.load(overrideFile.toFile()));

        assertTrue(linearDraws > 0, "global linear hatch should produce strokes");
        assertTrue(overrideDraws > linearDraws,
                "red cross-hatch override should produce more strokes than global linear hatch");
    }

    @Test
    void handdrawnRoughensPrimitiveGeometry() throws Exception {
        Path input = writeSvg("<line x1=\"10\" y1=\"50\" x2=\"90\" y2=\"50\" stroke=\"#000000\"/>");
        Path plainFile = tmp.resolve("plain-line.json");
        Path handdrawnFile = tmp.resolve("handdrawn-line.json");

        SvgImportCli.main(new String[] {"-i", input.toString(), "-o", plainFile.toString()});
        SvgImportCli.main(new String[] {
                "-i", input.toString(), "-o", handdrawnFile.toString(),
                "--toolbox", "--handdrawn", "--handdrawn-magnitude", "3",
                "--handdrawn-segment", "4", "--handdrawn-wavelength", "20",
                "--handdrawn-seed", "42"});

        DrawCommand plain = firstDraw(ProcessorOutputIO.load(plainFile.toFile()));
        DrawCommand handdrawn = firstDraw(ProcessorOutputIO.load(handdrawnFile.toFile()));

        assertTrue(handdrawn.points.size() > plain.points.size() * 4,
                "hand-drawn CLI processing should resample a primitive line");
        assertTrue(handdrawn.points.stream().anyMatch(point -> Math.abs(point.y() - 50.0) > 0.05),
                "hand-drawn CLI processing should move interior points off the original line");
    }

    @Test
    void batchConfigMapsStationsAndWritesGcode() throws Exception {
        Path input = writeSvg("<path d=\"M10,10 L90,10\" fill=\"none\" stroke=\"#ff0000\"/>");
        Path output = tmp.resolve("batch.json");
        Path gcode = tmp.resolve("batch.gcode");
        Path config = tmp.resolve("batch-config.json");
        Files.writeString(config, """
                {"gcode":{"penMode":"m3m5","feedRateTravel":2000,"feedRateDraw":1000},
                 "stations":{"red-pot":{"x":5,"y":6,"zDown":0,"color":"#ff0000"}}}
                """);

        SvgImportCli.main(new String[] {"-i", input.toString(), "-o", output.toString(),
                "--config", config.toString(), "--map-stations", "--optimize-reorder",
                "--gcode", gcode.toString()});

        ProcessorOutput result = ProcessorOutputIO.load(output.toFile());
        assertEquals("red-pot", result.layers().get(0).stationId());
        assertTrue(Files.readString(gcode).contains("G1"));
    }

    @Test
    void metricsSidecarSummarizesPlotterCostForHeadlessImageArtValidation() throws Exception {
        Path input = writeSvg("""
                <path d=\"M10,10 L90,10\" fill=\"none\" stroke=\"#000000\"/>
                <path d=\"M10,30 L90,30\" fill=\"none\" stroke=\"#000000\"/>
                """);
        Path output = tmp.resolve("metrics.json");
        Path metrics = tmp.resolve("metrics-sidecar.json");

        SvgImportCli.main(new String[] {
                "-i", input.toString(), "-o", output.toString(), "--metrics", metrics.toString()});

        JsonNode report = new ObjectMapper().readTree(Files.readString(metrics));
        assertEquals(output.getFileName().toString(), report.get("commandFile").asText());
        assertTrue(report.get("layers").asInt() >= 1);
        assertTrue(report.get("commands").asInt() >= 2);
        assertTrue(report.get("strokes").asInt() >= 2);
        assertTrue(report.get("points").asInt() >= 4);
        assertTrue(report.get("drawDistanceMm").asDouble() > 100.0);
        assertTrue(report.get("travelDistanceMm").asDouble() > 0.0);
        assertTrue(report.get("travelRatio").asDouble() > 0.0);
        assertTrue(report.get("tinySegments").asInt() >= 0);
        assertEquals(10.0, report.at("/bounds/minX").asDouble(), 0.01);
    }

    @Test
    void metricsSidecarIncludesPlotTimeEstimateWhenBatchConfigIsProvided() throws Exception {
        Path input = writeSvg("""
                <path d=\"M10,10 L90,10\" fill=\"none\" stroke=\"#000000\"/>
                <path d=\"M10,30 L90,30\" fill=\"none\" stroke=\"#000000\"/>
                """);
        Path output = tmp.resolve("estimate.json");
        Path metrics = tmp.resolve("estimate.metrics.json");
        Path config = tmp.resolve("estimate-config.json");
        Files.writeString(config, """
                {"gcode":{"feedRateTravel":2400,"feedRateDraw":1200,"penDownDelayMillis":100}}
                """);

        SvgImportCli.main(new String[] {
                "-i", input.toString(), "-o", output.toString(),
                "--config", config.toString(), "--metrics", metrics.toString()});

        JsonNode report = new ObjectMapper().readTree(Files.readString(metrics));
        assertEquals(1200, report.at("/plotTime/feedRateDraw").asInt());
        assertEquals(2400, report.at("/plotTime/feedRateTravel").asInt());
        assertTrue(report.at("/plotTime/estimatedSeconds").asDouble() > 0.0);
        assertTrue(report.at("/plotTime/formatted").asText().matches("\\d+:\\d{2}"));
    }

    @Test
    void metricsSidecarFlagsPlottabilityWarnings() throws Exception {
        Path input = writeSvg("""
                <path d=\"M10,10 L10.2,10\" fill=\"none\" stroke=\"#000000\"/>
                <path d=\"M90,90 L90.2,90\" fill=\"none\" stroke=\"#000000\"/>
                """);
        Path output = tmp.resolve("warnings.json");
        Path metrics = tmp.resolve("warnings.metrics.json");

        SvgImportCli.main(new String[] {
                "-i", input.toString(), "-o", output.toString(), "--metrics", metrics.toString()});

        JsonNode warnings = new ObjectMapper().readTree(Files.readString(metrics)).get("warnings");
        assertTrue(warnings.isArray(), "warnings should be machine-readable review codes");
        assertTrue(hasWarning(warnings, "HIGH_TRAVEL_RATIO"), "scattered tiny strokes should flag high pen-up travel");
        assertTrue(hasWarning(warnings, "TINY_SEGMENTS"), "sub-0.5mm drawn segments should be explicit");
        JsonNode travelWarning = warning(warnings, "HIGH_TRAVEL_RATIO");
        assertTrue(travelWarning.get("value").asDouble() > 0.9, "warning should expose the measured ratio");
        assertEquals(0.5, travelWarning.get("threshold").asDouble(), 0.001);
    }

    @Test
    void stationMappingExcludesAnExplicitRinseCupEvenWhenItsColorIsTheClosest() throws Exception {
        Path input = writeSvg("<path d=\"M10,10 L90,10\" fill=\"none\" stroke=\"#ff0000\"/>");
        Path output = tmp.resolve("mapped-paint.json"), config = tmp.resolve("palette.json");
        Files.writeString(config, """
                {"stations":{
                  "cleaning-cup":{"color":"#ff0000","behavior":"rinse"},
                  "paint":{"color":"#ee0000","behavior":"simple_dip"}}}
                """);
        SvgImportCli.main(new String[] {"-i",input.toString(),"-o",output.toString(),
                "--config",config.toString(),"--map-stations","--max-dist","10"});
        ProcessorOutput result = ProcessorOutputIO.load(output.toFile());
        assertTrue(result.layers().stream().allMatch(layer -> layer.stationId().equals("paint")));
        var refills = result.layers().stream().flatMap(layer -> layer.commands().stream())
                .filter(org.trostheide.gantry.model.command.RefillCommand.class::isInstance)
                .map(org.trostheide.gantry.model.command.RefillCommand.class::cast).toList();
        assertTrue(!refills.isEmpty());
        assertTrue(refills.stream().allMatch(refill -> refill.stationId.equals("paint")));
    }

    private Path writeSvg(String body) throws Exception {
        Path input = tmp.resolve("input-" + System.nanoTime() + ".svg");
        Files.writeString(input, """
                <svg xmlns="http://www.w3.org/2000/svg" width="100" height="100" viewBox="0 0 100 100">
                """ + body + "</svg>\n");
        return input;
    }

    private static int drawCount(ProcessorOutput output) {
        return (int) output.layers().stream()
                .flatMap(layer -> layer.commands().stream())
                .filter(DrawCommand.class::isInstance)
                .count();
    }

    private static int commandCount(ProcessorOutput output) {
        return output.layers().stream().mapToInt(layer -> layer.commands().size()).sum();
    }

    private static boolean hasWarning(JsonNode warnings, String code) {
        return warning(warnings, code) != null;
    }

    private static JsonNode warning(JsonNode warnings, String code) {
        for (JsonNode warning : warnings) {
            if (code.equals(warning.get("code").asText())) {
                return warning;
            }
        }
        return null;
    }

    private static DrawCommand firstDraw(ProcessorOutput output) {
        return output.layers().stream()
                .flatMap(layer -> layer.commands().stream())
                .filter(DrawCommand.class::isInstance)
                .map(DrawCommand.class::cast)
                .findFirst()
                .orElseThrow();
    }
}
