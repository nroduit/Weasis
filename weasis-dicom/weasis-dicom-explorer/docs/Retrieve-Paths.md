# DICOM Retrieve Paths

A developer guide to the five ways Weasis fills a series and the common download layer they all feed.

## Table of Contents

- [The shared substrate](#the-shared-substrate)
- [The five transports](#the-five-transports)
- [Entry points](#entry-points)
- [Which series are downloaded](#which-series-are-downloaded)
- [Slides read on demand](#slides-read-on-demand)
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
- **An instance lost on the way is asked for once more** by the per-instance transports over HTTP, at the end of the pass, when the archive answered for others of the series.
  One the server answered with an error status is not; what is still missing leaves the series incomplete, for the user to resume.
  A manifest also asks once more, when its last series ends, for the series whose connection broke.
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

## Which series are downloaded

`DownloadStrategy` says which series of a remote load are downloaded without being asked for.
The series that are not stay in the explorer, counted as not downloaded, and showing one starts its download (`SeriesImporter.startPending`).

| Strategy | What is downloaded by itself |
| --- | --- |
| `ALL` (default) | every series; the ones the hanging protocol shows are moved to the front of the queue |
| `PROTOCOL_THEN_REST` | the series the hanging protocol shows, then the others behind them |
| `PROTOCOL` | only the series the hanging protocol shows |
| `NONE` | nothing until a series is opened |

- **Where it comes from**, the first that is given: the load itself (`dicom:load --download`, `dicom:load-dicomweb --download`), the manifest (`downloadStrategy` of `arcQuery`), the setting `weasis.download.strategy` (the *Series to download* list of the DICOM explorer preferences).
  Where the setting was never set, the 4.x key `weasis.download.immediately=false` still means `NONE`.
- **One entry for every transport**: `DownloadManager.addLoadSeries(series, model, strategy)`.
  A load reads `DownloadStrategy.current()` on the thread that starts it, and a task that starts later is given the value (`DownloadStrategy.with`).
- **The two protocol strategies probe first.**
  The hanging engine reads what a series is from its images, so a `LoadSeries` made a probe (`setProbe`) fetches one instance, the middle one, before anything else: an instance-level request on the per-instance transports and on C-GET or C-MOVE (`LoadQrSeries.probeInstance`), after the QIDO enumeration on a bulk WADO-RS series.
  Probes of the concurrent transports run on their own threads (`DownloadManager.PROBE_EXECUTOR`), so a download that started does not delay what is still unknown.
- **The plan decides.**
  `HangingOpener` waits for the probes of the patient (20 s at most), plans the study, then asks for the series of every step in reading order (`SelectiveDownload.request`), the first step first.
  When the probe of a series ends, `LoadSeries.afterProbe` queues its download if the plan asked for it; otherwise the series is held (`LoadSeries.HELD_FOR_PROTOCOL`).
  Under `PROTOCOL_THEN_REST` a held series is marked as following (`LoadSeries.REST_FOLLOWS`): it starts once the study is planned (`SelectiveDownload.releaseRest`), unless the protocol keeps it back, and by itself after a delay when nothing plans the study.
- **A protocol may say it for its own studies.**
  In a load that follows the protocols, the `loading.strategy` of the protocol hung stands in for the strategy of the load: `ALL` and `PROTOCOL_THEN_REST` bring the other series behind the ones it shows, `PROTOCOL` leaves them until they are opened (`SelectiveDownload.hold`), `NONE` asks for nothing ahead, a series being downloaded when a cell shows it.
  A display set with `loading.skip` leaves its series for the time its step is shown.
  A series the user or a hanging asked for (`LoadSeries.REQUESTED`), one whose transfer began and a load that does not probe are left as they are.
- **Nothing is left out by accident.**
  A probe that brings nothing, a study no protocol hangs, an opening that is not through the protocols, a load that opens no viewer: every series is downloaded (`SelectiveDownload.requestAll`).
  The series the viewers do not show as images (presentation states, key objects, segmentations) are never probed nor held.
- **Limits.**
  A series of one instance (a multi-frame object, a tomosynthesis) is whole once probed.
  The features that need every image of a series (several views or several volumes in one series) are exact only when the series is complete; the hanging is planned again when a series the plan was waiting for arrives.

## Slides read on demand

A whole slide image weighs gigabytes and a view shows a few dozen tiles of it, so a slide of a DICOMweb server is not downloaded.
`SeriesDownloadManager.streamSlide` fills the series from its headers, and the slide viewer asks the server for the tiles it shows.

```
LoadSeries ──> SlideHeaders (/metadata) ──> header files + StreamedSeries tag on the series
                                              └─> SlideSession ─> DicomWebFrameStore (/frames) ─> TileScheduler
```

- **Which series**: WADO-RS, modality SM, setting `weasis.dicom.slides.stream` on (the default).
  When the headers cannot be read, the series is downloaded as any other.
- **Headers** come from the metadata of the series, or of each instance when the server refuses it.
  They are written as files without pixel data (`DicomMediaIO.ofSlideHeader`), because those of a sparse slide take hundreds of megabytes.
- **Values left on the server** (ICC profile) are only read from the server of the series, whatever address its answer gives: the credentials never go elsewhere.
- **How a frame is asked for** is found per instance, since servers disagree on the media types.
  Any transfer syntax is asked first, then any type, then named syntaxes; the stored codestream is preferred to pixels the server decompressed.
  The rendering of the server is the last resort, and the view says the images are lossy.
- **Lists or single frames**: Orthanc reads a whole instance for a list, dcm4chee is several times faster with one, so a first short list is timed (`RequestTimes`).
- **A list is always in ascending order.**
  dcm4chee 5.36 answers an unordered one with the pixels of other frames, without an error.
- **Loading**: a few requests at once per view, given up when all their tiles left the view; a tile that fails is asked for again a few times.
- **Cache**: the frames received stay in the temporary folder of the instance until the slide is closed.
- **What a header cannot do**: a streamed slide is not exported, sent nor burned.
  The export tools ask before going on without it, and `dicom:export` counts the instances left out.
- **Limit**: Orthanc needs seconds per frame for an instance of more than a gigabyte, whatever the client; turn the setting off for such an archive.

## Videos read while they play

A video is the largest object of a study, and its stream is made to be read by pieces.
`SeriesDownloadManager.streamVideo` fills a series of videos from its headers, and the player asks the server for the bytes it plays.

```
LoadSeries ──> SlideHeaders (/metadata) ──> header files + StreamedSeries tag on each video
                                              └─> StreamedVideo ─> RangeSource (/rendered, Range) ─> LocalStreamServer ─> video framework
```

- **Which series**: WADO-RS, setting `weasis.dicom.video.stream` on (the default), a player that reads an address (the three backends do), and a server that lists only video transfer syntaxes for the series (Available Transfer Syntax UID in the answer of the series query).
  The SOP class does not tell a video.
- **The server must answer ranges**: one request for the first byte of each video is made on its rendered address.
  Without `206` and a total length, the series is downloaded as any other.
- **The header file** of a video carries the transfer syntax of its stream, which the metadata does not tell.
- **`RangeSource`** (video plugin) reads the stream by blocks of 1 MB into a cache file, a few blocks ahead, with the credentials of the series.
  A changed `ETag` or total length starts the cache again; a `200` to a range request is never taken for the range.
- **The video framework never sees the server.**
  It reads an address of this computer (`LocalStreamServer`: loopback only, a random path for each video), so the credentials and the TLS settings stay in Weasis.
- **On macOS** the asset reader of AVFoundation refuses an asset at an address, but takes one whose bytes it asks from a delegate.
  `AvResource` is that delegate: each range the framework asks for is asked from the address of `LocalStreamServer` and passed on.
  The framework takes all that it is given, so an answer is slowed down after its first 2 MB to three times the byte rate of the video at the rate it plays: a video is not fetched whole behind a view that shows a part of it.
- **A player that cannot read the address after all** leaves the video to `VideoSession`, which fetches the stream whole through the same `RangeSource` and plays its cache file.
  A system whose framework lacks what reading an address needs, or the decoder of the coding, tells so before (`VideoBackends.opensAddresses`), and the series is downloaded as any other.
- **On Windows** only an MP4 file is read by pieces.
  Media Foundation tells the duration of a program or transport stream at an address from its first bytes and seeks no further: an MPEG-2 series is downloaded, and an H.264 or HEVC stream that is not an MP4 file is fetched whole by `VideoSession`.
- **The container is read from the first bytes**, not from the media type.
- **What a header cannot do**: a video left on its server is not exported, sent nor burned, has no stream to write and no clip, and does not open in an external player.
  An MPEG-2 video has no frame index, which would need the whole stream: it does not step back.
- **`206` is a success** for `HttpUtils`, as the answer to a request for a range.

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
| `DownloadStrategy` | `weasis-dicom-explorer` | Which series a remote load downloads by itself |
| `SelectiveDownload` | `weasis-dicom-explorer` | Asks for the series a hanging shows, or for all of them |
| `StreamedSeries` | `weasis-dicom-explorer` | Where the frames of a slide are, with the credentials to ask for them |
| `SlideHeaders` | `weasis-dicom-explorer` | Headers of a slide, or of a series of videos, read into files |
| `RangeSource`, `LocalStreamServer`, `StreamedVideo` | `weasis-dicom-video` | The stream of a video read by range requests, and its address for the video framework |
| `DicomWebFrameStore` | `weasis-dicom-wsi` | Frames of a slide asked for on demand |
| `RsQueryParams` / `RsQueryResult` | `weasis-dicom-explorer` | Headless QIDO/WADO-RS query behind `dicom:load-dicomweb` |
| `ManifestModelBuilder` | `weasis-dicom-explorer` | Builds the model and tasks from a manifest |
| `PatientComparator` | `weasis-dicom-codec` | Patient pseudo UID, the cross-source identity key |
