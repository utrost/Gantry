package org.trostheide.gantry.app.session;

import org.trostheide.gantry.model.Bounds;
import org.trostheide.gantry.model.Layer;
import org.trostheide.gantry.model.Metadata;
import org.trostheide.gantry.model.Point;
import org.trostheide.gantry.model.ProcessorOutput;
import org.trostheide.gantry.model.command.Command;
import org.trostheide.gantry.model.command.DrawCommand;
import org.trostheide.gantry.model.command.MoveCommand;
import org.trostheide.gantry.model.command.RefillCommand;
import org.trostheide.gantry.pipeline.optimize.MultipassStage;
import org.trostheide.gantry.pipeline.svgimport.SvgImportOptions;

import java.io.File;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Swing-free state for the drawing currently open in Gantry.
 *
 * <p>The session is the authoritative owner of the command model, layer selection, source
 * provenance, and bounded undo/redo history. It deliberately performs no file I/O and knows
 * nothing about preview widgets or plotter backends.</p>
 */
public final class DocumentSession {

    private ProcessorOutput currentOutput;
    private List<Integer> selectedLayerIndices = List.of();
    private static final int HISTORY_LIMIT = 100;
    private final ArrayDeque<HistoryState> undoHistory = new ArrayDeque<>();
    private final ArrayDeque<HistoryState> redoHistory = new ArrayDeque<>();
    private boolean dirty;
    private List<Double> penWidthsMm = List.of();
    private PenLibrary penLibrary = new PenLibrary(List.of(), List.of());
    private boolean ambiguousLayerMapping;
    private GantryProject.Placement placement = GantryProject.Placement.identity();
    private File sourceSvg;
    private SvgImportOptions sourceSvgOptions;
    private ProcessingRecipe processingRecipe;
    private File sourceImage;
    private List<String> vectorizeArgs = List.of();
    private List<CompositionArtwork> artworks = List.of();

    public ProcessorOutput currentOutput() {
        return currentOutput;
    }

    public List<CompositionArtwork> artworks() {
        return artworks;
    }

    /** Replaces the document, selects every layer, and starts a new undo history. */
    public void replace(ProcessorOutput output) {
        currentOutput = output;
        penWidthsMm = defaultWidths(output);
        penLibrary = PenLibrary.fromLegacy(output, penWidthsMm);
        ambiguousLayerMapping = false;
        placement = GantryProject.Placement.identity();
        undoHistory.clear();
        redoHistory.clear();
        selectedLayerIndices = allLayerIndices(output);
        artworks = output == null ? List.of() : List.of(artwork("artwork-1", labelFor(output), null,
                selectedLayerIndices, output.metadata().bounds(), null, null, null));
        dirty = true;
    }

    /** Replaces the model while retaining the existing source and undo state. */
    public void update(ProcessorOutput output) {
        currentOutput = Objects.requireNonNull(output, "output");
        penLibrary = penLibrary.forOutput(output, penWidthsMm);
        penWidthsMm = penLibrary.widths();
        selectedLayerIndices = selectedLayerIndices.stream()
                .filter(index -> index >= 0 && index < output.layers().size())
                .toList();
        artworks = refreshArtworkBounds(artworks, currentOutput);
        dirty = true;
    }

    /**
     * Appends another imported artwork to the current document as additional layers.
     *
     * <p>The appended artwork is placed to the right of the current drawing with a small gap,
     * layer names are made unique, and command ids are remapped so canvas editing remains
     * unambiguous. Appending is undoable like any other document edit.</p>
     */
    public void appendArtwork(ProcessorOutput addition, String label) {
        appendArtwork(addition, label, null, null, null);
    }

