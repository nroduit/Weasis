/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.send;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.pf4j.Extension;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.TransferKind;
import org.weasis.dicom.explorer.exp.CheckTreeModel;
import org.weasis.dicom.explorer.exp.DicomExportFactory;
import org.weasis.dicom.explorer.exp.ExportDicom;
import org.weasis.dicom.explorer.exp.StoreResult;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.DicomEcho;
import org.weasis.dicom.explorer.pref.node.StorageNodes;
import org.weasis.dicom.param.DicomProgress;
import org.weasis.plugin.SingletonExtension;

@Extension
@SingletonExtension
public class SendDicomFactory implements DicomExportFactory {

  private static final String FEATURE = "weasis.export.dicom.send"; // NON-NLS

  @Override
  public boolean isAvailable() {
    return GuiUtils.getUICore().getSystemPreferences().getBooleanProperty(FEATURE, true);
  }

  @Override
  public TransferKind getKind() {
    return TransferKind.NETWORK;
  }

  @Override
  public ExportDicom createDicomExportPage(Map<String, Object> properties) {
    if (properties == null) {
      return null;
    }
    boolean annotations = Boolean.TRUE.equals(properties.get(ANNOTATIONS_EXPORT));
    boolean annotationsOn =
        GuiUtils.getUICore().getSystemPreferences().getBooleanProperty(ANNOTATIONS_FEATURE, false);
    if (!isPageWanted(isAvailable(), annotationsOn, annotations)) {
      return null;
    }
    DicomModel dicomModel = (DicomModel) properties.get(DicomModel.class.getName());
    CheckTreeModel treeModel = (CheckTreeModel) properties.get(CheckTreeModel.class.getName());
    if (dicomModel == null || treeModel == null) {
      return null;
    }
    // the site can name the node that receives the annotations: the user has nothing to choose
    AbstractDicomNode fixedNode =
        annotations ? StorageNodes.configured(StorageNodes.ANNOTATIONS_NODE).orElse(null) : null;
    return new SendDicomView(dicomModel, treeModel, fixedNode).initGUI();
  }

  @Override
  public Optional<StoreResult> store(
      AbstractDicomNode node, List<String> files, DicomProgress progress) {
    return Optional.of(DicomSender.send(node, DicomEcho.defaultCallingAet(), files, progress));
  }

  /**
   * Whether the send page is created: for the send tool when the site keeps it, and for the export
   * of the annotations when the site enables that one, with or without the send tool.
   */
  static boolean isPageWanted(boolean sendOn, boolean annotationsOn, boolean forAnnotations) {
    return forAnnotations ? sendOn || annotationsOn : sendOn;
  }
}
