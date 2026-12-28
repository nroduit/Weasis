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

import static org.weasis.dicom.video.player.macosx.Av.P;

import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gives AVFoundation the bytes of a video that is at an address, by pieces. An asset reader refuses
 * an asset at an address, but takes one of a scheme the framework does not know, whose bytes it
 * asks from a delegate: this is the delegate. Each range the framework asks for is asked from the
 * address by a range request, and the answer is passed on as it comes. The framework gives up a
 * range and asks another one at each seek.
 *
 * <p>The framework asks for a range up to the end of the stream and takes all that it is given, far
 * ahead of what it plays. So that a video is not fetched whole behind a view that shows a part of
 * it, an answer is slowed down after its first bytes to a few times the rate the video is played
 * at: see {@link #setPace}.
 *
 * <p>The delegate is an object of a class of Objective-C made here, whose two methods are methods
 * of this class; the framework calls them on a queue of its own threads.
 */
final class AvResource implements AutoCloseable {
  private static final Logger LOGGER = LoggerFactory.getLogger(AvResource.class);

  private static final int CHUNK = 1 << 16;

  /** The bytes of an answer that are passed on as fast as they come. */
  private static final long BURST = 2L << 20;

  private static final long PACE_STEP = 20_000_000L;
  private static final int CONNECT_TIMEOUT = 10_000;
  private static final int READ_TIMEOUT = 60_000;

  /** The resources by the address of their delegate, for the methods the framework calls. */
  private static final Map<Long, AvResource> RESOURCES = new ConcurrentHashMap<>();

  private static final ExecutorService TRANSFERS =
      Executors.newCachedThreadPool(
          task -> {
            Thread thread = new Thread(task, "weasis-video-range"); // NON-NLS
            thread.setDaemon(true);
            return thread;
          });

  private static MemorySegment delegateClass;

  private final URI address;
  private final String name;
  private MemorySegment delegate = MemorySegment.NULL;
  private MemorySegment queue = MemorySegment.NULL;

  /** The requests being answered, by the address of the request of the framework. */
  private final Map<Long, HttpURLConnection> transfers = new ConcurrentHashMap<>();

  private volatile boolean closed;

  /** Bytes a second an answer is slowed down to after its first ones; 0 for no limit. */
  private volatile long pace;

  /** What the address told of the stream at its first answer. */
  private boolean described;

  private long length = -1;
  private boolean ranged;

  /**
   * @param address where the stream is read by range requests
   */
  AvResource(URI address) throws Throwable {
    this.address = address;
    String path = address.getPath() == null ? "" : address.getPath();
    String last = path.substring(path.lastIndexOf('/') + 1);
    this.name = last.matches("[A-Za-z0-9._-]+") ? last : "video.mp4"; // NON-NLS
    delegate = Av.object(Av.ID, Av.object(Av.ID, delegateClass(), "alloc"), "init"); // NON-NLS
    if (MemorySegment.NULL.equals(delegate)) {
      throw new IllegalStateException("no delegate"); // NON-NLS
    }
    try (Arena a = Arena.ofConfined()) {
      queue =
          (MemorySegment)
              Av.queueCreate.invoke(a.allocateFrom("weasis.video.resource"), MemorySegment.NULL);
    }
    RESOURCES.put(delegate.address(), this);
  }

  private static synchronized MemorySegment delegateClass() throws Throwable {
    if (delegateClass == null) {
      MethodHandles.Lookup lookup = MethodHandles.lookup();
      MethodType wanted =
          MethodType.methodType(
              boolean.class,
              MemorySegment.class,
              MemorySegment.class,
              MemorySegment.class,
              MemorySegment.class);
      // The result of the first one is a truth value, written B or c by the processor
      String truth = "aarch64".equals(System.getProperty("os.arch")) ? "B" : "c"; // NON-NLS
      delegateClass =
          Av.newClass(
              "WeasisVideoResource" + Long.toHexString(System.nanoTime()), // NON-NLS
              new Av.Method(
                  "resourceLoader:shouldWaitForLoadingOfRequestedResource:", // NON-NLS
                  truth + "@:@@", // NON-NLS
                  lookup.findStatic(AvResource.class, "wanted", wanted), // NON-NLS
                  FunctionDescriptor.of(Av.Z, P, P, P, P)),
              new Av.Method(
                  "resourceLoader:didCancelLoadingRequest:", // NON-NLS
                  "v@:@@", // NON-NLS
                  lookup.findStatic(
                      AvResource.class,
                      "givenUp", // NON-NLS
                      wanted.changeReturnType(void.class)),
                  FunctionDescriptor.ofVoid(P, P, P, P)));
    }
    return delegateClass;
  }

  /** The address the asset is made of: its scheme is one the framework asks the delegate for. */
  MemorySegment url(Arena a) throws Throwable {
    return Av.object(
        Av.ID_P,
        Av.type("NSURL"), // NON-NLS
        "URLWithString:", // NON-NLS
        Av.text(a, "weasis-video://stream/" + name)); // NON-NLS
  }

  /** Makes the asset ask its bytes here; before anything is read of it. */
  void attach(MemorySegment asset) throws Throwable {
    MemorySegment loader = Av.object(Av.ID, asset, "resourceLoader"); // NON-NLS
    Av.send(Av.VOID_PP, loader, "setDelegate:queue:", delegate, queue); // NON-NLS
  }

  /** The framework asks for a range of the stream; called on its queue. */
  @SuppressWarnings("unused") // called from native code
  private static boolean wanted(
      MemorySegment self, MemorySegment selector, MemorySegment loader, MemorySegment request) {
    try {
      AvResource resource = RESOURCES.get(self.address());
      if (resource == null || resource.closed) {
        return false;
      }
      // The request is answered on another thread: the queue is left free for the next one
      Av.retain(request);
      TRANSFERS.execute(() -> resource.answer(request));
      return true;
    } catch (Throwable e) {
      LOGGER.debug("A request of the video framework", e); // NON-NLS
      return false;
    }
  }

  /** The framework gives a range up, as it does at each seek; called on its queue. */
  @SuppressWarnings("unused") // called from native code
  private static void givenUp(
      MemorySegment self, MemorySegment selector, MemorySegment loader, MemorySegment request) {
    AvResource resource = RESOURCES.get(self.address());
    HttpURLConnection transfer =
        resource == null ? null : resource.transfers.get(request.address());
    if (transfer != null) {
      // Ends the read the answer waits in
      transfer.disconnect();
    }
  }

  private HttpURLConnection ask(long first, long last) throws IOException {
    HttpURLConnection connection =
        (HttpURLConnection) address.toURL().openConnection(Proxy.NO_PROXY);
    connection.setConnectTimeout(CONNECT_TIMEOUT);
    connection.setReadTimeout(READ_TIMEOUT);
    connection.setUseCaches(false);
    connection.setRequestProperty(
        "Range", "bytes=" + first + "-" + (last < 0 ? "" : Long.toString(last))); // NON-NLS
    return connection;
  }

  /** Reads what the address tells of the stream: its length and whether it answers ranges. */
  private synchronized void describe() throws IOException {
    if (described) {
      return;
    }
    HttpURLConnection connection = ask(0, 0);
    try {
      int status = connection.getResponseCode();
      if (status == HttpURLConnection.HTTP_PARTIAL) {
        String range = connection.getHeaderField("Content-Range"); // NON-NLS
        int slash = range == null ? -1 : range.lastIndexOf('/');
        if (slash < 0) {
          throw new IOException("no length for the stream"); // NON-NLS
        }
        length = Long.parseLong(range.substring(slash + 1).trim());
        ranged = true;
      } else if (status == HttpURLConnection.HTTP_OK) {
        length = connection.getContentLengthLong();
      } else {
        throw new IOException("status " + status); // NON-NLS
      }
      if (length <= 0) {
        throw new IOException("no length for the stream"); // NON-NLS
      }
      described = true;
    } catch (NumberFormatException e) {
      throw new IOException(e);
    } finally {
      connection.disconnect();
    }
  }

  /** The length of the stream in bytes, or -1 before the address told it. */
  synchronized long length() {
    return length;
  }

  /**
   * Limits how fast the stream is read ahead of what is played.
   *
   * @param bytesPerSecond what an answer is slowed down to after its first bytes; 0 for no limit
   */
  void setPace(long bytesPerSecond) {
    pace = Math.max(0, bytesPerSecond);
  }

  /** The type of the stream as macOS names it, from the extension of its name. */
  private String type() {
    String lower = name.toLowerCase(Locale.ROOT);
    if (lower.endsWith(".mp4") || lower.endsWith(".m4v")) { // NON-NLS
      return "public.mpeg-4"; // NON-NLS
    }
    if (lower.endsWith(".mov")) { // NON-NLS
      return "com.apple.quicktime-movie"; // NON-NLS
    }
    if (lower.endsWith(".ts")) { // NON-NLS
      return "public.mpeg-2-transport-stream"; // NON-NLS
    }
    return "public.mpeg"; // NON-NLS
  }

  private static boolean cancelled(MemorySegment request) throws Throwable {
    return (boolean) Av.send(Av.BOOL, request, "isCancelled"); // NON-NLS
  }

  /** Answers a request of the framework, on a thread of its own, and releases the request. */
  private void answer(MemorySegment request) {
    MemorySegment pool = MemorySegment.NULL;
    HttpURLConnection connection = null;
    try (Arena a = Arena.ofConfined()) {
      pool = (MemorySegment) Av.poolPush.invoke();
      try {
        MemorySegment told = Av.object(Av.ID, request, "contentInformationRequest"); // NON-NLS
        MemorySegment data = Av.object(Av.ID, request, "dataRequest"); // NON-NLS
        describe();
        if (!MemorySegment.NULL.equals(told)) {
          Av.send(Av.VOID_P, told, "setContentType:", Av.text(a, type())); // NON-NLS
          Av.send(Av.VOID_J, told, "setContentLength:", length); // NON-NLS
          Av.send(Av.VOID_Z, told, "setByteRangeAccessSupported:", ranged); // NON-NLS
        }
        if (!MemorySegment.NULL.equals(data)) {
          long first = (long) Av.send(Av.LONG, data, "requestedOffset"); // NON-NLS
          long count = (long) Av.send(Av.LONG, data, "requestedLength"); // NON-NLS
          boolean toEnd =
              (boolean) Av.send(Av.BOOL, data, "requestsAllDataToEndOfResource"); // NON-NLS
          long left = toEnd ? length - first : Math.min(count, length - first);
          if (left > 0 && !closed && !cancelled(request)) {
            connection = ask(first, first + left - 1);
            transfers.put(request.address(), connection);
            pass(a, connection, request, data, first, left);
          }
        }
        if (!closed && !cancelled(request)) {
          Av.send(Av.VOID, request, "finishLoading"); // NON-NLS
        }
      } catch (IOException e) {
        // A range given up ends its read here; anything else is told to the framework
        if (!closed && !cancelled(request)) {
          LOGGER.debug("Reading a range of {}", name, e); // NON-NLS
          Av.send(Av.VOID_P, request, "finishLoadingWithError:", MemorySegment.NULL); // NON-NLS
        }
      }
    } catch (Throwable e) {
      LOGGER.debug("Answering the video framework", e); // NON-NLS
    } finally {
      transfers.remove(request.address());
      if (connection != null) {
        connection.disconnect();
      }
      Av.release(request);
      if (!MemorySegment.NULL.equals(pool)) {
        try {
          Av.poolPop.invoke(pool);
        } catch (Throwable e) {
          // The objects of the pool stay until the thread ends
        }
      }
    }
  }

  /** Passes the bytes of an answer on to the framework as they come. */
  private void pass(
      Arena a,
      HttpURLConnection connection,
      MemorySegment request,
      MemorySegment data,
      long first,
      long count)
      throws Throwable {
    int status = connection.getResponseCode();
    if (status != HttpURLConnection.HTTP_PARTIAL && status != HttpURLConnection.HTTP_OK) {
      throw new IOException("status " + status); // NON-NLS
    }
    byte[] bytes = new byte[CHUNK];
    MemorySegment copy = a.allocate(CHUNK);
    try (InputStream in = connection.getInputStream()) {
      if (status == HttpURLConnection.HTTP_OK) {
        // A server that does not answer ranges gives the stream from its beginning
        in.skipNBytes(first);
      }
      long left = count;
      long paced = 0;
      long since = 0;
      while (left > 0 && !closed && !cancelled(request)) {
        int read = in.read(bytes, 0, (int) Math.min(CHUNK, left));
        if (read < 0) {
          throw new IOException("the stream ends before its length"); // NON-NLS
        }
        MemorySegment.copy(bytes, 0, copy, ValueLayout.JAVA_BYTE, 0, read);
        // One pool for each piece: the object that carries it is left to it
        MemorySegment pool = (MemorySegment) Av.poolPush.invoke();
        try {
          MemorySegment piece =
              Av.object(
                  Av.ID_PJ,
                  Av.type("NSData"), // NON-NLS
                  "dataWithBytes:length:", // NON-NLS
                  copy,
                  (long) read);
          Av.send(Av.VOID_P, data, "respondWithData:", piece); // NON-NLS
        } finally {
          Av.poolPop.invoke(pool);
        }
        left -= read;
        if (count - left > BURST) {
          // Past the first bytes, no faster than the pace
          if (since == 0) {
            since = System.nanoTime();
          }
          paced += read;
          long limit = pace;
          while (limit > 0
              && System.nanoTime() - since < paced * 1_000_000_000L / limit
              && !closed
              && !cancelled(request)) {
            Thread.sleep(PACE_STEP / 1_000_000L);
            limit = pace;
          }
        }
      }
    }
  }

  /** Ends the answers and releases the delegate; after the asset was released. */
  @Override
  public void close() {
    closed = true;
    transfers.values().forEach(HttpURLConnection::disconnect);
    if (!MemorySegment.NULL.equals(delegate)) {
      RESOURCES.remove(delegate.address());
    }
    Av.release(delegate);
    Av.release(queue);
    delegate = MemorySegment.NULL;
    queue = MemorySegment.NULL;
  }
}
