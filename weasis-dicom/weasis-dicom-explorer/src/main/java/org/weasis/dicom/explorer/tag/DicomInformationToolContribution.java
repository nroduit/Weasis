/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.tag;

import org.pf4j.Extension;
import org.weasis.core.ui.docking.DockableTool;
import org.weasis.core.ui.docking.ToolContribution;
import org.weasis.core.ui.docking.ToolVisibility;
import org.weasis.core.ui.editor.ViewContext;
import org.weasis.plugin.SingletonExtension;

/** Offers the {@link DicomInformationTool} to every DICOM viewer. */
@Extension
@SingletonExtension
public class DicomInformationToolContribution implements ToolContribution {

  @Override
  public String toolId() {
    return DicomInformationTool.ID;
  }

  @Override
  public boolean appliesTo(ViewContext context) {
    return DicomInformationTool.isOffered(context);
  }

  @Override
  public boolean isRelevant(ViewContext context) {
    return ToolVisibility.isVisible(DicomInformationTool.getInstance());
  }

  @Override
  public DockableTool tool(ViewContext context) {
    return DicomInformationTool.getInstance();
  }
}
