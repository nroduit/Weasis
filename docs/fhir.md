# FHIR imaging

The module `weasis-dicom/weasis-dicom-fhir` lets Weasis work next to a FHIR server and a FHIRcast hub.
It finds the studies of a patient as `ImagingStudy` resources and loads them from a DICOMweb archive, and it shares the opened study with the other applications of the user (EHR, reporting).
It has no window: everything is a `fhir:` command, and the FHIRcast session runs in the background.

The launch from an EHR (SMART App Launch, `iss` and `launch`) is not in Weasis: it belongs to the service that builds the launch, which hands Weasis a manifest as today.

## The servers

A FHIR server is an entry of the document `fhirNodes.json` of the user, next to the other documents of the profile.
No command takes the address of a FHIR server or of a hub: a server is always named by its `id`.

```json
{"nodes": [{
  "id": "ehr",
  "url": "https://ehr.example.org/fhir",
  "auth": "uid of an authentication method of the preferences",
  "enabled": true,
  "archive": "pacs",
  "cast": {
    "hubUrl": "https://ehr.example.org/fhircast",
    "topic": "{user}",
    "publish": true,
    "follow": true,
    "closeStudies": false,
    "auto": false,
    "patientSystem": "urn:oid:1.2.3.4"
  }
}]}
```

| Key | Meaning |
| --- | --- |
| `url` | base URL of the FHIR server (R4 or R5) |
| `auth` | uid of an authentication method of the preferences (OAuth 2 with PKCE); absent for an open server |
| `archive` | id of the DICOMweb node of the preferences that holds the images when a study names no usable endpoint, and for the studies a FHIRcast event names |
| `cast.hubUrl` | address of the FHIRcast hub |
| `cast.topic` | topic to join; `{user}` stands for the system user name |
| `cast.publish` | the studies opened and closed here are sent to the hub |
| `cast.follow` | a study opened in another application opens here |
| `cast.closeStudies` | a study closed in another application is unloaded here |
| `cast.auto` | the session starts with the application |
| `cast.patientSystem` | system URI given to the patient identifier sent to the hub |

## Commands

| Verb | What it does |
| --- | --- |
| `fhir:nodes` | lists the servers |
| `fhir:patients --server <id>` with `--name`, `--identifier` or `--birthdate` | lists the patients; a remote caller gets their ids only |
| `fhir:search --server <id>` with `--patient`, `--identifier`, `--accession`, `--study` or `--imaging-study` | lists the studies and the archive found for each, loads nothing |
| `fhir:open` with the same options and `--limit` | loads the studies from their archive, the most recent first |
| `fhir:smart --server <id>` | reads `.well-known/smart-configuration` and tells whether the authentication method of the entry uses those endpoints |
| `fhir:cast` | state of the FHIRcast session |
| `fhir:cast-connect --server <id> [--topic <text>]` | starts the session, replacing the running one |
| `fhir:cast-follow --server <id> --topic <text>` | joins a topic to follow it only: nothing is sent to the hub; the entry must allow `follow` |
| `fhir:cast-disconnect` | stops it |

## Screens

Both screens call the services the verbs call.

- **Preferences > DICOM > FHIR servers** edits `fhirNodes.json`: name, address, authentication method, image archive and the FHIRcast settings of each server.
  **Set up sign-in** reads `.well-known/smart-configuration` and creates the authentication method of a standalone SMART launch: a public client (authorization code with PKCE, no secret) under the client id the user gives, with the base address of the server as audience and read-only scopes for `Patient`, `ImagingStudy` and `Endpoint`.
  A server is added here only: no verb creates one, since no verb takes an address.
- **Retrieve > FHIR** (shown once a server is enabled) searches patients by name, identifier or birth date, lists the studies of the patient chosen, or the study of an accession number, and loads the selected ones from their archive.

## From an ImagingStudy to the images

The Study Instance UID is the identifier of system `urn:dicom:uid` (the `uid` element of STU3 is read as a fallback).
The search asks for the endpoints with `_include=ImagingStudy:endpoint`; an endpoint the server did not include is read by its reference, on the same server only.
An endpoint counts when its connection type is `dicom-wado-rs`.

The address of an endpoint only **selects** an archive: it is used when it is the URL of a DICOMweb node of the preferences or a path below it, with the authentication method of that node.
An address under no configured node is never called, so neither a request nor a token of the user goes to a host a FHIR resource names.
The study then falls back on the `archive` of the entry, and is not loaded when there is none (`located` is `not-configured` or `no-endpoint`).

The loading itself is the DICOMweb loading of the explorer (`RsQueryParams`), so the study opens, hangs and downloads as any other.

## FHIRcast

The session implements the WebSocket channel of FHIRcast (STU2 and STU3) for two events, `ImagingStudy-open` and `ImagingStudy-close`.

- **Publish**: `dicom:study.opened` and `dicom:study.closed` of the event bus become context change requests, with the patient identifier and the Study Instance UID (and the ids of the FHIR resources when the study was opened by `fhir:open`).
- **Follow**: a notification is acknowledged, then mapped to one of two fixed actions, open or unload a study by its UID.
  A study that is not loaded comes from the `archive` of the entry.

Rules the code keeps:

- What comes from the hub never becomes a command text: the UID is checked as a DICOM UID, and the actions run with the origin of a `weasis://` link, so the command policy of the instance applies.
- The channel the hub answers must be on the host of `cast.hubUrl`, and `wss` when the hub is `https`.
- Nothing is sent while the de-identified display is on; `fhir:cast` counts these events as `withheld`.
- An event applied from the hub is not sent back, and the copy the hub returns to its requester starts nothing.
- Each event sent or applied is an event of the bus, `fhir:cast.sent` or `fhir:cast.received`, with the event name, the study UID and the host of the hub, without the identity of the patient.

The channel is opened again after a failure, each time after a longer wait, and the subscription is renewed before its lease ends.

## Limits

- `Patient-open` and `Patient-close` are not handled.
- The `fhir` namespace is not open to `weasis://` links, but for `fhir:cast-follow`: the link of an EHR launch hands over the topic of its session.
  That link gives the id of an entry and a topic, never an address, and the session it starts sends nothing to the hub.
- SMART asks for the `aud` parameter with the base address of the FHIR server: set that address as the audience of the authentication method, and it is sent both as `audience` and as `aud`.
- Against a server on a clear-text `http://` address the requests stay in HTTP/1.1.
- `fhir:smart` reads the configuration and changes nothing: the authentication method is created by **Set up sign-in** in the preferences.
- The names, birth dates and identifiers a FHIR server returns are not DICOM attributes, so no masking profile applies to them: `fhir:patients` leaves them out for a remote caller, and the Retrieve page shows them as the DICOM query page shows its results.
