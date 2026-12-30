---
name: weasis
description: Drive the running Weasis DICOM viewer with the weasis-cli command - list and open studies, navigate slices, set window/level, capture what is displayed as an image, draw measurements and read pixel statistics or DICOM attributes. Use when the user asks to look at, analyze, measure, annotate or arrange medical images that are open in Weasis.
license: EPL-2.0 OR Apache-2.0
---

# Weasis

Weasis is a desktop DICOM viewer. `weasis-cli` sends one command to the running instance and prints
the result as JSON. You look at images by capturing them to a file and reading that file; you get
numbers (lengths, angles, areas, pixel statistics, attributes) from Weasis itself, never by
estimating them from a picture.

## Setup

Weasis must already be running on this machine. **Call `weasis-cli` plainly**: the installers and
the development wrapper put it on the `PATH`, so there is nothing to look for. Only when the shell
answers that the command is unknown, try the command of the platform:

| Platform | Command |
|---|---|
| Linux | `/opt/weasis/bin/weasis-cli` |
| Linux, snap | `weasis.weasis-cli` |
| Linux, Flatpak | `flatpak run --command=weasis-cli io.github.nroduit.Weasis` |
| macOS | `/Applications/Weasis.app/Contents/MacOS/weasis-cli` |
| Windows | `C:\Program Files\Weasis\weasis-cli.exe` |
| Development | `java -cp weasis-launcher.jar org.weasis.launcher.CommandClient` |

A Weasis installed as a snap or a Flatpak is only reached by the client of the same package. With
the snap, write files under the home folder (its `/tmp` is not the one of the machine) and start
Weasis yourself: `--launch` is not available there.

This instance runs Weasis development with command API 2.71 and protocol
2, and answers these namespaces: color, config, dicom, events, explorer, fhir, guide, hp, image, ko, measure, mpr, plugins, print, redact, script, setup, state, subtraction, ui, ups, video, view2d, view3d, wave, weasis, workspace, wsi.

Check the connection first:

```
weasis-cli weasis:info
```

Exit status: `0` ok, `1` the command failed (the message is on stderr), `2` wrong usage, `3` no running
instance (`--launch` starts one), `4` timeout (`--timeout <s>`, default 30), `5` cannot connect,
`6` the namespace is not allowed remotely. When several instances run, pick one with
`--instance <id>`. Some commands would ask the user a yes/no question in Weasis (for example
whether to build an MPR volume with geometric rectification from few slices): pass `-y`
(`--assume-yes`) before the command to take the recommended answer without a dialog; the result
then reports what was decided (`warnings`, `rectified`).

A dialog is a question to a person, and you cannot see the screen. `-y` also takes the default
answer of any question, and acknowledges any message, that opens while the command runs; a notice
on stderr says so. A command that opens a window of its own (the preferences, a print dialog)
returns at once with `waiting: true` and the dialog id: close the window with `ui:dialog --close`
when you are done with it. A command that times out names the dialog it waits behind. `ui:dialogs` lists
the open dialogs (id, kind, options with the default one; their texts are left out when identity
is masked) and `ui:dialog --id <n> --accept | --answer <option-id> | --close` answers or closes
one. On an unattended instance (`unattended` in `info`) a question that no `-y` covers is declined
at once and the command fails with the code `declined`: run it again with `-y` if the default
answer is what you want. What the command did before it asked is kept.

## How commands work

```
weasis-cli <namespace>:<verb> [options]      # e.g. weasis-cli view2d:scroll --image 42
weasis-cli help                              # the namespaces, one line each
weasis-cli help view2d                       # the verbs of one namespace, one line each
weasis-cli help view2d:capture               # one verb: synopsis, parameters and options
weasis-cli help --markdown                   # the full reference, always current
weasis-cli help --json                       # the same as a JSON descriptor (commands.json)
weasis-cli --version                         # client version, command API and protocol versions
```

Each help level ends with the commands that go one level down or back, so drill down instead of
reading the whole reference: `help` to pick a namespace, `help <namespace>` to pick a verb,
`help <namespace>:<verb>` before running it. (In a terminal the same levels are browsed
interactively; from an agent they print.)

The command API is versioned (`major.minor`, 2.71 here): new verbs and options only add, and a
verb or option is never removed within a major. Verbs marked *since 5.0* need Weasis 5;
`weasis:info` reports `commandApiVersion` when you have to check. The spellings of Weasis 4 were
dropped by this major, except the six lines a hospital portal writes (`dicom:get`, `dicom:rs`,
`dicom:close`, `image:get`, `image:close`, `weasis:info`), which still work and answer with a
line naming the current spelling. Use the current one everywhere.

