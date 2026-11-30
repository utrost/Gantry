package org.trostheide.gantry.app.gui;

import org.trostheide.gantry.app.plot.AxisDirectionSolver;
import org.trostheide.gantry.app.plot.CommandFile;
import org.trostheide.gantry.app.plot.ConfigStore;
import org.trostheide.gantry.app.plot.GantryConfig;
import org.trostheide.gantry.app.plot.PlotService;
import org.trostheide.gantry.app.plot.PlotJobController;
import org.trostheide.gantry.app.plot.PlotProgressState;
import org.trostheide.gantry.app.plot.PlotJobHistory;
import org.trostheide.gantry.app.plot.ReviewedRestart;
import org.trostheide.gantry.app.plot.InkCoverageAnalyzer;
import org.trostheide.gantry.app.plot.PlotSettings;
import org.trostheide.gantry.app.plot.StationConfig;
import org.trostheide.gantry.app.plot.SvgJobExporter;
import org.trostheide.gantry.app.plot.TimeEstimator;
import org.trostheide.gantry.app.session.CompositionArtwork;
import org.trostheide.gantry.app.session.DocumentSession;
import org.trostheide.gantry.app.session.GantryProject;
import org.trostheide.gantry.app.session.GantryProjectIO;
import org.trostheide.gantry.app.session.PenLibrary;
import org.trostheide.gantry.app.session.QuickArtwork;
import org.trostheide.gantry.app.session.QuickArtworkGenerator;
import org.trostheide.gantry.model.Bounds;
import org.trostheide.gantry.model.CoordinateTransform;
import org.trostheide.gantry.model.Layer;
import org.trostheide.gantry.model.Metadata;
import org.trostheide.gantry.model.Point;
import org.trostheide.gantry.model.ProcessorOutput;
import org.trostheide.gantry.model.command.Command;
import org.trostheide.gantry.model.command.DrawCommand;
import org.trostheide.gantry.pipeline.io.ProcessorOutputIO;
import org.trostheide.gantry.pipeline.optimize.OptimizeStage;
import org.trostheide.gantry.pipeline.svgimport.SvgImportStage;
import org.trostheide.gantry.plotter.GcodeBackend;
import org.trostheide.gantry.plotter.GcodeFileBackend;
import org.trostheide.gantry.plotter.GcodeFileReplay;
import org.trostheide.gantry.plotter.GrblSettings;
import org.trostheide.gantry.plotter.MockPlotterBackend;
import org.trostheide.gantry.plotter.PlotterBackend;
import org.trostheide.gantry.watercolor.LayerRefillPlanner;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Self-contained plotter window: live visualization, jog/pen/speed controls, raw G-code console
 * and Start/Confirm/Stop plot controls, wired directly to {@link PlotService} and a
 * {@link PlotterBackend} (no subprocess).
 */
public class PlotterPanel extends JPanel {

    private static final Color ACTION_RED = new Color(198, 40, 40);
    private record OptimizationResult(ProcessorOutput output, OptimizeStage.Stats before,
                                      OptimizeStage.Stats after) { }

    private final File configFile = ConfigStore.guiConfigFile(new File("config.json"));
    // Captured before the config loads: a missing user config means this is a fresh install, which
    // always gets the startup welcome once before the remembered preference takes over.
    private final boolean firstRun = !configFile.exists();
    private GantryConfig config = ConfigStore.load(configFile);

    private final VisualizationPanel visPanel = new VisualizationPanel();
    private final JTextArea console = new JTextArea();

    private final JButton connectBtn = new JButton("Connect");
    private JMenuItem connectMenuItem;
    private final JLabel statusLabel = new JLabel("Disconnected");
    private final JLabel safetyStatusLabel = new JLabel();
    private final JLabel guidanceLabel = new JLabel();
    private final JButton guidanceActionBtn = new JButton();
    private final LocalFeedbackPanel localFeedback = new LocalFeedbackPanel();
    private JPanel guidancePanel;
    private boolean guidanceDismissed;
    private ArtworkWorkspacePanel artworkWorkspace;
    private PlotControlsPanel plotControls;
    private DocumentEditor documentEditor;
    private DocumentFileWorkflow fileWorkflow;
    private BusyTaskRunner busyTasks;
    private GcodeFileWorkflow gcodeFiles;
    private JogPanel jogPanel;
    private BackendConnectionCoordinator connections;
    private OverlayControlsPanel overlayControls;
    private ArtworkInspector artworkInspector;
    private final JPanel machineToolbarSlot = new JPanel(new BorderLayout());
    private ApplicationDialogs dialogs;
    private RawCommandPanel rawCommands;

    private final PlotJobController plotJobController = new PlotJobController();
    /** Authoritative Swing-free state for the currently loaded drawing. */
    private final DocumentSession documentSession = new DocumentSession();
    private JMenuItem reVectorizeMenuItem;
    private JCheckBoxMenuItem hatchRegionModeItem;
    private JCheckBoxMenuItem deleteStrokeModeItem;
    private JCheckBoxMenuItem addLineModeItem;
    private JCheckBoxMenuItem moveStrokeModeItem;
    private JMenuItem undoMenuItem;
    private JMenuItem redoMenuItem;
    private final Semaphore confirmGate = new Semaphore(0);
    private JMenuItem replotMenuItem;
    private JMenu recentJobsMenu;
    private final PlotJobHistory plotHistory = new PlotJobHistory(org.trostheide.gantry.app.plot.UserStateFiles.resolve(configFile, "plot-history.json"));
    private final ReviewedRestart.Store restartStore=new ReviewedRestart.Store(org.trostheide.gantry.app.plot.UserStateFiles.resolve(configFile,"restart-proposal.json"));
    private PlotJobHistory.Job approvedRestartJob;
    private JMenuItem preferencesMenuItem, setupMenuItem;
    private PlotJobHistory.Job pendingJob;
    private PlotJobHistory.Job displayedHistoricalJob;
    private JobContextPanel jobContext;
    private String boundsWarning="";
    private JCheckBoxMenuItem showTravelItem;
    /** True after a plot has completed at least once for the current drawing; enables Re-plot. */
    private final PlotProgressState plotProgress = new PlotProgressState();
    private volatile int speedPercent = 100;
    private javax.swing.Timer plotClockTimer;
    private volatile boolean plotting;
    private volatile boolean awaitingLayerConfirmation;
    private java.awt.KeyEventDispatcher jogKeyDispatcher;
    private boolean recoveryDeferred;
    private boolean closeRequested;
    private final File recoveryFile = org.trostheide.gantry.app.plot.UserStateFiles.resolve(configFile, ".gantry-recovery");
    private javax.swing.Timer recoveryTimer;

    /** Controls that should be disabled while a plot is running (jog, pen, speed, edit actions). */
    private final List<JComponent> plotDisabledControls = new ArrayList<>();
    private final List<JComponent> connectionRequiredControls = new ArrayList<>();
    private final List<JButton> manualMotionControls = new ArrayList<>();
    private final List<JButton> frameControls = new ArrayList<>();

    private JSplitPane controlSplit;
    private WorkspaceShell workspace;
    private WorkspaceChecks workspaceChecks;
    private final JLabel projectLabel = new JLabel("Untitled project");
    private final JButton toolbarUndo = new JButton("Undo"), toolbarRedo = new JButton("Redo");
    private boolean connecting, stopping, checking, replaying, pausing;
    private volatile int manualActions;
    private boolean waitingForMotionCompletion;
    private GcodeBackend.MachineState controllerState = GcodeBackend.MachineState.UNKNOWN;
    private WorkspacePresentation.Phase outcome;
    private String projectName = "Untitled project";
    private boolean restoringPlacement;


    public PlotterPanel() {
        setLayout(new BorderLayout(4, 4));
        setBorder(new EmptyBorder(6, 6, 6, 6));

        JPanel north = new JPanel();
        north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
        north.add(toolbar());
        guidanceDismissed = !config.showGuidance;
        JPanel feedbackSlot=new JPanel(new BorderLayout());feedbackSlot.add(localFeedback);
        feedbackSlot.setPreferredSize(new Dimension(0,30));feedbackSlot.setMaximumSize(new Dimension(Integer.MAX_VALUE,30));north.add(feedbackSlot);
        add(north, BorderLayout.NORTH);

        console.setEditable(false);
        console.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane consoleScroll = new JScrollPane(console);
        consoleScroll.setBorder(section("Console"));
        consoleScroll.setPreferredSize(new Dimension(260, 160));

        plotControls = new PlotControlsPanel(new PlotControlsPanel.Actions(
                this::onLayerSelectionChanged, this::onProjectSettingsChanged,
                visPanel::setColorByLayer, this::onEditLayerSettings));
        plotControls.setPropertiesFactory(this::buildLayerSettingsPanel);
        documentEditor = new DocumentEditor(documentSession, this, this::onDocumentEdited,
                this::setUndoAvailable, this::setRedoAvailable, this::log,
                new DocumentEditor.Feedback() {
                    public void edited(String message) { showUndoFeedback(message); }
                    public void notice(String message) { showFeedback(message); }
                });
        documentEditor.setPhysicalTransform(visPanel::modelToPhysicalTransform);
        busyTasks = new BusyTaskRunner(this, this::log, this::error);
        fileWorkflow = new DocumentFileWorkflow(this, configFile, documentSession, documentEditor,
                visPanel, new DocumentFileWorkflow.Actions(() -> config, this::resetReplot,
                this::refreshDocumentUi, enabled -> { if (reVectorizeMenuItem != null) reVectorizeMenuItem.setEnabled(enabled); },
                this::log, this::error, this::info, this::showFeedback, this::runBusy,
                (description, task, success, cancelled) -> busyTasks.runCancellable(description,
                        task::run, success, cancelled),
                this::captureProject, this::openProject, this::preparePlotOutput));
        gcodeFiles = new GcodeFileWorkflow(this, configFile, () -> config, this::preparePlotOutput,
                () -> !selectedLayerIndices().isEmpty(), plotJobController,
                visPanel::getAlignOffsetX, visPanel::getAlignOffsetY, this::log, this::error, this::showFeedback, active -> { replaying=active; if(!active){outcome=stopping?WorkspacePresentation.Phase.STOPPED:null;stopping=false;invalidateReadiness();} setPlottingState(active); plotControls.setReplay(active); });
        jogPanel = new JogPanel(() -> config, plotJobController, visPanel, this::runOnBackend, this::log, this, ()->{
            if(!plotJobController.isMachineBusy() && !plotting){
                if(stopping)outcome=WorkspacePresentation.Phase.STOPPED;
                stopping=false;
            }
            invalidateReadiness();refreshGuidance();
        });
        jogPanel.onFailure(message->{stopping=false;outcome=WorkspacePresentation.Phase.FAILED;blocked(message);refreshGuidance();});
        connections = new BackendConnectionCoordinator(plotJobController, this, new BackendConnectionCoordinator.Listener() {
            public void connectionState(boolean connecting, boolean connected, boolean failed){showConnectionState(connecting,connected,failed);}
            public void position(double x,double y){SwingUtilities.invokeLater(()->{if(plotJobController.isConnected()){onJogPositionReport(x,y);visPanel.updatePosition(x,y);}});}
            public void speed(int percent){SwingUtilities.invokeLater(()->onSpeedChanged(percent));}
            public void sent(String line){log("> "+line);} public void log(String line){PlotterPanel.this.log(line);}
            public void machineState(GcodeBackend.MachineState state){onGrblMachineState(state);}
            public void stopPlot(){onStopPlot();} public void refreshGuidance(){PlotterPanel.this.refreshGuidance();}
        });
        overlayControls = new OverlayControlsPanel(visPanel, new OverlayControlsPanel.Actions() {
            public boolean hasDocument(){return documentSession.currentOutput()!=null;} public void remove(){onRemoveDrawing();}
            public void hatch(java.awt.geom.Path2D r,int l){onHatchRegion(r,l);} public void clearHatch(java.awt.geom.Path2D r){onClearHatchRegion(r);}
            public void hatchStyle(){onHatchStyleDialog();} public void delete(int id){onDeleteStroke(id);}
            public void add(double x1,double y1,double x2,double y2,int l){onAddLine(x1,y1,x2,y2,l);}
            public void move(int id,double[][]p){onMoveStroke(id,p);} public void duplicate(int id){onDuplicateStroke(id);}
            public void mode(VisualizationPanel.InteractionMode mode){syncInteractionMode(mode);}
            public void stationMoved(String n,double x,double y){onStationMovedOnCanvas(n,x,y);} public void stationAdded(double x,double y){onStationAddedOnCanvas(x,y);}
            public void overlayChanged(){onPlacementChanged();}
            public void log(String line){PlotterPanel.this.log(line);}
        });
        visPanel.setAddArtworkAction(() -> showAddArtworkMenu(visPanel));
        visPanel.setArtworkInteractionListener(new VisualizationPanel.ArtworkInteractionListener() {
            public void onSelectionChanged(){refreshArtworkInspector();}
            public void onArtworkMoved(String artworkId, double dx, double dy) {
                CompositionArtwork artwork = artworkById(artworkId);
                if (artwork == null) return;
                CompositionArtwork.Transform transform = artwork.transform();
                documentSession.transformArtwork(artworkId, new CompositionArtwork.Transform(
                        transform.x() + dx, transform.y() + dy, transform.scale(), transform.mirror()));
                visPanel.loadPathsPreservingOverlay(documentSession.currentOutput());
                refreshDocumentUi();
                documentEditor.historyAvailability();
                showUndoFeedback("Artwork moved.");
            }
            public void onTransformArtwork(String artworkId) {
                CompositionArtwork artwork = artworkById(artworkId);
                if (artwork != null) showTransformArtworkDialog(artwork);
            }
        });
        dialogs = new ApplicationDialogs(this, () -> config, this::saveSettings, this::onSetupWizard,
                this::onOptimize, () -> documentSession.currentOutput() != null, this::connectionSettingsEditable);
        rawCommands = new RawCommandPanel(this::runOnBackend, this::log);
        recoveryTimer = new javax.swing.Timer(900, e -> writeRecovery());
        recoveryTimer.setRepeats(false);
        SwingUtilities.invokeLater(this::offerRecovery);

        artworkWorkspace = new ArtworkWorkspacePanel(visPanel, this::showAddArtworkMenu);

        workspaceChecks = new WorkspaceChecks(this::onHome, this::frameJob,
                () -> runOnBackend(PlotterBackend::penup), this::showInkCoverage, this::refreshGuidance);
        workspaceChecks.setFirmwareReviewAction(this::onReviewFirmwareLimits);
        artworkInspector = new ArtworkInspector(overlayControls,plotControls,
                id -> {visPanel.selectArtwork(id);refreshArtworkInspector();},this::onArtworkGroups,
                this::onEditProcessSvg,()->fileWorkflow.reprocessArtwork(visPanel.selectedArtwork()),this::onReVectorizeImage,
                (artwork,transform)->{documentSession.transformArtwork(artwork.id(),transform);visPanel.loadPathsPreservingOverlay(documentSession.currentOutput());refreshDocumentUi();documentEditor.historyAvailability();showUndoFeedback("Artwork transformed.");},visPanel,(artwork,edit)->{
                    try{boolean constrained=PhysicalArtworkPlacement.apply(documentSession,visPanel,artwork,edit);
                        resetReplot();refreshDocumentUi();documentEditor.historyAvailability();
                        if(constrained)localFeedback.showMessage("Position constrained to the machine bed. Check the applied coordinates.",LocalFeedbackPanel.Tone.INFO);
                        else showUndoFeedback("Artwork placement changed.");
                    }catch(IllegalArgumentException failure){blocked(failure.getMessage());refreshArtworkInspector();}
                });
        JPanel prepare=artworkInspector;
        JButton machineMore=WorkspaceStyle.button("More ▾",()->{});machineMore.getAccessibleContext().setAccessibleName("Setup & calibration");
        machineMore.addActionListener(e->{JPopupMenu menu=new JPopupMenu();
            menu.add(menuItem("Machine setup…",event->onSetupWizard(),false));
            menu.add(menuItem("Calibrate axes…",event->onCalibrateAxesWizard(),false));
            menu.add(menuItem("Watercolor station checks…",event->onTestStationsWizard(),false));
            menu.show(machineMore,0,machineMore.getHeight());});
        JPanel machineActions=new JPanel(new FlowLayout(FlowLayout.LEFT,6,0));
        JButton frameButton=WorkspaceStyle.button("Frame…",this::frameJob);frameButton.getAccessibleContext().setAccessibleName("Frame artwork — pen up");frameButton.setToolTipText("Move around the prepared drawing with the pen raised");WorkspaceStyle.motion(frameButton);machineActions.add(frameButton);machineActions.add(jogPanel.homeButton());machineActions.add(machineMore);
        frameControls.add(frameButton);frameControls.add(workspaceChecks.frameButton());
        manualMotionControls.add(frameButton);manualMotionControls.add(jogPanel.homeButton());
        manualMotionControls.addAll(workspaceChecks.motionControls());
        JPanel machine = WorkspaceStyle.stack(jogPanel,machineActions);machine.setBorder(BorderFactory.createEmptyBorder(4,10,4,10));
        machine.setToolTipText("Manual controls can move the connected plotter. Arrow keys work only on focused jog buttons.");
        // Only navigation remains available during a job; editing/motion actions retain existing gates.
        registerInspectorActions(machine); registerInspectorActions(workspaceChecks);
        jobContext=new JobContextPanel(this::returnToArtwork);
        JPanel plot=jobContext;
        workspace = new WorkspaceShell(artworkWorkspace,prepare,workspaceChecks,plot,machine,consoleScroll,rawCommands,
                guidanceActionBtn,this::onStopPlot,this::onCopyDiagnostics,()->config,this::saveUiPreferences,jogPanel::stopContinuous);
        workspace.setMachineStatus(jogPanel.positionIndicator());
        workspace.setReturnAction(this::returnToArtwork);
        workspace.setProgressComponent(plotControls.progressStrip());
        machineToolbarSlot.add(workspace.machineToggle);
        refreshArtworkInspector();
        controlSplit = workspace.split;
        add(workspace,BorderLayout.CENTER);
        visPanel.setPlacementEditListener((before,after) -> {
            if(restoringPlacement)return;
            documentSession.setPlacement(before);
            documentSession.changePlacement(after);
            documentEditor.historyAvailability();
            showUndoFeedback("Artwork placement changed.");
        });

        applyConfigToVis();
        setPlottingState(false);
        installJogKeyBindings();
        teeConsoleOutput();
        refreshGuidance();
        maybeOfferStartupWelcome();
    }

