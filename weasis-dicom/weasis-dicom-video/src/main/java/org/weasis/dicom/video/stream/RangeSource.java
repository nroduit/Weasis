/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.stream;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.BitSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The stream of a video left on its server, read by pieces: a byte source that can be read at any
 * position, over HTTP range requests, with a cache of blocks of a fixed size in a file.
 *
 * <p>The first request tells how the server answers. With {@code 206} and the total length, the
 * blocks are asked for as they are read, and a few blocks ahead. With {@code 200}, the server does
 * not serve ranges: the whole stream is then downloaded into the same file, and a read waits for
 * its bytes.
 *
 * <p>Each answer carries the validator of the object (ETag): when it changes, the object changed on
 * the server and the cache starts again. A server that answers {@code 200} to a later range request
 * (dcm4chee does so for a range past the end, or for two ranges) is not read: the bytes asked for
 * are never past the total length, so such an answer is an error.
 */
public final class RangeSource implements AutoCloseable {
  private static final Logger LOGGER = LoggerFactory.getLogger(RangeSource.class);

  /** Bytes of a block: the unit of the requests and of the cache. */
  public static final int BLOCK = 1 << 20;

  /** Blocks asked for ahead of the one that was read. */
  private static final int AHEAD = 3;

  private static final int HTTP_OK = 200;
  private static final int HTTP_PARTIAL = 206;

  private final RangeRequester requester;
  private final Path cacheFile;
  private final FileChannel cache;
  private final int blockSize;
  private final BitSet present = new BitSet();
  private final ExecutorService background =
      Executors.newSingleThreadExecutor(
          task -> {
            Thread thread = new Thread(task, "weasis-video-range"); // NON-NLS
            thread.setDaemon(true);
            return thread;
          });

  private long length = -1;
  private String eTag;
  private boolean ranges;

  /** Without ranges: the bytes of the whole stream written so far, and how it ended. */
  private long downloaded;

  private boolean downloadDone;
  private IOException downloadError;
  private volatile boolean closed;
  private long requests;
  private long bytesReceived;

  /**
   * Makes the first request, which tells whether the server serves ranges and the total length.
   *
   * @param cacheFile where the blocks are kept; the file is deleted when the source is closed
   * @throws IOException when the server cannot be reached or tells no length
   */
  public RangeSource(RangeRequester requester, Path cacheFile) throws IOException {
    this(requester, cacheFile, BLOCK);
  }

  RangeSource(RangeRequester requester, Path cacheFile, int blockSize) throws IOException {
    this.requester = requester;
    this.cacheFile = cacheFile;
    this.blockSize = blockSize;
    this.cache =
        FileChannel.open(
            cacheFile,
            StandardOpenOption.CREATE,
            StandardOpenOption.READ,
            StandardOpenOption.WRITE,
            StandardOpenOption.TRUNCATE_EXISTING);
    try {
      first();
    } catch (IOException | RuntimeException e) {
      close();
      throw e;
    }
  }

  private void first() throws IOException {
    RangeRequester.Answer answer = requester.get(0, blockSize - 1L, null);
    requests++;
    long total = answer.status() == HTTP_PARTIAL ? totalOf(answer.contentRange()) : -1;
    if (total > 0) {
      try (answer) {
        ranges = true;
        length = total;
        eTag = answer.eTag();
        store(0, answer.body(), Math.min(blockSize, total));
        present.set(0);
      }
      return;
    }
    if (answer.status() != HTTP_OK) {
      answer.close();
      throw new IOException("status " + answer.status()); // NON-NLS
    }
    // The server does not serve ranges: the whole stream comes in this answer
    LOGGER.info("The video server does not answer ranges: the video is downloaded whole");
    length = answer.contentLength();
    eTag = answer.eTag();
    background.execute(() -> download(answer));
  }

  /** The total length of {@code bytes first-last/total}, or -1. */
  static long totalOf(String contentRange) {
    if (contentRange == null) {
      return -1;
    }
    int slash = contentRange.lastIndexOf('/');
    try {
      return slash < 0 ? -1 : Long.parseLong(contentRange.substring(slash + 1).trim());
    } catch (NumberFormatException e) {
      return -1; // "*": the server does not know
    }
  }

  private void download(RangeRequester.Answer answer) {
    byte[] buffer = new byte[1 << 16];
    try (answer) {
      InputStream body = answer.body();
      long position = 0;
      int count;
      while (!closed && (count = body.read(buffer)) >= 0) {
        writeAt(position, buffer, count);
        position += count;
        synchronized (this) {
          downloaded = position;
          bytesReceived = position;
          notifyAll();
        }
      }
      synchronized (this) {
        if (!closed) {
          length = position;
          downloadDone = true;
        }
        notifyAll();
      }
    } catch (IOException e) {
      synchronized (this) {
        downloadError = e;
        notifyAll();
      }
    }
  }

  private void writeAt(long position, byte[] bytes, int count) throws IOException {
    ByteBuffer buffer = ByteBuffer.wrap(bytes, 0, count);
    long at = position;
    while (buffer.hasRemaining()) {
      at += cache.write(buffer, at);
    }
  }

  /** Writes the bytes of an answer at a position of the cache; they must all come. */
  private void store(long position, InputStream body, long expected) throws IOException {
    byte[] buffer = new byte[1 << 16];
    long done = 0;
    while (done < expected) {
      int count = body.read(buffer, 0, (int) Math.min(buffer.length, expected - done));
      if (count < 0) {
        throw new IOException("the answer is shorter than the range asked for"); // NON-NLS
      }
      writeAt(position + done, buffer, count);
      done += count;
    }
    bytesReceived += done;
  }

