# Scenario scripts of the 5.0 preview

One script per feature of the *What to test* table of the pre-release notes: the steps of the
scenario sheet that a command can drive, with `@expect` lines turning the answers into checks.
A tester replays the script of a feature against a running preview and attaches its JUnit report
to a finding; an observer runs them all on a candidate before a session.

| Script | Feature | Data |
| --- | --- | --- |
| `hanging-protocols.weasis` | hanging protocols, the why panel, corrections, steps, sessions, save as protocol | one CT study with several reconstructions (or a mammography with its prior); start with an empty explorer |
| `windows-screens.weasis` | screens by role, a viewer window, fullscreen, a tool as a tab, a layout kept and restored | any study |
| `explorer.weasis` | modes, facets, filters, reveal, objects and images of interest | a folder of studies |
| `measurements.weasis` | tools, a lesion measured, statistics, undo and redo, the CSV, SR and XML exports | one CT study |
| `masking.weasis` | masked attributes, a region hidden before a capture, the device library | one ultrasound study |
| `printing.weasis` | destinations, a layout page and its preview, a series on pages, a PDF | any study |
| `subtraction.weasis` | phases, the live preview, the derived series and its sources | a loaded study: `--set series=<post-contrast uid> --set mask=<pre-contrast uid>` |
| `compare-attributes.weasis` | the DICOM attributes of two series, inside one series, of two images and of the patient | a loaded study with two comparable series: `--set series=<uid> --set other=<uid>` |
| `dsa.weasis` | digital subtraction angiography: a mask from the frames of the run, averaged, shifted, time-interval differencing, the subtracted series of each plane | one X-ray angiography run, biplane, stored without subtraction |
| `cine.weasis` | cine loops in several panes: each pane plays on its own, selecting or stepping a pane leaves the others playing, rate, sweep and range of a loop, loops linked by frame | one X-ray angiography run, biplane (the data of `dsa.weasis`) |
| `3d-zoom.weasis` | zoom, a reformat, the MPR and the 3D view on one volume, color management | one CT study, a graphics adapter the renderer accepts |
| `ecg.weasis` | an ECG opens in the waveform viewer, the identity of the file | a folder of ECG files of one patient (with several, wait until all are open before the run) |
| `whole-slide.weasis` | a slide from files, the pyramid, a magnification, a measurement, the SR export | one DICOM slide |
| `settings-sites.weasis` | where the settings live, a package exported and read back, the layers | none |
| `ai-tasks.weasis` | AI tasks as UPS-RS workitems: the servers, a task created on a study, listed as waiting, never created twice, canceled | a study loaded from a DICOMweb server that takes AI tasks: `--set study=<uid> --set code=<a code no performer takes> --set scheme=<scheme>`; no `out` |
| `send-new-objects.weasis` | what the viewer made is sent once: a drawing and a key object are new, a send stores them, they are new again only once changed | one CT study and a storage node of a test archive: `--set node=<node>`; the instance must allow network writes |
| `guided-lesson.weasis` | a script shown to a person: captions, things pointed at, a pause, a turn checked with a hint; `--guided` to show it, `--to-section 2` to run it unattended | one CT study |
| `commands.weasis` | the instance, a transaction and its rollback, the events, the feedback link | any study |

## Run one

```bash
weasis-cli script:run --file hanging-protocols.weasis \
    --set data=/path/to/the/study --set out=/path/to/a/folder \
    --report ~/weasis-preview/hanging-protocols.xml
```

Every script but `ai-tasks.weasis` and `guided-lesson.weasis` takes `out`, a folder the instance may write to (your home folder
is allowed by default); most take `data`, a folder of DICOM files loaded by the script. The answer
is one JSON object per step, then a summary with the number of failed steps; add `--keep-going` to
run on after a failure and see every one. The files the script writes carry the sequence number of
its checkpoint in their names, so a second run never collides with the first.

A script loads what it needs, takes a checkpoint first and ends with a rollback to it: the display
and the explorer are as they were before it ran. The expectations are structural (a unit, a count, a
handle that comes back where it should), never your clinical values: the scenario sheet of the
feature is where you judge those.

`weasis-cli script:check --file <script>` parses a script against your instance without running it,
which tells you at once whether a verb or an option it uses is missing there, and lists the
parameters it expects from `--set`.
