package org.trostheide.gantry.app.session;

import org.junit.jupiter.api.Test;
import org.trostheide.gantry.model.Bounds;
import org.trostheide.gantry.model.Layer;
import org.trostheide.gantry.model.Metadata;
import org.trostheide.gantry.model.Point;
import org.trostheide.gantry.model.ProcessorOutput;
import org.trostheide.gantry.model.command.DrawCommand;
import org.trostheide.gantry.model.command.MoveCommand;
import org.trostheide.gantry.pipeline.svgimport.SvgImportOptions;
import org.trostheide.gantry.svgtoolbox.Config;

import java.io.File;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentSessionTest {

    @Test void appendAndReprocessPreserveExcludedLayersAndPenWidths() {
        DocumentSession session=new DocumentSession();
        session.replace(output("one","two","three"));
        session.selectLayers(List.of(0,2));
        session.setPenWidthsMm(List.of(.2,.5,.8));
        String original=session.artworks().get(0).id();
        session.appendArtwork(output("added"),"addition");
        assertEquals(List.of(0,2,3),session.selectedLayerIndices());
        assertEquals(List.of(.2,.5,.8,.3),session.penWidthsMm());
        session.replaceArtwork(original,output("three","two","one"),null,null,null);
        assertEquals(List.of(0,2,3),session.selectedLayerIndices());
        assertEquals(List.of(.8,.5,.2,.3),session.penWidthsMm());
        session.undo();
        assertEquals(List.of(.2,.5,.8,.3),session.penWidthsMm());
        session.undo();
        assertEquals(List.of(0,2),session.selectedLayerIndices());
        assertEquals(List.of(.2,.5,.8),session.penWidthsMm());
    }

    @Test void unmatchedReprocessedLayersRequireExplicitInclusion() {
        DocumentSession session=new DocumentSession();session.replace(output("original"));
        session.replaceArtwork(session.artworks().get(0).id(),output("unknown"),null,null,null);
        assertTrue(session.hasAmbiguousLayerMapping());
        assertTrue(session.selectedLayerIndices().isEmpty());
    }

    @Test void penPropertiesUndoAndRedoTogetherWithTheDocument() {
        DocumentSession session=new DocumentSession();session.replace(output("pen"));
        session.snapshotForUndo();session.setPenWidthsMm(List.of(.8));
        session.undo();assertEquals(List.of(.3),session.penWidthsMm());
        session.redo();assertEquals(List.of(.8),session.penWidthsMm());
    }

    @Test void sharedNamedPenUpdatesAllAssignedLayersAndSurvivesUndo() {
        DocumentSession session = new DocumentSession();
        session.replace(output("outline", "details"));
        String sharedId = session.penLibrary().penForLayer(0).id();
        session.assignPen(1, sharedId);
        session.editPen(new PenLibrary.Pen(sharedId, "Blue fineliner", "#2244cc", .45));

        assertEquals(List.of(.45, .45), session.penWidthsMm());
        assertEquals(List.of("#2244cc", "#2244cc"),
                session.selectedOutput().layers().stream().map(Layer::color).toList());
        assertEquals(List.of("outline", "details"),
                session.currentOutput().layers().stream().map(Layer::id).toList());
        session.undo();
        assertEquals(List.of(.3, .3), session.penWidthsMm());
        session.undo();
        assertFalse(session.penLibrary().layerPenIds().get(0).equals(session.penLibrary().layerPenIds().get(1)));
        session.redo();
        assertEquals(sharedId, session.penLibrary().penForLayer(1).id());
    }

    @Test void bulkPenAssignmentIsOneUndoStep() {
        DocumentSession session = new DocumentSession();
        session.replace(output("outline", "details", "text", "border"));
        PenLibrary original = session.penLibrary();
        String pen = original.penForLayer(0).id();
        session.assignPen(List.of(1, 3), pen);
        assertEquals(List.of(pen, pen, original.penForLayer(2).id(), pen), session.penLibrary().layerPenIds());
        session.undo();
        assertEquals(original, session.penLibrary());
    }

    @Test void namedPenAssignmentSurvivesAppendAndMatchedReprocessing() {
        DocumentSession session = new DocumentSession();
        session.replace(output("outline", "details"));
        String sharedId = session.penLibrary().penForLayer(0).id();
        session.assignPen(1, sharedId);
        String artworkId = session.artworks().get(0).id();
        session.appendArtwork(output("accent"), "accent.svg");
        assertEquals(sharedId, session.penLibrary().penForLayer(1).id());
        assertFalse(sharedId.equals(session.penLibrary().penForLayer(2).id()));
        session.replaceArtwork(artworkId, output("details", "outline"), null, null, null);
        assertEquals(sharedId, session.penLibrary().penForLayer(0).id());
        assertEquals(sharedId, session.penLibrary().penForLayer(1).id());
    }

    @Test
    void replacementSelectsEveryLayerAndClearsUndo() {
        DocumentSession session = new DocumentSession();
        session.replace(output("old"));
        session.snapshotForUndo();

        ProcessorOutput replacement = output("one", "two", "three");
        session.replace(replacement);

        assertSame(replacement, session.currentOutput());
        assertEquals(List.of(0, 1, 2), session.selectedLayerIndices());
        assertFalse(session.canUndo());
        assertFalse(session.canRedo());
    }

    @Test
    void selectedOutputKeepsMetadataAndRequestedLayerOrder() {
        DocumentSession session = new DocumentSession();
        ProcessorOutput original = output("one", "two", "three");
        session.replace(original);
        session.selectLayers(List.of(2, 0, 2, -1, 99));

        ProcessorOutput selected = session.selectedOutput();

        assertSame(original.metadata(), selected.metadata());
        assertEquals(List.of("one", "three"), selected.layers().stream().map(Layer::id).toList());
        assertEquals(List.of(0, 2), session.selectedLayerIndices());
    }

    @Test
    void preparationAppliesSelectionThenOverlayThenMultipass() {
        DocumentSession session = new DocumentSession();
        session.replace(output("one", "two"));
        session.selectLayers(List.of(1));

        List<String> observedLayers = new ArrayList<>();
        ProcessorOutput prepared = session.prepareOutput(selected -> {
            observedLayers.addAll(selected.layers().stream().map(Layer::id).toList());
            return selected;
        }, 2);

        assertEquals(List.of("two"), observedLayers);
        assertEquals(4, prepared.layers().get(0).commands().size());
    }

    @Test
    void undoAndRedoWalkMultiLevelHistory() {
        DocumentSession session = new DocumentSession();
        ProcessorOutput original = output("original");
        session.replace(original);
        session.snapshotForUndo();
        session.update(output("edited"));

        ProcessorOutput firstEdit = output("edited");
        session.update(firstEdit);
        session.snapshotForUndo();
        ProcessorOutput secondEdit = output("edited-again");
        session.update(secondEdit);

        assertSame(firstEdit, session.undo());
        assertSame(original, session.undo());
        assertSame(original, session.currentOutput());
        assertFalse(session.canUndo());
        assertNull(session.undo());
        assertSame(firstEdit, session.redo());
        assertSame(secondEdit, session.redo());
        assertFalse(session.canRedo());
    }

    @Test
    void editRetainsSourceAndOnlyDropsSelectionsMissingFromNewModel() {
        DocumentSession session = new DocumentSession();
        File source = new File("drawing.svg");
        session.replace(output("one", "two", "three"));
        session.recordSvgSource(source, SvgImportOptions.defaults());
        session.selectLayers(List.of(1, 2));

        session.update(output("one", "two"));

        assertEquals(List.of(1), session.selectedLayerIndices());
        assertEquals(source, session.sourceSvg());
    }

    @Test
    void sourceProvenanceIsDefensivelyStoredAndClearedWithDocument() {
        DocumentSession session = new DocumentSession();
        File svg = new File("drawing.svg");
        File image = new File("drawing.png");
        List<String> args = new ArrayList<>(List.of("--strategy", "bezier"));
        SvgImportOptions options = SvgImportOptions.defaults();

        session.recordSvgSource(svg, options);
        session.recordImageSource(image, args);
        args.add("--changed-after-recording");

        assertEquals(svg, session.sourceSvg());
        assertEquals(options, session.sourceSvgOptions());
        assertEquals(image, session.sourceImage());
        assertEquals(List.of("--strategy", "bezier"), session.vectorizeArgs());

        session.clear();
        assertNull(session.currentOutput());
        assertNull(session.sourceSvg());
        assertNull(session.sourceImage());
        assertTrue(session.vectorizeArgs().isEmpty());
    }

    @Test
    void undoAndRedoKeepProcessingRecipeMatchedToArtwork() {
        DocumentSession session=new DocumentSession();
        ProcessingRecipe originalRecipe=ProcessingRecipe.fromConfig(new Config.Builder().handdrawn(true).handdrawnSeed(1).build());
        ProcessingRecipe editedRecipe=ProcessingRecipe.fromConfig(new Config.Builder().enableHatching(true).build());
        session.replace(output("original"));session.recordSvgSource(new File("drawing.svg"),SvgImportOptions.defaults(),originalRecipe);
        session.snapshotForUndo();session.update(output("processed"));session.recordSvgSource(new File("drawing.svg"),SvgImportOptions.defaults(),editedRecipe);
        session.undo();assertEquals(originalRecipe,session.processingRecipe());
        session.redo();assertEquals(editedRecipe,session.processingRecipe());
    }

    @Test void appendUndoRestoresSourceForReprocessing() {
        DocumentSession session = new DocumentSession();
        session.replace(output("original"));
        File source = new File("source.svg");
        session.recordSvgSource(source, SvgImportOptions.defaults());
        session.appendArtwork(output("addition"), "additional.svg");
        session.undo();
        assertEquals(source, session.sourceSvg());
        session.redo();
        assertNull(session.sourceSvg());
    }

    private static ProcessorOutput output(String... layerIds) {
        Metadata metadata = new Metadata("test", Instant.EPOCH, "station", "mm", 0, Bounds.empty());
        List<Layer> layers = new ArrayList<>();
        int id = 1;
        for (String layerId : layerIds) {
            layers.add(new Layer(layerId, "station", List.of(
                    new MoveCommand(id++, 1, 1),
                    new DrawCommand(id++, List.of(new Point(2, 2))))));
        }
        return new ProcessorOutput(metadata, layers);
    }
}
