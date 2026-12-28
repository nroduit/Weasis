/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.pref.node;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.explorer.ExplorerSettings;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.Type;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.UsageType;

/**
 * The nodes that store objects, DICOM (C-STORE) and DICOMweb (STOW-RS), and the settings that name
 * one of them as a destination.
 */
public final class StorageNodes {

  private static final Logger LOGGER = LoggerFactory.getLogger(StorageNodes.class);

  /** The node that receives the annotations exported from the File menu. */
  public static final String ANNOTATIONS_NODE = "weasis.export.annotations.node"; // NON-NLS

  private StorageNodes() {}

  /** The storage nodes the user sees, the DICOM ones first. */
  public static List<AbstractDicomNode> list() {
    List<AbstractDicomNode> nodes = new ArrayList<>();
    nodes.addAll(AbstractDicomNode.loadDicomNodes(Type.DICOM, UsageType.STORAGE));
    nodes.addAll(AbstractDicomNode.loadDicomNodes(Type.WEB, UsageType.STORAGE));
    return nodes;
  }

  /** A storage node by its id, then its description, then its AE title. */
  public static Optional<AbstractDicomNode> find(String key) {
    return find(list(), key);
  }

  /**
   * The node of that list named by the key: its id, then its description, then, for a DICOM node,
   * its AE title.
   */
  public static <T extends AbstractDicomNode> Optional<T> find(List<T> nodes, String key) {
    if (!StringUtil.hasText(key)) {
      return Optional.empty();
    }
    String wanted = key.trim();
    return nodes.stream()
        .filter(n -> wanted.equals(n.getId()))
        .findFirst()
        .or(
            () ->
                nodes.stream().filter(n -> wanted.equalsIgnoreCase(n.getDescription())).findFirst())
        .or(
            () ->
                nodes.stream()
                    .filter(
                        n ->
                            n instanceof DefaultDicomNode d
                                && wanted.equalsIgnoreCase(d.getAeTitle()))
                    .findFirst());
  }

  /** The node of {@link ExplorerSettings#SEND_DEFAULT_NODE}, the default destination of a send. */
  public static Optional<AbstractDicomNode> defaultNode() {
    return named(
        ExplorerSettings.SEND_DEFAULT_NODE.key(), Settings.get(ExplorerSettings.SEND_DEFAULT_NODE));
  }

  /**
   * The storage node a setting names, empty when the setting is empty or names no storage node the
   * user sees; the second case is logged with the setting and its value.
   */
  public static Optional<AbstractDicomNode> configured(String setting) {
    return named(setting, GuiUtils.getUICore().getSystemPreferences().getProperty(setting));
  }

  private static Optional<AbstractDicomNode> named(String setting, String key) {
    if (!StringUtil.hasText(key)) {
      return Optional.empty();
    }
    Optional<AbstractDicomNode> node = find(key);
    if (node.isEmpty()) {
      LOGGER.warn("{}={} names no storage node of the DICOM nodes", setting, key);
    }
    return node;
  }
}
