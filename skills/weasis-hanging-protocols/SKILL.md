---
name: weasis-hanging-protocols
description: Write, check, try and install Weasis hanging protocols (JSON entries) - which series go in which cell, with which window, in how many reading steps, with or without a prior - and explain why a protocol hung a study the way it did. Use when the user asks to create, change, review or debug a hanging protocol or a default layout for a kind of study in Weasis.
license: EPL-2.0 OR Apache-2.0
---

# Weasis hanging protocols

A hanging protocol says how a kind of study is shown when it opens: which series go in which cell, with which window, over how many reading steps, beside which prior.
A protocol is one JSON entry, and everything about it is a command of the `hp` namespace.
This skill gives the concepts, the form of an entry and the loop that takes a protocol from a sentence to the user's library.
The commands, their options and the JSON they answer come from the running instance: `weasis-cli help hp`, `weasis-cli help hp:<verb>`.
How to call `weasis-cli`, and the rules for handles, masking and refusals, are in the `weasis` skill: follow it for every command you send.

## Concepts

One word per concept, the same in the commands, the JSON answers and this page.

- **Protocol**: the rules that hang a study; one entry `{id, schema, dicom, weasis}`.
- **Layer**: where a protocol lives: built-in (shipped), site (the administrator), user. A protocol of a higher layer replaces the one of the same id below it.
- **Definition**: what a study must be for the protocol to apply: a modality, an anatomic region.
- **Image set**: a rule that picks series of the current study or of a prior; it has a number, from 1.
- **Selector**: one test of an image set. A DICOM selector tests a raw attribute; a feature selector tests a feature.
- **Feature**: a normalized fact about a series, read once from its attributes: `orientation`, `mrWeighting`, `ctKernel.family`, `role`…
- **Usage**: what a selector does: `MATCH` keeps the series with one of the values, `NO_MATCH` drops them, `PREFER` ranks them first and drops nothing.
- **Display set**: one cell of a step; it shows the best series of one image set and has a number, from 1.
- **Step**: a presentation group: the display sets hung together. The reader goes from step to step.
- **Grid**: the layout of a step, decided by its number of cells (`grids` of `hp:vocabulary`), rows then columns, unless the protocol names one for the step (`weasis.layouts`).
- **Prior**: an earlier study of the same patient; rank 1 is the most recent.
- **Plan**: what the engine computes for a study before any viewer opens: per step and per cell the series chosen, how it matched and why.
- **Match**: how well the series of a cell fits its image set: `exact` (every filter and every preference holds), `preferred` (the filters and some preferences), `fallback` (the filters, no preference), `shared` (the best series was already shown by another cell), `empty` (no series).

## What the engine does

1. **Selection**: every enabled protocol whose definition fits the study is scored: a modality and an anatomic region weigh 2 each, a required image set that resolves weighs 2, the share of image sets that resolve counts, and a user protocol gets a bonus over a site one, a site one over a built-in. The best score hangs.
2. **Resolution**: for each image set, the filters (`MATCH`, `NO_MATCH`, the DICOM selectors) keep the candidates, then the preferences rank them.
3. **Filling**: each display set takes the best series of its image set that no other cell of the step shows yet.
   A cell left without a series is dropped and the grid shrinks (`ADAPT_LAYOUT`), or stays empty (`MAINTAIN_LAYOUT`).

Two consequences decide how to write selectors:

- A filter on a value the series does not carry excludes the series: a `MATCH` on `ctKernel.family` drops every series whose kernel is `UNKNOWN`. Filter on what is certain (`orientation`, `role`, `mrWeighting`), prefer the rest.
- A protocol with only preferences always hangs something. That is the aim for a first cell, and the reason a wrong protocol can look right: a cell whose match is `fallback` shows a series none of its preferences asked for, so read the `match` and the `reasons` of each cell in the plan.

## An entry

```json
{
  "id": "user.ct-chest-lung",
  "schema": 1,
  "dicom": { "HangingProtocolName": "…", "ImageSetsSequence": [], "DisplaySetsSequence": [] },
  "weasis": { "imageSets": {}, "displaySets": {} }
}
```

- `dicom` is a DICOM Hanging Protocol (PS3.3 A.36) written by keyword: the name and level, the definitions, the image sets with their time-based item (current study or prior), the display sets with their step, and the scrolling groups. **Do not type it: `hp:draft` writes it.**
- `weasis` is where the work is: per image set number the feature selectors, per display set number how the cell is shown.
- A user protocol has an id that starts with `user.`; the same id as a built-in protocol replaces it.

### The weasis block

