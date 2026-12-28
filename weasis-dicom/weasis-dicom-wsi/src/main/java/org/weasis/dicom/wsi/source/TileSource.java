/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wsi.source;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.weasis.dicom.wsi.model.Slide;
import org.weasis.dicom.wsi.model.TileId;
import org.weasis.dicom.wsi.model.WsiImageType;
import org.weasis.opencv.data.PlanarImage;

/**
 * Decoded tiles of one slide, whatever the backend. Reads block and are called from worker threads,
 * concurrently.
 */
public interface TileSource {

  Slide slide();

  /**
   * The tile at full tile size (see {@link org.weasis.dicom.wsi.model.PyramidLevel#tileBounds}),
   * empty for a background tile of a sparse level. The caller releases the image.
   */
  Optional<PlanarImage> readTile(TileId tile) throws IOException;

  /** Receives the tiles of {@link #readTiles}, on the thread of the read. */
  interface TileReceiver {
    /** The tile was read; the receiver releases the image. */
    void tileRead(TileId tile, PlanarImage image);

    /** The tile could not be read, or no image was decoded. */
    void tileFailed(TileId tile, Exception cause);
  }

  /**
   * Reads several tiles of one level and tells the receiver about each of them, except the ones
   * left when the ticket is cancelled.
   */
  default void readTiles(List<TileId> tiles, TileReceiver receiver, ReadTicket ticket) {
    for (TileId tile : tiles) {
      if (ticket.isCancelled()) {
        return;
      }
      try {
        PlanarImage image = readTile(tile).orElseThrow(() -> new IOException("No image decoded"));
        receiver.tileRead(tile, image);
      } catch (Exception e) {
        receiver.tileFailed(tile, e);
      }
    }
  }

  /**
   * Whether the tiles come from a server: they are asked for by several, given up when they leave
   * the view, and a failure may be over a moment later.
   */
  default boolean isRemote() {
    return false;
  }

  /** The thumbnail, overview or label image, empty when the slide has none. */
  Optional<PlanarImage> readAssociatedImage(WsiImageType type) throws IOException;
}
