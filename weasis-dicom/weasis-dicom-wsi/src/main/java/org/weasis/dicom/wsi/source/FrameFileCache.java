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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.util.FileUtil;

/**
 * The frames received from a server, kept as files while the slide is open, so that going back to a
 * place whose tiles left the memory asks nothing of the server. They lie in the temporary folder of
 * this instance, as the downloaded images do, and are deleted with the store. Once full it takes no
 * more frames.
 */
final class FrameFileCache implements AutoCloseable {
  private static final Logger LOGGER = LoggerFactory.getLogger(FrameFileCache.class);

  /**
   * @param frameNumber from 1
   */
  record Key(String sopInstanceUID, int frameNumber) {}

  /** What is kept of a frame besides its bytes. */
  record Entry(Path file, String transferSyntax, DicomWebFrameStore.Kind kind) {}

  private final Map<Key, Entry> entries = new ConcurrentHashMap<>();
  private final Path directory;
  private final long capacity;

  // Guarded by this
  private long size;
  private long next;
  private boolean closed;

  /**
   * @param parent the folder this cache creates its own folder in
   * @param capacity the most bytes kept
   */
  FrameFileCache(Path parent, long capacity) throws IOException {
    this.directory = Files.createTempDirectory(parent, "slide-"); // NON-NLS
    this.capacity = capacity;
  }

  Path directory() {
    return directory;
  }

  Entry entry(String sopInstanceUID, int frameNumber) {
    return entries.get(new Key(sopInstanceUID, frameNumber));
  }

  void put(
      String sopInstanceUID,
      int frameNumber,
      byte[] bytes,
      String transferSyntax,
      DicomWebFrameStore.Kind kind) {
    Path file;
    synchronized (this) {
      if (closed || size + bytes.length > capacity) {
        return;
      }
      size += bytes.length;
      file = directory.resolve(Long.toString(next++));
    }
    try {
      Files.write(file, bytes);
      entries.put(new Key(sopInstanceUID, frameNumber), new Entry(file, transferSyntax, kind));
    } catch (IOException e) {
      LOGGER.debug("Cannot keep the frame {} of {}", frameNumber, sopInstanceUID, e);
    }
  }

  /** Deletes the files in the background. */
  @Override
  public void close() {
    synchronized (this) {
      if (closed) {
        return;
      }
      closed = true;
    }
    entries.clear();
    CompletableFuture.runAsync(() -> FileUtil.recursiveDelete(directory));
  }
}