Ask the instance for every word: `weasis-cli hp:vocabulary` lists the features with their type and values, and the members of each object.
What follows is the shape; the vocabulary is the reference.

```json
"weasis": {
  "imageSets": {
    "1": {
      "label": "Axial soft tissue",
      "required": true,
      "selectors": [
        {"feature": "role", "usage": "NO_MATCH", "values": ["LOCALIZER", "DOSE_REPORT", "SCREENSHOT", "DOCUMENT"]},
        {"feature": "orientation", "usage": "MATCH", "values": ["AXIAL"]},
        {"feature": "ctKernel.family", "usage": "PREFER", "values": ["SOFT"], "weight": 2},
        {"feature": "sliceThickness", "usage": "PREFER", "prefer": "MIN", "weight": 0.5}
      ]
    }
  },
  "displaySets": {
    "2": {"shared": true, "display": {"preset": "weasis.ct.lung"}},
    "3": {"onlyWith": 3}
  }
}
```

An image set:

| Member | Meaning |
|---|---|
| `selectors` | the feature selectors, in any order |
| `required` | the protocol applies only to a study that fills this image set |
| `sameAnatomy` | on an image set of a prior: only series of the anatomy of the current study |
| `label` | what the *why* panel shows |

A selector has a `feature`, a `usage` and `values` in upper case.
A `PREFER` selector has a `weight` (1 by default): the candidate with the highest sum wins.
On a number feature (`sliceThickness`, `spacing`, `imageCount`), `"prefer": "MIN"` or `"MAX"` without values ranks the smallest or the largest first.

A display set:

| Member | Meaning |
|---|---|
| `display.preset` | a window preset id |
| `display.colorMap`, `display.zoomMode`, `display.cine` | color map, scaling, play at once |
| `display.position` | the image the cell starts on: `first`, `middle`, `last`, a number from 0 to 1, `auto` (first of an axial stack, middle of the other planes) or `interest` (the first key, annotated, segmented or drawn-on image of the series, else as `auto`) |
| `loading.skip` | `true`: the series of the display set are downloaded only when a cell shows them, not ahead |
| `display.scaleGroup` | cells of a step with the same name show the same physical scale |
| `shared` | show the best series even when another cell of the step shows it: one series, two windows |
| `onlyWith` | leave the cell out when that image set resolves nothing: a comparison step without a prior |
| `repeat` | one cell per series of the image set, up to that many (`0`: no limit); the grid grows |
| `remaining` | with `repeat`: only the series no earlier step shows, continued over further steps |
| `derive` | show a computed series: `{"kind": "mpr", "plane": "CORONAL", "imageSet": 1, "fallback": true}` |
| `display.projection` | a slab: `{"mode": "MIP", "thickness": 20}` |
| `display.fusion` | blend another image set over the cell: `{"overlay": 2, "colorMap": "weasis.dicom.hot-iron"}` |
| `viewer`, `dock` | another viewer for the cell (`MPR`, `VOLUME_3D`, `WAVEFORM`…) and where it opens |
| `display.mpr` | on an `MPR` cell, the slab of its three planes and the plane of the large pane: `{"mode": "MIP", "thickness": 20, "planes": ["CORONAL", "AXIAL", "SAGITTAL"]}` (the first plane leads, the three are always shown) |
| `cells` | on a 2D cell, what takes the grid cells after it: `[{"type": "HISTOGRAM"}, {"type": "INFO"}]`; the grid grows to hold them. Types: `INFO` the attributes of the image, `HISTOGRAM` its histogram, `PROFILE` the values along the selected line (else the last line drawn on the image), `WAVEFORM` the ECG of the study, `SR_TEXT` the structured report of the study; the last two say so when the study has none |
| `display.preset3d` | on a `VOLUME_3D` cell, the preset of the volume rendering |

Run `hp:apply` with `-y` when a cell opens an MPR or 3D viewer: a volume that needs a rectification otherwise asks the user in a dialog and the command waits for the answer.

`"loading": {"strategy": "PROTOCOL"}` in the `weasis` block says which series of the studies the protocol hangs are downloaded before they are shown, when the load follows the protocols (`weasis.download.strategy`, `--download`): `ALL` or `PROTOCOL_THEN_REST` (the series shown first, the others behind), `PROTOCOL` (the others wait until they are opened), `NONE` (a series is downloaded when a cell shows it).
`order` and `sampling` are kept but not acted on.

