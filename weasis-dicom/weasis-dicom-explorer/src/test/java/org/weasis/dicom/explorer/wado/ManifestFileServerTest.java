/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.wado;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.CommandPolicy;
import org.weasis.core.api.media.data.AttributeSource;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.utils.SeriesInstanceList;
import org.weasis.dicom.mf.ArcParameters;
import org.weasis.dicom.mf.SopInstance;
import org.weasis.dicom.mf.WadoParameters;
import org.weasis.pref.FileServerPolicy;

/** A manifest loaded by a link cannot name a file server the link may not open. */
class ManifestFileServerTest {

  private static ReaderParams refuseFileServers() {
    ReaderParams params = new ReaderParams(null, new HashMap<>());
    params.gate =
        location ->
            FileServerPolicy.server(location)
                .map(server -> new CommandPolicy.Refusal("link.file.server", server));
    return params;
  }

  private static void check(String baseUrl, String file) {
    check(baseUrl, file, null);
  }

  private static void check(String baseUrl, String file, String thumbnail) {
    DicomSeries series = new DicomSeries("1.2.3");
    series.setTag(TagW.WadoParameters, new WadoParameters(baseUrl, false));
    series.setTag(TagW.DirectDownloadThumbnail, thumbnail);
    SopInstance sop = new SopInstance("1.2.3.4", null);
    sop.setDirectDownloadFile(file);
    SeriesInstanceList instances = new SeriesInstanceList();
    instances.addSopInstance(sop);
    ManifestModelBuilder.requireAllowedFiles(series, instances, refuseFileServers());
  }

  @Test
  void otherFilesAreAccepted() {
    assertDoesNotThrow(() -> check("", "file:///data/a.dcm"));
    assertDoesNotThrow(() -> check("https://pacs/files/", "a.dcm"));
    assertDoesNotThrow(() -> check("https://pacs/wado", null));
  }

  @Test
  void anInstanceOnAFileServerIsRefusedWhateverPartNamesIt() {
    assertThrows(ManifestRefusedException.class, () -> check("", "file://nas/share/a.dcm"));
    assertThrows(ManifestRefusedException.class, () -> check("file://nas/share/", "a.dcm"));
  }

  @Test
  void aThumbnailOnAFileServerIsRefused() {
    assertDoesNotThrow(() -> check("https://pacs/", "a.dcm", "a.jpg"));
    assertThrows(
        ManifestRefusedException.class,
        () -> check("https://pacs/", "a.dcm", "file://nas/share/a.jpg"));
    assertThrows(ManifestRefusedException.class, () -> check("", "a.dcm", "file:\\\\nas\\a.jpg"));
  }

  @Test
  void anArchiveOnAFileServerIsRefused() {
    AttributeSource arcQuery = Map.of(ArcParameters.BASE_URL, "file://nas/share/")::get;
    ReaderParams params = refuseFileServers();
    assertThrows(
        ManifestRefusedException.class,
        () -> ManifestModelBuilder.buildArcQueryParameters(arcQuery, params));
  }
}