- Output is JSON by default, on stdout. **An error is one JSON object on stderr**: `code`, the
  `message` to relay, and what helps you fix it — `usage` (the synopsis of the verb), `option`,
  `producedBy` (the verb that hands out the handle you got wrong), `policy` (the key that refused),
  `suggestions`, and `notices` such as a deprecated spelling. Read the `code` rather than the
  sentence: `usage`, `invalid-value`, `unknown-handle`, `unknown-command`, `not-applicable`
  (the verb is right, the state is not), `refused-by-policy`, `failed`, `timeout`. One retry
  should be enough; if it is not, tell the user what the body says.
- Ids are handles: view ids come from `workspace:list`, series UIDs from `dicom:list`, graphic ids
  from `view2d:measure` and `view2d:graphics`. Never invent one.
- Every index counts from 1: panes, images, frames.
- Every result bound to a view opens with `target`: the `view` and `pane` it resolved, the
  `viewerType`, the `series` shown there, the `image` index and the `imageCount`. Read it back
  instead of assuming which pane a default-target command acted on.
- Measured values are objects `{key, name, value, unit}`: `key` is the stable name of the
  measurement (`length`, `area`, `stats.mean`), `name` is English whatever the language of the
  interface, and `unit` is a UCUM code (`mm`, `mm2`, `deg`, `[hnsf'U]` for Hounsfield,
  `{pixel}`). DICOM attributes use their PS3.6 keyword (`patientID`, `studyInstanceUID`,
  `seriesNumber`), dates and times are ISO 8601.
- Verbs of `view2d:` act on the selected view and its selected pane unless you give `--view <id>`
  (and `--pane <n>`), and they **return the display state of that pane**: zoom, window/level,
  rotation, flip, pan, image, grid and synchronization. Called with no argument at all, they
  return that state without changing anything, which is how you read the display.
- A grid size is always **rows then columns**, `<rows>x<cols>`: `2x3` is two rows of three, for
  the grid ids of `view2d:grid`, the tiles of `--tiled` and the cells of `print:page --grid`. A
  size in pixels is the other way round, width then height. When unsure, read the `rows` and
  `cols` fields of the JSON answer instead of the text form.
- Values go on options, so nothing needs quoting tricks and no `--` is ever required:
  `view2d:pan --dx 10 --dy -5`, `view2d:window-level --window-by 200 --level-by -100`,
  `view2d:scroll --by -3`, `view2d:reset --part window-level --part zoom`.

## Workflow

1. **Discover** what is open with one call: `weasis-cli weasis:state` returns the image views
   with what each pane shows (series, image, zoom, window/level), the selected view and pane, and
   the loaded patients, studies and series with their UIDs and image counts. `workspace:list`
   (windows, tab groups, tools) and `dicom:list` (filters, a window of the list) give more of
   one part. On any verb, `--fields a,b.c` keeps only the fields you name of the answer:
   `weasis:state --fields selected,views.panes.image`.
2. **Open** a series when needed: `weasis-cli dicom:open --series <uid>` returns the view id, and
   `--view <id> --pane <n>` puts it in a chosen pane of a view you already have.
   `dicom:info` lists the `viewerTypes` able to display the series; `weasis-cli -y dicom:open
   --series <uid> --viewer-type mpr --wait` opens it in a new view of that type (`2d`, `mpr`,
   `3d`, …) and returns once the volume is built, so you can capture right away.
   `dicom:load --path <path>` loads files from disk and says what it queued; add
   `--wait first-series` to answer once one series is ready, or `--wait all` for everything.
   The answer of a waited load lists in `problems` the DICOM files, the ZIP archives
   and the images of a download that could not be read; `loaded` is then false.
3. **Look**: `weasis-cli view2d:capture --out /tmp/weasis/view.png`, then read the PNG. The result
   gives the `capture` id you point into the picture with (see Coordinates). Add
   `--coordinate-grid` to have labeled lines drawn on the picture and read positions from them.
   Use `--crop x,y,width,height` to zoom into a region of the canvas; `--scope layout` captures the
   whole layout of the view and `--scope window` the application window as displayed.
   To find the image of interest in a series, do not scroll and capture image by image:
   `view2d:capture --montage 4x4 --out /tmp/weasis/series.png` shows sixteen images spread over
   the series in one picture, each labeled with its image index; narrow down with
   `--from <n> --to <n>` or `--step <n>`, then `view2d:scroll --image <n>`.
