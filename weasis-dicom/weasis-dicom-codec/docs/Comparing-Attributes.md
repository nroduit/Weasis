# Comparing DICOM attributes

Concepts of the comparison of DICOM attributes: the engine in `org.weasis.dicom.codec.compare`, the service and the windows in `org.weasis.dicom.explorer.compare`, the verbs in `DicomCompareVerbs`.

## One question for each level

Two objects always differ by their identifiers, their dates and their position, so a plain list of differences says little.
Each level therefore compares something else:

| Level | What is compared | Entry point |
|---|---|---|
| two objects | every attribute | `AttributeComparator` |
| one series | which attributes are constant, which vary, and which few objects depart from the others | `SeriesProfile` |
| two series | what is constant in each of them: how they were acquired | `SeriesComparison` |
| two studies | the attributes that tell how they were made, and the series that face each other | `SeriesMatcher` |
| one patient | how each study writes the identity of the patient | `PatientConsistency` |

The comparison never judges: it shows what differs, and it says how many differences it keeps out of sight.

## Values

An `AttributePath` names an element by its tag, its private creator and the sequence items that hold it, so that a private block stored elsewhere in the other object is still the same element.
The functional groups of a multi-frame object are lifted to the root for the frame that is compared: a frame compares with a frame or with a single-frame object.

An `ElementValue` is compared by its meaning: numbers by value, text in the character set of its object, names without their empty components.
Numbers that differ by less than one millionth of the largest number of the element differ by their rounding only.
Pixel data are never read.

## Classes and topics

`ComparisonRules` reads `attribute-comparison.json` and gives each difference:

- a `DifferenceClass`: a setting, or a difference that is expected (identifier, date, per image, private, file, rounding).
  The expected ones are folded and counted; which ones depends on the `ComparisonScope`, since a position matters between two images and not between two series;
- an `AttributeTopic` (acquisition, contrast, reconstruction, geometry…), which groups and orders the result.

## Profile of a series

`SeriesProfiles` reads the header of every object once, off the event dispatch thread, without keeping it in memory; the profile itself is kept while the series does not change.
An attribute holds a limited number of distinct values; beyond it, only the range of a number and the fact that there are more values are known.
An object is *odd* on an attribute when at most one tenth of the objects, or a single one, departs from the value of all the others.

## Images that face each other

`ImagePairing` looks for the image of another series that faces the shown one, and says by which rule: the same position in the same frame of reference, else the same view and laterality for a projection, else the same rank.
The rule is always shown, because the same rank is not the same place in the body.

## Identity

`AttributeMask` applies the identity mask to every value that leaves the engine.
An attribute that the mask removes is not listed, only counted, and nothing tells whether it is equal on both sides.
Equality is always decided on the stored values, so two patients replaced by pseudonyms are still seen as different.
A remote caller never gets the private attributes, only their count.

## Interface

`ComparisonReports` turns a result into a `ComparisonReport`: translated, masked rows, without any component.
`ComparisonPane` shows a report and asks for it again when the mask changes.
It stands in the *Compare* tab of the DICOM information, which follows the shown image, and in `ComparisonWindow` for what is asked from the explorer.
The reference image (`ComparisonReference`) is shared by all the viewers and released with its series.
