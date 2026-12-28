/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import jakarta.json.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BiConsumer;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.weasis.core.api.command.CommandContext;
import org.weasis.core.api.command.CommandModel;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.compare.MetadataComparisons;

class DicomCompareVerbsTest {

  private static final int[] IMAGE_TAGS = {
    Tag.SOPInstanceUID,
    Tag.SOPClassUID,
    Tag.InstanceNumber,
    Tag.Modality,
    Tag.ImageOrientationPatient,
    Tag.ImagePositionPatient,
    Tag.SliceThickness,
    Tag.PixelSpacing,
    Tag.Rows,
    Tag.Columns,
    Tag.FrameOfReferenceUID
  };

  private final DicomModel model = new DicomModel();
  private final MediaSeriesGroup patient = patient("P1", "DOE^JANE");
  private final MediaSeriesGroup first = study(patient, "1", "20260101");
  private final MediaSeriesGroup second = study(patient, "2", "20260601");

  /** A static mock is seen by its thread only: this one and the event thread. */
  private final List<MockedStatic<GuiUtils>> uiCores = new ArrayList<>();

  @BeforeEach
  void mockUICores() throws Exception {
    UICore core = mock(UICore.class);
    when(core.getSystemPreferences()).thenReturn(new WProperties());
    when(core.getPluginPersistence(anyString())).thenReturn(new WProperties());
    Runnable install =
        () -> {
          MockedStatic<GuiUtils> gui = mockStatic(GuiUtils.class, CALLS_REAL_METHODS);
          gui.when(GuiUtils::getUICore).thenReturn(core);
          uiCores.add(gui);
        };
    install.run();
    SwingUtilities.invokeAndWait(install);
  }

  @AfterEach
  void closeUICores() throws Exception {
    uiCores.getFirst().close();
    SwingUtilities.invokeAndWait(uiCores.getLast()::close);
  }

