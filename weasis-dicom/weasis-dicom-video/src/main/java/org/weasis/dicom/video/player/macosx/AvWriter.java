/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player.macosx;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;

/**
 * An asset writer of AVFoundation that writes an MP4 file whose index comes first. It is what the
 * encoder and the clip writer share: the making of the writer, the wait for an input and the end of
 * the file.
 *
 * <p>The framework raises an exception, which ends the program, when it is asked what it told it
 * would refuse: every input is asked for before it is added.
 */
final class AvWriter {

  /** How long an input may refuse what it is given before the file is given up. */
  private static final long READY_TIMEOUT = 60_000_000_000L;

  /** How long the writer may take to write the index. */
  private static final long END_TIMEOUT = 600_000_000_000L;

  private MemorySegment writer;

  /**
   * @param file the file to write, which must not exist
   */
  AvWriter(Arena a, Path file) throws Throwable {
    MemorySegment made =
        Av.object(
            Av.ID_PPP,
            Av.object(Av.ID, Av.type("AVAssetWriter"), "alloc"), // NON-NLS
            "initWithURL:fileType:error:", // NON-NLS
            Av.fileUrl(a, file),
            Av.value("AVFileTypeMPEG4"), // NON-NLS
            MemorySegment.NULL);
    if (MemorySegment.NULL.equals(made)) {
      throw new IOException("no writer for " + file); // NON-NLS
    }
    writer = made;
    // The index before the pictures: a player that reads the file from a server starts at once
    Av.send(Av.VOID_Z, writer, "setShouldOptimizeForNetworkUse:", true); // NON-NLS
  }

  /** Whether the writer takes pictures or sound of these settings. */
  boolean accepts(MemorySegment settings, MemorySegment mediaType) throws Throwable {
    return (boolean)
        Av.send(
            Av.BOOL_PP,
            writer,
            "canApplyOutputSettings:forMediaType:", // NON-NLS
            settings,
            mediaType);
  }

  /**
   * Adds an input, which the writer keeps.
   *
   * @return false when the writer refuses it
   */
  boolean add(MemorySegment input) throws Throwable {
    if (!(boolean) Av.send(Av.BOOL_P, writer, "canAddInput:", input)) { // NON-NLS
      return false;
    }
    Av.send(Av.VOID_P, writer, "addInput:", input); // NON-NLS
    return true;
  }

  /**
   * Starts the file.
   *
   * @param origin the time of what is written that is time 0 of the file, in nanoseconds
   */
  void start(Arena a, long origin) throws Throwable {
    if (!(boolean) Av.send(Av.BOOL, writer, "startWriting")) { // NON-NLS
      throw new IOException(failure("the file cannot be written")); // NON-NLS
    }
    Av.send(Av.VOID_TIME, writer, "startSessionAtSourceTime:", Av.time(a, origin)); // NON-NLS
  }

  /** Whether an input takes what comes next: the writer holds it while the disk is behind. */
  boolean isReady(MemorySegment input) throws Throwable {
    return (boolean) Av.send(Av.BOOL, input, "isReadyForMoreMediaData"); // NON-NLS
  }

  /** Waits until an input takes what comes next. */
  void awaitReady(MemorySegment input) throws Throwable {
    long waiting = 0;
    while (!isReady(input)) {
      waiting = pause(waiting);
    }
  }

  /**
   * Waits a moment for the writer, which takes nothing now.
   *
   * @param since when the wait began, as this method answered it; 0 for a wait that begins
   * @return when the wait began
   * @throws IOException when the writer stopped, or takes nothing for too long
   */
  long pause(long since) throws Throwable {
    if (status() != Av.WRITER_WRITING) {
      throw new IOException(failure("the writer stopped")); // NON-NLS
    }
    long now = System.nanoTime();
    if (since != 0 && now - since > READY_TIMEOUT) {
      throw new IOException("the writer takes nothing more"); // NON-NLS
    }
    Thread.sleep(1);
    return since != 0 ? since : now;
  }

  long status() throws Throwable {
    return (long) Av.send(Av.LONG, writer, "status"); // NON-NLS
  }

  /** What the writer tells of its failure, or the text given when it tells nothing. */
  String failure(String fallback) {
    try {
      String told = Av.told(Av.object(Av.ID, writer, "error")); // NON-NLS
      return told == null ? fallback : told;
    } catch (Throwable e) {
      return fallback;
    }
  }

  /**
   * Ends the file and writes its index.
   *
   * @param end the time of what was written where the file ends, in nanoseconds
   */
  void finish(Arena a, long end) throws Throwable {
    Av.send(Av.VOID_TIME, writer, "endSessionAtSourceTime:", Av.time(a, end)); // NON-NLS
    // The end is told to a block on another thread: the state of the writer is read instead
    Av.send(Av.VOID_P, writer, "finishWritingWithCompletionHandler:", Av.emptyBlock); // NON-NLS
    long limit = System.nanoTime() + END_TIMEOUT;
    while (status() == Av.WRITER_WRITING) {
      if (System.nanoTime() > limit) {
        throw new IOException("the file is not finished"); // NON-NLS
      }
      Thread.sleep(2);
    }
    if (status() != Av.WRITER_COMPLETED) {
      throw new IOException(failure("the file could not be finished")); // NON-NLS
    }
  }

  /** Gives the file up when it is not finished, and releases the writer. */
  void close() {
    if (MemorySegment.NULL.equals(writer)) {
      return;
    }
    try {
      if (status() == Av.WRITER_WRITING) {
        Av.send(Av.VOID, writer, "cancelWriting"); // NON-NLS
      }
    } catch (Throwable e) {
      // It is released just after
    }
    Av.release(writer);
    writer = MemorySegment.NULL;
  }
}
