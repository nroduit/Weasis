/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.dcm4che3.net.Status;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.param.DicomProgress;
import org.weasis.dicom.param.DicomState;

class StoreResultTest {

  private static void respond(DicomProgress progress, String uid, int status) {
    Attributes response = new Attributes();
    response.setString(Tag.AffectedSOPInstanceUID, VR.UI, uid);
    response.setInt(Tag.Status, VR.US, status);
    progress.setAttributes(response);
  }

  @Test
  void aCStoreIsReadResponseByResponseNotByItsLastOne() {
    DicomProgress progress = new DicomProgress();
    StoreResult.Collector responses = new StoreResult.Collector();
    progress.addProgressListener(responses);
    respond(progress, "1.1", Status.Success);
    respond(progress, "1.2", Status.ProcessingFailure);
    respond(progress, "1.3", Status.CoercionOfDataElements);
    // the state of the association tells the last response only
    StoreResult result = responses.result(new DicomState(Status.Success, "done", null));

    assertAll(
        () -> assertFalse(result.complete(), "one instance was refused"),
        () -> assertTrue(result.anyStored()),
        () -> assertTrue(result.isStored("1.1")),
        () -> assertFalse(result.isStored("1.2")),
        () -> assertTrue(result.isStored("1.3"), "a warning stores the instance"),
        () -> assertFalse(result.isStored("1.4"), "never answered"),
        () -> assertEquals(Set.of("1.2"), result.failed()));
  }

  @Test
  void anAssociationThatBrokeKeepsWhatWasAcknowledgedBefore() {
    DicomProgress progress = new DicomProgress();
    StoreResult.Collector responses = new StoreResult.Collector();
    progress.addProgressListener(responses);
    respond(progress, "1.1", Status.Success);
    StoreResult result =
        responses.result(new DicomState(Status.UnableToProcess, "connection lost", null));

    assertAll(
        () -> assertFalse(result.complete()),
        () -> assertTrue(result.isStored("1.1")),
        () -> assertFalse(result.isStored("1.2")),
        () -> assertEquals("connection lost", result.message()));
  }

  @Test
  void anAnswerForAllAtOnceStoresEverythingButWhatItRefused() {
    StoreResult all = StoreResult.of(new DicomState(Status.Success, "ok", null), Set.of());
    StoreResult part =
        StoreResult.of(new DicomState(Status.OneOrMoreFailures, "1.2 -> 272", null), Set.of("1.2"));
    StoreResult none = StoreResult.of(new DicomState(Status.UnableToProcess, "404", null), null);

    assertAll(
        () -> assertTrue(all.complete()),
        () -> assertTrue(all.isStored("1.1")),
        () -> assertFalse(part.complete()),
        () -> assertTrue(part.anyStored()),
        () -> assertTrue(part.isStored("1.1")),
        () -> assertFalse(part.isStored("1.2")),
        () -> assertFalse(none.anyStored()),
        () -> assertFalse(none.isStored("1.1")),
        () -> assertFalse(StoreResult.failure("no route").anyStored()));
  }
}
