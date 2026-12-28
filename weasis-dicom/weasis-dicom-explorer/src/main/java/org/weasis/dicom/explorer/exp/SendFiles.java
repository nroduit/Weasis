/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.TagReadable;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.dicom.codec.DicomElement;
import org.weasis.dicom.codec.DicomElement.DicomExportParameters;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.exp.CheckTreeModel.GraphicsNode;

/**
 * The files of a send: what the checked nodes of an export tree give, written as they are, with one
 * presentation state for the checked images with graphics of a series. It remembers which new
 * objects are among them, to tell {@link NewObjects} once an archive has stored the files.
 */
public final class SendFiles {
  private static final Logger LOGGER = LoggerFactory.getLogger(SendFiles.class);

  // every object written, by SOP Instance UID: a node answers with them
  private final Set<String> written = new LinkedHashSet<>();
  private final Map<MediaSeries<?>, Set<String>> newSeries = new LinkedHashMap<>();
  private final List<WrittenState> graphics = new ArrayList<>();

  // A presentation state written for images of a series, with their graphics as they were then
  private record WrittenState(
      String uid, MediaSeries<?> series, Map<MediaElement, Long> images, File copy) {}

  private SendFiles() {}

  /**
   * Writes the checked objects of the tree.
   *
   * @param writeDir the folder to send
   * @param prDir receives a copy of the presentation states written, null to keep none
   * @param cancelled stops the writing when it answers true
   */
  public static SendFiles write(
      CheckTreeModel model, File writeDir, File prDir, BooleanSupplier cancelled) {
    SendFiles files = new SendFiles();
    Set<String> uids = new HashSet<>();
    for (TreePath treePath : model.getCheckingPaths()) {
      if (cancelled.getAsBoolean()) {
        break;
      }
      DefaultMutableTreeNode node = (DefaultMutableTreeNode) treePath.getLastPathComponent();
      if (node.getUserObject() instanceof DicomElement dcm && dcm instanceof MediaElement media) {
        String iuid = TagD.getTagValue((TagReadable) dcm, Tag.SOPInstanceUID, String.class);
        // the file of a multi-frame image is written once
        if (uids.add(iuid)) {
          files.writeObject(node, dcm, media, iuid, writeDir);
        }
      }
    }
    for (var entry : LocalExport.checkedGraphics(model.getCheckingPaths()).entrySet()) {
      if (cancelled.getAsBoolean()) {
        break;
      }
      files.writeGraphics(entry.getKey(), entry.getValue(), writeDir, prDir);
    }
    return files;
  }

  private void writeObject(
      DefaultMutableTreeNode node, DicomElement dcm, MediaElement media, String iuid, File dir) {
    File destinationDir = new File(dir, LocalExport.buildPath(media, false, false, node, null));
    destinationDir.mkdirs();
    File file = new File(destinationDir, iuid);
    dcm.saveToFile(file, new DicomExportParameters(null, true, null, 0, 0));
    if (file.isFile()) {
      written.add(iuid);
      if (seriesOf(node) instanceof MediaSeries<?> series && NewObjects.isNew(series)) {
        newSeries.computeIfAbsent(series, _ -> new LinkedHashSet<>()).add(iuid);
      }
    }
  }

  private void writeGraphics(
      DefaultMutableTreeNode seriesNode, List<GraphicsNode> nodes, File dir, File prDir) {
    // read before the writing: what is stored is the graphics as they are now
    Map<MediaElement, Long> signatures = new LinkedHashMap<>();
    for (GraphicsNode node : nodes) {
      signatures.put(node.getImage(), NewObjects.signature((GraphicModel) node.getUserObject()));
    }
    GraphicsNode first = nodes.getFirst();
    String path = LocalExport.buildPath(first.getImage(), false, false, first, null);
    List<LocalExport.WrittenPr> states =
        LocalExport.buildAndWritePR(
            List.copyOf(signatures.keySet()),
            false,
            new File(dir, path),
            null,
            first,
            LocalExport.seriesUidOf(seriesNode));
    MediaSeries<?> source =
        seriesNode.getUserObject() instanceof MediaSeries<?> prSeries
                && prSeries.getTagValue(CheckTreeModel.SourceSeriesForPR)
                    instanceof MediaSeries<?> s
            ? s
            : null;
    for (LocalExport.WrittenPr state : states) {
      written.add(state.sopInstanceUid());
      File copy = null;
      if (prDir != null) {
        copy = new File(prDir, state.file().getName());
        try {
          Files.copy(state.file().toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
          LOGGER.error("Cannot keep a copy of the presentation state", e);
          copy = null;
        }
      }
      Map<MediaElement, Long> images = new LinkedHashMap<>();
      state.images().forEach(image -> images.put(image, signatures.get(image)));
      graphics.add(new WrittenState(state.sopInstanceUid(), source, images, copy));
    }
  }

  private static Object seriesOf(DefaultMutableTreeNode node) {
    return node.getParent() instanceof DefaultMutableTreeNode parent
        ? parent.getUserObject()
        : null;
  }

  /** The number of objects written. */
  public int count() {
    return written.size();
  }

  /** How many of them the node keeps. */
  public int stored(StoreResult result) {
    return (int) written.stream().filter(result::isStored).count();
  }

  /**
   * The copies of the presentation states the node keeps, to load them as the objects they now are.
   */
  public File[] presentationStates(StoreResult result) {
    return graphics.stream()
        .filter(state -> state.copy() != null && result.isStored(state.uid()))
        .map(WrittenState::copy)
        .toArray(File[]::new);
  }

  /**
   * Tells what a node answered: the new objects it keeps are not new anymore, the ones it refused
   * stay new. A series built in memory is stored once the node keeps all its objects.
   */
  public void markStored(StoreResult result) {
    newSeries.forEach(
        (series, uids) -> {
          if (uids.stream().allMatch(result::isStored)) {
            NewObjects.markStored(series);
          }
        });
    for (WrittenState state : graphics) {
      if (result.isStored(state.uid())) {
        state.images().forEach(NewObjects::markGraphicsStored);
        NewObjects.forgetRemovedGraphics(state.series());
      }
    }
    NewObjects.fireChanged();
  }
}
