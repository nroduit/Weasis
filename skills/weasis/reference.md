# Weasis commands

Command API 2.71, protocol 2, application development.

## acquire

Image acquisition (Dicomizer): patient context.

### acquire:patient

Loads the patient context of the acquisition and returns the context it set, masked for a remote caller.

Usage: `acquire:patient [-h] [--json] [--fields=<names>] (--url=<remote-url> | --xml-gzip-urlsafe=<base64> | --xml-gzip=<base64> | --xml=<text>)`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --url | remote-url |  | URL of an XML file holding the DICOM tags. (since 5.0) |
| --xml | string |  | XML text (UTF-8) holding the DICOM tags. (since 5.0) |
| --xml-gzip | string |  | XML encoded as GZIP then Base64. (since 5.0) |
| --xml-gzip-urlsafe | string |  | XML encoded as GZIP then URL-safe Base64. (since 5.0) |


## color

Color management of the display (switch, display profile, view conversion) and the color maps a pane, a fusion or a hanging protocol names by id.

### color:maps

The color maps, each with the id a pane, a fusion overlay ('view2d:fusion --color-map') or a hanging protocol names it by: the bundled, site and user maps of a 2D view, or with --volume the presets of a volume rendering; --modality keeps the maps offered for a modality.

Usage: `color:maps [-h] [--json] [--volume] [--fields=<names>] [--modality=<modality>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --modality | string |  | Only the maps offered for this modality (CT, MR, PT...). |
| --volume | boolean |  | The volume rendering presets instead. |

### color:set

Switches color management or sets the display profile, then prints the status.

Usage: `color:set [-h] [--auto] [--json] [--enabled=<true|false>] [--fields=<names>] [--screen=<id>] [--display-profile=<input-path> | --srgb]`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --auto | boolean |  | With --screen: the monitor follows the display profile again. |
| --display-profile | input-path |  | ICC profile file (.icc, .icm) of the display of this workstation. |
| --enabled | boolean |  | Convert color images to the display profile. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --screen | string |  | A screen id of 'workspace:screens': --display-profile gives this monitor a profile of its own, --auto takes it back. |
| --srgb | boolean |  | No display profile: the display is sRGB. |

### color:status

Whether color management is on, the display profile, and the profile and conversion of a view.

Usage: `color:status [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |


## config

Site configuration documents and declared settings.

### config:catalog

The declared settings with their type and scope.

Usage: `config:catalog [-h] [--json] [--fields=<names>] [--out=<output-path>]`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | File to write the catalog into instead of printing it. |

### config:export

Converts the legacy XML documents of a site package into JSON.

Usage: `config:export [-h] [--force] [--json] [--fields=<names>] [--out=<output-path>] [--source=<folder>]`

Needs: file read, file write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Overwrite a JSON document that exists. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | Folder to write the JSON documents into (default: the config folder of the preference directory). |
| --source | path |  | Root of the resources package holding the XML documents (default: the current one). |

### config:import-legacy (since 5.0)

Imports the settings, workstation values and documents of a Weasis 4 installation (~/.weasis) into this one; nothing there is changed. A value already set here is kept unless --replace; --dry-run shows what would change.

Usage: `config:import-legacy [-h] [--dry-run] [--json] [--replace] [--fields=<names>] [--from=<input-path>]`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --dry-run | boolean |  | Show what would change, change nothing. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --from | input-path |  | The folder of the Weasis 4 installation (default: ~/.weasis). |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --replace | boolean |  | Take the Weasis 4 value where this installation already has one. |

| Result | Type | Description |
|---|---|---|
| root | string | the Weasis 4 folder read |
| preferences | string | its preference folder of the user and profile |
| data | string | its data folder |
| dryRun | boolean | true when nothing was changed |
| replace | boolean | true when existing values were replaced |
| items | array | what was imported: a settings group, a machine group, a document |
| items[].kind | string | settings, machine or document |
| items[].name | string | the group or the document |
| items[].source | string | the Weasis 4 file read |
| items[].target | string | the file of this installation |
| items[].added | integer | values or documents added |
| items[].replaced | integer | values or documents replaced |
| items[].kept | integer | values or documents left as they were |
| added | integer | total added |
| replaced | integer | total replaced |
| kept | integer | total kept |
| checkpoint | string | the checkpoint taken before the import, when one was |

### config:list

The config folder of the resources package, the documents it holds, and the user and machine documents of this installation.

Usage: `config:list [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### config:pack

Writes the settings and documents of a layer into a package, to move them to another machine or to give them to Viewer Hub.

Usage: `config:pack [-h] [--json] [--with-machine] [--fields=<names>] [--layer=<layer>] [--out=<output-path>]`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --layer | string | user | user (default), machine, or site (the config folder of a resources package). |
| --out | output-path |  | The package to write (default: a dated name in the current folder). |
| --with-machine | boolean |  | With a user package, also the settings and documents of this workstation. |

### config:reload

Re-reads every site and user document without restarting Weasis.

Usage: `config:reload [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### config:set (since 5.0)

Sets a declared setting for the user (or the workstation, by its scope) and returns it as config:setting does; --reset removes the stored value, so that the site value or the default applies again. Refused for a site setting, for a key the site locks, and, for a remote caller, for a secret and for the settings that govern the commands.

Usage: `config:set [-h] [--json] [--reset] [--fields=<names>] <key> [<value>]`

| Parameter | Type | Description |
|---|---|---|
| <key> | string | Key of the setting, as listed by config:catalog. |
| <value> | string | The value, written as config:setting prints it. |

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --reset | boolean |  | Remove the stored value. |

### config:setting

The value of a declared setting, where it comes from and whether it is locked.

Usage: `config:setting [-h] [--json] [--fields=<names>] <key>`

| Parameter | Type | Description |
|---|---|---|
| <key> | string | Key of the setting, as listed by config:catalog. |

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### config:sync

Mirrors the user settings and documents with the preference service: sends what changed, and with --pull reads and merges the service's copy first.

Usage: `config:sync [-h] [--json] [--pull] [--fields=<names>]`

Needs: network read, network write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pull | boolean |  | Read and merge the service's copy before sending. |

### config:unpack

Imports a settings package after a backup of the current settings; --dry-run shows what would change.

Usage: `config:unpack [-h] [--dry-run] [--json] [--replace] [--fields=<names>] --file=<input-path>`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --dry-run | boolean |  | Show what would change, change nothing. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --file | input-path |  | The package to import. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --replace | boolean |  | Replace each document and settings group of the package whole, instead of merging. |


## dicom

The DICOM explorer: loading, listing, opening and closing studies, and reading attributes.

### dicom:check-patient (since 5.0)

Checks whether the identity of a patient is written the same way in all the loaded studies, and names the other loaded patients that may be the same person. Reports only; values follow the identity policy.

Usage: `dicom:check-patient [-h] [--json] [--fields=<names>] --patient=<patient-handle>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --patient | patient-handle |  | Patient identifier, as 'dicom:list' returns it. |

| Result | Type | Description |
|---|---|---|
| patients | integer | the loaded patients with this identifier, checked together |
| studies | integer | the studies checked |
| consistent | boolean | true when nothing is written in two ways |
| attributes | array | the attributes with several values |
| attributes[].agreement | string | writing (case, spaces), missing, different or over-time (age, weight) |
| attributes[].values | array | each value with its studies; null when absent |
| relatedPatients | array | other patients with the same ID, or the same name and birth date |
| hiddenByIdentityPolicy | integer | attributes the identity policy hides, consistent or not |

### dicom:compare (since 5.0)

Compares the DICOM attributes of two series, or of two images when an image number is given. Two series are compared by what is constant in each one (how they were acquired). Identifiers, dates and private attributes always differ: they are counted, not listed, unless --all is given.

Usage: `dicom:compare [-h] [--all] [--json] [--fields=<names>] [--image=<image-index>] --series=<series-uid> --with=<series-uid> [--with-image=<image-index>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --all | boolean |  | Lists the expected differences too. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --image | image-index |  | Compares images: the image of the reference, from 1. Without --with-image, the image that faces it (same position, else same view, else same rank). |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | The reference: Series Instance UID (or series id) from 'dicom:list'. |
| --with | series-uid |  | The series to compare; the reference itself to compare two of its images. |
| --with-image | image-index |  | The image of the compared series, from 1; needs --image. |

| Result | Type | Description |
|---|---|---|
| scope | string | series or images |
| reference | object | the reference series, and its image |
| compared | object | the compared series, and its image |
| pairing | string | why the images face each other: position, view or rank |
| sameStudy | boolean | whether both belong to one study |
| differences | array | the attributes that differ, constant in each series |
| differences[].path | string | the tag, with the sequence items that hold it |
| differences[].keyword | string | the DICOM keyword |
| differences[].state | string | different, only-reference, only-compared or empty |
| differences[].reference | string | the reference value |
| differences[].compared | string | the compared value |
| constantOnOneSide | array | one value in one series, several in the other |
| varyingInBoth | array | attributes that vary in both series, over other values |
| folded | object | differences not listed, counted by class (identifier, date-time, private...) |
| hiddenByIdentityPolicy | integer | attributes the identity policy hides, equal or not |

### dicom:compare-studies (since 5.0)

Compares two studies: the attributes that tell how they were made, and their series matched by kind (modality, plane, kernel or weighting, contrast, thickness). A matched pair is then compared with 'dicom:compare'.

Usage: `dicom:compare-studies [-h] [--json] [--fields=<names>] --study=<study-uid> --with-study=<study-uid>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --study | study-uid |  | The reference: Study Instance UID from 'dicom:list'. |
| --with-study | study-uid |  | The study to compare. |

| Result | Type | Description |
|---|---|---|
| differences | array | study attributes that differ |
| series | array | the series of both studies |
| series[].kind | string | what the matched series share |
| series[].reference | object | the series of the reference study, absent when it has none |
| series[].compared | object | the series of the other study, absent when it has none |
| folded | object | differences not listed, counted by class (identifier, date-time, private...) |
| hiddenByIdentityPolicy | integer | attributes the identity policy hides, equal or not |

### dicom:download (since 5.0)

Starts the downloads a selective load left pending: the series given, or every series of a study not yet on the local device. Returns how many downloads started, how many were already running and how many series were complete.

Usage: `dicom:download [-h] [--json] [--fields=<names>] [--study=<study-uid>] [--series=<series-uid>[,<series-uid>...]]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | Series Instance UIDs (or series ids) from 'dicom:list', repeatable. |
| --study | study-uid |  | Study Instance UID from 'dicom:list': every pending series of the study. |

| Result | Type | Description |
|---|---|---|
| requested | integer | series the request covered |
| started | integer | downloads this call started |
| downloading | integer | downloads already running |
| complete | integer | series already on the local device |

### dicom:echo (since 5.0)

C-ECHO to a configured DICOM node or printer, with the TLS of its document: the readiness probe of an archive before a query, a retrieve or a send. The answer gives the round trip; a failure names what failed (an untrusted or expired certificate, no protocol in common, a closed port) instead of a generic connection error.

Usage: `dicom:echo [-h] [--json] [--aet=<aet>] [--fields=<names>] --node=<node> [--timeout=<seconds>]`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --aet | string |  | Calling AE title (default: weasis.aet, else the first calling node, else WEASIS_AE). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --node | string |  | The node: its id, its description or its AE title, from the DICOM nodes. |
| --timeout | integer | 10 | Connect and accept time-out (default: 10). |

### dicom:export (since 5.0)

Writes loaded studies or series to a folder, as the export page does: the DICOM files as they are or transcoded to --syntax, with a DICOMDIR (--dicomdir) or laid out for a disc (--cd), packed in a zip file (--format zip), or the images as JPEG, JPEG XL, PNG, TIFF or JPEG 2000 files. The files carry the identity of the patient: a remote caller needs the dicom.export policy of the instance, and a weasis:// link never exports. Returns the count and the size of what was written.

Usage: `dicom:export [-h] [--all] [--cd] [--dicomdir] [--force] [--json] [--fields=<names>] [--format=<export-format>] [--masking=<masking-profile-id>] --out=<output-path> [--quality=<n>] [--syntax=<transfer-syntax>] [--series=<series-uid>]... [--study=<study-uid>]...`

Needs: file write, export dicom

| Option | Type | Default | Description |
|---|---|---|---|
| --all | boolean |  | Export every loaded study. |
| --cd | boolean |  | Lay the files out for a disc: a DICOMDIR and a DICOM folder. |
| --dicomdir | boolean |  | Write a DICOMDIR at the root; the folders are then named by identifiers, not by the names of the patient and the study. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | With --syntax, transcode the files already compressed too (default: only the uncompressed ones). |
| --format | enum | dicom | dicom, zip (DICOM files with a DICOMDIR in a zip file), jpeg, jxl, png, tiff or jp2 (default: dicom). |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --masking | string |  | With an image format, identity masking profile applied to the folder names (default: none). |
| --out | output-path |  | The folder to write into, or the zip file with --format zip. |
| --quality | integer |  | Quality of a lossy compression, from 1 to 100 (default: 85). |
| --series | series-uid | [] | Series Instance UID, or series id, to export; may be repeated. |
| --study | study-uid | [] | Study Instance UID to export; may be repeated. |
| --syntax | string |  | Transfer syntax of the DICOM files written, by UID or by name such as JPEG2000_LOSSLESS (default: the one of each file). |

| Result | Type | Description |
|---|---|---|
| out | string | the folder or the zip file written |
| format | string | the format written |
| series | integer | series exported |
| files | integer | files written under the folder, the DICOMDIR included |
| size | integer | their total size in bytes |
| dicomdir | boolean | whether a DICOMDIR was written |
| syntax | string | the transfer syntax asked for, by UID |
| syntaxes | array | the transfer syntaxes of the files written, by UID: the writer keeps a file it cannot transcode as it is |
| otherSyntaxes | object | with --syntax, the files written in another transfer syntax, by UID: already compressed without --force, or a structure the codec cannot write |
| markedLossy | integer | the files marked lossy (0028,2110) in a syntax that is not lossy: their pixels changed while converted to RGB |
| skipped | integer | the instances not written because their pixels are on their server only: the levels of a slide read as it is shown; absent when there is none |

### dicom:info (since 5.0)

Technical description of a series: modality, anatomy (the coded region, its groups and the Body Part Examined it stands for), image count, geometry and pixel spacing. Identifiers follow the identity policy.

Usage: `dicom:info [-h] [--json] [--fields=<names>] (--series=<series-uid> | --view=<view-id>)`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | Series Instance UID (or series id) from 'dicom:list'. |
| --view | view-id |  | View id from 'workspace:list'; its selected pane gives the series. |

### dicom:interest (since 5.0)

Images of interest of the loaded series: those a key object selection, an annotated presentation state or a segmentation points at, and those drawn on in Weasis, with their sources. Filter by study or by series.

Usage: `dicom:interest [-h] [--images] [--json] [--fields=<names>] [--series=<series-uid>] [--study=<study-uid>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --images | boolean |  | Also list the SOP Instance UIDs of the images of interest. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | Series Instance UID (or series id) from 'dicom:list': this series only. |
| --study | study-uid |  | Study Instance UID from 'dicom:list'; default: every loaded study. |

### dicom:list (since 5.0)

Patients, studies and series loaded in the explorer, as JSON, in the order the explorer shows them. Identifiers follow the identity policy; UIDs are the handles for the other verbs.

Usage: `dicom:list [-h] [--json] [--after=<n>] [--anatomy=<anatomy>] [--fields=<names>] [--limit=<n>]`

Produces: `patient-handle`, `study-uid`, `series-uid`

| Option | Type | Default | Description |
|---|---|---|---|
| --after | integer |  | Skip the first n entries, as the previous answer's 'next' says. (since 5.0) |
| --anatomy | string |  | Keep the series of this anatomy: a region group (CHEST, HEAD, SPINE...), a coded value (SCT:816094009) or a Body Part Examined term (THORAX); a study or a patient without such a series is left out. (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --limit | integer |  | At most this many entries (default: all of them). (since 5.0) |

| Result | Type | Description |
|---|---|---|
| patients | array | the loaded patients |
| patients[].patientID | patient-handle | the patient handle, masked for a remote caller |
| patients[].patientName | string | Patient's Name, masked |
| patients[].patientBirthDate | string | Patient's Birth Date, ISO 8601, masked |
| patients[].patientSex | string | Patient's Sex |
| patients[].studies | array | the studies of the patient |
| patients[].studies[].studyInstanceUID | study-uid | the study handle |
| patients[].studies[].studyDate | string | Study Date, ISO 8601 |
| patients[].studies[].studyTime | string | Study Time, ISO 8601 |
| patients[].studies[].studyDescription | string | Study Description |
| patients[].studies[].accessionNumber | string | Accession Number, masked |
| patients[].studies[].studyID | string | Study ID, masked |
| patients[].studies[].series | array | the series of the study |
| patients[].studies[].series[].id | series-uid | the series handle; the UID, or the UID with a suffix for a split series |
| patients[].studies[].series[].seriesInstanceUID | series-uid | Series Instance UID |
| patients[].studies[].series[].seriesNumber | integer | Series Number |
| patients[].studies[].series[].modality | string | Modality |
| patients[].studies[].series[].seriesDescription | string | Series Description |
| patients[].studies[].series[].imageCount | integer | images loaded |
| patients[].studies[].series[].downloadState | string | complete, pending (not started or stopped), downloading or incomplete (ended without some images) |
| patients[].studies[].series[].downloadReason | string | why the download ended without some images, when the transfer told it |
| patients[].studies[].series[].provenance | object | where the series comes from, when it was derived |
| total | integer | patients before the window |
| truncated | boolean | true when the window cut the list |
| next | integer | offset of the next window, when truncated |

### dicom:load

Loads DICOM files from local paths, URLs, manifests, ZIP archives or the portable directories, and returns what was queued and how far the loading went.

Usage: `dicom:load [-h] [--json] [--portable] [--wait[=<wait-level>]] [--download=<download-strategy>] [--fields=<names>] [--timeout=<seconds>] [--manifest=<remote-url>]... [--manifest-gzip=<data>]... [--path=<input-path>]... [--url=<remote-url>]... [--zip=<remote-url>]...`

Needs: file read, network read

| Option | Type | Default | Description |
|---|---|---|---|
| --download | enum |  | Series downloaded without being asked for: all, protocol-then-rest (the series the hanging protocol shows, then the others), protocol (only those; the others when they are opened or by 'dicom:download') or none (default: the setting of the user, else what the manifest names). (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --manifest | remote-url | [] | An XML manifest (WADO). (since 5.0) |
| --manifest-gzip | string | [] | An XML manifest encoded as GZIP then Base64. (since 5.0) |
| --path | input-path | [] | A DICOM file, a DICOMDIR or a directory (recursive). (since 5.0) |
| --portable | boolean |  | The DICOM directories configured next to the executable. |
| --timeout | integer | 600 | Give up waiting after this long (default: 600). (since 5.0) |
| --url | remote-url | [] | A DICOM file URL. (since 5.0) |
| --wait | enum | none | Answer when the loading reaches this point: none, first-series or all (default: none, or all when the option carries no value). (since 5.0) |
| --zip | remote-url | [] | A ZIP archive of DICOM files. |

### dicom:load-dicomweb

Loads DICOM studies through a DICOMweb service (QIDO/WADO-RS) and returns what was queued and how far the loading went.

Usage: `dicom:load-dicomweb [-h] [--json] [--show-whole-study] [--wait[=<wait-level>]] [--accept-ext=<ext>] [--auth-uid=<auth-uid>] [--download=<download-strategy>] [--fields=<names>] [--oidc-issuer=<issuer>] [--oidc-user=<login>] [--query-ext=<ext>] [--retrieve-ext=<ext>] [--timeout=<seconds>] [--url=<remote-url>] [-H=<header>]... [--query-header=<header>]... [--request=<query>]... [--retrieve-header=<header>]...`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --accept-ext | string | transfer-syntax=* | Parameters of the multipart/related Accept header (default: transfer-syntax=*). |
| --auth-uid | string |  | UID of the Weasis authentication method. |
| --download | enum |  | Series downloaded without being asked for: all, protocol-then-rest (the series the hanging protocol shows, then the others), protocol (only those; the others when they are opened or by 'dicom:download') or none (default: the setting of the user, else what the manifest names). (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| -H, --header | string | [] | Custom header for every request. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --oidc-issuer | string |  | Issuer identifier of the OpenID Connect authentication request. (since 5.0) |
| --oidc-user | string |  | Login hint of the end user (OpenID Connect). (since 5.0) |
| --query-ext | string |  | Additional query URL parameters (QIDO). |
| --query-header | string | [] | Custom header for the query requests (QIDO). |
| --request | string | [] | Query parameters of the URL, see weasis-pacs-connector. |
| --retrieve-ext | string |  | Additional retrieve URL parameters (WADO). |
| --retrieve-header | string | [] | Custom header for the retrieve requests (WADO). |
| --show-whole-study | boolean |  | When downloading a series, list the other series of the study, ready for download. |
| --timeout | integer | 600 | Give up waiting after this long (default: 600). (since 5.0) |
| --url | remote-url |  | URL of the DICOMweb service. |
| --wait | enum | none | Answer when the loading reaches this point: none, first-series or all (default: none, or all when the option carries no value). (since 5.0) |

### dicom:objects (since 5.0)

Non-image objects of the loaded studies (key object selections, presentation states, segmentations, RT objects): kind, label, date, creator and the series they reference. Filter by study, by referenced series or by kind. Labels follow the identity policy.

Usage: `dicom:objects [-h] [--json] [--fields=<names>] [--series=<series-uid>] [--study=<study-uid>] [--type=<kind>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | Series Instance UID (or series id) from 'dicom:list': only the objects that reference this series. |
| --study | study-uid |  | Study Instance UID from 'dicom:list'; default: every loaded study. |
| --type | string |  | Only this kind: ko, rejection, pr, seg, rtstruct, rtplan, rtdose, other. |

### dicom:open (since 5.0)

Opens a series: in the view given by --view, and in its pane given by --pane, in a new view of the type given by --viewer-type, or in the default viewer of its type. Returns the view id and what the viewer decided while opening (e.g. 'rectified', 'warnings'); the client option -y answers its questions instead of showing them.

Usage: `dicom:open [-h] [--interest] [--json] [--wait[=<wait-level>]] [--fields=<names>] [--object=<sop-uid>] [--pane=<pane-index>] [--series=<series-uid>] [--view=<view-id> | --viewer-type=<viewer-type>]`

Produces: `view-id`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --interest | boolean |  | Show the images of interest only (referenced by a KO, an annotated PR or a SEG, or drawn on); the whole series when it has none. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --object | string |  | SOP Instance UID of a key object selection, a presentation state, a segmentation or an RT object from 'dicom:objects': opens what it refers to (the key images, the referenced series with that presentation state, the referenced series with its tool). One of --series and --object. (since 5.0) |
| --pane | pane-index |  | Pane of --view that receives the series, from 1 (default: the selected one). (since 5.0) |
| --series | series-uid |  | Series Instance UID (or series id) from 'dicom:list'. |
| --view | view-id |  | View id from 'workspace:list' that receives the series. |
| --viewer-type | string |  | Opens a new view of this type, by id from 'dicom:info' (e.g. 'mpr'), or by the name the interface shows. (since 5.0) |
| --wait | enum | none | Answer once the viewer has finished building its content, e.g. the MPR volume: none or all, since a viewer builds in one step (default: none, or all when the option carries no value). |

| Result | Type | Description |
|---|---|---|
| target | object | the view and pane the command resolved |
| target.view | view-id | the view |
| target.pane | pane-index | the pane in its grid |
| target.viewerType | string | the viewer type id |
| target.series | series-uid | the series the pane shows |
| target.image | image-index | the image shown, from 1 |
| target.imageCount | integer | images of the series |
| ready | boolean | true once the view finished building its content, with --wait |
| warnings | array | what the view decided while opening, with -y |
| external | string | for a document handed to an application of the system: 'opened', or 'refused' when weasis.external.open keeps it inside |

### dicom:priors (since 5.0)

Lists the older studies of the patient of a loaded study, as the archive the study came from tells them: the DICOM node it was retrieved from (C-FIND at the study level, by Patient ID) or its DICOMweb service (QIDO-RS). Only the studies that share a modality with the loaded one, unless --all. 'wanted' marks the ones a prior image set of the hanging protocol of the study takes when no loaded study fills it; they are loaded by themselves under the setting weasis.hp.priors=ARCHIVE, else with 'dicom:retrieve --background' or 'dicom:load-dicomweb'. A remote caller needs the network.read policy of the instance. The identity of the patient is not returned and the descriptions follow the masking policy.

Usage: `dicom:priors [-h] [--all] [--json] [--fields=<names>] [--node=<node>] --study=<study-uid>`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --all | boolean |  | Also the studies that share no modality. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --node | string |  | The DICOM node to ask: its id, its description or its AE title (default: the archive the study was loaded from). |
| --study | study-uid |  | Study Instance UID of the loaded study. |

| Result | Type | Description |
|---|---|---|
| source | object | the archive asked: kind (node, dicomweb), name |
| protocol | string | the hanging protocol the study opens with, absent when none applies |
| priors | array | the older studies, most recent first: studyInstanceUID, rank, studyDate, studyTime, studyDescription, modalities, series, instances (what the archive returns of them), loaded, wanted |

### dicom:retrieve (since 5.0)

Retrieves a study, or one of its series, from a configured DICOM node with a C-GET and loads it in the explorer. The node is named as for 'dicom:echo'; a remote caller needs the network.read policy of the instance. Returns how many files came and whether the archive sent them all ('complete'; what came is loaded even so, with the message of the archive), then what the load reports, as 'dicom:load' does.

Usage: `dicom:retrieve [-h] [--background] [--json] [--wait[=<wait-level>]] [--aet=<aet>] [--connect-timeout=<seconds>] [--fields=<names>] --node=<node> [--series=<series-uid>] --study=<study-uid> [--timeout=<seconds>]`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --aet | string |  | Calling AE title (default: weasis.aet, else the first calling node, else WEASIS_AE). |
| --background | boolean |  | Load the study without opening a viewer nor changing the display: a prior of the study being read. (since 5.0) |
| --connect-timeout | integer | 10 | Connect and accept time-out of the association (default: 10). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --node | string |  | The archive: its id, its description or its AE title, from the DICOM nodes. |
| --series | series-uid |  | Series Instance UID, to retrieve this series only. |
| --study | study-uid |  | Study Instance UID to retrieve. |
| --timeout | integer | 600 | Give up waiting after this long (default: 600). (since 5.0) |
| --wait | enum | none | Answer when the loading reaches this point: none, first-series or all (default: none, or all when the option carries no value). (since 5.0) |

### dicom:send (since 5.0)

Stores loaded studies or series on a configured storage node (C-STORE, or STOW-RS for a DICOMweb node), as the send page does: the files as they are. With '--new', stores what was made in the session and no archive has yet: the key objects, and one presentation state for each series whose graphics are new, with the graphics of all its images; they are not new afterwards. The objects carry the identity of the patient: a remote caller needs the network.write policy of the instance, and a weasis:// link never sends. Returns how many files were stored and how many the node refused ('complete' tells whether it kept them all); a refused object stays new.

Usage: `dicom:send [-h] [--all] [--json] [--new] [--aet=<aet>] [--fields=<names>] [--node=<node>] [--timeout=<seconds>] [--series=<series-uid>]... [--study=<study-uid>]...`

Needs: network write, send dicom

| Option | Type | Default | Description |
|---|---|---|---|
| --aet | string |  | Calling AE title (default: weasis.aet, else the first calling node, else WEASIS_AE). |
| --all | boolean |  | Send every loaded study. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --new | boolean |  | Send the new objects of the patient of the selected viewer, instead of studies or series. (since 5.0) |
| --node | string |  | The storage node: its id, its description or its AE title, from the DICOM nodes (default: the node of weasis.send.default.node). |
| --series | series-uid | [] | Series Instance UID, or series id, to send; may be repeated. |
| --study | study-uid | [] | Study Instance UID to send; may be repeated. |
| --timeout | integer | 10 | Connect and accept time-out (default: 10). |

| Result | Type | Description |
|---|---|---|
| node | object | the node: id, description, and aet, host, port or, for DICOMweb, url |
| aet | string | the calling AE title used by a C-STORE |
| series | integer | series sent, 0 with --new |
| files | integer | files stored |
| failed | integer | files the node refused; they are still new |
| complete | boolean | whether the node stored every file sent |
| message | string | when not complete: what the node answered |
| size | integer | their total size in bytes, 0 with --new |

### dicom:tag (since 5.0)

Value of a DICOM attribute of an image of the series, by keyword or (gggg,eeee); of its objects (a waveform, a report) when the series holds no image. Identity attributes follow the identity policy; private tags are not exposed.

Usage: `dicom:tag [-h] [--json] [--fields=<names>] [--image=<image-index>] [--tag=<dicom-keyword>] (--series=<series-uid> | --view=<view-id>)`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --image | image-index | 1 | Image index in the series, from 1 (default: 1); the object index when the series holds no image. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | Series Instance UID (or series id) from 'dicom:list'. |
| --tag | string |  | DICOM keyword (e.g. SliceLocation) or hexadecimal tag (gggg,eeee). (since 5.0) |
| --view | view-id |  | View id from 'workspace:list'; its selected pane gives the series. |

### dicom:unload

Takes patients, studies or series out of the explorer and returns what was unloaded. Every handle is resolved first: an unknown one unloads nothing. A patient is named by the identifier 'dicom:list' returned, which is the masked one under a masking policy.

Usage: `dicom:unload [-h] [--all] [--json] [--fields=<names>] [--patient=<patient-handle>]... [--series=<series-uid>]... [--study=<study-uid>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --all | boolean |  | Unload every patient. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --patient | patient-handle | [] | Patient identifier to unload, as 'dicom:list' returns it. |
| --series | series-uid | [] | Series Instance UID, or series id, to unload. |
| --study | study-uid | [] | Study Instance UID to unload. |

### dicom:variation (since 5.0)

What changes inside a series: how many attributes are the same in every image, those that vary with their values, and the images that depart from nearly all the others on an attribute.

Usage: `dicom:variation [-h] [--all] [--json] [--fields=<names>] --series=<series-uid>`

| Option | Type | Default | Description |
|---|---|---|---|
| --all | boolean |  | Lists the expected variations too. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | Series Instance UID (or series id) from 'dicom:list'. |

| Result | Type | Description |
|---|---|---|
| target | object | the series |
| constant | integer | attributes with one value in all the images |
| varying | array | attributes with several values, with min, max and step |
| odd | array | attributes nearly all the images agree on, with the other images |
| odd[].images | array | the odd images, from 1 |
| unread | integer | images whose header cannot be read |
| folded | object | differences not listed, counted by class (identifier, date-time, private...) |
| hiddenByIdentityPolicy | integer | attributes the identity policy hides, equal or not |

### Events of dicom:

| Event | Since | Payload | Description |
|---|---|---|---|
| `dicom:loading.progress` (coalesced) | 5.0 | series: series-uid, images: integer | Images arrived in a series; one event per series per tick. |
| `dicom:loading.started` | 5.0 | source: string, series: series-uid, studyInstanceUID: study-uid, patientID: patient-handle, issuerOfPatientID: string | A load, download or export task started. |
| `dicom:loading.stopped` | 5.0 | source: string, series: series-uid, studyInstanceUID: study-uid, patientID: patient-handle, issuerOfPatientID: string, canceled: boolean | A load, download or export task ended. |
| `dicom:object.added` | 5.0 | type: string, sopInstanceUID: string, seriesInstanceUID: series-uid, provenanceKind: string, provenanceSource: string | A non-image object (KO, PR, SR, SEG, RT) is available. |
| `dicom:patient.added` | 5.0 | patientID: patient-handle, patientName: string, patientBirthDate: string | A patient entered the explorer. |
| `dicom:patient.removed` | 5.0 | patientID: patient-handle | A patient and everything under it left the explorer. |
| `dicom:series.added` | 5.0 | id: series-uid, seriesInstanceUID: series-uid, studyInstanceUID: study-uid, modality: string, seriesDescription: string, imageCount: integer | A series entered the explorer; its images may still be loading. |
| `dicom:series.removed` | 5.0 | id: series-uid, studyInstanceUID: study-uid | A series left the explorer. |
| `dicom:study.added` | 5.0 | studyInstanceUID: study-uid, patientID: patient-handle, studyDate: string, studyDescription: string, accessionNumber: string | A study entered the explorer. |
| `dicom:study.closed` | 5.0 | studyInstanceUID: study-uid | No pane of any viewer shows this study anymore. |
| `dicom:study.opened` | 5.0 | studyInstanceUID: study-uid, view: string, series: series-uid, patientID: patient-handle, issuerOfPatientID: string, patientName: string | A first pane shows a series of this study, or a document of it (PDF, video) was handed to an application of the system. |
| `dicom:study.removed` | 5.0 | studyInstanceUID: study-uid | A study and its series left the explorer. |


## events

The events this instance publishes: the catalog, the recent ones, and the subscribers. 'weasis-cli events' streams them live.

### events:list (since 5.0)

The events this instance may publish, by namespace, with the fields of their payload.

Usage: `events:list [-h] [--json] [--markdown] [--fields=<names>] [--namespace=<namespace>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --markdown | boolean |  | A Markdown table, for a reference page. (since 5.0) |
| --namespace | string |  | Only the events of this namespace. (since 5.0) |

### events:recent (since 5.0)

The last events the bus kept, oldest first: a poll for a caller that cannot hold a stream. Pass the 'lastSeq' of the previous answer as --since to read only what is new.

Usage: `events:recent [-h] [--json] [--fields=<names>] [--filter=<event-glob>] [--last=<n>] [--since=<seq>] [--where=<key=value>]...`

Needs: events

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --filter | string |  | Event names to keep, with '*' as a wildcard: 'dicom:*,workspace:view.*'. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --last | integer | 50 | At most this many events, the newest ones (default: 50). (since 5.0) |
| --since | integer | 0 | Only the events after this sequence number. (since 5.0) |
| --where | string | [] | A payload value an event must carry; repeatable. (since 5.0) |

### events:subscribers (since 5.0)

The active subscriptions: id, owner, filter, delivery, dropped events, and whether the owner component is gone (dangling).

Usage: `events:subscribers [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |


## explorer

The explorer panel: its filter facets, its selection and what it shows. 'dicom:' reads the data, 'explorer:' the view of it.

### explorer:facets (since 5.0)

The values the series filter can take for the selected patient, with the number of its series each value keeps: studies, modalities, kinds of objects referencing the series, sources of images of interest, download states. A value counts the series that pass the other facets of the current filter, 0 when none does; 'total' ignores the filter. The menu of the filter button shows the same; lets an agent choose a filter before 'explorer:filter'.

Usage: `explorer:facets [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### explorer:filter (since 5.0)

Sets the facets of the series filter of the DICOM explorer, combined with AND: text, study, modalities, kinds of objects referencing the series, download state. Without option, prints the current filter. Returns the filter and how many series of the selected patient pass it.

Usage: `explorer:filter [-h] [--clear] [--json] [--fields=<names>] [--text=<text>] [--interest=<interest-source>[,<interest-source>...]]... [--modality=<modality>[,<modality>...]]... [--objects=<kind>[,<kind>...]]... [--state=<download-state>[, <download-state>...]]... [--study=<study-uid>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --clear | boolean |  | Clears every facet first. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --interest | string | [] | Keep the series with images of interest: any, or pointed at by one of ko, graphics, pr, seg (repeatable, or comma-separated). |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --modality | string | [] | Modalities to keep (repeatable, or comma-separated). |
| --objects | string | [] | Keep the series referenced by an object of one of these kinds: ko, pr, seg, rtstruct, rtplan, rtdose, rejection, other (repeatable, or comma-separated). |
| --state | string | [] | Download states to keep: complete, pending, downloading, incomplete. |
| --study | study-uid | [] | Study Instance UID from 'dicom:list': only its series; repeatable, as a selection on the timeline strip. |
| --text | string |  | Words to find, in any order, in the series and study attributes, the study date (as 2024-03-15 or as shown), the anatomy and its region group. |

### explorer:mode (since 5.0)

Sets how the DICOM explorer draws the selected patient: 'cards' (a card per series), 'studies' (a card per study), 'list' (one row per series and per object, studies as group rows) or 'preview' (the selected series in a large picture). Without argument, prints the current mode.

Usage: `explorer:mode [-h] [--json] [--fields=<names>] [<explorer-mode>]`

| Parameter | Type | Description |
|---|---|---|
| <explorer-mode> | string | list, cards, studies, preview, or auto (forget the choice, back to the default mode). The former 'thumbnails' is read as 'cards', 'compare' as 'studies'. |

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### explorer:reveal (since 5.0)

Scrolls the DICOM explorer to a series and selects it, as a reader pointing at it: selects its patient, unfolds its study in the compact list and brings its thumbnail or row into view. Reports 'visible': false when the filter hides it (the filter is not changed).

Usage: `explorer:reveal [-h] [--json] [--fields=<names>] --series=<series-uid>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | Series Instance UID (or series id) from 'dicom:list'. |

### explorer:select (since 5.0)

Selects series in the DICOM explorer (and the patient they belong to), as a click would; the next 'dicom:open' without --series opens them. With --object, focuses a key object, presentation state, segmentation or RT object instead: the series it references are framed and the study content panel shows it. Returns the state.

Usage: `explorer:select [-h] [--json] [--fields=<names>] [--object=<sop-uid>] [--series=<series-uid>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --object | string |  | SOP Instance UID of an object from 'dicom:objects', to focus instead. (since 5.0) |
| --series | series-uid | [] | Series Instance UID (or series id) from 'dicom:list'; repeatable. |

### explorer:state (since 5.0)

What the DICOM explorer shows: the selected patient, the filter and its counts, the studies with their series (visible or filtered out, download state, selected) and their non-image objects. Identifiers follow the identity policy.

Usage: `explorer:state [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |


## fhir

FHIR imaging: find the studies of a FHIR server (ImagingStudy) and open them from the configured DICOMweb archive, read the SMART configuration of a server, and share the opened study with a FHIRcast hub. Servers come from fhirNodes.json.

### fhir:cast (since 5.1)

The state of the FHIRcast session.

Usage: `fhir:cast [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| active | boolean | a session is running |
| server | string | id of the FHIR server of the session |
| hub | string | host of the hub |
| state | string | connecting, connected, failed or stopped |
| publish | boolean | the studies opened here are sent |
| follow | boolean | the studies opened elsewhere open here |
| sent | integer | events sent |
| received | integer | events applied |
| withheld | integer | events not sent (de-identified display) |
| error | string | the last failure |

### fhir:cast-connect (since 5.1)

Starts the FHIRcast session of a server, replacing the running one: the studies opened and closed here are sent to its hub (publish) and the study another application opens is opened here (follow), as its entry of fhirNodes.json says. Nothing is sent while the de-identified display is on.

Usage: `fhir:cast-connect [-h] [--json] [--fields=<names>] --server=<server-id> [--topic=<text>]`

Needs: network write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --server | string |  | Id of the FHIR server, from 'fhir:nodes'. |
| --topic | string |  | Topic to join (default: the one of the entry). |

| Result | Type | Description |
|---|---|---|
| active | boolean | a session is running |
| server | string | id of the FHIR server of the session |
| hub | string | host of the hub |
| state | string | connecting, connected, failed or stopped |
| publish | boolean | the studies opened here are sent |
| follow | boolean | the studies opened elsewhere open here |
| sent | integer | events sent |
| received | integer | events applied |
| withheld | integer | events not sent (de-identified display) |
| error | string | the last failure |

### fhir:cast-disconnect (since 5.1)

Stops the FHIRcast session.

Usage: `fhir:cast-disconnect [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| active | boolean | a session is running |
| server | string | id of the FHIR server of the session |
| hub | string | host of the hub |
| state | string | connecting, connected, failed or stopped |
| publish | boolean | the studies opened here are sent |
| follow | boolean | the studies opened elsewhere open here |
| sent | integer | events sent |
| received | integer | events applied |
| withheld | integer | events not sent (de-identified display) |
| error | string | the last failure |

### fhir:cast-follow (since 5.1)

Joins a topic of the FHIRcast hub of a server to follow it only, replacing the running session: the study another application opens is opened here, and nothing is sent to the hub. The entry of fhirNodes.json must allow follow. A weasis:// link may call it, to hand over the topic of a launch.

Usage: `fhir:cast-follow [-h] [--json] [--fields=<names>] --server=<server-id> --topic=<text>`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --server | string |  | Id of the FHIR server, from 'fhir:nodes'. |
| --topic | string |  | Topic to join. |

| Result | Type | Description |
|---|---|---|
| active | boolean | a session is running |
| server | string | id of the FHIR server of the session |
| hub | string | host of the hub |
| state | string | connecting, connected, failed or stopped |
| publish | boolean | the studies opened here are sent |
| follow | boolean | the studies opened elsewhere open here |
| sent | integer | events sent |
| received | integer | events applied |
| withheld | integer | events not sent (de-identified display) |
| error | string | the last failure |

### fhir:nodes (since 5.1)

The FHIR servers of fhirNodes.json, with their archive and FHIRcast hub.

Usage: `fhir:nodes [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| nodes | object[] | one entry per server |
| nodes[].id | string | id of the server |
| nodes[].url | string | base URL |
| nodes[].enabled | boolean | usable by the verbs |
| nodes[].authenticated | boolean | has an authentication method |
| nodes[].archive | string | id of its DICOMweb node |
| nodes[].cast | object | hubUrl, topic, publish, follow, closeStudies, auto |

### fhir:open (since 5.1)

Finds studies on a FHIR server as 'fhir:search' does and loads them from the configured DICOMweb archive, where they open as any loaded study. The address an ImagingStudy gives only selects a configured archive: a study whose endpoints are under none is not loaded.

Usage: `fhir:open [-h] [--json] [--accession=<accession>] [--fields=<names>] [--identifier=<text>] [--imaging-study=<id>] [--limit=<count>] [--patient=<patient-id>] --server=<server-id> [--study=<study-uid>]`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --accession | string |  | Accession number of the study. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --identifier | string |  | Patient identifier whose studies are wanted: system\|value, or a value. |
| --imaging-study | string |  | Logical id of an ImagingStudy resource. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --limit | integer | 5 | Most studies loaded, the most recent first (default: 5). |
| --patient | string |  | Logical id of the Patient resource whose studies are wanted. |
| --server | string |  | Id of the FHIR server, from 'fhir:nodes'. |
| --study | string |  | Study Instance UID. |

| Result | Type | Description |
|---|---|---|
| server | string | id of the FHIR server |
| studies | object[] | one entry per study, most recent first |
| studies[].study | string | Study Instance UID |
| studies[].imagingStudy | string | id of the resource |
| studies[].located | string | endpoint (an endpoint of the study is a configured archive), archive (the archive of the server entry), not-configured (its endpoints are under no configured archive), no-endpoint |
| studies[].archive | string | id of the DICOMweb node |
| studies[].loading | boolean | the study is being loaded |

### fhir:patients (since 5.1)

The patients of a FHIR server (Patient) for a part of a name, an identifier or a birth date; the id of a patient is what 'fhir:search --patient' takes. A remote caller gets the ids only, without names, birth dates or identifiers.

Usage: `fhir:patients [-h] [--json] [--birthdate=<date>] [--fields=<names>] [--identifier=<text>] [--name=<text>] --server=<server-id>`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --birthdate | string |  | Birth date: yyyy, yyyy-MM or yyyy-MM-dd. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --identifier | string |  | Patient identifier: system\|value, or a value. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --name | string |  | A part of the name. |
| --server | string |  | Id of the FHIR server, from 'fhir:nodes'. |

| Result | Type | Description |
|---|---|---|
| server | string | id of the FHIR server |
| patients | object[] | one entry per patient |
| patients[].patient | string | logical id of the resource |
| patients[].name | string | name (local caller only) |
| patients[].birthDate | string | birth date (local caller only) |
| patients[].gender | string | gender code (local caller only) |
| patients[].identifiers | array | identifier values (local caller only) |

### fhir:search (since 5.1)

The studies of a FHIR server (ImagingStudy) for a patient, an accession number or a Study Instance UID, each with the configured DICOMweb archive holding its images. Loads nothing.

Usage: `fhir:search [-h] [--json] [--accession=<accession>] [--fields=<names>] [--identifier=<text>] [--imaging-study=<id>] [--patient=<patient-id>] --server=<server-id> [--study=<study-uid>]`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --accession | string |  | Accession number of the study. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --identifier | string |  | Patient identifier whose studies are wanted: system\|value, or a value. |
| --imaging-study | string |  | Logical id of an ImagingStudy resource. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --patient | string |  | Logical id of the Patient resource whose studies are wanted. |
| --server | string |  | Id of the FHIR server, from 'fhir:nodes'. |
| --study | string |  | Study Instance UID. |

| Result | Type | Description |
|---|---|---|
| server | string | id of the FHIR server |
| studies | object[] | one entry per study, most recent first |
| studies[].study | string | Study Instance UID |
| studies[].imagingStudy | string | id of the resource |
| studies[].located | string | endpoint (an endpoint of the study is a configured archive), archive (the archive of the server entry), not-configured (its endpoints are under no configured archive), no-endpoint |
| studies[].archive | string | id of the DICOMweb node |

### fhir:smart (since 5.1)

The SMART App Launch configuration a FHIR server publishes (.well-known/smart-configuration), and whether the authentication method of its entry uses those endpoints. Changes nothing.

Usage: `fhir:smart [-h] [--json] [--fields=<names>] --server=<server-id>`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --server | string |  | Id of the FHIR server, from 'fhir:nodes'. |

| Result | Type | Description |
|---|---|---|
| server | string | id of the FHIR server |
| authorizationEndpoint | string | where the user signs in |
| tokenEndpoint | string | where the code is exchanged |
| pkce | boolean | S256 code challenge supported |
| standalone | boolean | standalone launch supported |
| publicClient | boolean | clients without a secret accepted |
| capabilities | array | the capabilities the server lists |
| configured | boolean | the authentication method of the entry uses these two endpoints |

### Events of fhir:

| Event | Since | Payload | Description |
|---|---|---|---|
| `fhir:cast.received` | 5.1 | event: string, studyInstanceUID: string, hub: string | A context event of the FHIRcast hub was applied. |
| `fhir:cast.sent` | 5.1 | event: string, studyInstanceUID: string, hub: string | A context event was sent to the FHIRcast hub. |


## guide

Captions for the person at the screen: a text in the guide bar, or a callout next to the pane, the tool, the toolbar or the action it points at, which is outlined. A caption is plain text in a frame of its own, so it is never taken for a message of the application. In a guided run ('script:run --guided') each caption holds the script until the person goes on. A place inside the image is pointed at with 'view2d:annotate'.

### guide:answer (since 5.0)

Presses a button of the guide bar, as the person at the screen would, for a presenter who paces a guided run from another device: next goes on (or skips a wait), restart plays the section again, show plays the demonstration of a section whose check failed, a number answers the question on screen, stop ends the run, close removes the bar of a run that has ended. Refused when the bar does not offer that choice now, see 'guide:info'.

Usage: `guide:answer [-h] [--json] [--fields=<names>] <choice>`

| Parameter | Type | Description |
|---|---|---|
| <choice> | string | next, restart, show (the demonstration, after a failed check), stop, close, or the number of a choice of the question on screen. |

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| state | string | none (no guided run), working, hold, turn (the person acts), ask (a question is on screen), failed or finished |
| script | string | file name of the guided script |
| section | integer | index of the section being played, from 1 |
| sections | integer | number of sections of the script |
| title | string | title of the section being played |
| text | string | the text of the bar |
| choices | string[] | what guide:answer takes now |

### guide:ask (since 5.0)

Asks the person a question in the bar of a guided run, with one button per choice, and returns the choice pressed: a step of a quiz, whose answer a script keeps in a variable and checks with @expect. It waits until the person answers or stops the run. Refused when no guided run is on screen.

Usage: `guide:ask [-h] [--json] [--fields=<names>] --text=<text> [--title=<text>] --choice=<text> [--choice=<text>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --choice | string |  | A possible answer, 60 characters at most; given two to six times. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --text | string |  | The question, plain text, 500 characters at most. |
| --title | string |  | A short line in bold above the question. |

| Result | Type | Description |
|---|---|---|
| answer | integer | index of the choice pressed, from 1; 0 when the person stopped the run |
| text | string | the choice pressed, empty when none |

### guide:clear (since 5.0)

Removes the caption on screen and the outline of its target; the bar of a guided run stays.

Usage: `guide:clear [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### guide:info (since 5.0)

Describes the guide bar of the guided run on screen: the section being played, whether the run holds, waits for the person or has ended, and the choices its buttons offer now.

Usage: `guide:info [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| state | string | none (no guided run), working, hold, turn (the person acts), ask (a question is on screen), failed or finished |
| script | string | file name of the guided script |
| section | integer | index of the section being played, from 1 |
| sections | integer | number of sections of the script |
| title | string | title of the section being played |
| text | string | the text of the bar |
| choices | string[] | what guide:answer takes now |

### guide:lessons (since 5.0)

Lists the lessons that 'guide:run' starts by name: the guided scripts packaged with Weasis, those of the site (config/guides of its resources package) and those of the user (guides of the settings folder). A lesson of the site replaces the packaged one of its name, and one of the user replaces both.

Usage: `guide:lessons [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| lessons | array | the lessons, one per name |
| lessons[].name | string | what guide:run --lesson takes |
| lessons[].title | string | the first comment line of the script |
| lessons[].source | string | packaged, site or user |
| lessons[].topic | string | the topic the lesson is listed under, empty when it names none |
| lessons[].tool | string | the tool panel the lesson is about, empty when it names none |

### guide:result (since 5.0)

Returns how the last quiz that ended in this instance went: the script, the mode, the score, and each checked section with its outcome and the answers given to its questions. It says nothing of who played it and nothing of the images. The person saves the same document from the guide bar when the quiz ends.

Usage: `guide:result [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| kind | string | weasis-quiz-result |
| version | integer | the version of this document |
| script | string | the file name of the script |
| mode | string | learning or assessment |
| started | string | when the run began, ISO 8601 |
| ended | string | when it ended, ISO 8601 |
| weasis | string | the version of Weasis |
| score | object | the count of sections by outcome |
| score.firstTry | integer | passed with no failed check |
| score.helped | integer | passed after a failed check |
| score.shown | integer | the demonstration was played |
| score.notDone | integer | left without passing |
| sections | array | the checked sections, in order |
| sections[].section | integer | the section, from 1 |
| sections[].title | string | its title |
| sections[].outcome | string | first-try, helped, shown or not-done |
| sections[].failures | integer | the checks that failed in it |
| sections[].answers | array | the answers given to its questions |

### guide:run (since 5.0)

Starts a lesson of 'guide:lessons' by its name, as a guided run that the person at the screen paces from the guide bar; the call answers at once. This is the one guide verb a weasis:// link may call: a link starts only a lesson packaged with Weasis or shipped by the site, never a file of the user, and the person is asked first on a card that says what the lesson is and where it comes from.

Usage: `guide:run [-h] [--assess] [--json] [--fields=<names>] --lesson=<lesson-name> [--pace=<pace>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --assess | boolean |  | Plays the lesson as an assessment: a failed check gets no hint, no second try and no demonstration, it is counted and the run goes on. The person is told so on the card before the run. (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --lesson | string |  | A name from 'lessons'. (since 5.0) |
| --pace | string |  | What ends the hold of a caption: manual, the person goes on (the default); auto, the reading time of the caption. (since 5.0) |

| Result | Type | Description |
|---|---|---|
| name | string | the lesson |
| title | string | the first comment line of the script |
| source | string | packaged, site or user |
| topic | string | the topic the lesson is listed under |
| tool | string | the tool panel the lesson is about |
| asked | boolean | true when the person is asked first, as for a link |

### guide:show (since 5.0)

Shows a caption, replacing the one on screen. When it points at something (--pane, --view, --tool, --toolbar, --action, or a place of the image with --at) the text is a callout next to it and that thing is outlined; without --text only the outline is drawn. --pointer and --to draw a pointer that shows where to press or what to drag; they move nothing and press nothing. What is not on screen cannot be pointed at: the code is not-visible. Returns at once: in a guided run the script is held after the verb, until the person goes on or, at the automatic pace, for --seconds.

Usage: `guide:show [-h] [--dim] [--json] [--open] [--pointer] [--pulse] [--action=<action-id>] [--at=<image-point>] [--fields=<names>] [--pane=<pane-index>] [--seconds=<s>] [--text=<text>] [--title=<text>] [--to=<image-point>] [--tool=<tool-id>] [--toolbar=<toolbar-id>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --action | string |  | Points at the button of this action, or at the menu that holds it, id from 'ui:actions'. |
| --at | image-point |  | Points at this place of the image of the pane: a ring that follows the image under a zoom, a pan or a scroll, with the callout next to it. |
| --dim | boolean |  | Darkens the rest of the window around what the caption points at. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --open | boolean |  | With --action, opens the menu down to the entry of the action, which is highlighted, instead of outlining the menu only. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --pointer | boolean |  | Draws a pointer that travels to what the caption points at, from what the caption before pointed at, and presses there. |
| --pulse | boolean |  | Animates the outline twice, for what is about to be pressed. |
| --seconds | number |  | How long the caption holds a guided run at the automatic pace, or stays on screen outside a run (default: a reading time from the length of the text; outside a run, until it is replaced or closed). 0 for a caption that does not hold. |
| --text | string |  | The caption, plain text, 500 characters at most. |
| --title | string |  | A short line in bold above the text. |
| --to | image-point |  | With --at, shows a drag from --at to this place of the image: a drawn pointer travels it three times with the button held, for a gesture the person is about to make. |
| --tool | string |  | Points at this tool panel, id from 'workspace:panel'. |
| --toolbar | string |  | Points at this toolbar, id from the state the 'ui' verbs return. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| shown | boolean | Whether the caption is on screen. |
| holds | boolean | Whether it holds a guided run. |
| readingMs | integer | How long it holds at the automatic pace, in milliseconds. |
| at | object | What it points at, when it points. |
| at.kind | string | pane, view, tool, toolbar or action |
| at.id | string | the id of what it points at |


## hp

Hanging protocols: the protocols of every layer, the plan the engine computes for a loaded study, its hanging on live viewers, the active hanging of a viewer, the validation of the protocols over a folder of studies, and what it takes to write one: the vocabulary, a draft, the check of a file and its import.

### hp:apply (since 5.0)

Hangs a protocol on a loaded study: computes its plan as 'match' does and opens the viewers of one reading step, the 2D cells in one viewer and each MPR or 3D cell in its own. A 2D viewer of the same patient is re-hung unless --new-tab. Returns the cells with the view ids they went to, so 'view2d:' verbs can address them. An MPR or 3D cell whose volume needs a rectification asks the user in a dialog and the command waits for the answer: run it with -y to accept.

Usage: `hp:apply [-h] [--json] [--new-tab] [--fields=<names>] [--protocol=<protocol-id>] [--protocols=<input-path>] [--screen=<screen-role>] [--step=<step>] [--study=<study-uid>]`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --new-tab | boolean |  | Opens new viewers instead of re-hanging the one of the same patient. |
| --protocol | string |  | Hangs this protocol from 'list' even when another one scores better. |
| --protocols | input-path |  | A JSON file of protocol entries used instead of the layers, to try a draft. |
| --screen | screen-role |  | Opens the viewers of the step in a viewer window on the screen of this role (control, viewer-1, viewer-2, color, portrait, see 'workspace:screens'). |
| --step | integer |  | The reading step to hang, from 1 (default: the first). |
| --study | study-uid |  | Study Instance UID from 'dicom:list'. |

### hp:compare (since 5.0)

Hangs a study against the priors you name: the protocol (the best comparison one, or --protocol) is matched on --current with --prior as its only priors, and its first step is hung. Every study must be loaded.

Usage: `hp:compare [-h] [--json] --current=<study-uid> [--fields=<names>] [--protocol=<protocol-id>] --prior=<study-uid> [--prior=<study-uid>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --current | study-uid |  | The current study, from 'dicom:list'. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --prior | study-uid |  | A prior study of the same patient; repeatable. |
| --protocol | string |  | Hangs this protocol from 'list' even when another one scores better. |

### hp:correct (since 5.0)

Puts another series of the study in a cell of the active hanging: the cell is re-hung with it, the correction is recorded with the rule that would have produced the choice, and --apply writes that rule into the protocol when it is a user one.

Usage: `hp:correct [-h] [--apply] [--json] --cell=<cell> [--fields=<names>] --series=<series-uid> [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --apply | boolean |  | Writes the proposed rule into the protocol (user protocols only). |
| --cell | integer |  | The cell to correct, from 1. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | string |  | Series Instance UID of the study, from 'dicom:list' or 'explain'. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### hp:corrections (since 5.0)

The correction log: what users put in the cells instead of what the protocols chose, with the rule each correction proposes; --stats gives the anonymous counts per protocol, cell, display set and proposed rule (no study or series), the figures an administrator or the Viewer Hub collects to see which rules fail most.

Usage: `hp:corrections [-h] [--json] [--stats] [--fields=<names>] [--protocol=<protocol-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --protocol | string |  | Only the corrections of this protocol. |
| --stats | boolean |  | The anonymous statistics instead of the log. |

### hp:delete (since 5.0)

Deletes a protocol of the user layer, one saved with 'save'; a built-in or site protocol cannot be deleted, only disabled.

Usage: `hp:delete [-h] [--json] [--fields=<names>] --id=<protocol-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --id | string |  | Protocol id from 'list'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### hp:draft (since 5.0)

Writes the entry of a new protocol from its reading steps: per --cells the labels of its cells, the same label naming the same image set wherever it appears and a label 'prior:<label>' an image set of the most recent prior, whose step is left out for a patient without one. The entry holds the DICOM part (image sets, display sets, scrolling groups, definitions) and one image set per label in the 'weasis' block, where the selectors and the display of each cell are then written by hand with the words of 'vocabulary'. Nothing is stored: check the file with 'validate --file', try it with 'match --protocols' and 'apply --protocols', store it with 'import'.

Usage: `hp:draft [-h] [--json] [--fields=<names>] [--id=<protocol-id>] --name=<text> [--out=<output-path>] --cells=<labels> [--cells=<labels>]... --modality=<modality> [--modality=<modality>]...`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --cells | string | [] | A reading step: the labels of its cells separated by commas, in reading order; repeatable, one per step. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --id | string |  | The entry id. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --modality | string | [] | A modality the protocol applies to (CT, MR...); repeatable. |
| --name | string |  | The protocol name; the id is derived from it unless --id. |
| --out | output-path |  | Writes the entry to this file, which 'import --file' reads. |

### hp:edit (since 5.0)

Opens the visual editor of the preferences on a protocol, or on a new one without --id: the reading steps as tabs, the cells of each step in their grid, the rule and the presentation of the selected cell, and what every cell shows of a loaded study. A built-in or site protocol opens read-only, to be duplicated there. The verb returns once the editor is asked for; the user saves or closes it. To write a protocol without the interface, use 'draft', 'validate --file' and 'import'.

Usage: `hp:edit [-h] [--json] [--fields=<names>] [--id=<protocol-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --id | string |  | Protocol id from 'list'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### hp:explain (since 5.0)

Why the cells of the active hanging show what they show: per cell the rules that selected the series, its score and the alternatives; the why of a hanging.

Usage: `hp:explain [-h] [--json] [--cell=<cell>] [--fields=<names>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --cell | integer |  | Only this cell, from 1. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| protocol | string | the protocol that hung the viewer |
| step | integer | its step, 1-based |
| reasons | array | why the protocol was chosen, one line each |
| cells | array | per cell: the series, the rules that selected it and the 'evidence' of each rule (feature, value, provenance), the alternatives |

### hp:export (since 5.0)

Writes a protocol of any layer to a file: its JSON entry, or with --dicom a DICOM Hanging Protocol Storage object (also when the file ends with .dcm). The Weasis extensions (feature selectors, viewer types, display by reference, UI profile) travel in a private block of the object, or are dropped with --plain for a reader that must not see them.

Usage: `hp:export [-h] [--dicom] [--json] [--plain] [--fields=<names>] --id=<protocol-id> --out=<output-path>`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --dicom | boolean |  | Writes a DICOM object instead of JSON. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --id | string |  | Protocol id from 'list'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | Target file. |
| --plain | boolean |  | Leaves the Weasis extensions out. |

### hp:feature (since 5.0)

Sets a derived feature of a loaded series by hand (role, orientation, anatomy, laterality, view, contrast, mrWeighting, ctKernel.family, temporal), as a USER value that outranks every header, table, classifier and heuristic; the next matching uses it. '--by agent' records the caller as 'agent:<origin>', so a correction of an agent stays distinguishable from the radiologist's. In memory for the series, until it is loaded again.

Usage: `hp:feature [-h] [--json] [--by=<who>] [--fields=<names>] --series=<series-uid> --set=<feature=value> [--set=<feature=value>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --by | string |  | 'user' (default) or 'agent': who states the value. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | string |  | Series Instance UID, from 'dicom:list' or 'features'. |
| --set | string |  | A feature and its value, repeatable: orientation=CORONAL, mrWeighting=T2. |

| Result | Type | Description |
|---|---|---|
| series | string | the series set |
| by | string | 'user' or 'agent:<origin>', the source recorded |
| features | object | the features after the change |
| provenance | object | the provenance of each derived feature |

### hp:features (since 5.0)

The series features the matching works on (modality, role, orientation, anatomy, laterality, view, contrast, MR weighting, CT kernel and family, thickness, spacing, temporal, images of interest...), per series of a loaded study or of a folder of studies: what a selector can test, and why a series matched or not.

Usage: `hp:features [-h] [--json] [--corpus=<input-path>] [--fields=<names>] [--study=<study-uid>]`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --corpus | input-path |  | A folder of DICOM studies read without a viewer, walked recursively. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --study | study-uid |  | Study Instance UID from 'dicom:list'. |

| Result | Type | Description |
|---|---|---|
| studies | array | per study: its series with 'features', the 'provenance' of each derived feature (kind, source, detail, confidence, version) and the 'contests' of the providers |

### hp:group (since 5.0)

Shows another reading step (presentation group) of the active hanging, or hangs another candidate protocol, on the same viewers.

Usage: `hp:group [-h] [--json] [--next] [--previous] [--fields=<names>] [--protocol=<protocol-id>] [--step=<step>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --next | boolean |  | The next step, the first one again after the last. |
| --previous | boolean |  | The previous step. |
| --protocol | string |  | Hangs this candidate of the study instead, from its first step. |
| --step | integer |  | The step to show, from 1. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### hp:import (since 5.0)

Reads a protocol file, a DICOM Hanging Protocol Storage object or a JSON entry (one, an array, or an object with 'protocols'), and stores the protocols in the user layer with their level; a protocol of the same id in the built-in or site layer is overridden by it. A JSON file is checked first as 'validate --file' does and refused when it has errors, unless --force; --dry-run stores nothing and returns the check with the loaded studies each protocol would apply to. An object without the Weasis private block imports with its DICOM selectors alone, with a warning.

Usage: `hp:import [-h] [--dry-run] [--force] [--json] [--fields=<names>] --file=<input-path> [--id=<protocol-id>]`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --dry-run | boolean |  | Checks and reports without storing; matches the loaded studies. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --file | input-path |  | Source file. |
| --force | boolean |  | Stores a JSON file although its check has errors. |
| --id | string |  | The id to store a single imported protocol under. |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### hp:list (since 5.0)

The protocols of every layer (built-in, site, user) with their level, whether they are enabled, and the number of image sets and display sets they declare.

Usage: `hp:list [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### hp:match (since 5.0)

The hanging plan of a loaded study: the protocols that apply, best first, and the plan of the best one (or of --protocol): per reading step the layout to hang and, per cell, the series chosen, how it matched, why, and the alternatives. The study is --study, else the one of the series selected in the explorer, else the only loaded one.

Usage: `hp:match [-h] [--json] [--fields=<names>] [--protocol=<protocol-id>] [--protocols=<input-path>] [--study=<study-uid>]`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --protocol | string |  | Plans this protocol from 'list' even when another one scores better. |
| --protocols | input-path |  | A JSON file of protocol entries matched instead of the layers, to try a draft. |
| --study | study-uid |  | Study Instance UID from 'dicom:list'. |

### hp:open (since 5.0)

Opens a study hung by a protocol, the reading workflow in one call: the best protocol (or --protocol) is matched on the study with its priors, the older loaded studies of the patient, or only the ones --prior names, and its first step is hung. The study and its priors must be loaded ('dicom:get' first); the selective download of the hung series is not there yet.

Usage: `hp:open [-h] [--json] [--new-tab] [--fields=<names>] [--protocol=<protocol-id>] [--study=<study-uid>] [--prior=<study-uid>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --new-tab | boolean |  | Opens new viewers instead of re-hanging the one of the same patient. |
| --prior | study-uid |  | A prior study to compare with; repeatable. Default: every loaded prior. |
| --protocol | string |  | Hangs this protocol from 'list' even when another one scores better. |
| --study | study-uid |  | Study Instance UID from 'dicom:list'. |

### hp:save (since 5.0)

Save as protocol: derives a user protocol from the display of a 2D viewer, per cell the smallest set of feature selectors that singles its series out among the study and the presentation of the cell (preset, color map, inversion, sort, tiling, synchronization), and stores it in the user layer; --dry-run only returns the rules and which loaded studies the protocol would apply to.

Usage: `hp:save [-h] [--dry-run] [--json] [--fields=<names>] [--id=<protocol-id>] --name=<text> [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --dry-run | boolean |  | Derives and reports without storing; matches the loaded studies. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --id | string |  | The entry id. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --name | string |  | The protocol name; the id is derived from it unless --id. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### hp:sets (since 5.0)

The hanging a viewer is part of: the protocol, the reading step shown of how many, the display sets with their view ids, the candidates of the study.

Usage: `hp:sets [-h] [--json] [--fields=<names>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### hp:show (since 5.0)

A protocol of the layers as its JSON entry: the DICOM part by keyword and the Weasis extensions (feature selectors, viewer types, display by reference).

Usage: `hp:show [-h] [--json] [--fields=<names>] --id=<protocol-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --id | string |  | Protocol id from 'list'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### hp:validate (since 5.0)

Runs the matching over a folder of studies without a viewer and reports, per protocol, how many studies it applies to and how its cells matched (exact, preferred, fallback, shared, empty) and, per study, the protocol chosen: the regression test of a protocol library. The protocols are those of every layer, or the entries of --protocols.

Usage: `hp:validate [-h] [--json] [--corpus=<input-path>] [--expected=<input-path>] [--fields=<names>] [--file=<input-path>] [--protocol=<protocol-id>] [--protocols=<input-path>]`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --corpus | input-path |  | A folder of DICOM studies, walked recursively. |
| --expected | input-path |  | A JSON file of expected hangings, {"studies": {"<study-uid>": {"protocol": <id>, "cells": {"1": <series-uid>}}}}: the report says per study whether the chosen protocol and the cells of its first step are the expected ones. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --file | input-path |  | A JSON file of protocol entries checked without any study, against 'vocabulary': members, features, usages and values that are not known (the reader would drop them without a word), image set numbers unique and referenced, one time-based item per set, grids the viewer offers. 'errors' counts what must be fixed, 'warnings' what is kept but has no effect: a member this version does not act on, a preset, color map or UI profile id this instance does not know. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --protocol | string |  | Only this protocol. |
| --protocols | input-path |  | A JSON file holding protocol entries (one, an array, or an object with a 'protocols' array) validated instead of the layers. |

### hp:vocabulary (since 5.0)

What the author of a protocol writes in the 'weasis' block of an entry: the features a selector tests, each with its type and the values it takes, the usages of a selector, and the members of an image set, a display set, its display, a derivation, a fusion, a projection and a loading strategy; 'grids' gives the grid of a step by its number of cells. 'validate --file' checks a protocol against the same tables; 'features' gives the values of the loaded series.

Usage: `hp:vocabulary [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |


## image

Loading and closing of plain images (non-DICOM) in the default viewer.

### image:compare (since 5.0)

Compares two image files pixel by pixel and returns how far apart they are: the number of pixels that differ, their share, and the largest and mean channel difference.

Usage: `image:compare [-h] [--distance] [--json] --a=<input-path> --b=<input-path> [--fields=<names>] [--mask=<input-path>] [--region=<image-rect>] [--tolerance=<n>] [--exclude=<image-rect>]...`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --a | input-path |  | First image. (since 5.0) |
| --b | input-path |  | Second image. (since 5.0) |
| --distance | boolean |  | Also answers 'distance': how far apart the two pictures are by each image hash (average, perceptual, blockMean, blockMeanOverlap, colorMoment, marrHildreth, radialVariance), 0 for the same content and growing with the difference. It judges a lossy picture, where a pixel count would fail; a small local defect can leave it at 0, so the pixel count stays the strict check. (since 5.0) |
| --exclude | image-rect |  | Leaves this rectangle out, such as a corner whose text changes with the date or the version; repeatable. (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --mask | input-path |  | A picture of the same size: only the pixels that are not black in it are compared. (since 5.0) |
| --region | image-rect |  | Compares inside this rectangle of the pictures only, in their pixels. (since 5.0) |
| --tolerance | integer | 0 | Channel difference below which two pixels count as equal, 0 to 255 (default: 0). (since 5.0) |

### image:list (since 5.0)

The groups and series of images opened in the default viewer, as JSON.

Usage: `image:list [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### image:load

Opens images from files or URLs and returns the series it opened.

Usage: `image:load [-h] [--json] [--fields=<names>] [--file=<input-path>]... [--url=<remote-url>]...`

Needs: file read, network read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --file | input-path | [] | Image file to open. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --url | remote-url | [] | Image URL to download and open. |

### image:unload

Closes groups or images and returns what was closed; an unknown handle closes nothing.

Usage: `image:unload [-h] [--all] [--json] [--fields=<names>] [--group=<group>]... [--series=<series>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --all | boolean |  | Close every group. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --group | string | [] | Group to close, as 'image:load' returns it. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | string | [] | Series or image to close, as 'image:load' returns it. |


## ko

Key objects: select the images of a loaded study, a series or an instance under a document title (PS3.16 CID 7010), as the key object toolbar does.

### ko:create (since 5.0)

Creates a key object that selects the images of a loaded study, series or instance under a document title, and adds it to the study as the key object toolbar does: it is listed in the explorer, editable in the viewer, and carried with its study by the send and export pages, dicom:export and dicom:send. Nothing is sent. The rejection titles of IOCM and the titles that need a signature, a complete selection, an image library or describe a video rendition are refused. Returns the document and its series.

Usage: `ko:create [-h] [--json] [--description=<text>] [--fields=<names>] [--frame=<n>] [--instance=<sop-uid>] [--modifier=<code|meaning>] [--series=<series-uid>] [--study=<study-uid>] --title=<code|meaning>`

| Option | Type | Default | Description |
|---|---|---|---|
| --description | string |  | Key Object Description, the name shown for the document. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --frame | integer |  | With --instance: select only this frame, from 1. |
| --instance | string |  | SOP Instance UID of a loaded image, e.g. from 'dicom:list --images': select it. One of --study, --series and --instance. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --modifier | string |  | With the title 113010 Quality Issue: the reason, a code (111219) or meaning (Inappropriate image processing) of CID 7011. Best In Set takes its modifier from the target (Study or Series). |
| --series | series-uid |  | Series Instance UID, or series id, from 'dicom:list': select its images. |
| --study | study-uid |  | Study Instance UID from 'dicom:list': select its images. |
| --title | string |  | Document title of CID 7010: its code (113004) or meaning (For Teaching). |

| Result | Type | Description |
|---|---|---|
| object | string | SOP Instance UID of the key object |
| series | series-uid | its Series Instance UID |
| study | study-uid | the Study Instance UID it belongs to |
| title | string | the code of the title |
| label | string | the meaning of the title |
| modifier | string | the code of the modifier, or null |
| references | integer | how many instances it selects |


## measure

Measurement tools: the tool registry, the profiles, the export of the graphics of a pane, the manual calibration, and the editing of graphics (copy, cut, paste, vertices).

### measure:calibrate (since 5.0)

Calibrates the image of a pane from a line of known length: the pixel size follows the line, the series with --series; --remove drops the user's calibration.

Usage: `measure:calibrate [-h] [--json] [--remove] [--series] [--fields=<names>] [--graphic=<graphic-id>] [--length=<n>] [--pane=<pane-index>] [--unit=<unit>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --graphic | graphic-id |  | A line graphic of the pane, from view2d:measure or view2d:graphics. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --length | number |  | The real length of the line, in --unit. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --remove | boolean |  | Drop the user's calibration instead. |
| --series | boolean |  | Calibrate every image of the series. |
| --unit | string | mm | mm, cm, inch, micrometer… (default: mm). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| pixelSize | number | the size of one pixel after the call |
| unit | string | the unit of pixelSize |
| series | boolean | true when the series was calibrated |
| removed | boolean | true when the user's calibration was dropped |

### measure:copy (since 5.0)

Copies graphics of a pane to the clipboard: those named with --graphic, or the selected ones. The copies are detached, so a later edit of the originals does not change what 'paste' puts back; another running Weasis can paste them, and a text editor receives the measured values as tab-separated lines.

Usage: `measure:copy [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>] [--graphic=<graphic-id>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --graphic | graphic-id | [] | A graphic of the pane, from view2d:graphics; repeat it for several (default: the selected graphics). |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| graphics | integer | graphics now on the clipboard |

### measure:cut (since 5.0)

Copies graphics of a pane to the clipboard as 'copy' does, then removes them from the image. A graphic of a locked layer, such as one read from a DICOM object, is copied and left in place.

Usage: `measure:cut [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>] [--graphic=<graphic-id>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --graphic | graphic-id | [] | A graphic of the pane, from view2d:graphics; repeat it for several (default: the selected graphics). |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| graphics | integer | graphics now on the clipboard |
| removed | integer | graphics removed from the image |

### measure:export (since 5.0)

Writes the graphics of a pane to a file: xml (the presentation model of Weasis), csv (the measured values, one row per value) or a format a plugin adds, sr and pr with the DICOM plugins ('measure:export --format ?' lists them).

Usage: `measure:export [-h] [--force] [--json] [--fields=<names>] --format=<format> [--layer=<layer-name>] [--out=<output-path>] [--pane=<pane-index>] [--view=<view-id>]`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace an existing file. |
| --format | string |  | xml, csv, or a format of a plugin; '?' lists the formats of this instance. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --layer | layer-name |  | Only the graphics of this layer (default: the measurement and drawing layers). |
| --out | output-path |  | The file to write. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| formats | array | with --format ?: the formats of this instance |
| formats[].format | string | the format id |
| formats[].description | string | what it writes |
| format | string | the format written |
| file | string | the file written |
| graphics | integer | graphics written |
| skipped | integer | graphics the format could not take |
| details | object | what the format says about the file, e.g. its SOP Instance UID |

### measure:paste (since 5.0)

Pastes the graphics of the clipboard on the image of a pane, at the image coordinates they were copied from, or centered on --at. With --frames the copies also go on every image of that range of the series, each image keeping its own. The measurements are computed again with the pixel size and the values of the image they land on.

Usage: `measure:paste [-h] [--json] [--at=<image-point>] [--fields=<names>] [--frames=<first>-<last>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --at | image-point |  | Center the pasted graphics on this point x,y in image pixels (default: where they were on the image they come from). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --frames | string |  | Paste on the images of this range of the series, counting from 1 in the order the pane scrolls them (default: the image shown). |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| graphics | array | ids of the graphics pasted on the image shown |
| graphics[] | graphic-id | a graphic id |
| images | integer | images that received the graphics |

### measure:profile (since 5.0)

Chooses the measurement profile in use, or exports and imports profiles as JSON.

Usage: `measure:profile [-h] [--force] [--json] [--fields=<names>] [--id=<id>]... (--automatic | --export=<output-path> | --import=<input-path> | --select=<id>)`

Needs: file read, file write

| Option | Type | Default | Description |
|---|---|---|---|
| --automatic | boolean |  | Let the modality choose the profile again. |
| --export | output-path |  | Write the user profiles (or --id) as a JSON file. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace an existing file. |
| --id | string |  | With --export: the profiles to write, by id (default: the user profiles). |
| --import | input-path |  | Read profiles from a JSON file into the user layer. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --select | string |  | Use this profile whatever the modality. |

| Result | Type | Description |
|---|---|---|
| selected | string | the profile chosen by hand or by default, absent when automatic |
| automatic | boolean | true when the modality chooses the profile |
| file | string | the file written or read |
| profiles | array | the ids written or read |

### measure:profiles (since 5.0)

The measurement profiles: built-in, site and user, and the one in use.

Usage: `measure:profiles [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| selected | string | the profile chosen by hand or by default, absent when automatic |
| automatic | boolean | true when the modality chooses the profile |
| profiles | array | the profiles |
| profiles[].id | string | the profile id |
| profiles[].name | string | English name |
| profiles[].modalities | array | the modalities it binds to |
| profiles[].tools | array | the tool keys of its palette |
| profiles[].origin | string | built-in, site or user |
| profiles[].locked | boolean | true when the site locks it |

### measure:tools (since 5.0)

The measurement and drawing tools of the registry: key, category, label, the measurements each one computes and the points it takes.

Usage: `measure:tools [-h] [--json] [--category=<measure|draw>] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --category | string |  | Only the tools of this category. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| tools | array | the tools, in the order of the palette |
| tools[].tool | string | the tool key |
| tools[].category | string | measure or draw |
| tools[].label | string | English label |
| tools[].points | integer | points the tool takes at least |
| tools[].measurements | array | the measurement keys the tool computes |
| tools[].measurements[].key | string | stable name of the measurement |
| tools[].measurements[].name | string | English name |

### measure:vertex (since 5.0)

Adds or removes a vertex of a graphic with a free number of points (polyline, polygon, open or closed path): --add puts one on a segment, at its middle or at the point of the segment closest to --at; --remove takes one out, as long as the graphic keeps the points it needs.

Usage: `measure:vertex [-h] [--json] [--at=<image-point>] [--fields=<names>] --graphic=<graphic-id> [--index=<n>] [--pane=<pane-index>] [--segment=<n>] [--view=<view-id>] (--add | --remove)`

| Option | Type | Default | Description |
|---|---|---|---|
| --add | boolean |  | Insert a vertex on --segment. |
| --at | image-point |  | With --add, a point x,y in image pixels: the vertex lands on the point of the segment closest to it (default: the middle of the segment). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --graphic | graphic-id |  | A graphic of the pane, from view2d:graphics. |
| --index | integer |  | With --remove, the vertex to remove, from 1. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --remove | boolean |  | Remove the vertex --index. |
| --segment | integer |  | With --add, the segment that receives the vertex, from 1: segment n joins the points n and n+1, the last one of a closed path closes it. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| graphic | graphic-id | the graphic |
| index | integer | the vertex added or removed, from 1 |
| point | image-point | where it is, or was, in image pixels |
| points | integer | points of the graphic afterwards |


## mpr

Multiplanar reformats of a series built as series of the study (a coronal or sagittal stack from an axial one), scrolled, windowed, measured and sent like any series.

### mpr:delete (since 5.0)

Removes a reformat from the explorer and its slices from the cache.

Usage: `mpr:delete [-h] [--json] [--fields=<names>] --series=<series-uid>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | A reformat series, from 'mpr:list'. |

### mpr:list (since 5.0)

The reformats built in this session.

Usage: `mpr:list [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### mpr:pr-apply (since 5.0)

Goes to the view of a presentation state in an MPR, with the ones saved with it, or back to what was shown before. To open the MPR on it, see 'dicom:open --object'.

Usage: `mpr:pr-apply [-h] [--json] [--off] [--fields=<names>] [--object=<sop-uid>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --object | string |  | A presentation state, from 'mpr:pr-list'. One of --object and --off. |
| --off | boolean |  | Back to the views shown before a state, without the drawings it brought. |
| --view | view-id |  | An MPR viewer, from 'workspace:list' (default: the selected one, else the only one open). |

### mpr:pr-list (since 5.0)

The presentation states of the volume an MPR shows, with their plane in the patient coordinate system (LPS, mm) and what of each one Weasis does not show.

Usage: `mpr:pr-list [-h] [--json] [--fields=<names>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --view | view-id |  | An MPR viewer, from 'workspace:list' (default: the selected one, else the only one open). |

### mpr:pr-save (since 5.0)

Experimental, off unless weasis.mpr.presentation.save.enable is true. Saves the views of an MPR as DICOM presentation states of the study (Grayscale Planar MPR, or Compositing Planar MPR with a color map; one object per plane): plane, visible area, slab, gray levels, color map and drawings. They are sent and exported with the study like any object.

Usage: `mpr:pr-save [-h] [--json] [--fields=<names>] --name=<name> [--plane=<plane>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --name | string |  | The name shown in the lists, 64 characters at most. |
| --plane | string |  | AXIAL, CORONAL or SAGITTAL alone (default: every plane shown). |
| --view | view-id |  | An MPR viewer, from 'workspace:list' (default: the selected one, else the only one open). |

### mpr:prefetch (since 5.0)

Builds the volume of a series in the background, after the requests under way, so a later MPR, rendering or reformat finds it ready; nothing when the slices need a rectification question.

Usage: `mpr:prefetch [-h] [--json] [--fields=<names>] [--series=<series-uid>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | The series, from 'dicom:list' (default: the selected pane's). |

### mpr:reformat (since 5.0)

Builds the reformat of a series in a standard plane as a new series of the study, on an isotropic grid at the finest spacing of the source, and opens it in the selected pane. The same series and plane always give the same result.

Usage: `mpr:reformat [-h] [--json] [--no-open] [--fields=<names>] --plane=<plane> [--series=<series-uid>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --no-open | boolean |  | Build the series without opening it. |
| --plane | string |  | AXIAL, CORONAL or SAGITTAL; not the plane the series already lies in. |
| --series | series-uid |  | The series reformatted, from 'dicom:list' (default: the selected pane's). |

### mpr:volumes (since 5.0)

The volumes the service holds for the MPR, the volume rendering and the derived series: built once per series and kept, within a budget, for the next consumer.

Usage: `mpr:volumes [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |


## plugins

The plugins of this instance: the loaded set with its sources, tiers and states, the site policy, and the user's own plugins (import, remove, enable, disable), effective at the next start.

### plugins:add (since 5.0)

Imports a plugin jar into the user folder: reads its manifest and signature, says its id, version, tier and capabilities, refuses what the policy or the checks refuse; loaded at the next start.

Usage: `plugins:add [-h] [--json] [--fields=<names>] --file=<input-path>`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --file | input-path |  | The plugin jar. |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| id | string | plugin id |
| version | string | plugin version |
| source | string | package, site or user |
| tier | string | core, verified, site or unverified |
| state | string | started, disabled, refused, candidate, failed, or imported (since this start) |
| file | string | the jar |
| sha256 | string | the digest of the jar, when computed |
| publisherKeyId | string | the key that signed it |
| capabilities | array | the declared capabilities |
| reason | string | why it is not started |
| restart | boolean | always true: loaded at the next start |

### plugins:disable (since 5.0)

Disables a user plugin for the next start.

Usage: `plugins:disable [-h] [--json] [--fields=<names>] <plugin-id>`

| Parameter | Type | Description |
|---|---|---|
| <plugin-id> | string | The plugin id, from 'list'. |

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| id | string | plugin id |
| enabled | boolean | the state recorded |
| restart | boolean | always true |

### plugins:enable (since 5.0)

Enables a user plugin for the next start.

Usage: `plugins:enable [-h] [--json] [--fields=<names>] <plugin-id>`

| Parameter | Type | Description |
|---|---|---|
| <plugin-id> | string | The plugin id, from 'list'. |

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| id | string | plugin id |
| enabled | boolean | the state recorded |
| restart | boolean | always true |

### plugins:info (since 5.0)

One plugin by id: from the manifest of this start, or, for a user plugin imported since, from the registry with the state 'imported'.

Usage: `plugins:info [-h] [--json] [--fields=<names>] <plugin-id>`

| Parameter | Type | Description |
|---|---|---|
| <plugin-id> | string | The plugin id, from 'list'. |

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| id | string | plugin id |
| version | string | plugin version |
| source | string | package, site or user |
| tier | string | core, verified, site or unverified |
| state | string | started, disabled, refused, candidate, failed, or imported (since this start) |
| file | string | the jar |
| sha256 | string | the digest of the jar, when computed |
| publisherKeyId | string | the key that signed it |
| capabilities | array | the declared capabilities |
| reason | string | why it is not started |

### plugins:list (since 5.0)

The loaded-plugins manifest of this start: every plugin with its source (package, site, user), tier (core, verified, site, unverified), capabilities and state, the site policy, whether the set is locked, and the fingerprint of the set.

Usage: `plugins:list [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| policy | string | the site policy in force |
| locked | boolean | whether the set is frozen by the site |
| fingerprint | string | SHA-256 of the started set, for the validation record |
| userFolder | string | the drop-in folder of the user |
| manifest | string | the loaded-plugins.json file |
| plugins | array | the plugins, each as 'info' prints it |

### plugins:remove (since 5.0)

Removes a user plugin: its jar and its registry entry.

Usage: `plugins:remove [-h] [--json] [--fields=<names>] <plugin-id>`

| Parameter | Type | Description |
|---|---|---|
| <plugin-id> | string | The plugin id, from 'list'. |

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| id | string | plugin id |
| removed | boolean | always true |
| restart | boolean | always true |

### plugins:verify (since 5.0)

Checks the user's plugins again now: the digest of each jar against its import and its signature against the site keys; what would change at the next start.

Usage: `plugins:verify [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| plugins | array | per imported plugin: id, file, ok, sha256, tier, reason |
| candidates | array | jars of the folder not imported |


## print

Print a viewer layout: destinations, page, preview rendering, sending.

### print:destinations

Lists where a page can go: the system printers (the default one first) and the DICOM printers, with their papers and resolution.

Usage: `print:destinations [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### print:page

Builds a print job from a viewer, the selected one by default: its whole layout, or one pane. Returns the job handle, the page and the cell figures.

Usage: `print:page [-h] [--json] [--series] [--annotations=<on|off>] [--background=<white|black>] [--fields=<names>] [--frames=<first>-<last>] [--grid=<rows>x<cols>] [--header=<on|off>] [--masking=<profile-id>] [--orientation=<portrait|landscape>] [--pane=<pane-index>] [--paper=<paper>] [--position=<center|top-left>] [--step=<n>] [--text=<auto|small|normal|large>] [--to=<destination>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --annotations | enum | on | Print the overlay and the graphics (default: on). |
| --background | enum |  | Page background (default: the destination's, white for paper). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --frames | string |  | With --series, the range of frames, counting from 1 (default: all). (since 5.0) |
| --grid | string | 3x4 | Cells per page with --series, rows then columns as the grids of a viewer (default: 3x4, three rows of four). (since 5.0) |
| --header | enum | off | Header line with patient, study and page number above the cells (default: off). (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --masking | string |  | Identity masking profile applied to the page (default: none). |
| --orientation | enum |  | Page orientation (default: landscape when the layout is wider than tall). |
| --pane | pane-index |  | Print only this pane of the layout, counting from 1. |
| --paper | string |  | Paper id, such as A4, Letter or 14x17in (default: the destination's). |
| --position | enum | center | Where an image sits in its cell (default: center). |
| --series | boolean |  | Print the frames of the series of the pane (--pane, else the selected one) on pages of --grid cells, instead of the layout as shown. (since 5.0) |
| --step | integer | 1 | With --series, one frame out of n (default: 1). (since 5.0) |
| --text | enum | auto | Text size of annotations and labels on paper (default: auto, 8 pt or 6 pt). |
| --to | string |  | Destination id or title from 'print:destinations': its papers and printable area apply (default: default margins on the paper of the locale). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### print:render

Renders the page of a job to a PNG file at a resolution, as the printer would receive it: the preview of an agent and the test surface of a layout.

Usage: `print:render [-h] [--gray] [--json] [--dpi=<dpi>] [--fields=<names>] --job=<job-id> --out=<output-path> [--page=<n>] [--to=<destination>]`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --dpi | integer |  | Resolution of the raster (default: the destination's, else 150). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --gray | boolean |  | Render in 8-bit gray, as a gray film printer receives it. |
| --job | string |  | Job from 'print:page'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | The PNG file to write. |
| --page | integer | 1 | The page to render, counting from 1 (default: 1). (since 5.0) |
| --to | string |  | Render for this destination: its printable area and resolution apply. |

### print:send

Prints a job on a destination and releases it. Sending patient images to a device is closed to callers unless the network.write policy of this instance allows it, as for dicom:send; the PDF file destination (file:pdf) needs only the file write of --out.

Usage: `print:send [-h] [--json] [--copies=<n>] [--dpi=<dpi>] [--fields=<names>] --job=<job-id> [--out=<output-path>] --to=<destination>`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --copies | integer | 1 | Number of copies (default: 1). |
| --dpi | integer |  | Resolution of the pages written to the file (default: 300). (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --job | string |  | Job from 'print:page'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | The file to write, for the PDF file destination (file:pdf). (since 5.0) |
| --to | string |  | Destination id or title from 'print:destinations'. |


## redact

Regions burned over the pixels of a view, and the device library they can come from.

### redact:add (since 5.0)

Hides an area of the selected view.

Usage: `redact:add [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--scope=<scope>] [--view=<view-id>] (--ellipse=<image-rect> | --polygon=<image-polygon> | --rect=<image-rect>)`

| Option | Type | Default | Description |
|---|---|---|---|
| --ellipse | image-rect |  | Ellipse inscribed in this rectangle. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --polygon | image-polygon |  | Closed outline as x,y pairs (three at least). |
| --rect | image-rect |  | Axis-aligned rectangle, in image pixels. |
| --scope | enum | IMAGE | Where it applies: IMAGE, SERIES. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### redact:apply (since 5.0)

Hides the regions of a device entry on the selected view, all of them: a chosen entry is applied as it was drawn, where 'match' proposes only what the profile in force does not keep.

Usage: `redact:apply [-h] [--json] --entry=<entry-id> [--fields=<names>] [--pane=<pane-index>] [--scope=<scope>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --entry | entry-id |  | Device entry from 'redact:library'. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --scope | enum | IMAGE | Where it applies: IMAGE, SERIES. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### redact:attest (since 5.0)

Records that a person reviewed the pixels of the selected image or series and found no burned-in identity, so it may be captured or exported without a redaction; --withdraw takes it back. Held until the study is unloaded.

Usage: `redact:attest [-h] [--json] [--withdraw] [--by=<name>] [--fields=<names>] [--pane=<pane-index>] [--reason=<text>] [--scope=<scope>] [--view=<view-id>]`

Needs: pixel attest

| Option | Type | Default | Description |
|---|---|---|---|
| --by | string |  | Who reviewed the pixels; required unless --withdraw. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --reason | string |  | What the review was, such as the catalog and the date it was recorded. |
| --scope | enum | IMAGE | Where it applies: IMAGE, SERIES. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |
| --withdraw | boolean |  | Takes back the attestation of that scope. |

### redact:clear (since 5.0)

Removes the regions of the selected image or series.

Usage: `redact:clear [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--scope=<scope>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --scope | enum | IMAGE | Where it applies: IMAGE, SERIES. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### redact:delete (since 5.0)

Removes a device entry from the user library.

Usage: `redact:delete [-h] [--json] --entry=<entry-id> [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --entry | entry-id |  | Device entry from 'redact:library'. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### redact:export (since 5.0)

Writes the device library to a file.

Usage: `redact:export [-h] [--complete] [--force] [--json] [--karnak] [--fields=<names>] [--masking-profile=<masking-profile-id>] --out=<output-path>`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --complete | boolean |  | Write a whole Karnak profile, not only its masks block. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace the file when it exists and was not written by this session. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --karnak | boolean |  | Write the masks block of a Karnak profile. |
| --masking-profile | masking-profile-id |  | Masking profile of a Karnak export (default: the session one). (since 5.0) |
| --out | output-path |  | File to write. |

### redact:import (since 5.0)

Adds the device entries of a file to the user library.

Usage: `redact:import [-h] [--json] [--karnak] [--fields=<names>] --file=<input-path>`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --file | input-path |  | Document to read. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --karnak | boolean |  | Read the masks block of a Karnak profile. |

### redact:library (since 5.0)

The device entries of the masking document.

Usage: `redact:library [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### redact:list (since 5.0)

The regions hidden on the selected view.

Usage: `redact:list [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### redact:match (since 5.0)

The device entries that fit the selected view, and why the others do not.

Usage: `redact:match [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### redact:save (since 5.0)

Saves the regions of the selected view as a device entry of the library.

Usage: `redact:save [-h] [--json] [--entry=<entry-id>] [--fields=<names>] [--name=<name>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --entry | entry-id |  | Entry to replace (default: a new one). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --name | string |  | Name of the entry (default: the station name of the series). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |


## script

Runs a list of commands from a file, with variables and expectations.

### script:check (since 5.0)

Parses every step against the command models without running anything, and answers what would fail: unknown commands, bad options, unterminated quotes, a reference used before the step that assigns it; the names the script never assigns are its parameters, to give with --set.

Usage: `script:check [-h] [--json] [--fields=<names>] --file=<input-path>`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --file | input-path |  | The script to read, one command per line. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### script:file (since 5.0)

Describes a file or a folder, so a script can assert on what a step wrote: whether it exists, its size and its SHA-256; for a folder, the number of files under it and their total size. A path that does not exist is an answer, not a failure.

Usage: `script:file [-h] [--json] [--fields=<names>] --path=<input-path>`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --path | input-path |  | The file or the folder to describe. (since 5.0) |

| Result | Type | Description |
|---|---|---|
| path | string | The absolute path. |
| exists | boolean | Whether it is there. |
| kind | string | file or folder; absent when it does not exist. |
| size | integer | Bytes of the file, or of every file under the folder. |
| sha256 | string | Hexadecimal SHA-256 of the file; absent for a folder. |
| files | integer | Number of files under the folder, at any depth; absent for a file. |

### script:link (since 5.0)

Runs one command as a weasis:// link would run it, and answers what it got: whether it ran, its status, and the code and the policy key of a refusal. The command leaves its line in the audit file as a real link does. A refusal is an answer, not a failure, so a script asserts on it. The rules of the caller hold as well.

Usage: `script:link [-h] [--json] --command=<text> [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --command | string |  | The command, written as after the $ of a link: 'dicom:unload --all'. (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| command | string | The command tried. |
| ran | boolean | Whether a link may run it and it succeeded. |
| status | integer | Its status: 0, or 6 for a refusal. |
| code | string | The error code, such as refused-by-policy. |
| message | string | The message of the refusal or the failure. |
| policy | string | The policy key that refused, when one did. |
| output | string | What the command printed. |

### script:pause (since 5.0)

Waits, to pace a demonstration inside a script; in a guided run the person at the screen can cut the wait short.

Usage: `script:pause [-h] [--json] [--fields=<names>] --seconds=<s>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --seconds | number | 0.0 | How long to wait. (since 5.0) |

### script:run (since 5.0)

Runs every command of the file and answers one JSON object per step, then a summary. A line is a command ('$name = cmd' keeps its answer under the name), '@expect <ref> <op> <value>', '@wait <event-glob> --timeout s', or '@fails cmd', a command that must be refused: the step passes on the refusal and keeps the error as its body. '@section "<title>"' opens a section and '@hint "<text>"' explains the @expect or the @wait above it; '@end' closes the last section, and the lines below it are played whatever sections the run is limited to. With --guided the run is shown to the person at the screen: each caption of 'guide:show' holds it until they go on, a @wait is their turn, a failing step asks them whether to try the section again; the call answers at once and the event script:run.finished carries the result.

Usage: `script:run [-h] [--assess] [--brief] [--guided] [--json] [--keep] [--keep-going] [--rollback] [--delay=<ms>] [--fields=<names>] --file=<input-path> [--from=<n>] [--from-section=<n>] [--pace=<pace>] [--report=<output-path>] [--step-timeout=<s>] [--timeout=<s>] [--to=<n>] [--to-section=<n>] [--set=<name=value>]...`

Needs: file read, file write

| Option | Type | Default | Description |
|---|---|---|---|
| --assess | boolean |  | With --guided, plays the script as an assessment: in a section, a failed check or a turn that ran out of time gets no hint, no second try and no demonstration; it is counted as not done and the run goes on with the next section. (since 5.0) |
| --brief | boolean |  | Leave the body of each step out of the answer. (since 5.0) |
| --delay | integer | 0 | Wait this long between steps (default: 0). (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --file | input-path |  | The script to read, one command per line. (since 5.0) |
| --from | integer | 1 | First step to run, counting from 1. (since 5.0) |
| --from-section | integer | 1 | First section to run, counting from 1; the lines before the first section always run. (since 5.0) |
| --guided | boolean |  | Show the run to the person at the screen, who paces it from the guide bar; the call answers at once. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --keep | boolean |  | Leave the display as the failing step left it, instead of restoring the checkpoint taken before the first step (the default for a remote caller). (since 5.0) |
| --keep-going | boolean |  | Run the remaining steps after a failing one. (since 5.0) |
| --pace | string | manual | What ends the hold of a caption in a guided run: manual, the person goes on; auto, the reading time of the caption (default: manual). (since 5.0) |
| --report | output-path |  | Write a JUnit XML report of the run to this file. (since 5.0) |
| --rollback | boolean |  | Restore the checkpoint taken before the first step when a step fails (the default for a remote caller; a script of the launch arguments keeps the display). (since 5.0) |
| --set | string | {} | A parameter the script reads as ${name}. (since 5.0) |
| --step-timeout | integer | 0 | Fail a command that takes longer than this and go on as for any failing step, 0 to wait as long as it takes; --timeout also ends the command that is running. (since 5.0) |
| --timeout | integer | 0 | Give up after this long, 0 to wait as long as it takes. (since 5.0) |
| --to | integer |  | Last step to run (default: the last one). (since 5.0) |
| --to-section | integer |  | Last section to run (default: the last one). (since 5.0) |

### Events of script:

| Event | Since | Payload | Description |
|---|---|---|---|
| `script:run.finished` | 5.0 | script: string, status: integer, failed: integer, stopped: boolean, restarts: integer, firstTry: integer, helped: integer, shown: integer, missed: integer | A guided run of a script ended. |
| `script:section.started` | 5.0 | script: string, section: integer, title: string | A script entered a section. |


## setup

Setups: the arrangement of the interface (what is around the viewers, the windows and the grids, the display of each pane) saved as one document and opened again. Without data it names no study and other images fill it; with data it also names the series of each pane and holds the drawings.

### setup:delete (since 5.0)

Deletes a named setup of the user.

Usage: `setup:delete [-h] [--json] [--fields=<names>] --name=<setup-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --name | string |  | Setup id from 'setup:list'. |

| Result | Type | Description |
|---|---|---|
| setup | string | the id deleted |
| deleted | boolean | always true |

### setup:list (since 5.0)

The named setups of this installation, by layer (built-in, site, user); they hold no data.

Usage: `setup:list [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| setups | array | the setups: id, layer, locked flag, parts, label |

### setup:open (since 5.0)

Opens a setup from a file (--file) or by its name (--name): the parts it holds are applied, the others leave the interface as it is. A place of the layout whose series is loaded shows it again; the other places are filled in order with the series the viewers showed, then with the other series of the selected study, and take the display saved for the place (a window saved on another modality is not applied). A study of a setup with data that is not loaded is retrieved first when its archive is a DICOM node of this installation. The display before is kept: 'state:rollback' or Window > Restore the display brings it back. A link may only open a setup without data.

Usage: `setup:open [-h] [--json] [--fields=<names>] [--file=<input-path>] [--name=<setup-id>] [--parts=<part>[,<part>...]]...`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --file | input-path |  | Setup file to open. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --name | string |  | Setup id from 'setup:list'. |
| --parts | string |  | Apply these parts only: around, layout, views, data, graphics. |

| Result | Type | Description |
|---|---|---|
| label | string | the label of the setup |
| parts | array | the parts applied |
| data | boolean | whether its data part was applied |
| filled | array | the places of the layout filled by a series that was open: viewer and pane numbers, viewer type, series |
| empty | array | the places left without a series |
| skipped | array | what was not applied, in words |
| missing | array | study UIDs of the setup that are not loaded |
| retrieved | array | study UIDs retrieved from their archive |
| views | array | ids of the views shown afterwards |

### setup:save (since 5.0)

Saves the arrangement of the interface as a setup, to a file (--out) or under a name of the user (--name). By default it holds three parts and names no study: 'around' (the tools of each slot, the toolbars, the menu entries, the mouse bindings, the measurement profile), 'layout' (the windows, the viewers and their grid) and 'views' (the display of each pane). --with-data adds 'data' (the series and the image of each pane, the studies and their archives) and 'graphics' (the drawings of the shown images): such a file is patient data, it is not kept under a name and its owner deletes it.

Usage: `setup:save [-h] [--force] [--json] [--widths] [--with-data] [--fields=<names>] [--label=<text>] [--name=<setup-id>] [--out=<output-path>] [--parts=<part>[,<part>...]]...`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace the file when it exists and was not written by this session. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --label | string |  | A label for the lists and for the entry that restores the display. |
| --name | string |  | Keep the setup under this id in the settings of the user; never with data. |
| --out | output-path |  | Write the setup to this file (.weasis-setup.json by convention). |
| --parts | string |  | The parts to save: around, layout, views, and with --with-data data, graphics (default: all the parts allowed). |
| --widths | boolean |  | Keeps the widths and the ratios of the two sides, which a setup leaves to each user otherwise. |
| --with-data | boolean |  | Adds the series of each pane, the studies and the drawings. |

| Result | Type | Description |
|---|---|---|
| file | string | the file written, with --out |
| setup | string | the id kept, with --name |
| parts | array | the parts the setup holds |
| data | boolean | whether it names studies |


## state

Reading states: keep the display as a session (windows, viewers, every pane's series and presentation, the shell, the protocol that hung it), list, restore and delete the sessions of the user.

### state:checkpoint (since 5.0)

Takes a checkpoint of the display (layout, views, graphics of the shown images, loaded studies, selection, hanging) and returns its id: the point a 'rollback' puts the display back to. Kept in memory, bounded per instance; 'keep' makes it a session.

Usage: `state:checkpoint [-h] [--json] [--fields=<names>] [--label=<text>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --label | string |  | What the checkpoint precedes, for the list. |

| Result | Type | Description |
|---|---|---|
| checkpoint | string | checkpoint id |
| seq | integer | event sequence number at the boundary |
| at | string | when it was taken, ISO-8601 |
| label | string | what the checkpoint precedes |
| origin | string | who asked for the work it precedes |
| views | integer | views it holds |
| graphics | integer | images with graphics it holds |
| studies | integer | studies loaded at the boundary |
| documents | integer | documents written since |
| selectedView | string | the view selected at the boundary |
| protocol | string | the protocol hung at the boundary |
| step | integer | its step, 1-based |
| automatic | boolean | taken by the application at a boundary |
| taken | boolean | always true |

### state:checkpoints (since 5.0)

The checkpoints of this instance, newest first, with what each one holds and what changed since the latest.

Usage: `state:checkpoints [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| checkpoints | array | the checkpoints, newest first, as 'checkpoint' prints them |
| changedSinceLatest | object | the diff from the newest one to the display now |

### state:delete (since 5.0)

Deletes a session of the user.

Usage: `state:delete [-h] [--json] [--fields=<names>] --session=<session-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --session | string |  | Session id from 'list'. |

| Result | Type | Description |
|---|---|---|
| session | string | session id |
| deleted | boolean | always true |

### state:diff (since 5.0)

What changed between two checkpoints, or between a checkpoint and the display now: views added, removed and changed, graphics, studies loaded and closed, the selection and the shell.

Usage: `state:diff [-h] [--json] [--fields=<names>] --from=<checkpoint-id> [--to=<checkpoint-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --from | string |  | The older checkpoint, from 'checkpoints'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --to | string |  | The newer checkpoint (default: the display now). |

| Result | Type | Description |
|---|---|---|
| from | string | the older checkpoint id |
| to | string | the newer checkpoint id, or 'now' |
| diff | object | empty, viewsAdded, viewsRemoved, viewsChanged, graphicsChanged, studiesLoaded, studiesClosed, selectionChanged, shellChanged, documentsChanged |

### state:export (since 5.0)

Writes a session to a directory: its JSON (the sidecar as 'state:keep' stores it), or with --dicom a Basic Structured Display object laying out the panes of the 2D viewers of the main window as image boxes, each with a Grayscale Softcopy Presentation State carrying the pane's window, rotation, flip, inversion, magnification and graphics; the studies of the session must be loaded. What the object cannot carry (MPR and 3D views, other windows, hidden tabs, blends) is listed under 'warnings'.

Usage: `state:export [-h] [--dicom] [--json] [--fields=<names>] --out=<output-path> [--session=<session-id>] [--study=<study-uid>]`

Needs: file write, export dicom

| Option | Type | Default | Description |
|---|---|---|---|
| --dicom | boolean |  | Writes DICOM objects instead of the JSON. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | Target directory, created when missing. |
| --session | string |  | Session id from 'list'. |
| --study | study-uid |  | The most recent session showing this study instead of an id. |

| Result | Type | Description |
|---|---|---|
| session | string | session id |
| files | array | the files written |
| boxes | integer | with --dicom: image boxes of the structured display |
| warnings | array | with --dicom: what the object cannot carry |

### state:keep (since 5.0)

Keep this display: saves the workspace as a session of the user (windows, viewers, the series and presentation of every pane, the shell, the protocol and step that hung it) and returns its id. The session holds study and series identifiers, never credentials.

Usage: `state:keep [-h] [--json] [--pin] [--fields=<names>] [--from-checkpoint=<checkpoint-id>] [--label=<text>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --from-checkpoint | string |  | Promotes a checkpoint from 'checkpoints' to a session instead of the display. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --label | string |  | A label for the list. |
| --pin | boolean |  | Keeps the session out of the retention by number. |

| Result | Type | Description |
|---|---|---|
| session | string | session id |
| pinned | boolean | kept out of the retention by number |
| created | string | when it was kept, ISO-8601 |
| updated | string | when it was last used, ISO-8601 |
| label | string | the label given, when there is one |
| studies | array | study UIDs of the session |
| archives | array | the archives the studies come from |
| protocol | string | the protocol that hung it, when one did |
| step | integer | the step of the protocol, 1-based |
| kept | boolean | always true |

### state:list (since 5.0)

The sessions of the user, the most recently used first.

Usage: `state:list [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| sessions | array | the sessions, most recently used first, as 'keep' prints them |

### state:restore (since 5.0)

Restores a session when its studies are loaded: open views are reused, closed viewers are created again with their series and presentation, the drawings of the shown images and the selection come back, the shell follows. A study of the session that is not loaded is reported; load it first, or pass --load.

Usage: `state:restore [-h] [--json] [--load] [--fields=<names>] [--session=<session-id>] [--study=<study-uid>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --load | boolean |  | Loads the studies of the session that are not loaded first: files are read again from where they were, a study of a DICOM node of this installation is retrieved. A study that cannot be loaded is listed under 'missing' and its panes stay empty; when none can be, the restore fails. |
| --session | string |  | Session id from 'list'. |
| --study | study-uid |  | The most recent session showing this study instead of an id. |

| Result | Type | Description |
|---|---|---|
| session | string | session id |
| pinned | boolean | kept out of the retention by number |
| created | string | when it was kept, ISO-8601 |
| updated | string | when it was last used, ISO-8601 |
| label | string | the label given, when there is one |
| studies | array | study UIDs of the session |
| archives | array | the archives the studies come from |
| protocol | string | the protocol that hung it, when one did |
| step | integer | the step of the protocol, 1-based |
| restored | boolean | always true |
| views | array | ids of the views shown after the restore |
| missing | array | with --load: study UIDs of the session that could not be loaded |

### state:rollback (since 5.0)

Puts the display back to the latest checkpoint, or to --to: the layout, the views and their presentation, the graphics of the shown images, the selection and the hanging. A study closed since is reported, not reloaded; studies loaded since stay open unless --close-new. What a checkpoint never holds (what left the application) is listed under 'notCaptured'.

Usage: `state:rollback [-h] [--close-new] [--dry-run] [--json] [--fields=<names>] [--to=<checkpoint-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --close-new | boolean |  | Close the studies loaded since the checkpoint. |
| --dry-run | boolean |  | Only say what differs between the checkpoint and the display. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --to | string |  | Checkpoint id from 'checkpoints' (default: the latest). |

| Result | Type | Description |
|---|---|---|
| checkpoint | string | checkpoint id |
| seq | integer | event sequence number at the boundary |
| at | string | when it was taken, ISO-8601 |
| label | string | what the checkpoint precedes |
| origin | string | who asked for the work it precedes |
| views | integer | views it holds |
| graphics | integer | images with graphics it holds |
| studies | integer | studies loaded at the boundary |
| documents | integer | documents written since |
| selectedView | string | the view selected at the boundary |
| protocol | string | the protocol hung at the boundary |
| step | integer | its step, 1-based |
| automatic | boolean | taken by the application at a boundary |
| restored | boolean | true once the display is back |
| views | array | ids of the views shown after the rollback |
| notRestored | array | what stayed as it was, one line each |
| closedStudies | array | study UIDs closed by --close-new |
| documents | array | documents put back to their version |
| notCaptured | array | what a checkpoint never holds |
| dryRun | boolean | with --dry-run: nothing was changed |
| diff | object | with --dry-run: what differs, as 'diff' prints it |

### state:sessions (since 5.0)

Shows the sessions of the user in a dialog of the application: when each was kept, its label, its studies and where they came from. From there a session is opened (its studies are loaded first from where they came from, or asked for), renamed, pinned or deleted. Returns at once.

Usage: `state:sessions [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| shown | boolean | always true |

### Events of state:

| Event | Since | Payload | Description |
|---|---|---|---|
| `state:checkpoint.taken` | 5.0 | checkpoint: string, checkpointSeq: integer, label: string | A checkpoint of the display was taken. |
| `state:rollback.done` | 5.0 | checkpoint: string, checkpointSeq: integer, views: integer, notRestored: integer, documents: integer | The display was put back to a checkpoint. |


## subtraction

Derived series subtracting one series of a study from another (post-contrast minus pre-contrast), scrolled, windowed, measured and sent like any series.

### subtraction:create (since 5.0)

Builds the series minus the mask as a new series of the study, pixel by pixel on the same grid (A - factor*B + offset, real values), and opens it in the selected pane. The same operands and options always give the same series.

Usage: `subtraction:create [-h] [--absolute] [--all-phases] [--json] [--mip] [--motion-correction] [--no-open] [--signed] [--normalize[=<region>]] [--factor=<number>] [--fields=<names>] [--mask=<series-uid>] [--mask-frames=<frames>] [--mask-phase=<phase-index>] [--offset=<number>] [--phase=<phase-index>] [--series=<series-uid>] [--shift=<rows,columns>] [--tid-offset=<count>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --absolute | boolean |  | Store the absolute difference. |
| --all-phases | boolean |  | Build one series per phase of the series minus the mask phase; the first one opens. |
| --factor | number |  | Weight of the mask: 1 subtracts it fully, below 1 keeps part of the anatomy (default: 1). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --mask | series-uid |  | The series subtracted, from 'dicom:list' (default: the series of the study without contrast agent, else the earliest compatible one). |
| --mask-frames | string |  | DSA: mask frames of the run itself, from 1 ('3', '2-4' averaged, '1,3,5'); the series is an X-ray run (default for a run: the frames its DICOM names, else frame 1). |
| --mask-phase | integer |  | Phase of the mask series to subtract (default: the first phase when the mask is the series itself). |
| --mip | boolean |  | Open the result as a maximum intensity projection through all its slices. |
| --motion-correction | boolean |  | Move the mask of each slice onto it by the translation phase correlation measures (default: what the pane previews, else off). |
| --no-open | boolean |  | Build the series without opening it. |
| --normalize | string |  | Weight the mask so that its mean equals the one of the series, over the whole slices or over a pixel rectangle 'x,y,width,height' of every slice: the dual-tracer normalization of nuclear medicine; overrides --factor. |
| --offset | number |  | Value added to every difference (default: 0). |
| --phase | integer |  | Phase of a dynamic series to subtract from, from 'subtraction:phases' (default: every slice of the series). |
| --series | series-uid |  | The series subtracted from, from 'dicom:list' (default: the series of the selected pane). |
| --shift | string |  | DSA: sub-pixel shift of the mask in pixels, down and right when positive. |
| --signed | boolean |  | Open with the signed window, negative differences visible, instead of black below zero. |
| --tid-offset | integer |  | DSA: time-interval mask, each frame minus the frame that many before it. |

### subtraction:delete (since 5.0)

Removes a subtraction series from the explorer and its slices from the cache.

Usage: `subtraction:delete [-h] [--json] [--fields=<names>] --series=<series-uid>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | A subtraction series, from 'subtraction:list'. |

### subtraction:info (since 5.0)

What a subtraction series was computed from and how.

Usage: `subtraction:info [-h] [--json] [--fields=<names>] --series=<series-uid>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | A subtraction series, from 'subtraction:list'. |

### subtraction:list (since 5.0)

The subtraction series built in this session.

Usage: `subtraction:list [-h] [--json] [--fields=<names>] [--study=<study-uid>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --study | study-uid |  | Keep the series of one study, from 'dicom:list'. |

### subtraction:mask (since 5.0)

Sets the mask of the X-ray run a pane shows, taken from its own frames, and previews the subtraction: one frame, several frames averaged, or a time-interval offset. The state of the pane comes back with the mask under 'subtraction'.

Usage: `subtraction:mask [-h] [--json] [--fields=<names>] [--frames=<frames>] [--pane=<pane-index>] [--tid-offset=<count>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --frames | string |  | Mask frame numbers from 1: one ('3'), a range averaged ('2-4') or a list ('1,3,5'). |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --tid-offset | integer |  | Time-interval mask: each frame minus the frame that many positions before it; negative for the frame after it. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### subtraction:phases (since 5.0)

The phases of a dynamic series stored as one series (temporal position, trigger time, or repeated slice positions): what --phase and --mask-phase count.

Usage: `subtraction:phases [-h] [--json] [--fields=<names>] [--series=<series-uid>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --series | series-uid |  | A series from 'dicom:list' (default: the series of the selected pane). |

### subtraction:preview (since 5.0)

Shows the series of a pane minus a mask live, slice by slice, before any series is built: a call starts the preview (with the proposed mask unless --mask), --mask and --factor change it, --off puts the plain series back. The state of the pane comes back with the preview under 'subtraction'.

Usage: `subtraction:preview [-h] [--json] [--off] [--motion-correction[=<on>]] [--factor=<number>] [--fields=<names>] [--mask=<series-uid>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --factor | number |  | Weight of the mask, 1 subtracts it fully (default: 1). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --mask | series-uid |  | The series subtracted, from 'dicom:list' (default: the series of the study without contrast agent, else the earliest compatible one). |
| --motion-correction | boolean |  | Moves the mask of each slice onto it by the translation phase correlation measures (true when given without a value; false switches it off). |
| --off | boolean |  | Leaves the preview, the plain series stays shown. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### subtraction:shift (since 5.0)

Moves the mask of the X-ray run a pane shows by a sub-pixel shift, to correct the patient's motion between the mask and the contrast frames, and previews the subtraction. Positive values move the mask down and to the right.

Usage: `subtraction:shift [-h] [--json] [--columns=<pixels>] [--fields=<names>] [--pane=<pane-index>] [--rows=<pixels>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --columns | number |  | Horizontal shift of the mask in pixels (default: unchanged). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --rows | number |  | Vertical shift of the mask in pixels (default: unchanged). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |


## ui

The workspace around the viewers: the UI profiles (shell slots, toolbars, menus, mouse bindings, measurement profile) that a hanging protocol or a reading step lays over it, the overflow of what the selected view hides, and the catalog of every action of the workspace (menu entries, toolbar buttons, tool panels), and the dialogs that are open, which a caller with no eyes on the screen lists, answers and closes. Profile ids come from 'ui:profiles', action ids from 'ui:actions', dialog ids from 'ui:dialogs'.

### ui:action (since 5.0)

Runs one action of 'ui:actions' by id, as its menu entry, button or stripe click would, and returns the active profile, the shell and the toolbar row after it.

Usage: `ui:action [-h] [--json] [--fields=<names>] --id=<action-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --id | string |  | From 'actions'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### ui:actions (since 5.0)

The actions of the workspace as the command palette lists them: the menu entries, the toolbar buttons and the tool panels of the selected viewer, with a stable id, the group, the shortcut and whether the selected view shows them ('relevant'; a hidden one still runs). In text a hidden action is marked with '-'.

Usage: `ui:actions [-h] [--json] [--relevant] [--fields=<names>] [--filter=<text>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --filter | string |  | Keeps the actions whose label, group or id contain every word, best first. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --relevant | boolean |  | Keeps the actions the selected view shows. |

### ui:context (since 5.0)

The context of the selected view (its facts), the UI profile in force with its entry, the shell and the toolbar row, what the view hides, and the actions the view shows with their action command when they have one; what an agent needs to pick the next verb.

Usage: `ui:context [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### ui:dialog (since 5.0)

Answers or closes an open dialog of 'ui:dialogs'. --answer takes one of the options of a question or a message, --accept its default one; --close closes any dialog as its close button would, which declines a question. A dialog that asks for a value or that is a window of its own can only be closed. Answering is a confirmation: a remote caller needs the instance to allow them (confirmations.assumeYes).

Usage: `ui:dialog [-h] [--json] [--fields=<names>] --id=<dialog-id> (--accept | --answer=<option-id> | --close)`

| Option | Type | Default | Description |
|---|---|---|---|
| --accept | boolean |  | Takes the default option. |
| --answer | string |  | An option id of the dialog: yes, no, ok, cancel or option-<n>. |
| --close | boolean |  | Closes the dialog without an answer. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --id | string |  | From 'dialogs'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### ui:dialogs (since 5.0)

The dialogs that are open, oldest first, and the last ones that ended. Each has an id, a kind (question, message, input, or window for a dialog that is a window of its own, such as the preferences), whether it is modal, and its options with the default one. Its texts (title, message, labels) follow the identity mask of the caller: 'textMasked' says they were left out. 'unattended' tells whether this instance answers the dialogs nobody is there for: a question is then declined unless the command ran with -y, which takes its default answer.

Usage: `ui:dialogs [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### ui:profile (since 5.0)

One UI profile as its JSON entry; --apply lays it over the workspace of the selected viewer until the next selection asks for another, --clear puts the user's own settings back, --delete removes the entry of the user layer. After a change the active profile, the shell and the toolbar row are returned.

Usage: `ui:profile [-h] [--apply] [--clear] [--delete] [--json] [--fields=<names>] [--id=<ui-profile-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --apply | boolean |  | Lays --id over the workspace now. |
| --clear | boolean |  | Releases the active profile. |
| --delete | boolean |  | Removes --id from the user layer. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --id | string |  | Profile id from 'profiles'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### ui:profiles (since 5.0)

The UI profiles of every layer (built-in, site, user) with the one in force, and the shell and toolbar row as they are now.

Usage: `ui:profiles [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### ui:reveal (since 5.0)

Shows again, for the selected view only, a toolbar or a tool panel that the view's context or the UI profile hides (the overflow 'More tools...' of the toolbar row); the next view hides it again. The hidden ids are under 'hidden' in the state the verbs of this namespace return.

Usage: `ui:reveal [-h] [--json] [--fields=<names>] [--tool=<tool-id>] [--toolbar=<toolbar-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --tool | string |  | Tool id from 'hidden.tools'. |
| --toolbar | string |  | Toolbar id from 'hidden.toolbars'. |


## ups

AI tasks as UPS-RS workitems (IHE AIW-I Task Requestor and Watcher): search the tasks of a study, run one, cancel a queued one, watch the states, read and open the results. The server is the one a loaded study came from, or --url.

### ups:cancel (since 5.0)

Requests the cancellation of a queued workitem (PS3.18 §11.8).

Usage: `ups:cancel [-h] [--json] [--aet=<aet>] [--auth=<auth-id>] [--fields=<names>] [--reason=<text>] [--study=<study-uid>] [--url=<url>] --workitem=<workitem-uid>`

Needs: network write

| Option | Type | Default | Description |
|---|---|---|---|
| --aet | string |  | With --url: requester AE title of this user agent (default: WEASIS). |
| --auth | string |  | With --url: uid of an authentication method of the user. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --reason | string |  | Reason for cancellation. |
| --study | string |  | Without --url: the loaded study of the workitem. |
| --url | string |  | DICOMweb root of the server; without it the server is the one the loaded --study came from. |
| --workitem | string |  | Workitem UID from 'search'. |

| Result | Type | Description |
|---|---|---|
| workitem | string | workitem UID |
| canceled | boolean | always true: the request was accepted |

### ups:nodes (since 5.0)

The servers of the document upsNodes.json of the user: which DICOMweb nodes take AI tasks, whether tasks may be created there, and their catalog.

Usage: `ups:nodes [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| nodes | object[] | one entry per server of the document |
| nodes[].id | string | id of the DICOMweb node, or entry name |
| nodes[].url | string | root URL, when the entry gives one |
| nodes[].enabled | boolean | whether the entry is used |
| nodes[].writable | boolean | tasks may be created |
| nodes[].requesterAet | string | AE title of this user agent |
| nodes[].pollSeconds | integer | interval of the reads, 0 for never |
| nodes[].catalog | object[] | value, scheme and meaning of each task |

### ups:open (since 5.0)

Loads the result series of a completed workitem of a loaded study into the explorer, through the DICOMweb service of the study.

Usage: `ups:open [-h] [--json] [--fields=<names>] --study=<study-uid> --workitem=<workitem-uid>`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --study | string |  | The loaded study of the workitem. |
| --workitem | string |  | Workitem UID from 'search'. |

| Result | Type | Description |
|---|---|---|
| workitem | string | workitem UID |
| series | string[] | the result series being loaded |

### ups:outputs (since 5.0)

The result instances a workitem names in its Output Information Sequence (PS3.18 §11.5, RAD-83).

Usage: `ups:outputs [-h] [--json] [--aet=<aet>] [--auth=<auth-id>] [--fields=<names>] [--study=<study-uid>] [--url=<url>] --workitem=<workitem-uid>`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --aet | string |  | With --url: requester AE title of this user agent (default: WEASIS). |
| --auth | string |  | With --url: uid of an authentication method of the user. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --study | string |  | Without --url: the loaded study of the workitem. |
| --url | string |  | DICOMweb root of the server; without it the server is the one the loaded --study came from. |
| --workitem | string |  | Workitem UID from 'search'. |

| Result | Type | Description |
|---|---|---|
| workitem | string | workitem UID |
| instances | object[] | series, sop and sopClass of each result |

### ups:run (since 5.0)

Creates the workitem of a task unless the study has a pending one of that code (PS3.18 §11.4, RAD-80). On a loaded study the patient, the request and the input instances come from the model, for the whole study or the --series given; with --url they come from the options.

Usage: `ups:run [-h] [--json] [--accession=<accession>] [--aet=<aet>] [--auth=<auth-id>] --code=<code> [--fields=<names>] [--meaning=<text>] [--patient=<patient-id>] --scheme=<scheme> --study=<study-uid> [--url=<url>] [--instance=<series-uid/sop-class-uid/sop-uid>]... [--param=<code=type=value>]... [--series=<series-uid>]...`

Needs: network write

| Option | Type | Default | Description |
|---|---|---|---|
| --accession | string |  | With --url: Accession Number of the study. |
| --aet | string |  | With --url: requester AE title of this user agent (default: WEASIS). |
| --auth | string |  | With --url: uid of an authentication method of the user. |
| --code | string |  | Scheduled Workitem Code value. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --instance | string | [] | With --url: an input instance. Repeatable. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --meaning | string |  | Code meaning (default: the code value). |
| --param | string | [] | A Scheduled Processing Parameter (0074,1210): the parameter code, its value type (NUMERIC, TEXT or CODE) and its value, separated by '='. Repeatable. The parameter code and a CODE value are 'code' or 'scheme:code'; without a scheme they take the one of the task (--scheme). |
| --patient | string |  | With --url: Patient ID of the study. |
| --scheme | string |  | Coding scheme designator of the code. |
| --series | string | [] | On a loaded study: run on these series only. Repeatable. |
| --study | string |  | Study Instance UID. |
| --url | string |  | DICOMweb root of the server; without it the server is the one the loaded --study came from. |

| Result | Type | Description |
|---|---|---|
| workitem | string | UID of the workitem, created or pending |
| study | string | Study Instance UID |
| code | string | the code value |

### ups:search (since 5.0)

The workitems of a study (PS3.18 §11.9, RAD-81), with their state and task.

Usage: `ups:search [-h] [--json] [--accession=<accession>] [--aet=<aet>] [--auth=<auth-id>] [--fields=<names>] [--patient=<patient-id>] --study=<study-uid> [--url=<url>]`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --accession | string |  | Accession Number key. |
| --aet | string |  | With --url: requester AE title of this user agent (default: WEASIS). |
| --auth | string |  | With --url: uid of an authentication method of the user. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --patient | string |  | Patient ID key. |
| --study | string |  | Study Instance UID. |
| --url | string |  | DICOMweb root of the server; without it the server is the one the loaded --study came from. |

| Result | Type | Description |
|---|---|---|
| study | string | Study Instance UID |
| workitems | object[] | one entry per workitem |
| workitems[].workitem | string | workitem UID |
| workitems[].state | string | Procedure Step State |
| workitems[].task | object | value, scheme and meaning of the code |
| workitems[].ready | boolean | completed with results to open |

### ups:watch (since 5.0)

Waits for news of the workitems of a study: the first event report of the notification channel (PS3.18 §11.10 and §11.13), or, when the server has no channel, the first change of state seen by reading the tasks every --poll seconds. Ends at the first news or at --timeout.

Usage: `ups:watch [-h] [--json] [--aet=<aet>] [--auth=<auth-id>] [--fields=<names>] [--poll=<seconds>] --study=<study-uid> [--timeout=<seconds>] [--url=<url>]`

Needs: network read

| Option | Type | Default | Description |
|---|---|---|---|
| --aet | string |  | With --url: requester AE title of this user agent (default: WEASIS). |
| --auth | string |  | With --url: uid of an authentication method of the user. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --poll | integer | 2 | Interval of the reads when the server has no channel, 0 to never poll (default: 2). |
| --study | string |  | Study Instance UID. |
| --timeout | integer | 60 | Stop after that many seconds (default: 60). |
| --url | string |  | DICOMweb root of the server; without it the server is the one the loaded --study came from. |

| Result | Type | Description |
|---|---|---|
| study | string | Study Instance UID |
| channel | boolean | true when the notification channel answered |
| events | object[] | event reports: eventType and workitem |
| workitems | object[] | without a channel: the rows that changed |


## video

Videos (endoscopy, surgery, ultrasound recordings stored as MPEG-2, H.264 or HEVC) played in a pane of the 2D viewer: play and pause, go to a time or a frame, the rate, the loop and the sound, the capture of the frame shown into the study, the export of the video or of a clip as a file, and what this computer can decode.

### video:backends (since 5.0)

What plays videos on this computer, for a support request: the video framework Weasis found and its version, the decoders it has for each coding, the H.264 encoder that writes the MP4 files of an export (absent when there is none), whether clips can be cut, whether the site keeps the videos out of the views, and the external player found (VLC) and the program that opens a video outside Weasis (opensWith; absent when the system chooses by the type of the file).

Usage: `video:backends [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### video:capture (since 5.0)

Keeps the frame shown as an image of the study: a Secondary Capture in the series of the captures of the video, which references the video and the frame. A video that plays stops on the frame. A frame captured before is not captured twice (added is false).

Usage: `video:capture [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### video:export (since 5.0)

Writes the video of a pane as a video file, the stream as it is in the DICOM object, not decoded and not encoded again. The extension of --out is the one of the stream (file.kind in the answer of a first call tells it): mp4, mpg, ts, m2v, h264 or h265. With --from and --to, in seconds, only that clip is written: from an MP4 video alone, to an .mp4 file; it begins on the key frame at or before --from, so the answer tells the range really written. The pixels are written as they are: a name burned in the pictures leaves with the file.

Usage: `video:export [-h] [--force] [--json] [--fields=<names>] [--from=<number>] --out=<output-path> [--pane=<pane-index>] [--to=<number>] [--view=<view-id>]`

Needs: file write, export dicom

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace the file when it exists and was not written by this session. |
| --from | number |  | Start of the clip, in seconds from the start of the video. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | The file to write, with the extension of the stream. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --to | number |  | End of the clip, in seconds from the start of the video. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### video:info (since 5.0)

The video of a pane and its player: the coding, the number of frames, the length, the frame rate, whether it has sound; whether it plays, the time and the frame shown, the rate, the loop and the sound.

Usage: `video:info [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### video:pause (since 5.0)

Stops the video of a pane on the frame shown.

Usage: `video:pause [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### video:play (since 5.0)

Plays the video of a pane from the frame shown; a video at its end starts again.

Usage: `video:play [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### video:seek (since 5.0)

Shows a frame of the video of a pane: the frame of --frame, the one at --time, the one --step frames after (or before, with a negative number) the frame shown, or '--at start' and '--at end'. A video that plays goes on from there. A video that cannot go back by frames (player.canStepBack) takes the nearest place it can reach: read the frame it answers.

Usage: `video:seek [-h] [--json] [--at=<start|end>] [--fields=<names>] [--frame=<n>] [--pane=<pane-index>] [--step=<n>] [--time=<number>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --at | string |  | The first or the last frame of the video. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --frame | integer |  | Number of the frame, from 1. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --step | integer |  | Number of frames to go forward, negative to go back. |
| --time | number |  | Seconds from the start of the video. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### video:set (since 5.0)

Changes how the video of a pane plays: its rate, the loop, the sound and its loudness. With no argument it reports the state unchanged. The loop, the sound and the loudness are kept for the next videos.

Usage: `video:set [-h] [--json] [--fields=<names>] [--loop=<on|off>] [--loudness=<n>] [--pane=<pane-index>] [--rate=<number>] [--sound=<on|off>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --loop | string |  | Whether the video starts again when it ends. |
| --loudness | integer |  | Level of the sound, from 0 to 100. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --rate | number |  | 0.25, 0.5, 1, 2 or 4; 1 is the pace of the video. |
| --sound | string |  | Whether the sound track is heard. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |


## view2d

Display of a 2D DICOM view: zoom, window/level, pan, scrolling, grid, mouse action, and the agent verbs capture, stats, probe, profile and measure. Every verb works on the pane given by --view and --pane, the selected one by default, and returns its display state.

### view2d:annotate (since 5.0)

Adds a text annotation on the AI layer of a pane: with --at it points at that place with an arrow, with --label-at alone it is a caption, text where you put it and nothing else drawn.

Usage: `view2d:annotate [-h] [--canvas] [--json] [--at=<image-point>] [--fields=<names>] [--label-at=<image-point>] [--pane=<pane-index>] [--space=<space>] --text=<text> [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --at | image-point |  | Place the annotation points at; without it the text stands alone. |
| --canvas | boolean |  | Coordinates are canvas pixels (as in a capture) instead of image pixels. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --label-at | image-point |  | Position of the text itself (default: above and right of --at). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --space | string |  | What the coordinates are: image (default) for image pixels, canvas for the pixels of the pane, capture:<id> for the pixels of the file a capture wrote (the 'capture' of its result), capture:<id>:norm for 0 to 1000 across the width and the height of that file. (since 5.0) |
| --text | string |  | Text to show. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:capture (since 5.0)

Renders a view as displayed (window/level, annotations, identity masking) into a PNG or JPEG file and returns how image pixels map to the capture; --frame image renders the image alone at its own size, for exact comparisons.

Usage: `view2d:capture [-h] [--force] [--json] [--coordinate-grid[=<pixels>]] [--annotations=<on|off>] [--crop=<canvas-rect>] [--fields=<names>] [--frame=<frame>] [--from=<image-index>] [--max-pixels=<n>] [--montage=<rows>x<cols>] --out=<output-path> [--pane=<pane-index>] [--scope=<view|layout|window>] [--step=<images>] [--to=<image-index>] [--view=<view-id>]`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --annotations | enum |  | Text, scale, orientation, drawings and cross-lines: on or off (default: as displayed for the canvas, off for the image frame). (since 5.0) |
| --coordinate-grid | integer |  | Draw a line every so many pixels of the file on both axes, each labeled with its coordinate, to read positions from and pass back with --space capture:<id> (no value: about eight lines). (since 5.0) |
| --crop | canvas-rect |  | Crop to this region of the canvas before scaling. (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace the file when it exists and was not written by this session. (since 5.0) |
| --frame | enum | canvas | canvas (default): the pane as displayed, its size and zoom; image: one pixel per displayed image pixel, whatever the pane, the zoom and the pan. (since 5.0) |
| --from | image-index |  | First image of a montage, from 1 (default: 1). (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --max-pixels | integer |  | Downscale so the file has at most this many pixels (default: 2000000 for the canvas, none for the image frame). |
| --montage | string |  | One file with several images of the series as tiles, each labeled with its image index, to find the image of interest in one call: 4x4 shows sixteen of them, spread over the series unless --from, --to or --step say otherwise. The pane comes back to the image it showed. (since 5.0) |
| --out | output-path |  | File to write; the extension selects PNG or JPEG (.jpg). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --scope | enum | view | What the file shows: the pane (default), the whole layout of the view, or the application window as displayed; --crop, --frame and --annotations apply to the pane only. (since 5.0) |
| --step | integer |  | Images between two tiles of a montage (default: what spreads the tiles from the first image to the last). (since 5.0) |
| --to | image-index |  | Last image of a montage (default: the last of the series). (since 5.0) |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:cine (since 5.0)

Plays the series of a pane as a loop, or pauses it on its image. Each pane has its own loop and its own rate, and a pane plays whether it is selected or not; panes linked by the scroll synchronization share one loop. --all acts on every pane of the viewer that holds more than one image. The state of the viewer is returned, with the cine state of each pane; with no argument nothing changes.

Usage: `view2d:cine [-h] [--all] [--json] [--whole] [--all-frames=on|off] [--axis=<axis>] [--factor=<factor>] [--fields=<names>] [--from=<image-index>] [--link=<cine-link>] [--pane=<pane-index>] [--rate=<fps>] [--sweep=on|off] [--to=<image-index>] [--view=<view-id>] [start|stop|toggle]`

| Parameter | Type | Description |
|---|---|---|
| start\|stop\|toggle | enum | start, stop, toggle. |

| Option | Type | Default | Description |
|---|---|---|---|
| --all | boolean |  | Every pane of the viewer instead of one; toggle then stops all the panes when one plays. |
| --all-frames | enum |  | on shows each image and plays slower when the display cannot keep the rate, off follows the clock and skips late images. |
| --axis | enum |  | For a series with a time axis: time plays over its phases at the slice the pane is on (default), space plays through the slices of the phase shown. |
| --factor | number |  | Rate as a multiple of the rate of the object, 1 being that rate. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --from | image-index |  | First image of the loop, from 1. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --link | enum |  | none lets each pane play at its own rate, frame makes all the panes that play show the same image of their loop at the rate of the selected pane; linked panes pause and resume together. It applies to every 2D viewer. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --rate | number |  | Frames per second, from 0.5 to 120 (default: the rate of the object). |
| --sweep | enum |  | on plays to the last image then back to the first, off loops. |
| --to | image-index |  | Last image of the loop, from 1. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |
| --whole | boolean |  | Plays the range of the object again, after --from or --to. |

### view2d:clear-ai (since 5.0)

Removes every graphic drawn by the agent in the view, or only those of --id; an id the view no longer holds is ignored.

Usage: `view2d:clear-ai [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>] [--id=<graphic-id>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --id | graphic-id |  | Graphic to remove, from 'graphics' or the verb that drew it; repeatable. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:curve (since 5.0)

The values of a region over the phases of a dynamic series (time-intensity curve): the region is measured at the slice the pane shows in every phase, on the stored values through the modality lookup of each image, and the answer gives the mean, minimum, maximum and standard deviation by phase with what is read from the curve: baseline, peak, time to peak, enhancement, wash-in, wash-out and the pattern after the peak (persistent, plateau, washout), which describes the curve and concludes nothing about the tissue. --out also writes the curve as CSV.

Usage: `view2d:curve [-h] [--canvas] [--force] [--json] [--baseline=<phases>] [--fields=<names>] [--out=<output-path>] [--pane=<pane-index>] [--space=<space>] [--view=<view-id>] (--ellipse=<image-rect> | --graphic=<graphic-id> | --polygon=<image-polygon> | --rect=<image-rect>)`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --baseline | integer |  | Number of leading phases whose mean is the baseline (default: the phases before the injection when its time is known, else the first phase). |
| --canvas | boolean |  | Coordinates are canvas pixels (as in a capture) instead of image pixels. |
| --ellipse | image-rect |  | Ellipse inscribed in this rectangle. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace the file when it exists and was not written by this session. |
| --graphic | graphic-id |  | Id of an existing area graphic of the view, from 'graphics'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | Also writes the curve to this CSV file: one line per phase. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --polygon | image-polygon |  | Polygon vertices as x,y pairs (three at least). |
| --rect | image-rect |  | Axis-aligned rectangle, in image pixels unless --canvas is given. |
| --space | string |  | What the coordinates are: image (default) for image pixels, canvas for the pixels of the pane, capture:<id> for the pixels of the file a capture wrote (the 'capture' of its result), capture:<id>:norm for 0 to 1000 across the width and the height of that file. (since 5.0) |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| target | object | the view and pane the command resolved |
| phaseCount | integer | the number of phases |
| timeUnit | string | s or ms; absent when times holds indexes |
| unit | string | UCUM code of the value unit, when it has one |
| times | array | the position of each phase on the time axis |
| mean | array | the mean of the region by phase; null where unread |
| minimum | array | the smallest value of the region by phase |
| maximum | array | the largest value of the region by phase |
| deviation | array | the standard deviation of the region by phase |
| relative | array | the mean relative to the baseline in percent, 0 at the baseline |
| baselinePhases | integer | the leading phases averaged as baseline |
| baseline | number | the mean of the baseline phases |
| peak | number | the value the furthest from the baseline |
| peakPhase | integer | the phase of the peak, from 1 |
| peakTime | number | the position of the peak on the time axis |
| timeToPeak | number | from the last baseline phase to the peak |
| enhancement | number | the peak relative to the baseline in percent; negative for a signal drop |
| washIn | number | the steepest change between two phases up to the peak, per time unit |
| washOut | number | the change from the peak to the last phase, in percent of the peak |
| pattern | string | persistent, plateau, washout or none: the curve after its peak |
| file | string | the CSV file written, with --out |

### view2d:export-cine (since 5.0)

Writes the images of the series a pane shows as an animation, frame by frame as the pane displays them (window/level, annotations, identity masking): --out names the file and its format (.apng or .png, .gif, or .dcm for a DICOM Secondary Capture that can be imported next to the study); the verb returns once the file is written.

Usage: `view2d:export-cine [-h] [--force] [--json] [--fields=<names>] [--first=<image-index>] [--last=<image-index>] --out=<output-path> [--pane=<pane-index>] [--rate=<fps>] [--scale=<factor>] [--scope=<view|layout|window>] [--step=<images>] [--view=<view-id>]`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --first | image-index |  | First image of the loop, from 1 (default: the first of the series). |
| --force | boolean |  | Replace the file when it exists and was not written by this session. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --last | image-index |  | Last image of the loop (default: the last of the series). |
| --out | output-path |  | File to write; the extension selects APNG (.apng, .png), GIF, DICOM (.dcm), or MP4 (.mp4) where the computer has an H.264 encoder. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --rate | number |  | Frames per second of the animation (default: the cine speed of the pane). |
| --scale | number | 1.0 | Size of the frames against the display, 0.1 to 1 (default: 1). |
| --scope | enum | view | What each frame shows: the pane (default), the whole layout, or the window. |
| --step | integer | 1 | Images skipped between two frames (default: 1, every image). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| target | object | the view and pane exported |
| target.view | view-id | the view |
| target.pane | pane-index | the pane in its grid |
| target.series | series-uid | the series shown |
| file | string | the file written |
| format | string | apng, gif or dcm |
| frames | integer | frames written |
| durationMs | integer | length of the animation |
| frameDurationMs | integer | milliseconds per frame |
| width | integer | width of a frame |
| height | integer | height of a frame |
| scope | string | view, layout or window |
| first | integer | first image of the loop |
| last | integer | last image of the loop |
| step | integer | images between two frames |

### view2d:flip (since 5.0)

Mirrors the image of a pane and returns its display state; with no argument the state is returned unchanged. A vertical flip is the horizontal one turned by 180°, the form DICOM presentation states use.

Usage: `view2d:flip [-h] [--json] [--axis=<flip-axis>] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>] [on|off]`

| Parameter | Type | Description |
|---|---|---|
| on\|off | enum | on, off. |

| Option | Type | Default | Description |
|---|---|---|---|
| --axis | enum | horizontal | horizontal or vertical (default: horizontal). (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:fusion (since 5.0)

Blends another series of the study over the one a pane shows (PET over CT, SPECT over MR...): --series starts or replaces the overlay, --color-map and --opacity change the blend, --off removes it; the display state returns the blend under 'blend'. With no argument the state is returned unchanged.

Usage: `view2d:fusion [-h] [--json] [--off] [--color-map=<color-map-id>] [--fields=<names>] [--opacity=<0-1>] [--pane=<pane-index>] [--series=<series-uid>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --color-map | string |  | Color map of the overlay, from 'color:maps'. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --off | boolean |  | Removes the overlay. |
| --opacity | number |  | Opacity of the overlay, 0 transparent to 1 opaque. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --series | series-uid |  | The overlay series, from 'dicom:list'; it must share the frame of reference. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:graphics (since 5.0)

Lists the graphics of the view: id, type, layer, vertices and measurements, so measured values come from the viewer rather than from a picture.

Usage: `view2d:graphics [-h] [--json] [--no-measurements] [--after=<n>] [--fields=<names>] [--layer=<layer-name>] [--limit=<n>] [--pane=<pane-index>] [--view=<view-id>]`

Produces: `graphic-id`

| Option | Type | Default | Description |
|---|---|---|---|
| --after | integer |  | Skip the first n entries, as the previous answer's 'next' says. (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --layer | layer-name |  | Only the graphics of this layer name, e.g. AI. |
| --limit | integer |  | At most this many entries (default: all of them). (since 5.0) |
| --no-measurements | boolean |  | Skip the measurement values. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| target | object | the view and pane the command resolved |
| target.view | view-id | the view |
| target.pane | pane-index | the pane in its grid |
| target.viewerType | string | the viewer type id |
| target.series | series-uid | the series the pane shows |
| target.image | image-index | the image shown, from 1 |
| target.imageCount | integer | images of the series |
| graphics | array | the graphics of the image |
| graphics[].id | graphic-id | the graphic id |
| graphics[].type | string | the graphic type |
| graphics[].layer | object | the layer of the graphic |
| graphics[].layer.name | layer-name | the layer name |
| graphics[].layer.type | string | the layer type |
| graphics[].points | array | the points in image pixels, as x,y pairs |
| graphics[].labels | array | the labels drawn next to the graphic |
| graphics[].measurements | array | the measured values of the graphic |
| graphics[].measurements[].key | string | stable name of the measurement |
| graphics[].measurements[].name | string | English name |
| graphics[].measurements[].value | number | the value |
| graphics[].measurements[].unit | string | UCUM code of the unit |
| graphics[].measurements[].provenance | object | where the calibration comes from |
| total | integer | graphics before the window |
| truncated | boolean | true when the window cut the list |
| next | integer | offset of the next window, when truncated |

### view2d:grid

Grid of panes of a viewer: with no argument it lists the grids of its layout menu, the same on every screen, with the layouts of the user (user.<n>); --panes and --grid apply one and return the state of the viewer, --best-for answers without changing anything. A 2D viewer also takes any uniform grid <rows>x<cols>, such as 3x4, that the menu does not list. An unknown grid id fails.

Usage: `view2d:grid [-h] [--json] [--fields=<names>] [--view=<view-id>] [--best-for=<n> | --grid=<grid-id> | --panes=<n>]`

Produces: `grid-id`

| Option | Type | Default | Description |
|---|---|---|---|
| --best-for | integer |  | Returns the best grid for this number of panes without applying it. (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --grid | grid-id |  | Applies this grid, by id from the bare verb. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --panes | integer |  | Applies the best grid for this number of panes. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| grids | array | the grids the view offers, when none was applied |
| grids[].grid | grid-id | the grid id |
| grids[].panes | integer | panes of the grid |
| grids[].selected | boolean | true for the grid in use |
| grid | grid-id | the grid applied, when one was |
| panes | integer | panes of the grid applied |

### view2d:hang (since 5.0)

Hangs series in the cells of a viewer in one call: --grid picks the grid, each --cell puts a series in a cell (an empty value clears it), --tiled tiles a cell, --sync and --select set the synchronization and the selected cell; --file applies a layout saved by 'workspace:save'. The state of the viewer is returned. With no argument the current layout is returned, in the form --file takes.

Usage: `view2d:hang [-h] [--json] [--fields=<names>] [--file=<input-path>] [--grid=<grid-id>] [--select=<cell>] [--sync=<sync-mode>] [--view=<view-id>] [--cell=<cell>=<series-uid>]... [--tiled=<cell>=<rows>x<cols>]...`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --cell | string |  | Series shown in that cell, from 1; an empty value clears the cell. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --file | input-path |  | A layout written by 'workspace:save' or by this verb without argument. |
| --grid | grid-id |  | Grid to apply, by id from 'grid'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --select | integer |  | Cell to select, from 1. |
| --sync | enum |  | none, stack or tile, among the modes the viewer offers. |
| --tiled | string |  | Tiles of that cell; 1x1 returns it to a single image. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:match (since 5.0)

Compares a graphic of the view with a reference point or region and returns how far and how much they agree: the distance of its center and of its closest vertex, whether one is inside the other or touches it, and how much two areas overlap, with the measured values of the graphic. What a lesson checks when it asks the person to mark a place or to outline a region. With no --graphic it takes the last graphic that a command did not draw. It changes nothing.

Usage: `view2d:match [-h] [--json] [--fields=<names>] [--graphic=<graphic-id>] [--pane=<pane-index>] [--view=<view-id>] (--point=<image-point> | --polygon=<image-polygon> | --rect=<image-rect>)`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --graphic | graphic-id |  | The graphic to compare, from 'graphics' or from the event graphic:completed (default: the last one that a command did not draw). |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --point | image-point |  | A point in image pixels: the place to mark. |
| --polygon | image-polygon |  | A region as polygon vertices in image pixels (three at least). |
| --rect | image-rect |  | A rectangle in image pixels: the region to find or to outline. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| target | object | the view, the pane and the image shown |
| graphic | graphic-id | the graphic compared |
| type | string | its type |
| center | array | the center of its bounds, in image pixels |
| distance | number | from that center to the reference point, or to the center of the reference region, in the spatial unit of the viewer |
| nearest | number | from its closest vertex to the same point |
| unit | string | UCUM code of the unit of both distances |
| distancePixels | number | the distance in image pixels |
| nearestPixels | number | the nearest in image pixels |
| inside | boolean | true when the center of the graphic is in the reference region; with a reference point, true when the point is in the area of the graphic |
| touches | boolean | with a reference region: true when a vertex of the graphic is in it, as the end of a line or the tip of an arrow that points at it |
| overlap | number | for an area graphic and a reference region: the area in common over the area of both together, from 0 to 1 |
| measurements | array | the measured values of the graphic, as 'graphics' gives them: key, name, value, unit |

### view2d:measure (since 5.0)

Draws a measurement on the AI layer of the view and returns its values, in the spatial unit of the viewer (mm when the image is calibrated).

Usage: `view2d:measure [-h] [--canvas] [--json] [--fields=<names>] [--pane=<pane-index>] --points=<image-polygon> [--space=<space>] [--tool-key=<key>] [--type=<type>] [--view=<view-id>]`

Produces: `graphic-id`

| Option | Type | Default | Description |
|---|---|---|---|
| --canvas | boolean |  | Coordinates are canvas pixels (as in a capture) instead of image pixels. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --points | image-polygon |  | Vertices as x,y pairs; rectangle and ellipse take two opposite corners. |
| --space | string |  | What the coordinates are: image (default) for image pixels, canvas for the pixels of the pane, capture:<id> for the pixels of the file a capture wrote (the 'capture' of its result), capture:<id>:norm for 0 to 1000 across the width and the height of that file. (since 5.0) |
| --tool-key | string |  | A tool key from 'measure:tools', for the tools --type does not name. |
| --type | enum |  | LINE, POLYLINE, RECTANGLE, ELLIPSE, CIRCLE, POLYGON, ANGLE; or --tool-key for any tool of the registry. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| target | object | the view and pane the command resolved |
| target.view | view-id | the view |
| target.pane | pane-index | the pane in its grid |
| target.viewerType | string | the viewer type id |
| target.series | series-uid | the series the pane shows |
| target.image | image-index | the image shown, from 1 |
| target.imageCount | integer | images of the series |
| id | graphic-id | the graphic drawn |
| type | string | the graphic type |
| layer | object | the layer of the graphic |
| layer.name | layer-name | the layer name, AI for a remote caller |
| layer.type | string | the layer type |
| measurements | array | the measured values of the graphic |
| measurements[].key | string | stable name of the measurement |
| measurements[].name | string | English name |
| measurements[].value | number | the value |
| measurements[].unit | string | UCUM code of the unit |
| measurements[].provenance | object | where the calibration comes from |

### view2d:mouse-action

Binds an action to a mouse button and returns the bindings; with no action the current ones are returned unchanged.

Usage: `view2d:mouse-action [-h] [--json] [--action=<mouse-action-type>] [--button=<mouse-button>] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --action | enum |  | sequence, time, window-level, zoom, pan, rotation, crosshair, measure, draw, context-menu or none. (since 5.0) |
| --button | enum | left | left, middle, right or wheel (default: left). (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### view2d:pan

Moves the image inside a pane by an offset in canvas pixels and returns its display state; with no argument the state is returned unchanged.

Usage: `view2d:pan [-h] [--json] [--dx=<canvas-pixels>] [--dy=<canvas-pixels>] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --dx | integer |  | Horizontal offset, positive to the right. (since 5.0) |
| --dy | integer |  | Vertical offset, positive downwards. (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:phase (since 5.0)

Moves a pane through time: shows another phase of a series acquired several times over the same anatomy (dynamic contrast, perfusion, gated cardiac phases), at the slice the pane is on. The window, the zoom and the graphics are kept, the panes of the same series linked to it follow, and a loop playing over time is paused. The state of the pane is returned with phase, phaseCount and time; with no argument nothing changes. 'view2d:time-axis' lists the phases.

Usage: `view2d:phase [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>] [--by=<phases> | --phase=<phase>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --by | integer |  | Moves by this many phases, negative towards the first one; a gated series wraps around. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --phase | integer |  | Phase to show, from 1. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:preset (since 5.0)

Applies a window/level preset to a pane and returns its display state, or lists the presets of its image when none is given. The presets belong to the image, so the pane given by --view and --pane is selected first.

Usage: `view2d:preset [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--preset=<preset-id>] [--view=<view-id>]`

Produces: `preset-id`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --preset | preset-id |  | Preset id, or its name: in English or as the viewer shows it. (since 5.0) |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| presets | array | the presets of the series, the selected one marked |
| presets[].preset | preset-id | the preset id |
| presets[].name | string | English name |
| presets[].selected | boolean | true for the preset applied |
| presets[].window | window-width | the window width |
| presets[].level | window-center | the window center |

### view2d:probe (since 5.0)

The value of one image pixel in the image value unit, e.g. HU, without a capture: the pixel the point falls in, and whether it is inside the image. A color image answers its red, green and blue channels.

Usage: `view2d:probe [-h] [--canvas] [--json] --at=<image-point> [--fields=<names>] [--pane=<pane-index>] [--space=<space>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --at | image-point |  | The place to read, x,y in image pixels unless --canvas is given. |
| --canvas | boolean |  | Coordinates are canvas pixels (as in a capture) instead of image pixels. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --space | string |  | What the coordinates are: image (default) for image pixels, canvas for the pixels of the pane, capture:<id> for the pixels of the file a capture wrote (the 'capture' of its result), capture:<id>:norm for 0 to 1000 across the width and the height of that file. (since 5.0) |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| target | object | the view and pane the command resolved |
| point | object | the image pixel read: x, y |
| inside | boolean | false when the point is outside the image |
| value | number | the value of a monochrome pixel |
| color | object | the red, green and blue of a color pixel |
| unit | string | UCUM code of the value unit, when it has one |

### view2d:profile (since 5.0)

The pixel values along a line or a polyline, in the image value unit, e.g. HU: one call in place of a region read pixel by pixel, to find an edge or a peak. The samples are at equal steps of the path, both ends included; a sample outside the image is null.

Usage: `view2d:profile [-h] [--canvas] [--json] [--fields=<names>] [--pane=<pane-index>] --points=<image-polygon> [--samples=<n>] [--space=<space>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --canvas | boolean |  | Coordinates are canvas pixels (as in a capture) instead of image pixels. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --points | image-polygon |  | The path as x,y pairs: two for a line, more for a polyline; image pixels unless --canvas is given. |
| --samples | integer |  | Number of values, 2 to 2048 (default: one per image pixel crossed). |
| --space | string |  | What the coordinates are: image (default) for image pixels, canvas for the pixels of the pane, capture:<id> for the pixels of the file a capture wrote (the 'capture' of its result), capture:<id>:norm for 0 to 1000 across the width and the height of that file. (since 5.0) |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| target | object | the view and pane the command resolved |
| points | array | the vertices of the path in image pixels: x, y |
| samples | integer | the number of values |
| lengthPixels | number | the length of the path in image pixels |
| length | object | the length of the path as value and unit, in the spatial unit of the image |
| values | array | the values of a monochrome image, from the first point to the last |
| color | object | for a color image, the values as three arrays: red, green, blue |
| unit | string | UCUM code of the value unit, when it has one |
| minimum | number | the smallest value of a monochrome path |
| maximum | number | the largest value |
| mean | number | the mean of the values inside the image |

### view2d:redo (since 5.0)

Redoes the last undone change of the drawings of a pane.

Usage: `view2d:redo [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:reset

Puts the display of a pane back as the image opened, whole or part by part, and returns its state; with no argument the state is returned unchanged.

Usage: `view2d:reset [-h] [--all] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>] [--part=<reset-part>]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --all | boolean |  | Reset everything to the original display. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --part | enum | [] | The part of the display to reset: window-level, zoom, pan or rotation; repeat it for several. (since 5.0) |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:rotate (since 5.0)

Turns the image of a pane clockwise and returns its display state; with no argument the state is returned unchanged.

Usage: `view2d:rotate [-h] [--json] [--by=<degrees>] [--degrees=<degrees>] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --by | integer |  | Turns by this many degrees, negative counter-clockwise. (since 5.0) |
| --degrees | degrees |  | Absolute angle, clockwise; any integer, reduced to 0-359. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:scroll

Moves through the images of the series a pane shows, and stops a cine loop that is playing, so the pane stays on the image asked for; with no argument the current position is returned unchanged.

Usage: `view2d:scroll [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>] [--by=<images> | --image=<image-index>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --by | integer |  | Moves by this many images, negative towards the first one. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --image | image-index |  | Image to show, from 1. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:slab (since 5.0)

Shows a pane through a thick slab, as the Slab menu does: a projection (mip, minip or mean) over a thickness in mm around the current image of a stack or the plane of an MPR view; 'none' comes back to plain slices. Waits until the slab is built and returns the display state of the pane with its slab; with no argument the state is returned unchanged.

Usage: `view2d:slab [-h] [--json] [--fields=<names>] [--mode=<slab-mode>] [--pane=<pane-index>] [--thickness=<mm>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --mode | enum |  | none, mip, minip or mean (default: mip when a thickness is given). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --thickness | number |  | Thickness of the slab in mm, rounded to whole images or voxels (default: the current one, or 10 mm). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:sort (since 5.0)

Orders the images of the stack a pane shows, by a sort key and a direction, and returns the display state ('sort', 'inverseStack'); with no argument the state is returned unchanged. 'slice-position' orders along the positive patient axis whatever the acquisition direction (feet to head for an axial stack, right to left, front to back), so --inverse true reads head to feet.

Usage: `view2d:sort [-h] [--json] [--fields=<names>] [--inverse=<true|false>] [--key=<sort-key>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --inverse | boolean |  | Reads the stack backwards. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --key | string |  | instance, slice-position, slice-location, content-time, acquisition-time, b-value. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:stats (since 5.0)

Pixel statistics of a region (min, max, mean, median, standard deviation, ...) in the image value unit, e.g. HU, plus the region geometry in the spatial unit.

Usage: `view2d:stats [-h] [--canvas] [--json] [--bins=<n>] [--fields=<names>] [--pane=<pane-index>] [--space=<space>] [--view=<view-id>] (--ellipse=<image-rect> | --graphic=<graphic-id> | --polygon=<image-polygon> | --rect=<image-rect>)`

| Option | Type | Default | Description |
|---|---|---|---|
| --bins | integer |  | Also the histogram of the region: the count of pixels in this many bins of equal width, 2 to 256, from the smallest value of the region to the largest. (since 5.0) |
| --canvas | boolean |  | Coordinates are canvas pixels (as in a capture) instead of image pixels. |
| --ellipse | image-rect |  | Ellipse inscribed in this rectangle. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --graphic | graphic-id |  | Id of an existing area graphic of the view, from 'graphics'. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --polygon | image-polygon |  | Polygon vertices as x,y pairs (three at least). |
| --rect | image-rect |  | Axis-aligned rectangle, in image pixels unless --canvas is given. |
| --space | string |  | What the coordinates are: image (default) for image pixels, canvas for the pixels of the pane, capture:<id> for the pixels of the file a capture wrote (the 'capture' of its result), capture:<id>:norm for 0 to 1000 across the width and the height of that file. (since 5.0) |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:sync

Sets how the panes of a viewer follow each other and returns its state: none turns the synchronization off, another mode turns it on; with no argument the state is returned unchanged.

Usage: `view2d:sync [-h] [--json] [--fields=<names>] [--mode=<sync-mode>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --mode | enum |  | none, stack or tile, among the modes the viewer offers. (since 5.0) |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:time-axis (since 5.0)

Lists the time axis of the series a pane shows: its phases with their number of images and their position in time, what decided the grouping (provenance), the unit (s from the origin, or ms from the R wave of a gated series) and whether the pane is navigated along time. A series that stays a plain stack tells why in plainReason.

Usage: `view2d:time-axis [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:time-map (since 5.0)

Computes a map over time of the dynamic series of the pane, as a derived series of one image per slice listed in its study: every pixel holds what the curve of that pixel over the phases gives, by the definitions of view2d:curve. The maps are peak-enhancement (percent of the baseline), time-to-peak (unit of the time axis), wash-in (value per time unit) and wash-out (percent of the peak). A pixel whose baseline is under the threshold is 0. The values are 32-bit floats. The same map asked again is not computed again.

Usage: `view2d:time-map [-h] [--json] [--open] [--baseline=<phases>] [--fields=<names>] --map=<name> [--pane=<pane-index>] [--threshold=<percent>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --baseline | integer |  | Number of leading phases whose mean is the baseline (default: the phases before the injection when its time is known, else the first phase). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --map | string |  | peak-enhancement, time-to-peak, wash-in or wash-out. |
| --open | boolean |  | Also shows the map in the pane. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --threshold | number |  | A pixel is 0 when its baseline is under this share of the largest baseline of the middle slice (default: 10). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| series | string | the Series Instance UID of the map |
| map | string | the map computed |
| unit | string | the unit of its values, when it has one |
| imageCount | integer | its number of images, one per slice |
| phaseCount | integer | the number of phases it was computed from |
| baselinePhases | integer | the leading phases averaged as baseline |
| threshold | number | the baseline value under which a pixel is 0, in the unit of the images |
| minimum | number | 1st percentile of the middle image, zeros out |
| maximum | number | 99th percentile of the middle image |
| target | object | the pane the map is shown in, with --open |

### view2d:time-tiles (since 5.0)

Tile over time: the viewer takes a grid whose panes show the series of a pane at the slice it is on and at successive phases. The panes scroll through the slices together and keep their distance in time when one of them changes phase. The state of the viewer is returned, each pane with its phase.

Usage: `view2d:time-tiles [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--panes=<n>] [--phase=<phase>] [--step=<phases>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --panes | integer | 4 | Number of panes, 2 to 12 and the phases of the series at most (default: 4). |
| --phase | integer |  | Phase of the first pane, from 1 (default: the phase the pane is on). |
| --step | integer | 1 | Phases between two panes (default: 1). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:undo (since 5.0)

Undoes the last change of the drawings of a pane (a graphic added, moved, resized, deleted or pasted, by the mouse or by a command) and returns whether something was undone and what remains to undo or redo. Closing a view or changing its series clears the history.

Usage: `view2d:undo [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:viewport (since 5.0)

Viewport of a pane: --tiled shows its series on a grid of tiles, --stack returns it to one image; the state of the viewer, with its cells, is returned. With no argument the state is returned unchanged.

Usage: `view2d:viewport [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>] [--stack | --tiled=<rows>x<cols>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --stack | boolean |  | Returns the pane to a single image. (since 5.0) |
| --tiled | string |  | Shows the series of the pane on this grid of tiles, successive images; rows then columns, as in the grid ids (1x2 is one row of two). (since 5.0) |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### view2d:window-level

Window and level of a pane: absolute with --window and --level, relative with --window-by and --level-by in slider steps (range 4096). With no argument the state is returned unchanged.

Usage: `view2d:window-level [-h] [--json] [--fields=<names>] [--level-by=<steps>] [--pane=<pane-index>] [--view=<view-id>] [--window-by=<steps>] [--window=<window-width> --level=<window-center>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --level | window-center |  | Centre of the window, in the unit of the pixels. (since 5.0) |
| --level-by | integer |  | Raises the level by this many slider steps, negative to lower it. (since 5.0) |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |
| --window | window-width |  | Width of the window, in the unit of the pixels. (since 5.0) |
| --window-by | integer |  | Widens the window by this many slider steps, negative to narrow it. (since 5.0) |

### view2d:zoom

Changes the zoom of a pane and returns its display state; with no argument the state is returned unchanged.

Usage: `view2d:zoom [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>] [--by=<steps> | --fit=<zoom-fit> | --set=<magnification>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --by | integer |  | Moves the zoom slider by this many steps, negative to zoom out. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --fit | enum |  | default, real-size or best-fit. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --set | magnification |  | Magnification, 1 being one image pixel per canvas pixel. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### Events of view2d:

| Event | Since | Payload | Description |
|---|---|---|---|
| `view2d:image.changed` (coalesced) | 5.0 | view: view-id, series: string, imageIndex: integer | The selected pane of a viewer shows another image. |
| `view2d:series.changed` | 5.0 | view: view-id, pane: integer, series: string | A pane of a viewer shows another series, or none; whatever opened it. |
| `view2d:windowLevel.changed` (coalesced) | 5.0 | view: view-id, window: number, level: number | Window or level of the selected pane was set. |
| `view2d:windowLevel.changing` (coalesced) | 5.0 | view: view-id, window: number, level: number | Window or level of the selected pane moves under a drag; local subscribers only. |


## view3d

Volume rendering: the capabilities of the renderer on this machine.

### view3d:capture (since 5.0)

Renders a 3D view as displayed into a PNG or JPEG file: the volume with its annotations, or the whole layout or the application window with --scope.

Usage: `view3d:capture [-h] [--force] [--json] [--fields=<names>] [--max-pixels=<n>] --out=<output-path> [--pane=<pane-index>] [--scope=<view|layout|window>] [--view=<view-id>]`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace the file when it exists and was not written by this session. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --max-pixels | integer |  | Downscale so the file has at most this many pixels (default: 2000000). |
| --out | output-path |  | File to write; the extension selects PNG or JPEG (.jpg). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --scope | enum | view | The pane (default), the whole layout of the view, or the application window as displayed. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| target | object | the view and pane captured |
| target.view | view-id | the view |
| target.pane | pane-index | the pane in its grid |
| target.viewerType | string | 3d |
| target.series | series-uid | the series rendered |
| file | string | the file written |
| format | string | png or jpg |
| width | integer | width of the file in pixels |
| height | integer | height of the file in pixels |
| scale | number | the downscale applied, 1 for none |
| scope | string | view, layout or window |

### view3d:export-rotation (since 5.0)

Writes a turn of the volume of a 3D pane as an animation: the view rotates about an axis over --frames frames and each frame is grabbed as displayed (presets, annotations, identity masking); --out names the file and its format (.apng or .png, .gif, or .dcm for a DICOM Secondary Capture that can be imported next to the study); the verb returns once the file is written.

Usage: `view3d:export-rotation [-h] [--force] [--json] [--ping-pong] [--axis=<x|y|z>] [--fields=<names>] [--frames=<n>] --out=<output-path> [--pane=<pane-index>] [--rate=<fps>] [--samples=<n>] [--scale=<factor>] [--scope=<view|layout|window>] [--sweep=<degrees>] [--view=<view-id>]`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --axis | enum |  | Axis of the rotation (default: the one the camera turns about). |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace the file when it exists and was not written by this session. |
| --frames | integer | 72 | Frames of the turn, 4 to 360 (default: 72). |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | File to write; the extension selects APNG (.apng, .png), GIF, DICOM (.dcm), or MP4 (.mp4) where the computer has an H.264 encoder. |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --ping-pong | boolean |  | Come back the same way, so a partial sweep loops without a jump. |
| --rate | number | 24.0 | Frames per second (default: 24). |
| --samples | integer | 512 | Path-traced samples each frame waits for, 1 to 512 (default: all). |
| --scale | number | 1.0 | Size of the frames against the display, 0.1 to 1 (default: 1). |
| --scope | enum | view | What each frame shows: the pane (default), the whole layout, or the window. |
| --sweep | number | 360.0 | Angle covered, 10 to 360 (default: 360, a full turn). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

| Result | Type | Description |
|---|---|---|
| target | object | the view and pane exported |
| target.view | view-id | the view |
| target.pane | pane-index | the pane in its grid |
| target.series | series-uid | the series rendered |
| file | string | the file written |
| format | string | apng, gif or dcm |
| frames | integer | frames written |
| durationMs | integer | length of the animation |
| frameDurationMs | integer | milliseconds per frame |
| width | integer | width of a frame |
| height | integer | height of a frame |
| scope | string | view, layout or window |
| axis | string | x, y or z |
| sweep | number | degrees covered |
| pingPong | boolean | whether the turn comes back |

### view3d:info (since 5.0)

Reports whether volume rendering is available here, the binding and the context it runs on, the graphics adapter and the limits that decide the rendering path.

Usage: `view3d:info [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |


## wave

Waveforms (ECG, hemodynamic and electrophysiology recordings, EEG, EMG, EOG, respiration) shown in the waveform viewer: the layout and scale of the leads, the display filters, the calipers and the intervals they give, the comparison with a previous ECG, and the export of the page or of the measurements.

### wave:cabrera (since 5.0)

Switches the limb leads of a 12-lead ECG between the standard sequence and the Cabrera sequence (aVL, I, -aVR, II, aVF, III).

Usage: `wave:cabrera [-h] [--json] [--off] [--on] [--fields=<names>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --off | boolean |  | Standard sequence. |
| --on | boolean |  | Cabrera sequence. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wave:caliper (since 5.0)

Lists the calipers of the leads with their measures, adds a time caliper on a lead between two instants (--lead, --from, --to in seconds, --label RR, PR, QRS, QT, ST, P or T so that it feeds the interval summary), or removes them all (--clear).

Usage: `wave:caliper [-h] [--clear] [--json] [--fields=<names>] [--from=<number>] [--label=<text>] [--lead=<text>] [--to=<number>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --clear | boolean |  | Remove every caliper of the viewer. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --from | number |  | First instant, in seconds from the start of the recording. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --label | string |  | Interval measured: RR, PR, QRS, QT, ST, P or T. |
| --lead | string |  | Name of the lead as displayed ('channels' of 'wave:info'). |
| --to | number |  | Second instant, in seconds from the start of the recording. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wave:compare (since 5.0)

Puts the previous ECG of the patient beside the one of the viewer (the latest loaded one acquired before it), at the same scale and format; the two views then follow each other. Nothing is queried: only loaded series are candidates. --later accepts a later ECG when none is earlier.

Usage: `wave:compare [-h] [--json] [--later] [--fields=<names>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --later | boolean |  | Accept a later ECG when the patient has none before. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wave:events (since 5.0)

Lists the events of the displayed recording in time order: the annotations of the waveform and those of a structured report that refers to it, each with its index for 'wave:goto --event', its start and end in seconds and its label.

Usage: `wave:events [-h] [--json] [--fields=<names>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wave:export (since 5.0)

Writes what a waveform viewer shows, the kind following the extension of --out: the page of the leads with its patient header as .pdf (vector, at the paper scale), .png or .jpg; the intervals and every caliper as a .csv table; the intervals as a DICOM Structured Report (.dcm, TID 3700 ECG Report with the global measurements and the QTc of the reference formula).

Usage: `wave:export [-h] [--force] [--json] [--fields=<names>] --out=<output-path> [--view=<view-id>]`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace the file when it exists and was not written by this session. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | The file to write: .pdf, .png, .jpg, .csv or .dcm. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wave:filter (since 5.0)

Sets the display filters. Of an ECG: the baseline wander removal, a low-pass and a mains notch, in Hz (0 removes one); they hold for the recording shown, the next one opens unfiltered. Of traces (EEG, EMG...): a high-pass, a low-pass and a notch for the channels of --type, or of every type displayed. The stored samples are never changed; the calipers are measured again. With no argument the display comes back unchanged.

Usage: `wave:filter [-h] [--baseline] [--json] [--no-baseline] [--fields=<names>] [--highpass=<number>] [--lowpass=<number>] [--notch=<number>] [--type=<channel-type>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --baseline | boolean |  | Remove the baseline wander. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --highpass | number |  | High-pass cut-off of traces in Hz, 0 for none. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --lowpass | number |  | Low-pass cut-off in Hz, 0 for none. |
| --no-baseline | boolean |  | Keep the baseline as recorded. |
| --notch | number |  | Mains frequency removed, 50 or 60 Hz, 0 for none. |
| --type | string |  | For traces, the channels the filters apply to: eeg, seeg, eog, emg, ecg or other (default: every type displayed). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wave:format (since 5.0)

Sets the paper format of an ECG: default (the leads stacked over the whole recording), two, two-rhythm, four, four-rhythm, four-rhythm3 (columns of 5 s or 2.5 s, with rhythm strips) or superimposed; --page shows a page of 10 s of a longer recording in the formats in columns. With no argument the display comes back unchanged.

Usage: `wave:format [-h] [--json] [--fields=<names>] [--page=<number>] [--set=<format>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --page | integer |  | Page of 10 s shown by a format in columns, from 1. |
| --set | string |  | default, two, two-rhythm, four, four-rhythm, four-rhythm3 or superimposed. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wave:goto (since 5.0)

Shows a time of the recording: the view scrolls so that it starts at --time, or shows the page of 10 s holding it in a paper format in columns; --event shows an event of 'wave:events', a tenth of the view before its start.

Usage: `wave:goto [-h] [--json] [--event=<n>] [--fields=<names>] [--time=<number>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --event | integer |  | Index of an event from 'wave:events', counting from 1. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --time | number |  | Seconds from the start of the recording. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wave:info (since 5.0)

Describes the waveform of a viewer: the kind of recording, its length, sampling frequency and channels, and its display (layout, format, scale, filters, the seconds shown), the number of calipers and the estimated heart rate.

Usage: `wave:info [-h] [--json] [--fields=<names>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wave:montage (since 5.0)

Displays a referential EEG through a montage: 'none' for the channels as recorded, 'average', 'double-banana', 'transverse', 'seeg-bipolar', or a montage of the user by its name; the state lists those that apply (display.montages). With no argument the display comes back unchanged.

Usage: `wave:montage [-h] [--json] [--fields=<names>] [--set=<name>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --set | string |  | The montage to display, or none. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wave:scale (since 5.0)

Sets the scale of the leads: --speed in mm/s and --amplitude in mm/mV on ECG paper ('fit' for the largest scale showing the whole page, at most 25 mm/s and 10 mm/mV); for traces, --speed in mm/s or --page-seconds for the seconds across the view, and --sensitivity in µV/mm. With no argument the display comes back unchanged.

Usage: `wave:scale [-h] [--json] [--amplitude=<text>] [--fields=<names>] [--page-seconds=<number>] [--sensitivity=<number>] [--speed=<text>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --amplitude | string |  | Amplitude scale of ECG paper in mm/mV (a whole number), or 'fit'. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --page-seconds | number |  | Seconds of signal across the view (traces). |
| --sensitivity | number |  | Sensitivity of the voltage traces in µV/mm, 0 for the automatic one. |
| --speed | string |  | Time scale in mm/s, or 'fit'. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wave:summary (since 5.0)

Gives the intervals of an ECG from its calipers, in milliseconds: heart rate, R-R (from the RR calipers, else the caliper holding the most beats, else the estimate), PR, QRS, QT and the QTc of the four formulas; --qtc picks the reference formula, listed first in the viewer and carried by the report of 'wave:export'.

Usage: `wave:summary [-h] [--json] [--fields=<names>] [--qtc=<text>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --qtc | string |  | Reference QT correction: bazett, fridericia, framingham or hodges. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |


## weasis

The application itself: version, installation and the main window.

### weasis:feedback (since 5.0)

The feedback channel of a preview: the link to the issue form of the 5.0 preview with the version and the platform of this instance filled in, and the discussions category for questions; --open opens the form in the browser.

Usage: `weasis:feedback [-h] [--json] [--open] [--feature=<text>] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --feature | string |  | The feature of the finding, preselected in the form. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --open | boolean |  | Open the form in the default browser. |

| Result | Type | Description |
|---|---|---|
| url | string | The issue form with the version and the platform filled in |
| discussions | string | The discussions category of the preview |
| version | string | The version of this instance |
| preview | boolean | Whether this instance is a preview build |
| platform | string | Operating system, architecture and monitors |
| opened | boolean | Whether the form was opened in the browser |

### weasis:info

Version and installation details, the version being one of the keys. The 4.x option -v still answers with the version alone.

Usage: `weasis:info [-h] [--integrity] [--json] [--plugins] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --integrity | boolean |  | The integrity of the configuration and the plugins: the level reached (signed, digest, none), the signing key, the entries verified and the failures. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --plugins | boolean |  | The loaded-plugins manifest: policy, lock, fingerprint and every plugin. (since 5.0) |

### weasis:masking (since 5.0)

Session masking, which hides who the patient is everywhere on screen: its state with no option, or switched on, off or to another profile. A remote caller may only raise it: switch it on, or to a profile that hides at least as much; what a remote caller reads is masked whatever this says.

Usage: `weasis:masking [-h] [--json] [--fields=<names>] [--profile=<profile-id>] [--session=<on|off>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --profile | string |  | The masking profile to apply, one of the ids of 'profiles'; switches session masking on. |
| --session | enum |  | Switch session masking on or off. |

| Result | Type | Description |
|---|---|---|
| session | boolean | true when session masking is on |
| profile | string | id of the profile of session masking |
| changed | boolean | true when the call changed the state |
| profiles | array | ids of the profiles there are |

### weasis:minimize (since 5.0)

Minimizes the main window and returns its state.

Usage: `weasis:minimize [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### weasis:quit (since 5.0)

Shuts Weasis down and returns once the reply is written; a remote caller confirms with -y, and the instance may forbid it.

Usage: `weasis:quit [-h] [--json] [--fields=<names>]`

Needs: shutdown

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### weasis:record (since 5.0)

Records the display as an animation, as the Record action does: 'start' samples the layout of the selected viewer (or the window with --scope window) into the file of --out at --rate frames per second until 'stop' or --max-seconds, and answers a recording handle; 'stop' closes the file and answers the frames written and the duration. Frames are masked as a capture from the same caller would be.

Usage: `weasis:record [-h] [--force] [--json] [--pointer] [--fields=<names>] [--max-seconds=<s>] [--out=<output-path>] [--rate=<fps>] [--scale=<factor>] [--scope=<layout|window>] <start|stop>`

Needs: file write

| Parameter | Type | Description |
|---|---|---|
| <start\|stop> | enum | start, stop. |

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace the file when it exists and was not written by this session. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --max-seconds | integer | 60 | The recording stops by itself after this long, 1 to 600 (default: 60). |
| --out | output-path |  | File to write (start); the extension selects APNG (.apng, .png), GIF, or MP4 (.mp4) where the computer has an H.264 encoder. |
| --pointer | boolean |  | Draw the mouse pointer on the frames. |
| --rate | number | 12.0 | Samples per second (default: 12). |
| --scale | number | 0.5 | Size of the frames against the display, 0.1 to 1 (default: 0.5). |
| --scope | string | layout | What is recorded: the layout of the selected viewer (default) or the window. |

| Result | Type | Description |
|---|---|---|
| recording | string | the handle of the recording: the file it writes |
| file | string | the file written |
| format | string | apng or gif |
| scope | string | layout or window |
| frames | integer | frames written (stop) |
| durationMs | integer | length of the recording (stop) |
| width | integer | width of a frame |
| height | integer | height of a frame |
| recording | boolean | whether a recording is under way |

### weasis:show (since 5.0)

Brings the main window to the front and returns its state.

Usage: `weasis:show [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### weasis:state (since 5.0)

What a task starts from, in one call: the image views with what each pane shows (series, image, zoom, window/level), the selected view and pane, the loaded patients, studies and series, and whether session masking is on. Replaces workspace:list and dicom:list at the start of a task.

Usage: `weasis:state [-h] [--full] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --full | boolean |  | Also the rotation, flip, pan, sort and blend of each pane, and the windows with their tab groups and tools. |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| version | string | the version of the application |
| masking | object | session masking: session (on or not) and profile |
| selected | object | the selected view and its selected pane |
| views | array | the image views |
| views[].view | view-id | the view id |
| views[].viewerType | string | the viewer type id |
| views[].selected | boolean | true for the selected view |
| views[].grid | grid-id | the grid of the view |
| views[].sync | string | the synchronization mode |
| views[].panes | array | the panes of the view |
| views[].panes[].pane | pane-index | the pane index |
| views[].panes[].selected | boolean | true for the selected pane |
| views[].panes[].series | series-uid | the series shown |
| views[].panes[].image | image-index | the image shown, from 1 |
| views[].panes[].imageCount | integer | images of the series |
| views[].panes[].zoom | number | the zoom factor |
| views[].panes[].windowLevel | object | the window and level applied |
| patients | array | the loaded patients with their studies and series, as dicom:list |
| windows | array | with --full: windows, tab groups and every view, as workspace:list |

### Events of weasis:

| Event | Since | Payload | Description |
|---|---|---|---|
| `weasis:heartbeat` | 5.0 |  | Sent on an idle stream; seq is the last sequence number. |
| `weasis:ready` | 5.0 | version: string, apiVersion: string, profile: string | The plugins are started and the commands answer. |
| `weasis:shutdown` | 5.0 |  | The application is stopping. |
| `weasis:subscriber.dropped` | 5.0 | subscriber: string, dropped: integer, detached: boolean | This subscriber fell behind: the oldest pending events were dropped; one that loses 6144 events without catching up is detached. |
| `weasis:ui.dialog` | 5.0 | id: integer, state: string, kind: string, modal: boolean, level: string, command: string, option: string, title: string | A dialog opened or ended; 'ui:dialogs' lists the open ones with their options. |
| `weasis:ui.modal` | 5.0 | state: string, title: string | A modal dialog opened or closed. |
| `weasis:user.active` (coalesced) | 5.0 | window: integer | The user moved the mouse or typed. |


## workspace

Layout of the viewer workspace: windows, tab groups and views. View ids come from 'workspace:list'; verbs that change the layout return the new state with --json.

### workspace:close

Closes a view (fails when the view is not closable).

Usage: `workspace:close [-h] [--json] [--fields=<names>] --view=<view-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --view | view-id |  | View id from 'workspace:list'. |

### workspace:context (since 5.0)

What is displayed and why, as the tools of the plugins see it: the type of the selected viewer, its selected series and the facts the plugins contribute about them (the hanging protocol and its step, the series features). An agent reads it to know which tools and verbs apply.

Usage: `workspace:context [-h] [--json] [--fields=<names>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### workspace:detach

Floats a view in its own window: a viewer window, which shows the toolbar row while it is the active one. Without option the window opens near the main window; --screen fills the usable area of the screen of that role (see 'screens'), --bounds gives explicit pixels.

Usage: `workspace:detach [-h] [--json] [--bounds=<screen-rect>] [--fields=<names>] [--screen=<screen-role>] --view=<view-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --bounds | screen-rect |  | Screen bounds of the new window, as x,y,width,height. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --screen | screen-role |  | Screen by role: control, viewer-1, viewer-2, color, portrait. |
| --view | view-id |  | View id from 'workspace:list'. |

### workspace:explorer (since 5.0)

The explorers of the explorer side and their families: an explorer with the tools and actions that serve it (the DICOM explorer with import, retrieve, export, send and the study content). Without argument it lists the families and the one shown; with an explorer id it shows that family: the explorer on top and, at the bottom, what the family held when it was left. --companion also opens a tool of the family at the bottom; --below opens the explorer under the one shown instead, without switching family. The setting weasis.explorer.default names the explorer shown at startup.

Usage: `workspace:explorer [-h] [--below] [--json] [--companion=<tool-id>] [--fields=<names>] [<tool-id>]`

Produces: `tool-id`

| Parameter | Type | Description |
|---|---|---|
| <tool-id> | tool-id | Tool id of an explorer, from the list this verb prints. |

| Option | Type | Default | Description |
|---|---|---|---|
| --below | boolean |  | Opens the explorer in the bottom slot, under the one shown, without switching family. |
| --companion | tool-id |  | Also opens this tool of the family in the bottom slot. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |

| Result | Type | Description |
|---|---|---|
| shown | tool-id | the explorer whose family is shown, null without families |
| families | object[] | one entry per explorer, in stripe order |
| families[].id | tool-id | tool id of the explorer |
| families[].name | string | English name |
| families[].kind | string | model (holds the data of its viewers) or source (feeds another model) |
| families[].companions | tool-id[] | tools and actions serving the explorer |
| families[].bottom | tool-id | what the bottom slot holds for that family, null when empty |

### workspace:fullscreen (since 5.0)

Puts a window on the full bounds of its monitor without decorations: the window of --view, else the active window. --off ends it. A window state, kept by 'workspace:save' and restored by 'workspace:load'.

Usage: `workspace:fullscreen [-h] [--canvas] [--json] [--off] [--fields=<names>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --canvas | boolean |  | The selected pane of the view alone fills the viewer, the window and the monitor (what F11 and a double click do); --off ends it. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --off | boolean |  | Ends the fullscreen state of that window. |
| --view | view-id |  | View id from 'workspace:list' whose window is meant (default: the active one). |

### workspace:list

Windows, tab groups and views as JSON.

Usage: `workspace:list [-h] [--json] [--after=<n>] [--fields=<names>] [--limit=<n>]`

Produces: `view-id`

| Option | Type | Default | Description |
|---|---|---|---|
| --after | integer |  | Skip the first n entries, as the previous answer's 'next' says. (since 5.0) |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --limit | integer |  | At most this many entries (default: all of them). (since 5.0) |

| Result | Type | Description |
|---|---|---|
| selected | view-id | the selected view |
| windows | array | the windows, the main one first |
| windows[].window | integer | window number, from 1 |
| windows[].main | boolean | true for the main window |
| windows[].groups | array | the tab groups of the window |
| windows[].groups[].group | integer | tab group number, from 1 |
| windows[].groups[].views | array | the views of the tab group |
| windows[].groups[].views[].id | view-id | the view id |
| windows[].groups[].views[].name | string | the title of the view |
| windows[].groups[].views[].selected | boolean | true for the selected view |
| windows[].groups[].views[].viewerType | string | the viewer type id |
| windows[].groups[].views[].tool | tool-id | the tool shown, for a tool opened as a view |
| windows[].groups[].views[].grid | grid-id | the grid of an image view |
| windows[].groups[].views[].sync | string | the synchronization mode of an image view |
| windows[].groups[].views[].panes | array | the panes of an image view |
| windows[].groups[].views[].panes[].pane | pane-index | the pane index |
| windows[].groups[].views[].panes[].selected | boolean | true for the selected pane |
| windows[].groups[].views[].panes[].series | series-uid | the series shown |
| windows[].groups[].views[].panes[].image | image-index | the image shown, from 1 |
| windows[].groups[].views[].panes[].imageCount | integer | images of the series |

### workspace:load

Restores a layout captured by 'workspace:save': open views are reused, closed viewers are created again with their series and presentation when the series are still loaded; the shell (explorer and tool slots) follows when the snapshot has one.

Usage: `workspace:load [-h] [--json] [--fields=<names>] --file=<input-path>`

Needs: file read

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --file | input-path |  | Snapshot file to restore. |
| --json | boolean |  | Structured JSON output (default for remote calls). |

### workspace:maximize

Shows a view alone in its window.

Usage: `workspace:maximize [-h] [--json] [--fields=<names>] --view=<view-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --view | view-id |  | View id from 'workspace:list'. |

### workspace:move (since 5.0)

Moves the window of a view to the screen of a role (its usable area, see 'screens'); the main window moves too. Ends the fullscreen state of that window.

Usage: `workspace:move [-h] [--json] [--fields=<names>] --screen=<screen-role> --view=<view-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --screen | screen-role |  | Screen by role: control, viewer-1, viewer-2, color, portrait. |
| --view | view-id |  | View id from 'workspace:list'. |

### workspace:panel (since 5.0)

Shell slots around the workspace: the explorer side (leading) and the tools side (trailing), two stacked slots each, and the central strip. Without option it returns the shell state; --side selects a side, then --slot with --tool or --clear fills or empties a slot, --collapse / --expand hide or show the side, --width and --ratio size it. Tool ids are stable across viewer types; an id the side does not offer now fails and lists the ones it does.

Usage: `workspace:panel [-h] [--as-view] [--clear] [--collapse] [--expand] [--hide] [--json] [--no-strip] [--show] [--fields=<names>] [--ratio=<split-ratio>] [--side=<side>] [--slot=<slot>] [--strip=<tool-id>] [--tool=<tool-id>] [--width=<pixels>]`

Produces: `tool-id`

| Option | Type | Default | Description |
|---|---|---|---|
| --as-view | boolean |  | Shows --tool of --side as a tab of the active window instead of a slot, where it gets width and floats like any view; --tool with --slot brings it back. An explorer stays on its side and is refused. |
| --clear | boolean |  | Empties --slot of --side. |
| --collapse | boolean |  | Hides both slots of --side (tools remembered). |
| --expand | boolean |  | Shows the remembered tools of --side again. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --hide | boolean |  | Hides --tool of --side for good: the user's choice, kept in the setting weasis.tool.<id>.visible (see config:setting), until --show. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --no-strip | boolean |  | Empties the central strip. |
| --ratio | split-ratio |  | Share of the top slot of --side when both slots are shown. |
| --show | boolean |  | Shows --tool of --side again after --hide. |
| --side | enum |  | Side by role: EXPLORER, TOOLS. |
| --slot | enum |  | Slot of the side: TOP, BOTTOM. |
| --strip | tool-id |  | Keeps the central strip on this tool (fails when another tool is shown). |
| --tool | tool-id |  | Opens this tool in --slot of --side, replacing what was there. |
| --width | integer |  | Content width of --side, in pixels. |

| Result | Type | Description |
|---|---|---|
| explorer | object | the explorer side of the shell |
| explorer.slots | tool-id[] | the tool of each slot, null when empty |
| explorer.width | integer | content width in pixels |
| explorer.ratio | number | share of the first slot |
| explorer.collapsed | boolean | true when the side is hidden |
| tools | object | the tools side of the shell |
| tools.slots | tool-id[] | the tool of each slot, null when empty |
| tools.width | integer | content width in pixels |
| tools.ratio | number | share of the first slot |
| tools.collapsed | boolean | true when the side is hidden |
| strip | string | how the hidden tools are shown: mini or none |

### workspace:save

Captures the layout as JSON, inline or to a file.

Usage: `workspace:save [-h] [--force] [--json] [--fields=<names>] [--out=<output-path>]`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace the file when it exists and was not written by this session. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | Write the snapshot to this file and report its path. |

### workspace:screens (since 5.0)

The screens of the workstation by role (control, viewer-1, viewer-2, color, portrait) with the monitor each one resolves to: the main window's screen is the control screen, the others are derived left to right, and a role the user gave a monitor on the Screens preference page wins. A role without a monitor of its own resolves to the nearest one and is reported as not fulfilled. --id with --role gives a monitor a role, --id with --auto takes it back.

Usage: `workspace:screens [-h] [--auto] [--json] [--fields=<names>] [--id=<screen-id>] [--role=<screen-role>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --auto | boolean |  | Clears the role of --id; it is derived again. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --id | string |  | A screen id from the listing, to give it a role or take it back. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --role | screen-role |  | The role of --id: control, viewer-1, viewer-2, color, portrait. |

### workspace:select

Brings a view to the front of its tab group.

Usage: `workspace:select [-h] [--json] [--fields=<names>] --view=<view-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --view | view-id |  | View id from 'workspace:list'. |

### workspace:split

Places a view next to another view in a new split.

Usage: `workspace:split [-h] [--json] --anchor=<view-id> [--fields=<names>] [--ratio=<split-ratio>] --side=<side> --view=<view-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --anchor | view-id |  | View whose group is split. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --ratio | split-ratio | 0.5 | Share of the space given to the anchor (default: 0.5). |
| --side | enum |  | Side of the anchor for the new group: TOP, BOTTOM, LEFT, RIGHT. |
| --view | view-id |  | View id from 'workspace:list'. |

### workspace:stack

Moves a view into the tab group of another view.

Usage: `workspace:stack [-h] [--json] --anchor=<view-id> [--fields=<names>] --view=<view-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --anchor | view-id |  | View whose tab group receives the view. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --view | view-id |  | View id from 'workspace:list'. |

### workspace:unmaximize

Ends the maximized state of a view.

Usage: `workspace:unmaximize [-h] [--json] [--fields=<names>] --view=<view-id>`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --view | view-id |  | View id from 'workspace:list'. |

### Events of workspace:

| Event | Since | Payload | Description |
|---|---|---|---|
| `workspace:explorer.changed` | 5.0 | explorer: string | The explorer side shows another family: an explorer and the tools that serve it. |
| `workspace:layout.changed` | 5.0 | view: view-id, layout: string | A viewer changed its pane layout. |
| `workspace:panel.changed` | 5.0 | panel: string | The toolbars or the tool panels were rebuilt for the selected viewer. |
| `workspace:view.closed` | 5.0 | view: view-id, window: integer | A view left the workspace. |
| `workspace:view.opened` | 5.0 | view: view-id, type: string, window: integer | A view was docked into a window. |
| `workspace:view.selected` (coalesced) | 5.0 | view: view-id, type: string, window: integer | A view became the application's selection. |
| `workspace:window.activated` (coalesced) | 5.0 | window: integer | The active window changed, once it stayed so for 100 ms; from the engine, not AWT. |
| `workspace:window.closed` | 5.0 | window: integer, detached: boolean | A floating viewer window closed. |
| `workspace:window.opened` | 5.0 | window: integer, detached: boolean | A window hosting a workspace appeared. |


## wsi

Whole slides (modality SM) shown in the slide viewer: the pyramid and the calibration of a slide, and the place and magnification its view shows. Base level pixels are the image coordinates of the 'view2d:' verbs on a slide.

### wsi:annotations (since 5.0)

The bulk annotation groups of the slide of a pane (DICOM Microscopy Bulk Simple Annotations of the study: nuclei, cells, regions), each with its label, graphic type, count, colour and whether it is drawn; --group with --show or --hide draws or hides groups (all of them without --group). The groups come back after the change.

Usage: `wsi:annotations [-h] [--hide] [--json] [--show] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>] [--group=<group-id>[,<group-id>...]]...`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --group | string |  | Groups by their id from the list, comma separated (default: every group). |
| --hide | boolean |  | Hide the groups. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --show | boolean |  | Draw the groups. |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wsi:export (since 5.0)

Writes the measurements and drawings of the slide of a pane as a DICOM Structured Report (TID 1500 Measurement Report, one planar region per graphic on the base level of the slide, lengths and areas in micrometers), a file that 'dicom:load' brings back as regions over the slide and that other viewers read.

Usage: `wsi:export [-h] [--force] [--json] [--fields=<names>] --out=<output-path> [--pane=<pane-index>] [--view=<view-id>]`

Needs: file write

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --force | boolean |  | Replace the file when it exists and was not written by this session. |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --out | output-path |  | The DICOM file to write (.dcm). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |

### wsi:goto (since 5.0)

Shows a place of the slide: --at centers the view on a base level pixel, --zoom sets the scale (1: one base pixel per canvas pixel) or --objective the magnification shown (20 for 20x), --focal-plane and --optical-path pick the plane of a Z-stack and the channel of a multi-path slide; --complete answers once every tile of the view is loaded, so that a capture is sharp. With no argument the display comes back unchanged.

Usage: `wsi:goto [-h] [--complete] [--json] [--at=<image-point>] [--fields=<names>] [--focal-plane=<index>] [--objective=<number>] [--optical-path=<optical-path-id>] [--pane=<pane-index>] [--view=<view-id>] [--zoom=<magnification>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --at | image-point |  | Base level pixel x,y put at the center of the view. |
| --complete | boolean |  | Answer once every tile of the view is loaded, after 10 s at the latest. |
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --focal-plane | integer |  | Focal plane of a Z-stack shown, from 1 ('focalPlanes' of 'wsi:info'). |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --objective | number |  | Magnification shown, as an objective power: 20 shows the slide as a 20x objective would (needs the objective power or the pixel spacing of the slide). |
| --optical-path | string |  | Optical path shown, by its identifier ('opticalPaths' of 'wsi:info'). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |
| --zoom | magnification |  | Scale of the view, 1 being one base level pixel per canvas pixel. |

### wsi:info (since 5.0)

Describes the slide of a pane: its size in base level pixels, pixel spacing, objective magnification, pyramid levels, focal planes, optical paths and associated images, and what the pane shows: zoom, magnification, center, viewport, level and tiles.

Usage: `wsi:info [-h] [--json] [--fields=<names>] [--pane=<pane-index>] [--view=<view-id>]`

| Option | Type | Default | Description |
|---|---|---|---|
| --fields | string |  | Keep only these fields of the JSON answer: names separated by commas, a.b for a field inside another, arrays crossed; the whole answer when it has none of them. (since 5.0) |
| --json | boolean |  | Structured JSON output (default for remote calls). |
| --pane | pane-index |  | Pane index in the grid of the view, from 1 (default: the selected pane). |
| --view | view-id |  | View id from 'workspace:list' (default: the selected view). |


## Events

What the instance publishes on its event bus; `weasis-cli events` streams them, `events:recent` polls them.

### command:

| Event | Since | Payload | Description |
|---|---|---|---|
| `command:finished` | 5.0 | command: string, status: integer, durationMs: integer | A command of a remote caller finished. |

### dicom:

| Event | Since | Payload | Description |
|---|---|---|---|
| `dicom:loading.progress` (coalesced) | 5.0 | series: series-uid, images: integer | Images arrived in a series; one event per series per tick. |
| `dicom:loading.started` | 5.0 | source: string, series: series-uid, studyInstanceUID: study-uid, patientID: patient-handle, issuerOfPatientID: string | A load, download or export task started. |
| `dicom:loading.stopped` | 5.0 | source: string, series: series-uid, studyInstanceUID: study-uid, patientID: patient-handle, issuerOfPatientID: string, canceled: boolean | A load, download or export task ended. |
| `dicom:object.added` | 5.0 | type: string, sopInstanceUID: string, seriesInstanceUID: series-uid, provenanceKind: string, provenanceSource: string | A non-image object (KO, PR, SR, SEG, RT) is available. |
| `dicom:patient.added` | 5.0 | patientID: patient-handle, patientName: string, patientBirthDate: string | A patient entered the explorer. |
| `dicom:patient.removed` | 5.0 | patientID: patient-handle | A patient and everything under it left the explorer. |
| `dicom:series.added` | 5.0 | id: series-uid, seriesInstanceUID: series-uid, studyInstanceUID: study-uid, modality: string, seriesDescription: string, imageCount: integer | A series entered the explorer; its images may still be loading. |
| `dicom:series.removed` | 5.0 | id: series-uid, studyInstanceUID: study-uid | A series left the explorer. |
| `dicom:study.added` | 5.0 | studyInstanceUID: study-uid, patientID: patient-handle, studyDate: string, studyDescription: string, accessionNumber: string | A study entered the explorer. |
| `dicom:study.closed` | 5.0 | studyInstanceUID: study-uid | No pane of any viewer shows this study anymore. |
| `dicom:study.opened` | 5.0 | studyInstanceUID: study-uid, view: string, series: series-uid, patientID: patient-handle, issuerOfPatientID: string, patientName: string | A first pane shows a series of this study, or a document of it (PDF, video) was handed to an application of the system. |
| `dicom:study.removed` | 5.0 | studyInstanceUID: study-uid | A study and its series left the explorer. |

### fhir:

| Event | Since | Payload | Description |
|---|---|---|---|
| `fhir:cast.received` | 5.1 | event: string, studyInstanceUID: string, hub: string | A context event of the FHIRcast hub was applied. |
| `fhir:cast.sent` | 5.1 | event: string, studyInstanceUID: string, hub: string | A context event was sent to the FHIRcast hub. |

### graphic:

| Event | Since | Payload | Description |
|---|---|---|---|
| `graphic:added` | 5.0 | graphic: graphic-id, tool: string, layer: string, model: string | A graphic was drawn or loaded. |
| `graphic:changed` (coalesced) | 5.0 | graphic: graphic-id, view: string | A graphic moved, was resized or relabelled. |
| `graphic:completed` | 5.0 | graphic: graphic-id, tool: string, view: string | The person released the mouse on a finished graphic: one they have just drawn, moved or resized. Its measurements are final then, which they are not when graphic:added says that the drawing starts. |
| `graphic:removed` | 5.0 | graphic: graphic-id, model: string | A graphic was deleted. |
| `graphic:selection.changed` | 5.0 | graphics: array, view: string | The selected graphics of a view changed. |

### script:

| Event | Since | Payload | Description |
|---|---|---|---|
| `script:run.finished` | 5.0 | script: string, status: integer, failed: integer, stopped: boolean, restarts: integer, firstTry: integer, helped: integer, shown: integer, missed: integer | A guided run of a script ended. |
| `script:section.started` | 5.0 | script: string, section: integer, title: string | A script entered a section. |

### state:

| Event | Since | Payload | Description |
|---|---|---|---|
| `state:checkpoint.taken` | 5.0 | checkpoint: string, checkpointSeq: integer, label: string | A checkpoint of the display was taken. |
| `state:rollback.done` | 5.0 | checkpoint: string, checkpointSeq: integer, views: integer, notRestored: integer, documents: integer | The display was put back to a checkpoint. |

### view2d:

| Event | Since | Payload | Description |
|---|---|---|---|
| `view2d:image.changed` (coalesced) | 5.0 | view: view-id, series: string, imageIndex: integer | The selected pane of a viewer shows another image. |
| `view2d:series.changed` | 5.0 | view: view-id, pane: integer, series: string | A pane of a viewer shows another series, or none; whatever opened it. |
| `view2d:windowLevel.changed` (coalesced) | 5.0 | view: view-id, window: number, level: number | Window or level of the selected pane was set. |
| `view2d:windowLevel.changing` (coalesced) | 5.0 | view: view-id, window: number, level: number | Window or level of the selected pane moves under a drag; local subscribers only. |

### weasis:

| Event | Since | Payload | Description |
|---|---|---|---|
| `weasis:heartbeat` | 5.0 |  | Sent on an idle stream; seq is the last sequence number. |
| `weasis:ready` | 5.0 | version: string, apiVersion: string, profile: string | The plugins are started and the commands answer. |
| `weasis:shutdown` | 5.0 |  | The application is stopping. |
| `weasis:subscriber.dropped` | 5.0 | subscriber: string, dropped: integer, detached: boolean | This subscriber fell behind: the oldest pending events were dropped; one that loses 6144 events without catching up is detached. |
| `weasis:ui.dialog` | 5.0 | id: integer, state: string, kind: string, modal: boolean, level: string, command: string, option: string, title: string | A dialog opened or ended; 'ui:dialogs' lists the open ones with their options. |
| `weasis:ui.modal` | 5.0 | state: string, title: string | A modal dialog opened or closed. |
| `weasis:user.active` (coalesced) | 5.0 | window: integer | The user moved the mouse or typed. |

### workspace:

| Event | Since | Payload | Description |
|---|---|---|---|
| `workspace:explorer.changed` | 5.0 | explorer: string | The explorer side shows another family: an explorer and the tools that serve it. |
| `workspace:layout.changed` | 5.0 | view: view-id, layout: string | A viewer changed its pane layout. |
| `workspace:panel.changed` | 5.0 | panel: string | The toolbars or the tool panels were rebuilt for the selected viewer. |
| `workspace:view.closed` | 5.0 | view: view-id, window: integer | A view left the workspace. |
| `workspace:view.opened` | 5.0 | view: view-id, type: string, window: integer | A view was docked into a window. |
| `workspace:view.selected` (coalesced) | 5.0 | view: view-id, type: string, window: integer | A view became the application's selection. |
| `workspace:window.activated` (coalesced) | 5.0 | window: integer | The active window changed, once it stayed so for 100 ms; from the engine, not AWT. |
| `workspace:window.closed` | 5.0 | window: integer, detached: boolean | A floating viewer window closed. |
| `workspace:window.opened` | 5.0 | window: integer, detached: boolean | A window hosting a workspace appeared. |

## Types

| Type | Definition | From | Used by |
|---|---|---|---|
| canvas-rect | a rectangle in the canvas pixels of a pane: x,y,width,height |  | view2d:capture |
| degrees | an angle in degrees, clockwise, reduced to 0-359 |  | view2d:rotate |
| entry-id | the id of a device entry, from redact:library or redact:match (handle) |  | redact:apply, redact:delete, redact:save |
| graphic-id | the id of one graphic of an image, from the verbs that draw and from view2d:graphics (handle) | view2d:graphics, view2d:measure | measure:calibrate, measure:copy, measure:cut, measure:vertex, view2d:clear-ai, view2d:curve, view2d:match, view2d:stats |
| grid-id | the id of one grid of panes a view can take, from the state the view2d verbs return (handle) | view2d:grid | view2d:grid, view2d:hang |
| image-index | the position of an image in the series a pane shows, counted from 1 |  | dicom:compare, dicom:tag, view2d:capture, view2d:cine, view2d:export-cine, view2d:scroll |
| image-point | a point in image pixels, origin at the top-left corner of the image |  | guide:show, measure:paste, measure:vertex, view2d:annotate, view2d:match, view2d:probe, wsi:goto |
| image-polygon | an outline in image pixels, two points at least |  | redact:add, view2d:curve, view2d:match, view2d:measure, view2d:profile, view2d:stats |
| image-rect | a rectangle in image pixels: x,y,width,height |  | image:compare, redact:add, view2d:curve, view2d:match, view2d:stats |
| input-path | a local file the verb reads; the policy decides what a remote caller may read |  | color:set, config:import-legacy, config:unpack, dicom:load, hp:apply, hp:features, hp:import, hp:match, hp:validate, image:compare, image:load, measure:profile, plugins:add, redact:import, script:check, script:file, script:run, setup:open, view2d:hang, workspace:load |
| layer-name | the name of a layer of graphics in a view |  | measure:export, view2d:graphics |
| magnification | how much an image is magnified in a pane: 1 is one image pixel per canvas pixel |  | view2d:zoom, wsi:goto |
| masking-profile-id | the id of a masking profile of the configuration |  | redact:export |
| output-path | a local file the verb writes; the policy decides where a remote caller may write |  | config:catalog, config:export, config:pack, dicom:export, hp:draft, hp:export, measure:export, measure:profile, print:render, print:send, redact:export, script:run, setup:save, state:export, video:export, view2d:capture, view2d:curve, view2d:export-cine, view3d:capture, view3d:export-rotation, wave:export, weasis:record, workspace:save, wsi:export |
| pane-index | the position of a pane in the grid of a view, counted from 1 |  | color:status, dicom:open, guide:show, measure:calibrate, measure:copy, measure:cut, measure:export, measure:paste, measure:vertex, print:page, redact:add, redact:apply, redact:attest, redact:clear, redact:list, redact:match, redact:save, subtraction:mask, subtraction:preview, subtraction:shift, video:capture, video:export, video:info, video:pause, video:play, video:seek, video:set, view2d:annotate, view2d:capture, view2d:cine, view2d:clear-ai, view2d:curve, view2d:export-cine, view2d:flip, view2d:fusion, view2d:graphics, view2d:match, view2d:measure, view2d:pan, view2d:phase, view2d:preset, view2d:probe, view2d:profile, view2d:redo, view2d:reset, view2d:rotate, view2d:scroll, view2d:slab, view2d:sort, view2d:stats, view2d:time-axis, view2d:time-map, view2d:time-tiles, view2d:undo, view2d:viewport, view2d:window-level, view2d:zoom, view3d:capture, view3d:export-rotation, wsi:annotations, wsi:export, wsi:goto, wsi:info |
| patient-handle | the masked patient id of a loaded patient, from dicom:list, stable for the session (handle) | dicom:list | dicom:check-patient, dicom:unload |
| preset-id | the id of a window level preset, from view2d:preset (handle) | view2d:preset | view2d:preset |
| remote-url | an absolute URL; the policy decides whether a remote caller may use it |  | dicom:load, dicom:load-dicomweb, image:load |
| screen-rect | a rectangle in screen pixels: x,y,width,height |  | workspace:detach |
| screen-role | the role a screen plays in the window model |  | hp:apply, workspace:detach, workspace:move, workspace:screens |
| series-uid | the Series Instance UID, or the series id, of a loaded series, from dicom:list (handle) | dicom:list | dicom:compare, dicom:download, dicom:export, dicom:info, dicom:interest, dicom:objects, dicom:open, dicom:retrieve, dicom:send, dicom:tag, dicom:unload, dicom:variation, explorer:reveal, explorer:select, ko:create, mpr:delete, mpr:prefetch, mpr:reformat, subtraction:create, subtraction:delete, subtraction:info, subtraction:phases, subtraction:preview, view2d:fusion |
| split-ratio | the share of the space given to the first side of a split, strictly between 0 and 1 |  | workspace:panel, workspace:split |
| study-uid | the Study Instance UID of a loaded study, from dicom:list (handle) | dicom:list | dicom:compare-studies, dicom:download, dicom:export, dicom:interest, dicom:objects, dicom:priors, dicom:retrieve, dicom:send, dicom:unload, explorer:filter, hp:apply, hp:compare, hp:features, hp:match, hp:open, ko:create, state:export, state:restore, subtraction:list |
| tool-id | the id of a tool of the shell, from workspace:panel (handle) | workspace:explorer, workspace:panel | workspace:explorer, workspace:panel |
| view-id | the id of a view, from workspace:list (handle) | dicom:open, workspace:list | color:status, dicom:info, dicom:open, dicom:tag, guide:show, hp:correct, hp:explain, hp:group, hp:save, hp:sets, measure:calibrate, measure:copy, measure:cut, measure:export, measure:paste, measure:vertex, mpr:pr-apply, mpr:pr-list, mpr:pr-save, print:page, redact:add, redact:apply, redact:attest, redact:clear, redact:list, redact:match, redact:save, subtraction:mask, subtraction:preview, subtraction:shift, video:capture, video:export, video:info, video:pause, video:play, video:seek, video:set, view2d:annotate, view2d:capture, view2d:cine, view2d:clear-ai, view2d:curve, view2d:export-cine, view2d:flip, view2d:fusion, view2d:graphics, view2d:grid, view2d:hang, view2d:match, view2d:measure, view2d:pan, view2d:phase, view2d:preset, view2d:probe, view2d:profile, view2d:redo, view2d:reset, view2d:rotate, view2d:scroll, view2d:slab, view2d:sort, view2d:stats, view2d:sync, view2d:time-axis, view2d:time-map, view2d:time-tiles, view2d:undo, view2d:viewport, view2d:window-level, view2d:zoom, view3d:capture, view3d:export-rotation, wave:cabrera, wave:caliper, wave:compare, wave:events, wave:export, wave:filter, wave:format, wave:goto, wave:info, wave:montage, wave:scale, wave:summary, workspace:close, workspace:detach, workspace:fullscreen, workspace:maximize, workspace:move, workspace:select, workspace:split, workspace:stack, workspace:unmaximize, wsi:annotations, wsi:export, wsi:goto, wsi:info |
| window-center | the window center applied to the pixel values, in their own unit |  | view2d:window-level |
| window-width | the window width applied to the pixel values, in their own unit |  | view2d:window-level |

## Glossary

| Term | Definition | Do not use |
|---|---|---|
| accession | the accession number of a study |  |
| active | a FHIRcast session is running |  |
| agreement | how the studies of a patient agree on an attribute |  |
| amplitude | the voltage scale of ECG paper, in millimeters per millivolt |  |
| anatomic region | the coded region of the anatomy a series shows, with Body Part Examined as alias |  |
| anatomy | the anatomic region of a series as one notation: a region group (CHEST), a coded value (SCT:816094009) or a Body Part Examined term (THORAX); answered as the coded region with its groups |  |
| anchor | the view a new split or stack is placed against |  |
| annotation | a text graphic; the annotations of a capture or a print are all that is drawn over the image: text, scale, orientation and graphics |  |
| archive | the DICOMweb node of the configuration holding the images |  |
| authenticated | an authentication method of the user is set |  |
| authorization | the OAuth 2 authorization of the user |  |
| axis | what a cine loop plays through: the slices of a series, or its phases over time |  |
| backend | the video framework of the system that decodes for Weasis |  |
| baseline | the level a signal is read from: the slow wander of an ECG a display filter removes, or the mean of the leading phases of a curve over time |  |
| birth | the birth date of a patient |  |
| birthdate | a birth date: a year, a month or a day |  |
| canceled | a cancellation request was accepted |  |
| candidate | a protocol that matches a study, with its match quality; elsewhere, what may be chosen and is not yet: a plugin, a series to compare |  |
| canvas | the pixel space of a pane after zoom, pan, rotation and flip |  |
| caption | a text shown to the person at the screen by a script or an agent, in the guide bar or next to what it points at |  |
| capture | the pixels of a pane, a layout or a window written to an image file |  |
| cast | the FHIRcast session with the hub of a server |  |
| catalog | the tasks a server offers |  |
| cd | the layout of a disc: a DICOMDIR and a DICOM folder |  |
| cell | one image place of a printed page, of a protocol layout or of a hang |  |
| channel | the notification channel of a UPS-RS server |  |
| checkpoint | a saved display state a transaction can roll back to |  |
| checkpoint id | the handle of a checkpoint, from state:checkpoints |  |
| client | this application, as the authorization server knows it |  |
| clip | a part of a video between two times |  |
| close | remove a view, a study or a patient from the workspace |  |
| code | the value of a task code |  |
| coding | how the pictures of a video are compressed: MPEG-2, H.264, HEVC |  |
| color map | a named mapping of the pixel values to colors applied to a pane |  |
| companion | a tool or action that serves an explorer and is shown with its family |  |
| compared | the side of a comparison set against the reference |  |
| configured | set in the configuration of the user |  |
| connect | the opening of an association with a DICOM node |  |
| constant | an attribute with one value in all the images of a series |  |
| current | the study being read, as opposed to a prior |  |
| decoder | a component of the backend that decodes one coding |  |
| destination | where a print job goes: a system printer, a DICOM printer or a file |  |
| deviation | the standard deviation of the values of a region |  |
| device entry | a saved set of redaction regions matched by the attributes of a device | template |
| dialog | a window that asks or tells something and waits for an answer (a question, a message, an input) or a window of its own such as the preferences; its handle is the dialog id, from ui:dialogs |  |
| dicomdir | the DICOMDIR file that indexes a folder of DICOM files |  |
| document | a JSON file of settings or of a list (nodes, presets, protocols), with its id, schema and layers |  |
| download | transfer the pixel data of a loaded series from its source; a loaded series may be not downloaded under a selective hanging protocol | fetch |
| downloading | how many downloads were already running when the request came |  |
| endpoint | an address of the authorization server |  |
| enhancement | the peak of a curve over time relative to its baseline, in percent |  |
| entry | one item of a document or a library, with its id |  |
| error | the last failure of the session |  |
| event | a change of state the instance publishes on its bus, named like the commands |  |
| family | an explorer of the explorer side with the tools and actions that serve it; the stripe shows the explorers, then the companions of the family shown |  |
| folded | the expected differences, counted instead of listed |  |
| follow | opening here the study another application opened |  |
| format | the file format of an export or a capture: png, jpg, xml, csv, or what a plugin adds |  |
| frame | one frame of a multiframe DICOM instance, or one picture of an exported animation |  |
| gender | the administrative gender of a patient |  |
| graphic | any drawn object on a pane (measurement, annotation, region) with a graphic id | shape |
| grid | the arrangement of panes inside a view; a grid size is written <rows>x<cols> everywhere (2x3 is two rows of three): grid ids, tiles of a viewport, cells of a printed page |  |
| handle | an id a verb returns and another verb accepts; never invented by the caller |  |
| highpass | a display filter that removes the frequencies below its cut-off |  |
| hub | the FHIRcast hub of a server |  |
| identifier | a patient identifier: system\|value, or a value |  |
| identifiers | the values of the identifiers of a patient |  |
| image | one displayable item of a series: an instance, or one frame of a multiframe instance |  |
| imaging | the FHIR ImagingStudy resource of a study |  |
| job | a print job: the pages prepared for a destination |  |
| later | a waveform acquired after the displayed one |  |
| layer | the named group a graphic belongs to, the AI layer holding what a remote caller drew; for a document, one of its sources: built-in, site, machine or user |  |
| layout | the arrangement of windows, tab groups and views, saved as a snapshot; the layout of a view is its grid of panes, the layout of a protocol its cells |  |
| lead | a channel of a waveform as displayed, by its name |  |
| legacy installation | the ~/.weasis folder of a Weasis 4 release of the same account, read by the import and never written |  |
| lesson | a guided script started by its name: packaged with Weasis, shipped by the site or kept by the user |  |
| level | in whole slide imaging (wsi), one resolution of the pyramid of a slide, the base level being the full one; elsewhere it is qualified: window level, the level of a protocol, the integrity level |  |
| limit | the most studies opened by one call |  |
| link | what makes the cine loops of several panes show the same image together |  |
| load | bring data into the explorer model, from files, a URL or an archive |  |
| loading | the study is being read from its archive |  |
| located | how the archive of a study was found, or why not |  |
| loop | playing a video again from its start when it ends |  |
| loudness | the level of the sound, from 0 to 100 |  |
| lowpass | a display filter that removes the frequencies above its cut-off |  |
| mask | the series or frames subtracted from another in a subtraction; in a comparison of pictures, the picture whose pixels that are not black are compared |  |
| masking | identity values hidden in text, lists and events; redaction is reserved for pixels |  |
| masking profile | a named set of rules of the configuration that decides which identity values are hidden |  |
| meaning | the text of a task code |  |
| measurement | a named value with a unit computed from a graphic or a region | metric |
| mip | a maximum intensity projection through a stack of images |  |
| modifier | the Document Title Modifier that qualifies a title: a CID 7011 reason for Quality Issue, the CID 7012 scope of Best In Set |  |
| motion correction | the per-image translation that aligns the mask with the series before subtracting |  |
| name | a part of the name of a patient |  |
| notch | a display filter that removes the mains frequency |  |
| object | a non-image DICOM object of a study (key object selection, presentation state, segmentation, RT object), listed by dicom:objects and named by its SOP Instance UID |  |
| odd | the few images that depart from nearly all the others |  |
| open | show a series in a view |  |
| outputs | the result instances a completed workitem names |  |
| page | one printed page, with its cells; for a waveform, the stretch of the recording shown at a time |  |
| pairing | what makes two images of two series face each other |  |
| pane | one image canvas inside the grid of a view, addressed by its index within the view | canvas index |
| param | a parameter of a task: code, type and value |  |
| patient | the DICOM patient as loaded in the explorer model | exam |
| patients | the Patient resources of a FHIR server |  |
| pattern | how a curve over time goes on after its peak: persistent, plateau or washout |  |
| peak | the value of a curve over time the furthest from its baseline |  |
| phase | one time point of a dynamic series |  |
| pkce | proof key for code exchange (RFC 7636) |  |
| plugin | a module loaded by the plugin manager, with its id, version and signature |  |
| policy | what the instance allows a caller to do: files, network, remote verbs, masking |  |
| poll | reading the tasks again at an interval |  |
| position | where an image sits in its cell: center or top-left |  |
| preset | a named window width and window center pair |  |
| prior | an earlier study of the same patient hung beside the current one |  |
| protocol | a hanging protocol: the rules that hang a study, with its display sets and steps |  |
| provenance | where a derived value comes from: the providers, objects and calibration behind it |  |
| public | a client that holds no secret |  |
| publish | telling the hub which study is opened or closed here |  |
| qtc | the QT interval corrected for the heart rate by a named formula |  |
| quality | the quality of a lossy compression, from 1 to 100 |  |
| rate | how fast a video plays, 1 being its own pace |  |
| ready | a workitem completed with results to open |  |
| reason | why something was done or refused, as the why panel and the refusals say it |  |
| received | events of the hub applied here |  |
| recording | the display sampled into an animation file between 'weasis:record start' and 'stop'; its handle is the file it writes |  |
| redaction | pixels hidden over an image; masking is reserved for identity values in text |  |
| reference | the side of a comparison the other one is compared with |  |
| references | the instances a key object selects |  |
| region | a geometric area given by the caller (rect, ellipse, polygon) in a stated space | roi, zone |
| relative | a value given in percent of the baseline of its curve |  |
| requested | how many series a download request covered |  |
| requester | this user agent, as the server names who asks |  |
| scheme | the coding scheme designator of a task code |  |
| scope | what an action covers: for a redaction the image, the series or the study; for a capture the view, the layout or the window |  |
| screen | a physical display of the workstation, with a role in the window model |  |
| script | a file of commands run in one call, with variables and expectations |  |
| selected | the view, pane or series that receives a command when no handle is given | current view, active view, current pane, active pane, focused view |
| sensitivity | the voltage scale of traces, in microvolts per millimeter |  |
| sent | events told to the hub |  |
| series | the DICOM series as loaded in the explorer model |  |
| server | a FHIR server of fhirNodes.json, by its id |  |
| session | a reading state kept as an exact restore of a study: views, panes, protocol and sidecar; this session, in a description, is the run of the instance |  |
| slide | a whole slide image (wsi), with its pyramid of levels |  |
| slot | one of the two places of a side of the shell that holds a tool |  |
| smart | the SMART App Launch configuration of a FHIR server |  |
| sound | the sound track of a video |  |
| speed | the time scale of the leads, in millimeters per second |  |
| standalone | a launch that does not start in the EHR |  |
| started | how many downloads a request started |  |
| step | one reading step of a protocol, or one line of a script; with a number, an increment: slider steps, images between two frames |  |
| study | the DICOM study as loaded in the explorer model |  |
| syntax | a DICOM transfer syntax, by UID or by name |  |
| tab group | a set of views shown as tabs in one area of a window | container, dock |
| target | the view and pane a command resolved, echoed in every result bound to a view |  |
| task | what a workitem asks for: a code, its scheme and its meaning |  |
| thickness | the depth of a thick slab around its center, in millimeters |  |
| threshold | the baseline value under which a pixel of a map over time has no meaning and is 0 |  |
| tid offset | time interval differencing: the number of frames between a frame and its mask |  |
| tile | in whole slide imaging (wsi), one square of a level of a slide; in a viewport, one image place of the tiled mode |  |
| time | a position in a video, in seconds from its start |  |
| title | the name a document or a section carries; of a key object, a document title of PS3.16 CID 7010 |  |
| token | an OAuth 2 access token |  |
| tool | a panel of the workspace (explorer, image tool, measurements…), shown in a slot or as a view and named by its tool id; a measurement or drawing tool is named by its tool key |  |
| tool key | the stable id of a measurement or drawing tool, from measure:tools |  |
| topic | the FHIRcast session the applications of a user share |  |
| uid | a DICOM unique identifier, the handle of a study, a series, an object or a workitem |  |
| unload | remove data from the explorer model |  |
| varying | an attribute with several values in a series |  |
| view | one tab of the workspace, an instance of a viewer type showing series; its handle is the view id | viewer id |
| viewer type | a kind of view (2d, mpr, 3d, sr, …) able to open a given series |  |
| viewport | a pane that shows one series as a stack or as tiles of successive images, the stack and tiled modes of 4.8; for a slide, the part of it the pane shows |  |
| volume | the three-dimensional image built from the slices of a series, shown by the MPR and 3D viewers; a volume preset is the color map and lighting of its rendering |  |
| wash | wash-in is the steepest change of a curve over time up to its peak, wash-out its change from the peak to the last phase |  |
| window | a top-level area of the application on a screen, the main one or a detached one |  |
| window center | DICOM Window Center (0028,1050), the middle of the range of pixel values shown; --level and the key level carry it | window centre |
| window level | the window width and window center pair of a pane, always these words |  |
| window width | DICOM Window Width (0028,1051), the range of the pixel values shown; --window and the key window carry it |  |
| withheld | events not sent, the de-identified display being on |  |
| workitem | a task on a UPS-RS server, by its SOP Instance UID |  |
| writable | tasks may be created and canceled on the server |  |

