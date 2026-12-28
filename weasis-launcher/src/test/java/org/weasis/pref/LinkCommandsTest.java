/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.pref;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LinkCommandsTest {

  @Test
  void aLinkCallsOnlyTheNamespacesThatOpenData() {
    System.clearProperty(LinkCommands.P_SCOPES);
    assertAll(
        () -> assertTrue(LinkCommands.isAllowed("dicom")),
        () -> assertTrue(LinkCommands.isAllowed("DICOM")),
        () -> assertTrue(LinkCommands.isAllowed("image")),
        () -> assertTrue(LinkCommands.isAllowed("acquire")),
        () -> assertFalse(LinkCommands.isAllowed("plugins")),
        () -> assertFalse(LinkCommands.isAllowed("config")),
        () -> assertFalse(LinkCommands.isAllowed("script")),
        () -> assertTrue(LinkCommands.isAllowed("weasis")),
        () -> assertFalse(LinkCommands.isAllowed("hp")),
        () -> assertFalse(LinkCommands.isAllowed("view2d")),
        () -> assertFalse(LinkCommands.isAllowed(null)));
  }

  @Test
  void theAdministratorAddsNamespaces() {
    System.setProperty(LinkCommands.P_SCOPES, " View2d , hp,");
    try {
      assertAll(
          () -> assertTrue(LinkCommands.isAllowed("view2d")),
          () -> assertTrue(LinkCommands.isAllowed("hp")),
          () -> assertFalse(LinkCommands.isAllowed("plugins")));
    } finally {
      System.clearProperty(LinkCommands.P_SCOPES);
    }
  }

  @Test
  void aLinkStartsALessonAndCallsNoOtherGuideVerb() {
    assertAll(
        () -> assertTrue(LinkCommands.isAllowed("guide", "run")),
        () -> assertTrue(LinkCommands.isAllowed("Guide", "RUN")),
        () -> assertFalse(LinkCommands.isAllowed("guide")),
        () -> assertFalse(LinkCommands.isAllowed("guide", "show")),
        () -> assertFalse(LinkCommands.isAllowed("guide", "answer")),
        () -> assertFalse(LinkCommands.isAllowed("guide", null)),
        () -> assertFalse(LinkCommands.isAllowed("script", "run")),
        () -> assertTrue(LinkCommands.isAllowed("dicom", "get")));
  }

  @Test
  void aLinkFollowsAFhirCastTopicAndCallsNoOtherFhirVerb() {
    assertAll(
        () -> assertTrue(LinkCommands.isAllowed("fhir", "cast-follow")),
        () -> assertFalse(LinkCommands.isAllowed("fhir")),
        () -> assertFalse(LinkCommands.isAllowed("fhir", "cast-connect")),
        () -> assertFalse(LinkCommands.isAllowed("fhir", "open")),
        () -> assertFalse(LinkCommands.isAllowed("fhir", "search")));
  }
}