A step gets a grid other than the one of its number of cells with `layouts` in the `weasis` block, by presentation group: `"layouts": {"1": "2x2_m1.1-2x1_c3-2"}`.
The id is `<rows>x<cols>` (`1x4` for four cells in a row), then `_m<row>.<col>-<rows>x<cols>` for each merged cell (its top left cell, from 1, and the rows and columns it covers), `_c<w>-<w>…` for the relative widths of the columns and `_r<w>-<w>…` for the relative heights of the rows.
The display sets of the step take the cells in order, along the rows, a merged cell counting once: in the example the first display set is the tall cell on the left, three fifths wide, the second is on its right and the third below the second.
`hp:draft` and the editor also write the place of each cell in `dicom`, as `DisplayEnvironmentSpatialPosition` of the image box of its display set (`[x1, y1, x2, y2]`, the upper left corner first, the origin at the lower left).
When you set or change `layouts` by hand, remove those positions or make them agree: `layouts` is the grid hung, and `hp:validate --file` warns when the positions describe another one.
A step without `layouts` takes the grid its positions describe, which is how a protocol imported from another application keeps its arrangement.
A cell that names a `screen` role makes the editor and the DICOM export write the screens as `NominalScreenDefinitionSequence`, equal strips side by side with the image boxes placed in the strip of their screen, so another application sees which cells share a screen; when you add or remove a `screen` by hand, drop that sequence and the positions, the export writes them again.
When such a protocol also defines its screens (`NominalScreenDefinitionSequence`) and the workstation has a second screen, the cells whose image box sits on the second screen open there, in the grid of their own positions; `workspace:screens` says which roles a monitor fills.
The grid needs a cell for every display set of the step, and one with merged cells or sizes is hung only when every cell of the step has a series; set `PartialDataDisplayHandling` to `MAINTAIN_LAYOUT` to keep it when a series is missing, and do not use `repeat` in such a step.

Ids of presets, color maps and UI profiles are read from the instance, never invented: `view2d:preset` lists the window presets of the image a pane shows, `color:maps` the color maps, `color:maps --volume` the presets of a volume rendering, and `ui:profiles` the profiles.

## From a sentence to the library

Work in a file; nothing is stored until the last step.

1. **Look at what exists.** `hp:list` gives the protocols of every layer. When the request is a change to how a kind of study hangs today, start from the protocol that hangs it: `hp:export --id <id> --out <file>` and edit the copy under a `user.` id, or under the same id to replace it.
2. **Read the features of real studies.** `hp:features` (loaded studies) or `hp:features --corpus <folder>` answers, per series, the values a selector tests. Write selectors on values you saw, not on values you expect.
3. **Write the draft.** One `--cells` per step, the labels of its cells in reading order:

   ```text
   hp:draft --name "CT chest, lung beside soft tissue" --modality CT \
     --cells "Soft tissue,Lung" --cells "Soft tissue,prior:Soft tissue" --out /tmp/weasis/draft.json
   ```

   The same label names the same image set wherever it appears.
   `prior:<label>` is an image set of the most recent prior of the same anatomy; the other cells of its step get `onlyWith`, so the step disappears for a patient without a prior.
   The same label twice in a step gets `shared`.
4. **Write the selectors and the display** in the `weasis` block of the file, with the words of `hp:vocabulary`. The draft gives each image set the modality and an exclusion of what is not read (localizers, dose reports, screenshots, documents): every cell hangs the first series until you say more.
5. **Check the file.** `hp:validate --file <file>` must answer `"errors": 0`. An error names a member, a feature, a usage or a value the reader would have dropped without a word. A warning names something kept that has no effect: a member this version does not act on, or a preset, color map or UI profile id this instance does not know. Clear the warnings too, unless the protocol is meant for another instance that has those ids.
6. **Try it on a study.** `hp:match --protocols <file> --protocol <id>` answers the plan without touching the display: read, per cell, `series`, `match` and `reasons`, and the `unresolved` image sets. Then `hp:apply --protocols <file> --protocol <id>` hangs a step (`--step <n>` for the others) and `view2d:capture --scope layout` shows it.
7. **Try it on many.** `hp:validate --corpus <folder> --protocols <file>` reports, per protocol, how many studies it applies to and how its cells matched. A protocol that applies to studies it was not written for needs a narrower definition or a `required` image set.
8. **Install it.** `hp:import --file <file> --dry-run` answers the check and the loaded studies the protocol would apply to; `hp:import --file <file>` stores it in the user layer and refuses a file with errors. `hp:match` then ranks it among the others: check that it wins on the studies it is for, and loses on the others. `hp:delete --id <id>` removes it.

## Recipes

