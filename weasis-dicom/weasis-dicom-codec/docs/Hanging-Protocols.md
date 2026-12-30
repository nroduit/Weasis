# Hanging protocols

How a study is hung by a protocol instead of opened on its first series: the protocol model, the
series features it matches on, the engine that computes a plan, the applier that hangs it on live
viewers, the reading sessions that restore a display, and the exchange with DICOM. The user side
(the protocol bar, *Save as protocol*, the *why* panel, the settings) is described on the user
site; the command surface is `hp:` and `state:` (`weasis-cli help hp`).

## Where the pieces live

| Module | Package | Holds |
|---|---|---|
| `weasis-dicom-tools` (external) | `org.weasis.dicom.hp` | the DICOM Hanging Protocol model: `HangingProtocol`, image sets, display sets, selectors, comparators, definitions |
| `weasis-dicom-codec` | `org.weasis.dicom.codec.hp` | the engine and everything headless: features, feature selectors, the plan, the deriver, validation, the JSON form, the built-in library, DICOM exchange |
| `weasis-core` | `org.weasis.core.api.hp`, `org.weasis.core.ui.editor.image` | the layered documents of protocols and sessions; `HangingLayout` and `ViewState`, the typed display a viewer captures and restores |
| `weasis-dicom-explorer` | `org.weasis.dicom.explorer.hp` | the applier on live viewers, the active hanging, the opening path, sessions, corrections, the `hp:` and `state:` verbs |
| `weasis-dicom-viewer2d` | `org.weasis.dicom.viewer2d` | the protocol bar, the cell indicator, the *why* tool, *Save as protocol* |

## The protocol

A protocol is a DICOM Hanging Protocol (PS3.3 A.44) plus a Weasis extensions block. The DICOM
part says what to select (image sets: selectors on attributes), how to lay it out (display sets
per presentation group, a group being one reading step) and in which order (sorting operations,
scrolling and navigation groups). `WeasisExtensions` says what the IOD cannot: display state by
reference to the registries (preset, color map, measurement and masking profile ids), feature
selectors on the normalized series features, the viewer type of a display set (2D, MPR, 3D) and
its non-image cells, the placement of the viewers in the workspace, the loading strategy and the
UI profile of the protocol or of each step. Members a version does not know are kept and written
back unchanged.

A display set may derive its series instead of showing an acquired one: the Weasis extension
`derive` names a kind (`subtraction`, `mpr`), the image set the derivation starts from (its own by
default), the image set of a mask and the plane of a reformat; the engine plans the cell with the
source series and a `Derivation`, and `HangingPlanApplier` prepares the step off the event thread
(and asks the `VolumePrefetcher` extensions to build, in the background, the volumes the MPR,
volume-rendering and reformat cells of the other steps will need)
by asking the `DerivedSeriesProvider` of that kind to build the series before it is hung. A mask
that does not resolve leaves the acquired series in the cell, with the reason. With `fallback` the
derivation happens only when the display set's own image set resolves nothing, an acquired series
being preferred to a computed one: the built-in *CT* protocol fills its coronal and sagittal
cells with reformats of the axial soft-tissue series when the study has none (the cell indicator
shows *second choice*). A display set may also project its series through a slab instead of
showing its images: a `SLAB` Reformatting Operation Type with its Reformatting Thickness, or the
Weasis extension `projection` (mode `MIP`, `MINIP` or `MEAN`), gives the cell a
`ViewState.Projection` the 2D viewer realizes as a MIP pane. The built-in *MR breast* protocol
hangs the pre-contrast and post-contrast T1, their subtraction and a MIP of the subtraction this
way.

A display set may blend a second series over its own: the Weasis extension `fusion` names the image set of the overlay, its color map and its opacity.
The engine plans a fused cell as it plans a deriving one: the cell shows the best series of its image set, even when another cell of the step shows it, and its pane carries a `ViewState.Blend` with the best series of the overlay image set, which the viewer blends when it restores the pane.
An overlay that does not resolve leaves the base alone, with the reason.
A fused cell may also derive its base, in which case the overlay is blended over the reformat.
A cell without fusion clears the fusion its pane had from the step before, since a step reuses the panes of the viewer.