4. **Navigate**: `view2d:scroll --image <n>` (or `--by 1`), `view2d:window-level --window 400
   --level 40` (or `--window-by` / `--level-by` in slider steps), `view2d:preset` (lists the
   presets with their ids) then `--preset <id>`,
   `view2d:zoom --set 2` or `--fit best-fit`, `view2d:rotate --degrees 90`, `view2d:flip on`,
   `view2d:grid --panes 2`. Each of them returns the new state, so a capture is only needed to
   *see* the image, not to check what you changed.
5. **Measure** with the viewer, not with your eyes:
   - `view2d:measure --type line --points x1,y1,x2,y2` draws and returns the length;
     types: line, polyline, rectangle, ellipse (two opposite corners), circle (three points), polygon,
     angle (three points).
   - `view2d:stats --rect x,y,width,height` (or `--ellipse`, `--polygon`, `--graphic <id>`) returns
     `statistics` (`stats.min`, `stats.max`, `stats.mean`, `stats.median`, `stats.stdev`, …) in the
     unit of the image values (`[hnsf'U]` for CT) and the `geometry` of the region.
   - `view2d:profile --points x1,y1,x2,y2` returns the `values` along a line (or a polyline with
     more points), one per image pixel crossed unless `--samples <n>` is given, with their
     `minimum`, `maximum` and `mean` and the `length` of the path: read an edge or a peak from
     one profile, never from many small `stats` regions. `view2d:probe --at x,y` returns the
     `value` of one pixel, and `view2d:stats … --bins 16` adds the `histogram` of the region.
     All of them take `--space capture:<id>` for coordinates read on a capture.
   - `view2d:graphics` lists every graphic with its measurements, including the user's own.
   - `measure:tools` lists every tool of the registry with the measurements it computes;
     `view2d:measure --tool-key <key> --points …` draws one `--type` does not name (bidirectional,
     CTR, arrow…). `measure:export --format csv|xml|sr|pr --out <file>` writes the graphics of the
     pane (`--format ?` lists what this instance writes); `measure:calibrate --graphic <id>
     --length <n> --unit mm` calibrates an uncalibrated image from a line of known length.
   - `view2d:annotate --at x,y --text "..."` points at a place with an arrow, and
     `view2d:annotate --label-at x,y --text "..."` writes a caption with nothing else drawn;
     `view2d:clear-ai` removes everything you drew.
6. **Read metadata**: `dicom:info --series <uid>` (modality, geometry, spacing, counts) and
   `dicom:tag --series <uid> --tag SliceLocation` (any standard attribute, by keyword or
   `(gggg,eeee)`; `--image <n>` selects the image, counting from 1).
   To know what differs, do not read tags one by one: `dicom:compare --series <a> --with <b>`
   lists how two series were acquired differently (add `--image <n>` for two images),
   `dicom:variation --series <uid>` tells what changes inside a series and its odd images, and
   `dicom:compare-studies` and `dicom:check-patient` do the same for studies and for a patient.
   The expected differences (identifiers, dates, private attributes) are counted under `folded`.
7. **Arrange** for comparison: `workspace:split --view <a> --anchor <b> --side right`,
   `workspace:stack`, `workspace:maximize`, `workspace:save --out layout.json` and
   `workspace:load --file layout.json`. `workspace:list` shows, for each view, its grid, its
   synchronization and what every pane holds.