    /** Offers a safe route to a first practice plot unless the user has hidden it. */
    private void maybeOfferStartupWelcome() {
        if (!shouldShowStartupWelcome(firstRun, config.showWelcomeOnStartup)) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            StartupWelcomeDialog.Result result = StartupWelcomeDialog.show(
                    this, firstRun || config.showWelcomeOnStartup);
            config.showWelcomeOnStartup = result.showOnStartup();
            try {
                ConfigStore.save(config, configFile);
            } catch (IOException ex) {
                log("WARNING: Failed to save startup welcome preference: " + ex.getMessage());
            }
            if (result.action() == StartupWelcomeDialog.Action.GUIDED_PRACTICE) onGuidedFirstPlot();
            else if (result.action() == StartupWelcomeDialog.Action.MACHINE_SETUP) onSetupWizard();
        });
    }

    static boolean shouldShowStartupWelcome(boolean firstRun, boolean showOnStartup) {
        return firstRun || showOnStartup;
    }

    /**
     * Mirrors {@code System.out}/{@code System.err} into the GUI console. The plotter backend
     * reports timeouts, GRBL errors and lost-connection diagnostics via {@code System.out}; before
     * this, those only reached the terminal and were invisible to anyone running the app normally.
     */
    private void teeConsoleOutput() {
        System.setOut(teeStream(System.out));
        System.setErr(teeStream(System.err));
    }

    private java.io.PrintStream teeStream(java.io.PrintStream original) {
        return new java.io.PrintStream(new java.io.OutputStream() {
            private final StringBuilder line = new StringBuilder();

            @Override
            public void write(int b) {
                original.write(b);
                if (b == '\n') {
                    log(line.toString());
                    line.setLength(0);
                } else if (b != '\r') {
                    line.append((char) b);
                }
            }
        }, true);
    }

    /** Background/text/accent for the step banner — a muted slate-blue that fits the dark theme. */
    private static final Color GUIDANCE_BG = new Color(45, 58, 72);
    private static final Color GUIDANCE_ACCENT = new Color(80, 180, 255);
    private static final Color GUIDANCE_TEXT = new Color(220, 228, 235);

    /** Builds the persistent, dismissible step banner that tells the user what to do next. */
    private JPanel guidanceBanner() {
        guidancePanel = new JPanel(new BorderLayout());
        guidancePanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 3, 0, 0, GUIDANCE_ACCENT),
                new EmptyBorder(3, 6, 3, 4)));
        guidancePanel.setBackground(GUIDANCE_BG);
        guidancePanel.setOpaque(true);
        guidanceLabel.setFont(guidanceLabel.getFont().deriveFont(Font.BOLD));
        guidanceLabel.setForeground(GUIDANCE_TEXT);

        guidanceActionBtn.setMargin(new Insets(1, 8, 1, 8));

        JButton closeBtn = new JButton("×");
        closeBtn.setToolTipText("Hide this guidance banner");
        closeBtn.setMargin(new Insets(0, 4, 0, 4));
        closeBtn.setFocusPainted(false);
        closeBtn.setBorderPainted(false);
        closeBtn.setContentAreaFilled(false);
        closeBtn.setForeground(GUIDANCE_TEXT);
        closeBtn.addActionListener(e -> {
            guidanceDismissed = true;
            guidancePanel.setVisible(false);
        });

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        actions.setOpaque(false);
        actions.add(guidanceActionBtn);
        actions.add(closeBtn);
        guidancePanel.add(guidanceLabel, BorderLayout.CENTER);
        guidancePanel.add(actions, BorderLayout.EAST);
        return guidancePanel;
    }

    /**
     * Updates the banner from existing session/connection/plot state. Artwork comes first because
     * preparing a drawing while disconnected is safe and gives a new user an immediate result.
     */
    private void refreshGuidance() {
        if (workspace == null) return;
        boolean connected=plotJobController.isConnected();
        boolean simulation=isSimulation();
        boolean idle=(!requiresControllerStatus() && simulation) || controllerState==GcodeBackend.MachineState.IDLE;
        String unavailable=!connected?"Connect a plotter first.":
                plotting || plotJobController.isMachineBusy() || manualActions>0?"Wait for the current operation to finish, or use Stop.":
                !idle?"Wait for the controller to report Idle (currently "+controllerState+").":null;
        if(preferencesMenuItem!=null)preferencesMenuItem.setEnabled(!connecting&&!plotting&&!plotJobController.isMachineBusy());
        if(setupMenuItem!=null)setupMenuItem.setEnabled(connectionSettingsEditable());
        jogPanel.setUnavailable(unavailable);
        // Keep technical recovery commands available in Alarm/Unknown; block conflicting motion.
        boolean recoveryState=controllerState==GcodeBackend.MachineState.ALARM || controllerState==GcodeBackend.MachineState.UNKNOWN;
        rawCommands.setUnavailable(recoveryState && connected && !plotting && !plotJobController.isMachineBusy() && manualActions==0 ? null : unavailable);
        boolean hasFrameArtwork=reviewedJob()!=null||documentSession.currentOutput()!=null;
        boolean hasFrameLayers=reviewedJob()!=null||!selectedLayerIndices().isEmpty();
        String frameUnavailable=unavailable!=null?unavailable:!hasFrameArtwork?"Load artwork before framing.":
                !hasFrameLayers?"Include a pen layer before framing.":!historicalCompatible()?"Return to artwork: stored job geometry differs from this machine.":null;
        String reviewUnavailable=unavailable!=null?unavailable:!hasFrameArtwork?"Load artwork before running plot checks.":null;
        List<JButton> reviewControls=workspaceChecks.motionControls();
        for(JButton control:manualMotionControls)
            WorkspaceStyle.availability(control,frameControls.contains(control)?frameUnavailable:
                    reviewControls.contains(control)?reviewUnavailable:unavailable);
        updateBoundsReview();
        String summary=workspaceSummary();
        workspaceChecks.setFirmwareReviewState(plotJobController.backend() instanceof GcodeBackend,!(plotJobController.backend() instanceof GcodeBackend grbl)||!grbl.needsSafetyReview());
        workspaceChecks.update(reviewedJob()!=null||documentSession.currentOutput()!=null,reviewedJob()!=null||!selectedLayerIndices().isEmpty(),connected,idle,plotJobController.isMachineBusy()||manualActions>0 || !historicalCompatible(),summary);
        WorkspacePresentation.View view=WorkspacePresentation.of(new WorkspacePresentation.Snapshot(
                reviewedJob()!=null||documentSession.currentOutput()!=null,connected,connecting,simulation,plotting,awaitingLayerConfirmation,
                plotJobController.isPaused(),pausing,stopping,workspaceChecks.ready(),config.preflightBeforeStart,
                reviewedJob()!=null||!selectedLayerIndices().isEmpty(),outcome,controllerState.name(),requiresControllerStatus()));
        if (plotting && waitingForMotionCompletion && !stopping) {
            view=new WorkspacePresentation.View(WorkspacePresentation.Phase.RUNNING,
                    "Waiting for motion completion", "Returning pen-up to work origin before the next handoff.",
                    "Waiting for Idle…", WorkspacePresentation.Action.NONE, false, true);
        }
        if (plotJobController.isManualOperation()) {
            boolean halting=plotJobController.isStopping();
            view=new WorkspacePresentation.View(halting?WorkspacePresentation.Phase.STOPPING:WorkspacePresentation.Phase.MANUAL,
                    halting?"Stopping machine operation":plotJobController.operationName(),
                    "Manual operation; Stop attempts motion halt and pen lift.", "Operation in progress", WorkspacePresentation.Action.NONE, false, true);
        }
        workspace.render(view,config.showGuidance);
        jobContext.render(view);
        workspace.jobSummary.setText(summary+(boundsWarning.isBlank()?"":" · "+boundsWarning));
        workspace.jobSummary.setToolTipText(summary+(boundsWarning.isBlank()?"":" · "+boundsWarning));
        if(artworkInspector!=null)artworkInspector.updateSummary(summary);
        safetyStatusLabel.setText(simulation ? simulationName() + (requiresControllerStatus() ? " • controller: " + controllerState : "") + " • no physical hardware" : connected ? "Controller: "+controllerState : "Not connected • physical state unknown");
        WorkspaceStyle.status(safetyStatusLabel, !simulation && connected && controllerState==GcodeBackend.MachineState.IDLE
                ? "Gantry.success" : controllerState==GcodeBackend.MachineState.ALARM ? "Gantry.error" : "Label.foreground");
        for(ActionListener listener:guidanceActionBtn.getActionListeners())guidanceActionBtn.removeActionListener(listener);
        guidanceActionBtn.setText(view.button());guidanceActionBtn.setEnabled(view.enabled()&&historicalCompatible()&&!replaying&&manualActions==0&&(plotting||!plotJobController.isMachineBusy()));
        WorkspacePresentation.Action nextAction=view.action();
        guidanceActionBtn.addActionListener(e->{switch(nextAction){
            case ADD -> showAddArtworkMenu(guidanceActionBtn);
            case CONNECT -> onConnectToggle();
            case CHECK -> onPreflightWizard();
            case START -> onStartPlot();
            case CONTINUE -> onConfirmLayer();
            case PAUSE, RESUME -> onPauseToggle();
            case NONE -> { }
        }});
        if(replaying){guidanceActionBtn.setText("Replaying G-code…");workspace.jobTitle.setText("Replay in progress");}
    }

    private String workspaceSummary(){
        PlotJobHistory.Job reviewed = reviewedJob();
        if(reviewed!=null){double[] bounds=new PlotService(plotJobController.backend(),reviewed.settings()).computeArtworkBounds(reviewed.output());
            return "Stored job · "+reviewed.output().layers().size()+" pen layers"+(bounds==null?"":String.format(java.util.Locale.ROOT," · %.1f × %.1f mm",bounds[1]-bounds[0],bounds[3]-bounds[2])) + estimateSummary();}

        ProcessorOutput output=documentSession.currentOutput();if(output==null)return "No artwork loaded";
        double[] size=visPanel.getContentMotorSize();
        return String.format(java.util.Locale.ROOT,"%.1f × %.1f mm · %d pen layer(s) · %d pass(es)",size[0],size[1],selectedLayerIndices().size(),plotControls.passes());
    }
    private String estimateSummary() {
        var estimate = plotProgress.estimate();
        return estimate == null ? "" : " · Est. " + TimeEstimator.format(estimate.atSpeedPercent(speedPercent));
    }
    private void refreshCanvasPalette(){
        ProcessorOutput output=documentSession.currentOutput();if(output==null)return;
        visPanel.layerColors.clear();for(int i=0;i<output.layers().size();i++)visPanel.layerColors.add(CanvasPalette.displayColor(output.layers().get(i).color(),i));visPanel.repaint();
    }
    private PlotJobHistory.Job reviewedJob() { return pendingJob != null ? pendingJob : displayedHistoricalJob; }
    private boolean historicalCompatible(){return reviewedJob()==null || HistoricalJobPreview.compatible(reviewedJob().reviewSettings(),config.toPlotSettings());}
    private void updateBoundsReview(){
        boundsWarning="";
        if(!historicalCompatible()){boundsWarning="Stored machine geometry differs — return to artwork";workspaceChecks.setBoundsMessage(boundsWarning);return;}
        PlotJobHistory.Job reviewed = reviewedJob();
        ProcessorOutput output=reviewed==null?preparePlotOutput():reviewed.output();
        if(output==null || output.layers().isEmpty()){workspaceChecks.setBoundsMessage("");return;}
        PlotSettings settings=reviewed==null?config.toPlotSettings():reviewed.settings();
        if(reviewed==null)settings.alignmentOffsetOverride=new double[]{visPanel.getAlignOffsetX(),visPanel.getAlignOffsetY()};
        double[] bounds=new PlotService(plotJobController.backend(),settings).computeArtworkBounds(output);
        if(bounds==null){workspaceChecks.setBoundsMessage("No drawable paths in the selected layers.");return;}
        boolean clipped=bounds[0]<-.001 || bounds[2]<-.001 || bounds[1]>settings.resolveMachineWidth()+.001 || bounds[3]>settings.resolveMachineHeight()+.001;
        if(clipped)boundsWarning="Artwork exceeds bed — output will be clipped";
        String referenceNote=plotJobController.backend() instanceof GcodeBackend backend?(backend.needsSafetyReview()?" Firmware/reference review required.":" Firmware/work envelope reviewed for this connection."):"";
        workspaceChecks.setBoundsMessage(String.format(java.util.Locale.ROOT,"Prepared bounds: X %.1f–%.1f, Y %.1f–%.1f mm. %s",bounds[0],bounds[1],bounds[2],bounds[3],clipped?"Some paths will be clipped to the bed. Return to artwork to resize or reposition.":"Fits the configured machine bed.")+referenceNote);
    }

    private void returnToArtwork(){
        if(plotting || plotJobController.isMachineBusy())return;
        pendingJob=null;displayedHistoricalJob=null;approvedRestartJob=null;outcome=null;invalidateReadiness();
        workspace.split.setLeftComponent(artworkWorkspace);workspace.showView("Prepare");refreshTimeEstimate();refreshGuidance();
    }
    private void reviewHistoricalJob(PlotJobHistory.Job job){
        if(plotJobController.isMachineBusy())return;
        pendingJob=job;displayedHistoricalJob=job;invalidateReadiness();outcome=null;
        workspace.split.setLeftComponent(new HistoricalJobPreview(job,this::returnToArtwork));
        refreshTimeEstimate();
        onPreflightWizard();
    }

    private void invalidateReadiness(){if(workspaceChecks!=null)workspaceChecks.clearConfirmations();}
    private void saveUiPreferences(){try{ConfigStore.save(config,configFile);}catch(IOException ex){log("WARNING: Could not save workspace preferences: "+ex.getMessage());}}
    private void registerInspectorActions(Container parent){
        if(parent instanceof JogPanel)return;
        for(Component c:parent.getComponents()){
            if(c instanceof JButton button && !(parent instanceof JogPanel))plotDisabledControls.add(button);
            if(c instanceof Container child)registerInspectorActions(child);
        }
    }
    private void onPlacementChanged(){
        if(!restoringPlacement)documentSession.setPlacement(visPanel.placement());
        resetReplot();documentSession.markDirty();scheduleRecovery();updateDirtyIndicator();refreshArtworkInspector();refreshGuidance();
    }

    private void showAddArtworkMenu(Component invoker) {
        JPopupMenu menu = new JPopupMenu();
        // These are transient popup entries, not long-lived controls that need plot-state tracking.
        menu.add(menuItem("Open SVG or vector drawing", e -> onImportSvg(), false));
        menu.add(menuItem("Add text label...", e -> onCreateQuickArtwork(QuickArtwork.Kind.TEXT), false));
        menu.add(menuItem("Create quick artwork...", e -> onCreateQuickArtwork(), false));
        if (documentSession.currentOutput() != null) {
            menu.add(menuItem("Append SVG to current artwork", e -> onAppendSvg(), false));
        }
        menu.add(menuItem("Add image or photo", e -> onImportImage(), false));
        menu.add(menuItem("Open Gantry project", e -> onOpenProject(), false));
        menu.show(invoker, 0, invoker.getHeight());
    }

    /** Un-dismisses and resets the guidance banner, e.g. after the user hits Stop. */
    private void resetGuidance() {
        guidanceDismissed = false;
        refreshGuidance();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        if (jogKeyDispatcher != null) {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(jogKeyDispatcher);
        }
    }

    @Override
    public void removeNotify() {
        if (jogKeyDispatcher != null) {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(jogKeyDispatcher);
        }
        super.removeNotify();
    }

    /**
     * Lets arrow keys jog only while a manual direction button owns focus,
     * Shift+Up/Down raise/lower the pen, except while a text field or spinner editor has focus
     * (so normal text-cursor navigation keeps working there).
     */
    private void installJogKeyBindings() {
        jogKeyDispatcher = e -> {
            if (e.getID() != java.awt.event.KeyEvent.KEY_PRESSED) {
                return false;
            }
            if (plotting) {
                return false;
            }
            Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (!JogPanel.acceptsJogKeys(focusOwner, jogPanel) || !jogPanel.isShowing()
                    || plotJobController.isMachineBusy() || manualActions>0) return false;
            boolean shift = e.isShiftDown();
            switch (e.getKeyCode()) {
                case java.awt.event.KeyEvent.VK_UP, java.awt.event.KeyEvent.VK_KP_UP, java.awt.event.KeyEvent.VK_NUMPAD8 -> {
                    if (shift) {
                        runOnBackend(PlotterBackend::penup);
                    } else {
                        jog(0, 1);
                    }
                    return true;
                }
                case java.awt.event.KeyEvent.VK_DOWN, java.awt.event.KeyEvent.VK_KP_DOWN, java.awt.event.KeyEvent.VK_NUMPAD2 -> {
                    if (shift) {
                        runOnBackend(PlotterBackend::pendown);
                    } else {
                        jog(0, -1);
                    }
                    return true;
                }
                case java.awt.event.KeyEvent.VK_LEFT, java.awt.event.KeyEvent.VK_KP_LEFT, java.awt.event.KeyEvent.VK_NUMPAD4 -> { jog(-1, 0); return true; }
                case java.awt.event.KeyEvent.VK_RIGHT, java.awt.event.KeyEvent.VK_KP_RIGHT, java.awt.event.KeyEvent.VK_NUMPAD6 -> { jog(1, 0); return true; }
                default -> { return false; }
            }
        };
    }

    private JPanel toolbar() {
        JPanel bar = new JPanel(new BorderLayout(8,4));
        JPanel tools=new JPanel(new FlowLayout(FlowLayout.LEFT,6,2));
        projectLabel.setFont(projectLabel.getFont().deriveFont(Font.BOLD,14f));projectLabel.setPreferredSize(new Dimension(150,projectLabel.getPreferredSize().height));tools.add(projectLabel);
        JButton open=WorkspaceStyle.button("Open / Add ▾",()->{});WorkspaceStyle.quiet(open);open.addActionListener(e->showAddArtworkMenu(open));tools.add(disableDuringPlot(open));
        JButton save=WorkspaceStyle.button("Save",this::onSaveProject);WorkspaceIcon.install(save,WorkspaceIcon.Kind.SAVE,"Save project");tools.add(disableDuringPlot(save));
        toolbarUndo.addActionListener(e->onUndo());toolbarRedo.addActionListener(e->onRedo());
        WorkspaceIcon.install(toolbarUndo,WorkspaceIcon.Kind.UNDO,"Undo");WorkspaceIcon.install(toolbarRedo,WorkspaceIcon.Kind.REDO,"Redo");
        toolbarUndo.setEnabled(false);toolbarRedo.setEnabled(false);tools.add(toolbarUndo);tools.add(toolbarRedo);
        JPanel machine=new JPanel(new FlowLayout(FlowLayout.RIGHT,6,2));
        connectBtn.addActionListener(e->onConnectToggle());machine.add(connectBtn);
        WorkspaceStyle.quiet(connectBtn);machine.add(machineToolbarSlot);
        bar.add(tools,BorderLayout.CENTER);bar.add(machine,BorderLayout.EAST);
        safetyStatusLabel.setFont(safetyStatusLabel.getFont().deriveFont(11f));
        machine.add(safetyStatusLabel,0);
        return bar;
    }

    /** Builds the classical File/Settings/Help menu bar, hosted by the top-level frame. */
    public JMenuBar buildMenuBar() {
        JMenuBar menuBar = new JMenuBar();

        int shortcut = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();

        JMenu fileMenu = new JMenu("File");
        fileMenu.setMnemonic(KeyEvent.VK_F);
        fileMenu.add(accel(tip(menuItem("Open Gantry Project...", e -> onOpenProject(), true),
                "Open an editable Gantry project with placement, layer selection, passes, and source provenance."),
                KeyEvent.VK_O, shortcut));
        fileMenu.add(accel(tip(menuItem("Open Commands (JSON)...", e -> onLoadCommands(), true),
                "Open a saved Gantry command file (.json) — the editable drawing model "
                        + "(layers, moves, draws, refills). Not an SVG and not G-code."),
                KeyEvent.VK_O, shortcut | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        fileMenu.add(accel(tip(menuItem("Open SVG or Vector Drawing...", e -> onImportSvg(), true),
                "Choose an SVG drawing and fit it safely inside the configured machine bed. Replaces the current artwork."),
                KeyEvent.VK_I, shortcut));
        fileMenu.add(accel(tip(menuItem("Append SVG to Current Artwork...", e -> onAppendSvg(), true),
                "Import another SVG as additional layers, placed to the right of the current drawing with a small gap. Undoable."),
                KeyEvent.VK_I, shortcut | java.awt.event.InputEvent.ALT_DOWN_MASK));
        fileMenu.add(accel(tip(menuItem("Add image or photo...", e -> onImportImage(), true),
                "Choose a PNG or JPG and convert it into lines the plotter can draw."),
                KeyEvent.VK_I, shortcut | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        fileMenu.add(accel(tip(menuItem("Save Project...", e -> onSaveProject(), true),
                "Save the complete editable session as a .gantry project."),
                KeyEvent.VK_S, shortcut));
        fileMenu.add(accel(menuItem("Save Project As...", e -> { fileWorkflow.saveProjectAs(); updateDirtyIndicator(); }, true),
                KeyEvent.VK_S, shortcut | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        fileMenu.add(tip(menuItem("Export Flattened Commands (JSON)...", e -> onExportCommands(), true),
                "Export selected layers with placement and passes baked in. JSON is an interchange artifact, not a project."));
        fileMenu.addSeparator();
        fileMenu.add(accel(tip(menuItem("Export G-code (for plotter)...", e -> onExportGcode(), true),
                "Write machine instructions (.gcode) for the plotter from the current drawing. "
                        + "One-way output — G-code can't be reopened for editing."),
                KeyEvent.VK_E, shortcut));
        fileMenu.add(tip(menuItem("Export Reviewed Job as SVG...", e -> onExportSvg(false), true),
                "Export selected, placed artwork as a physical-size SVG with ordered pen layers."));
        fileMenu.add(tip(menuItem("Export Reviewed Job as SVG Package...", e -> onExportSvg(true), true),
                "Export one ZIP containing a combined SVG and one SVG per selected pen layer."));
        fileMenu.add(tip(menuItem("Replay G-code...", e -> onReplayGcode(), true),
                "Validate an absolute-mm G-code file against machine limits, then replay with Stop available."));
        fileMenu.add(menuItem("Review partial restart...", e -> onReviewRestart(), false));
        fileMenu.add(menuItem("Discard restart proposal...",e->{if(plotJobController.isMachineBusy()){blocked("Wait for cleanup first.");return;}if(JOptionPane.showConfirmDialog(this,"Discard the saved restart job and progress? This does not move the machine.","Discard restart proposal",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION)try{restartStore.discard();approvedRestartJob=null;showFeedback("Restart proposal discarded.");}catch(RuntimeException failure){blocked(failure.getMessage());}},false));
        replotMenuItem = accel(tip(menuItem("Re-plot Last Job", e -> onReplotLastJob(), false),
                "Start the last successful prepared plot again — same baked drawing, layer selection, passes, and transform settings."),
                KeyEvent.VK_R, shortcut);
        replotMenuItem.setEnabled(false);
        fileMenu.add(replotMenuItem);
        recentJobsMenu = new JMenu("Recent Plot Jobs");
        fileMenu.add(recentJobsMenu);
        rebuildRecentJobsMenu();
        fileMenu.addSeparator();
        fileMenu.add(accel(menuItem("Exit", e -> onExit(), false), KeyEvent.VK_Q, shortcut));
        menuBar.add(fileMenu);

        JMenu editMenu = new JMenu("Edit");
        editMenu.setMnemonic(KeyEvent.VK_E);
        undoMenuItem = accel(menuItem("Undo", e -> onUndo(), true), KeyEvent.VK_Z, shortcut);
        undoMenuItem.setEnabled(false);
        editMenu.add(undoMenuItem);
        redoMenuItem = accel(menuItem("Redo", e -> onRedo(), true), KeyEvent.VK_Z,
                shortcut | java.awt.event.InputEvent.SHIFT_DOWN_MASK);
        redoMenuItem.setEnabled(false);
        editMenu.add(redoMenuItem);
        editMenu.addSeparator();
        editMenu.add(accel(tip(menuItem("Re-process Source SVG...", e -> onEditProcessSvg(), true),
                "Re-run the SVGToolBox processors against the SVG you imported, replacing the current "
                        + "drawing. Only available after Import SVG (a loaded .json command file has no source SVG)."),
                KeyEvent.VK_R, shortcut | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        editMenu.add(tip(menuItem("Re-process Selected Artwork...", e -> onReprocessSelectedArtwork(), true),
                "For composed projects, re-run SVG processors for one artwork group while preserving its transform."));
        reVectorizeMenuItem = tip(menuItem("Re-vectorize Image...", e -> onReVectorizeImage(), true),
                "Reopen the vectorize studio on the last imported image, pre-loaded with the parameters "
                        + "you used, to re-tune the trace. Available after Import Image (vectorize).");
        reVectorizeMenuItem.setEnabled(false);
        editMenu.add(reVectorizeMenuItem);
        editMenu.add(tip(menuItem("Optimize Commands (JSON)...", e -> onOptimizeDialog(), true),
                "Clean up the current drawing in place — simplify, reorder, and weld touching strokes. "
                        + "Edits the command model; does not touch any SVG or G-code file."));
        editMenu.add(tip(menuItem("Transform Artwork...", e -> onTransformArtwork(), true),
                "Move, scale, or mirror one appended artwork group without touching the other artwork groups."));
        editMenu.add(tip(menuItem("Artwork Groups...", e -> onArtworkGroups(), true),
                "Inspect composed artwork groups, then transform, re-process, or rename the selected group."));
        editMenu.addSeparator();
        editMenu.add(menuItem("Manage Pens...", e -> onManagePens(), true));
        hatchRegionModeItem = new JCheckBoxMenuItem("Hatch Region (click areas to fill)");
        hatchRegionModeItem.setToolTipText("Click inside a closed traced region to fill it with hatch "
                + "lines that plot as part of that layer (useful for outline traces where filled areas "
                + "became bare strokes). Toggle off when done.");
        hatchRegionModeItem.addActionListener(e -> visPanel.setInteractionMode(
                hatchRegionModeItem.isSelected()
                        ? VisualizationPanel.InteractionMode.HATCH
                        : VisualizationPanel.InteractionMode.NONE));
        editMenu.add(hatchRegionModeItem);
        editMenu.add(tip(menuItem("Hatch Region Style...", e -> onHatchStyleDialog(), true),
                "Choose the pattern (linear/cross/zigzag/wave/dot), spacing and angle used when you "
                        + "click regions in Hatch Region mode. Change it between clicks to fill different "
                        + "areas with different styles."));
        editMenu.addSeparator();
        editMenu.add(menuItem("Pen/paper calibration swatch…",e->documentEditor.calibration(),true));
        editMenu.add(menuItem("Apply pen/paper profile…",e->documentEditor.applyPenProfile(),true));
        deleteStrokeModeItem = new JCheckBoxMenuItem("Delete Line (click a line to remove)");
        deleteStrokeModeItem.setToolTipText("Click a line to delete it (it highlights red under the "
                + "cursor). Undoable. Handy for removing stray strokes a trace left behind.");
        deleteStrokeModeItem.addActionListener(e -> visPanel.setInteractionMode(
                deleteStrokeModeItem.isSelected()
                        ? VisualizationPanel.InteractionMode.DELETE_STROKE
                        : VisualizationPanel.InteractionMode.NONE));
        editMenu.add(deleteStrokeModeItem);
        addLineModeItem = new JCheckBoxMenuItem("Add Line (click two points)");
        addLineModeItem.setToolTipText("Click a start point then an end point to add a straight line — "
                + "e.g. to bridge a gap so an area encloses for hatching. Undoable.");
        addLineModeItem.addActionListener(e -> visPanel.setInteractionMode(
                addLineModeItem.isSelected()
                        ? VisualizationPanel.InteractionMode.ADD_LINE
                        : VisualizationPanel.InteractionMode.NONE));
        editMenu.add(addLineModeItem);
        moveStrokeModeItem = new JCheckBoxMenuItem("Move Line (drag to reposition)");
        moveStrokeModeItem.setToolTipText("Drag a line (it highlights cyan under the cursor) to move it. "
                + "Right-click a line for Duplicate. Undoable.");
        moveStrokeModeItem.addActionListener(e -> visPanel.setInteractionMode(
                moveStrokeModeItem.isSelected()
                        ? VisualizationPanel.InteractionMode.MOVE_STROKE
                        : VisualizationPanel.InteractionMode.NONE));
        editMenu.add(moveStrokeModeItem);
        menuBar.add(editMenu);

        JMenu machineMenu = new JMenu("Machine");
        machineMenu.setMnemonic(KeyEvent.VK_M);
        connectMenuItem = tip(menuItem("Connect", e -> onConnectToggle(), false),
                "Open or close the serial connection to the plotter.");
        machineMenu.add(connectMenuItem);
        machineMenu.add(tip(menuItem("Find Starting Corner (Home)", e -> onHome(), true),
                "Find the machine's known starting corner using its limit switches."));
        machineMenu.add(menuItem("Review firmware limits...", e -> onReviewFirmwareLimits(), false));
        machineMenu.add(menuItem("Mark reference uncertain",e->{if(plotJobController.backend() instanceof GcodeBackend backend){backend.invalidateSafetyReview();invalidateReadiness();showFeedback("Reference marked uncertain. Re-establish it and review firmware/work origin before motion.");refreshGuidance();}},false));
        machineMenu.addSeparator();
        machineMenu.add(tip(menuItem("Check Before Plotting...", e -> onPreflightWizard(), true),
                "Walk through connect / home / frame-the-job / pen-and-paper checks before starting a plot."));
        machineMenu.add(tip(setupMenuItem=menuItem("Setup Wizard...", e -> onSetupWizard(), false),
                "Guided first-time setup: machine size, origin, orientation, pen mode and speeds."));
        machineMenu.add(tip(menuItem("Calibrate Axes...", e -> onCalibrateAxesWizard(), false),
                "Check that the axes move the right direction, and correct steps/mm if a commanded "
                        + "move doesn't match the measured distance."));
        machineMenu.add(tip(menuItem("Test Color Stations...", e -> onTestStationsWizard(), true),
                "Drive the head to each refill station to confirm the brush lands over the pot; "
                        + "nudge any that are off and save the corrected position."));
        menuBar.add(machineMenu);

        JMenu viewMenu = new JMenu("View");
        viewMenu.setMnemonic(KeyEvent.VK_V);
        showTravelItem = new JCheckBoxMenuItem("Show Travel Overlay");
        showTravelItem.setToolTipText("Draw pen-up moves as dashed lines coloured by distance "
                + "(green=short, orange=medium, red=long). Shows travel efficiency % in the HUD.");
        showTravelItem.addActionListener(e -> visPanel.setShowTravelOverlay(showTravelItem.isSelected()));
        viewMenu.add(showTravelItem);
        viewMenu.add(menuItem("Show Workflow Guidance", e -> resetGuidance(), false));
        menuBar.add(viewMenu);

        JMenu settingsMenu = new JMenu("Settings");
        settingsMenu.setMnemonic(KeyEvent.VK_S);
        settingsMenu.add(preferencesMenuItem=menuItem("Preferences...", e -> onOpenSettings(), true));
        settingsMenu.addSeparator();
        settingsMenu.add(menuItem("Import Machine Settings...", e -> onImportMachineSettings(), true));
        settingsMenu.add(menuItem("Export Machine Settings...", e -> MachineSettingsTransfer.exportSettings(this,config,this::showFeedback), true));
        menuBar.add(settingsMenu);

        JMenu helpMenu = new JMenu("Help");
        helpMenu.setMnemonic(KeyEvent.VK_H);
        helpMenu.add(actionItem("Getting Started (Offline)...", () -> {
            try {
                openResource(org.trostheide.gantry.app.help.OfflineHelp.guide().toUri(), "Getting Started (Offline)");
            } catch (IOException error) {
                info(error.getMessage());
            }
        }));
        addHelpMenuItems(helpMenu, this::onGuidedFirstPlot, this::onShowHelp,
                uri -> openResource(uri, uri.getHost()), this::onCopyDiagnostics, this::onShowAbout);
        menuBar.add(helpMenu);

        return menuBar;
    }

    /** Builds a menu item, optionally registering it to be disabled while a plot is running. */
    private JMenuItem menuItem(String label, ActionListener listener, boolean disableDuringPlot) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(listener);
        return disableDuringPlot ? disableDuringPlot(item) : item;
    }

    /** Attaches a hover tooltip to a menu item and returns it, so format/flow help is one mouse-over away. */
    private static JMenuItem tip(JMenuItem item, String tooltip) {
        item.setToolTipText(tooltip);
        return item;
    }

    /** Attaches a keyboard accelerator to a menu item and returns it. */
    private static JMenuItem accel(JMenuItem item, int keyCode, int modifiers) {
        item.setAccelerator(javax.swing.KeyStroke.getKeyStroke(keyCode, modifiers));
        return item;
    }

    static void addHelpMenuItems(JMenu helpMenu, Runnable guidedFirstPlot, Runnable userGuide,
                                 Consumer<URI> resourceOpener, Runnable copyDiagnostics, Runnable about) {
        helpMenu.add(actionItem("Guided First Plot...", guidedFirstPlot));
        helpMenu.add(actionItem("User Guide...", userGuide));
        helpMenu.add(PlotterResourceLinks.buildMenu(resourceOpener));
        helpMenu.addSeparator();
        helpMenu.add(actionItem("Copy Diagnostics", copyDiagnostics));
        helpMenu.add(actionItem("About Gantry...", about));
    }

    private static JMenuItem actionItem(String label, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> action.run());
        return item;
    }

    private void openResource(URI uri, String label) {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            showResourceLinkFallback(uri, label, "Desktop browser integration is not available.");
            return;
        }
        try {
            Desktop.getDesktop().browse(uri);
            showFeedback("Opened " + label + " in your browser: " + uri);
        } catch (IOException | SecurityException ex) {
            showResourceLinkFallback(uri, label, ex.getMessage());
        }
    }

    private void showResourceLinkFallback(URI uri, String label, String reason) {
        String message = "Could not open " + label + " automatically";
        if (reason != null && !reason.isBlank()) {
            message += ": " + reason;
        }
        message += "\n\nCopy this link:\n" + uri;
        JOptionPane.showMessageDialog(this, message, "Plotter Resource", JOptionPane.INFORMATION_MESSAGE);
    }

    private void onExit() {
        if (requestClose()) SwingUtilities.getWindowAncestor(this).dispose();
    }

    public boolean requestClose() {
        if(plotJobController.isMachineBusy() || plotting || manualActions>0){
            if(!closeRequested){
                closeRequested=true;onStopPlot();
                javax.swing.Timer wait=new javax.swing.Timer(100,null);
                wait.addActionListener(e->{
                    if(plotJobController.isMachineBusy() || plotting || manualActions>0)return;
                    wait.stop();closeRequested=false;
                    if(outcome==WorkspacePresentation.Phase.FAILED){blocked("Machine cleanup failed. Review the machine state before closing.");return;}
                    Window window=SwingUtilities.getWindowAncestor(this);
                    if(window!=null)window.dispatchEvent(new java.awt.event.WindowEvent(window,java.awt.event.WindowEvent.WINDOW_CLOSING));
                });wait.start();
            }
            return false;
        }
        if (!fileWorkflow.confirmReplacement()) return false;
        if (!recoveryDeferred && recoveryFile.exists()) recoveryFile.delete();
        return true;
    }

    private void onShowHelp() {
        new HelpDialog(SwingUtilities.getWindowAncestor(this)).setVisible(true);
    }

    private void onCopyDiagnostics() {
        try {
            new SupportDiagnosticsClipboardAction(Toolkit.getDefaultToolkit().getSystemClipboard(),
                    this::buildSupportDiagnostics, this::showFeedback).copy();
            log("Copied support diagnostics to clipboard.");
        } catch (IllegalStateException | HeadlessException ex) {
            error("Could not copy diagnostics to clipboard: " + ex.getMessage());
        }
    }

    private String buildSupportDiagnostics() {
        String consoleText = console.getText();
        return SupportDiagnostics.build(new SupportDiagnostics.Snapshot(
                appVersion(), config, plotJobController.isConnected(),
                SupportDiagnostics.lastErrorFromConsole(consoleText), consoleText));
    }

    private static String appVersion() {
        Package pkg = PlotterPanel.class.getPackage();
        String version = pkg == null ? null : pkg.getImplementationVersion();
        return version == null || version.isBlank() ? "1.0.0-dev" : version;
    }

    private void onShowAbout() {
        String message = "Gantry\nVersion " + appVersion() + "\n\nA pen-plotter control and SVG-to-G-code pipeline.";
        JOptionPane.showMessageDialog(this, message, "About Gantry", JOptionPane.INFORMATION_MESSAGE);
    }

    /**
     * Pre-plot wizard (roadmap Phase 14): an optional, repeatable walk through the steps that
     * matter before every job — connect, home, trace the job's outline pen-up so the operator can
     * check paper placement, confirm pen/paper/layers by eye, then start. Every step calls the
     * exact same {@link PlotService}/backend methods the non-wizard buttons use; nothing here is a
     * second code path.
     */
    private void onPreflightWizard() {
        if(outcome==WorkspacePresentation.Phase.COMPLETE && displayedHistoricalJob!=null)pendingJob=displayedHistoricalJob;
        outcome=null;checking=true;
        workspace.showView("Check");refreshGuidance();
    }

    private void showInkCoverage() {
        PlotJobHistory.Job reviewed = reviewedJob();
        ProcessorOutput output = reviewed == null ? preparePlotOutput() : reviewed.output();
        if (output == null || output.layers().isEmpty()) {
            blocked("Select at least one layer before analyzing ink overlap.");
            return;
        }
        PlotSettings settings = reviewed == null ? config.toPlotSettings() : reviewed.settings();
        if (reviewed == null) settings.alignmentOffsetOverride = new double[] {
                visPanel.getAlignOffsetX(), visPanel.getAlignOffsetY()};
        List<InkCoverageAnalyzer.PenSpec> pens = new ArrayList<>();
        if (reviewed == null) {
            for (int index : documentSession.selectedLayerIndices()) {
                PenLibrary.Pen pen = documentSession.penLibrary().penForLayer(index);
                pens.add(new InkCoverageAnalyzer.PenSpec(pen.id(), pen.name(), pen.widthMm()));
            }
        } else {
            for (int i = 0; i < output.layers().size(); i++) {
                PlotJobHistory.PenSnapshot pen = i < reviewed.pens().size() ? reviewed.pens().get(i) : null;
                pens.add(pen == null
                        ? new InkCoverageAnalyzer.PenSpec("legacy-" + i, output.layers().get(i).id(), .3)
                        : new InkCoverageAnalyzer.PenSpec(pen.id(), pen.name(), pen.widthMm()));
            }
        }
        InkCoverageDialog.show(SwingUtilities.getWindowAncestor(this), output, settings, pens);
    }

    /** Sends a pen-up rectangle around the job's current bounds, reusing the existing baked overlay. */
    private void frameJob() {
        if(!historicalCompatible()){blocked("Stored job geometry differs from this machine. Return to artwork before framing.");return;}
        if (documentSession.currentOutput() == null && reviewedJob()==null) {
            log("ERROR: No drawing loaded.");
            return;
        }
        // Frame exactly what Start would plot: same layer selection, same transform/alignment, and
        // the same soft-clamp-to-bed that the plot pipeline applies, so the trace can never command
        // the head outside the machine even if the drawing overhangs the bed.
        PlotJobHistory.Job reviewed = reviewedJob();
        ProcessorOutput toFrame = reviewed==null?preparePlotOutput():reviewed.output();
        PlotSettings settings = reviewed==null?config.toPlotSettings():reviewed.settings();
        if(reviewed==null)settings.alignmentOffsetOverride = new double[] { visPanel.getAlignOffsetX(), visPanel.getAlignOffsetY() };
        double[] bounds = new PlotService(plotJobController.backend(), settings).computeFrameBounds(toFrame);
        if (bounds == null) {
            log("ERROR: Nothing to frame (no drawable points in the selected layers).");
            return;
        }
        double minX = bounds[0], maxX = bounds[1], minY = bounds[2], maxY = bounds[3];
        runOnBackend("Frame artwork", b -> {
            b.validateWorkEnvelope(minX,minY,maxX,maxY);
            b.penup();
            b.moveto(minX, minY);
            b.moveto(maxX, minY);
            b.moveto(maxX, maxY);
            b.moveto(minX, maxY);
            b.moveto(minX, minY);
            log(String.format("Submitted frame around job bounds: (%.1f, %.1f) to (%.1f, %.1f)", minX, minY, maxX, maxY));
        });
    }

    /**
     * Machine setup wizard (roadmap Phase 15). Walks the {@link SettingsPanel} fields in a sensible
     * first-run order — connection → geometry → pen/speed — by re-parenting the real section panels
     * into wizard steps (so there is exactly one set of settings widgets, no duplication). On Finish
     * it commits, persists and applies the config exactly like {@code Settings > Preferences…}.
     */
    private boolean connectionSettingsEditable() {
        return !connecting && !plotting && !plotJobController.isConnected() && !plotJobController.isMachineBusy();
    }

    private boolean isSimulation() {
        return plotJobController.isConnected() ? plotJobController.backend().isSimulation() : config.mock;
    }

    private boolean requiresControllerStatus() { return plotJobController.backend() instanceof GcodeBackend; }
    private String simulationName() { return config.serialSimulator ? "Serial GRBL simulator" : "Mock simulator"; }

    private void onSetupWizard() {
        if(!connectionSettingsEditable()){blocked("Disconnect the plotter before running machine setup.");return;}
        new SetupWorkflow(config, this::saveSetupConfig, this::onCalibrateAxesWizard)
                .show(SwingUtilities.getWindowAncestor(this));
    }

    private void onGuidedFirstPlot() {
        if (plotting || connecting || plotJobController.isMachineBusy()) {
            blocked("Wait for the connection or active operation to finish before starting guided practice.");
            return;
        }
        if (plotJobController.isConnected()) {
            blocked("Disconnect the plotter before starting no-hardware guided practice.");
            return;
        }
        if (!fileWorkflow.confirmReplacement()) return;
        config.mock = true;
        fileWorkflow.clearProjectPath();
        applyConfigToVis();
        ProcessorOutput sample = PracticeArtwork.create();
        documentEditor.replace(sample);
        documentSession.clearSource();
        resetReplot();
        visPanel.loadFromOutput(sample);
        visPanel.setContentMotorMin(0, 0);
        refreshDocumentUi();
        showFeedback("Simulation practice ready — connect the simulator to try plotting. No physical hardware will move.");
    }

    private void saveSetupConfig(GantryConfig updated) {
        if(!connectionSettingsEditable())throw new IllegalStateException("Disconnect the plotter before applying machine setup. Settings were not changed.");
        boolean orientationChanged = updated.coordinateVersion != config.coordinateVersion;
        if (!reviewArtworkOrientationChange(updated))
            throw new java.util.concurrent.CancellationException("Artwork orientation change cancelled.");
        updated.inspectorWidth=config.inspectorWidth;updated.diagnosticsOpen=config.diagnosticsOpen;updated.machinePanelPinned=config.machinePanelPinned;
        try { ConfigStore.save(updated, configFile); }
        catch (IOException ex) { throw new java.io.UncheckedIOException("Machine setup could not be saved. Settings were not applied: " + ex.getMessage(), ex); }
        config = updated;
        if (orientationChanged) resetReplot();
        WorkspaceStyle.install(config);for(Window window:Window.getWindows())SwingUtilities.updateComponentTreeUI(window);visPanel.setBackground(CanvasPalette.BACKGROUND);refreshCanvasPalette();
        applyConfigToVis();
        log("Machine setup saved and applied.");
        showFeedback("Machine setup saved. Gantry is ready for artwork.");
    }

    /**
     * Axis calibration wizard (roadmap Phase 16). Two halves: a direction sanity-check (jog +X/+Y
     * and, if the machine moved the wrong way, offer to flip the matching invert flag) and a
     * measure-and-correct scale calibration per axis (command a known distance, enter what was
     * actually measured, preview the corrected GRBL {@code $100}/{@code $101} steps/mm, and write
     * it). Requires a live connection — the scale half reads/writes GRBL settings over serial.
     */
    private void onCalibrateAxesWizard() {
        new CalibrationWorkflow(SwingUtilities.getWindowAncestor(this), config,
                plotJobController::isConnected, this::onConnectToggle, this::runOnBackend,
                this::log, this::applyConfigToVis, this::saveCalibrationConfig, plotJobController::isMachineBusy, this::onStopPlot,
                ()->plotJobController.backend() instanceof GcodeBackend, this::onReviewFirmwareLimits).show();
    }

    private void saveCalibrationConfig() {
        try {
            ConfigStore.save(config, configFile);
        } catch (IOException ex) {
            log("WARNING: Failed to save config: " + ex.getMessage());
        }
    }

    /**
     * Watercolor station test-run wizard (roadmap Phase 17, Half B). Requires a live connection.
     * Walks each configured refill station: a pen-up dry visit to eyeball alignment, an optional wet
     * dip running the station's real behaviour, and per-axis nudge buttons that move the head <em>and
     * </em> update the station's stored coordinates. Corrected coordinates are written back to
     * {@code config.stations} on Finish, so a misplaced pot found here is fixed for good.
     */
    private void onTestStationsWizard() {
        new StationTestWorkflow(config, plotJobController::isConnected, this::runOnBackend,
                this::persistStationsAndRefresh, this::log, plotJobController::isMachineBusy, this::onStopPlot,
                ()->plotJobController.backend() instanceof GcodeBackend, this::onReviewFirmwareLimits)
                .show(SwingUtilities.getWindowAncestor(this), this);
    }

    /**
     * Caps a section's maximum height to its preferred height so BoxLayout won't stretch it
     * vertically, and pins it to the left so a panel narrower than the column (e.g. one with a
     * FlowLayout/BoxLayout that doesn't fill the available width) doesn't get centered and have
     * its right edge clipped by the column's fixed width.
     */
    private static <T extends JComponent> T capHeight(T component) {
        Dimension pref = component.getPreferredSize();
        component.setMaximumSize(new Dimension(Integer.MAX_VALUE, pref.height));
        component.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        return component;
    }

    /** Registers controls so they get disabled while a plot is running, then returns them for layout. */
    private <T extends JComponent> T disableDuringPlot(T component) {
        plotDisabledControls.add(component);
        return component;
    }

    /** Registers controls that only make sense once a backend connection is established. */
    private <T extends JComponent> T requireConnection(T component) {
        connectionRequiredControls.add(component);
        component.setEnabled(false);
        return component;
    }

    /**
     * Edit > Optimize Loaded Commands...: prompts for simplify tolerance / reorder, then runs
     * {@link #onOptimize()}. Was previously a permanent panel in the command column; moved here
     * since it's an occasional, destructive transform like Process SVG and Map Colors, not
     * something needed at a glance.
     */
    private void onOptimizeDialog() { dialogs.optimize(); }

    private void syncInteractionMode(VisualizationPanel.InteractionMode mode) {
        if (hatchRegionModeItem == null) return;
        hatchRegionModeItem.setSelected(mode == VisualizationPanel.InteractionMode.HATCH);
        deleteStrokeModeItem.setSelected(mode == VisualizationPanel.InteractionMode.DELETE_STROKE);
        addLineModeItem.setSelected(mode == VisualizationPanel.InteractionMode.ADD_LINE);
        moveStrokeModeItem.setSelected(mode == VisualizationPanel.InteractionMode.MOVE_STROKE);
    }

    /**
     * A station marker was dragged on the canvas (Phase 17 Half A). Rewrite that station's x/y in
     * the live {@code config.stations} map — preserving every other field — persist, and re-push so
     * the canvas and the Settings station table stay in lockstep.
     */
    private void onStationMovedOnCanvas(String name, double x, double y) {
        StationConfig s = config.stations.get(name);
        if (s == null) return;
        config.stations.put(name, new StationConfig(round2(x), round2(y), s.zDown(), s.behavior(),
                s.color(), s.dwellMs(), s.swirlRadius()));
        persistStationsAndRefresh();
        log(String.format("Station '%s' moved to (%.1f, %.1f) mm", name, round2(x), round2(y)));
    }

    /** "Add station here" from the canvas context menu: insert a new station at the clicked mm. */
    private void onStationAddedOnCanvas(double x, double y) {
        // Generate a unique default name so it never collides with an existing station.
        String base = "station";
        int n = config.stations.size() + 1;
        String name = base + n;
        while (config.stations.containsKey(name)) {
            n++;
            name = base + n;
        }
        config.stations.put(name, new StationConfig(round2(x), round2(y), 30, "simple_dip",
                null, StationConfig.DEFAULT_DWELL_MS, StationConfig.DEFAULT_SWIRL_RADIUS));
        persistStationsAndRefresh();
        log(String.format("Added station '%s' at (%.1f, %.1f) mm — set its colour/behaviour in Settings",
                name, round2(x), round2(y)));
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private void persistStationsAndRefresh() {
        try {
            ConfigStore.save(config, configFile);
        } catch (IOException ex) {
            log("WARNING: Failed to save station change: " + ex.getMessage());
        }
        applyConfigToVis();
    }

    private void refreshLayerSelector() {
        List<Integer> selected=documentSession.selectedLayerIndices();
        plotControls.rebuild(documentSession.currentOutput(), visPanel, plotting);
        plotControls.setSelectedLayers(selected);
    }

    private void onLayerSelectionChanged() {
        applyLayerFilter();
        invalidateReadiness();
        refreshTimeEstimate();
        refreshGuidance();
    }

    private void onProjectSettingsChanged() {
        invalidateReadiness();
        resetReplot();
        documentSession.markDirty();
        scheduleRecovery();
        updateDirtyIndicator();
        refreshGuidance();
    }

    private void applyLayerFilter() {
        documentSession.selectLayers(selectedLayerIndices());
        visPanel.setSelectedLayers(selectedLayerIndices());
    }

    private List<Integer> selectedLayerIndices() {
        return plotControls.selectedLayers();
    }

    /** Recomputes and displays the pre-plot time estimate (total + per-layer, via tooltip). */
    private void refreshTimeEstimate() {
        PlotJobHistory.Job reviewed = reviewedJob();
        ProcessorOutput output = reviewed == null ? preparePlotOutput() : reviewed.output();
        if (output == null) {
            plotProgress.setEstimate(null);
            plotControls.setTime("Est: --:--");
            return;
        }
        PlotSettings settings = reviewed == null ? config.toPlotSettings() : reviewed.settings();
        if (reviewed == null) settings.alignmentOffsetOverride = new double[] {
                visPanel.getAlignOffsetX(), visPanel.getAlignOffsetY() };
        TimeEstimator.PlotEstimate currentEstimate = TimeEstimator.estimate(output, config.gcode, settings);
        plotProgress.setEstimate(currentEstimate);
        String estimateText = "Est: " + TimeEstimator.format(currentEstimate.atSpeedPercent(speedPercent));
        StringBuilder tooltip = new StringBuilder("<html>" + (reviewed == null ? "" : "Stored job, current pen and speeds.<br>") + "Per-layer estimate:<br>");
        for (TimeEstimator.LayerEstimate le : currentEstimate.layers()) {
            tooltip.append(WorkspaceStyle.escape(le.layerId())).append(": ").append(TimeEstimator.format(le.atSpeedPercent(speedPercent))).append("<br>");
        }
        tooltip.append("Total: ").append(TimeEstimator.format(currentEstimate.atSpeedPercent(speedPercent)));
        if (speedPercent != 100) {
            tooltip.append(" (at ").append(speedPercent).append("% speed)");
        }
        tooltip.append("</html>");
        plotControls.setTime(estimateText, tooltip.toString());
    }

    /** Updates the plot view with live elapsed/remaining time while a plot is running. */
    private void updateTimeLabelDuringPlot() {
        plotControls.setTime(plotProgress.liveText(System.currentTimeMillis(), speedPercent));
    }

    private static TitledBorder section(String title) {
        TitledBorder border = BorderFactory.createTitledBorder(title);
        border.setTitleFont(border.getTitleFont().deriveFont(Font.BOLD, 11f));
        return border;
    }

    // --- Actions ---------------------------------------------------------

    /** Creates a file chooser starting in the last directory a file was opened/saved in. */
    private void onLoadCommands() { fileWorkflow.loadCommands(); }
    private void onImportSvg() { fileWorkflow.importSvg(); }
    private void onAppendSvg() { fileWorkflow.appendSvg(); }
    private void onImportImage() { fileWorkflow.importImage(); }
    private void onReVectorizeImage() { fileWorkflow.revectorize(); }
    private void onEditProcessSvg() { fileWorkflow.reprocessSvg(); }
    private void onReprocessSelectedArtwork() {
        CompositionArtwork selected=visPanel.selectedArtwork();
        if(selected!=null&&selected.sourcePath()!=null&&selected.importOptions()!=null){fileWorkflow.reprocessArtwork(selected);return;}

        if (documentSession.currentOutput() == null || documentSession.artworks().isEmpty()) {
            info("Import or append artwork first.");
            return;
        }
        List<CompositionArtwork> candidates = documentSession.artworks().stream()
                .filter(artwork -> artwork.sourcePath() != null && artwork.importOptions() != null)
                .toList();
        if (candidates.isEmpty()) {
            info("No artwork in this document has saved SVG import provenance.");
            return;
        }
        JComboBox<String> chooser = new JComboBox<>(candidates.stream()
                .map(PlotterPanel::artworkSummary)
                .toArray(String[]::new));
        int choice = JOptionPane.showConfirmDialog(this, chooser, "Re-process Selected Artwork",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (choice == JOptionPane.OK_OPTION) fileWorkflow.reprocessArtwork(candidates.get(chooser.getSelectedIndex()));
    }
    private void onEditLayerSettings(int layerIndex) {
        JOptionPane.showMessageDialog(this,buildLayerSettingsPanel(layerIndex),"Pen settings",JOptionPane.PLAIN_MESSAGE);
    }
    private JComponent buildLayerSettingsPanel(int layerIndex) {
        ProcessorOutput output = documentSession.currentOutput();
        if (output == null || layerIndex < 0 || layerIndex >= output.layers().size()) return new JPanel();
        Layer layer = output.layers().get(layerIndex);
        List<String> stationIds = new ArrayList<>(config.stations.keySet());
        if (layer.stationId() != null && !layer.stationId().isBlank() && !stationIds.contains(layer.stationId())) {
            stationIds.add(0, layer.stationId());
        }
        JComboBox<String> station = new JComboBox<>(stationIds.toArray(new String[0]));
        station.setEditable(true);
        station.setSelectedItem(layer.stationId());
        JSpinner distance = new JSpinner(new SpinnerNumberModel(
                layer.maxDrawDistance(), 0.0, 100000.0, 10.0));
        distance.setEditor(new JSpinner.NumberEditor(distance, "0.0"));
        JSpinner penWidth = new JSpinner(new SpinnerNumberModel(
                visPanel.penWidthForLayer(layerIndex), 0.05, 5.0, 0.05));
        penWidth.setEditor(new JSpinner.NumberEditor(penWidth, "0.00"));
        JComboBox<String> dipBehavior = new JComboBox<>(new String[] {"simple_dip", "dip_swirl", "rinse"});
        dipBehavior.setEditable(true);
        String inheritedBehavior = config.stations.containsKey(layer.stationId())
                ? config.stations.get(layer.stationId()).behavior() : "simple_dip";
        dipBehavior.setSelectedItem(layer.dipBehavior() == null || layer.dipBehavior().isBlank()
                ? inheritedBehavior : layer.dipBehavior());
        JPanel form = new JPanel(new GridLayout(0, 2, 8, 8));
        JPanel watercolor=new JPanel(new GridLayout(0,2,8,8));
        watercolor.add(new JLabel("Refill station")); watercolor.add(station);
        watercolor.add(new JLabel("Dipping pattern")); watercolor.add(dipBehavior);
        watercolor.add(new JLabel("Max drawing distance (mm)")); watercolor.add(distance);
        form.add(new JLabel("Pen / nib width (mm)")); form.add(penWidth);
        JLabel hint = new JLabel("0 disables automatic refills");
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        watercolor.add(new JLabel());watercolor.add(hint);
        JCheckBox showWatercolor=new JCheckBox("Watercolor / refill settings",layer.maxDrawDistance()>0);
        watercolor.setVisible(showWatercolor.isSelected());
        JPanel content=new JPanel(new BorderLayout(8,8));content.add(form,BorderLayout.NORTH);
        JPanel options=new JPanel(new BorderLayout());options.add(showWatercolor,BorderLayout.NORTH);options.add(watercolor,BorderLayout.CENTER);content.add(options,BorderLayout.CENTER);
        showWatercolor.addActionListener(e->{watercolor.setVisible(showWatercolor.isSelected());content.revalidate();});
        JButton apply=WorkspaceStyle.button("Apply pen settings",()->{});
        apply.addActionListener(event->{
        if(plotting || documentSession.currentOutput()!=output){blocked("Select the layer again before editing its pen settings.");return;}
        try {penWidth.commitEdit();distance.commitEdit();}catch(java.text.ParseException invalid){blocked("Enter valid pen values before applying.");return;}
        Object stationValue = station.getEditor().getItem();
        String stationId = stationValue == null ? "" : stationValue.toString().trim();
        double maxDistance = ((Number) distance.getValue()).doubleValue();
        if (maxDistance > 0 && stationId.isEmpty()) {
            blocked("Choose a refill station before enabling automatic refills.");
            return;
        }
        double widthMm = ((Number) penWidth.getValue()).doubleValue();
        String behavior = String.valueOf(dipBehavior.getEditor().getItem()).trim();
        if (behavior.isEmpty()) behavior = "simple_dip";
        String oldStation = layer.stationId() == null ? "" : layer.stationId().trim();
        String oldBehavior = layer.dipBehavior() == null || layer.dipBehavior().isBlank()
                ? inheritedBehavior : layer.dipBehavior();
        boolean refillChanged = !stationId.equals(oldStation) || maxDistance != layer.maxDrawDistance()
                || !behavior.equals(oldBehavior);
        // A width-only edit must not rebuild (or remove manually supplied) refill commands.
        Layer configured = refillChanged ? LayerRefillPlanner.configure(layer, stationId, maxDistance, behavior) : layer;
        List<Layer> layers = new ArrayList<>(output.layers());
        layers.set(layerIndex, configured);
        Metadata metadata = output.metadata();
        int commandCount = layers.stream().mapToInt(item -> item.commands().size()).sum();
        ProcessorOutput updated = new ProcessorOutput(new Metadata(metadata.source(), metadata.generatedAt(),
                metadata.stationId(), metadata.units(), commandCount, metadata.bounds()), layers);
        documentEditor.snapshot();
        documentEditor.update(updated);
        List<Double> widths = new ArrayList<>(documentSession.penWidthsMm());
        widths.set(layerIndex, widthMm);
        documentSession.setPenWidthsMm(widths);
        onDocumentEdited();
        visPanel.setPenWidthForLayer(layerIndex, widthMm);
        visPanel.repaint();
        documentEditor.historyAvailability();
        log(String.format("Layer '%s': station '%s', pattern '%s', refill every %.1f mm, pen width %.2f mm.",
                layer.id(), stationId, behavior, maxDistance, widthMm));
        showUndoFeedback("Pen settings updated for " + layer.id() + ".");
        });
        content.add(apply,BorderLayout.SOUTH);
        penWidth.getAccessibleContext().setAccessibleName("Pen width in millimetres");
        return content;
    }
    private void onOpenProject() { fileWorkflow.openProject();updateDirtyIndicator(); }
    private void onSaveProject() {
        fileWorkflow.saveProject();
        if (!recoveryDeferred && !documentSession.isDirty() && recoveryFile.exists()) recoveryFile.delete();
        updateDirtyIndicator();
    }
    private void onExportCommands() { fileWorkflow.exportCommands(); }

    private void onTransformArtwork() {
        if (documentSession.currentOutput() == null || documentSession.artworks().isEmpty()) {
            info("Import or append artwork first.");
            return;
        }
        List<CompositionArtwork> artworks = documentSession.artworks();
        JComboBox<String> chooser = new JComboBox<>(artworks.stream()
                .map(artwork -> artwork.label() + " — layers " + artwork.layerIndices().stream()
                        .map(i -> Integer.toString(i + 1)).toList())
                .toArray(String[]::new));
        JTextField x = new JTextField("0", 8);
        JTextField y = new JTextField("0", 8);
        JTextField scale = new JTextField("1.0", 8);
        JCheckBox mirror = new JCheckBox("Mirror horizontally");
        chooser.addActionListener(e -> fillArtworkTransformFields(artworks.get(chooser.getSelectedIndex()), x, y, scale, mirror));
        fillArtworkTransformFields(artworks.get(0), x, y, scale, mirror);

        JPanel form = new JPanel(new GridLayout(0, 2, 6, 6));
        form.add(new JLabel("Artwork")); form.add(chooser);
        form.add(new JLabel("X position (mm)")); form.add(x);
        form.add(new JLabel("Y position (mm)")); form.add(y);
        form.add(new JLabel("Scale")); form.add(scale);
        form.add(new JLabel("Mirror")); form.add(mirror);
        int choice = JOptionPane.showConfirmDialog(this, form, "Transform Artwork",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (choice == JOptionPane.OK_OPTION) transformArtwork(artworks.get(chooser.getSelectedIndex()), x, y, scale, mirror);
    }

    private void onArtworkGroups() {
        if (documentSession.currentOutput() == null || documentSession.artworks().isEmpty()) {
            info("Import or append artwork first.");
            return;
        }
        ArtworkGroupsPanel panel = new ArtworkGroupsPanel(documentSession.artworks(), new ArtworkGroupsPanel.Actions(
                artwork -> showTransformArtworkDialog(artwork),
                fileWorkflow::reprocessArtwork,
                this::renameArtwork, this::onEditQuickArtwork));
        JOptionPane.showMessageDialog(this, panel, "Artwork Groups", JOptionPane.PLAIN_MESSAGE);
    }

    private void onCreateQuickArtwork() {
        onCreateQuickArtwork(QuickArtwork.Kind.LINE);
    }

    private void onCreateQuickArtwork(QuickArtwork.Kind initialKind) {
        QuickArtwork spec = promptQuickArtwork(null, initialKind);
        if (spec == null) return;
        documentSession.appendQuickArtwork(spec);
        resetReplot();
        visPanel.loadPathsPreservingOverlay(documentSession.currentOutput());
        refreshDocumentUi();
        documentEditor.historyAvailability();
        showUndoFeedback("Quick artwork added.");
    }

    private void onEditQuickArtwork(CompositionArtwork artwork) {
        if (artwork.quickArtwork() == null) return;
        QuickArtwork spec = promptQuickArtwork(artwork.quickArtwork(), artwork.quickArtwork().kind());
        if (spec == null || spec.equals(artwork.quickArtwork())) return;
        documentSession.editQuickArtwork(artwork.id(), spec);
        resetReplot();
        visPanel.loadPathsPreservingOverlay(documentSession.currentOutput());
        refreshDocumentUi();
        documentEditor.historyAvailability();
        showUndoFeedback("Quick artwork updated.");
    }

    private QuickArtwork promptQuickArtwork(QuickArtwork original, QuickArtwork.Kind initialKind) {
        JComboBox<QuickArtwork.Kind> kind = new JComboBox<>(QuickArtwork.Kind.values());
        kind.setSelectedItem(original == null ? initialKind : original.kind());
        JTextField text = new JTextField(original == null ? "" : original.text(), 20);
        JTextField width = new JTextField(original == null ? "20" : Double.toString(original.widthMm()), 8);
        JTextField height = new JTextField(original == null ? "10" : Double.toString(original.heightMm()), 8);
        JLabel note = new JLabel("Text uses a bundled uppercase stroke font (A-Z, 0-9 and basic punctuation).");
        JLabel size = new JLabel();
        Runnable updateSize = () -> {
            if (kind.getSelectedItem() != QuickArtwork.Kind.TEXT) {
                size.setText("");
                return;
            }
            try {
                QuickArtwork spec = new QuickArtwork(QuickArtwork.Kind.TEXT, text.getText(), 0,
                        Double.parseDouble(height.getText().trim()));
                Bounds bounds = QuickArtworkGenerator.generate(spec).metadata().bounds();
                size.setText(String.format(java.util.Locale.ROOT, "Label size: %.1f × %.1f mm",
                        bounds.maxX() - bounds.minX(), bounds.maxY() - bounds.minY()));
            } catch (IllegalArgumentException ex) {
                size.setText("Enter supported text and a positive height to see the label size.");
            }
        };
        Runnable update = () -> {
            boolean isText = kind.getSelectedItem() == QuickArtwork.Kind.TEXT;
            text.setEnabled(isText);
            width.setEnabled(!isText);
            note.setVisible(isText);
            size.setVisible(isText);
            updateSize.run();
        };
        DocumentListener sizeListener = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { updateSize.run(); }
            public void removeUpdate(DocumentEvent e) { updateSize.run(); }
            public void changedUpdate(DocumentEvent e) { updateSize.run(); }
        };
        text.getDocument().addDocumentListener(sizeListener);
        height.getDocument().addDocumentListener(sizeListener);
        kind.addActionListener(e -> update.run());
        update.run();
        JPanel form = new JPanel(new GridLayout(0, 2, 8, 8));
        form.add(new JLabel("Type")); form.add(kind);
        form.add(new JLabel("Text")); form.add(text);
        form.add(new JLabel("Width (mm)")); form.add(width);
        form.add(new JLabel("Height (mm)")); form.add(height);
        form.add(note); form.add(new JLabel(""));
        form.add(size); form.add(new JLabel(""));
        while (true) {
            if (JOptionPane.showConfirmDialog(this, form, original == null ? "Create quick artwork" : "Edit quick artwork",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return null;
            try {
                QuickArtwork.Kind selected = (QuickArtwork.Kind) kind.getSelectedItem();
                double widthMm = selected == QuickArtwork.Kind.TEXT ? 0 : Double.parseDouble(width.getText().trim());
                QuickArtwork spec = new QuickArtwork(selected, text.getText(), widthMm,
                        Double.parseDouble(height.getText().trim()));
                QuickArtworkGenerator.generate(spec); // Report unsupported glyphs before changing the document.
                return spec;
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Invalid quick artwork", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private CompositionArtwork artworkById(String artworkId) {
        return documentSession.artworks().stream()
                .filter(artwork -> artwork.id().equals(artworkId)).findFirst().orElse(null);
    }

    private void showTransformArtworkDialog(CompositionArtwork artwork) {
        JTextField x = new JTextField("0", 8);
        JTextField y = new JTextField("0", 8);
        JTextField scale = new JTextField("1.0", 8);
        JCheckBox mirror = new JCheckBox("Mirror horizontally");
        fillArtworkTransformFields(artwork, x, y, scale, mirror);
        JPanel form = new JPanel(new GridLayout(0, 2, 6, 6));
        form.add(new JLabel("Artwork")); form.add(new JLabel(artwork.label()));
        form.add(new JLabel("X position (mm)")); form.add(x);
        form.add(new JLabel("Y position (mm)")); form.add(y);
        form.add(new JLabel("Scale")); form.add(scale);
        form.add(new JLabel("Mirror")); form.add(mirror);
        int choice = JOptionPane.showConfirmDialog(this, form, "Transform Artwork",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (choice == JOptionPane.OK_OPTION) transformArtwork(artwork, x, y, scale, mirror);
    }

    private void transformArtwork(CompositionArtwork artwork, JTextField x, JTextField y,
            JTextField scale, JCheckBox mirror) {
        try {
            documentSession.transformArtwork(artwork.id(), new CompositionArtwork.Transform(
                    Double.parseDouble(x.getText().trim()),
                    Double.parseDouble(y.getText().trim()),
                    Double.parseDouble(scale.getText().trim()),
                    mirror.isSelected()));
            visPanel.loadPathsPreservingOverlay(documentSession.currentOutput());
            refreshDocumentUi();
            documentEditor.historyAvailability();
            log("Transformed artwork " + artwork.label());
            showUndoFeedback("Artwork transformed.");
        } catch (NumberFormatException ex) {
            error("Transform values must be numbers. Scale must be greater than 0.");
        }
    }

    private void renameArtwork(CompositionArtwork artwork) {
        String label = JOptionPane.showInputDialog(this, "Artwork label", artwork.label());
        if (label == null || label.isBlank()) return;
        documentSession.renameArtwork(artwork.id(), label);
        refreshDocumentUi();
        documentEditor.historyAvailability();
        log("Renamed artwork " + artwork.label() + " to " + label.trim());
        showUndoFeedback("Artwork renamed.");
    }

    private static void fillArtworkTransformFields(CompositionArtwork artwork, JTextField x, JTextField y,
            JTextField scale, JCheckBox mirror) {
        x.setText(String.format("%.2f", artwork.transform().x()));
        y.setText(String.format("%.2f", artwork.transform().y()));
        scale.setText(String.format("%.3f", artwork.transform().scale()));
        mirror.setSelected(artwork.transform().mirror());
    }

    static String artworkSummary(CompositionArtwork artwork) {
        Bounds bounds = artwork.bounds();
        String size = bounds == null ? "unknown size" : String.format("%.1f × %.1f mm",
                Math.max(0, bounds.maxX() - bounds.minX()), Math.max(0, bounds.maxY() - bounds.minY()));
        return artwork.label() + " — " + artwork.layerIndices().size() + " layer(s), " + size;
    }

    private void onOptimize(ApplicationDialogs.OptimizeOptions options) {
        if (documentSession.currentOutput() == null) {
            info("Open a Commands (JSON) file or Import SVG first.");
            return;
        }
        double tolerance = options.tolerance();
        boolean reorder = options.reorder();
        double mergeTolerance = options.mergeTolerance();
        ProcessorOutput original = documentSession.currentOutput();

        busyTasks.runCancellable("Optimize", cancellationRequested -> {
            OptimizeStage.Stats before = OptimizeStage.computeStats(original, cancellationRequested);
            ProcessorOutput optimized = OptimizeStage.optimize(original, tolerance, reorder,
                    mergeTolerance, cancellationRequested);
            OptimizeStage.Stats after = OptimizeStage.computeStats(optimized, cancellationRequested);
            return new OptimizationResult(optimized, before, after);
        }, result -> applyOptimization(result), () ->
                showFeedback("Optimization cancelled. Artwork was not changed."));
    }

    private void applyOptimization(OptimizationResult result) {
        snapshotForUndo();
        updateDocument(result.output());

        visPanel.loadPathsPreservingOverlay(documentSession.currentOutput());
        refreshLayerSelector();
        overlayControls.refreshPosition();
        refreshTimeEstimate();

        OptimizeStage.Stats before = result.before();
        OptimizeStage.Stats after = result.after();
        double travelSavedPct = before.travelDistanceMm() <= 0 ? 0
                : 100.0 * (before.travelDistanceMm() - after.travelDistanceMm()) / before.travelDistanceMm();
        log(String.format(
                "Optimized: travel %.1fmm -> %.1fmm (%.1f%% saved), points %d -> %d, strokes %d -> %d",
                before.travelDistanceMm(), after.travelDistanceMm(), travelSavedPct,
                before.pointCount(), after.pointCount(),
                before.strokeCount(), after.strokeCount()));
        showUndoFeedback("Artwork optimized.");
    }

    private void onImportMachineSettings() {
        MachineSettingsTransfer.importSettings(this,()->config,
                ()->!connecting&&!plotJobController.isConnected()&&!plotJobController.isMachineBusy()&&manualActions==0,
                imported->{
                    try { ConfigStore.save(imported,configFile); }
                    catch(IOException ex){throw new java.io.UncheckedIOException("Could not save imported settings: "+ex.getMessage(),ex);}
                    config=imported;resetReplot();applyConfigToVis();refreshGuidance();
                    showFeedback("Machine settings imported. Review the serial port before connecting.");
                });
    }

    private void onOpenSettings() {
        if(connecting || plotting || plotJobController.isMachineBusy()){blocked("Wait for the active connection or operation before opening Preferences.");return;}
        dialogs.settings();
    }

    private boolean reviewArtworkOrientationChange(GantryConfig updated) {
        return updated.coordinateVersion == config.coordinateVersion || JOptionPane.showConfirmDialog(this,
                "Changing artwork orientation changes plotted output and jog direction mapping.\n"
                + "Existing paths and projects are not rewritten. Review the preview, then recheck\n"
                + "direction and frame with the pen raised before plotting. Apply this change?",
                "Review artwork orientation change", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION;
    }

    private void saveSettings(GantryConfig updated) {
        if(connecting || plotting || plotJobController.isMachineBusy()) {
            blocked("Wait for the active connection or operation before applying Preferences. Settings were not changed.");return;
        }
        if(plotJobController.isConnected() && (updated.coordinateVersion!=config.coordinateVersion || updated.mock!=config.mock || updated.serialSimulator!=config.serialSimulator
                || !java.util.Objects.equals(updated.gcode.serialPort,config.gcode.serialPort)
                || updated.gcode.baudRate!=config.gcode.baudRate)) {
            blocked("Disconnect the plotter before changing connection or artwork orientation settings. Settings were not changed.");return;
        }
        boolean orientationChanged = updated.coordinateVersion != config.coordinateVersion;
        if (!reviewArtworkOrientationChange(updated)) return;
        updated.inspectorWidth=config.inspectorWidth;updated.diagnosticsOpen=config.diagnosticsOpen;updated.machinePanelPinned=config.machinePanelPinned;
        try { ConfigStore.save(updated, configFile); }
        catch (IOException ex) {
            error("Preferences could not be saved. Settings were not applied: " + ex.getMessage());
            return;
        }
        // A connected backend retains the GcodeOptions instance it was constructed with.
        // Update that instance instead of replacing it so pen/Z and speed changes apply now.
        config.gcode.copyFrom(updated.gcode);
        updated.gcode = config.gcode;
        config = updated;
        if (orientationChanged) resetReplot();
        WorkspaceStyle.install(config);for(Window window:Window.getWindows())SwingUtilities.updateComponentTreeUI(window);visPanel.setBackground(CanvasPalette.BACKGROUND);refreshCanvasPalette();
        applyConfigToVis();
        showFeedback(orientationChanged ? "Artwork orientation saved. Review the preview and recheck direction/frame with the pen raised." : "Preferences saved and applied.");
    }

    private void onConnectToggle() { connections.toggle(config, plotting); }

    private void showConnectionState(boolean connecting, boolean connected, boolean failed) {
        this.connecting=connecting;invalidateReadiness();
        if(!connected)controllerState=GcodeBackend.MachineState.UNKNOWN;
        if(failed)outcome=WorkspacePresentation.Phase.FAILED;
        if(!connected){jogPanel.stopContinuous();visPanel.clearHeadPosition();}
        connectBtn.setEnabled(!connecting);
        connectBtn.setText(connected ? "Disconnect" : "Connect");connectBtn.setPreferredSize(new Dimension(110,connectBtn.getPreferredSize().height));
        if (connectMenuItem != null) {
            connectMenuItem.setText(connected ? "Disconnect" : "Connect");
            connectMenuItem.setEnabled(!connecting);
        }
        setConnectButtonColor(!connected);
        setConnectionRequiredControlsEnabled(connected);
        statusLabel.setText(connecting ? "Connecting..." : failed ? "Connection failed" : connected ? (isSimulation()?simulationName()+" connected":"Plotter connected") : (config.mock?"Simulation · disconnected":"Plotter disconnected"));
        if (connecting) localFeedback.showMessage("Connecting to the plotter…", LocalFeedbackPanel.Tone.INFO);
        else if (failed) localFeedback.showAction("Connection failed. Check the port or choose the mock plotter in Settings.",
                LocalFeedbackPanel.Tone.ERROR, "Open settings", this::onOpenSettings);
        else if (connected) localFeedback.showMessage(isSimulation()?simulationName()+" connected. No physical hardware is connected.":"Plotter connected. Manual movement is now enabled.", LocalFeedbackPanel.Tone.SUCCESS);
        else localFeedback.showMessage("Disconnected. Gantry cannot confirm the physical machine state.", LocalFeedbackPanel.Tone.INFO);
        refreshGuidance();
    }

    private void onSpeedChanged(int percent) {
        jogPanel.setSpeed(percent); visPanel.setSpeedPercent(percent); speedPercent = percent;
        if (plotClockTimer == null) refreshTimeEstimate(); else updateTimeLabelDuringPlot();
    }

    private void onGrblMachineState(GcodeBackend.MachineState state) {
        SwingUtilities.invokeLater(() -> {
            controllerState=state;
            if(state==GcodeBackend.MachineState.ALARM || state==GcodeBackend.MachineState.DISCONNECTED){invalidateReadiness();jogPanel.stopContinuous();}
            refreshGuidance();
            statusLabel.setText(state == GcodeBackend.MachineState.DISCONNECTED
                    ? "Connection lost" : "Connected — GRBL " + state);
            if (state == GcodeBackend.MachineState.HOLD) {
                log("GRBL Hold: plot commands are paused until the controller resumes.");
            } else if (state == GcodeBackend.MachineState.DOOR) {
                log("GRBL Door: plot commands are paused until the safety door closes and the controller resumes.");
            } else if (state == GcodeBackend.MachineState.ALARM) {
                log("ERROR: GRBL Alarm: the active plot is being aborted.");
            } else if (state == GcodeBackend.MachineState.DISCONNECTED && plotJobController.isConnected()) {
                log("ERROR: Serial connection to GRBL was lost.");
            }
        });
    }

    /** Connection state is explicit text; reserve strong red emphasis for Stop. */
    private void setConnectButtonColor(boolean disconnected) {
        connectBtn.setBackground(UIManager.getColor("Button.background"));
        connectBtn.setForeground(UIManager.getColor("Button.foreground"));
        connectBtn.setOpaque(false);
        connectBtn.setToolTipText(disconnected?"Connect the configured plotter":"Disconnect the current plotter");
    }

    private void setConnectionRequiredControlsEnabled(boolean enabled) {
        for (JComponent c : connectionRequiredControls) {
            c.setEnabled(enabled);
        }
        jogPanel.setConnected(enabled);
        rawCommands.setConnected(enabled);
        updateReplotMenuItem();
    }

    private void updateReplotMenuItem() {
        if (replotMenuItem != null) {
            replotMenuItem.setEnabled(plotHistory.latest() != null && !plotting
                    && plotJobController.isConnected());
        }
        if (recentJobsMenu != null) {
            recentJobsMenu.setEnabled(plotJobController.isConnected() && !plotting
                    && !plotHistory.jobs().isEmpty());
        }
    }

    private void onReplotLastJob() {
        PlotJobHistory.Job job = plotHistory.latest();
        if (job == null) {
            info("No successful plot job is available yet.");
            return;
        }
        reviewHistoricalJob(job);
    }

    private void rebuildRecentJobsMenu() {
        if (recentJobsMenu == null) return;
        recentJobsMenu.removeAll();
        DateTimeFormatter format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .withZone(ZoneId.systemDefault());
        for (PlotJobHistory.Job job : plotHistory.jobs()) {
            int layers = job.output().layers().size();
            JMenuItem item = new JMenuItem(format.format(job.timestamp()) + " — "
                    + layers + " layer(s)");
            item.addActionListener(e -> {
                reviewHistoricalJob(job);
            });
            recentJobsMenu.add(item);
        }
        if (recentJobsMenu.getItemCount() == 0) {
            JMenuItem empty = new JMenuItem("No successful jobs yet");
            empty.setEnabled(false);
            recentJobsMenu.add(empty);
        }
        recentJobsMenu.setEnabled(plotJobController.isConnected() && !plotting
                && !plotHistory.jobs().isEmpty());
    }

    /** Invalidates the same-artwork completion/re-plot offer after drawing or job settings change. */
    private void resetReplot() {
        invalidateReadiness();outcome=null;pendingJob=null;displayedHistoricalJob=null;
        if(workspace!=null)workspace.split.setLeftComponent(artworkWorkspace);
        plotJobController.resetReplot();
        updateReplotMenuItem();
    }

    private PlotJobHistory.Job currentRestartIdentity(){
        ProcessorOutput output=preparePlotOutput();if(output==null)return null;
        PlotSettings settings=config.toPlotSettings();settings.alignmentOffsetOverride=new double[]{visPanel.getAlignOffsetX(),visPanel.getAlignOffsetY()};
        List<PlotJobHistory.PenSnapshot> pens=documentSession.selectedLayerIndices().stream().map(i->{
            var pen=documentSession.penLibrary().penForLayer(i);return new PlotJobHistory.PenSnapshot(pen.id(),pen.name(),pen.color(),pen.widthMm());
        }).toList();
        return new PlotJobHistory.Job(Instant.now(),output,settings,pens);
    }
    private void onReviewRestart(){
        if(plotJobController.isMachineBusy()){blocked("Wait for cleanup before reviewing restart.");return;}
        try {
            var current=currentRestartIdentity();
            if(restartStore.snapshot()==null){
                if(restartStore.loadError()!=null)throw new IllegalArgumentException("Saved restart is invalid: "+restartStore.loadError());
                if(current==null)throw new IllegalArgumentException("Load a pen-only drawing or a saved restart job first.");
                restartStore.capture(current,config);
            }
            restartStore.compatible(config,current);
            RestartReviewDialog.show(this,restartStore).ifPresent(job->{
                approvedRestartJob=job;pendingJob=job;displayedHistoricalJob=job;outcome=null;invalidateReadiness();
                workspace.split.setLeftComponent(new HistoricalJobPreview(job,this::returnToArtwork));workspace.showView("Check");
                showFeedback("Partial pen job prepared for review. No motion started. Recheck firmware/reference and physical registration before Start.");refreshGuidance();
            });
        }catch(RuntimeException failure){blocked(failure.getMessage());}
    }

    private void onStartPlot() {
        if(!historicalCompatible()){blocked("Stored job geometry no longer matches this machine. Return to artwork and prepare it for the current machine.");return;}
        if(manualActions>0 || plotJobController.isMachineBusy() || (requiresControllerStatus() && controllerState!=GcodeBackend.MachineState.IDLE)){blocked("Wait for the controller to report idle before starting.");return;}
        if(plotJobController.backend() instanceof GcodeBackend g && g.needsSafetyReview()){onReviewFirmwareLimits();return;}
        if(config.preflightBeforeStart && !workspaceChecks.ready()){onPreflightWizard();return;}
        stopping=false;outcome=null;jogPanel.stopContinuous();
        if (plotJobController.isPlotting()) {
            log("Plot start ignored: a plot is already active.");
            return;
        }
        if (documentSession.currentOutput() == null && reviewedJob() == null) {
            blocked("Add artwork before plotting.");
            return;
        }
        PlotterBackend backend = plotJobController.backend();
        if (backend == null) {
            blocked("Connect the plotter before plotting.");
            return;
        }
        if (reviewedJob() == null && selectedLayerIndices().isEmpty()) {
            blocked("Choose at least one layer or colour to plot.");
            return;
        }

        PlotJobHistory.Job requested = reviewedJob();
        if(requested!=null&&requested==approvedRestartJob&&(restartStore.snapshot()==null||!ReviewedRestart.identity(requested).equals(ReviewedRestart.identity(ReviewedRestart.execution(restartStore.snapshot()))))){
            blocked("Restart selection changed after approval. Review the partial job again; no motion started.");return;
        }
        if(requested!=null&&requested.restartMachineIdentity()!=null&&!requested.restartMachineIdentity().equals(ReviewedRestart.machineIdentity(config))){
            blocked("Restart machine/profile identity changed. Run partial-restart review again; no motion started.");return;
        }

        pendingJob = null;
        ProcessorOutput toPlot = requested == null ? preparePlotOutput() : requested.output();

        PlotSettings settings = requested == null ? config.toPlotSettings() : requested.settings();
        settings.reportPosition = true;
        settings.realtimePosition = backend instanceof GcodeBackend;
        // Plot exactly what the preview shows: use the offset the visualization is displaying
        // (incl. any interactive drag/numeric positioning) rather than re-aligning baked content.
        if (requested == null) {
            settings.alignmentOffsetOverride = new double[] {
                    visPanel.getAlignOffsetX(), visPanel.getAlignOffsetY()
            };
        }

        PlotService service = new PlotService(backend, settings);
        service.setLogCallback(this::log);
        service.setMotionWaitCallback(pending -> SwingUtilities.invokeLater(() -> {
            waitingForMotionCompletion=pending;
            if(pending && plotting && !stopping) {
                workspace.jobDetail.setText("Returning to origin; waiting for motion completion");
                localFeedback.showMessage("Returning pen-up to work origin; waiting for motion to finish.", LocalFeedbackPanel.Tone.INFO);
            }
            refreshGuidance();
        }));
        service.setCommandedPositionCallback((x, y) -> {
            onJogPositionReport(x, y);
            SwingUtilities.invokeLater(() -> visPanel.updatePosition(x, y));
        });
        int[] penNumber={0};
        List<PlotJobHistory.PenSnapshot> jobPens = requested == null
                ? documentSession.selectedLayerIndices().stream().map(i -> {
                    PenLibrary.Pen pen = documentSession.penLibrary().penForLayer(i);
                    return new PlotJobHistory.PenSnapshot(pen.id(), pen.name(), pen.color(), pen.widthMm());
                }).toList() : requested.pens();
        List<String> jobPenNames = jobPens.stream().map(PlotJobHistory.PenSnapshot::name).toList();
        boolean trackRestart=false;
        try {
            if(requested!=null&&requested==approvedRestartJob){restartStore.compatible(config,null);restartStore.begin();trackRestart=true;}
            else {
                var checkpoint=new PlotJobHistory.Job(Instant.now(),toPlot,settings,jobPens,
                        requested==null?null:requested.referenceMapping(),requested==null?null:requested.restartMachineIdentity());
                ReviewedRestart.strokes(checkpoint); // unsupported watercolor remains explicitly outside this workflow
                var previous=restartStore.snapshot();
                if(previous!=null&&!previous.state().equals("SELECTION_COMPLETE")&&!previous.identity().equals(ReviewedRestart.identity(checkpoint))
                        &&JOptionPane.showConfirmDialog(this,"Starting this different job replaces the saved restart proposal. Continue?","Replace restart proposal",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
                restartStore.capture(checkpoint,config);restartStore.begin();trackRestart=true;
            }
        }catch(IllegalArgumentException unsupported){
            if(requested!=null&&requested==approvedRestartJob){blocked(unsupported.getMessage());return;}
            log("Restart unavailable for this job: "+unsupported.getMessage());
        }
        catch(RuntimeException failure){blocked(failure.getMessage());return;}
        final boolean persistRestart=trackRestart;
        if(persistRestart)service.setLayerCompletedCallback(layer->restartStore.layerCompleted());

        jobContext.start(toPlot,requested==null?fileWorkflow.projectName():"Stored job · "+requested.timestamp(),jobPenNames);
        service.setLayerGate(layer -> {
            int requestedPen=++penNumber[0];
            awaitingLayerConfirmation = true;
            SwingUtilities.invokeLater(()->jobContext.requestPen(requestedPen,layer));
            String penName = requestedPen <= jobPenNames.size() ? jobPenNames.get(requestedPen - 1) : layer.id();
            SwingUtilities.invokeLater(()->workspace.jobDetail.setText("Fit pen: "+penName));
            log("Pen '" + penName + "' ready. Click Pen ready — continue to start.");
            SwingUtilities.invokeLater(() -> {
                localFeedback.showMessage("Fit the pen “" + penName + "”, then click Pen ready — continue.", LocalFeedbackPanel.Tone.INFO);
                refreshGuidance();
            });
            try {
                confirmGate.acquire();
            } finally {
                awaitingLayerConfirmation = false;
                SwingUtilities.invokeLater(this::refreshGuidance);
            }
        });
        int totalLayersCount = toPlot.layers().size();
        service.setLayerStartedCallback(layer -> plotProgress.layerStarted());
        service.setProgressCallback((done, total) -> {
            plotProgress.update(done, total);
            int pct = plotProgress.percent();
            SwingUtilities.invokeLater(() -> {
                plotControls.setProgress(pct);
            });
        });
        service.setStrokeProgressCallback(progress -> {
            if(persistRestart)restartStore.progress(progress);
            SwingUtilities.invokeLater(() -> visPanel.updateStrokeProgress(progress.layerId(),progress.commandId(),progress.phase()==PlotService.StrokeProgressPhase.ACCEPTED));
        });

        confirmGate.drainPermits();
        plotProgress.setEstimate(TimeEstimator.estimate(toPlot, config.gcode, settings));
        plotProgress.start(totalLayersCount, System.currentTimeMillis());
        visPanel.beginPlotProgress(toPlot);
        setPlottingState(true);
        plotClockTimer = new javax.swing.Timer(500, e -> updateTimeLabelDuringPlot());
        plotClockTimer.start();

        plotJobController.startPlot(service, toPlot, (completed, failure) -> {
            if(persistRestart)try{restartStore.finish(completed);}catch(RuntimeException checkpointFailure){log("WARNING: "+checkpointFailure.getMessage());}
            SwingUtilities.invokeLater(visPanel::finishPlotProgress);
            if (completed) {
                plotHistory.add(new PlotJobHistory.Job(Instant.now(),toPlot,settings,jobPens,requested==null?null:requested.referenceMapping(),requested==null?null:requested.restartMachineIdentity()));
                double actualSec = plotProgress.elapsedSeconds(System.currentTimeMillis());
                TimeEstimator.PlotEstimate est = plotProgress.estimate();
                if (est != null) {
                    String estFmt = TimeEstimator.format(est.atSpeedPercent(speedPercent));
                    log("--- Plot finished: actual " + TimeEstimator.format(actualSec)
                            + " / estimated " + estFmt + " ---");
                } else {
                    log("--- Plot finished: " + TimeEstimator.format(actualSec) + " ---");
                }
                SwingUtilities.invokeLater(() -> {
                    localFeedback.showMessage(PlotService.completionDescription(service.lastCompletion()) + ". Inspect the output before removing paper.", LocalFeedbackPanel.Tone.SUCCESS);
                    updateReplotMenuItem();
                    rebuildRecentJobsMenu();
                });
            } else if (failure != null) {
                error("Plot failed: " + failure.getMessage());
            }
            SwingUtilities.invokeLater(() -> {
                outcome=completed?WorkspacePresentation.Phase.COMPLETE:stopping?WorkspacePresentation.Phase.STOPPED:WorkspacePresentation.Phase.FAILED;
                stopping=false;invalidateReadiness();setPlottingState(false);
                workspace.jobDetail.setText(completed?PlotService.completionDescription(service.lastCompletion()):failure==null?"Job stopped.":"Job interrupted: "+failure.getMessage());
            });
        });
    }

    private void onStopPlot() {
        stopping=true;invalidateReadiness();jogPanel.stopContinuous();
        awaitingLayerConfirmation = false;
        plotJobController.cancelPlot();
        confirmGate.release();
        showFeedback("Stopping the job; motion halt and pen lift are being attempted.");
        resetGuidance();
    }

    private void onConfirmLayer() {
        if(!plotting || !awaitingLayerConfirmation || stopping)return;
        awaitingLayerConfirmation = false;
        workspace.jobDetail.setText("Submitting motion; completion pending");
        localFeedback.showMessage("Plotting; progress counts submitted commands. Keep Stop within reach.", LocalFeedbackPanel.Tone.INFO);
        confirmGate.release();
        refreshGuidance();
    }

    private void onPauseToggle() {
        if (!plotJobController.isPlotting() || pausing || stopping) return;
        pausing=true;refreshGuidance();
        new Thread(()->{
            try { plotJobController.togglePause(); }
            catch(RuntimeException ex){SwingUtilities.invokeLater(()->error("Pause/resume failed: "+ex.getMessage()));}
            finally {SwingUtilities.invokeLater(()->{pausing=false;refreshGuidance();});}
        },"plot-pause").start();
    }

    private void setPlottingState(boolean plotting) {
        this.plotting = plotting;
        if(!plotting)waitingForMotionCompletion=false;
        visPanel.editingEnabled=!plotting;
        if(artworkInspector!=null)artworkInspector.setPlotting(plotting);
        if(plotting){jogPanel.stopContinuous();if(workspace!=null)workspace.showView("Plot");}
        if (!plotting) awaitingLayerConfirmation = false;
        plotControls.setPlotting(plotting);
        jogPanel.setPlotting(plotting);
        overlayControls.setPlotting(plotting);
        rawCommands.setPlotting(plotting);
        // Jog/pen/edit controls are unsafe to use mid-plot — disable them while plotting.
        for (JComponent c : plotDisabledControls) {
            c.setEnabled(!plotting);
        }
        // The per-layer checkboxes are rebuilt on every load, so they aren't in the list above;
        // toggle them here so the layer selection can't change mid-plot.
        if (!plotting) {
            if (plotClockTimer != null) {
                plotClockTimer.stop();
                plotClockTimer = null;
            }
            plotProgress.resetProgress();
            refreshTimeEstimate();
        }
        updateReplotMenuItem();
        refreshGuidance();
    }

    private void onJogPositionReport(double x, double y) { jogPanel.reportPosition(x, y); }
    private void onReviewFirmwareLimits(){onReviewFirmwareLimits(this);}
    private void onReviewFirmwareLimits(Component reviewParent){
        if(!(plotJobController.backend() instanceof GcodeBackend backend)||plotJobController.isMachineBusy()){
            blocked("Connect an idle GRBL backend (hardware or serial simulator) before reading firmware limits.");return;
        }
        var snapshot=new java.util.concurrent.atomic.AtomicReference<GcodeBackend.SafetySnapshot>();
        plotJobController.startOperation("Read firmware limits",b->snapshot.set(backend.readSafetySnapshot()),(completed,failure)->SwingUtilities.invokeLater(()->{
            if(!completed||failure!=null){blocked("Firmware review unavailable: "+(failure==null?"stopped":failure.getMessage()));refreshGuidance();return;}
            FirmwareReviewDialog.show(reviewParent,backend,snapshot.get(),()->{invalidateReadiness();showFeedback("Firmware envelope and reference reviewed for this connection. Profile unchanged.");refreshGuidance();});
            refreshGuidance();
        }));refreshGuidance();
    }

    private void onHome() { jogPanel.home(); }
    private void jog(int dx, int dy) { jogPanel.jog(dx, dy); }

    private void runOnBackend(java.util.function.Consumer<PlotterBackend> action) {
        runOnBackend("Manual machine action", action);
    }

    private void runOnBackend(String name, java.util.function.Consumer<PlotterBackend> action) {
        if (!plotJobController.isConnected() || plotJobController.isMachineBusy()) {
            blocked("Connect an idle plotter before starting another operation."); return;
        }
        invalidateReadiness(); manualActions++; outcome=null;
        try {
            plotJobController.startOperation(name, action, (completed, failure) -> SwingUtilities.invokeLater(() -> {
                manualActions--; stopping=false; invalidateReadiness();
                if (failure != null) {
                    outcome=WorkspacePresentation.Phase.FAILED;
                    blocked(name + " failed: " + failure.getMessage());
                } else if (!completed) {
                    outcome=WorkspacePresentation.Phase.STOPPED;
                    localFeedback.showMessage(name + " stopped; halt and pen lift attempted. Check the machine.", LocalFeedbackPanel.Tone.INFO);
                }
                refreshGuidance();
            }));
        } catch (RuntimeException failure) {
            manualActions--; blocked(failure.getMessage());
        }
        refreshGuidance();
    }

    /**
     * The output that will actually be plotted/exported: the session document, narrowed to the
     * layers ticked in the layer checklist. This is what lets the operator plot a chosen subset of
     * layers (e.g. one pen's worth of strokes), swap the pen, then plot the next.
     */
    private ProcessorOutput selectedOutput() {
        documentSession.selectLayers(selectedLayerIndices());
        return documentSession.selectedOutput();
    }

    /** Applies overlay baking and the configured multipass count to the selected output for plotting/export. */
    private ProcessorOutput preparePlotOutput() {
        selectedOutput(); // Synchronize the session's selection with the layer checkboxes.
        int passes = plotControls.passes();
        return documentSession.prepareOutput(
                output -> visPanel.hasOverlayTransform() ? bakeOverlay(output) : output,
                passes);
    }

    private void onExportGcode() { gcodeFiles.export(); }
    private void onExportSvg(boolean separated) {
        PlotJobHistory.Job reviewed = reviewedJob();
        ProcessorOutput output = reviewed == null ? preparePlotOutput() : reviewed.output();
        if (output == null || output.layers().isEmpty()) {
            blocked("Choose at least one artwork layer before exporting SVG.");
            return;
        }
        if (output.layers().stream().flatMap(layer -> layer.commands().stream())
                .noneMatch(command -> command instanceof DrawCommand draw && !draw.points.isEmpty())) {
            blocked("The selected layers contain no drawing paths to export.");
            return;
        }
        PlotSettings settings = reviewed == null ? config.toPlotSettings() : reviewed.settings();
        settings.stations = new java.util.LinkedHashMap<>(settings.stations);
        if (reviewed == null) settings.alignmentOffsetOverride =
                new double[] {visPanel.getAlignOffsetX(), visPanel.getAlignOffsetY()};
        List<Double> widths = reviewed == null
                ? documentSession.selectedLayerIndices().stream()
                        .map(index -> documentSession.penWidthsMm().get(index)).toList()
                : java.util.stream.IntStream.range(0, output.layers().size())
                        .mapToObj(i -> i < reviewed.pens().size() ? reviewed.pens().get(i).widthMm() : null)
                        .toList();
        List<String> penNames = reviewed == null
                ? documentSession.selectedLayerIndices().stream()
                        .map(i -> documentSession.penLibrary().penForLayer(i).name()).toList()
                : reviewed.pens().stream().map(PlotJobHistory.PenSnapshot::name).toList();
        PlotService projector = new PlotService(null, settings);
        double[] bounds = projector.computeArtworkBounds(output);
        boolean clipped = bounds != null && (bounds[0] < 0 || bounds[1] > settings.resolveMachineWidth()
                || bounds[2] < 0 || bounds[3] > settings.resolveMachineHeight());
        if (clipped && JOptionPane.showConfirmDialog(this,
                "Some artwork lies outside the configured machine bed and will be clamped in the SVG. Continue?",
                "SVG export will clip artwork", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
        if (reviewed != null && reviewed.pens().size() < output.layers().size()
                && JOptionPane.showConfirmDialog(this,
                "This older job has missing pen widths. Those layers will use an assumed 0.3 mm display width. Continue?",
                "Historical job pen widths", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
        String extension = separated ? "zip" : "svg";
        JFileChooser chooser = new JFileChooser();
        if (config.lastDirectory != null && !config.lastDirectory.isBlank()) {
            File directory = new File(config.lastDirectory);
            if (directory.isDirectory()) chooser.setCurrentDirectory(directory);
        }
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                separated ? "SVG package (*.zip)" : "Vector drawing (*.svg)", extension));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File selected = chooser.getSelectedFile();
        File destination = selected.getName().toLowerCase(java.util.Locale.ROOT).endsWith("." + extension)
                ? selected : new File(selected.getParentFile(), selected.getName() + "." + extension);
        if (destination.exists() && JOptionPane.showConfirmDialog(this,
                destination.getName() + " already exists. Overwrite it?", "Confirm overwrite",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
        config.lastDirectory = destination.getAbsoluteFile().getParent();
        try { ConfigStore.save(config, configFile); }
        catch (IOException failure) { log("WARNING: Failed to save last directory: " + failure.getMessage()); }
        new Thread(() -> {
            try {
                PlotService.ProjectedArtwork projected = projector.projectArtwork(output);
                if (separated) SvgJobExporter.writePackage(destination, projected, widths, penNames);
                else SvgJobExporter.writeCombined(destination, projected, widths, penNames);
                String result = separated
                        ? (1 + projected.layers().size()) + " SVG files + README exported in package: "
                        : "1 SVG file exported: ";
                String message = result + destination.getAbsolutePath();
                SwingUtilities.invokeLater(() -> {
                    log(message);
                    localFeedback.showMessage(message, LocalFeedbackPanel.Tone.SUCCESS);
                });
            } catch (IOException | RuntimeException failure) {
                SwingUtilities.invokeLater(() -> {
                    log("ERROR: SVG export failed: " + failure.getMessage());
                    localFeedback.showMessage("SVG export failed: " + failure.getMessage(), LocalFeedbackPanel.Tone.ERROR);
                });
            }
        }, "svg-export").start();
    }
    private void onReplayGcode() { gcodeFiles.replay(); }

    /**
     * Returns a copy of {@code output} with the interactive overlay transform
     * (drag/resize/rotate/mirror) baked into raw content coordinates. Does not mutate the
     * input, so the session document stays in its original (un-baked) frame and can be
     * re-plotted or re-positioned without compounding the transform.
     */
    private ProcessorOutput bakeOverlay(ProcessorOutput output) {
        double[] rawBounds = visPanel.getRawBounds();
        double cx = (rawBounds[0] + rawBounds[1]) / 2.0;
        double cy = (rawBounds[2] + rawBounds[3]) / 2.0;
        double scale = visPanel.getOverlayScale();
        double offsetX = visPanel.getOverlayOffsetX();
        double offsetY = visPanel.getOverlayOffsetY();
        int rotation = visPanel.getOverlayRotation();
        boolean mirror = visPanel.isOverlayMirror();

        List<Layer> bakedLayers = new ArrayList<>();
        for (Layer layer : output.layers()) {
            List<Command> bakedCommands = new ArrayList<>();
            for (Command cmd : layer.commands()) {
                if (cmd instanceof DrawCommand draw) {
                    List<Point> bakedPoints = new ArrayList<>(draw.points.size());
                    for (Point p : draw.points) {
                        double[] np = CoordinateTransform.applyOverlayRaw(p.x(), p.y(), cx, cy, scale, visPanel.placement().stretchX(), visPanel.placement().stretchY(), offsetX, offsetY, rotation, mirror);
                        bakedPoints.add(new Point(np[0], np[1]));
                    }
                    bakedCommands.add(new DrawCommand(draw.id, bakedPoints));
                } else if (cmd instanceof org.trostheide.gantry.model.command.MoveCommand move) {
                    double[] np = CoordinateTransform.applyOverlayRaw(move.x, move.y, cx, cy, scale, visPanel.placement().stretchX(), visPanel.placement().stretchY(), offsetX, offsetY, rotation, mirror);
                    bakedCommands.add(new org.trostheide.gantry.model.command.MoveCommand(move.id, np[0], np[1]));
                } else {
                    bakedCommands.add(cmd);
                }
            }
            bakedLayers.add(new Layer(layer.id(), layer.stationId(), layer.color(), layer.maxDrawDistance(), layer.dipBehavior(), bakedCommands));
        }
        return new ProcessorOutput(output.metadata(), bakedLayers);
    }

    private void applyConfigToVis() {
        invalidateReadiness();
        visPanel.setMachineOrigin(config.machineOrigin);
        visPanel.setOrientation(config.orientation);
        visPanel.setMachineSize(config.gcode.machineWidth, config.gcode.machineHeight);
        visPanel.setCanvasAlignment(config.canvasAlignment);
        visPanel.setDataRotation(config.dataRotation);
        PlotSettings settings = config.toPlotSettings();
        visPanel.setEffectiveAxes(settings.swapXY, settings.invertX, settings.invertY);
        visPanel.setPadding(config.paddingX, config.paddingY);
        visPanel.setFlipY(config.flipY);

        List<VisualizationPanel.Station> stations = new ArrayList<>();
        for (Map.Entry<String, StationConfig> entry : config.stations.entrySet()) {
            StationConfig s = entry.getValue();
            stations.add(new VisualizationPanel.Station(entry.getKey(), s.x(), s.y()));
        }
        visPanel.setStations(stations);
        visPanel.setRefillStations(config.stations);
    }

    private void log(String line) {
        SwingUtilities.invokeLater(() -> {
            console.append(line + "\n");
            console.setCaretPosition(console.getDocument().getLength());
        });
    }

    /** Retains failures beside the workflow; details open only when requested. */
    private void error(String message) {
        log("ERROR: " + message);
        localFeedback.showMessage(message, LocalFeedbackPanel.Tone.ERROR);
    }

    /** Logs an informational note and shows it as a dialog (for workflow guidance the user must act on). */
    private void info(String message) {
        log(message);
        showFeedback(message);
        SwingUtilities.invokeLater(() ->
                JOptionPane.showMessageDialog(this, message, "Gantry", JOptionPane.INFORMATION_MESSAGE));
    }

    private void runBusy(String description, Callable<ProcessorOutput> task,
            Consumer<ProcessorOutput> onSuccess) {
        busyTasks.run(description, task, onSuccess);
    }

    /**
     * Drops the loaded drawing (triggered from the canvas "Remove Drawing" context menu). The
     * visualization has already cleared itself; here we discard the backing output and reset the
     * dependent state so a subsequent plot/export has nothing stale to act on.
     */
    private void onRemoveDrawing() {
        if (documentSession.currentOutput() == null) return;
        documentEditor.clear();fileWorkflow.clearProjectPath();
        resetReplot();
        refreshDocumentUi();
        log("Removed the loaded drawing.");
    }

    private void onHatchRegion(java.awt.geom.Path2D region, int layerIndex) { documentEditor.hatch(region, layerIndex); }
    private void onDeleteStroke(int commandId) { documentEditor.delete(commandId); }
    private void onAddLine(double x1, double y1, double x2, double y2, int layerIndex) {
        documentEditor.addLine(x1, y1, x2, y2, layerIndex);
    }
    private void onMoveStroke(int commandId, double[][] points) { documentEditor.move(commandId, points); }
    private void onDuplicateStroke(int commandId) { documentEditor.duplicate(commandId); }
    private void onClearHatchRegion(java.awt.geom.Path2D region) { documentEditor.clearHatch(region); }
    private void onHatchStyleDialog() { documentEditor.chooseHatchStyle(); }
    private void snapshotForUndo() { documentEditor.snapshot(); }
    private void onUndo() { restoreHistory(false); }
    private void onRedo() { restoreHistory(true); }
    private void restoreHistory(boolean redo){
        restoringPlacement=true;
        try { if(redo)documentEditor.redo();else documentEditor.undo();visPanel.applyPlacement(documentSession.placement()); }
        finally{restoringPlacement=false;}refreshGuidance();
    }

    private void onDocumentEdited() {
        resetReplot();
        visPanel.loadPathsPreservingOverlay(documentSession.currentOutput());
        refreshDocumentUi();
        scheduleRecovery();
        updateDirtyIndicator();
    }

    private void onManagePens() {
        if (documentSession.currentOutput() == null) {
            blocked("Add artwork before configuring pens.");
            return;
        }
        String[] actions = {"Edit pen", "Add pen", "Assign layers", "Done"};
        while (true) {
            int action = JOptionPane.showOptionDialog(this,
                    "Name physical pens, set their preview colour and nib width, and assign them to artwork layers.",
                    "Manage Pens", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                    null, actions, actions[0]);
            if (action < 0 || action == 3) return;
            try {
                PenLibrary library = documentSession.penLibrary();
                if (action == 0 || action == 1) {
                    PenLibrary.Pen old = null;
                    if (action == 0) {
                        Object choice = JOptionPane.showInputDialog(this, "Choose a pen to edit:", "Edit pen",
                                JOptionPane.PLAIN_MESSAGE, null, library.pens().stream()
                                        .map(p -> p.id() + " · " + p.name()).toArray(), null);
                        if (choice == null) continue;
                        String id = choice.toString().split(" · ", 2)[0];
                        old = library.pens().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
                    }
                    JTextField name = new JTextField(old == null ? "" : old.name(), 22);
                    JTextField color = new JTextField(old == null || old.color() == null ? "" : old.color(), 10);
                    JTextField width = new JTextField(old == null ? "0.3" : Double.toString(old.widthMm()), 8);
                    JPanel fields = new JPanel(new java.awt.GridLayout(3, 2, 8, 8));
                    fields.add(new JLabel("Name")); fields.add(name);
                    fields.add(new JLabel("Preview colour (#RRGGBB, optional)")); fields.add(color);
                    fields.add(new JLabel("Nib width (mm)")); fields.add(width);
                    if (JOptionPane.showConfirmDialog(this, fields, action == 0 ? "Edit pen" : "Add pen",
                            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) continue;
                    String hex = color.getText().trim();
                    if (!hex.isEmpty() && !hex.matches("#[0-9a-fA-F]{6}"))
                        throw new IllegalArgumentException("Colour must be #RRGGBB or empty.");
                    double widthMm = Double.parseDouble(width.getText().trim());
                    if (!Double.isFinite(widthMm) || widthMm <= 0)
                        throw new IllegalArgumentException("Nib width must be a positive number.");
                    if (action == 0) documentSession.editPen(new PenLibrary.Pen(old.id(), name.getText(), hex, widthMm));
                    else documentSession.addPen(name.getText(), hex, widthMm);
                } else {
                    JList<String> layers = new JList<>(java.util.stream.IntStream.range(0,
                            documentSession.currentOutput().layers().size())
                            .mapToObj(i -> (i + 1) + " · " + documentSession.currentOutput().layers().get(i).id())
                            .toArray(String[]::new));
                    layers.setVisibleRowCount(Math.min(8, layers.getModel().getSize()));
                    layers.setSelectedIndex(0);
                    layers.getAccessibleContext().setAccessibleName("Artwork layers");
                    JComboBox<String> pens = new JComboBox<>(library.pens().stream()
                            .map(p -> p.name() + " · " + p.widthMm() + " mm · " + p.id()).toArray(String[]::new));
                    Object[] fields = {"Choose layers (Ctrl/Cmd-click or Shift-click for several):",
                            new JScrollPane(layers), "Assign physical pen:", pens};
                    if (JOptionPane.showConfirmDialog(this, fields, "Assign pen to layers",
                            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION
                            || layers.isSelectionEmpty() || pens.getSelectedIndex() < 0) continue;
                    documentSession.assignPen(java.util.Arrays.stream(layers.getSelectedIndices()).boxed().toList(),
                            library.pens().get(pens.getSelectedIndex()).id());
                }
                onDocumentEdited();
                documentEditor.historyAvailability();
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Invalid pen", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void showFeedback(String message) {
        localFeedback.showMessage(message, LocalFeedbackPanel.Tone.SUCCESS);
    }

    private void showUndoFeedback(String message) {
        localFeedback.showAction(message, LocalFeedbackPanel.Tone.SUCCESS, "Undo", this::onUndo);
    }

    private void blocked(String message) {
        log("ERROR: " + message);
        localFeedback.showMessage(message, LocalFeedbackPanel.Tone.ERROR);
    }

    private void refreshDocumentUi() {
        artworkWorkspace.setHasArtwork(documentSession.currentOutput() != null);
        visPanel.setArtworks(documentSession.artworks());
        visPanel.setPenWidthsMm(documentSession.penWidthsMm());
        if (documentSession.currentOutput() != null) {
            visPanel.setLayerColors(java.util.stream.IntStream.range(0, documentSession.currentOutput().layers().size())
                    .mapToObj(i -> {
                        String penColor = documentSession.penLibrary().penForLayer(i).color();
                        return penColor == null ? documentSession.currentOutput().layers().get(i).color() : penColor;
                    }).toList());
        }
        refreshArtworkInspector();
        refreshLayerSelector();
        overlayControls.refreshPosition();
        refreshTimeEstimate();
        refreshGuidance();
        updateDirtyIndicator();
        scheduleRecovery();
    }

    private void refreshArtworkInspector(){
        if(artworkInspector==null)return;
        artworkInspector.refresh(documentSession.artworks(),visPanel.selectedArtwork(),documentSession.currentOutput()!=null,
                documentSession.sourceSvg()!=null,documentSession.sourceImage()!=null,workspaceSummary());
        artworkInspector.setPlotting(plotting);
        if(workspace!=null)workspace.refreshInspectorSize();
    }

    private void setUndoAvailable(boolean available) {
        toolbarUndo.setEnabled(available&&!plotting);
        if (undoMenuItem != null) undoMenuItem.setEnabled(available);
    }
    private void setRedoAvailable(boolean available) {
        toolbarRedo.setEnabled(available&&!plotting);
        if (redoMenuItem != null) redoMenuItem.setEnabled(available);
    }

    private GantryProject captureProject() {
        File svg = documentSession.sourceSvg();
        File image = documentSession.sourceImage();
        return new GantryProject(GantryProject.CURRENT_VERSION, documentSession.currentOutput(),
                selectedLayerIndices(), visPanel.placement(), plotControls.passes(),
                new GantryProject.Source(svg == null ? null : svg.getAbsolutePath(),
                        documentSession.sourceSvgOptions(),
                        image == null ? null : image.getAbsolutePath(),
                        documentSession.vectorizeArgs(), documentSession.processingRecipe()),
                documentSession.artworks(), documentSession.penWidthsMm(), documentSession.penLibrary());
    }

    private void openProject(GantryProject project) {
        documentEditor.restore(project.output(), project.selectedLayers(), project.artworks());
        GantryProject.Source source = project.source();
        documentSession.restoreSource(source.svgPath() == null ? null : new File(source.svgPath()),
                source.importOptions(), source.imagePath() == null ? null : new File(source.imagePath()),
                source.vectorizeArgs(), source.processingRecipe());
        visPanel.loadFromOutput(project.output());
        documentSession.restorePenLibrary(project.penLibrary());
        visPanel.setPenWidthsMm(documentSession.penWidthsMm());
        visPanel.applyPlacement(project.placement());
        documentSession.setPlacement(project.placement());
        plotControls.setPasses(project.passes());
        if (reVectorizeMenuItem != null) {
            reVectorizeMenuItem.setEnabled(documentSession.sourceImage() != null);
        }
        resetReplot();
        refreshDocumentUi();
        // Refresh rebuilds the layer widgets; restore the saved subset afterwards.
        plotControls.setSelectedLayers(project.selectedLayers());
        documentEditor.historyAvailability();
        documentSession.markSaved();
        if (!recoveryDeferred && recoveryFile.exists()) recoveryFile.delete();
        updateDirtyIndicator();
    }

    private void scheduleRecovery() {
        if (documentSession.isDirty() && documentSession.currentOutput() != null
                && recoveryTimer != null) {
            recoveryTimer.restart();
        }
    }

    private void writeRecovery() {
        try {
            if (!recoveryDeferred && documentSession.isDirty() && documentSession.currentOutput() != null) {
                GantryProjectIO.save(captureProject(), recoveryFile);
            }
        } catch (IOException ex) {
            log("WARNING: Recovery autosave failed: " + ex.getMessage());
            localFeedback.showMessage("Recovery copy could not be saved. Save the project manually.",
                    LocalFeedbackPanel.Tone.ERROR);
        }
    }

    private void offerRecovery() {
        if (!recoveryFile.isFile()) return;
        recoveryDeferred = true;
        Object[] choices = {"Recover", "Discard recovery", "Later"};
        int choice = JOptionPane.showOptionDialog(this,
                "Recover the unsaved Gantry project from the previous session? Closing keeps the recovery copy.",
                "Recovery available", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                null, choices, choices[2]);
        if (choice == 0) {
            try {
                openProject(GantryProjectIO.load(recoveryFile));
                recoveryDeferred = false;
                fileWorkflow.clearProjectPath();
                documentSession.markDirty();
                scheduleRecovery();
                updateDirtyIndicator();
            } catch (IOException ex) {
                error("Recovery failed: " + ex.getMessage());
            }
        } else if (choice == 1) {
            if (!recoveryFile.delete()) blocked("Could not discard the recovery copy.");
            else recoveryDeferred = false;
        }
    }

    private void updateDirtyIndicator() {
        projectLabel.setText((fileWorkflow==null?projectName:fileWorkflow.projectName())+(documentSession.isDirty()?" •":""));
        projectLabel.setToolTipText(projectLabel.getText());
        Window window = SwingUtilities.getWindowAncestor(this);
        if (window instanceof JFrame frame) {
            frame.setTitle("Gantry — "+(fileWorkflow==null?projectName:fileWorkflow.projectName())+(documentSession.isDirty()?" — Unsaved changes":""));
        }
    }

    /** Starts a new document history. */
    private void replaceDocument(ProcessorOutput output) {
        documentEditor.replace(output);
    }

    /** Updates an edited document without discarding its source provenance or undo snapshot. */
    private void updateDocument(ProcessorOutput output) {
        documentEditor.update(output);
    }

    private void clearDocument() {
        documentEditor.clear();
    }
}
