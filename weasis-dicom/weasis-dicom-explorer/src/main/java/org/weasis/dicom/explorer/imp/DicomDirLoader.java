/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.imp;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.BulkData;
import org.dcm4che3.data.Fragments;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.dcm4che3.img.DicomImageReader;
import org.dcm4che3.img.Transcoder;
import org.dcm4che3.img.stream.BytesWithImageDescriptor;
import org.dcm4che3.img.stream.ImageDescriptor;
import org.dcm4che3.img.util.DicomUtils;
import org.dcm4che3.media.DicomDirReader;
import org.dcm4che3.media.DicomDirWriter;
import org.dcm4che3.media.RecordFactory;
import org.dcm4che3.media.RecordType;
import org.dcm4che3.util.UIDUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.Thumbnail;
import org.weasis.core.api.util.NetworkFileSystems;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.core.util.FileUtil;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.codec.utils.DicomMediaUtils;
import org.weasis.dicom.codec.utils.PatientComparator;
import org.weasis.dicom.codec.utils.SeriesInstanceList;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.wado.DownloadPriority;
import org.weasis.dicom.explorer.wado.LoadSeries;
import org.weasis.dicom.mf.SopInstance;
import org.weasis.dicom.mf.WadoParameters;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.op.ImageIOHandler;

public class DicomDirLoader {
  private static final Logger LOGGER = LoggerFactory.getLogger(DicomDirLoader.class);

  public static final RecordFactory RecordFactory = new RecordFactory();

  private final DicomModel dicomModel;
  private final ArrayList<LoadSeries> seriesList;
  private final WadoParameters wadoParameters;
  private final boolean writeInCache;
  private final File dcmDirFile;
  private final DicomDirFileResolver resolver;
  private BooleanSupplier cancelled = () -> false;

  public DicomDirLoader(File dcmDirFile, DataExplorerModel explorerModel, boolean writeInCache) {
    if (dcmDirFile == null || !dcmDirFile.canRead() || !(explorerModel instanceof DicomModel)) {
      throw new IllegalArgumentException("invalid parameters");
    }
    this.dicomModel = (DicomModel) explorerModel;
    this.writeInCache = writeInCache;
    this.dcmDirFile = dcmDirFile;
    this.resolver = new DicomDirFileResolver(dcmDirFile.toPath());
    wadoParameters = new WadoParameters("", true);
    seriesList = new ArrayList<>();
  }

  /**
   * Reads the directory records and adds what they list to the model.
   *
   * @param cancelled asked between two series; the ones already read are returned
   */
  public List<LoadSeries> readDicomDir(BooleanSupplier cancelled) {
    this.cancelled = cancelled;
    Attributes dcmPatient;
    MediaSeriesGroup patient = null;

    Path stagedCopy = stageDicomDir();
    try (DicomDirReader reader =
        new DicomDirReader(stagedCopy == null ? dcmDirFile : stagedCopy.toFile())) {
      dcmPatient = findFirstRootDirectoryRecordInUse(reader);

      while (dcmPatient != null && !cancelled.getAsBoolean()) {
        if (RecordType.PATIENT.name().equals(dcmPatient.getString(Tag.DirectoryRecordType))) {
          patient = parsePatient(dcmPatient, reader);
        }
        dcmPatient = findNextSiblingRecord(dcmPatient, reader);
      }
    } catch (IOException e) {
      LOGGER.error("Cannot read DICOMDIR !", e);
    } finally {
      FileUtil.delete(stagedCopy);
    }

    if (patient != null) {
      // In case of the patient already exists, select it
      final MediaSeriesGroup uniquePatient = patient;
      GuiExecutor.execute(
          () -> {
            List<ViewerPlugin<?>> viewerPlugins = GuiUtils.getUICore().getViewerPlugins();
            synchronized (viewerPlugins) {
              for (final ViewerPlugin p : viewerPlugins) {
                if (uniquePatient.equals(p.getGroupID())) {
                  p.setSelectedAndGetFocus();
                  break;
                }
              }
            }
          });
    }
    for (LoadSeries loadSeries : seriesList) {
      if (!DicomModel.isHiddenModality(loadSeries.getDicomSeries())) {
        loadSeries.startDownloadImageReference(wadoParameters);
      }
    }
    return seriesList;
  }