An image set may be `required`: the protocol then applies only to a study that fills it, which is how a protocol asks for two kinds of series at once.
The built-in *SPECT with CT* and *PET with CT* protocols require a CT and an emission series, and hang three steps: the axial CT, emission and fused cells, then the CT and the fused cells in the three planes, then the nine cells with the emission row.
The first step is a 2x2 of the axial CT, the fused cell, the emission series and a coronal projection (MIP) of the whole emission volume, the one cell of the step that needs a reformat.

Four more options of a display set shape the reading steps.
`onlyWith` names an image set the cell depends on: the display set is left out when that image set resolves nothing, whatever the partial data handling, so a comparison step (current beside prior) disappears when the patient has no prior.
`shared` lets a cell show the best series of its image set even when another cell of the step shows it, the way to hang one series twice with two windows.
`remaining` makes a repeated display set the catch-all of the protocol: it shows only the series no earlier step shows, and the series beyond `repeat` continue over further steps of the same grid.
The display option `cine` starts the stack of its cell when the step is hung, each cell playing its own loop; a cell that does not ask stops a cine left running in its pane.
An image set of a prior may be `sameAnatomy`: a prior study fills it only with series of the anatomy of the current study (the same region or a region of the same group); a missing anatomy excludes nothing.

The built-in library follows the conventions other viewers and the DICOM examples share.
A CT hangs the soft-tissue series beside the lung or bone series, then the coronal and sagittal planes, then the current series beside the most recent prior of the same anatomy (current left, prior right, linked).
*CT chest* and *CT head* apply by the anatomic region: the first cell keeps the window of the image, the second shows the lung (or bone) series, or the same series again, with the lung (or bone) preset.
An MR hangs one matrix (T1, T1 after contrast, T2, FLAIR, diffusion, ADC), then the other series.
A radiograph is paired with the same view of the prior (frontal with frontal, lateral with lateral), one step per view.
A mammography opens on an overview of the four current views over the four prior ones, then compares CC and MLO.
Ultrasound clips and angiography runs start playing, and the series beyond a grid of six continue over further steps, for the last-resort protocol too.

`ProtocolJson` is the working form: one entry `{id, schema, dicom, weasis}` where `dicom` is the
dataset by keyword (`DicomJson`). The entries are a layered document, `hp.protocols.json`
(`HangingProtocolDocuments`): the built-in library shipped by the codec (`BuiltInProtocols`, one
protocol per imaging type, two more for the chest and head CT), the site folder `config/hanging-protocols/` (one protocol per file)
and the user document. A protocol of a higher layer overrides the one of the same id below it.

`ProtocolExchange` writes a protocol as a Hanging Protocol Storage object and reads one back; the
Weasis extensions travel in a private block the reader restores, an object without it imports with
its DICOM selectors alone.
A protocol that states no level is written as `SINGLE_USER`, and one that was read from an object keeps its SOP Instance UID only until it is edited (the editor, an applied correction rule): two objects of different content never share a UID.
The object is written in UTF-8 (Specific Character Set `ISO_IR 192`), so a name or a description keeps its accents.

## Series features and selectors

The engine does not match on raw attributes only. `SeriesFeatureExtractor` derives for a series
a `SeriesFeatures` value, kept on the series until an image is added to it, a derivation table changes or the feature providers do: modality, role (localizer, image, derived, secondary capture...), plane,
coded anatomy, laterality, view, MR weighting, CT kernel family, slice thickness, temporal kind,
contrast, the corrections of a PET series, what an NM series holds (a reconstruction or its
projections, emission or transmission, attenuation corrected or not), and so on, read from the tags by the rules of PS3.3; nothing is guessed from a missing
attribute and every vendor reading is marked where it happens. A `FeatureSelector` matches on
these features with three usages: `MATCH` and `NO_MATCH` are hard filters like the DICOM
selectors, `PREFER` is a weighted preference that ranks the candidates instead of excluding them,
so the engine proposes the best series when several pass. `DerivationTables` hold the vocabulary
the extractor maps descriptions and codes to.

## The engine and the plan