  /** Total bytes of the stream, or -1 while a server without ranges has not told it. */
  public synchronized long length() {
    return length;
  }

  /** Whether the server serves ranges: false when the video is downloaded whole. */
  public boolean ranged() {
    return ranges;
  }

  /** Whether every byte of the stream is in the cache file. */
  public synchronized boolean complete() {
    if (!ranges) {
      return downloadDone;
    }
    return present.cardinality() == blocks();
  }

  /** The file of the cache: the whole stream once {@link #complete()} is true. */
  public Path file() {
    return cacheFile;
  }

  /** Requests made to the server, for the measures. */
  public synchronized long requests() {
    return requests;
  }

  /** Bytes received from the server, for the measures. */
  public synchronized long bytesReceived() {
    return bytesReceived;
  }

  private int blocks() {
    return (int) ((length + blockSize - 1) / blockSize);
  }

  /**
   * Reads bytes at a position, asking the server for the blocks that are not in the cache.
   *
   * @return the bytes read, less than asked for at the end of the stream; -1 past the end
   */
  public int read(long position, byte[] bytes, int offset, int count) throws IOException {
    if (closed) {
      throw new IOException("closed"); // NON-NLS
    }
    int available = ranges ? fetch(position, count) : await(position, count);
    if (available <= 0) {
      return available;
    }
    ByteBuffer buffer = ByteBuffer.wrap(bytes, offset, available);
    long at = position;
    while (buffer.hasRemaining()) {
      int read = cache.read(buffer, at);
      if (read < 0) {
        break;
      }
      at += read;
    }
    return (int) (at - position);
  }

  /** Without ranges: waits for the download to reach the bytes. */
  private synchronized int await(long position, int count) throws IOException {
    while (!closed && downloadError == null && !downloadDone && downloaded < position + count) {
      try {
        wait(500);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException(e);
      }
    }
    if (downloadError != null && downloaded < position + count) {
      throw downloadError;
    }
    long end = Math.min(downloaded, position + count);
    return end <= position ? -1 : (int) (end - position);
  }

  /** With ranges: asks for the missing blocks under the bytes, then for a few blocks ahead. */
  private int fetch(long position, int count) throws IOException {
    long end;
    int first;
    int last;
    synchronized (this) {
      if (position >= length) {
        return -1;
      }
      end = Math.min(length, position + count);
      first = (int) (position / blockSize);
      last = (int) ((end - 1) / blockSize);
      for (int block = first; block <= last; block++) {
        if (!present.get(block)) {
          // The run of missing blocks from this one, in one request
          int until = block;
          while (until < last && !present.get(until + 1)) {
            until++;
          }
          request(block, until);
          block = until;
        }
      }
    }
    int next = last + 1;
    try {
      background.execute(() -> ahead(next));
    } catch (RejectedExecutionException e) {
      // Closed while the player was still reading: nothing more to read ahead
    }
    return (int) (end - position);
  }

  private void ahead(int from) {
    try {
      synchronized (this) {
        int until = Math.min(blocks() - 1, from + AHEAD - 1);
        for (int block = from; block <= until && !closed; block++) {
          if (!present.get(block)) {
            int run = block;
            while (run < until && !present.get(run + 1)) {
              run++;
            }
            request(block, run);
            block = run;
          }
        }
      }
    } catch (IOException e) {
      LOGGER.debug("Reading the video ahead", e); // NON-NLS
    }
  }

  /** Asks for a run of blocks and writes them; called with the lock held. */
  private void request(int firstBlock, int lastBlock) throws IOException {
    long from = (long) firstBlock * blockSize;
    long to = Math.min(length, (lastBlock + 1L) * blockSize) - 1;
    requests++;
    LOGGER.debug("Video range {}-{} of {}", from, to, length); // NON-NLS
    try (RangeRequester.Answer answer = requester.get(from, to, eTag)) {
      if (answer.status() == HTTP_OK && eTag != null) {
        // A server that honors If-Range sends the whole stream when the object changed. The next
        // request goes without a validator and tells the new one
        present.clear();
        eTag = null;
        throw new IOException("the video changed on the server"); // NON-NLS
      }
      if (answer.status() != HTTP_PARTIAL) {
        // The whole stream, or an error: not the bytes asked for
        throw new IOException("status " + answer.status() + " to a range request"); // NON-NLS
      }
      long total = totalOf(answer.contentRange());
      boolean changed =
          total > 0 && total != length
              || eTag != null && answer.eTag() != null && !eTag.equals(answer.eTag());
      if (changed) {
        // Another object than the one the cache holds
        LOGGER.info("The video changed on the server: its cache starts again");
        present.clear();
        eTag = answer.eTag();
        if (total > 0 && total != length) {
          length = total;
          throw new IOException("the video changed on the server"); // NON-NLS
        }
      }
      if (answer.eTag() != null) {
        eTag = answer.eTag();
      }
      store(from, answer.body(), to - from + 1);
      present.set(firstBlock, lastBlock + 1);
    }
  }

  @Override
  public void close() {
    if (closed) {
      return;
    }
    closed = true;
    LOGGER.debug(
        "Video read from its server: {} requests, {} of {} bytes", // NON-NLS
        requests,
        bytesReceived,
        length);
    background.shutdownNow();
    synchronized (this) {
      notifyAll();
    }
    try {
      cache.close();
    } catch (IOException e) {
      LOGGER.debug("Closing the cache of the video", e); // NON-NLS
    }
    try {
      Files.deleteIfExists(cacheFile);
    } catch (IOException e) {
      LOGGER.debug("Deleting the cache of the video", e); // NON-NLS
    }
  }
}
