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

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;

/**
 * The first object of several series arrives at the same time, each correcting the identity a
 * manifest gave to the patient: the patient and its series stay once in the model.
 */
class DicomModelMergeTest {

  private static final int SERIES = 6;
  private static final int THREADS = 8;

  @Test
  void severalDownloadsCorrectingTheSamePatientLeaveOnePatient() throws Exception {
    for (int run = 0; run < 40; run++) {
      DicomModel model = new DicomModel();
      MediaSeriesGroup patient =
          new MediaSeriesGroupNode(
              TagW.PatientPseudoUID, "manifest", DicomModel.patient.tagView()); // NON-NLS
      MediaSeriesGroup study =
          new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), "1.2", DicomModel.study.tagView());
      model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
      model.addHierarchyNode(patient, study);
      for (int i = 0; i < SERIES; i++) {
        model.addHierarchyNode(study, new DicomSeries("1.2." + i)); // NON-NLS
      }

      CyclicBarrier together = new CyclicBarrier(THREADS);
      List<Thread> threads = new ArrayList<>();
      for (int i = 0; i < THREADS; i++) {
        threads.add(
            Thread.ofPlatform()
                .start(
                    () -> {
                      try {
                        together.await();
                      } catch (Exception e) {
                        throw new IllegalStateException(e);
                      }
                      model.mergePatientUID("manifest", "files", null); // NON-NLS
                    }));
      }
      for (Thread thread : threads) {
        thread.join();
      }

      List<MediaSeriesGroup> patients =
          new ArrayList<>(model.getChildren(MediaSeriesGroupNode.rootNode));
      assertEquals(1, patients.size(), "one patient");
      List<MediaSeriesGroup> studies = new ArrayList<>(model.getChildren(patients.getFirst()));
      assertEquals(1, studies.size(), "its study once");
      assertEquals(SERIES, model.getChildren(studies.getFirst()).size(), "each series once");
    }
  }
}
