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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.setting.Setting;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.ExplorerSettings.PatientOpening;
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;

@DisplayNameGeneration(ReplaceUnderscores.class)
class PluginOpeningStrategyTest {

  private final List<ViewerPlugin<?>> viewers = new ArrayList<>();
  private MockedStatic<GuiUtils> gui;
  private MockedStatic<Settings> settings;

  @BeforeEach
  void setUp() {
    UICore core = mock(UICore.class);
    when(core.getViewerPlugins()).thenReturn(viewers);
    gui = mockStatic(GuiUtils.class, CALLS_REAL_METHODS);
    gui.when(GuiUtils::getUICore).thenReturn(core);
    settings = mockStatic(Settings.class);
  }

  @AfterEach
  void tearDown() {
    settings.close();
    gui.close();
  }

  private void opening(PatientOpening value) {
    Setting<PatientOpening> setting = ExplorerSettings.PATIENT_OPENING;
    settings.when(() -> Settings.get(setting)).thenReturn(value);
  }

  private static PluginOpeningStrategy strategy() {
    return new PluginOpeningStrategy(OpeningViewer.ALL_PATIENTS, false, false);
  }

  private static MediaSeriesGroup patient(String uid) {
    return new MediaSeriesGroupNode(TagD.getUID(Level.PATIENT), uid, null);
  }

  @Test
  void the_first_three_patients_of_a_load_open_by_default() {
    opening(PatientOpening.AUTO);
    PluginOpeningStrategy load = strategy();
    assertAll(
        () -> assertTrue(load.admits(patient("a"))),
        () -> assertTrue(load.admits(patient("b"))),
        () -> assertTrue(load.admits(patient("c"))),
        () -> assertFalse(load.admits(patient("d"))),
        // the further series of an opened patient still reach its viewer
        () -> assertTrue(load.admits(patient("a"))),
        () -> assertTrue(strategy().admits(patient("d")), "the limit is per load"));
  }

  @Test
  void the_archives_of_a_folder_share_the_limit_of_the_load() {
    opening(PatientOpening.AUTO);
    PluginOpeningStrategy load = strategy();
    PluginOpeningStrategy archive = load.forPart();
    assertTrue(load.admits(patient("a")));
    assertTrue(load.admits(patient("b")));
    assertTrue(archive.admits(patient("c")));
    load.reset();
    assertAll(
        () -> assertFalse(archive.admits(patient("d"))),
        () -> assertFalse(load.forPart().admits(patient("e"))),
        () -> assertTrue(archive.admits(patient("a"))));
  }

  @Test
  void the_end_of_one_object_does_not_end_a_strategy_shared_by_a_retrieve() {
    MediaSeriesGroup patient = patient("a");
    PluginOpeningStrategy retrieve = strategy();
    retrieve.setFullImportSession(false);
    retrieve.addPatient(patient);
    retrieve.reset();
    assertTrue(retrieve.containsPatient(patient));

    PluginOpeningStrategy load = strategy();
    load.addPatient(patient);
    load.reset();
    assertFalse(load.containsPatient(patient));
  }

  @Test
  void every_patient_opens_when_asked() {
    opening(PatientOpening.ALL);
    PluginOpeningStrategy load = strategy();
    for (int i = 0; i < 60; i++) {
      assertTrue(load.admits(patient("p" + i)));
    }
  }

  @Test
  void a_patient_renamed_while_loading_gives_its_place_back() {
    opening(PatientOpening.ONE);
    PluginOpeningStrategy load = strategy();
    assertTrue(load.admits(patient("placeholder")));
    assertFalse(load.admits(patient("real")));
    load.removePatient(patient("placeholder"));
    assertTrue(load.admits(patient("real")));
  }

  @Test
  void with_one_patient_a_slow_load_does_not_replace_the_patient_being_read() throws Exception {
    opening(PatientOpening.ONE);
    ViewerPlugin<?> viewer = mock(ViewerPlugin.class);
    when(viewer.getGroupID()).thenReturn(patient("read"));
    viewers.add(viewer);
    PluginOpeningStrategy quick = strategy();
    PluginOpeningStrategy slow = strategy();
    assertTrue(quick.admits(patient("new")));
    Thread.sleep(3100); // over TabFocusPolicy.DEFAULT_AUTO_THRESHOLD
    assertAll(
        () -> assertFalse(slow.admits(patient("new"))),
        () -> assertTrue(slow.admits(patient("read")), "the patient shown goes on loading"));
  }
}