8. **Print** a layout, a pane or a series: `print:page` (the selected viewer, or `--view <id>`,
   `--pane 2` for one pane; `--series --grid 3x4 --step 2 --frames 1-40` for the frames of the
   pane's series, a page per grid; `--to <destination>`, `--paper A4 --orientation landscape
   --text normal --background white --header on`) returns a job handle, the number of pages, the
   page in millimeters and the figures of a cell (size, image pixels per inch of paper, magnified
   or reduced). `print:render --job <h> --page 2 --out /tmp/weasis/page.png --dpi 150` writes a
   page as the printer would receive it, to look at it before anything is printed.
   `print:destinations` lists the system printers, the DICOM printers and the PDF file;
   `print:send --job <h> --to <destination>` prints (`--to file:pdf --out /tmp/weasis/pages.pdf`
   writes a PDF), when the policy of the instance allows sending.
9. **Subtract** a pre-contrast series from its post-contrast acquisition. `subtraction:preview`
   on the pane of the post-contrast series shows the difference live, slice by slice, without
   building anything (`--mask <uid>` chooses the mask, else the series without contrast agent is
   proposed; `--factor 0.8` keeps part of the anatomy; `--off` puts the plain series back).
   `subtraction:create` builds what the pane previews, or `--series <uid> --mask <uid>` given
   explicitly, as a new series of the study (same grid only, real values, black where nothing
   enhances) and opens it in the pane; `--signed` opens with negative differences visible,
   `--no-open` only builds. A dynamic series stored as one series has phases:
   `subtraction:phases --series <uid>` lists them, `--phase 2 --mask-phase 1` subtracts one from
   another, `--all-phases` builds every phase minus the mask phase, and `--mip` opens the result
   as a maximum intensity projection, the breast overview. `subtraction:list` and
   `subtraction:info --series <uid>` describe what was built, `subtraction:delete` removes it.
   The result is a series: scroll, window, measure and capture it like any other.
9. **Read a whole slide** (modality SM) in its own viewer: `dicom:open --series <uid>` opens it
   there. `wsi:info` describes the slide (size in base pixels, pixel spacing, objective
   magnification, pyramid levels) and what the pane shows (zoom, center, level, tiles loaded).
   A slide of a DICOMweb server is not downloaded: its tiles are read as they are shown
   (`streamed` is true, `rendered` when the server sends lossy copies of them), and
   `dicom:export` leaves it out (`skipped`).
   `wsi:goto --at x,y` centers the view on a base pixel, `--objective 20` shows it at 20× and
   `--zoom 0.5` at a scale, `--focal-plane 2` and `--optical-path DAPI` pick the plane of a
   Z-stack and the channel of a multi-path slide (`wsi:info` lists them), `--complete` answers
   once every tile of the view is loaded, so the next `view2d:capture` is sharp. Measurements on
   a slide are in µm; the `view2d:` verbs work as on an image, with base pixels as image
   coordinates. `wsi:annotations` lists the bulk annotation groups of the slide (nuclei, cells,
   regions of a DICOM Microscopy Bulk Simple Annotations object loaded with the study), drawn
   over the tiles up to a cap; `--group 1 --hide` or `--show` chooses what is drawn.
   `wsi:export --out <file>` writes the measurements and drawings of the pane as a DICOM
   Structured Report (TID 1500, regions on the base level in µm); a report of a slide loaded with
   the study, by `dicom:load`, is drawn over the slide.
10. **Before proposing volume rendering**, `view3d:info` says whether this machine can do it at
   all, on which graphics adapter and with which limits. A machine can run Weasis perfectly well
   and still have no usable 3D. `view3d:capture --out <file>` renders a 3D view as displayed, with
   the same `--scope` and `--max-pixels` as the 2D capture.
11. **Animations are verbs too.** `view2d:export-cine --out <file> [--first n --last m --step k
   --rate fps --scope --scale]` writes the images of a pane as the pane shows them, frame by frame;
   `view3d:export-rotation --out <file> [--frames n --axis x|y|z --sweep deg --ping-pong --rate]`
   writes a turn of the volume; `weasis:record start --out <file> [--scope layout|window --rate
   --max-seconds]` samples the display until `weasis:record stop`, which answers the frames written.
   The extension of `--out` picks the format (`.apng` or `.png`, `.gif`, `.dcm` for a DICOM
   Secondary Capture file of the cine or the rotation); every frame is masked as a capture from
   the same caller would be, and a pane whose pixels need a review is refused the same way.
12. **Anatomy is one notation.** `dicom:info` answers an `anatomy` object (the coded region, its
   `groups` such as `CHEST` or `HEAD`, the Body Part Examined it stands for, the laterality) and
   `dicom:list --anatomy <notation>` keeps the series of a region group (`CHEST`), a coded value
   (`SCT:816094009`) or a Body Part Examined term (`THORAX`); the hanging-protocol features and the
   window presets use the same words.
13. **A study hangs by a protocol.** `hp:match` answers which hanging protocol applies to a loaded
   study and its plan (per reading step and per cell, the series chosen and why) without touching
   the display; `hp:apply [--step <n>]` hangs a step and returns the view ids of its cells, and
   `hp:group --next` shows the next step in the viewer. To write or change a protocol, use the
   `weasis-hanging-protocols` skill when it is installed; without it, the loop is `hp:vocabulary`,
   `hp:draft`, `hp:validate --file`, `hp:match --protocols`, then `hp:import`.

## Several commands in one call

`script:run --file <file>` runs a list of commands in one connection, which saves a turn per step
and keeps the handles of one step available to the next:

```
$open = dicom:open --series ${series} --wait
$line = view2d:measure --view ${open.target.view} --type line --points 316,272,332,288
@expect ${line.measurements[key=length].unit} == mm
```

One command per line, `#` comments, `$name = <command>` keeps the body of a step, `${name.path}`
reads inside it (`[2]` indexes an array, `[key=length]` picks the entry whose `key` is `length`),
`--set name=value` passes a parameter, and `@expect <value> <op> <value>` checks a value
(`==`, `!=`, `<`, `<=`, `>`, `>=`, `~ <n> +-<tolerance>`, `matches <regex>`). `$bad = @fails
<command>` expects a refusal: the step passes when the command fails and `${bad.code}`,
`${bad.message}` read its error. The answer is one JSON object per step, then a summary; a failing
step stops the run unless `--keep-going`, and `--step-timeout <s>` fails a command that takes longer
instead of waiting for it. `script:file --path <file or folder>` answers `exists`, `size` and
`sha256` (for a folder, the number of `files` under it), to check what a step wrote.
`script:check --file <file>` parses a plan without running
it (unknown verbs and options, unterminated quotes, a reference used before its step) and lists the
parameters it expects, which is the cheapest way to validate one before proposing it.
To write a guided script, a lesson or a quiz, use the `weasis-scripts` skill when it is installed.

## Watching for changes

Do not poll `workspace:list` or `dicom:list` to find out what the user changed. The instance
publishes every change of state as an event, named like the commands (`dicom:study.opened`,
`workspace:view.selected`, `view2d:windowLevel.changed`, `graphic:added`), and three ways read them:

```
weasis-cli events --filter 'dicom:*,workspace:view.selected' --count 1 --timeout 60   # wait for the next one
weasis-cli events --since 1200 --filter 'view2d:*'          # replay what happened after seq 1200, then follow
weasis-cli events:recent --last 20                          # poll, when you cannot hold a stream
weasis-cli events:list                                      # the catalog: names, payload fields, since
```

The stream is one JSON object per line: `seq`, `name`, `time`, `origin` (`app`, or `remote` when a
command caused it) and the payload with the same keys and handles as the command results. Keep the
last `seq` you saw and pass it as `--since` to miss nothing. In a script, `@wait <event-glob>
[--timeout s] [--where key=value]` blocks a step until the event, and `${event.<key>}` reads its
payload in the next steps. Patient fields in the events are masked exactly as in the results.

## Coordinates

- Image coordinates are pixels of the DICOM image: origin at the top-left pixel, x to the right, y
  down. This is the default for `--points`, `--rect`, `--at` and the values in `graphics`.
- To act on something you located in a capture, pass the pixel you read on the picture and name
  the capture: `--space capture:<id>`, with the `capture` id of the result. Weasis undoes the
  crop, the downscale, the zoom, the pan, the rotation and the flip for you, and the id stays
  valid after the pane is zoomed or scrolled: `view2d:measure --type line --points 120,80,310,95
  --space capture:c7`. If you see the picture resized or think on a 0 to 1000 grid, pass
  `--space capture:<id>:norm` with x and y from 0 to 1000 across its width and height.
- `--canvas` (or `--space canvas`) takes pixels of the pane as displayed now; `imageCorners` gives
  the four image corners `(0,0)`, `(W,0)`, `(W,H)`, `(0,H)` in capture pixels. Neither is needed
  when you name the capture.

## Rules

- Lengths, angles, areas and densities come from `measure`, `stats` and `graphics`. Report the unit
  the result gives, written the way a person reads it: `mm`, `mm²`, `°`, `HU`.
- Patient identifiers, names and dates are masked by Weasis according to its identity policy. Do
  not try to recover or guess them, and do not ask for a way to disable the masking: there is none.
  `weasis:masking --session on` (or `--profile <id>`) also hides them on the user's screen, for a
  demonstration; you can raise that masking, never lower it or switch it off.
- A capture is refused when the image may carry burned-in identification and no redaction is set,
  and so is a reading of its pixel values (`view2d:stats`, `probe`, `profile`).
  Tell the user, and hide the burned-in text before capturing only when they ask: `redact:match`
  proposes the device entries that fit the view, `redact:apply --entry <id>` hides one of them, and
  `redact:add --rect x,y,width,height` hides an area you located. `redact:list` echoes what is hidden and
  `redact:clear` removes it. Never work around the refusal by other means.
- Captures and snapshots are files on this machine, written under the places the instance allows:
  its temporary directory and the user's home. A file that was already there is not replaced
  unless you pass `--force`, so write under a name of your own. Do not send a file anywhere
  unless the user asks.
- The network is closed by default: an option that fetches a URL (`dicom:load --url`,
  `--manifest`, `--zip`, `dicom:load-dicomweb`, `image:load --url`) is refused with exit status 6
  and a line naming the policy. Report that to the user instead of looking for another way; only
  the instance can open it.
- A refusal by the policy is final. `-y` answers the questions a viewer asks about its own work,
  such as rectifying a volume; it never lifts a refusal. `help <namespace>:<verb>` shows what a
  verb needs (`Needs: file write, network read`) before you try.
- `weasis:quit` stops the application for everyone using it. Ask the user first, and pass `-y` to
  confirm; without it the command is refused. Some instances forbid it outright.
- Never ask Weasis to open its query/retrieve page or its DICOMweb search: they show real
  identity and are closed to you. If you need a study you cannot name, ask the user for its
  identifier or its path.
- Remove what you drew with `view2d:clear-ai` when the user does not want to keep it.
- Loading and unloading studies (`dicom:load`, `dicom:unload`, `image:load`) changes what the user
  sees: do it only when asked.

## Vocabulary

One word per concept, in option names, JSON keys and what you say to the user. `help glossary`
prints the definitions, `help types` the value types with the verbs that hand them out, and
`help types view-id` one of them.

- **accession**: the accession number of a study
- **active**: a FHIRcast session is running
- **agreement**: how the studies of a patient agree on an attribute
- **amplitude**: the voltage scale of ECG paper, in millimeters per millivolt
- **anatomic region**: the coded region of the anatomy a series shows, with Body Part Examined as alias
- **anatomy**: the anatomic region of a series as one notation: a region group (CHEST), a coded value (SCT:816094009) or a Body Part Examined term (THORAX); answered as the coded region with its groups
- **anchor**: the view a new split or stack is placed against
- **annotation**: a text graphic; the annotations of a capture or a print are all that is drawn over the image: text, scale, orientation and graphics
- **archive**: the DICOMweb node of the configuration holding the images
- **authenticated**: an authentication method of the user is set
- **authorization**: the OAuth 2 authorization of the user
- **axis**: what a cine loop plays through: the slices of a series, or its phases over time
- **backend**: the video framework of the system that decodes for Weasis
- **baseline**: the level a signal is read from: the slow wander of an ECG a display filter removes, or the mean of the leading phases of a curve over time
- **birth**: the birth date of a patient
- **birthdate**: a birth date: a year, a month or a day
- **canceled**: a cancellation request was accepted
- **candidate**: a protocol that matches a study, with its match quality; elsewhere, what may be chosen and is not yet: a plugin, a series to compare
- **canvas**: the pixel space of a pane after zoom, pan, rotation and flip
- **caption**: a text shown to the person at the screen by a script or an agent, in the guide bar or next to what it points at
- **capture**: the pixels of a pane, a layout or a window written to an image file
- **cast**: the FHIRcast session with the hub of a server
- **catalog**: the tasks a server offers
- **cd**: the layout of a disc: a DICOMDIR and a DICOM folder
- **cell**: one image place of a printed page, of a protocol layout or of a hang
- **channel**: the notification channel of a UPS-RS server
- **checkpoint**: a saved display state a transaction can roll back to
- **checkpoint id**: the handle of a checkpoint, from state:checkpoints
- **client**: this application, as the authorization server knows it
- **clip**: a part of a video between two times
- **close**: remove a view, a study or a patient from the workspace
- **code**: the value of a task code
- **coding**: how the pictures of a video are compressed: MPEG-2, H.264, HEVC
- **color map**: a named mapping of the pixel values to colors applied to a pane
- **companion**: a tool or action that serves an explorer and is shown with its family
- **compared**: the side of a comparison set against the reference
- **configured**: set in the configuration of the user
- **connect**: the opening of an association with a DICOM node
- **constant**: an attribute with one value in all the images of a series
- **current**: the study being read, as opposed to a prior
- **decoder**: a component of the backend that decodes one coding
- **destination**: where a print job goes: a system printer, a DICOM printer or a file
- **deviation**: the standard deviation of the values of a region
- **device entry**: a saved set of redaction regions matched by the attributes of a device (not template)
- **dialog**: a window that asks or tells something and waits for an answer (a question, a message, an input) or a window of its own such as the preferences; its handle is the dialog id, from ui:dialogs
- **dicomdir**: the DICOMDIR file that indexes a folder of DICOM files
- **document**: a JSON file of settings or of a list (nodes, presets, protocols), with its id, schema and layers
- **download**: transfer the pixel data of a loaded series from its source; a loaded series may be not downloaded under a selective hanging protocol (not fetch)
- **downloading**: how many downloads were already running when the request came
- **endpoint**: an address of the authorization server
- **enhancement**: the peak of a curve over time relative to its baseline, in percent
- **entry**: one item of a document or a library, with its id
- **error**: the last failure of the session
- **event**: a change of state the instance publishes on its bus, named like the commands
- **family**: an explorer of the explorer side with the tools and actions that serve it; the stripe shows the explorers, then the companions of the family shown
- **folded**: the expected differences, counted instead of listed
- **follow**: opening here the study another application opened
- **format**: the file format of an export or a capture: png, jpg, xml, csv, or what a plugin adds
- **frame**: one frame of a multiframe DICOM instance, or one picture of an exported animation
- **gender**: the administrative gender of a patient
- **graphic**: any drawn object on a pane (measurement, annotation, region) with a graphic id (not shape)
- **grid**: the arrangement of panes inside a view; a grid size is written <rows>x<cols> everywhere (2x3 is two rows of three): grid ids, tiles of a viewport, cells of a printed page
- **handle**: an id a verb returns and another verb accepts; never invented by the caller
- **highpass**: a display filter that removes the frequencies below its cut-off
- **hub**: the FHIRcast hub of a server
- **identifier**: a patient identifier: system|value, or a value
- **identifiers**: the values of the identifiers of a patient
- **image**: one displayable item of a series: an instance, or one frame of a multiframe instance
- **imaging**: the FHIR ImagingStudy resource of a study
- **job**: a print job: the pages prepared for a destination
- **later**: a waveform acquired after the displayed one
- **layer**: the named group a graphic belongs to, the AI layer holding what a remote caller drew; for a document, one of its sources: built-in, site, machine or user
- **layout**: the arrangement of windows, tab groups and views, saved as a snapshot; the layout of a view is its grid of panes, the layout of a protocol its cells
- **lead**: a channel of a waveform as displayed, by its name
- **legacy installation**: the ~/.weasis folder of a Weasis 4 release of the same account, read by the import and never written
- **lesson**: a guided script started by its name: packaged with Weasis, shipped by the site or kept by the user
- **level**: in whole slide imaging (wsi), one resolution of the pyramid of a slide, the base level being the full one; elsewhere it is qualified: window level, the level of a protocol, the integrity level
- **limit**: the most studies opened by one call
- **link**: what makes the cine loops of several panes show the same image together
- **load**: bring data into the explorer model, from files, a URL or an archive
- **loading**: the study is being read from its archive
- **located**: how the archive of a study was found, or why not
- **loop**: playing a video again from its start when it ends
- **loudness**: the level of the sound, from 0 to 100
- **lowpass**: a display filter that removes the frequencies above its cut-off
- **mask**: the series or frames subtracted from another in a subtraction; in a comparison of pictures, the picture whose pixels that are not black are compared
- **masking**: identity values hidden in text, lists and events; redaction is reserved for pixels
- **masking profile**: a named set of rules of the configuration that decides which identity values are hidden
- **meaning**: the text of a task code
- **measurement**: a named value with a unit computed from a graphic or a region (not metric)
- **mip**: a maximum intensity projection through a stack of images
- **modifier**: the Document Title Modifier that qualifies a title: a CID 7011 reason for Quality Issue, the CID 7012 scope of Best In Set
- **motion correction**: the per-image translation that aligns the mask with the series before subtracting
- **name**: a part of the name of a patient
- **notch**: a display filter that removes the mains frequency
- **object**: a non-image DICOM object of a study (key object selection, presentation state, segmentation, RT object), listed by dicom:objects and named by its SOP Instance UID
- **odd**: the few images that depart from nearly all the others
- **open**: show a series in a view
- **outputs**: the result instances a completed workitem names
- **page**: one printed page, with its cells; for a waveform, the stretch of the recording shown at a time
- **pairing**: what makes two images of two series face each other
- **pane**: one image canvas inside the grid of a view, addressed by its index within the view (not canvas index)
- **param**: a parameter of a task: code, type and value
- **patient**: the DICOM patient as loaded in the explorer model (not exam)
- **patients**: the Patient resources of a FHIR server
- **pattern**: how a curve over time goes on after its peak: persistent, plateau or washout
- **peak**: the value of a curve over time the furthest from its baseline
- **phase**: one time point of a dynamic series
- **pkce**: proof key for code exchange (RFC 7636)
- **plugin**: a module loaded by the plugin manager, with its id, version and signature
- **policy**: what the instance allows a caller to do: files, network, remote verbs, masking
- **poll**: reading the tasks again at an interval
- **position**: where an image sits in its cell: center or top-left
- **preset**: a named window width and window center pair
- **prior**: an earlier study of the same patient hung beside the current one
- **protocol**: a hanging protocol: the rules that hang a study, with its display sets and steps
- **provenance**: where a derived value comes from: the providers, objects and calibration behind it
- **public**: a client that holds no secret
- **publish**: telling the hub which study is opened or closed here
- **qtc**: the QT interval corrected for the heart rate by a named formula
- **quality**: the quality of a lossy compression, from 1 to 100
- **rate**: how fast a video plays, 1 being its own pace
- **ready**: a workitem completed with results to open
- **reason**: why something was done or refused, as the why panel and the refusals say it
- **received**: events of the hub applied here
- **recording**: the display sampled into an animation file between 'weasis:record start' and 'stop'; its handle is the file it writes
- **redaction**: pixels hidden over an image; masking is reserved for identity values in text
- **reference**: the side of a comparison the other one is compared with
- **references**: the instances a key object selects
- **region**: a geometric area given by the caller (rect, ellipse, polygon) in a stated space (not roi, zone)
- **relative**: a value given in percent of the baseline of its curve
- **requested**: how many series a download request covered
- **requester**: this user agent, as the server names who asks
- **scheme**: the coding scheme designator of a task code
- **scope**: what an action covers: for a redaction the image, the series or the study; for a capture the view, the layout or the window
- **screen**: a physical display of the workstation, with a role in the window model
- **script**: a file of commands run in one call, with variables and expectations
- **selected**: the view, pane or series that receives a command when no handle is given (not current view, active view, current pane, active pane, focused view)
- **sensitivity**: the voltage scale of traces, in microvolts per millimeter
- **sent**: events told to the hub
- **series**: the DICOM series as loaded in the explorer model
- **server**: a FHIR server of fhirNodes.json, by its id
- **session**: a reading state kept as an exact restore of a study: views, panes, protocol and sidecar; this session, in a description, is the run of the instance
- **slide**: a whole slide image (wsi), with its pyramid of levels
- **slot**: one of the two places of a side of the shell that holds a tool
- **smart**: the SMART App Launch configuration of a FHIR server
- **sound**: the sound track of a video
- **speed**: the time scale of the leads, in millimeters per second
- **standalone**: a launch that does not start in the EHR
- **started**: how many downloads a request started
- **step**: one reading step of a protocol, or one line of a script; with a number, an increment: slider steps, images between two frames
- **study**: the DICOM study as loaded in the explorer model
- **syntax**: a DICOM transfer syntax, by UID or by name
- **tab group**: a set of views shown as tabs in one area of a window (not container, dock)
- **target**: the view and pane a command resolved, echoed in every result bound to a view
- **task**: what a workitem asks for: a code, its scheme and its meaning
- **thickness**: the depth of a thick slab around its center, in millimeters
- **threshold**: the baseline value under which a pixel of a map over time has no meaning and is 0
- **tid offset**: time interval differencing: the number of frames between a frame and its mask
- **tile**: in whole slide imaging (wsi), one square of a level of a slide; in a viewport, one image place of the tiled mode
- **time**: a position in a video, in seconds from its start
- **title**: the name a document or a section carries; of a key object, a document title of PS3.16 CID 7010
- **token**: an OAuth 2 access token
- **tool**: a panel of the workspace (explorer, image tool, measurements…), shown in a slot or as a view and named by its tool id; a measurement or drawing tool is named by its tool key
- **tool key**: the stable id of a measurement or drawing tool, from measure:tools
- **topic**: the FHIRcast session the applications of a user share
- **uid**: a DICOM unique identifier, the handle of a study, a series, an object or a workitem
- **unload**: remove data from the explorer model
- **varying**: an attribute with several values in a series
- **view**: one tab of the workspace, an instance of a viewer type showing series; its handle is the view id (not viewer id)
- **viewer type**: a kind of view (2d, mpr, 3d, sr, …) able to open a given series
- **viewport**: a pane that shows one series as a stack or as tiles of successive images, the stack and tiled modes of 4.8; for a slide, the part of it the pane shows
- **volume**: the three-dimensional image built from the slices of a series, shown by the MPR and 3D viewers; a volume preset is the color map and lighting of its rendering
- **wash**: wash-in is the steepest change of a curve over time up to its peak, wash-out its change from the peak to the last phase
- **window**: a top-level area of the application on a screen, the main one or a detached one
- **window center**: DICOM Window Center (0028,1050), the middle of the range of pixel values shown; --level and the key level carry it (not window centre)
- **window level**: the window width and window center pair of a pane, always these words
- **window width**: DICOM Window Width (0028,1051), the range of the pixel values shown; --window and the key window carry it
- **withheld**: events not sent, the de-identified display being on
- **workitem**: a task on a UPS-RS server, by its SOP Instance UID
- **writable**: tasks may be created and canceled on the server

## Reference

`weasis-cli help --markdown` prints every verb with its options, `weasis-cli help --json` the same
as a JSON descriptor, with the `types` and `glossary` sections at the end. A skill folder may ship them as `reference.md` and `commands.json`; the
running instance is what counts.