`HangingEngine` matches the enabled protocols of every layer against the series of a study, in the
three steps of the standard: protocol selection (a definition applies to a series of the study;
the protocol is scored by the specificity of its definition, its required image sets, the share
of its image sets that resolve and its level; it does not apply when a required image set
resolves nothing), image set resolution (filters, then preferences) and display set filling.
A definition is compared with the features of each series (modality, anatomy, laterality), not
with the header of its first image alone. A numeric preference (the thinnest slices, the most
images) gives its whole weight to the best value and a smaller share to each next value: series
of the same value get the same share, whatever their order in the study.
Time-based image sets bind to the priors of the patient (`PriorStudy`, ranked from the most
recent). The result is a `HangingPlan`: per reading step a `HangingLayout` (the grid, its cells,
the synchronization) and, per cell, the series chosen, how it matched (exact, preferred,
fallback, shared, nothing), why, and the alternatives. The plan is a pure value computed before
any view exists: `hp:match` returns it, the applier hangs it, the *why* panel explains it and the
tests assert on it. `DisplayOrientation` turns a Display Set Patient Orientation into the rotation
and flip of a cell.

The priors are the other loaded studies of the patient. With the setting `weasis.hp.priors=ARCHIVE`
(default `LOADED`), a prior image set that no loaded study fills is looked for where the study came
from (`PriorLookup`, explorer): the DICOM node it was retrieved from is asked with a C-FIND at the
study level, its DICOMweb service with QIDO-RS, by Patient ID. The older studies that share a
modality with the current one are ranked together with the loaded priors (`PriorStudy.withKnown`),
`HangingEngine.priorsToFetch` names the most recent study each empty set accepts, and at most
`weasis.hp.priors.max` of them are loaded without opening a viewer (`dicom:retrieve --background`
for a node, a DICOMweb load that follows the download strategy otherwise). The active hanging is
then planned again: the step being read is hung again only when its cells change, otherwise the
plan is replaced under the display and the comparison step shows the prior when it is reached.
`dicom:priors --study` lists what the archive holds, with `wanted` on the studies the protocol
takes.
The archive is asked after every hanging of a protocol, at the opening or by hand (the protocol bar, `hp:apply`, `hp:group --protocol`), once per study and protocol: a comparison protocol chosen after the opening gets its priors too.
An archive that did not answer is asked again at the next hanging of the study, not before a minute.

A cell starts on the image its display names (`position`): a relative place in the stack, the choice by plane of `auto`, or the first image of interest of the series (`interest`).
The codec does not see the key objects, the presentation states and the drawings that make an image interesting: the explorer gives them through `InterestProvider`, with the first one in the order of the series, and the plan names that instance for the pane to start on.

`ValidationReport` runs the matching over a folder of studies (`hp:validate --corpus`), the
regression test of a library, and `ProtocolLint` (explorer, as it knows the registries of the instance) checks a protocol file without any study.

## Writing a protocol by hand

A protocol is also written as text, by a person or by an agent, and three pieces make that safe: the vocabulary and the scaffold in the codec, the lint in the explorer.
`ProtocolVocabulary` is the one table of what the `weasis` block takes: the features with their type and values, and the members of each object (`hp:vocabulary`).
`ProtocolScaffold` writes the entry of a new protocol from the labels of the cells of each reading step, so the DICOM part is never typed (`hp:draft`).
`ProtocolLint` reads the JSON as written, before the model does, because the reader is lenient by design: it keeps a member it does not know and drops a selector whose feature it does not know, which lets an older version read a newer protocol but hides a misspelling.
An unknown member, feature, usage or value is an error of the lint; a member this version keeps without acting on it (`maskingProfile`, `placement`, the `measurementProfile` of a display, the `order` and `sampling` of a loading) is a warning, as is a loading member where it has no effect (`skip` on the protocol, `strategy` on a display set), and so is a preset, color map or UI profile id the registries of the instance do not hold (`ProtocolLint.Known`), since the protocol still hangs.
`hp:import` runs the lint on a JSON file and refuses one with errors unless it is forced; the site folder and the user document are read without it, so a protocol of a newer version still loads.
A member added to `WeasisExtensions` is added to `ProtocolVocabulary` in the same change: the built-in library is linted by the tests, so a member it uses and the table lacks fails the build.
The steps an author follows are the skill [skills/weasis-hanging-protocols](../../../skills/weasis-hanging-protocols/SKILL.md), whose examples the tests lint too.