  private MediaSeriesGroup parsePatient(Attributes dcmPatient, DicomDirReader reader) {
    MediaSeriesGroup patient = null;
    try {
      PatientComparator patientComparator = new PatientComparator(dcmPatient);
      String patientPseudoUID = patientComparator.buildPatientPseudoUID();

      patient = dicomModel.getHierarchyNode(MediaSeriesGroupNode.rootNode, patientPseudoUID);
      if (patient == null) {
        patient =
            new MediaSeriesGroupNode(
                TagD.getUID(Level.PATIENT), patientPseudoUID, DicomModel.patient.tagView());
        DicomMediaUtils.writeMetaData(patient, dcmPatient);
        dicomModel.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
      }
      parseStudy(patient, dcmPatient, reader);
      removeWhenEmpty(MediaSeriesGroupNode.rootNode, patient);
    } catch (Exception e) {
      LOGGER.error("Cannot read DICOMDIR !", e);
    }
    return patient;
  }

  /** A patient or a study whose files are all missing has nothing to show. */
  private void removeWhenEmpty(MediaSeriesGroup parent, MediaSeriesGroup node) {
    if (dicomModel.getChildren(node).isEmpty()) {
      dicomModel.removeHierarchyNode(parent, node);
    }
  }

  private void parseStudy(MediaSeriesGroup patient, Attributes dcmPatient, DicomDirReader reader) {
    Attributes dcmStudy = findFirstChildRecord(dcmPatient, reader);
    while (dcmStudy != null && !cancelled.getAsBoolean()) {
      if (RecordType.STUDY.name().equals(dcmStudy.getString(Tag.DirectoryRecordType))) {
        String studyUID = (String) TagD.getUID(Level.STUDY).getValue(dcmStudy);
        MediaSeriesGroup study = dicomModel.getHierarchyNode(patient, studyUID);
        if (study == null) {
          study =
              new MediaSeriesGroupNode(
                  TagD.getUID(Level.STUDY), studyUID, DicomModel.study.tagView());
          DicomMediaUtils.writeMetaData(study, dcmStudy);
          dicomModel.addHierarchyNode(patient, study);
        }
        parseSeries(patient, study, dcmStudy, reader);
        removeWhenEmpty(patient, study);
      }
      dcmStudy = findNextSiblingRecord(dcmStudy, reader);
    }
  }

