# Gantry — User Guide

Gantry is an all-Java toolkit for pen plotters (and optional watercolor painting).
It converts SVG files into G-code and streams it to a GRBL-based plotter over serial.

---

Windows installers include the CLI and offline getting-started help. Use
**Help > Getting Started (Offline)…** or **Gantry Help** in the Start menu. See
[installer contents and paths](packaging/README.md).

## Back up or transfer machine settings

Use **Settings > Export Machine Settings...** to save a portable JSON profile.
Use **Settings > Import Machine Settings...** to restore it on this computer or
another Gantry installation. Existing Gantry `config.json` files are also accepted.

The profile includes the serial port and baud rate, bed geometry and axis mapping,
pen lift and speeds, soft limits, and watercolor stations. Import validates the
file and presents a review before applying; Cancel leaves settings unchanged.
Disconnect the plotter before importing, then check the serial port in Preferences
before connecting on the new computer. Application appearance, simulation mode,
preflight policy, and file history remain local. No movement or controller commands
are sent by import. GRBL firmware settings, including `$100`/`$101` calibration,
are not part of this profile.

## Artwork orientation and existing profiles

Fresh profiles use **Upright artwork** so ordinary text reads upright. Existing
profiles stay **Legacy (preserve existing plots)**, including profiles imported
from earlier Gantry releases. Updating Gantry does not flip calibrated settings.

To opt in, disconnect and open **Settings > Preferences > Machine geometry >
Artwork orientation**. Review the change, inspect the preview, then recheck jog
directions and frame with the pen raised before plotting. Cancel leaves the saved
profile unchanged. Extra axis corrections, Flip Y and rotation still apply.

Paths and saved projects are not rewritten. Preparing an old project with a new
profile uses that profile's mapping; use its original legacy profile to retain the
old output. Historical jobs keep their recorded mapping; replay is blocked when the current
machine mapping differs. Restore the original profile or return to artwork to
prepare for the new profile. Upright portable profiles
require a Gantry version that supports machine-settings format 2; older releases
reject them. Legacy portable profiles retain format 1.

## Quick start

### Prerequisites

- Windows MSI or Linux DEB (Java included), or Java 17+ for portable JARs
- Maven 3.8+ only for building from source
- A GRBL-based plotter connected via USB serial

### Build and launch

```bash
./scripts/build.sh        # or build.cmd on Windows
./scripts/start.sh        # or start.cmd on Windows
```

The GUI opens. On a brand-new install (no saved user configuration yet), choose **Start
guided practice** for the shortest route to a first plot. Gantry selects the no-hardware mock backend and loads a supplied
80×60 mm practice drawing, then leads into the normal connection and safety
check. Click **Close** to dismiss the welcome for the current launch. Untick
**Show this welcome when Gantry starts** first if you do not want it on later
launches; that preference is remembered and can be changed under
**Settings > Application**. You can always restart the guided route with
**Help > Guided First Plot...**.

GUI settings are stored independently of the launch directory. On Windows the
file is `%APPDATA%\Gantry\config.json`; on macOS it is under
`~/Library/Application Support/Gantry/`, and on Linux under
`${XDG_CONFIG_HOME:-~/.config}/gantry/`.

Plot history and crash recovery live beside this configuration file, so menu
launches and upgrades retain them. Existing working-directory history/recovery
files migrate on first use without replacing newer user state. A migration
marker prevents old recovery data from reappearing after dismissal. Uninstalling
the app preserves the user profile. `-Dgantry.config.file=/path/to/config.json`
isolates configuration, history and recovery and disables legacy import.

Gantry copies a legacy `config.json` from the current working directory when no
user-profile configuration exists. Set `-Dgantry.config.file=<path>` only when
an explicit alternate profile is needed.

![First-run guided-practice choice](images/first-run-guided-practice.png)

Gantry uses a canvas-first workspace. **Open / Add** offers SVG, image and project
imports. The empty-canvas hint has **Close** (or Escape while focused); it stays
hidden for the session. Open / Add remains available afterwards.

The right inspector follows the artwork selection. **Whole drawing** exposes
physical X/Y, width/height, aspect lock, rotation and mirroring. Numeric values
apply on Enter or leaving the field; placement edits and completed drags can be
undone. Select an artwork group on the canvas or in the inspector to adjust its
physical position and size. **Processing** offers only operations supported by that
source. Advanced relative transforms remain available separately. Machine-head coordinates appear only in Machine.

In **Layers & pens**, check **Plot** to include a layer. Selecting its name does
not change inclusion; it reveals shared pen-width properties with one Apply action. Watercolor settings remain available separately. Pen
colours have separate swatches and long names have tooltips.

**Check before plotting** opens the checks in the inspector. **‹ Artwork**
returns to the properties without moving the machine. Automatic conditions and
operator confirmations stay separate. Changes to artwork, placement, layers,
passes, setup, origin or connection invalidate confirmations.

The bottom job strip holds the next action, progress, pen-change instructions,
Pause/Resume and Stop. Progress counts commands submitted; it does not prove that
physical motion has ended. Stop remains available without scrolling.

Button colours describe the action's consequence in both themes:

- **Neutral graphite:** editing, navigation and connection controls.
- **Blue:** preparation or review, such as Import, Apply processing and Check.
- **Amber with a movement icon:** actions that can move the machine, including
  Home, Frame, pen lift, calibration tests, raw commands, Start and Continue.
  Jog arrows use their existing direction symbols. The primary motion action
  has a filled amber background; secondary actions use a subtle tint.
- **Amber:** Pause, which interrupts command submission.
- **Red:** Stop, including Stop operation in wizards.
- **Green status text:** verified conditions or successful submission. A connection
  is not job readiness, and successful submission is not proof of physical completion.

Disabled controls remain visible with muted labels and backgrounds. Tooltips explain
missing artwork or included pen layers, connection or busy-state restrictions.
Frame and plot-review actions stay disabled until their required artwork is
loaded. Stop remains visible and is disabled when no
Gantry operation is active. Labels, icons and explicit status text remain
available so that colour is never the only way to understand the workspace.

The top-bar **Machine** toggle opens compact manual controls above the artwork
properties. **Pin** keeps them open across jobs and restarts. Close or Escape
while focused hides them and clears the pin. Open machine controls stay visible
during jobs; unavailable actions are disabled with explanatory tooltips.
Jog arrows respond only while a direction button has keyboard focus. Setup,
calibration and watercolor station checks are in **Machine > More**.

The top bar identifies connection and controller state, including unknown state
and simulation. **Diagnostics** contains Console, raw G-code and Copy Diagnostics.
**Settings > Preferences > Application** offers System/Light/Dark themes. Dark is
the default for new profiles; existing saved theme choices are retained. It also offers
comfortable/compact density, canvas appearance and optional guidance. Preferences
are remembered; connections and readiness are never restored.

![Redesigned workspace](images/workspace-layer-preview.png)


---

## First start

Do this once per machine before connecting or plotting. You can safely add and
arrange artwork while disconnected; Gantry clearly indicates that nothing will
move in that state.

The easiest no-hardware route is **Help > Guided First Plot...** (also offered
automatically on first launch). It selects simulation and loads supplied practice artwork, then continues through **Connect plotter** and
**Check before plotting**. Cancelling a step starts nothing; run the visible
primary action again when ready. The startup welcome is optional: **Close**
dismisses it now, while **Show this welcome when Gantry starts** controls later
launches. Use **Settings > Application** if you want to change that preference.

Use **Machine > Setup Wizard...** when you only want machine configuration. It
walks through Connection, Machine geometry/origin/orientation, and Pen/speed
step by step, using the same fields described below, then saves on **Finish**.

Important results now appear directly below the workflow guidance: imports show
their physical size, connection and plot outcomes are visible without opening
the Console, and command-model edits offer a contextual **Undo** action. The
Console remains available under **Diagnostics** for diagnostics.

If you need ready-made things to draw, verify, or turn into plotter input, use
**Help > Plotter Resources**. It opens related web tools: VHS for handwriting
SVGs, PPCT for pen/paper calibration targets, and Generative Art for
plotter-ready SVG generators. The submenu also links to their GitHub projects.

If you need to report a connection, plotting, or setup problem, use
**Help > Copy Diagnostics** before closing Gantry. It copies a plain-text support
summary with the Gantry version, Java/OS details, backend and safe configuration
summary, the last console error, and the recent Console tail.

Equivalently, open **Settings** directly and work through the sections top to
bottom, then **Save**:

### 1. Connection

- Check **Simulation (no physical hardware)** to practice without a plotter.
  Choose **Lightweight mock** for the existing simple workflow, or **Serial GRBL
  simulator** to exercise the production serial sender, reader and status handling
  over an in-memory connection. Neither mode opens a physical serial port.
  Disconnect before changing simulation mode.
