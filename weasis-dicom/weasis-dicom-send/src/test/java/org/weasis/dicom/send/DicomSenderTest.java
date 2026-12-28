/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.send;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.dcm4che3.net.Status;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.param.DicomProgress;
import org.weasis.dicom.param.DicomState;

class DicomSenderTest {

  private static Attributes failed(String uid, int reason) {
    Attributes item = new Attributes();
    item.setString(Tag.ReferencedSOPInstanceUID, VR.UI, uid);
    item.setInt(Tag.FailureReason, VR.US, reason);
    return item;
  }

  @Test
  void theInstancesAStowResponseRefusedAreReadFromItsState() {
    Attributes response = new Attributes();
    Sequence sequence = response.newSequence(Tag.FailedSOPSequence, 2);
    sequence.add(failed("1.2.840.1.1", 272)); // NON-NLS
    sequence.add(failed("2.25.33", 49442)); // NON-NLS

    DicomState state = StowRS.buildErrorMessage(response, new DicomState(new DicomProgress()), 5);

    assertEquals(Status.OneOrMoreFailures, state.getStatus());
    assertEquals(Set.of("1.2.840.1.1", "2.25.33"), DicomSender.failedInstances(state));
  }

  @Test
  void aResponseWithoutFailureAndARequestThatFailedNameNoInstance() {
    DicomState stored = StowRS.buildErrorMessage(null, new DicomState(new DicomProgress()), 5);
    DicomState refused =
        new DicomState(Status.UnableToProcess, "HTTP 403 for 1.2.3 -> 4", null); // NON-NLS

    assertTrue(DicomSender.failedInstances(stored).isEmpty());
    assertTrue(DicomSender.failedInstances(refused).isEmpty());
  }
}
