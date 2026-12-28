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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.dicom.explorer.DicomModel;

class LoadRemoteDicomURLTest {

  @Test
  void httpAndFileUrlsAreLoadable(@TempDir Path dir) {
    String file = dir.resolve("a b.dcm").toUri().toString();
    for (String url : new String[] {"http://host/a.dcm", "https://host/a?b=c", file}) {
      assertEquals(url.replace("file:///", "file:/"), toText(url));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"ftp://host/a.dcm", "jar:file:/a.jar!/a.dcm", "a.dcm", "http://a b/", ""})
  void otherUrlsAreRefused(String url) {
    assertNull(LoadRemoteDicomURL.toLoadableUrl(url));
  }

  @Test
  @DisabledOnOs(OS.WINDOWS) // a network share there
  void aFileUrlWithAHostIsRefused() {
    assertNull(LoadRemoteDicomURL.toLoadableUrl("file://home/file.dcm"));
  }

  @Test
  void aRefusedUrlLeavesNoPatientInTheModel() throws Exception {
    DicomModel model = new DicomModel();
    new LoadRemoteDicomURL(new String[] {"ftp://host/a.dcm", null}, model).doInBackground();
    assertTrue(model.getChildren(MediaSeriesGroupNode.rootNode).isEmpty());
  }

  private static String toText(String url) {
    return LoadRemoteDicomURL.toLoadableUrl(url).toString();
  }
}
