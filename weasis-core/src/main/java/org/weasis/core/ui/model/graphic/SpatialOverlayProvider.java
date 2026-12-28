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
import org.pf4j.ExtensionPoint;
import org.weasis.core.api.image.measure.PlaneGeometry;
import org.weasis.core.ui.editor.image.ViewCanvas;

/**
 * Shows what a plugin knows in patient space on every plane that displays it: an acquired slice of
 * any series, or a reformatted plane. The host asks each provider for its graphics whenever a view
 * shows another image, and after {@link SpatialOverlays#refresh()}; it keeps them in a layer of
 * their own that is never written with the image.
 */
public interface SpatialOverlayProvider extends ExtensionPoint {

  /** Name of the layer that holds the graphics, shown to the user; also its identity. */
  String layerName();

  /**
   * The graphics of the plane, as new instances already placed in image pixels. Called on the event
   * dispatch thread at every image change: answer an empty list at once when there is nothing.
   *
   * @param view the view that shows the image
   * @param plane the position of the image in the patient
   */
  List<Graphic> graphicsOn(ViewCanvas<?> view, PlaneGeometry plane);

  /** Whether the user may select, move and delete the graphics; the provider follows the edits. */
  default boolean isEditable() {
    return false;
  }
}
