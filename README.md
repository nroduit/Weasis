[![License](https://img.shields.io/badge/License-EPL%202.0-blue.svg)](https://opensource.org/licenses/EPL-2.0) [![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0) ![Maven Build](https://github.com/nroduit/weasis/workflows/Build/badge.svg) ![Github](https://img.shields.io/github/downloads/nroduit/weasis/total?classes=inline "Github release downloads")

[![Sonar](https://sonarcloud.io/api/project_badges/measure?project=org.weasis%3Aweasis-framework&metric=ncloc)](https://sonarcloud.io/component_measures?id=org.weasis%3Aweasis-framework) [![Sonar](https://sonarcloud.io/api/project_badges/measure?project=org.weasis%3Aweasis-framework&metric=reliability_rating)](https://sonarcloud.io/component_measures?id=org.weasis%3Aweasis-framework) [![Sonar](https://sonarcloud.io/api/project_badges/measure?project=org.weasis%3Aweasis-framework&metric=sqale_rating)](https://sonarcloud.io/component_measures?id=org.weasis%3Aweasis-framework) [![Sonar](https://sonarcloud.io/api/project_badges/measure?project=org.weasis%3Aweasis-framework&metric=security_rating)](https://sonarcloud.io/component_measures?id=org.weasis%3Aweasis-framework) [![Sonar](https://sonarcloud.io/api/project_badges/measure?project=org.weasis%3Aweasis-framework&metric=alert_status)](https://sonarcloud.io/dashboard?id=org.weasis%3Aweasis-framework)

## Table of Contents

- [About Weasis](#about-weasis)
- [Branches and versions](#branches-and-versions)
- [Getting Started](#getting-started)
- [What's new in Weasis 5](#whats-new-in-weasis-5)
- [Features](#features)
- [Connectivity and Interoperability](#connectivity-and-interoperability)
- [Automation](#automation)
- [Deployment and Administration](#deployment-and-administration)
- [Security and Quality](#security-and-quality)
- [Build Weasis](#build-weasis)
- [Community and Support](#community-and-support)
- [License](#license)

## About Weasis

**Weasis** is a free, open-source DICOM viewer for Windows, macOS and Linux, used as a standalone workstation or launched from a web portal.
It fits into PACS, VNA, RIS, HIS and EHR workflows, from routine reading to AI-assisted review and quantitative imaging.

<img src='./weasis.jpg' width='100%' alt='Weasis DICOM viewer'>

## Branches and versions

| Branch | Line | Status | Documentation |
| --- | --- | --- | --- |
| `master` | **Weasis 5** | in development; previews are not ready for production | [weasis.org](https://weasis.org/en/) |
| `4.8.x` | Weasis 4 | maintenance releases (latest: [v4.8.2](https://github.com/nroduit/Weasis/releases/tag/v4.8.2)) | [weasis.org/4.x](https://weasis.org/4.x/en/) |

Weasis 5 is a new line: the OSGi framework is replaced by [pf4j](https://pf4j.org) plugins, every feature is a command, and the workspace was redesigned.
A plugin written for Weasis 4 must be rebuilt for Weasis 5.
Fixes for Weasis 4 target the `4.8.x` branch.

## Getting Started

- [Download Weasis](https://weasis.org/en/getting-started/download-dicom-viewer/): installers, package managers and the Weasis 5 preview
- [The interface in five minutes](https://weasis.org/en/getting-started/gui/)
- [Coming from Weasis 4.x](https://weasis.org/en/getting-started/coming-from-4x/)
- [Live demo with different datasets](https://weasis.org/en/demo/)
- [Lessons](https://weasis.org/en/automate/lessons/): *Help > Show me* plays a guided lesson in your own Weasis, on the images you have open
- Release history: [CHANGELOG](CHANGELOG.md)

## What's new in Weasis 5

The full list, one paragraph per feature, is [What's new in Weasis 5](https://weasis.org/en/getting-started/whats-new-5/).

- **[Hanging protocols](https://weasis.org/en/read-studies/open-browse/hanging-protocols/)**: a study opens ready to read, with series matched on what they are (orientation, kernel, contrast phase, weighting, laterality, prior study) and a built-in library per modality. The **Why this series?** panel explains each cell, **Keep this display** restores the exact reading state next time, and your display can become your own protocol.
- **[Windows and screens](https://weasis.org/en/workstation/windows-screens/)**: tabs that stack, split and detach, a role per monitor (control, viewer 1 and 2, color, portrait), sessions that put every window back on its screen.
- **[A workspace that follows the content](https://weasis.org/en/getting-started/gui/)**: only the relevant toolbars and tools, a command palette over every action, and import, retrieve, export and send as tools of the explorer side.
- **[DICOM explorer](https://weasis.org/en/read-studies/open-browse/dicom-explorer/)**: thumbnails, a compact list or a timeline of the studies of a patient, filters on what the series are, and key objects, presentation states, segmentations and RT objects as items of the study.
- **Clickable corner text**: plane, window/level, zoom, slab, angle and frame open their editor on a click.
- **New viewers**: [whole slide imaging](https://weasis.org/en/read-studies/objects/whole-slide-imaging/), [EEG and physiological waveforms](https://weasis.org/en/read-studies/objects/dicom-eeg/), and a renewed [ECG viewer](https://weasis.org/en/read-studies/objects/dicom-ecg/) with paper formats, calipers and corrected QT.
- **[Subtraction](https://weasis.org/en/read-studies/compare/subtraction/)**: post-contrast minus pre-contrast, the phases of a dynamic series and their MIP, as series of the study.
- **[Commands, scripts and lessons](https://weasis.org/en/automate/)**: every action is a `namespace:verb` command, used by `weasis-cli`, scripts, `weasis://` links and AI assistants.
- **[Site configuration](https://weasis.org/en/administer/site-configuration/)** and **[plugins](https://weasis.org/en/administer/plugins/)**: built-in, site and user layers with locks, settings packages, pf4j plugins under a site policy with signatures.
- **[Identity masking](https://weasis.org/en/share-export/identity-masking/)** with device redactions over text burned into the pixels, and a color-managed display with the ICC profile of each screen.

## Features

The complete list is on the [features page](https://weasis.org/en/features/).

- **Data types**
  - Every common DICOM file, including multi-frame, **Enhanced** CT / MR / US Volume, MPEG-2, MPEG-4, encapsulated documents, **[SR](https://weasis.org/en/read-studies/objects/dicom-sr/)**, **[PR and KOS](https://weasis.org/en/read-studies/measure/build-ko-pr/)**, **[SEG](https://weasis.org/en/read-studies/objects/dicom-segmentation/)**, **[RT](https://weasis.org/en/read-studies/objects/dicom-rt/)**, **[ECG](https://weasis.org/en/read-studies/objects/dicom-ecg/)** and other waveforms, [AU](https://weasis.org/en/read-studies/objects/dicom-audio/), **[whole slide images](https://weasis.org/en/read-studies/objects/whole-slide-imaging/)** and **[Parametric Maps](https://weasis.org/en/read-studies/objects/dicom-artificial-intelligence/)** (float / double pixels)
  - Codecs: JPEG (baseline, extended, lossless), JPEG-LS, JPEG 2000, **JPEG-XL**, RLE, Deflated Explicit VR Little Endian
  - DICOM CD/DVD with DICOMDIR and DICOM ZIP archives, [import](https://weasis.org/en/read-studies/open-browse/dicom-import/) and [export](https://weasis.org/en/share-export/dicom-export/)
  - Common image formats (TIFF, BMP, GIF, JPEG, JPEG 2000, JPEG-XL, PNG, RAS, HDR, PNM); animated GIF and PNG play as a cine

- **Viewing and rendering**
  - Full [DICOM rendering pipeline](https://weasis.org/en/read-studies/adjust/lut/): Modality LUT, VOI LUT, LUT shapes, Presentation LUT; [color maps](https://weasis.org/en/read-studies/adjust/color-maps/) by modality, with an editor
  - [Presentation States (GSPS)](https://weasis.org/en/read-studies/measure/build-ko-pr/), overlays, shutters and pixel padding
  - [Per-monitor calibration](https://weasis.org/en/read-studies/adjust/zoom/), HiDPI, zoom at the pointer, [customizable shortcuts](https://weasis.org/en/workstation/shortcuts/)
  - [Synchronization](https://weasis.org/en/read-studies/compare/synch-view/) per view, aware of the Frame of Reference, with a manual fallback
  - Lossy-compression indicator, and warnings when the geometry of a volume is irregular

- **Advanced imaging**
  - [Oblique MPR](https://weasis.org/en/read-studies/volumes/mpr/) with gantry-tilt correction, [curved MPR](https://weasis.org/en/read-studies/volumes/mpr-curved/) for panoramic dental views
  - [MIP / MinIP / Mean IP](https://weasis.org/en/read-studies/volumes/mip/) in the 2D, MPR and 3D views
  - [3D volume rendering](https://weasis.org/en/read-studies/volumes/dicom-3d-viewer/) on the graphics driver of the system, with presets and a Volume LUT editor
  - [PET/CT fusion](https://weasis.org/en/read-studies/compare/fusion/) with SUV window and color scale, [3D cursor](https://weasis.org/en/read-studies/compare/cursor-3d/) and reference lines
  - [Segmentation](https://weasis.org/en/read-studies/objects/dicom-segmentation/) (binary, fractional, label map) in 2D, MPR and 3D, with per-region volume and statistics

- **Measurement and annotation**
  - [Measurement tools](https://weasis.org/en/read-studies/measure/draw-measure/) grouped in profiles per modality and practice: lines, angles (including Cobb), shapes and free-hand, editable point by point
  - Region statistics, [histogram](https://weasis.org/en/read-studies/adjust/histogram/), SUV, pixel-info inspector
  - [Calibration](https://weasis.org/en/read-studies/measure/calibration/) reported with every spatial measurement, with its source

- **Sharing**
  - [Export](https://weasis.org/en/share-export/dicom-export/) as DICOMDIR, ZIP, ISO image with Weasis embedded, or ordinary images; send to a PACS or DICOMweb server
  - [Printing](https://weasis.org/en/share-export/print/) on system printers and DICOM film printers from one page model in millimeters
  - [Screenshots, cine export and recording](https://weasis.org/en/share-export/capture/), masked like the display
  - [Dicomizer](https://weasis.org/en/share-export/dicomizer/): convert images, videos, PDFs and STL meshes into DICOM

## Connectivity and Interoperability

Weasis fits into existing infrastructure in two complementary ways:

- **Server-side, through a gateway** such as [Viewer Hub](https://weasis.org/en/viewer-hub/), recommended for a central integration: the gateway brokers PACS and DICOMweb access, handles authentication and manifests, and exposes one endpoint to the viewer.
- **Client-side**, with DICOM nodes and DICOMweb sources configured in Weasis, for standalone workstations or sites without a gateway.

Supported standards:

- **DIMSE**: query/retrieve (C-FIND, C-GET, C-MOVE) and store (C-STORE), over TLS when the node requires it.
- **[DICOMweb](https://weasis.org/en/administer/dicomweb-config/)**: QIDO-RS, WADO-RS and STOW-RS over HTTPS, per source.
- **WADO-URI** and [XML manifests](https://weasis.org/en/administer/integration/) for legacy archives and portal launches.
- **[`weasis://` links](https://weasis.org/en/administer/weasis-protocol/)**: one-click launch from browsers, EHR and RIS portals, under a policy on what a link may run and load.
- **Authentication**: Basic, OAuth 2.0 and OpenID Connect (Authorization Code with PKCE and loopback redirect, RFC 8252), with Keycloak, Google Cloud Healthcare and any compliant provider.
- **[AI tasks on a server](https://weasis.org/en/read-studies/objects/dicom-artificial-intelligence/)**: UPS-RS workitems requested and followed from the explorer (IHE AIW-I Task Requestor).

## Automation

- **[`weasis-cli`](https://weasis.org/en/automate/weasis-cli/)**: every action of the viewer is a `namespace:verb` command sent to the running instance and answered in JSON; `weasis-cli help` lists them.
- **[Scripts](https://weasis.org/en/automate/scripts/)**: a list of commands with checks on the answers and a report, run inside a checkpoint the display can be restored from.
- **[Lessons](https://weasis.org/en/automate/lessons/)**: guided scripts that show a task in your own Weasis, for training and demonstrations.
- **AI assistants** drive the viewer with the same commands, under the same restriction policy; the Agent Skill for terminal agents is in [skills/weasis](skills/weasis/README.md).

## Deployment and Administration

- [Site configuration](https://weasis.org/en/administer/site-configuration/): built-in, site and user layers for every setting, locks, and settings packages that move a configuration between workstations.
- [Plugins](https://weasis.org/en/administer/plugins/) loaded from the package, the site or the user under a site policy, with signatures.
- [Security](https://weasis.org/en/administer/security/): integrity check of the package against a signed list, audit trail sent to the repository of the site.
- [Third-party launcher](https://weasis.org/en/administer/launcher-external/) to hand the current study to another application.
- [Multi-language interface](https://weasis.org/en/workstation/locale/) with translations contributed by the community, including right-to-left languages; in the preview, the texts new in Weasis 5 are in English.

## Security and Quality

- **Transport and access**: HTTPS, TLS for DICOM, OAuth 2.0 / OpenID Connect, code-signed installers, and one policy on what a remote caller or a `weasis://` link may do.
- **Privacy**: [identity masking](https://weasis.org/en/share-export/identity-masking/) on screen and in everything Weasis renders, with device redactions over text burned into the pixels.
- **Supply chain**: SBOM-tracked dependencies and continuous CVE monitoring.
- **Tests**: unit and integration tests on the most sensitive parts (DICOM decoding, identity model, pixel/LUT pipeline, measurement statistics, anonymization, authentication, synchronization) and a scripted [smoke suite](tests/smoke/README.md) driven by commands.
- **Static analysis**: every build is scanned by [SonarCloud](https://sonarcloud.io/dashboard?id=org.weasis%3Aweasis-framework) with its quality gate (see the badges at the top).
- **Upstream libraries**: [`weasis-core-img`](https://github.com/nroduit/weasis-core-img) and [`weasis-dicom-tools`](https://github.com/nroduit/weasis-dicom-tools) keep their own risk-coverage matrices.
- Weasis is not a certified medical device; see the [FAQ](https://weasis.org/en/faq/).

## Build Weasis

JDK 25 or later and Maven 3.8.1 or later:

```bash
mvn -B -ntp install -DskipTests
cd weasis-launcher
java -cp target/weasis-launcher-*.jar org.weasis.launcher.AppLauncher
```

Developers and plugin authors start at [docs/README.md](docs/README.md): the module map, build and run, and the guides to [writing a plugin](docs/plugins.md), [scripts and lessons](docs/writing-scripts.md), [testing with commands](docs/testing-with-commands.md) and [translations](docs/i18n.md).
The rules a change must follow are in [AGENTS.md](AGENTS.md); the native installers are described in [Native-Build-Overview.md](weasis-distributions/docs/Native-Build-Overview.md).
See also the [developer pages](https://weasis.org/en/reference/developers/) of the site.

## Community and Support

- [GitHub Issues](https://github.com/nroduit/Weasis/issues)
- [GitHub Discussions](https://github.com/nroduit/Weasis/discussions) or the [Google group](https://groups.google.com/forum/#!forum/dcm4che)
- [Frequently Asked Questions](https://weasis.org/en/faq/)
- [Contributing guide](CONTRIBUTING.md)
- [Cite Weasis](https://weasis.org/en/cite/) ([CITATION.cff](CITATION.cff))

## License

Weasis is dual-licensed under the [EPL 2.0](https://opensource.org/licenses/EPL-2.0) and [Apache 2.0](https://opensource.org/licenses/Apache-2.0).