## The visual editor

The editor of the preferences shows a protocol as the display it produces: the reading steps are tabs, each one the grid of its cells, and the selected cell shows the rule that chooses its series and its presentation.
It opens from the protocol list of the preferences (*New…*, *Edit…*), from the protocol bar on the protocol that hung the display, and with `hp:edit`.
`ProtocolDraft` (codec) is the model it edits: steps, cells and rules (image sets) read from the JSON of an entry and written back to it.
Every item keeps the members the draft does not model, so an edit never loses what was written by hand; the Image Set Numbers, Display Set Numbers and presentation groups are given again on writing, and the members that refer to them follow (`onlyWith`, `derive`, `fusion`, the scrolling groups, the navigation indicators).
A rule leaves the draft with its last cell, unless another cell builds what it shows from its series (a derivation, a fusion overlay), which the lint accepts as a use; a condition is no such use, so the `onlyWith` of the other cells goes with the rule (removing the prior cell of a comparison leaves a plain current cell), and the base of a fusion is written from the rule the cell has.
The tests read every built-in protocol into a draft and compare what it writes with what it read.
`ProtocolEditing` (explorer) is the service behind the dialog `ProtocolEditor`: the draft of an entry or of a new protocol, the check of `ProtocolLint` on every change, the plan of the engine on a loaded study for the preview of each cell, the dry run over the loaded studies, and the save to the user layer, refused while the check finds an error.
A built-in or site protocol opens read-only; *Duplicate to edit* turns the draft into a protocol of the user under another id, and nothing is stored before the save.
The grid of a step is the one the engine derives from the number of cells (`HangingEngine.gridFor`) until a cell is split or merged, or a column or a row is sized: the step then names its grid in `weasis.layouts`, by presentation group.
*Split side by side* and *Split top and bottom* cut the selected cell in two, the new half a cell with a rule of its own, while the other cells keep their size; *Merge sideways* and *Merge down* give the selected cell the place beside or below it, and the cell that was there leaves the step; the line between two columns or two rows is dragged to size them.
*Equal sizes* and *Automatic grid* undo the sizes, and the whole grid of the step.
The grid is a `ComponentGrid` id: `<rows>x<cols>`, then `_m<row>.<col>-<rows>x<cols>` for each merged cell (its top left cell, from 1, and the rows and columns it covers), `_c<w>-<w>…` for the relative widths of the columns and `_r<w>-<w>…` for the relative heights of the rows, so `2x2_m1.1-2x1_c3-2` is a tall cell on the left, three fifths wide, beside two cells.
The display sets of the step take its cells in order, along the rows, a merged cell counting once.
The engine hangs the grid of a step when it has a cell for every cell hung; a grid with merged cells or sizes is hung only when the step shows the cells it declares, so a step that drops a cell without a series (`ADAPT_LAYOUT`) or repeats a display set falls back to the derived grid.
The first image box of every display set also states its place as DICOM does, in Display Environment Spatial Position (0072,0108): `x1\y1\x2\y2`, the upper left corner first, the origin at the lower left of the display environment (`ImageBoxPositions`).
The editor, `hp:draft` and *Save as protocol* write it from the grid of the step, the grid taking the whole environment, and the DICOM export completes it for a protocol that leaves it out, as the built-in ones do, since the attribute is type 1.
A step that names no grid in `layouts` takes the one its image boxes describe, which is how the arrangement of a protocol from another application is hung: the area the image boxes of the step cover together is the grid, the edges they share its lines.
The Nominal Screen Definition Sequence (0072,0102) says which screen an image box sits on: the screen that holds its center, the screens ranked from left to right then from top to bottom (`ImageBoxPositions.screens`).
When the image boxes of a step lie on several screens, the cells of the first one are hung in the window of the step, those of the second on the screen `viewer-1` and those of the third on `viewer-2`, each screen in the grid its own image boxes describe (`HangingPlanApplier.nominalScreens`).
A screen the workstation does not have joins the last one it has, with a warning, and on a workstation with one screen the step stays in one window, folded into the grid all its image boxes describe together.
A `screen` a display set names in the `weasis` block wins over the nominal screens.
A hanging hung again keeps its viewers: the cells of the step go to the 2D viewer of the step, never to one a hanging opened for a screen role, the cells of a role screen go to the viewer the previous hanging opened for that role, and a viewer opened for a role that the new hanging does not use is closed, as its MPR and 3D viewers are.
Written, the screens are the other way round: when display sets name a `screen` role, the protocol gets a nominal screen definition per screen, equal strips of the display environment side by side, the screen of the steps first, then the roles in the order `control`, `viewer-1`, `viewer-2`, `color`, `portrait`.
Each is a nominal 1920 x 1080 screen, upright for `portrait`, with a minimum color bit depth of 8 for `color` and a grayscale one for the others, and every image box is placed in the strip of its screen: in the grid of the step when the whole step is on that screen, else in the grid derived from the number of its display sets on that screen, which is the one hung there.
A reader that knows nothing of the `weasis` block then finds which cells go together on a screen; it does not find the roles, which DICOM cannot say, so Weasis itself reads the second strip back as `viewer-1`.
The editor, `hp:draft` and the DICOM export write them; the export also states the number of screens, and completes an entry stored before, whose roles are in the `weasis` block only.
The editor shows the screens of a step: a frame around the cells of each one, with the name of its role above, *Screen of the step* for the one the step opens on.
Cells that name a screen role are drawn as they are hung, each screen in the grid of its number of cells, and the grid actions are disabled, since the step then has no single grid to edit.
A protocol that defines nominal screens without a role, as one of another application does, keeps its grid, and the frames show which cells go to the first viewer screen and to the second.
The list *Screen* of the selected cell names its role, or *Screen of the step* (`ProtocolDraft.setScreen`); taking the last role back also drops the strips written for the roles.
A protocol that names no role keeps the definitions it has, but for such strips, which are removed when the roles they were written for are gone.
The positions of a step whose display sets name a screen ask for no grid: in one window it keeps the grid `layouts` names or the derived one.
The positions of the derived grid ask for nothing, so such a step still follows the cells that are hung.
Positions that overlap, leave a cell out before the last one or do not follow the order of the display sets describe no grid; the check of a protocol notes them as a warning, as it notes positions that describe another grid than the one `layouts` names, which is the one hung.
A viewer builds the layout from the id alone (`ImageViewerPlugin.gridOf`), so a kept session, `view2d:grid` and the DICOM export of a session, which writes the rectangle of each cell, carry it as any other grid.
The cells of a step that scroll together are a link group, a scrolling group of the Synchronized Scrolling Sequence (0072,0210); a step may have several.
The editor draws them: every linked cell carries a chip with the letter of its group on the color of the group (`A`, `B`… in the order of the first cell of each group), and a bar of that color joins two cells of a group that lie side by side or one above the other.
The list *Scrolls with* of the selected cell moves it to a group, starts a new one or takes it out (`ProtocolDraft.linksOf`, `linked`, `newLink`); a group of one cell is not written.
The hanging honors the groups (`HangingEngine.linked`): when the 2D cells of a step are not all in one scrolling group, every pane carries the id of its link group in its state (`linkGroup` of `ViewState.ViewPresentation`, `ViewCanvas.LINK_GROUP_CMD` on the pane), `group-<n>` for the cells of the n-th scrolling group and `alone-<display set>` for a cell in none.
The stack synchronization of the 2D viewer then keeps, around the selected pane, only the panes that carry its id (`DicomSynchManager.handleStackMode`), in the other visible viewers of the patient too, so a group spread over two screens still scrolls together.
A step whose 2D cells are all in one group, or all in none, names no id and follows the synchronization of the viewer as before; MPR and 3D cells take no id.
The priors of another frame of reference are synchronized manually with the first pane of the current study in their own group (`HangingPlanApplier.manualSynchPairs`).
A session keeps the ids with the state of its panes, and *Save as protocol* writes them back (`ProtocolDeriver`): a scrolling group per link group of the display with two cells at least, the panes without an id forming a group of their own; when every pane scrolls on its own, no group can say it and the display sets name the synchronization `none`.
The header of the editor holds what the protocol is defined for: beside the modalities, the body region and the side of the Hanging Protocol Definition Sequence (0072,000C).
*Anatomy* lists the region groups (`RegionGroup`, their SNOMED CT codes), *Any region* removing the Anatomic Region Sequence; a region of the protocol that is no group stays in the list as it is written.
*Laterality* is right, left, both sides or unpaired, *Any side* removing it; both are written to every definition, one per modality (`ProtocolDraft.setAnatomy`, `setLaterality`).
A definition applies when a series of the study has its modality, lies in its region and has an image of its side, and a region and a side add to the specificity that ranks the protocols (`HangingEngine.specificity`).
*Enabled* and *Apply automatically* set how the protocol is used.
A disabled protocol (`enabled: false` on its entry) is no candidate at all.
The flag belongs to the place where the protocol is used, not to the protocol: an export does not carry it, and a protocol the user turned off stays off when an import, a save under its name or an applied correction rule replaces it (`ProtocolEntries.store`).
A protocol that does not apply automatically (`automatic: false` in its `weasis` block, `WeasisExtensions.automatic`) stays a candidate: it is ranked, listed by `hp:match` and offered in the protocol bar, and applied when asked, but the protocol hung when a study opens is the best one that is automatic (`HangingEngine.automatic`).
`hp:apply` without `--protocol` hangs that same protocol, or the best one when none is automatic.
The protocol bar of a hung study matches the study again on the protocols as they are now each time it lists them (`ActiveHanging.candidates`, `protocols`), so a protocol saved, edited or enabled after the study was hung is offered without hanging the study again; a protocol the hanging was matched against that no layer holds, one read from a file, stays offered.
The list of the preferences has a column for each flag (`ProtocolEntries.setEnabled`, `setAutomatic`: a built-in or site protocol gets a user copy carrying the flag), and *Save as protocol* has the same *Apply automatically* check box.
What the editor does not show (derivations, fusion, loading, placement, the UI profile of a step) is kept as written and is edited as text.

