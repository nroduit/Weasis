/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.qr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ServerSocket;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.net.ApplicationEntity;
import org.dcm4che3.net.Association;
import org.dcm4che3.net.Connection;
import org.dcm4che3.net.Device;
import org.dcm4che3.net.TransferCapability;
import org.dcm4che3.net.pdu.PresentationContext;
import org.dcm4che3.net.service.BasicCFindSCP;
import org.dcm4che3.net.service.BasicQueryTask;
import org.dcm4che3.net.service.DicomServiceRegistry;
import org.dcm4che3.net.service.QueryTask;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.utils.SeriesInstanceList;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.RetrieveType;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.UsageType;
import org.weasis.dicom.explorer.pref.node.DefaultDicomNode;
import org.weasis.dicom.param.AdvancedParams;

/**
 * Tests that the SOP classes a C-GET offers come from the image level C-FIND of the series, against
 * an archive answering that query on the loopback interface.
 */
class RetrieveContextSopClassesTest {

  private static final String SCP_AET = "CLASSES-SCP";
  private static final String STUDY_UID = "1.2.826.0.1.3680043.2.1125.9.1";
  private static final String SERIES_UID = STUDY_UID + ".1";

  /** Instances the archive returns, each with the SOP class it answers (null for none). */
  private static final List<String> INSTANCE_CLASSES = new CopyOnWriteArrayList<>();

  private static final AtomicInteger QUERIES = new AtomicInteger();

  private static Device scpDevice;
  private static ExecutorService scpExecutor;
  private static ScheduledExecutorService scpScheduledExecutor;
  private static int port;