| Need | How |
|---|---|
| one series in two windows | two labels for two image sets with the same filters, the second display set `shared` with a `preset` |
| current beside prior | `prior:<label>` in the draft |
| only when the study has both a CT and a PET | `required` on one image set of each |
| only for a region | a `required` image set with `{"feature": "anatomy.group", "usage": "MATCH", "values": ["CHEST"]}`, or the `AnatomicRegionSequence` of a built-in definition (`hp:show --id weasis.ct.chest`) |
| every series, one per cell | one display set with `repeat` |
| the named series first, then the rest | named cells in the first step, a last step with `repeat` and `remaining` |
| a plane the study may not have | `derive` with `kind` `mpr` and `fallback`: the acquired series when there is one, a reformat otherwise |
| the three planes of a volume, with a slab | a display set with `"viewer": "MPR"`, a `dock`, and `display.mpr` |
| the histogram or the attributes of the image beside it | `"cells": [{"type": "HISTOGRAM"}]` on the display set of the image |
| the report or the ECG of the study beside the images | `"cells": [{"type": "SR_TEXT"}]` or `[{"type": "WAVEFORM"}]` on the display set of an image (a cell of its own, with all the tools of its viewer, is `"viewer": "SR"` or `"WAVEFORM"` instead) |
| a volume rendering beside the images | a display set with `"viewer": "VOLUME_3D"`, a `dock`, and `display.preset3d` |
| an image tiled in a cell | in `dicom`, the image box of the display set: `"ImageBoxLayoutType": "TILED"` with `ImageBoxTileHorizontalDimension` and `ImageBoxTileVerticalDimension` |
| mirrored or rotated views | in `dicom`, `DisplaySetPatientOrientation` of the display set, as `hp:show --id weasis.mg` writes it |

## Explaining a hanging

| Question | Command |
|---|---|
| which protocol would hang this study, and why | `hp:match` (`candidates` with their `score` and `reasons`) |
| why this series is in this cell | `hp:explain --cell <n>` on the viewer, or the cell of the plan |
| what a selector saw | `hp:features --study <study-uid>` |
| what the viewer is hung with now | `hp:sets` |
| what the reader corrected by hand | `hp:corrections`, `--stats` for the rules that fail most |
| a feature read wrong on a series | `hp:feature --series <series-uid> --set mrWeighting=T2 --by agent`, then match again |

## Rules for writing a protocol

1. Start from `hp:draft` or from an exported protocol; never type the `dicom` block from memory.
2. Use only features, usages, values and members of `hp:vocabulary`; read preset, color map and profile ids from the instance.
3. Filter on what the series certainly carries, prefer the rest; keep the exclusion of localizers and reports on every image set.
4. Give every image set a `label` a reader understands, and every protocol an id that starts with `user.` unless the user asks to replace a built-in one.
5. Check with `hp:validate --file` until it answers no error, then read the plan of `hp:match --protocols` on at least one study the protocol is for and one it is not for.
6. Store with `hp:import` only when the user asked for the protocol to be installed; otherwise hand over the file.
7. Say what you verified: the studies matched, the match of each cell (`fallback` and `empty` cells named), and what stayed unresolved.

The user can look at any protocol, and change it, in the visual editor: `hp:edit --id <protocol-id>` opens it on the protocol (`hp:edit` alone on a new one), with the steps as tabs, the cells in their grid and what each cell shows of a loaded study.
The header sets what the protocol is defined for: modalities, body region (*Anatomy*) and side (*Laterality*).
*Apply automatically*, unchecked, writes `"automatic": false` in the `weasis` block: the protocol is still ranked and offered in the protocol bar, but it does not hang a study by itself when it opens (`hp:list` and `hp:match` report `automatic`).
The same flag is the *Automatic* column of the protocol list of the preferences and a check box of *Save as protocol*.
When the cells of a step go to several screens, the editor frames the cells of each screen under the name of its role.
The list *Screen* of the selected cell sets its role, so the user can move a cell to another screen there.
The cells that scroll together carry the letter and the color of their link group, and the list *Scrolls with* of a cell changes its group.
When hung, the cells of a scrolling group scroll together and apart from the other 2D cells of the step: two groups scroll separately, and a cell in no group scrolls on its own as soon as another cell of its step is linked.
There the user splits and merges cells and drags the line between two columns or two rows, which writes `layouts`.
*Save as protocol* writes `layouts` too, from the grid the viewer shows, when every cell before the last one shown has a series.
The verb returns at once and the user saves or closes the editor, so do not wait for it and do not use it to write a protocol yourself.

Complete examples are beside this file: `examples/ct-chest-lung.json` (one series in two windows, a preference on the kernel, a comparison step with a prior of the same anatomy) and `examples/mr-brain.json` (four weightings in a grid, then the other series over further steps).
The built-in library is the larger reference: `hp:list`, then `hp:show --id <id>`.