## Hanging on live viewers

`HangingPlanApplier` hangs one step headlessly: the 2D cells of the step become one 2D container
that takes the step's layout, a display set whose viewer is MPR or 3D opens its own container and gives it, from its display, the slab of the three planes (`mpr`: mode and thickness in mm) or the preset of the volume rendering (`preset3d`), and the MPR grid whose large pane shows the first of the `planes`; a
container of the same patient is reused when the placement says so. The option `dock` of such a
display set says where its container goes: `tab` (a tab beside the 2D container), `right`,
`bottom`, `left` or `top` (a split of the same window on that side of the 2D container) or
`window` (a viewer window on the screen the display set names with `screen`, else on another
screen than the main window; with a single screen it is a tab, with a warning). Hanging again
keeps the MPR and 3D containers that still show their series at the same dock, and closes the
ones the new step does not use. The plan stays attached to
the viewers it produced (`ActiveHanging`), which is what the protocol bar, `hp:sets`, `hp:group`
and the corrections read: another step, another candidate protocol, the same step again, each
re-hung in place. `HangingOpener` is the opening path: the series of a patient are collected while
they arrive and, once they stop for a quiet period, the best protocol is matched on the most
recent study and its first step hung; a series arriving later fills a cell left empty, never
replaces one shown, and it does so within the longest wait even while images keep arriving. Hanging publishes the view context, so the tools, toolbars and UI profile of
the workspace follow it (see `weasis-core/docs/Workspace-Docking.md`).