- Otherwise pick your **Serial Port** from the dropdown (click **Refresh**
  after plugging the cable in if it's not listed yet) and leave **Baud Rate**
  at 115200 unless your GRBL firmware was built with a different rate.

### 2. Plotter area (Machine geometry → Width / Height)

Measure the plotter's actual travel range in mm — not the paper size, the
**physical travel of the carriage** — and enter it as **Machine Width** /
**Machine Height**. Everything else (canvas alignment, fit-to-page, the bed
outline in the visualisation) is computed from this, so get it right first.

### 3. Machine origin corner

Figure out which corner of the bed the machine considers (0,0) — usually
wherever it sits when first powered on, or wherever the limit switches are.
Set **Machine Origin** to that corner (Top-Left / Top-Right / Bottom-Left /
Bottom-Right). Getting this wrong is the most common cause of the drawing
appearing mirrored or in the wrong corner.

### 4. Orientation

Leave this as **Landscape** unless your bed is physically wider than it is
tall (`Width > Height`) and you want to plot tall/portrait-format drawings
on it without rotating every SVG by hand. It's independent of Width/Height —
see [Troubleshooting](#troubleshooting) if you're unsure whether you need it.

### 5. Pen / Z-axis type

Set **Pen Mode** to match how your plotter physically lifts the pen:

| Pen Mode | Use when... |
|---|---|
| `zaxis` | The pen holder rides on a real Z axis (G-code `G0/G1 Z...`) — most CNC-style plotters. Set **Z Up** / **Z Down** to the clearance and contact heights in mm. |
| `servo` | A hobby servo (e.g. on an Arduino pin via `M280`) lifts the pen. Set **Servo Pin** and **Pen Up** / **Pen Down** servo angles (0–180°). |
| `m3m5` | The pen solenoid/lift is wired to the spindle on/off output (`M3`/`M5`), as on some laser/CNC conversions. **Pen Up** / **Pen Down** are the `M3` S-values used. |

Set **Draw Feed Rate** / **Travel Feed Rate** to sensible starting points
(defaults: 1000 / 3000 mm/min) — tune later once you see real plots. Draw Feed
Rate controls pen-down strokes; Travel Feed Rate controls feed-driven pen-up
movement between strokes. Gantry uses `G1` for both so GRBL honours each configured
rate (`G0` would use the controller's maximum seek rate instead).

### 6. Verify jogging before your first real plot

With the plotter connected (or simulation), open the **Machine** controls and use
the **Move pen manually** ▲▼◄► buttons.
Each one should move the pen toward that side of the *bed as you're looking
at it*. If any direction is wrong, **don't** ignore it — fix it now via the
**Extra Invert X/Y** / **Extra Swap X/Y** checkboxes (see
[Troubleshooting](#troubleshooting)), since the same settings also control
where imported drawings land and how the live cursor tracks. If your
controller has limit switches and GRBL homing enabled, use **Find starting
corner (Home)** to confirm homing works too.

### 7. Canvas alignment

Set **Canvas Alignment** to where on the bed you generally want drawings
placed by default (e.g. "Top Left" with some **Padding**) — this is the
position **Reset Position** returns to after you've dragged a drawing
around.

Once jogging feels right and the bed dimensions/origin are correct, you're
ready to import an SVG.

If a commanded jog distance doesn't match what the carriage actually moved
(steps/mm is off), use **Machine > Calibrate Axes...** — see
[Machine menu](#machine-menu) below — rather than fudging Width/Height to
compensate.

---

## Machine menu

| Item | What it does |
|---|---|
| **Connect** / **Disconnect** | Opens or closes the serial connection to the plotter (same as the **Connect** button). |
| **Find Starting Corner (Home)** | Runs the homing cycle against the limit switches (`$H`) — the same action as **Find starting corner (Home)** under **Move pen manually**. |
| **Check Before Plotting...** | Opens Check in the inspector. Review connection and size, optionally analyze ink overlap, use home/frame/pen lift as needed, then confirm the physical setup. Required confirmations are enforced when the preflight policy is on. |
| **Setup Wizard...** | The guided first-time setup described in [First start](#first-start) — Connection, Machine geometry/origin/orientation, Pen/speed, in order, re-using the exact same fields as **Settings**. Its final step offers **"Continue to axis calibration now"** (ticked by default), so a first run flows straight from settings into calibration. Safe to re-run any time to revisit those settings step by step. |
| **Calibrate Axes...** | A guided pass over machine motion. It **connects first** (a Connect step using your saved settings or mock — no need to connect manually beforehand), then: **Direction:** centre the head, jog each motor axis, and click the arrow for the way the pen *actually* moved — the wizard derives the correct swap/invert in one shot (it catches *swapped* axes, not just reversed ones, and applies the result to the live preview). **Scale:** for X and Y, jog a commanded distance, measure what actually moved with a ruler, and the wizard computes a corrected `$100`/`$101` and writes it on request. **Limit switches:** record whether the machine has them, enable the homing cycle (`$22`), and press each switch by hand to watch it register live (a real wiring test, nothing moves). **Pen lift:** pick the lift type (servo / Z-axis / M3-M5), set the up/down values, and **Test** them — edits apply on the next test with no reconnect. The scale, limit and pen steps are each optional (use **Skip**). |
| **Test Color Stations...** | A guided test run over every configured refill station (watercolor). For each station you can **Move here** (pen-up dry visit so you can eyeball whether the brush lines up with the physical pot), run a **Wet test** (the station's real two-cycle dip/swirl using normal pen heights, so you can verify pot and swirl clearance), and **nudge** the position with the **−X/+X/−Y/+Y** buttons if it's off — a nudge submits a pen-up absolute move to the nudged station coordinate, regardless of the previous head position, and corrected positions are saved when you click **Finish**. Each station step is optional (use **Skip**). Requires a real or mock connection and at least one configured station. See also [placing stations on the canvas](#placing-refill-stations) below. |

---

## Workflow

The Check view's **Analyze ink overlap...** opens an optional heatmap of the exact
selected, placed and multipass job. Switch between all pens and one named pen;
set the overlap count that turns cells red. Gold cells have coverage below that
count, and white cells have none. The grid uses each pen's physical nib width
after machine-coordinate transforms and soft limits. If artwork extends beyond
the bed, the summary says that some geometry is clipped. This is geometric
coverage only: real ink spread and drying depend on pen, paper, pressure and
speed. Analysis runs in the background and does not change plotting or safety
confirmations. The displayed grid uses the same physical-page origin and effective
axis swap as the workspace; the underlying motor-grid counts are unchanged.

```
SVG or image artwork
   └─ Add artwork (optional goal-based processing and preview)
        └─ Editable Gantry project
             └─ Optimize (optional: simplify + reorder strokes)
                  └─ Position / scale / rotate / mirror on canvas
                       └─ Check before plotting → Start plotting
```

Alternatively, generate flattened command JSON or G-code headlessly with the
CLI. Command JSON can be opened in the GUI as a new project.

### Working and export file formats

Gantry deals with several kinds of file, and every menu item now names
which one it works on so you always know what you're handling:

| Format | What it is | How Gantry uses it |
|---|---|---|
| **SVG** (`.svg`) | Vector *artwork* — the drawing you start from or append to a composition | **File > Open SVG or Vector Drawing…** fits it safely to the machine bed and converts it into Gantry's editable drawing, replacing the current artwork. **File > Append SVG to Current Artwork…** imports another SVG as additional layers. **Edit > Re-process Source SVG…** re-runs the conversion against the same file when the document still has one SVG source. |
| **Reviewed-job SVG** (`.svg`) | The selected, placed drawing paths in machine-bed millimetres, with ordered colour layers | **File > Export Reviewed Job as SVG…** writes a combined SVG for inspection or use in another tool. It excludes pen-up travel, refill motion and machine commands. |
| **SVG package** (`.zip`) | An atomic bundle of the combined SVG, one SVG per selected layer, and a short README | **File > Export Reviewed Job as SVG Package…** writes it for one-layer-at-a-time handoff. Layer files preserve the same bed dimensions and placement. |
| **Gantry project** (`.gantry`) | The editable working session: commands, placement, selected layers, passes, and source/import/vectorizer provenance | **File > Open Project… / Save Project…** restores the state needed to continue the job later. This is the preferred working format. |
| **Flattened commands — JSON** (`.json`) | Interchange output with the current placement, layer selection, and passes baked into commands | **File > Export Flattened Commands (JSON)…** writes it. **Open Commands (JSON)…** can still load existing command files, but JSON does not preserve the complete editable project. |
| **G-code** (`.gcode`) | Machine instructions for the *plotter* | **File > Export G-code (for plotter)…** writes it; **File > Replay G-code…** streams an existing one straight to the machine. One-way output — G-code can't be reopened for editing. |

Rule of thumb: **SVG comes in, `.gantry` is what you keep editing, exported SVG
shares the reviewed drawing, flattened JSON integrates with command-model tools,
and G-code goes to the plotter.** Hovering a
File/Edit menu item shows a tooltip reminding you which format it touches.

---

## Settings

Open via **Settings ▸ Preferences…**. The dialog is organised into tabs —
**Connection**, **Machine Geometry**, **Pen & Speeds**, **Watercolor Stations**, **Application** — so it stays a
sensible size; pick a tab to edit that group. Changes take effect after clicking
**OK**.

### Connection

| Field | Description |
|---|---|
| Serial port | A dropdown of detected ports (click **Refresh** to rescan), or type one manually. On Windows this is `COM3`, `COM4`, etc. (check Device Manager → Ports (COM & LPT) if unsure); on Linux/macOS it's a device path such as `/dev/ttyUSB0` or `/dev/ttyACM0`. The field is editable so a port not yet plugged in can still be typed in. |
| Baud rate | Default 115200 |
| Simulation (no physical hardware) | Enables practice without opening a physical serial port |
| Simulation mode | Lightweight mock, or Serial GRBL simulator using the production serial backend. Both are visibly identified in the workspace and Copy Diagnostics. Disconnect before changing mode. |
| Run Pre-Plot Checklist before Start | When on (default), the Check view requires current physical confirmations before Start. Turning this off removes mandatory operator confirmations; connection, controller state and active-job gates still apply. |

### Application

**Show welcome choices when Gantry starts** controls whether the guided-practice
welcome appears on subsequent launches.

### Machine geometry

![Machine geometry preferences](images/preferences-geometry.png)

| Field | Description |
|---|---|
| Width / Height | Physical travel range in mm |
| Machine origin | Corner where the machine's (0,0) is: Top-Left, Top-Right, Bottom-Left, Bottom-Right |
| Orientation | Landscape or Portrait |
| Canvas alignment | Where on the bed to place the drawing: None, Top-Left, Top-Right, Bottom-Left, Bottom-Right, Center |
| Data rotation | Rotate the drawing 0/90/180/270° before sending to the machine |
| Padding X / Y | Additional margin in mm added to each side |
| Extra invert X/Y, Swap X/Y, Flip Y | Low-level axis overrides for unusual machine wiring |

### Pen / speed

| Field | Description |
|---|---|
| Pen mode | `servo` — servo angle · `zaxis` — G-code Z axis · `m3m5` — spindle on/off |
| Pen up / down | Servo angles (0–180°) in `servo` mode, or M3 S-values in `m3m5` mode. These fields are not used in `zaxis` mode. |
| Z up / down | Z-axis positions (mm) for pen-up / pen-down when using `zaxis` mode |
| Draw feed rate | Mm/min while drawing (default 1000) |
| Travel feed rate | Mm/min while moving without drawing (default 3000) |
| G-code timeout (seconds) | Maximum wait for a controller acknowledgement (default 600). Increase it for firmware that acknowledges only after completing very long, low-speed moves. |
| Pen down delay (ms) | Dwell after lowering the pen before drawing starts (default 80). If your lines begin with a small ink blob/dot — the pen sitting still on the paper while ink bleeds — lower this (try 40, or 0 for a fast pen). Raise it only if a slow pen mechanism skips the first millimetre of a line. |

Saving pen, Z, or feed-rate settings updates an already connected backend
immediately; reconnecting is not required before using Pen Up/Down or plotting.

### Refill stations

Used for watercolor painting. Each station has:

| Column | Description |
|---|---|
| Name | Station ID referenced in the command model (`Layer1`, `default_station`, …) |
| X / Y | Station position in mm |
| Z Down | Reserved per-station depth for custom/future patterns. The built-in patterns use the machine's normal pen-down height. |
| Behavior | `simple_dip` — two dip/lift cycles · `dip_swirl` — two dip/swirl/lift cycles · `rinse` — two dip/swirl/lift cycles used to clean the brush between colours. All built-ins use the machine's default pen heights. |
| Color | Hex colour associated with this station and shown in the watercolor setup. |
| Dwell (ms) | How long to pause at the station while dipping. |
| Swirl (mm) | Radius of the circular swirl motion for `dip_swirl` / `rinse` behaviours. |

RC14 excludes water/rinse pots from automatic paint-color
matching, even if a cleaning pot has a color. Layer refill settings count actual
pen-down travel from the preceding MOVE or DRAW endpoint, including a single
endpoint. Refills return to the interrupted artwork point before drawing resumes;
a DRAW-only layer gets an explicit origin return after its initial refill.
These fixes ship in RC14; see the
[watercolor/homing audit](release-results/2026-11-21-watercolor-homing.md).


---

## Opening or composing SVG/vector artwork

When the canvas is empty, use **Browse…** in the dismissible artwork hint,
**Open / Add** in the toolbar, or **File > Open SVG or Vector Drawing...**.
Choose an SVG file. The dialog previews the physical drawing before applying it.
It defaults to **SVG document size** for a valid declared size, otherwise to
**Machine bed**, with aspect ratio preserved and the configured margin shown.

**Open drawing** replaces the current drawing after successful import.
**Add SVG to current drawing...** instead opens an append dialog with
**Add to drawing**; existing layer inclusion stays unchanged. Cancel or Close
leaves the current artwork intact.

> Note: a full-page background/border rectangle (the kind Inkscape adds as the page outline) is
> detected and dropped automatically on import, so the pen no longer traces the outer frame before
> drawing the content.

Expand **Advanced options** only when you need to override the safe default:

| Field | Description |
|---|---|
| Max draw distance (mm) | Insert a REFILL command every N mm of drawing. Set to 0 for no refill (pure pen plotting). |
| Default station ID | Refill station used for layers that have no explicit station assignment. |
| Curve step (mm) | Bezier curve linearization resolution (default 0.1 mm — smaller = smoother curves, more points). |
| Fit to | Defaults to **SVG document size** when the file declares a valid physical width and height; otherwise it falls back to **Machine bed**. Advanced choices are A6 · A5 · A4 · A3 · A2 · A1 · XL · Custom (WxH mm). The **Open drawing** or **Add to drawing** action stays disabled until the size and current preview are valid. |
| Custom size | WxH in mm, e.g. `210x297`. Active only when Fit to = Custom. |
| Padding (mm) | Margin inside the target format when using Fit to. |
| Keep aspect ratio | Prevents distortion when fitting to a format. |
| Preserve SVG page and empty margins | Fits the complete SVG `viewBox`, not just visible marks. Use this for artwork aligned to a pre-printed paper template. Padding remains editable and is applied around the preserved page; set it to 0 for an exact page-to-target mapping. The imported page origin is kept on the machine bed, so canvas alignment does not snap the first visible stroke to the bed edge and discard the empty margin. |
| Mirror | Flip the drawing horizontally before importing. |

Curve step accepts values down to **0.01 mm**. Very small values preserve more
curve detail but produce many more plot points.

SVG `<text>` is converted to glyph outlines during import, so it appears in the
preview and plots as ordinary contour strokes. Gantry uses fonts installed on
the computer doing the import and follows an SVG's ordered `font-family` fallback
list. If none of the requested families is installed, Gantry lists the missing
fonts before import and asks whether to continue with the shown Java substitute
or cancel. The warning is also written to the Console. Convert text to paths in
the source SVG when exact typography or portable output is important.

Inkscape layers (`inkscape:groupmode="layer"`) become separate `Layer1`, `Layer2`, … entries, each mapped to a refill station. If a file has no Inkscape layers but groups its content into two or more top-level `<g>` elements (common with non-Inkscape SVG exporters), each such group is also treated as its own layer. SVGs with neither become a single "Default" layer.

### Per-layer watercolor settings

![Per-layer refill and nib-width settings](images/layer-watercolor-settings.png)

In **Layers & pens**, select a layer and choose **Pen properties…** to override its
watercolor settings:

- **Refill station** explicitly assigns that layer to a configured station. You
  can also enter a station ID manually.
- **Dipping pattern** selects the refill motion for that layer (`simple_dip`,
  `dip_swirl`, or `rinse`). Older projects without a layer choice inherit the
  station behavior. The editable value leaves room for additional patterns.
- **Max drawing distance** controls how many millimetres the layer draws between
  refills. It starts with the value selected during import; `0` disables
  automatic refills for that layer.
- **Pen / nib width** controls the physical-width preview for that layer. It is
  independent of artwork scaling and is retained in saved projects.

Applying the dialog immediately rebuilds the layer's refill commands. The edit
is undoable and is retained when the project or command model is saved.

### Appending another SVG to the current artwork

Use **File > Append SVG to Current Artwork...** when you want to build a sheet or
combined plot from more than one SVG without going back to an external editor.
Gantry imports the chosen SVG with the same import/process dialog, then adds it as
new layers in the current command model.

The first implementation is deliberately simple and safe:

- each imported/appended SVG is tracked as an addressable artwork group;
- **Edit > Transform Artwork...** can move, scale, or mirror one artwork group
  without changing the others;
- **Edit > Artwork Groups...** opens a composition cockpit that lists every
  artwork group with size, source/provenance, layer count, and transform, then
  lets you transform, re-process, or rename the selected group;
- the appended SVG is initially placed to the right of the current drawing with a 10 mm gap;
- appended layer names are prefixed with the file name, for example
  `border.svg / ink`;
- command IDs are remapped so click-to-delete, duplicate, move, and undo still
  target a single line unambiguously;
- transforms and appends are undoable with **Edit > Undo**;
- saving as `.gantry` preserves the composed command model, selected layers,
  artwork groups, their transforms, and available source/process provenance.

After appending, use **Edit > Artwork Groups...** as the normal composition
control point: select a group to inspect its size/provenance/transform, rename it,
transform it, or re-process it. **Edit > Transform Artwork...** and
**Edit > Re-process Selected Artwork...** remain available as direct menu shortcuts.
The re-process action is available only for artwork groups that still have saved
SVG import provenance; command JSON or older projects without source provenance
cannot recreate the source SVG. On the canvas, click an artwork in a composition
to select that group. Its selection box replaces the whole-composition box, and
dragging moves only that artwork. Right-click the selected group and choose
**Transform selected artwork...** for precise X/Y, scale, and mirror controls.
Click empty canvas space to clear the group selection and return to positioning
the whole composed job. This is not a full vector editor: individual path nodes
are still edited with the existing line tools.

### Quick artwork

Use **Open / Add > Add text label...** for a short label. Enter its text and letter
height in millimetres; the dialog shows the resulting label width before you add
it. **Open / Add > Create quick artwork...** also creates lines, rectangles,
ellipses, and text directly in physical millimetres. The new item is an artwork
group, so you can drag, transform, assign its layer to a named pen, undo it, and
include or exclude it from a plot like imported SVG. **Edit > Artwork Groups... >
Edit quick artwork...** reopens its source dimensions or text after saving and
reopening a `.gantry` project. Text uses Gantry's bundled single-stroke technical
alphabet; lowercase is drawn uppercase, and unsupported characters are reported
before the document changes. Quick artwork does not require an installed font.

The importer flips the Y axis automatically: SVG uses a top-left origin with Y growing downward, while the plotter measures Y upward from the machine origin, so drawings are turned upright on import (they would otherwise appear upside down). The **Flip Y** setting remains available as a manual override for unusual hardware — leave it off for normal use.

### Process artwork tab (optional)

Start with a goal rather than a processor name:

| Preset | Use it when… |
|---|---|
| Keep artwork unchanged | You want the original imported paths with no processing. |
| Recommended | You want less pen-up travel without changing the visible drawing. This is the safe default. |
| Plot faster | Plot time matters more than preserving every source point. |
| Smooth & clean | The source contains slightly noisy or over-detailed paths. |
| Hand-drawn | You want a repeatable natural wobble. |
| Fill closed shapes | Filled SVG regions should become plotter-friendly marks. |

Common choices are grouped into **Look & feel**, **Filled areas**, and **Plot
faster**. A background preview compares the original and processed drawing; its
impact row shows strokes, points, and a clearly labelled rough plot-time
estimate. Pattern-specific fields appear only when relevant.

Changing an individual setting selects **Custom**. **Show fine-tuning** reveals
colour, crop, rotation, and geometry controls. There is no separate master
checkbox: a selected feature is applied, while **Keep artwork unchanged** runs
no processing. The underlying pipeline order is:

> Visibility → StyleNormalizer → Rotate → StrokeWidth → Palette →
> Simplify → Hatch → HandDrawn → Linesimplify → Linemerge → Linesort → Reloop →
> Layer → Crop → PathOptimize (if enabled)

| Field | Description |
|---|---|
| Stroke width override | Force all strokes to this width (px). 0 = no change. |
| Palette | Quantize all colours to these hex values, e.g. `#000000,#FF0000`. Uses CIELAB distance. |
| Fill closed shapes | Convert SVG fill colours into plotter-friendly marks. |
| Per-colour hatch overrides | The table is pre-filled with `#RRGGBB` fill colours found in the selected SVG. Choose a pattern, angle, and gap for a colour, or leave it at **Use global**. Use **Add colour** for colours that cannot be discovered automatically. |
| Pattern | Straight lines · Crosshatch · Zigzag · Waves · Dots · Keep outline only · Remove filled shape |
| Direction | Global fill direction in degrees (default 45). |
| Spacing | Distance between marks; smaller is darker (default 5). |
| Amplitude | Wave/zigzag wave height (0 = auto, derived from gap). Ignored by other patterns. |
| Wavelength | Wave/zigzag wave length (0 = auto, derived from gap). Ignored by other patterns. |
| Dot radius | Dot pattern dot radius (0 = auto, uses the stroke width). Ignored by other patterns. |
| Hidden layers | Remove shapes with these hex stroke colours. |
| Simplify tolerance | Ramer–Douglas–Peucker tolerance on polygons/paths before hatching (0 = off). |
| Rotate | Rotate the SVG canvas by this many degrees. |
| Crop | Clip to A4 / Letter / Custom (WxH in px). |
| Optimize path order | Greedy nearest-neighbour + 2-opt reorder within each layer. |
| Linesimplify (RDP) | Simplify polylines after hatching (tolerance default 0.378). |
| Linemerge | Merge open paths whose endpoints are within tolerance (default 1.89). |
| Linesort | Reorder paths within each layer to minimise pen travel. |
| Linesort 2-opt | Enable 2-opt improvement pass on linesort (slower, better result). |
| Reloop closed paths | Rotate the start point of closed paths to minimise pen-lift distance. |
| Make lines look hand-drawn | Add a natural repeatable waver while pinning endpoints so shapes still meet. |
| Wobble strength | Sideways movement in px (default 2.0). |
| Line detail | Sample spacing in px (default 4.0); shorter preserves more detail. |
| Wobble size | Distance between wobbles in px (default 30.0); long is a lazy sweep, short is shaky. |
| Repeatable variation | Random seed; the same value produces the same drawing (default 1337). |
| Print statistics | Print element count and total path length to the console after processing. |

The geometry/optimization fine-tuning here runs at
the SVG-DOM level *during import*; the same kinds of clean-up are also available
*after* import at the command level via **Edit > Optimize Commands (JSON)...**.
Use whichever fits your workflow — there's no need to enable both.

---

## Importing an Image (vectorize)

To bring a **raster image** (PNG/JPG) into Gantry, click **Add image or photo…** (File menu, Ctrl+Shift+I). Gantry traces the image into vector
paths, then hands the result to the same SVG import you'd use for hand-authored
artwork — so a photo, scan, sketch or logo can become a plot.

The flow uses one dialog with two task tabs and a single **Import** confirmation:

1. **Vectorize studio** — a live-preview workspace: the source image on the
   left, the traced **vector preview** on the right, and controls on the right
   edge. The preview re-traces automatically (debounced) as you change anything,
   and a status line shows the strategy and path count — so you tune against what
   you'll actually get rather than committing blind. Start from a **Preset**
   (Line art, Centerline (plotter), Photo, Paint by Numbers, …) and adjust from
   there; only the controls relevant to the selected **Strategy** are enabled.
   **Crop** lets you drag a region on the source to trace just part of the image.
   The status line shows plotter-aware numbers — layers, strokes, points and the
   **pen-up travel %** (lower plots faster) — plus a hint when a trace would plot
   inefficiently (e.g. suggesting *Centerline* for single-stroke work). Click
   **Size & processing** to check physical placement, then **Import** when ready.

   After importing, **Edit ▸ Re-vectorize Image…** reopens the studio on the same
   image with your parameters restored, so you can re-tune without re-importing.

   Strategy guide:

   | Strategy | Good for | Key parameters |
   |---|---|---|
   | Line art / contours (Douglas–Peucker) | line art, technical drawings | Tolerance, Detail, Auto/manual Canny, colour-aware edges |
   | Straight-line fit · Raw contours · Convex hull | variants of contour tracing | as above |
   | Centerline / single-stroke (skeleton) | plotters/laser — one stroke per shape | Centerline threshold, Tolerance |
   | Bézier outlines (DrPTrace) | smooth filled/outlined shapes | Bézier colours, Bézier detail |
   | Colour fills (ImageTracer) | many-colour photo → SVG | ImageTracer colours, Outline mode |
   | Paint by Numbers | colouring-book style regions + legend | Number of colours |

   Stroke colour/width and Smooth curves apply to the polyline/centerline/bézier
   outputs (the colour-fill tracers carry their own colours).

2. **Size & processing** — the shared options from [Opening SVG artwork](#opening-or-composing-svgvector-artwork):
   set Fit-to size, refill, curve step, and optional SVGToolBox processing. The
   traced SVG flows through unchanged, so everything downstream (positioning,
   layers, hatching, plotting) behaves exactly as for any imported SVG.

> The generated SVG is the only hand-off between the two halves — vectorization
> is a front stage, not a separate pipeline.

---

## Positioning on the canvas

After import, the drawing appears in the visualisation panel.

| Control | Action |
|---|---|
| **Drag** drawing | Move it on the bed |
| **Drag corner handle** | Resize (scale) uniformly |
| **Rotate 90°** | Rotate the drawing 90° clockwise |
| **Mirror** | Flip horizontally |
| **Reset Position** | Return to the canvas-alignment position from Settings |
| **X / Y (mm from origin) + Set** | Place the drawing precisely: the entered values become the selected reference point of the placed drawing's bounding box. The fields also update live as you drag. |

Dragging always follows the pointer's screen direction, including after the drawing
has been rotated or mirrored; those artwork transforms do not rotate or reverse the
mouse controls.

### Zooming and panning the view

The Live View has a viewport zoom/pan that is independent of the drawing's
position — it changes only what you *see*, never where the drawing plots:

| Control | Action |
|---|---|
| **Mouse wheel** | Zoom in/out toward the cursor (the point under the pointer stays put) |
| **Middle-button drag** | Pan the view (works anywhere, including in hatch mode) |
| **Shift + left-drag** | Pan the view from anywhere — over the drawing or while hatching, handy when zoomed in with no empty bed to grab |
| **Left-drag on empty canvas** | Pan the view (left-drag *on* the drawing still moves/resizes it) |
| **Double-click empty canvas** | Reset to fit-to-window (100%) |
| **Right-click → Reset View (Zoom/Pan)** | Reset to fit-to-window (100%) |

The current zoom level shows in the HUD as **View: N%**. Loading a new drawing
resets the view to 100%. Zoom is purely a viewing aid: G-code, positioning and
the bed coordinates are unaffected.

Move the pointer anywhere over the Live View to see **Cursor: X, Y mm** in the
HUD. These are machine-space coordinates at the pointer, so the reading follows
the configured origin and orientation and remains accurate while zooming or panning.

**Right-click the Live View** for a context menu with **Add station here** (drops
a new refill station at the clicked bed position — see [Placing refill stations](#placing-refill-stations)),
**Reset View (Zoom/Pan)** (snaps the viewport back to fit-to-window),
**Remove Drawing** (clears the canvas and discards the loaded drawing, so nothing
is left to plot or export) plus the same **Reset Position / Rotate 90° / Mirror**
actions, reachable directly on the canvas. The drawing-related items are greyed out
when no drawing is loaded; **Add station here** and **Reset View** are always available.

### Nine-point placement references

RC14 adds **Reference** under Position & Size for the whole
drawing or selected artwork. Choose X minimum/middle/maximum combined with Y
minimum/middle/maximum, including Center. These are points of the existing placed
DRAW vertex bounding box in controller work coordinates; rotation uses the new
axis-aligned bounding box. They do not include travel, parking or station pots.
The purple cross marks the selected point. X/Y show its work coordinates.

![Dark workspace with Center reference selected and the fixed point marked by a purple cross](images/workspace/placement-reference.png)

[Compact dark workspace](images/workspace/placement-reference-compact.png) shows
how the same controls fit a 1024 × 768 window.

Changing Reference alone does not move anything. Numeric X/Y moves that point;
resize, Rotate 90° and Mirror retain it. A size/rotation that cannot fit while
retaining the reference is rejected; reposition first or use a smaller size.
Ordinary translation retains bed clamping. The selector, placement and edits
participate in Undo/Redo, unsaved/recovery state and project save/reopen. Older
projects keep the previous minimum-X/minimum-Y reference and unchanged placement.
Preview, reviewed SVG and executable geometry use the same placement.

### Hatch-filling a region (click to fill)

Outline-style traces (the `bezier` outline mode, `dp`, `centerline`, or
ImageTracer `--b2-outline`) produce closed *outlines* with no fill, so an area
that looks solid in the source plots as just its border. To fill such an area
with hatching:

1. Enable **Edit ▸ Hatch Region (click areas to fill)**. The cursor becomes a
   crosshair, and the region under it is **highlighted** so you can see what a
   click will fill before you commit — both single closed shapes and areas
   *enclosed by several separate strokes* (the latter previews after a brief
   pause). If nothing highlights, that area isn't sealed (look for a gap).
2. Click inside a region. It's filled with hatch strokes added to that region's
   own layer/pen, so they plot together. Tip: zoom in first (mouse wheel) to
   click small regions precisely.
3. Repeat for other regions, then toggle the menu item off when done.

**Quicker: the right-click menu.** Right-click the canvas to toggle **Hatch mode**
(kept in sync with the Edit menu), or — without entering hatch mode at all —
**Hatch area here**, **Clear hatch in this area**, or **Hatch style…** act directly
on the region under the pointer. (The highlight preview only appears in hatch mode.)

**Removing a fill.** **Clear hatch in this area** (right-click) removes the hatch
strokes you added inside that region, leaving the region's outline — the "empty"
state. It only removes fills added this session; a re-import or load-from-disk
treats everything as plain artwork again.

**What counts as a region.** Both a single closed outline *and* an area fenced in
by several **separate** strokes can be filled — clicking inside a shape that's
bounded by independent lines flood-fills the enclosed area (as long as the
boundary actually closes; a gap lets the fill "leak" and nothing is filled).
Nested shapes fill the innermost region under the cursor.

**Different styles per area.** Open **Edit ▸ Hatch Region Style…** to choose the
pattern (linear, cross, zig-zag, wave, dot), spacing (mm) and angle. The current
style applies to each click, so you can change it between clicks — e.g. dense
cross-hatch for the hair, sparse linear for the coat, nothing on the face.

**Pen-width spacing (straight lines).** In **Hatch Region Style…**, enable
**Use pen width + overlap**, then click a region. The calculator starts with the
target layer's pen width. Enter the effective drawn width and overlap percentage;
spacing is `width × (1 − overlap / 100)`. A 0.5 mm pen at 20% overlap gives 0.4 mm
spacing. Cancel leaves the drawing unchanged. Manual spacing remains the default.

The same calculator is available in SVG/raster import processing and **Adjust
artwork processing**, with per-colour overrides for different pens. Spacing is
calculated in final physical millimetres, including non-proportional placement.
The accepted width is saved with the layer; processing recipes retain the overlap
and boundary choice. Manual spacing and existing projects keep their old behavior.
Resizing an already generated fill changes its spacing: regenerate at the intended
size using the retained source recipe, or undo and refill a manually selected region.

**Keep ink inside boundary** insets the centreline by the pen radius, preserving
holes and separate islands. Features narrower than the pen may disappear. The
preview uses the generated paths and a round-tip footprint: blue means covered,
amber indicates gaps or lost narrow features, and red indicates overshoot. Switch
to toolpaths to inspect individual lines. Changing settings invalidates the preview;
Cancel leaves the artwork unchanged. Very dense or complex previews are rejected
with an explanation. Physical ink spread still depends on pen, paper and speed.

Save named pen/paper profiles with separate nominal tip diameter and measured
stroke width. **Pen fill calibration** creates labelled overlap swatches as ordinary
artwork, with a preview before adding them; it never starts the plotter. Plot using
the normal Check/Start workflow, compare the 0%, 10%, 20% and 30% swatches, then save
the preferred effective width and overlap. **Apply pen/paper profile** updates
included layers' widths and the next region-fill settings; regenerate existing
fills to change their geometry. Profiles persist locally between sessions in `pen-paper-profiles.json` beside the GUI configuration.

![Physical fill coverage](images/pen-fill/fill-dark.png)

![Calibration artwork](images/pen-fill/calibration.png)

The fill is a normal edit — **Undo** (Ctrl/⌘-Z) reverses the last one, and the
time estimate updates to include the added strokes. Clicking empty space while
in this mode still pans, so you can navigate without leaving hatch mode.

### Editing lines (delete / add)

Light touch-ups to the drawing itself, from the **Edit** menu or the canvas
right-click menu (one mode active at a time — hatch, delete, or add):

- **Delete Line** mode — the line under the cursor highlights **red**; click to
  remove it. Or right-click → **Delete nearest line** for a one-off without
  entering the mode. Good for clearing stray strokes a trace left behind.
- **Add Line** mode — click a **start** point then an **end** point to drop a
  straight line (a green rubber-band previews it). Endpoints **snap** onto nearby
  strokes, so a gap-bridging line connects cleanly. Tip: use this to **bridge a
  gap** in an outline so an area becomes enclosed — then hatch-fill it. The seal
  must actually close (the flood fill leaks through even a small gap, which is
  why snapping matters); if hatch mode doesn't highlight the area afterwards, the
  boundary isn't sealed yet.
- **Move Line** mode — the line under the cursor highlights **cyan**; drag it to
  reposition (it moves with the cursor). Pan still works (middle-drag or
  Shift+drag) so you can navigate mid-edit.
- **Duplicate** — right-click a line → **Duplicate nearest line** drops a copy
  nudged a few mm into the same pen/layer.

All of these are undoable and update the time estimate. For anything heavier than
touch-ups (moving individual points, editing curves), edit the source SVG in a
vector editor and re-import — Gantry's canvas is for quick fixes, not full node
editing.

### Placing refill stations

Refill stations (watercolor) appear as labelled dots on the Live View. You can place
them visually instead of typing raw coordinates into the **Refill Stations** table in
Settings:

- **Drag a station dot** to reposition it — the stored coordinate updates and is saved
  immediately, and the Settings table stays in sync (both edit the one underlying
  station list).
- **Right-click an empty spot → Add station here** drops a new station at that bed
  position. It gets a default name/behaviour and no colour; open **Settings** to set its
  colour and dip behaviour.

Once placed, verify they line up with the physical pots with
**Machine > Test Color Stations...** (above), which drives the head to each one.

Whatever you see in the preview — drag, resize, rotate, mirror or the numeric
position — is exactly what gets plotted and exported. The alignment offset shown
in the live view is carried through to the plotter, so positioning is no longer
overridden by the canvas-alignment re-centering at plot time.

The preview also models the physical pen assigned to each layer. Use **Edit > Manage Pens...**
to name a pen, set its preview colour and nib width, add a pen, or assign one named
pen to several artwork layers. Choose **Assign layers**, Ctrl/Cmd-click individual
layers or Shift-click a range, choose the pen and press OK. Undo restores all
previous assignments together. Editing a shared pen updates every assigned layer.
The **Layers** list shows plot order and assigned-pen swatches. You can also set nib
width beside a layer in millimetres; when layers share a pen, this updates their
shared width. The canvas redraws immediately. Nib width
is a physical measurement: scaling a 100 mm drawing to 200 mm scales its geometry,
but a configured 0.3 mm pen still previews as 0.3 mm on the bed. Save the drawing
as a `.gantry` project to retain pen names, colours, widths, and assignments.

The visualisation shows:
- Dark background with the machine bed outline
- Orange dot at the machine origin
- Red +X / green +Y axis labels
- Blue dots for refill stations (named)
- Dashed bounding box with resize handles
- HUD: current position, scale, rotation, alignment
- During plotting: amber for the active stroke and muted green for strokes whose
  points the controller has accepted
- Per-layer source colours and physical pen/nib widths

---

## Re-processing an imported SVG (Edit > Re-process Source SVG)

Once an SVG is imported you can re-run the SVGToolBox pipeline against the
*original file* — without re-importing from scratch — via **Edit > Re-process
Source SVG...**. This is the "creative tweak" loop: change the hatching, recolour to a
palette, crop or rotate, check the before/after preview, then click **Apply**.
Processing has a progress overlay and **Cancel**; cancellation leaves the
drawing unchanged, while success creates one Undo step.

Shortcut: **Ctrl+R** on Windows/Linux or **⌘R** on macOS.

This dialog exposes **exactly the same option set** as the import dialog's
"Process artwork" tab (see the table above) — stroke width, palette, hidden layers,
the full hatch options, simplify tolerance, rotate, crop, and the optimize block
(Optimize path order, Linesimplify, Linemerge, Linesort, Linesort 2-opt,
Reloop). The two share one underlying control panel, so they cannot drift apart.
The exact recipe follows the imported SVG and is saved in `.gantry` projects.
**Reset to original artwork** selects an unprocessed recipe; click **Apply** to
restore the paths from the original source file.

> Note: the optimize block here runs at the SVG-DOM level. The same kinds of
> geometry clean-up are also available *after* import, at the command level, via
> **Edit > Optimize Commands (JSON)...** (simplify, reorder, merge) — that one
> works on the loaded drawing regardless of how it was imported. Use whichever
> fits your workflow; there's no need to run both.

---

## Optimising the command model (Edit > Optimize Commands (JSON))

Use **Edit > Optimize Commands (JSON)...** to apply path optimisation to the
current drawing (the command model — works the same whether it came from an SVG
import or an opened `.json` file). A small dialog prompts for:

| Control | Description |
|---|---|
| Simplify tolerance | RDP simplification of polylines (0 = off, default 0.2 mm) |
| Reorder strokes | Greedy nearest-neighbour reordering to reduce travel |
| Merge | Weld strokes that touch end-to-end into one continuous line (0 = off, default 0.2 mm). Many SVGs (especially from non-Inkscape generators) split a single visible line into lots of short segments; without merging, the pen lifts and re-lowers between every one — wasted motion, and an ink dot at each segment's start. Merging draws them as one smooth stroke. The console reports `strokes X -> Y` so you can see how many were welded. |

Optimization runs in the background. While it is working, Gantry shows an
animated **Optimizing artwork…** progress indicator and a **Cancel** button. A
cancelled optimization leaves the current artwork unchanged; the optimized
result and its Undo step are created only after the complete operation succeeds.

> Tip: Merge pairs with the **Pen down delay** setting — fewer pen-downs means
> fewer start-of-line ink dots. Merge removes most of them structurally; lower
> the pen-down delay to clean up whatever remains.

---

## Watercolor painting (optional)

For watercolor work, configure each paint pot as a refill station in
**Settings → Refill stations**, giving each one a **Color** (the paint it holds),
a default dip **Behavior** (`simple_dip`, `dip_swirl`, or `rinse`), a **Dwell**
time and a **Swirl** radius (see [Refill stations](#refill-stations)). Each layer
can explicitly override its station, dipping pattern, refill distance, and
preview nib width through **Layers & pens → Pen properties…**.

Assign each drawing layer's refill station and dipping pattern explicitly with
**Layers & pens → Pen properties…**. Station markers in the Live View are tinted with their
configured colours. Stations set to `rinse` are used to clean the brush between
colour changes.

All built-in patterns use the machine's normal pen up/down positions. `simple_dip`
performs two dip/lift cycles. `dip_swirl` and `rinse` perform two dip/swirl/lift
cycles, reversing circle direction on the second cycle. Controller-side dwell
and lift barriers prevent drawing travel from starting before the brush is up.
Station **Z Down** is reserved for future/custom patterns.

---

## Plotting

1. Connect to the plotter with **Connect**.
2. Adjust speed if needed with **Speed +** / **Speed −** / **Reset** under **Move pen manually**.
3. Click **Start plotting** (or **Check before plotting...** to run the checklist on demand without
   starting). By default **Check before plotting** opens the Check inspector first — see
   [Machine menu](#machine-menu); disable that in Settings to skip straight to plotting.
4. For each layer, the plotter pauses for **Pen ready — continue** (allowing brush/pen changes). When a layer finishes, Gantry submits pen-up and a return to work origin (0, 0), then waits for its planner barrier and fresh controller Idle before offering the next pen. The final job uses the same wait. Observe actual pen lift and clearance on hardware; simulation reports simulated completion.
5. Click **Pause** at any time to halt motion and raise the pen; click **Resume** (same button) to continue from where it left off.
6. Click **Stop** at any time to cancel. This immediately halts the plotter (including any motion already queued on the controller) and raises the pen, rather than just stopping new commands from being sent.

Multipass: set **Passes** (1–10) to draw every stroke N times.

### Live stroke progress

During a plot, the Live View marks the current stroke in **amber**. Once all of that
stroke's points have been accepted by the plotter backend, it changes to **muted
green**; pending strokes keep their normal layer colour. With multiple passes, a
stroke changes to green only after its final pass is accepted. Stopping a job clears
the active amber highlight but leaves already accepted strokes marked, making the
partial result easy to identify. Starting another plot or loading different artwork
resets these markings.

This is submission progress rather than direct sensing of ink on paper: GRBL may
still have accepted motion in its planner queue when the colour changes. Gantry does
not pause after every stroke to wait for physical-idle confirmation, preserving normal
streaming performance.

### Choosing which layers to show and plot (per-pen workflow)

The **Plot** checkboxes in Layers & pens lets you pick any subset of layers to
show and plot instead of the whole drawing — useful when each layer is a different
pen or ink colour:

1. The checklist shows one numbered row per layer in plot order, with its id,
   source-colour swatch, and physical nib-width control. All layers start ticked
   and widths default to 0.3 mm.
2. **Tick the layers you want, untick the rest.** Ticked layers are visible in the
   Live View; unticked layers are hidden and excluded from plotting/export. Use
   **All** / **None** to toggle everything at once.
3. The time estimate updates to reflect just the ticked layers.
4. Click **Start plotting** — only the ticked layers are plotted (and exported, if you use
   **Export G-code**). The drawing's position on the bed is unchanged, so every layer
   lands in register with the others.
5. When it finishes, swap the pen, change the ticked layers, and plot again.

Leave every layer ticked (the default) to plot the whole drawing in one job; you'll
still be prompted with **Pen ready — continue** between layers. With no layers
ticked, plotting/export does nothing and reports that no layers are selected.

**Colour layers:** with the **Colour layers** checkbox ticked (default), each layer
is drawn in its own colour — taken from the layer's source colour, brightened if
needed so dark colours (e.g. black line art) stay visible on the dark canvas, and
falling back to a distinct hue when a layer has no colour or two layers would look
alike. This makes it easy to tell layers/pens apart at a glance. Untick it to draw
every visible layer in one uniform colour.

While a plot is running, the jog/pen/edit controls (jog arrows and keyboard/numpad
jogging, Pen Up/Down, Home, position fields, Optimize, Overlay, Load/Import/Save,
Export/Replay and the raw G-code field) are disabled to prevent interfering with the
job. Only **Pen ready — continue**, **Pause/Resume**, **Stop** and the **Speed +/−/Reset**
override remain active. The controls re-enable automatically when the plot finishes or
is stopped.

The Live View HUD shows the current feed-rate override as **Speed: N%**, alongside the
head position, so you can see the effect of the Speed buttons at a glance.

### Time estimate

The Plot section shows **Est: M:SS** (or **H:MM:SS**) for the selected,
placed, multipass-expanded job. It uses the same transforms, bed clipping,
return-to-origin, configured refill/swirl and between-layer rinse route as plotting.
Every drawn segment is counted, including MOVE-to-first-endpoint strokes. Pen
settling is charged when the pen actually lowers; consecutive DRAW commands
without intervening travel keep the pen down. Unknown stations without a fallback
are skipped, as in execution. Hover for a per-layer breakdown.

Speed +/-/Reset changes the motion part of the estimate. Configured dip dwell and
pen-settle time remain fixed. Estimation never connects, moves a machine or waits
through a dip. This is a feed-and-dwell approximation: it excludes acceleration,
serial latency, pen mechanics and operator waiting. Exported G-code/replay timing
can differ from a live plot's host-side pen settling.

During plotting, live text shows elapsed wall-clock time and the current layer
number. Once commands complete, remaining time is extrapolated from command
progress; unequal command lengths, pauses and pen-change waiting can make that
approximation inaccurate. There is no separate measured per-layer clock. The
elapsed clock includes pauses and time spent awaiting operator confirmation.

### Live plot log

While plotting, expand **Diagnostics** to view the **Console**, which streams
what is actually happening:

- A `=== Layer 'L1' (1/3): 42 commands ===` line each time a new layer starts.
- Periodic `Layer 'L1': 100/420 commands (24%)` progress lines as it works through a layer.
- Every G-code line as it's sent to the machine (e.g. `> G1 X10.00 Y20.00 F3000`), prefixed
  with `>` — useful for confirming exactly what's being commanded in real time, or for
  diagnosing a stall.

### Move pen manually controls

| Control | Action |
|---|---|
| ▲ ▼ ◄ ► (tap) | Jog by the **Step (mm)** amount — one move per tap (large, touch-friendly buttons) |
| ▲ ▼ ◄ ► (press and hold) | Jog **continuously** in that direction until you release the button |
| Arrow keys / numpad arrows (8/2/4/6) | Same as a tap of the ▲▼◄► buttons, available only while a direction button in Machine has explicit keyboard focus |
| Shift + ▲ / Shift + ▼ | Pen Up / Pen Down |
| Step (mm) spinner | Distance per jog tap (0.1–1000 mm) |
| Pen Up / Pen Down | Raise / lower pen manually |
| Speed − / + / Reset | Decrease, increase, or reset the plotter's feed-rate override while jogging or plotting |
| Find starting corner (Home) | Unlocks GRBL, unconditionally raises the pen, waits for that physical motion to finish, then runs the firmware's configured homing cycle (`$H`) against the machine's physical limit switches at 0/0. Gantry waits for homing to finish, unconditionally raises and verifies the pen again, and then zeroes the work origin. The sequence does not rely on Gantry remembering the pen's previous state, so it is the same after a fresh connection or a stopped job. The action asks for confirmation first, since the plotter will move on its own. Requires GRBL homing to be enabled and configured on the controller (`$22=1` and the related `$23`/`$24`/`$25` settings). |

**Soft limits.** With **Soft limits** enabled (Settings → Geometry; on by
default), jog moves — including press-and-hold continuous jogging — are clamped
so the commanded position can't leave the bed: it stops at 0/0 on one side and at
the configured Machine Width / Height on the other, so you can't over-travel an
axis. The clamp uses the same orientation geometry as the on-screen cursor, so
the soft stops stay on the correct physical edges even when X/Y are inverted or
swapped or the machine origin is a different corner. The limits track the
position from the last **Home** (and from live position reports), so home first
for them to be accurate. Disable the checkbox to jog without clamping.

### Raw G-code

Type a supported command in the text field and press Enter. RC14 restricts GUI GRBL raw motion to reviewed absolute millimetre XY and configured pen commands. Unsupported modes fail, and explicit origin/settings writes invalidate reference review; see the firmware/reference section below.

---

## Exporting and replaying G-code

- **Export Reviewed Job as SVG** — save selected layers, placement and passes as one physical-size SVG. **Export Reviewed Job as SVG Package** writes the same combined SVG plus one file per layer in a ZIP. Out-of-bed points are clamped to the configured bed, with a warning before export. Names retain valid Unicode and whitespace. If a layer or pen name contains an illegal XML character, export explains how to rename it and preserves any previous destination. The page orientation and dimensions match the reviewed workspace, including origin and effective axis swap; the SVG matrix maps motor points onto that physical page. These files contain no pen-change gate, refill motion or controller commands. A stored historical job retains its geometry and colours. New job snapshots also retain named pens and widths, which are included in SVG metadata; layers from older histories without widths use a labelled 0.3 mm display-width assumption after confirmation.

- **Export G-code (for plotter)** — save the current command model as a `.gcode` file without executing it.
- **Replay G-code** — load and stream an existing `.gcode` file straight to the plotter (bypasses the command model).

---

## Projects, recovery, and job history

- **Open Project / Save Project** — use `.gantry` for an editable session. Save (Ctrl+S) reuses the current project path; Save Project As (Ctrl+Shift+S) chooses another file. Placement, named pens and their layer assignments, layer selection, pass count, and available source provenance are retained. Older projects and command JSON gain one independent pen per layer when opened.
- **Open Commands (JSON)** — imports an existing command model as a new project.
- **Export Flattened Commands (JSON)** — writes the currently prepared commands with placement, selected layers, and passes baked in.
- **Undo / Redo** — model-changing edits use multi-level history. Unsaved changes are marked in the window title and protected by the close prompt.
- **Recovery autosave** — while a project is dirty, Gantry writes a recovery snapshot and offers it after an interrupted session. Recover restores it as an unsaved project; Later or closing the prompt preserves it. Only Discard recovery deletes a deferred copy.
- **Recent Plot Jobs** — the ten most recent successful prepared jobs remain available from the File menu. Selecting a historical job opens its read-only stored preview and review before movement. The editable project stays intact; Return to artwork restores it. Changed machine geometry blocks replay. Re-plot uses the stored paths, transforms, stations and pen assignments with the **current pen-lift and speed settings**, stated in the review.

Placement fields commit with Enter or focus loss, with one Undo per completed
edit. Escape restores the previous value. Incomplete or invalid numbers remain
highlighted for correction; they do not prevent access to Stop.

Save and export completion appears above the canvas, including when diagnostics
are closed. Failures stay accessible through **Unresolved error** while newer
success notices appear. **Details** exposes long messages; viewing details does
not dismiss the error. A failed save keeps the dirty document and recovery copy.
Failed preferences or machine-settings persistence leaves the active settings
unchanged. Disconnect before changing the backend, serial port or baud rate, or
running machine setup. Connection fields stay visible but disabled while connected;
Preferences is unavailable during connection attempts and active operations.

File choosers remember the last folder used and reopen there next time, even
across restarts.

---

## Headless CLI

Use separate paths for the source, configuration, commands, metrics and G-code.
The SVG CLI checks these paths before writing. With `--toolbox`, crop accepts A4,
Letter or positive finite pixel dimensions such as `800x600`. The normal result
summary goes to stdout and errors go to stderr. Use `--toolbox-stats` for statistics.
Processor diagnostics use the Java logging category `gantry.svgtoolbox` at FINE.

CLI watercolor G-code uses the same built-in two-dip sequence as the desktop.
A layer's dip behaviour overrides the pot default. Swirls alternate direction and
return to the pot centre. Each dip uses the machine pen-down height. A missing
paint station falls back to `default_station` with a warning. A configured rinse
pot is visited between layers. Inspect existing batch jobs before plotting them
with this version because these instructions differ from earlier CLI exports.


```bash
java -jar cli/target/cli-1.0.0.jar \
  -i drawing.svg \
  -o output.json \
  --fit-to A4 \
  --padding 10 \
  --max-dist 500 \
  --passes 3 \
  --toolbox \
  --linesort \
  --reloop
```

Key flags:

| Flag | Description |
|---|---|
| `-i FILE` | Input SVG (required) |
| `-o FILE` | Output commands JSON (required) |
| `-d MM` | Max draw distance; 0 = no refill |
| `-s ID` | Default station ID |
| `-c MM` | Curve step (default 0.1) |
| `-f FORMAT` | Fit to: A6, A5, A4, A3, A2, A1, XL, or WxH mm |
| `-p MM` | Padding for fit-to |
| `-m` | Mirror horizontally |
| `--passes N` | Repeat every stroke N times (default 1; minimum 1) |
| `--toolbox` | Enable SVGToolBox pre-processing |
| `--palette COLORS` | Hex colours, comma-separated |
| `--hatch` | Enable hatching |
| `--pattern STYLE` | linear / cross / zigzag / wave / dot |
| `--style SPEC` | Per-colour hatch override: `HEX:ANGLE:GAP:PATTERN;...` |
| `--linesort` | Sort paths for minimum travel |
| `--linesort-twoopt` | Add 2-opt pass |
| `--reloop` | Rotate closed-path start points |
| `--handdrawn` | Hand-drawn waver (jitter along the normal) |
| `--handdrawn-magnitude PX` | Jitter amplitude (default 2.0) |
| `--handdrawn-segment PX` | Resample spacing (default 4.0) |
| `--handdrawn-wavelength PX` | Wobble wavelength (default 30.0) |
| `--handdrawn-seed N` | Random seed for reproducible output (default 1337) |
| `--optimize` | Greedy path reorder |
| `--optimize-tolerance MM` | Simplify the imported command paths after SVG processing |
| `--optimize-reorder` | Reorder imported command strokes after SVG processing |
| `--optimize-merge MM` | Merge touching imported strokes within the given tolerance |
| `--config FILE` | Read shared batch settings and station definitions from JSON |
| `--map-stations` | Map layers to stations from the batch config |
| `--gcode FILE` | Also emit a directly runnable G-code artifact |
| `--metrics FILE` | Also emit a JSON sidecar with layers, commands, strokes, points, draw/travel distance, travel ratio, tiny segment count, bounds, machine-readable warnings (code, message, measured value, threshold), and a plot-time estimate when `--config` is supplied |
| `--toolbox-crop FORMAT` | Crop: A4 / Letter / WxH |
| `--toolbox-stats` | Print statistics |

Run with `--help` for the full list.

### Vectorizing an image headlessly

`VectorizeCli` traces a raster image to SVG and can chain straight into the SVG
import above. Arguments are split on a literal `--`: everything before it goes to
the vectorizer (image → SVG), everything after it to `SvgImportCli` (SVG →
commands), with the produced SVG injected as the import's `-i`.

```bash
# image -> SVG only
java -cp cli/target/cli-1.0.0.jar org.trostheide.gantry.cli.VectorizeCli \
  -i photo.jpg -o photo.svg -s dp --canny-auto

# image -> SVG -> command JSON, metrics, and G-code validation artifacts
java -cp cli/target/cli-1.0.0.jar org.trostheide.gantry.cli.VectorizeCli \
  -i photo.jpg -o photo.svg -s sketch --sketch-skeleton true -- \
  -o photo.json --fit-to A4 --optimize-reorder \
  --metrics photo.metrics.json --config batch-config.json --gcode photo.gcode
```

The vectorize options (`-s` strategy and its parameters) mirror the standalone
vectorizer; run `VectorizeCli` with no arguments for usage, and see the
`vectorize` module for the full option list.

### PNG export, saved recipes and batch outcomes

The portable CLI bundles PNG support. `--format png` writes a PNG alongside the
SVG and metadata; it can still chain into command import. PNG retains the SVG's
transparent background; view black line art against a light background. PDF requires optional
Apache FOP on a custom classpath and is not bundled. Unavailable or unknown
formats fail with a nonzero exit code before generating the SVG.

The metadata sidecar is a reusable vectorizer recipe:

```bash
java -cp cli/target/cli-1.0.0.jar org.trostheide.gantry.cli.VectorizeCli \
  -i photo.png -o traced.svg -s squiggle --squiggle-density 1.2 --format png
java -cp cli/target/cli-1.0.0.jar org.trostheide.gantry.cli.VectorizeCli \
  --config traced.svg.json -o rerun.svg --squiggle-density 0.8
```

Saved parameters supply defaults; explicit CLI options override them, including
source, strategy, style, crop and output. New sidecars retain common and strategy
parameters, output format and crop. Older nested recipes remain readable;
settings omitted by an old writer fall back to defaults and cannot be recovered.

Batch vectorization processes independent files in filename order. A failed file
does not discard successful files, but the overall process exits nonzero and
reports failed filenames/counts. An empty input directory is an explicit no-op.
Same-basename or case-insensitive output collisions are rejected before writing;
rename ambiguous inputs or process them separately. Use a **separate output
directory for PNG batch export**: outputs that would overwrite any source photo
are rejected. Ordinary file exports may replace existing outputs; collision
preflight does not provide an overwrite prompt for unrelated existing files.

### Comparing image-art validation runs

For processor bake-offs, first run each image-art strategy through the chained
`VectorizeCli` command above with its own `--metrics <mode>.metrics.json` file.
Then aggregate the sidecars into one compact review report:

```bash
java -cp cli/target/cli-1.0.0.jar org.trostheide.gantry.cli.ImageArtValidationCli \
  -o image-art-validation.json \
  sketch.metrics.json squiggle.metrics.json needles.metrics.json isolines.metrics.json
```

For real-photo examples, see the [four-mode quality/cost review](validation/image-art/README.md)
and the current [Squiggle before/after review](validation/image-art/squiggle-fix/README.md).
The original Squiggle lost subject structure; the current implementation retains
it with the unchanged standard parameters, using position-independent shading
and connected sketch contours. More restored structure means more drawing and
travel: roughly 8–13 minutes estimated for the reviewed standard recipe, or
9–15 for the existing Studio preset. These are feed/dwell estimates, not measured
plotting times. No beginner default was promoted.

**Tonal squiggle shading** is a general stylization, not a portrait/background
selector. **Flat dark suppression** (CLI `--squiggle-background`) attenuates
locally flat dark areas wherever they occur, including dark subject interiors.
Set it to 0 to keep those tonal areas; white regions still stay blank. Detail
adds connected outlines; it does not guarantee facial likeness or tonal fidelity.
Check subject recognition, clutter and motion cost in the preview. Reprocessing
an older Squiggle source intentionally produces different geometry; previously
saved command/project geometry stays intact until reprocessed.

The report keeps one row per artifact with command/stroke/point counts,
draw/travel distance, travel ratio, tiny segment count, plot-time estimate, and
compact warning codes. Its summary identifies the lowest-travel, fastest
estimated, and fewest-tiny-segment artifact so a validation review can compare
plotter practicality rather than judging only the SVG preview.

---

## Troubleshooting

### Jog buttons move the wrong direction (e.g. left moves the pen down)

The bed outline, origin marker and jog directions are all derived from
**Machine Origin** + **Orientation** + the **Extra Invert X/Y** / **Extra
Swap X/Y** checkboxes (Settings → Machine geometry). If your plotter's axis
wiring doesn't match what those settings assume, jogging will feel rotated
or mirrored — e.g. left moves the pen down, down moves it right, and so on.

This is **not a bug**, it's a wiring mismatch — fix it with the checkboxes,
not by changing Machine Origin/Orientation (those should match the
physical bed, not be tweaked to compensate). The Machine Origin corner sets a
baseline axis direction and **Extra Invert X/Y toggle (correct) it** — so they
can un-invert an axis the origin already inverted, not only add inversion. With
**Extra Swap X/Y** on, screen up/down drives one machine axis and left/right the
other, so the Extra Invert that fixes a reversed direction may be the opposite
one — just toggle whichever flips the direction you see:

1. Set **Machine Origin** to the corner the machine actually treats as
   (0,0), and **Orientation** to match the physical bed (see next section).
2. With the plotter connected (or **Simulation (no physical hardware)**), jog ▲. If the pen
   moves toward the wrong bed edge, the X/Y axes are swapped on this
   hardware — check **Extra Swap X/Y** and try again.
3. Jog ◄ and ►. If left/right are reversed, check **Extra Invert X**.
4. Jog ▲ and ▼. If up/down are reversed, check **Extra Invert Y**.
5. Repeat until all four directions move the pen toward the correct edge
   of the bed *as you're looking at it*. Save.

These same flags also control where imported drawings land on the bed and
how the on-screen cursor tracks during jogging, so getting this right here
fixes both at once.

### Cursor / visualization moves on the wrong axis while jogging

If jogging itself moves the pen correctly but the on-screen cursor (or the
bed outline / origin dot / station markers) moves along the wrong axis —
e.g. the cursor moves horizontally when you jog Y — this was a known
rendering bug where the visualization recomputed its own axis
swap/invert instead of using the exact same composited values as the
hardware/jogging code, so the two could disagree whenever an "Extra"
flag and the Machine-Origin-implied invert were combined. This has been
fixed: the visualization now consumes the same effective swap/invert
values used for jogging and G-code, so the cursor always tracks the same
axes as the physical pen. If you still see this on a recent build, it's
worth filing as a bug rather than working around it with settings.

### Connecting on Windows fails or times out (CH340/USB-serial adapters)

- First connect attempt reports a read timeout, and the next attempt
  reports "Failed to open serial port": this was caused by a Windows-only
  serial driver quirk and a leaked port handle after a failed connect, and
  has been fixed. Make sure you're on a current build.
- If it still fails: confirm the port shown in **Serial Port** (click
  **Refresh**) matches the COM port in Windows Device Manager → Ports (COM
  & LPT), and that no other program (e.g. Arduino IDE's Serial Monitor) has
  the port open.

### Home (limit switches) does nothing or errors

`$H` only works if GRBL homing is enabled and configured on the
controller (`$22=1`, plus the matching `$23`/`$24`/`$25` settings) and the
limit switches are wired and triggering correctly. Gantry just sends the
command — it doesn't enable or configure homing on the controller itself.

---

## Paper formats

| Name | Size (mm) |
|---|---|
| A6 | 105 × 148 |
| A5 | 148 × 210 |
| A4 | 210 × 297 |
| A3 | 297 × 420 |
| A2 | 420 × 594 |
| A1 | 594 × 841 |
| XL | 430 × 600 |
| Custom | any WxH |

## Post-RC2 hardening behavior

Opening a project or command file, importing replacement artwork, re-vectorizing,
starting guided practice, and closing now share a Save / Discard / Cancel prompt
when the drawing is dirty. Append SVG keeps its existing additive behavior.
Project, recovery, command, config, history and CLI metrics files are staged in
the destination directory before replacement. Atomic rename is used when
available; other filesystems use a same-filesystem replacement without the same
crash-atomicity guarantee.

SVG import rejects DOCTYPE declarations and external entities, limits input to
32 MiB and nesting to 256 levels, and never fetches external SVG/CSS resources.
Save artwork as a self-contained SVG without a DTD if import rejects it.

G-code replay now previews a validated absolute-mm job before starting. Only
G21/G90/G94, explicit absolute XY G0/G1 moves, G4 dwell up to 60 seconds, and the
configured pen-up/down commands are accepted. G1 needs an explicit feed rate;
XY coordinates and speeds must fit the current machine settings. Relative moves,
homing, firmware writes, work offsets, and unrecognized commands are rejected.
Files exported by older versions may contain `$X` and `G92`; re-export them with
this version. Watercolor files with station-specific Z depths may also require
the normal Gantry plot workflow instead of replay.

Confirm the machine's current work origin before replay. Stop remains available;
controller errors, missing acknowledgements, and cancellation abort replay and
attempt motion halt and pen lift. Recovery cannot guarantee pen movement when a
controller or serial connection is unavailable. Failed recovery is logged.

Help > Copy Diagnostics omits console/error lines that look like paths or
credentials. Review the copied report before posting it in an issue.

### Initial DRAW and the work origin

A disconnected preview/export plans an initial DRAW from work origin (0,0).
Include an explicit initial MOVE in command files to establish the intended start.
Before an initial DRAW without MOVE or a known refill, execution checks reported
position. A known non-origin/nonfinite position rejects the job with instructions
to add MOVE or deliberately return pen-up to origin and review again; it does not
silently position the machine. Halt/pen-up recovery still applies. If the backend
cannot report position, a warning records the origin assumption; this does not
establish actual position. Mock results cannot substitute for physical checks.


### Motion completion and serial simulation (RC14)

At a layer boundary Gantry submits the pen-up return to work origin, then waits
for a planner synchronization acknowledgement and newly requested **Idle** status
before offering the next pen. The final successful job/history entry waits for the
same barrier. Home synchronizes its pre/post-cycle pen lifts through this barrier
as well, so an old Idle report cannot permit a still-queued lift to be skipped. Station checks, manual sequences and replay also retain ownership
until their completion wait finishes. Ordinary drawing acknowledgements and
submitted progress still mean command acceptance, not measured physical progress.

The wait shares the configured response timeout; Stop remains available. A missing
acknowledgement, rejected barrier, alarm, reset or lost connection prevents successful
completion. An Idle report cannot replace a missing acknowledgement. Unsupported
firmware fails the barrier explicitly; validate the actual firmware before use.
File export reports commands written, and simulations report simulated completion.
Neither provides physical feedback. Pen lift mechanics and actual pot clearance
still require observation on your machine.

The serial simulator models queued XYZ moves, work offsets, Run/Hold/Idle,
configured pen commands, dwell, Home and reset using a documented GRBL subset.
Motion and dwell run at 20 times nominal speed for practice; this is not an estimate
of physical performance. It has no physical endstops, acceleration, actuator or
ink model. See the [backend contract](BACKEND_CONTRACT.md) and
[verification record](release-results/2026-11-21-completion-serial-simulator.md).
These additions ship in RC14; older immutable downloads remain unchanged.

## Firmware limits and machine reference (RC14)

GUI GRBL connections, including **Serial GRBL simulator**, require **Machine >
Review firmware limits...** before XY moves. The Check view offers the same action.
It reads acknowledged `$130/$131` travel and `$110/$111` feed limits without
writing firmware settings. Z-axis pen mode also needs a valid `$112`. Missing,
unsupported, nonfinite or invalid values block review with an explanation.

The dialog shows your configured profile, feeds and reported WCO beside firmware
limits. Select the controller's actual machine-coordinate ranges explicitly:
each axis is either −travel…0 or 0…travel. Do not infer this from the artwork,
origin corner or homing direction mask. Confirm the actual machine reference and
paper/work origin. Firmware limits shifted by WCO are intersected with your
existing profile; smaller calibrated dimensions remain unchanged. Configured
feeds over the conservative smaller XY maximum are rejected. Review Pen & Speeds
manually; no automatic cap or enlargement is applied.

![Dark firmware review showing profile limits, reported work offset and explicit reference confirmation](images/workspace/firmware-review.png)

This example uses the serial simulator. Its reported coordinates and selected
range illustrate the dialog; choose the actual values for your own controller.

Calibration and station-test wizards keep a **Review firmware limits...** control
inside their modal window for GRBL connections. This remains reachable after
connecting there, Home, Stop or calibration setting writes; no XY gate is bypassed.

![Dark calibration wizard with firmware review available inside the modal window](images/workspace/calibration-firmware-review.png)

Starting a fresh firmware read invalidates the previous approval; cancelling or
failing that read/review leaves XY blocked until a new review is approved.

Firmware reference review also requires an explicit `$13=0` (millimetre status
and WCO reporting). Missing/inch/invalid report units are unsupported and block
approval; Gantry does not change them automatically. The actual reported work
position must fit the reviewed envelope. GRBL distinguishes report units from
command units: [upstream configuration](https://github.com/gnea/grbl/wiki/Grbl-v1.1-Configuration#13---report-inches-boolean).

**Home** with switches runs `$H`. A power-on/reference position is not proof that
homing occurred. Paper/work origin is the registration used for drawing, and
returning to work origin only commands X0/Y0. Reading settings proves none of
these physical facts. Stop, reset, alarm, disconnect, WCO or relevant profile/feed
changes invalidate the review; after suspected lost steps use **Machine > Mark
reference uncertain**, then establish and review the reference again. Home itself
requires a new review afterward. Disconnect skips XY parking while unreviewed.

Drawing, frame, travel and applicable station/swirl clearance must fit the reviewed
firmware/profile intersection before motion starts. Existing profile clipping is
preserved; firmware boundaries reject rather than silently adding more clipping.
Expert raw commands accept reviewed absolute millimetre XY and configured pen
commands. Unsupported motion/modal syntax is rejected. Explicit origin/settings
writes invalidate reference review. The lightweight mock and file export do not
establish actual firmware limits or physical reference.

## Reviewed partial restart and reverse (RC14)

**File > Review partial restart...** opens the saved prepared pen job, or captures
the current prepared selection if none exists. Normal pen plotting records a
checkpoint before motion. After Stop, alarm or application loss, reopen with the
original machine/profile. Reopen the original project unchanged, or clear the
current artwork to review the stored job. Changed geometry, placement, selected
layers/order, passes, pens or machine settings block incompatible reuse.

![Dark partial-restart review after Stop, showing uncertain progress and a selected reverse proposal](images/workspace/partial-restart-uncertain.png)

The screenshot follows an actual Stop during simulated pen-down travel. The
uncertain progress is retained across application restarts.

Click a path or its exact layer/command/pass occurrence in the list. Purple marks
the selected start, muted paths are skipped. Forward traverses selected → end.
Reverse traverses selected → first, reversing each stroke's vertices and layer/
pass traversal. Every retained stroke starts with an explicit pen-up positioning
move. The subset retains its original controller coordinates; it is not centered
or rotated again. Each layer still requires its pen confirmation.

The dialog separates started/submitted, acknowledged and controller-confirmed
progress. Acknowledged does not mean physically finished. Only completed layer
parking barriers confirm prior strokes at the controller. Everything beyond the
last barrier remains uncertain after Stop or process loss, including a partly
inked stroke. Inspect the paper and explicitly choose what to replay or skip.
Controller completion still does not prove ink or paper registration.

Confirm all three reviews: machine/profile mapping and paper/work origin; pens,
layer order/inclusion and outstanding pass occurrences; uncertainty replay/skip
choice. OK prepares a read-only partial job and starts nothing. Recheck firmware/
reference and normal physical checks, then use Start and the pen gates. Cancel
saves the proposed selection/direction without preparing or starting motion.
There is no automatic resume, including on startup. Changing the proposal after
approval requires review again.

Proposals persist beside settings as `restart-proposal.json` (small atomic
progress updates) and `restart-proposal.json.job.json` (full prepared source and
identities). Do not edit either. Corruption and write failures are reported;
**File > Discard restart proposal...** explicitly removes the saved proposal
without moving hardware. Starting a different unfinished pen job asks before
replacing it. Saving a project alone does not replace the prepared checkpoint.

Refill commands, automatic refill budgets and inter-layer rinsing block this
workflow with an explanation. Brush loading, cleaning, drying and color transitions
need their own restart policy. Normal watercolor plotting remains available.
See the [software verification and limits](release-results/2026-11-22-firmware-anchors-restart.md).

![Dark restart review with a forward selection and the three explicit confirmations](images/workspace/partial-restart-reviewed.png)

This second-process example reviews the saved proposal before preparing it.
[Completed partial job](images/workspace/partial-restart-complete.png) shows the
retained strokes after the normal Start and pen-confirmation steps.