    public void appendArtwork(ProcessorOutput addition, String label, File sourceFile,
            SvgImportOptions importOptions, ProcessingRecipe recipe) {
        Objects.requireNonNull(addition, "addition");
        if (currentOutput == null) {
            replace(addition);
            clearSource();
            if (sourceFile != null && importOptions != null) recordSvgSource(sourceFile, importOptions, recipe);
            if (label != null && !label.isBlank()) artworks = List.of(artworks.get(0).withLabel(label));
            return;
        }
        snapshotForUndo();
        int firstNewLayer = currentOutput.layers().size();
        currentOutput = compose(currentOutput, addition, label == null || label.isBlank()
                ? addition.metadata().source() : label);
        List<Integer> included = new ArrayList<>(selectedLayerIndices);
        included.addAll(indices(firstNewLayer, currentOutput.layers().size()));
        selectedLayerIndices = List.copyOf(included);
        List<Double> widths = new ArrayList<>(penWidthsMm);
        widths.addAll(defaultWidths(addition));
        penWidthsMm = List.copyOf(widths);
        penLibrary = penLibrary.append(currentOutput.layers());
        List<CompositionArtwork> nextArtworks = new ArrayList<>(artworks.isEmpty() && firstNewLayer > 0
                ? List.of(artwork("artwork-1", labelFor(currentOutput), null,
                        indices(0, firstNewLayer), currentOutput.metadata().bounds(),
                        null, null, null))
                : artworks);
        List<Integer> addedLayers = indices(firstNewLayer, currentOutput.layers().size());
        Bounds addedBounds = boundsForLayers(currentOutput, addedLayers);
        nextArtworks.add(artwork("artwork-" + (nextArtworks.size() + 1),
                label == null || label.isBlank() ? addition.metadata().source() : label,
                sourceFile == null ? null : sourceFile.getAbsolutePath(), addedLayers, addedBounds,
                null, importOptions, recipe));
        artworks = List.copyOf(nextArtworks);
        dirty = true;
        clearSource();
    }

    public void appendQuickArtwork(QuickArtwork spec) {
        ProcessorOutput output = QuickArtworkGenerator.generate(spec);
        boolean initiallyEmpty = currentOutput == null;
        appendArtwork(output, output.metadata().source());
        if (initiallyEmpty) {
            // Keep an editable empty document as the undo root, so the first addition is undoable.
            Metadata metadata = output.metadata();
            ProcessorOutput empty = new ProcessorOutput(new Metadata("Empty drawing", metadata.generatedAt(),
                    metadata.stationId(), metadata.units(), 0, Bounds.empty()), List.of());
            undoHistory.addLast(new HistoryState(empty, List.of(), null, List.of(),
                    GantryProject.Placement.identity(), List.of(), new PenLibrary(List.of(), List.of()),
                    null, null, null, List.of()));
        }
        List<CompositionArtwork> next = new ArrayList<>(artworks);
        int last = next.size() - 1;
        next.set(last, next.get(last).withQuickArtwork(spec));
        artworks = List.copyOf(next);
    }

