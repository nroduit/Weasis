# DICOM Retrieve Paths

A developer guide to the five ways Weasis fills a series and the common download layer they all feed.

## Table of Contents

- [The shared substrate](#the-shared-substrate)
- [The five transports](#the-five-transports)
- [Entry points](#entry-points)
- [Local sources](#local-sources)
- [Reference: files and symbols](#reference-files-and-symbols)

## The shared substrate

Whatever the protocol, a retrieve produces one task per series and hands it to the same download manager.
Anything built on top of this inherits stop, resume, priority and progress.

```
entry point ──> transport (C-GET, C-MOVE, WADO-URI, WADO-RS) ──> one LoadSeries task per series
                                                                   └─> DownloadManager queue
                                                                         └─> DicomModel, thumbnails, viewer
```

| Behavior | Where it lives |
| --- | --- |
| One task per series, queued in a shared priority queue | `LoadSeries`, `DownloadManager` |
| Stop and resume, continuation built by `createResumeTask()` | `LoadSeries.cancelAndReplace` |
| Download priority, thumbnail selection promotes a series | `DownloadPriority`, `LoadSeries.setPriority()` |
| Patient / study / series nodes, progress bar and preview | `DicomModel`, `ThumbnailManager` |
| Whether a finished series opens a viewer | `PluginOpeningStrategy` |

Nothing downstream of `DownloadManager` knows which protocol produced a task.

## The five transports

| Transport | Protocol family | Query service | Download unit | Implemented by |
| --- | --- | --- | --- | --- |
| C-GET | DIMSE | C-FIND | whole series | `LoadQrSeries` |
| C-MOVE | DIMSE | C-FIND | whole series, received by a local store SCP | `LoadQrSeries` |
| WADO-URI | HTTP | C-FIND | one instance | `LoadWadoUriSeries` |
| WADO-RS bulk | HTTP | QIDO-RS | whole series | `SeriesDownloadManager` |
| WADO-RS manifest | HTTP | none, the manifest is the answer | one instance | `ManifestModelBuilder`, `SeriesDownloadManager` |

Invariants shared by every transport:

- **Resume is list, filter, fetch the remainder.** A resumed series lists its instances, drops the SOP Instance UIDs already held by the model (`LoadSeries.isSOPInstanceUIDExist`, `SeriesInstanceList`), then requests what is left.
- **Identity tags from the query answer are forced onto received objects**, so every transport produces the same patient / study / series identity in the model.
- **A QIDO query never inherits a retrieve `Accept` header.** Code that reuses retrieve-scoped headers for a query passes them through `RsQueryResult.jsonQueryParameters` first.
- **A C-GET offers the SOP classes of the series it retrieves.** The objects come back through the retrieve association, which carries at most 128 presentation contexts: not enough for every storage SOP class, let alone for every transfer syntax of each.
  `LoadQrSeries` therefore enumerates the series first (`RetrieveContext.getSopClasses`, the image-level C-FIND that also lists the instances) and offers its classes first, with one context for each transfer syntax, so the archive sends each object as it is stored.
  The static list `store-tcs.properties` of the resources fills the contexts left, and applies alone when the archive does not return the SOP class; `dicom:retrieve` does the same for a series, and reads SOP Classes in Study for a whole study.
- **C-MOVE runs on `DownloadManager.UNIQUE_EXECUTOR`** because all objects return to one local listener; the other transports use `DownloadManager.CONCURRENT_EXECUTOR`.

## Entry points

| Entry point | Transports | Callable from code |
| --- | --- | --- |
| Query/Retrieve dialog (`DicomQrView`, `RetrieveTask`) | C-GET, C-MOVE, WADO-URI, WADO-RS | no, reads its parameters from the dialog |
| `dicom:load-dicomweb` command (`RsQueryParams`, `RsQueryResult`) | WADO-RS | yes |
| `dicom:load` command (manifest) | WADO-URI and WADO-RS, via a manifest | yes |

The Query/Retrieve dialog expresses the series to fetch as a `RetrieveSelection`: checked studies, each narrowed to chosen series.

A load command answers with the sources it accepted, each named by its kind, and with how far the loading went.
Because loading is asynchronous, the caller chooses where the answer is taken: straight after queueing, when one series is fully loaded — enough to start working on it while the rest arrives — or when every queued source and every download it started is done.
The first level is the default, so a script or an agent that does not care never blocks; the others are bounded by a timeout and answer `loaded: false` when it expires, never an error, since the download keeps running.

## Local sources

Every local entry (import page, drop, disc button, `dicom:load --path`, portable viewer, ZIP archive) goes through the same two tasks, both run on `DicomModel.LOADING_EXECUTOR`:

| Source | Task | How the images come |
| --- | --- | --- |
| DICOMDIR | `LoadDicomDir` | one `LoadSeries` per series, on `DownloadManager.UNIQUE_EXECUTOR` |
| Files and folders | `LoadLocalDicom` | headers read by a pool of threads, no `LoadSeries` |

- `DicomDirImport.importTasks` sorts the sources between the two; `importFiles` also starts them.
- `LoadDicomDir` does all the work on the medium in the background: the probe of the drive, the directory records and the check of each file.
- **A DICOMDIR that lists nothing usable is replaced by a scan** of its folder, within the same task, so a caller that waits for the task waits for the scan.
- Images are copied to the cache when the DICOMDIR sits on a disc or a removable drive.

## Reference: files and symbols

| Symbol | Module | Role |
| --- | --- | --- |
| `RetrieveTask` | `weasis-dicom-qr` | Drives a Query/Retrieve, one task per series |
| `RetrieveSelection` | `weasis-dicom-qr` | Checked studies, each narrowed to chosen series |
| `RetrieveContext` | `weasis-dicom-qr` | Shared DIMSE parameters, image-level C-FIND (instances and SOP classes of a series), store listener |
| `LoadQrSeries` | `weasis-dicom-qr` | One series retrieved with C-GET or C-MOVE |
| `LoadWadoUriSeries` | `weasis-dicom-qr` | One series queried with C-FIND, downloaded over WADO-URI |
| `LoadSeries` | `weasis-dicom-explorer` | Base download task: progress, stop, resume, priority |
| `SeriesDownloadManager` | `weasis-dicom-explorer` | Per-instance and bulk WADO-RS download, tag overrides |
| `DownloadManager` | `weasis-dicom-explorer` | Priority queue and the two executors |
| `RsQueryParams` / `RsQueryResult` | `weasis-dicom-explorer` | Headless QIDO/WADO-RS query behind `dicom:load-dicomweb` |
| `ManifestModelBuilder` | `weasis-dicom-explorer` | Builds the model and tasks from a manifest |
| `PatientComparator` | `weasis-dicom-codec` | Patient pseudo UID, the cross-source identity key |