  @BeforeAll
  static void startScp() throws Exception {
    try (var socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    var conn = new Connection(null, "localhost", port);
    scpDevice = new Device("classes-scp");
    scpDevice.addConnection(conn);
    var ae = new ApplicationEntity(SCP_AET);
    ae.setAssociationAcceptor(true);
    ae.addConnection(conn);
    ae.addTransferCapability(new TransferCapability(null, "*", TransferCapability.Role.SCP, "*"));
    scpDevice.addApplicationEntity(ae);

    var registry = new DicomServiceRegistry();
    registry.addDicomService(
        new BasicCFindSCP(UID.StudyRootQueryRetrieveInformationModelFind) {
          @Override
          protected QueryTask calculateMatches(
              Association as, PresentationContext pc, Attributes rq, Attributes keys) {
            QUERIES.incrementAndGet();
            Iterator<Attributes> matches = matches(keys).iterator();
            return new BasicQueryTask(as, pc, rq, keys) {
              @Override
              protected boolean hasMoreMatches() {
                return matches.hasNext();
              }

              @Override
              protected Attributes nextMatch() {
                return matches.next();
              }
            };
          }
        });
    scpDevice.setDimseRQHandler(registry);

    scpExecutor = Executors.newCachedThreadPool();
    scpScheduledExecutor = Executors.newSingleThreadScheduledExecutor();
    scpDevice.setExecutor(scpExecutor);
    scpDevice.setScheduledExecutor(scpScheduledExecutor);
    scpDevice.bindConnections();
  }

  @AfterAll
  static void stopScp() {
    if (scpDevice != null) {
      scpDevice.unbindConnections();
    }
    if (scpExecutor != null) {
      scpExecutor.shutdownNow();
    }
    if (scpScheduledExecutor != null) {
      scpScheduledExecutor.shutdownNow();
    }
  }

  @BeforeEach
  void reset() {
    INSTANCE_CLASSES.clear();
    QUERIES.set(0);
  }

  private static List<Attributes> matches(Attributes keys) {
    List<Attributes> matches = new CopyOnWriteArrayList<>();
    if (!SERIES_UID.equals(keys.getString(Tag.SeriesInstanceUID))) {
      return matches;
    }
    int index = 0;
    for (String cuid : INSTANCE_CLASSES) {
      index++;
      var match = new Attributes();
      match.setString(Tag.StudyInstanceUID, VR.UI, STUDY_UID);
      match.setString(Tag.SeriesInstanceUID, VR.UI, SERIES_UID);
      match.setString(Tag.SOPInstanceUID, VR.UI, SERIES_UID + "." + index);
      match.setInt(Tag.InstanceNumber, VR.IS, index);
      if (!cuid.isEmpty()) {
        match.setString(Tag.SOPClassUID, VR.UI, cuid);
      }
      matches.add(match);
    }
    return matches;
  }

  private static RetrieveContext context(DicomModel model) {
    return new RetrieveContext(
        RetrieveType.CGET,
        new AdvancedParams(),
        new DefaultDicomNode("calling", "CLASSES-SCU", "localhost", 11112, UsageType.BOTH),
        new DefaultDicomNode("archive", SCP_AET, "localhost", port, UsageType.BOTH),
        model,
        null,
        null,
        null);
  }

  private static DicomSeries series(SeriesInstanceList instanceList) {
    DicomSeries series = new DicomSeries(SERIES_UID);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), SERIES_UID);
    series.setTag(TagW.WadoInstanceReferenceList, instanceList);
    return series;
  }

  private static DicomModel modelWith(DicomSeries series) {
    DicomModel model = new DicomModel();
    MediaSeriesGroup patient =
        new MediaSeriesGroupNode(TagW.PatientPseudoUID, "PSEUDO", DicomModel.patient.tagView());
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(TagD.Level.STUDY), STUDY_UID, null);
    study.setTag(TagD.get(Tag.StudyInstanceUID), STUDY_UID);
    model.addHierarchyNode(patient, study);
    model.addHierarchyNode(study, series);
    return model;
  }

  @Test
  void theSopClassesOfTheSeriesComeWithItsInstances() {
    INSTANCE_CLASSES.addAll(
        List.of(
            UID.BreastTomosynthesisImageStorage,
            UID.BreastTomosynthesisImageStorage,
            UID.SecondaryCaptureImageStorage));
    SeriesInstanceList instanceList = new SeriesInstanceList();
    DicomSeries series = series(instanceList);
    RetrieveContext context = context(modelWith(series));

    Set<String> classes = context.getSopClasses(series);

    assertEquals(
        Set.of(UID.BreastTomosynthesisImageStorage, UID.SecondaryCaptureImageStorage), classes);
    // The same query lists the instances, which gives the progress bar its total
    assertEquals(3, instanceList.size());
  }

  @Test
  void theSeriesIsEnumeratedOnce() {
    INSTANCE_CLASSES.add(UID.CTImageStorage);
    SeriesInstanceList instanceList = new SeriesInstanceList();
    DicomSeries series = series(instanceList);
    RetrieveContext context = context(modelWith(series));

    context.getSopClasses(series);
    context.getSopClasses(series);
    context.fillInstances(series);

    assertEquals(1, QUERIES.get());
    assertEquals(Set.of(UID.CTImageStorage), context.getSopClasses(series));
  }

  @Test
  void anArchiveThatDoesNotReturnTheSopClassLeavesTheStaticList() {
    INSTANCE_CLASSES.add("");
    SeriesInstanceList instanceList = new SeriesInstanceList();
    DicomSeries series = series(instanceList);
    RetrieveContext context = context(modelWith(series));

    assertTrue(context.getSopClasses(series).isEmpty());
    assertTrue(context.getSopClasses(series).isEmpty());
    assertEquals(1, QUERIES.get());
    assertEquals(1, instanceList.size());
  }

  @Test
  void aSeriesAlreadyEnumeratedIsStillAskedForItsSopClasses() {
    INSTANCE_CLASSES.add(UID.MRImageStorage);
    SeriesInstanceList instanceList = new SeriesInstanceList();
    DicomSeries series = series(instanceList);
    RetrieveContext context = context(modelWith(series));
    // A resumed series whose instances another context listed
    context(modelWith(series)).fillInstances(series);
    QUERIES.set(0);

    assertEquals(Set.of(UID.MRImageStorage), context.getSopClasses(series));
    assertEquals(1, QUERIES.get());
    assertEquals(1, instanceList.size());
  }

  @Test
  void aSeriesOutOfTheModelHasNoSopClass() {
    DicomSeries series = series(new SeriesInstanceList());
    RetrieveContext context = context(new DicomModel());

    assertTrue(context.getSopClasses(series).isEmpty());
    assertEquals(0, QUERIES.get());
  }
}