    public void editQuickArtwork(String artworkId, QuickArtwork spec) {
        CompositionArtwork existing = artworks.stream().filter(a -> a.id().equals(artworkId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown artwork"));
        if (existing.quickArtwork() == null) throw new IllegalArgumentException("Artwork is not a quick drawing");
        replaceArtwork(artworkId, QuickArtworkGenerator.generate(spec), null, null, null);
        List<CompositionArtwork> next = new ArrayList<>(artworks);
        for (int i = 0; i < next.size(); i++) {
            if (next.get(i).id().equals(artworkId)) next.set(i, next.get(i).withQuickArtwork(spec));
        }
        artworks = List.copyOf(next);
    }

    public void transformArtwork(String artworkId, CompositionArtwork.Transform transform) {
        Objects.requireNonNull(artworkId, "artworkId");
        Objects.requireNonNull(transform, "transform");
        if (currentOutput == null) return;
        int artworkIndex = indexOfArtwork(artworkId);
        if (artworkIndex < 0) return;
        CompositionArtwork target = artworks.get(artworkIndex);
        snapshotForUndo();
        List<Layer> layers = new ArrayList<>(currentOutput.layers());
        for (int layerIndex : target.layerIndices()) {
            if (layerIndex < 0 || layerIndex >= layers.size()) continue;
            Layer layer = layers.get(layerIndex);
            layers.set(layerIndex, new Layer(layer.id(), layer.stationId(), layer.color(), layer.maxDrawDistance(), layer.dipBehavior(), layer.commands().stream()
                    .map(command -> transformCommand(command, target.originalBounds(), target.transform(), transform))
                    .toList()));
        }
        Metadata metadata = currentOutput.metadata();
        currentOutput = new ProcessorOutput(new Metadata(metadata.source(), metadata.generatedAt(), metadata.stationId(),
                metadata.units(), layers.stream().mapToInt(layer -> layer.commands().size()).sum(), boundsForLayers(layers)),
                List.copyOf(layers));
        Bounds nextBounds = boundsForLayers(currentOutput, target.layerIndices());
        List<CompositionArtwork> nextArtworks = new ArrayList<>(artworks);
        nextArtworks.set(artworkIndex, target.withBoundsAndTransform(nextBounds, transform));
        artworks = List.copyOf(nextArtworks);
        dirty = true;
    }

    public void replaceArtwork(String artworkId, ProcessorOutput replacement, String sourcePath,
            SvgImportOptions importOptions, ProcessingRecipe recipe) {
        Objects.requireNonNull(artworkId, "artworkId");
        Objects.requireNonNull(replacement, "replacement");
        if (currentOutput == null) return;
        int artworkIndex = indexOfArtwork(artworkId);
        if (artworkIndex < 0) return;
        CompositionArtwork target = artworks.get(artworkIndex);
        List<Integer> oldIndices = target.layerIndices().stream().sorted().toList();
        if (oldIndices.isEmpty()) return;
        int insertAt = oldIndices.get(0);
        snapshotForUndo();

        List<Layer> oldLayers = currentOutput.layers();
        List<Integer> oldSelection = selectedLayerIndices;
        List<Double> oldWidths = penWidthsMm;
        Set<Integer> replacing = Set.copyOf(oldIndices);
        List<Layer> layers = new ArrayList<>();
        for (int i = 0; i < currentOutput.layers().size(); i++) {
            if (!replacing.contains(i)) layers.add(currentOutput.layers().get(i));
        }
        int nextId = maxCommandId(layers) + 1;
        List<Layer> replacementLayers = transformedReplacementLayers(replacement, labelFor(replacement),
                target.transform(), nextId, layers);
        layers.addAll(insertAt, replacementLayers);

        List<Integer> replacementIndices = indices(insertAt, insertAt + replacementLayers.size());
        Bounds replacementBounds = boundsForLayers(layers.subList(insertAt, insertAt + replacementLayers.size()));
        Bounds originalBounds = replacement.metadata().bounds();
        List<CompositionArtwork> nextArtworks = new ArrayList<>();
        int delta = replacementLayers.size() - oldIndices.size();
        for (int i = 0; i < artworks.size(); i++) {
            CompositionArtwork artwork = artworks.get(i);
            if (i == artworkIndex) {
                nextArtworks.add(new CompositionArtwork(artwork.id(), labelFor(replacement), sourcePath,
                        replacementIndices, originalBounds, replacementBounds, artwork.transform(),
                        importOptions, recipe));
            } else {
                nextArtworks.add(artwork.withLayerIndices(shiftLayerIndices(artwork.layerIndices(), insertAt,
                        oldIndices.get(oldIndices.size() - 1), delta)));
            }
        }
        Metadata metadata = currentOutput.metadata();
        currentOutput = new ProcessorOutput(new Metadata(joinSources(null, metadata.source()), metadata.generatedAt(),
                metadata.stationId(), metadata.units(), layers.stream().mapToInt(layer -> layer.commands().size()).sum(),
                boundsForLayers(layers)), List.copyOf(layers));
        artworks = List.copyOf(nextArtworks);
        List<Integer> included = new ArrayList<>();
        List<Double> widths = new ArrayList<>();
        List<Integer> penMapping = new ArrayList<>();
        ambiguousLayerMapping = false;
        List<Integer> retained = indices(0, oldLayers.size()).stream().filter(i -> !replacing.contains(i)).toList();
        for (int i = 0; i < layers.size(); i++) {
            int oldIndex;
            if (i >= insertAt && i < insertAt + replacementLayers.size()) {
                Layer incoming = replacement.layers().get(i - insertAt);
                List<Integer> matches = oldIndices.stream().filter(j -> sameLayerIdentity(oldLayers.get(j), incoming)).toList();
                oldIndex = matches.size() == 1 ? matches.get(0) : -1;
                // A mapping must be unique in both directions. Two incoming layers must not
                // silently inherit one included layer's pen settings and plot eligibility.
                if (oldIndex >= 0) {
                    Layer previous = oldLayers.get(oldIndex);
                    if (replacement.layers().stream().filter(layer -> sameLayerIdentity(previous, layer)).count() != 1)
                        oldIndex = -1;
                }
                if (oldIndex < 0) ambiguousLayerMapping = true;
                else {
                    Layer previous = oldLayers.get(oldIndex);
                    Layer configured = org.trostheide.gantry.watercolor.LayerRefillPlanner.configure(
                            layers.get(i), previous.stationId(), previous.maxDrawDistance(), previous.dipBehavior());
                    int commandId = maxCommandId(layers) + 1;
                    List<Command> commands = new ArrayList<>();
                    for (Command command : configured.commands()) commands.add(renumber(command, commandId++));
                    layers.set(i, configured.withCommands(commands));
                }
            } else {
                oldIndex = retained.get(i < insertAt ? i : i - replacementLayers.size());
            }
            if (oldIndex >= 0 && oldSelection.contains(oldIndex)) included.add(i);
            widths.add(oldIndex >= 0 && oldIndex < oldWidths.size() ? oldWidths.get(oldIndex) : .3);
            penMapping.add(oldIndex);
        }
        currentOutput = new ProcessorOutput(new Metadata(metadata.source(), metadata.generatedAt(),
                metadata.stationId(), metadata.units(), layers.stream().mapToInt(layer -> layer.commands().size()).sum(),
                boundsForLayers(layers)), List.copyOf(layers));
        selectedLayerIndices = List.copyOf(included);
        penLibrary = penLibrary.remap(penMapping, currentOutput.layers());
        penWidthsMm = penLibrary.widths();
        dirty = true;
        clearSource();
    }

    public void renameArtwork(String artworkId, String label) {
        Objects.requireNonNull(artworkId, "artworkId");
        int artworkIndex = indexOfArtwork(artworkId);
        if (artworkIndex < 0 || label == null || label.isBlank()) return;
        snapshotForUndo();
        List<CompositionArtwork> nextArtworks = new ArrayList<>(artworks);
        nextArtworks.set(artworkIndex, nextArtworks.get(artworkIndex).withLabel(label.trim()));
        artworks = List.copyOf(nextArtworks);
        dirty = true;
    }

    public void restoreArtworks(Collection<CompositionArtwork> restoredArtworks) {
        artworks = restoredArtworks == null ? List.of() : List.copyOf(restoredArtworks);
    }

    public void clear() {
        currentOutput = null;
        penWidthsMm = List.of();
        penLibrary = new PenLibrary(List.of(), List.of());
        selectedLayerIndices = List.of();
        undoHistory.clear();
        redoHistory.clear();
        dirty = false;
        artworks = List.of();
        clearSource();
    }

    public List<Integer> selectedLayerIndices() {
        return selectedLayerIndices;
    }

    public void selectLayers(Collection<Integer> indices) {
        if (currentOutput == null) {
            selectedLayerIndices = List.of();
            return;
        }
        selectedLayerIndices = indices.stream()
                .distinct()
                .filter(index -> index != null && index >= 0 && index < currentOutput.layers().size())
                .sorted()
                .toList();
    }

    public ProcessorOutput selectedOutput() {
        if (currentOutput == null) {
            return null;
        }
        List<Layer> kept = new ArrayList<>(selectedLayerIndices.size());
        for (int index : selectedLayerIndices) {
            Layer layer = currentOutput.layers().get(index);
            String color = penLibrary.penForLayer(index).color();
            kept.add(color == null || color.equals(layer.color()) ? layer
                    : new Layer(layer.id(), layer.stationId(), color, layer.maxDrawDistance(),
                            layer.dipBehavior(), layer.commands()));
        }
        return new ProcessorOutput(currentOutput.metadata(), kept);
    }

    /** Applies the same selection → overlay → multipass sequence used for plot and export. */
    public ProcessorOutput prepareOutput(UnaryOperator<ProcessorOutput> overlayBaker, int passes) {
        ProcessorOutput selected = selectedOutput();
        if (selected == null) {
            return null;
        }
        ProcessorOutput baked = Objects.requireNonNull(overlayBaker, "overlayBaker").apply(selected);
        return MultipassStage.apply(Objects.requireNonNull(baked, "overlayBaker result"), passes);
    }

    public PenLibrary penLibrary() { return penLibrary; }
    public void restorePenLibrary(PenLibrary library) {
        penLibrary = (library == null ? PenLibrary.fromLegacy(currentOutput, penWidthsMm) : library)
                .forOutput(currentOutput, penWidthsMm);
        penWidthsMm = penLibrary.widths();
    }
    public void editPen(PenLibrary.Pen pen) {
        if (penLibrary.pens().stream().noneMatch(existing -> existing.id().equals(pen.id())))
            throw new IllegalArgumentException("Unknown pen " + pen.id());
        snapshotForUndo();
        penLibrary = penLibrary.withPen(pen);
        penWidthsMm = penLibrary.widths();
        markDirty();
    }
    public void addPen(String name, String color, double widthMm) {
        snapshotForUndo();
        penLibrary = penLibrary.add(name, color, widthMm);
        markDirty();
    }
    public void assignPen(int layerIndex, String penId) {
        assignPen(List.of(layerIndex), penId);
    }

    public void assignPen(List<Integer> layerIndices, String penId) {
        PenLibrary updated = penLibrary.assign(layerIndices, penId);
        if (updated.equals(penLibrary)) return;
        snapshotForUndo();
        penLibrary = updated;
        penWidthsMm = penLibrary.widths();
        markDirty();
    }
    public List<Double> penWidthsMm() { return penWidthsMm; }
    public void setPenWidthsMm(List<Double> widths) {
        List<Double> normalized = new ArrayList<>();
        for (int i = 0; currentOutput != null && i < currentOutput.layers().size(); i++) {
            Double width = widths != null && i < widths.size() ? widths.get(i) : .3;
            normalized.add(width != null && Double.isFinite(width) && width > 0 ? width : .3);
        }
        penLibrary = penLibrary.withLayerWidths(normalized, penWidthsMm);
        penWidthsMm = penLibrary.widths();
    }
    public boolean hasAmbiguousLayerMapping() { return ambiguousLayerMapping; }
    private static List<Double> defaultWidths(ProcessorOutput output) {
        return output == null ? List.of() : output.layers().stream().map(layer -> .3).toList();
    }
    private static boolean sameLayerIdentity(Layer old, Layer incoming) {
        return (Objects.equals(old.id(), incoming.id()) || old.id().endsWith(" / " + incoming.id()))
                && Objects.equals(old.color(), incoming.color());
    }

    public GantryProject.Placement placement() { return placement; }
    public void setPlacement(GantryProject.Placement value) { placement=Objects.requireNonNull(value); }
    public void changePlacement(GantryProject.Placement value) {
        if(placement.equals(value))return;
        snapshotForUndo(); placement=value;markDirty();
    }

    public void snapshotForUndo() {
        if (currentOutput == null) return;
        undoHistory.addLast(new HistoryState(currentOutput, selectedLayerIndices, processingRecipe, artworks, placement, penWidthsMm, penLibrary, sourceSvg, sourceSvgOptions, sourceImage, vectorizeArgs));
        while (undoHistory.size() > HISTORY_LIMIT) undoHistory.removeFirst();
        redoHistory.clear();
    }

    public boolean canUndo() {
        return !undoHistory.isEmpty();
    }

    public boolean canRedo() { return !redoHistory.isEmpty(); }

    /** Restores and consumes the undo snapshot, or returns {@code null} when none exists. */
    public ProcessorOutput undo() {
        if (undoHistory.isEmpty()) {
            return null;
        }
        redoHistory.addLast(new HistoryState(currentOutput, selectedLayerIndices, processingRecipe, artworks, placement, penWidthsMm, penLibrary, sourceSvg, sourceSvgOptions, sourceImage, vectorizeArgs));
        return restore(undoHistory.removeLast());
    }

    public ProcessorOutput redo() {
        if (redoHistory.isEmpty()) return null;
        undoHistory.addLast(new HistoryState(currentOutput, selectedLayerIndices, processingRecipe, artworks, placement, penWidthsMm, penLibrary, sourceSvg, sourceSvgOptions, sourceImage, vectorizeArgs));
        return restore(redoHistory.removeLast());
    }

    public boolean isDirty() { return dirty; }
    public void markSaved() { dirty = false; }
    public void markDirty() { if (currentOutput != null) dirty = true; }

    /** Restores a persisted document and its selection as a clean new history root. */
    public void restore(ProcessorOutput output, Collection<Integer> selection) {
        restore(output, selection, List.of());
    }

    /** Restores a persisted composed document with addressable artwork metadata. */
    public void restore(ProcessorOutput output, Collection<Integer> selection, Collection<CompositionArtwork> restoredArtworks) {
        replace(Objects.requireNonNull(output, "output"));
        selectLayers(selection == null ? allLayerIndices(output) : selection);
        artworks = restoredArtworks == null || restoredArtworks.isEmpty()
                ? List.of(artwork("artwork-1", labelFor(output), null, allLayerIndices(output),
                        output.metadata().bounds(), null, null, null))
                : List.copyOf(restoredArtworks);
        dirty = false;
    }

    private ProcessorOutput restore(HistoryState state) {
        currentOutput = state.output();
        selectedLayerIndices = state.selection();
        processingRecipe = state.processingRecipe();
        artworks = state.artworks();
        placement = state.placement();
        penWidthsMm = state.penWidthsMm();
        penLibrary = state.penLibrary();
        sourceSvg = state.sourceSvg(); sourceSvgOptions = state.sourceSvgOptions();
        sourceImage = state.sourceImage(); vectorizeArgs = state.vectorizeArgs();
        dirty = true;
        return currentOutput;
    }

    private record HistoryState(ProcessorOutput output, List<Integer> selection, ProcessingRecipe processingRecipe,
                                List<CompositionArtwork> artworks, GantryProject.Placement placement, List<Double> penWidthsMm, PenLibrary penLibrary, File sourceSvg,
                                SvgImportOptions sourceSvgOptions, File sourceImage, List<String> vectorizeArgs) {
        HistoryState {
            selection = List.copyOf(selection);
            penWidthsMm = List.copyOf(penWidthsMm);
            vectorizeArgs = List.copyOf(vectorizeArgs);
            artworks = artworks == null ? List.of() : List.copyOf(artworks);
        }
    }

    public void recordSvgSource(File file, SvgImportOptions options) {
        recordSvgSource(file, options, null);
    }

    public void recordSvgSource(File file, SvgImportOptions options, ProcessingRecipe recipe) {
        sourceSvg = Objects.requireNonNull(file, "file");
        sourceSvgOptions = Objects.requireNonNull(options, "options");
        processingRecipe = recipe;
        if (!artworks.isEmpty()) {
            List<CompositionArtwork> next = new ArrayList<>(artworks);
            next.set(0, next.get(0).withSource(file.getAbsolutePath(), options, recipe));
            artworks = List.copyOf(next);
        }
    }

    public void recordImageSource(File file, List<String> args) {
        sourceImage = Objects.requireNonNull(file, "file");
        vectorizeArgs = List.copyOf(args);
    }

    public void clearSource() {
        sourceSvg = null;
        sourceSvgOptions = null;
        processingRecipe = null;
        sourceImage = null;
        vectorizeArgs = List.of();
    }

    public File sourceSvg() {
        return sourceSvg;
    }

    public SvgImportOptions sourceSvgOptions() {
        return sourceSvgOptions;
    }

    public ProcessingRecipe processingRecipe() { return processingRecipe; }

    public File sourceImage() {
        return sourceImage;
    }

    public List<String> vectorizeArgs() {
        return vectorizeArgs;
    }

    public void restoreSource(File svg, SvgImportOptions options, File image, List<String> args) {
        restoreSource(svg, options, image, args, null);
    }

    public void restoreSource(File svg, SvgImportOptions options, File image, List<String> args, ProcessingRecipe recipe) {
        sourceSvg = svg;
        sourceSvgOptions = options;
        processingRecipe = recipe;
        sourceImage = image;
        vectorizeArgs = args == null ? List.of() : List.copyOf(args);
    }

    private static CompositionArtwork artwork(String id, String label, String sourcePath, List<Integer> layerIndices,
            Bounds bounds, CompositionArtwork.Transform transform, SvgImportOptions importOptions,
            ProcessingRecipe recipe) {
        CompositionArtwork.Transform actualTransform = transform == null
                ? new CompositionArtwork.Transform(bounds == null ? 0 : bounds.minX(), bounds == null ? 0 : bounds.minY(), 1.0, false)
                : transform;
        return new CompositionArtwork(id, label == null || label.isBlank() ? id : label, sourcePath,
                layerIndices, bounds, bounds, actualTransform, importOptions, recipe);
    }

    private int indexOfArtwork(String artworkId) {
        for (int i = 0; i < artworks.size(); i++) {
            if (artworkId.equals(artworks.get(i).id())) return i;
        }
        return -1;
    }

    private static List<Integer> indices(int startInclusive, int endExclusive) {
        List<Integer> result = new ArrayList<>();
        for (int i = startInclusive; i < endExclusive; i++) result.add(i);
        return List.copyOf(result);
    }

    private static String labelFor(ProcessorOutput output) {
        String source = output == null || output.metadata() == null ? null : output.metadata().source();
        return source == null || source.isBlank() ? "Artwork" : source;
    }

    private static List<CompositionArtwork> refreshArtworkBounds(List<CompositionArtwork> sourceArtworks,
            ProcessorOutput output) {
        if (sourceArtworks == null || sourceArtworks.isEmpty() || output == null) return List.of();
        List<CompositionArtwork> refreshed = new ArrayList<>(sourceArtworks.size());
        for (CompositionArtwork artwork : sourceArtworks) {
            refreshed.add(artwork.withBoundsAndTransform(boundsForLayers(output, artwork.layerIndices()), artwork.transform()));
        }
        return List.copyOf(refreshed);
    }

    private static Command transformCommand(Command command, Bounds originalBounds,
            CompositionArtwork.Transform oldTransform, CompositionArtwork.Transform newTransform) {
        if (command instanceof MoveCommand move) {
            Point p = transformPoint(new Point(move.x, move.y), originalBounds, oldTransform, newTransform);
            return new MoveCommand(command.getId(), p.x(), p.y());
        }
        if (command instanceof DrawCommand draw) {
            return new DrawCommand(command.getId(), draw.points.stream()
                    .map(point -> transformPoint(point, originalBounds, oldTransform, newTransform)).toList());
        }
        if (command instanceof RefillCommand refill) return new RefillCommand(command.getId(), refill.stationId);
        throw new IllegalArgumentException("Unsupported command " + command.getClass().getName());
    }

    private static Point transformPoint(Point point, Bounds originalBounds,
            CompositionArtwork.Transform oldTransform, CompositionArtwork.Transform newTransform) {
        double originalX = untransformX(point.x(), originalBounds, oldTransform);
        double originalY = untransformY(point.y(), originalBounds, oldTransform);
        return new Point(transformX(originalX, originalBounds, newTransform),
                transformY(originalY, originalBounds, newTransform));
    }

    private static double untransformX(double x, Bounds bounds, CompositionArtwork.Transform transform) {
        if (transform.mirror()) return bounds.maxX() - ((x - transform.x()) / transform.scale());
        return bounds.minX() + ((x - transform.x()) / transform.scale());
    }

    private static double untransformY(double y, Bounds bounds, CompositionArtwork.Transform transform) {
        return bounds.minY() + ((y - transform.y()) / transform.scale());
    }

    private static double transformX(double originalX, Bounds bounds, CompositionArtwork.Transform transform) {
        return transform.mirror()
                ? transform.x() + (bounds.maxX() - originalX) * transform.scale()
                : transform.x() + (originalX - bounds.minX()) * transform.scale();
    }

    private static double transformY(double originalY, Bounds bounds, CompositionArtwork.Transform transform) {
        return transform.y() + (originalY - bounds.minY()) * transform.scale();
    }

    private static Bounds boundsForLayers(ProcessorOutput output, List<Integer> layerIndices) {
        List<Layer> layers = new ArrayList<>();
        for (int index : layerIndices) {
            if (index >= 0 && index < output.layers().size()) layers.add(output.layers().get(index));
        }
        return boundsForLayers(layers);
    }

    private static Bounds boundsForLayers(List<Layer> layers) {
        Bounds result = null;
        for (Layer layer : layers) {
            for (Command command : layer.commands()) {
                result = union(result, boundsForCommand(command));
            }
        }
        return result == null ? Bounds.empty() : result;
    }

    private static Bounds boundsForCommand(Command command) {
        if (command instanceof MoveCommand move) return new Bounds(move.x, move.y, move.x, move.y);
        if (command instanceof DrawCommand draw) {
            Bounds result = null;
            for (Point point : draw.points) {
                result = union(result, new Bounds(point.x(), point.y(), point.x(), point.y()));
            }
            return result == null ? Bounds.empty() : result;
        }
        return null;
    }

    private static List<Layer> transformedReplacementLayers(ProcessorOutput replacement, String label,
            CompositionArtwork.Transform transform, int firstCommandId, List<Layer> existingLayers) {
        Bounds originalBounds = replacement.metadata().bounds();
        CompositionArtwork.Transform identity = transformAtOriginalPosition(originalBounds);
        int nextId = firstCommandId;
        List<Layer> result = new ArrayList<>(replacement.layers().size());
        for (Layer layer : replacement.layers()) {
            List<Command> commands = new ArrayList<>(layer.commands().size());
            for (Command command : layer.commands()) {
                commands.add(renumber(transformCommand(command, originalBounds, identity, transform), nextId++));
            }
            result.add(new Layer(uniqueLayerId(label + " / " + layer.id(), concat(existingLayers, result)),
                    layer.stationId(), layer.color(), layer.maxDrawDistance(), layer.dipBehavior(), List.copyOf(commands)));
        }
        return List.copyOf(result);
    }

    private static CompositionArtwork.Transform transformAtOriginalPosition(Bounds bounds) {
        return new CompositionArtwork.Transform(bounds == null ? 0 : bounds.minX(), bounds == null ? 0 : bounds.minY(),
                1.0, false);
    }

    private static Command renumber(Command command, int id) {
        if (command instanceof MoveCommand move) return new MoveCommand(id, move.x, move.y);
        if (command instanceof DrawCommand draw) return new DrawCommand(id, draw.points);
        if (command instanceof RefillCommand refill) return new RefillCommand(id, refill.stationId);
        throw new IllegalArgumentException("Unsupported command " + command.getClass().getName());
    }

    private static List<Layer> concat(List<Layer> a, List<Layer> b) {
        List<Layer> result = new ArrayList<>(a.size() + b.size());
        result.addAll(a);
        result.addAll(b);
        return result;
    }

    private static List<Integer> shiftLayerIndices(List<Integer> layerIndices, int replacedStart, int replacedEndInclusive,
            int delta) {
        return layerIndices.stream()
                .map(index -> index > replacedEndInclusive ? index + delta : index)
                .sorted(Comparator.naturalOrder())
                .toList();
    }

    private static ProcessorOutput compose(ProcessorOutput base, ProcessorOutput addition, String label) {
        Bounds baseBounds = base.metadata().bounds();
        Bounds addBounds = addition.metadata().bounds();
        double dx = appendOffsetX(baseBounds, addBounds);
        int nextId = maxCommandId(base) + 1;
        List<Layer> layers = new ArrayList<>(base.layers());
        String prefix = label == null || label.isBlank() ? "Added artwork" : label;
        for (Layer layer : addition.layers()) {
            List<Command> shifted = new ArrayList<>(layer.commands().size());
            for (Command command : layer.commands()) {
                shifted.add(shiftAndRenumber(command, nextId++, dx, 0));
            }
            layers.add(new Layer(uniqueLayerId(prefix + " / " + layer.id(), layers),
                    layer.stationId(), layer.color(), layer.maxDrawDistance(), layer.dipBehavior(), List.copyOf(shifted)));
        }
        int totalCommands = layers.stream().mapToInt(layer -> layer.commands().size()).sum();
        Bounds shiftedAddBounds = shift(addBounds, dx, 0);
        Metadata metadata = base.metadata();
        String source = joinSources(metadata.source(), addition.metadata().source());
        return new ProcessorOutput(new Metadata(source, metadata.generatedAt(), metadata.stationId(),
                metadata.units(), totalCommands, union(baseBounds, shiftedAddBounds)), List.copyOf(layers));
    }

    private static double appendOffsetX(Bounds base, Bounds addition) {
        if (!valid(base) || !valid(addition)) return 0;
        return base.maxX() - addition.minX() + 10.0;
    }

    private static Command shiftAndRenumber(Command command, int id, double dx, double dy) {
        if (command instanceof MoveCommand move) return new MoveCommand(id, move.x + dx, move.y + dy);
        if (command instanceof DrawCommand draw) return new DrawCommand(id, draw.points.stream()
                .map(point -> new Point(point.x() + dx, point.y() + dy)).toList());
        if (command instanceof RefillCommand refill) return new RefillCommand(id, refill.stationId);
        throw new IllegalArgumentException("Unsupported command " + command.getClass().getName());
    }

    private static int maxCommandId(ProcessorOutput output) {
        return maxCommandId(output.layers());
    }

    private static int maxCommandId(List<Layer> layers) {
        return layers.stream()
                .flatMap(layer -> layer.commands().stream())
                .mapToInt(Command::getId)
                .max().orElse(0);
    }

    private static Bounds shift(Bounds bounds, double dx, double dy) {
        return valid(bounds) ? new Bounds(bounds.minX() + dx, bounds.minY() + dy,
                bounds.maxX() + dx, bounds.maxY() + dy) : bounds;
    }

    private static Bounds union(Bounds a, Bounds b) {
        if (!valid(a)) return b;
        if (!valid(b)) return a;
        return new Bounds(Math.min(a.minX(), b.minX()), Math.min(a.minY(), b.minY()),
                Math.max(a.maxX(), b.maxX()), Math.max(a.maxY(), b.maxY()));
    }

    private static boolean valid(Bounds bounds) {
        return bounds != null
                && Double.isFinite(bounds.minX()) && Double.isFinite(bounds.minY())
                && Double.isFinite(bounds.maxX()) && Double.isFinite(bounds.maxY())
                && bounds.maxX() >= bounds.minX() && bounds.maxY() >= bounds.minY();
    }

    private static String uniqueLayerId(String candidate, List<Layer> existing) {
        String clean = candidate == null || candidate.isBlank() ? "Added artwork" : candidate;
        List<String> ids = existing.stream().map(Layer::id).toList();
        if (!ids.contains(clean)) return clean;
        int suffix = 2;
        while (ids.contains(clean + " " + suffix)) suffix++;
        return clean + " " + suffix;
    }

    private static String joinSources(String a, String b) {
        if (a == null || a.isBlank()) return b;
        if (b == null || b.isBlank()) return a;
        return a + " + " + b;
    }

    private static List<Integer> allLayerIndices(ProcessorOutput output) {
        if (output == null) {
            return List.of();
        }
        List<Integer> indices = new ArrayList<>(output.layers().size());
        for (int i = 0; i < output.layers().size(); i++) {
            indices.add(i);
        }
        return List.copyOf(indices);
    }
}