  private void parseSeries(
      MediaSeriesGroup patient,
      MediaSeriesGroup study,
      Attributes dcmStudy,
      DicomDirReader reader) {
    Attributes series = findFirstChildRecord(dcmStudy, reader);
    while (series != null && !cancelled.getAsBoolean()) {
      if (RecordType.SERIES.name().equals(series.getString(Tag.DirectoryRecordType))) {
        String seriesUID = series.getString(Tag.SeriesInstanceUID, TagW.NO_VALUE);
        DicomSeries dicomSeries = (DicomSeries) dicomModel.getHierarchyNode(study, seriesUID);
        boolean added = dicomSeries == null;
        if (added) {
          dicomSeries = new DicomSeries(seriesUID);
          dicomSeries.setTag(TagW.ExplorerModel, dicomModel);
          dicomSeries.setTag(TagW.WadoParameters, wadoParameters);
          DicomMediaUtils.writeMetaData(dicomSeries, series);
          dicomModel.addHierarchyNode(study, dicomSeries);
        } else {
          WadoParameters wado = (WadoParameters) dicomSeries.getTagValue(TagW.WadoParameters);
          if (wado == null) {
            // Should never happen
            dicomSeries.setTag(TagW.WadoParameters, wadoParameters);
          }
        }

        SeriesInstanceList seriesInstanceList =
            Optional.ofNullable(
                    (SeriesInstanceList) dicomSeries.getTagValue(TagW.WadoInstanceReferenceList))
                .orElseGet(SeriesInstanceList::new);
        dicomSeries.setTag(TagW.WadoInstanceReferenceList, seriesInstanceList);

        // Icon Image Sequence (0088,0200).This Icon Image is representative of the Series. It may
        // or may not
        // correspond to one of the images of the Series.
        Attributes iconInstance = series.getNestedDataset(Tag.IconImageSequence);

        Attributes instance = findFirstChildRecord(series, reader);
        while (instance != null) {
          // Try to read all the file types of the Series.

          String sopInstanceUID = instance.getString(Tag.ReferencedSOPInstanceUIDInFile);
          if (sopInstanceUID != null) {
            Integer frame =
                DicomUtils.getIntegerFromDicomElement(instance, Tag.InstanceNumber, null);
            SopInstance sop = seriesInstanceList.getSopInstance(sopInstanceUID, frame);
            if (sop == null) {
              Path file = resolver.resolve(instance.getStrings(Tag.ReferencedFileID)).orElse(null);
              if (file != null) {
                sop = new SopInstance(sopInstanceUID, frame);
                sop.setDirectDownloadFile(file.toUri().toString());
                seriesInstanceList.addSopInstance(sop);
                if (iconInstance == null) {
                  // Icon Image Sequence (0088,0200). This Icon Image is representative of the
                  // Image. Only a single Item is permitted in this Sequence.
                  iconInstance = instance.getNestedDataset(Tag.IconImageSequence);
                }
              }
            }
          }
          instance = findNextSiblingRecord(instance, reader);
        }

        if (!seriesInstanceList.isEmpty()) {
          dicomSeries.setTag(
              TagW.DirectDownloadThumbnail,
              readDicomDirIcon(iconInstance, reader.getTransferSyntaxUID()));
          dicomSeries.setTag(TagW.ReadFromDicomdir, true);
          final LoadSeries loadSeries = new LoadSeries(dicomSeries, dicomModel, 1, writeInCache);
          loadSeries.setPriority(new DownloadPriority(patient, study, dicomSeries, false));
          seriesList.add(loadSeries);
        } else if (added) {
          // None of its files exists
          dicomModel.removeHierarchyNode(study, dicomSeries);
        }
      }
      series = findNextSiblingRecord(series, reader);
    }
  }

