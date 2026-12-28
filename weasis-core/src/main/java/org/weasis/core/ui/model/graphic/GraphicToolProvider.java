/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.graphic;

import java.util.List;
import java.util.Set;
import org.pf4j.ExtensionPoint;

/**
 * Contributes graphic tools to the {@link GraphicRegistry}. The core registers its own tools this
 * way; a plugin publishes an implementation as a pf4j extension to add its tools.
 */
public interface GraphicToolProvider extends ExtensionPoint {

  List<GraphicToolDescriptor> getTools();

  /**
   * The DICOM modalities the tools are for: the bundled measurement profiles of these modalities,
   * whose tools are a fixed list, show them after their own. A profile of a site or of the user
   * lists the tool keys it wants. Empty by default: the tools are then only in the profiles that
   * show every tool or name them.
   */
  default Set<String> getModalities() {
    return Set.of();
  }
}
