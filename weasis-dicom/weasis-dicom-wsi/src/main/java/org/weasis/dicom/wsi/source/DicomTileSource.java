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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.dcm4che3.img.DicomImageReader;
import org.dcm4che3.img.Transcoder;
import org.dcm4che3.img.stream.BytesWithImageDescriptor;
import org.weasis.dicom.wsi.model.FrameRef;
import org.weasis.dicom.wsi.model.PyramidLevel;
import org.weasis.dicom.wsi.model.Slide;
import org.weasis.dicom.wsi.model.TileId;
import org.weasis.dicom.wsi.model.WsiImageType;
import org.weasis.opencv.data.PlanarImage;

/**
 * Tiles of a DICOM slide: each tile is one frame, decoded from its encoded bytes by the DICOM
 * reader, so every transfer syntax and colour model Weasis reads is handled the same way.
 */
public final class DicomTileSource implements TileSource {

  private final Slide slide;
  private final FrameStore store;

  /**
   * @param store the frames of the slide instances, owned by the caller
   */
  public DicomTileSource(Slide slide, FrameStore store) {
    this.slide = Objects.requireNonNull(slide);
    this.store = Objects.requireNonNull(store);
  }

  @Override
  public Slide slide() {
    return slide;
  }

  @Override
  public Optional<PlanarImage> readTile(TileId tile) throws IOException {
    Optional<FrameRef> frame = frameOf(tile);
    return frame.isEmpty() ? Optional.empty() : Optional.of(decode(frame.get()));
  }

  @Override
  public boolean isRemote() {
    return store.isRemote();
  }

  /** Whether the server gave lossy renderings of the tiles, not what it stores. */
  public boolean isRendered() {
    return store.isRendered();
  }

  // The tiles of a level are frames of one instance, or of a few when it is a concatenation
  @Override
  public void readTiles(List<TileId> tiles, TileReceiver receiver, ReadTicket ticket) {
    if (!store.isRemote()) {
      TileSource.super.readTiles(tiles, receiver, ticket);
      return;
    }
    Map<String, Map<Integer, TileId>> byInstance = new LinkedHashMap<>();
    for (TileId tile : tiles) {
      Optional<FrameRef> frame = frameOf(tile);
      if (frame.isPresent()) {
        byInstance
            .computeIfAbsent(frame.get().sopInstanceUID(), _ -> new LinkedHashMap<>())
            .put(frame.get().frameNumber(), tile);
      } else {
        receiver.tileFailed(tile, new IOException("No frame for the tile"));
      }
    }
    byInstance.forEach((uid, wanted) -> readFrames(uid, wanted, receiver, ticket));
  }

  private void readFrames(
      String uid, Map<Integer, TileId> wanted, TileReceiver receiver, ReadTicket ticket) {
    Exception cause;
    try {
      store.frames(
          uid,
          List.copyOf(wanted.keySet()),
          (number, bytes) -> {
            TileId tile = wanted.remove(number);
            try {
              receiver.tileRead(tile, decode(bytes, number));
            } catch (Exception e) {
              receiver.tileFailed(tile, e);
            }
          },
          ticket);
      cause = new IOException("Frame not received");
    } catch (Exception e) {
      cause = e;
    }
    if (!ticket.isCancelled()) {
      for (TileId tile : wanted.values()) {
        receiver.tileFailed(tile, cause);
      }
    }
  }

  private Optional<FrameRef> frameOf(TileId tile) {
    PyramidLevel level = slide.levels().get(tile.level());
    return level.frame(tile.column(), tile.row(), tile.focalPlane(), tile.opticalPath());
  }

  @Override
  public Optional<PlanarImage> readAssociatedImage(WsiImageType type) throws IOException {
    var image = slide.associatedImage(type);
    if (image.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(decode(new FrameRef(image.get().sopInstanceUID(), 1)));
  }

  // A reader per frame: DicomImageReader keeps per-input state and is not thread-safe, and building
  // one costs nothing next to the decoding
  private PlanarImage decode(FrameRef frame) throws IOException {
    int number = frame.frameNumber();
    return decode(store.frame(frame.sopInstanceUID(), number), number);
  }

  private static PlanarImage decode(BytesWithImageDescriptor bytes, int frameNumber)
      throws IOException {
    DicomImageReader reader = new DicomImageReader(Transcoder.dicomImageReaderSpi);
    try {
      reader.setInput(bytes);
      PlanarImage image = reader.getPlanarImage(frameNumber - 1, null);
      if (image == null) {
        throw new IOException("No image decoded for the frame " + frameNumber);
      }
      return image;
    } finally {
      reader.dispose();
    }
  }
}
