/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.fhir;

import java.util.List;
import java.util.Optional;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.CommandManager;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.CommandPolicy;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomWebOrigin;
import org.weasis.dicom.explorer.hp.HpStudies;
import org.weasis.dicom.fhir.FhirNodes.Node;

/**
 * The two things an event of a FHIRcast hub starts in the viewer. Both run as a {@code weasis://}
 * link would ({@link CommandOrigin#URI}): the policy of the instance applies, and the archive is
 * the one of the configuration.
 */
final class ViewerActions implements FhirCast.Actions {

  private static final Logger LOGGER = LoggerFactory.getLogger(ViewerActions.class);

  private final Node node;
  private final Archives archives;

  ViewerActions(Node node, Archives archives) {
    this.node = node;
    this.archives = archives;
  }

  @Override
  public boolean open(String studyUid) {
    DicomModel model = HpStudies.model().orElse(null);
    if (model == null) {
      return false;
    }
    MediaSeriesGroup study = model.getStudyNode(studyUid);
    if (study != null) {
      return show(model, study);
    }
    Optional<DicomWebOrigin> origin = archives.ofNode(node.archive());
    if (origin.isEmpty()) {
      LOGGER.warn("FHIRcast: the entry {} names no DICOMweb archive to load from", node.id());
      return false;
    }
    CommandManager manager = CommandManager.current();
    CommandPolicy policy = manager == null ? CommandPolicy.defaults() : manager.policy();
    var refusal = policy.checkLocation(CommandOrigin.URI, origin.get().baseUrl(), false);
    if (refusal.isPresent()) {
      LOGGER.warn("FHIRcast: loading from the archive of {} is refused by the policy", node.id());
      return false;
    }
    FhirOpen.loader(model).load(origin.get(), studyUid);
    return true;
  }

  /** Opens the first series of a loaded study, with the handles of the model only. */
  private static boolean show(DicomModel model, MediaSeriesGroup study) {
    for (MediaSeriesGroup series : model.getChildren(study)) {
      String uid = TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
      if (ImagingStudies.isUid(uid)) {
        return run(List.of("dicom:open", "--series", uid)); // NON-NLS
      }
    }
    return false;
  }

  @Override
  public void close(String studyUid) {
    run(List.of("dicom:unload", "--study", studyUid)); // NON-NLS
  }

  private static boolean run(List<String> argv) {
    CommandManager manager = CommandManager.current();
    if (manager == null) {
      return false;
    }
    CommandResult result = manager.run(argv, CommandOrigin.URI);
    if (result.status() != CommandResult.OK) {
      LOGGER.warn("FHIRcast: {} ended with status {}", argv.getFirst(), result.status());
      return false;
    }
    return true;
  }
}
