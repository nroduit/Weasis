/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.compare;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.AnonymizationAction;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.dicom.codec.compare.AttributePath.Step;

class AttributeMaskTest {

  private static final AttributePath NAME =
      new AttributePath(List.of(Step.of(Tag.PatientName, null)));

  private static Optional<String> masked(AnonymizationAction action, String name) {
    return IdentityMask.uniform(action)
        .callMasked(() -> AttributeMask.text(NAME, ElementValue.of(VR.PN, name)));
  }

  @Test
  void aRemovedValueIsHiddenAndTwoNamesStayDifferent() {
    Optional<String> jane = masked(AnonymizationAction.PSEUDONYMIZE, "DOE^JANE");
    Optional<String> john = masked(AnonymizationAction.PSEUDONYMIZE, "DOE^JOHN");
    assertAll(
        () -> assertEquals(Optional.empty(), masked(AnonymizationAction.REMOVE, "DOE^JANE")),
        () -> assertEquals(Optional.empty(), masked(AnonymizationAction.CLEAR, "DOE^JANE")),
        () -> assertEquals(Optional.of("DOE^JANE"), masked(AnonymizationAction.KEEP, "DOE^JANE")),
        () -> assertTrue(jane.isPresent()),
        () -> assertFalse(jane.orElseThrow().contains("DOE")),
        () -> assertNotEquals(jane, john));
  }

  @Test
  void anAttributeInARemovedSequenceIsHidden() {
    AttributePath nested =
        AttributePath.child(
            List.of(Step.of(Tag.PatientName, null).inItem("1")), Step.of(0x00091010, "ACME"));
    assertTrue(
        IdentityMask.uniform(AnonymizationAction.REMOVE)
            .callMasked(() -> AttributeMask.isHidden(nested)));
  }

  @Test
  void aDateIsShiftedAsADate() {
    AttributePath date = new AttributePath(List.of(Step.of(Tag.StudyDate, null)));
    assertEquals(
        Optional.of("2026-01-31"),
        new IdentityMask(
                _ -> AnonymizationAction.SHIFT, IdentityMask.saltedPseudonymizer(new byte[0]), 30)
            .callMasked(() -> AttributeMask.text(date, ElementValue.of(VR.DA, "20260101"))));
  }
}