  /**
   * Reads DICOMDIR icon. Only monochrome and palette color images shall be used. Samples per Pixel
   * (0028,0002) shall have a Value of 1, Photometric Interpretation (0028,0004) shall have a Value
   * of either MONOCHROME 1, MONOCHROME 2 or PALETTE COLOR, Planar Configuration (0028,0006) shall
   * not be present.
   *
   * @see <a
   *     href="http://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_F.7.html">F.7
   *     Icon Image Key Definition</a>
   * @param iconInstance Attributes
   * @param transferSyntaxUID the transfer syntax of the DICOMDIR file
   * @return the thumbnail path
   */
  private String readDicomDirIcon(Attributes iconInstance, String transferSyntaxUID) {
    if (iconInstance != null) {
      DicomImageReader reader = new DicomImageReader(Transcoder.dicomImageReaderSpi);
      try {
        VR.Holder holder = new VR.Holder();
        Object pixelData = iconInstance.getValue(Tag.PixelData, holder);
        if (pixelData != null) {
          ImageDescriptor imdDesc = new ImageDescriptor(iconInstance);
          File thumbnailPath =
              File.createTempFile(
                  "thumb_", ".jpg", Thumbnail.THUMBNAIL_CACHE_DIR.toFile()); // NON-NLS

          BytesWithImageDescriptor bytesWithImageDescriptor =
              new BytesWithImageDescriptor() {
                @Override
                public ByteBuffer getBytes(int frame) throws IOException {
                  return switch (pixelData) {
                    case byte[] data -> ByteBuffer.wrap(data);
                    case BulkData bulkData ->
                        ByteBuffer.wrap(bulkData.toBytes(holder.vr, isBigEndian()));
                    case Fragments fragments ->
                        ByteBuffer.wrap(fragments.toBytes(holder.vr, isBigEndian()));
                    default -> null;
                  };
                }

                @Override
                public String getTransferSyntax() {
                  return transferSyntaxUID;
                }

                @Override
                public boolean isBigEndian() {
                  if (pixelData instanceof BulkData bulkData) {
                    return bulkData.bigEndian();
                  } else if (pixelData instanceof Fragments fragments) {
                    return fragments.bigEndian();
                  }
                  return false;
                }

                @Override
                public VR getPixelDataVR() {
                  return holder.vr;
                }

                @Override
                public ImageDescriptor getImageDescriptor() {
                  return imdDesc;
                }
              };
          reader.setInput(bytesWithImageDescriptor);
          ImageDescriptor desc = reader.getImageDescriptor();
          PlanarImage img = reader.getPlanarImage(0, null);
          if (img.width() != desc.getColumns() || img.height() != desc.getRows()) {
            LOGGER.error(
                "The native image size ({}x{}) does not match with the DICOM attributes({}x{})",
                img.width(),
                img.height(),
                desc.getColumns(),
                desc.getRows());
          }
          if (ImageIOHandler.writeImage(img.toMat(), thumbnailPath.toPath())) {
            return thumbnailPath.getPath();
          }
        }
      } catch (Exception e) {
        LOGGER.error("Cannot read Icon in DICOMDIR!", e);
      } finally {
        reader.dispose();
      }
    }
    return null;
  }

  private Attributes findFirstChildRecord(Attributes dcmObject, DicomDirReader reader) {
    try {
      return reader.findLowerDirectoryRecordInUse(dcmObject, true);
    } catch (IOException e) {
      LOGGER.error("Cannot read first DICOMDIR entry!", e);
    }
    return null;
  }

  private Attributes findNextSiblingRecord(Attributes dcmObject, DicomDirReader reader) {
    try {
      return reader.findNextDirectoryRecordInUse(dcmObject, true);
    } catch (IOException e) {
      LOGGER.error("Cannot read next DICOMDIR entry!", e);
    }
    return null;
  }

  private Attributes findFirstRootDirectoryRecordInUse(DicomDirReader reader) {
    try {
      return reader.findFirstRootDirectoryRecordInUse(true);
    } catch (IOException e) {
      LOGGER.error("Cannot find Patient in DICOMDIR !", e);
    }
    return null;
  }

  /**
   * dcm4che reads DICOMDIR records with unbuffered random access: on a network share or optical
   * media the file is first copied locally in one bulk transfer.
   *
   * @return the local copy to delete afterwards, or null when the DICOMDIR is read in place
   */
  private Path stageDicomDir() {
    Path source = dcmDirFile.toPath();
    if (!NetworkFileSystems.isSlowRandomAccess(source)) {
      return null;
    }
    Path copy = null;
    try {
      copy = Files.createTempFile(AppProperties.FILE_CACHE_DIR, "dicomdir_", ".tmp"); // NON-NLS
      Files.copy(source, copy, StandardCopyOption.REPLACE_EXISTING);
      return copy;
    } catch (IOException e) {
      LOGGER.warn("Cannot copy {} locally, reading it in place", source, e);
      FileUtil.delete(copy);
      return null;
    }
  }

  public static DicomDirWriter open(File file) throws IOException {
    if (file.createNewFile()) {
      DicomDirWriter.createEmptyDirectory(file, UIDUtils.createUID(), null, null, null);
    }
    return DicomDirWriter.open(file);
  }
}