  private MediaSeriesGroup patient(String id, String name) {
    MediaSeriesGroup node =
        new MediaSeriesGroupNode(TagW.PatientPseudoUID, id + name, DicomModel.patient.tagView());
    node.setTag(TagD.get(Tag.PatientID), id);
    node.setTag(TagD.get(Tag.PatientName), name);
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, node);
    return node;
  }

  private MediaSeriesGroup study(MediaSeriesGroup parent, String uid, String date) {
    MediaSeriesGroup node =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), uid, DicomModel.study.tagView());
    node.setTag(TagD.get(Tag.StudyInstanceUID), uid);
    node.setTag(TagD.get(Tag.StudyDate), TagD.getDicomDate(date));
    model.addHierarchyNode(parent, node);
    return node;
  }

  /** An axial CT series, 2 mm between the slices. */
  private void series(
      MediaSeriesGroup study, String uid, int images, BiConsumer<Integer, Attributes> content) {
    DicomSeries series = new DicomSeries(uid);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), uid);
    series.setTag(TagD.get(Tag.Modality), "CT");
    for (int i = 0; i < images; i++) {
      Attributes a = new Attributes();
      a.setString(Tag.SOPClassUID, VR.UI, UID.CTImageStorage);
      a.setString(Tag.SOPInstanceUID, VR.UI, uid + "." + (i + 1));
      a.setString(
          Tag.StudyInstanceUID, VR.UI, TagD.getTagValue(study, Tag.StudyInstanceUID).toString());
      a.setString(Tag.Modality, VR.CS, "CT");
      a.setString(Tag.PatientID, VR.LO, "P1");
      a.setString(Tag.PatientName, VR.PN, "DOE^JANE");
      a.setString(Tag.FrameOfReferenceUID, VR.UI, "9.9");
      a.setInt(Tag.InstanceNumber, VR.IS, i + 1);
      a.setDouble(Tag.ImageOrientationPatient, VR.DS, 1, 0, 0, 0, 1, 0);
      a.setDouble(Tag.ImagePositionPatient, VR.DS, 0, 0, 2.0 * i);
      a.setDouble(Tag.PixelSpacing, VR.DS, 0.7, 0.7);
      a.setDouble(Tag.SliceThickness, VR.DS, 2);
      a.setInt(Tag.Rows, VR.US, 512);
      a.setInt(Tag.Columns, VR.US, 512);
      a.setString("ACME", 0x00090010, VR.LO, uid);
      content.accept(i, a);
      series.addMedia(image(a));
    }
    model.addHierarchyNode(study, series);
  }

  private static DicomImageElement image(Attributes a) {
    Map<TagW, Object> tags = new HashMap<>();
    for (int tag : IMAGE_TAGS) {
      Object value = TagD.get(tag).getValue(a);
      if (value != null) {
        tags.put(TagD.get(tag), value);
      }
    }
    DcmMediaReader reader = mock(DcmMediaReader.class);
    when(reader.getMediaFragmentTags(any())).thenReturn(tags);
    when(reader.getTagValue(any())).thenAnswer(inv -> ((TagW) inv.getArgument(0)).getValue(a));
    when(reader.getDicomObject()).thenReturn(a);
    return new DicomImageElement(reader, 0);
  }

  private CommandResult run(String verb, String... args) {
    return CommandModel.execute(new DicomModelCommands(model), verb, args);
  }

  private JsonObject ok(String verb, String... args) {
    CommandResult result = run(verb, args);
    assertEquals(CommandResult.OK, result.status(), result.error());
    return JsonUtil.readObject(result.body());
  }

  private static List<String> keywords(JsonObject json, String list) {
    return json.getJsonArray(list).getValuesAs(JsonObject.class).stream()
        .map(o -> o.getString("keyword", "-"))
        .toList();
  }

  private void twoSeries() {
    series(first, "1.1", 10, (i, a) -> a.setString(Tag.SeriesDescription, VR.LO, "Without"));
    series(
        first,
        "1.2",
        10,
        (i, a) -> {
          a.setString(Tag.SeriesDescription, VR.LO, "With");
          a.setString(Tag.ContrastBolusAgent, VR.LO, "Iohexol");
          a.setInt(Tag.Exposure, VR.IS, 100 + i);
        });
  }

  @Test
  void twoSeriesAnswerTheirSettings() {
    twoSeries();
    JsonObject json = ok("compare", "--series", "1.1", "--with", "1.2");
    JsonObject all = ok("compare", "--series", "1.1", "--with", "1.2", "--all");
    assertAll(
        () ->
            assertEquals(
                List.of("ContrastBolusAgent", "SeriesDescription"),
                keywords(json, "differences").stream().sorted().toList()),
        () -> assertEquals(List.of("Exposure"), keywords(json, "constantOnOneSide")),
        () -> assertEquals(1, json.getJsonObject("folded").getInt("private")),
        () -> assertTrue(json.getBoolean("sameStudy")),
        () -> assertEquals(List.of(), keywords(json, "varyingInBoth")),
        () -> assertEquals(List.of("SOPInstanceUID"), keywords(all, "varyingInBoth")),
        () -> assertEquals(3, all.getJsonArray("differences").size()));
  }

  @Test
  void anImageFacesTheOneAtItsPosition() {
    series(first, "1.1", 5, (i, a) -> {});
    // starts 4 mm further: the third image faces the first one
    series(
        first, "1.2", 5, (i, a) -> a.setDouble(Tag.ImagePositionPatient, VR.DS, 0, 0, 4 + 2.0 * i));
    JsonObject json = ok("compare", "--series", "1.1", "--with", "1.2", "--image", "3");
    CommandResult out = run("compare", "--series", "1.1", "--with", "1.2", "--image", "9");
    JsonObject noPosition = ok("compare", "--series", "1.1", "--with", "1.2", "--image", "1");
    assertAll(
        () -> assertEquals("position", json.getString("pairing")),
        () -> assertEquals(1, json.getJsonObject("compared").getInt("image")),
        () -> assertEquals(CommandResult.ERROR, out.status()),
        () -> assertEquals("rank", noPosition.getString("pairing")));
  }

  @Test
  void twoImagesOfOneSeriesNeedBothNumbers() {
    series(first, "1.1", 3, (i, a) -> {});
    CommandResult same = run("compare", "--series", "1.1", "--with", "1.1");
    CommandResult half = run("compare", "--series", "1.1", "--with", "1.1", "--image", "1");
    JsonObject json =
        ok("compare", "--series", "1.1", "--with", "1.1", "--image", "1", "--with-image", "2");
    assertAll(
        () -> assertEquals(CommandResult.USAGE, same.status()),
        () -> assertEquals(CommandResult.USAGE, half.status()),
        () -> assertEquals(List.of("ImagePositionPatient"), keywords(json, "differences")));
  }

  @Test
  void theOddImageOfASeriesIsNamed() {
    series(first, "1.1", 20, (i, a) -> a.setString(Tag.KVP, VR.DS, i == 6 ? "80" : "120"));
    JsonObject json = ok("variation", "--series", "1.1");
    JsonObject odd = json.getJsonArray("odd").getJsonObject(0);
    assertAll(
        () -> assertEquals("KVP", odd.getString("keyword")),
        () -> assertEquals("[7]", odd.getJsonArray("images").toString()),
        () -> assertEquals(1, json.getJsonObject("folded").getInt("per-image")));
  }

  @Test
  void theSeriesOfTwoStudiesAreMatched() {
    series(first, "1.1", 3, (i, a) -> a.setString(Tag.Manufacturer, VR.LO, "A"));
    series(second, "2.1", 3, (i, a) -> a.setString(Tag.Manufacturer, VR.LO, "B"));
    series(second, "2.2", 3, (i, a) -> a.setString(Tag.Manufacturer, VR.LO, "B"));
    JsonObject json = ok("compare-studies", "--study", "1", "--with-study", "2");
    List<JsonObject> rows = json.getJsonArray("series").getValuesAs(JsonObject.class);
    assertAll(
        () -> assertEquals(List.of("Manufacturer"), keywords(json, "differences")),
        () -> assertEquals(2, rows.size()),
        () -> assertTrue(rows.getFirst().containsKey("reference")),
        () -> assertFalse(rows.getLast().containsKey("reference")),
        () ->
            assertEquals(
                CommandResult.USAGE,
                run("compare-studies", "--study", "1", "--with-study", "1").status()));
  }

  @Test
  void theIdentityOfAPatientIsCheckedAndItsDoubleNamed() {
    series(first, "1.1", 2, (i, a) -> {});
    series(second, "2.1", 2, (i, a) -> a.setString(Tag.PatientName, VR.PN, "Doe^Jane"));
    MediaSeriesGroup same = patient("P3", "DOE^JANE");
    patient("P2", "SMITH^A");
    for (MediaSeriesGroup node : List.of(patient, same)) {
      node.setTag(TagD.get(Tag.PatientBirthDate), TagD.getDicomDate("19700101"));
    }
    JsonObject json = ok("check-patient", "--patient", "P1");
    JsonObject name = json.getJsonArray("attributes").getJsonObject(0);
    JsonObject related = json.getJsonArray("relatedPatients").getJsonObject(0);
    assertAll(
        () -> assertFalse(json.getBoolean("consistent")),
        () -> assertEquals(2, json.getInt("studies")),
        () -> assertEquals("PatientName", name.getString("keyword")),
        () -> assertEquals("writing", name.getString("agreement")),
        () -> assertEquals(1, json.getJsonArray("relatedPatients").size()),
        () -> assertEquals("P3", related.getString("patientID")),
        () -> assertEquals("same-name-and-birth-date", related.getString("reason")),
        () -> assertEquals(CommandResult.ERROR, run("check-patient", "--patient", "P9").status()));
  }

  @Test
  void twoPatientsWithOneIdentifierAreCheckedTogether() {
    MediaSeriesGroup other = study(patient("P1", "DOE^J"), "3", "20260701");
    series(first, "1.1", 2, (i, a) -> {});
    series(other, "3.1", 2, (i, a) -> a.setString(Tag.PatientName, VR.PN, "DOE^J"));
    JsonObject json = ok("check-patient", "--patient", "P1");
    JsonObject name = json.getJsonArray("attributes").getJsonObject(0);
    assertAll(
        () -> assertEquals(2, json.getInt("patients")),
        () -> assertEquals("different", name.getString("agreement")),
        () -> assertEquals(2, name.getJsonArray("values").size()));
  }

  @Test
  void aRemoteCallerGetsNoIdentityAndNoPrivateAttribute() {
    series(first, "1.1", 3, (i, a) -> {});
    series(
        second,
        "2.1",
        3,
        (i, a) -> {
          a.setString(Tag.PatientName, VR.PN, "ROE^RICHARD");
          a.setString(Tag.KVP, VR.DS, "100");
        });
    CommandResult result =
        CommandContext.runWith(
            new CommandContext(CommandOrigin.REMOTE),
            () -> run("compare", "--series", "1.1", "--with", "2.1", "--all"));
    assertAll(
        () -> assertEquals(CommandResult.OK, result.status(), result.error()),
        () -> assertTrue(result.body().contains("KVP")),
        () -> assertFalse(result.body().contains("ROE")),
        () -> assertFalse(result.body().contains("RICHARD")),
        () -> assertFalse(result.body().contains("ACME")));
  }

  @Test
  void aCanceledComparisonStops() {
    twoSeries();
    MediaSeries<?> a = model.findSeries("1.1").orElseThrow();
    MediaSeries<?> b = model.findSeries("1.2").orElseThrow();
    List<Integer> read = new ArrayList<>();
    assertThrows(
        CancellationException.class,
        () -> MetadataComparisons.series(a, b, () -> read.size() > 2, read::add));
    assertTrue(read.size() < 10, "stops inside the first series");
  }
}
