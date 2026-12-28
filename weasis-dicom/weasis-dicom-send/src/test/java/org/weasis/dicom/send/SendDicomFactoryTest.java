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

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SendDicomFactoryTest {

  @ParameterizedTest(name = "send {0}, annotations {1}, for annotations {2}")
  @CsvSource({
    "true,  true,  true,  true",
    "true,  false, true,  true",
    // the defect: the export of the annotations had no page when the send tool is off
    "false, true,  true,  true",
    "false, false, true,  false",
    "true,  true,  false, true",
    "true,  false, false, true",
    // the send tool stays hidden when only the export of the annotations is on
    "false, true,  false, false",
    "false, false, false, false",
  })
  void thePageIsCreatedForTheToolOrForTheAnnotations(
      boolean sendOn, boolean annotationsOn, boolean forAnnotations, boolean expected) {
    assertEquals(expected, SendDicomFactory.isPageWanted(sendOn, annotationsOn, forAnnotations));
  }
}