When the load follows the protocols, the opener also asks for the downloads the plan needs, as the `loading` members of the protocol say (see `weasis-dicom-explorer/docs/Retrieve-Paths.md`).
A hanging nobody asked for at that moment (the opening, the priors that arrive) and a command with `-y` never wait on a dialog: a question a viewer would ask, as a volume to rectify, takes its recommended answer (`PromptPolicy.ACCEPT`); a step or a protocol chosen by the user in the bar still asks.
A hanging that fails is tried three times, each later than the one before, then the first series opens the old way.
The reading steps of the active hanging answer three keyboard actions of the DICOM viewer, next step, previous step and hang again (`ShortcutManager.ID_DICOM_HP_*`), which go through the protocol bar.

The non-image cells of a display set (`cells`: the attributes of the image, the histogram, the line profile, the ECG and the report of the study) are put in the grid of the 2D container when it is hung (`HangingPlanApplier.withComponents`): each takes the grid cell after its image cell, the cells behind move on and the grid grows.
The grid is a `ComponentGrid`, whose id says which cells hold a component (`2x2+histogram@2`), after the merged cells and the sizes a step may name, so a kept session and `view2d:grid` name it as any other grid.
Each type is a kind of `LayoutComponents`: `LineProfileView` in the core, `WaveformCell` and `SRTextCell` declared by the waveform and report plugins on `StudyObjectCell`, which follows the study of the selected view; the same kinds are offered in the layouts of the user.
The cells of the plan stay numbered by image: `ActiveHanging.correct` takes the number of the plan (what `hp:explain` and `hp:correct --cell` count), `correctAt` the position of a pane that was pointed at, and `Applied.cellAt` goes through the rank of the viewport.

