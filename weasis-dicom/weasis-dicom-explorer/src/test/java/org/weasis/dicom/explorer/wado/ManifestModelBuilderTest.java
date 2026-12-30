/*
 * Copyright (c) 2024 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.wado;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.CommandPolicy;
import org.weasis.core.api.media.data.AttributeSource;
import org.weasis.dicom.mf.ArcParameters;

/**
 * Tests the arcQuery options read from a manifest: the series-level bulk-retrieve opt-in ({@code
 * seriesRetrieve}, only for {@code DICOM_WEB} manifests) and the thumbnail service configuration
 * ({@code thumbnailMode}).
 *
 * <p>The system-property fallbacks are intentionally not exercised here: mutating a process-global
 * property would break under the parallel test runner.
 */
class ManifestModelBuilderTest {

  /** Backs an {@link AttributeSource} with a fixed map so a single attribute can be set. */
  private static AttributeSource source(String seriesRetrieve) {
    Map<String, String> attributes =
        seriesRetrieve == null ? Map.of() : Map.of("seriesRetrieve", seriesRetrieve);
    return attributes::get;
  }

  @Test
  void theThumbnailModeAttributeConfiguresTheArchive() {
    String baseUrl = "http://arc-manifest/dicomweb";
    AttributeSource source = Map.of("thumbnailMode", "WADO_URI")::get;

    ManifestModelBuilder.registerThumbnailService(source, baseUrl);

    assertEquals(ThumbnailMode.WADO_URI, ThumbnailServiceRegistry.configuredMode(baseUrl));
  }

  @Test
  void anArchiveWithoutThumbnailModeKeepsProbingTheServices() {
    String baseUrl = "http://arc-manifest-default/dicomweb";
    ManifestModelBuilder.registerThumbnailService(source(null), baseUrl);

    assertEquals(ThumbnailMode.AUTO, ThumbnailServiceRegistry.configuredMode(baseUrl));
  }

  @Test
  void notWadoRsIsNeverBulk() {
    // The DICOM_WEB gate wins even when the attribute explicitly opts in.
    assertFalse(ManifestModelBuilder.isBulkSeriesRetrieve(source("true"), false));
    assertFalse(ManifestModelBuilder.isBulkSeriesRetrieve(source(null), false));
  }

  @Test
  void wadoRsWithAttributeTrueIsBulk() {
    assertTrue(ManifestModelBuilder.isBulkSeriesRetrieve(source("true"), true));
    assertTrue(ManifestModelBuilder.isBulkSeriesRetrieve(source("TRUE"), true));
    assertTrue(ManifestModelBuilder.isBulkSeriesRetrieve(source("True"), true));
  }

  @Test
  void wadoRsWithAttributeFalseOrGarbageIsNotBulk() {
    assertFalse(ManifestModelBuilder.isBulkSeriesRetrieve(source("false"), true));
    assertFalse(ManifestModelBuilder.isBulkSeriesRetrieve(source("0"), true));
    assertFalse(ManifestModelBuilder.isBulkSeriesRetrieve(source("yes"), true));
  }

  @Test
  void wadoRsWithoutAttributeDefaultsToNotBulk() {
    // No attribute and (by default) no system property set.
    assertFalse(ManifestModelBuilder.isBulkSeriesRetrieve(source(null), true));
  }

  @Test
  void anArchiveThePolicyRefusesStopsTheManifestBeforeAnythingIsBuilt() {
    CommandPolicy policy =
        CommandPolicy.defaults()
            .withNetwork(
                new CommandPolicy.NetworkRules(true, Set.of("pacs.example.org"), false, Set.of()));
    AttributeSource other =
        Map.of(ArcParameters.BASE_URL, "https://elsewhere.example.com/wado")::get;

    ReaderParams remote = new ReaderParams(null, new HashMap<>());
    remote.gate = location -> policy.checkLocation(CommandOrigin.REMOTE, location, false);
    ReaderParams person = new ReaderParams(null, new HashMap<>());

    ManifestRefusedException refused =
        assertThrows(
            ManifestRefusedException.class,
            () -> ManifestModelBuilder.buildArcQueryParameters(other, remote));
    assertEquals("network.readHosts", refused.refusal().key());
    assertDoesNotThrow(
        () -> ManifestModelBuilder.requireAllowed("https://pacs.example.org/wado", remote));
    assertDoesNotThrow(
        () -> ManifestModelBuilder.requireAllowed("https://elsewhere.example.com/wado", person));
  }

  /** Security: the message of a server is never shown as HTML (GHSA-8c27-qgqg-fjp3). */
  @Test
  void theMessageOfAServerIsPlainText() {
    Object[] lines =
        ManifestModelBuilder.plainMessage(
            "<html>Test<object classid=\"javax.swing.JButton\"></object>\n\nsecond"); // NON-NLS
    org.junit.jupiter.api.Assertions.assertEquals(3, lines.length);
    for (Object line : lines) {
      javax.swing.JLabel label = (javax.swing.JLabel) line;
      org.junit.jupiter.api.Assertions.assertNull(
          label.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey), label.getText());
    }
  }
}