A user who puts another series in a hung cell leaves a `Corrections` entry: what the protocol
chose, what the user chose, the features of both and the rule change that would have produced the
user's choice; the anonymous statistics of the log show which rules fail most.

## Save as protocol

`ProtocolDeriver` goes the other way: from the display of a study (a `HangingLayout` whose cells
show series of the study) to a protocol that would produce it again on similar studies. Per cell
it keeps the smallest set of feature selectors that singles the series out among the study, the
most specific stable features first and the description tokens last, and the presentation intent
of the cell (preset, color map, LUT shape, zoom mode, inversion, sort and direction, tiling); the
grid becomes display sets and the synchronization a scrolling group. The derivation is reported
per cell so the review can show the rule and which series match it now.

The grid is recorded in `layouts` when the protocol has to name it to hang it again.
That is a uniform grid other than the one derived from the number of cells (a column of two, a
2x2 whose last cell is empty), or a grid with merged cells or with columns and rows sized by hand
in the viewer.
The dialog reads it from the layout as it is shown (`ComponentGrid.of`), so the two layouts with
a merged cell of the layout menu and the sizes dragged in the viewer are kept.
The grid is not recorded when an empty cell comes before a cell that shows a series, as the
cells of the protocol would no longer sit at their place, when a grid with merged cells or sizes
has an empty cell, or when a cell holds a component such as the histogram.

## Sessions

A `Session` is a reading state kept as it is: the workspace snapshot (windows, split tree, views
with their data and view parts, the shell), the studies it shows with the archive each came from,
the protocol that hung it with the bindings of its cells, a label and a pinned flag. It carries
study and series identifiers, never a name, a token or a URL with credentials, and lives in the
private user document `hp.sessions.json` (`SessionStore`), with a retention by number and by age.
Restoring loads nothing by itself: the studies must be loaded, then the workspace is rebuilt from
the snapshot. A series a plugin derived from loaded ones (a subtraction) is kept as its spec under
`derived`, and the plugin, a `DerivedSeriesProvider` extension, builds it again under the same
identifiers before the workspace is rebuilt. `SessionDicomExport` writes a session for a PACS or another viewer as a Basic
Structured Display object whose image boxes are the panes of the main window, each with a
Grayscale Softcopy Presentation State carrying the pane's window, rotation, flip, inversion,
magnification and graphics; what the IOD cannot carry is reported.

## Invariants

- The plan never depends on a view: everything up to `HangingPlan` is headless and the same code
  answers the verbs, the UI and the tests.
- A protocol of the built-in or site layer is never modified; a change goes to the user layer under
  the same id.
- A series the user put in a cell is never replaced by the engine.
- Patient data (sessions, corrections) stays in private user documents, outside settings packages
  and mirrors.
