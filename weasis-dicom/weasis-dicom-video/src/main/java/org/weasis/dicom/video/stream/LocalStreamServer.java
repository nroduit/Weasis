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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Serves the streams of the videos left on their server to the video framework of the system, which
 * only reads a file or an address. The framework is given an address on this computer; this server
 * answers its range requests from a {@link RangeSource}, which asks the real server with the
 * credentials and the network settings of its node. The framework never sees the real server.
 *
 * <p>The server listens on the loopback address only, on a port the system picks. Each stream has
 * an address with a random part of 128 bits: a program of this computer that does not know it gets
 * nothing. It answers GET and HEAD, one request a connection.
 */
public final class LocalStreamServer {
  private static final Logger LOGGER = LoggerFactory.getLogger(LocalStreamServer.class);

  private static final int CHUNK = 1 << 16;
  private static final int REQUEST_TIMEOUT = 15_000;
  private static final SecureRandom RANDOM = new SecureRandom();

  private static LocalStreamServer instance;

  private final ServerSocket socket;
  private final Map<String, Entry> streams = new ConcurrentHashMap<>();
  private final ExecutorService connections =
      Executors.newCachedThreadPool(
          task -> {
            Thread thread = new Thread(task, "weasis-video-serve"); // NON-NLS
            thread.setDaemon(true);
            return thread;
          });

  private record Entry(RangeSource source, String contentType) {}

  /** A range of a request: both ends included; -1 for an end that was not given. */
  record Range(long first, long last) {}

  private LocalStreamServer() throws IOException {
    socket = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
    Thread accept = new Thread(this::accept, "weasis-video-server"); // NON-NLS
    accept.setDaemon(true);
    accept.start();
  }

  /** The server of this session, started at the first stream. */
  public static synchronized LocalStreamServer get() throws IOException {
    if (instance == null) {
      instance = new LocalStreamServer();
    }
    return instance;
  }

  /**
   * Gives a stream an address on this computer.
   *
   * @param name the last part of the address, with the extension of the container: some frameworks
   *     choose their reader by it
   * @param contentType the media type told with the bytes
   */
  public URI publish(RangeSource source, String name, String contentType) {
    byte[] random = new byte[16];
    RANDOM.nextBytes(random);
    String path = "/" + HexFormat.of().formatHex(random) + "/" + name;
    streams.put(path, new Entry(source, contentType));
    return URI.create(
        "http://" // NON-NLS
            + InetAddress.getLoopbackAddress().getHostAddress()
            + ":"
            + socket.getLocalPort()
            + path);
  }

  /** Takes the address of a stream away. */
  public void withdraw(URI address) {
    if (address != null) {
      streams.remove(address.getPath());
    }
  }

  private void accept() {
    while (!socket.isClosed()) {
      try {
        Socket connection = socket.accept();
        connections.execute(() -> serve(connection));
      } catch (IOException e) {
        if (!socket.isClosed()) {
          LOGGER.debug("Accepting a connection of the video framework", e); // NON-NLS
        }
      }
    }
  }

  private void serve(Socket connection) {
    try (connection) {
      connection.setSoTimeout(REQUEST_TIMEOUT);
      BufferedReader reader =
          new BufferedReader(
              new InputStreamReader(connection.getInputStream(), StandardCharsets.ISO_8859_1));
      String request = reader.readLine();
      if (request == null) {
        return;
      }
      String rangeHeader = null;
      String line;
      while ((line = reader.readLine()) != null && !line.isEmpty()) {
        if (line.toLowerCase(Locale.ROOT).startsWith("range:")) { // NON-NLS
          rangeHeader = line.substring(6).trim();
        }
      }
      String[] parts = request.split(" ");
      OutputStream out = connection.getOutputStream();
      boolean head = parts.length >= 2 && "HEAD".equals(parts[0]); // NON-NLS
      if (parts.length < 2 || !head && !"GET".equals(parts[0])) { // NON-NLS
        status(out, "405 Method Not Allowed"); // NON-NLS
        return;
      }
      String path = parts[1];
      int query = path.indexOf('?');
      Entry entry = streams.get(query < 0 ? path : path.substring(0, query));
      if (entry == null) {
        status(out, "404 Not Found"); // NON-NLS
        return;
      }
      answer(out, entry, rangeHeader, head);
    } catch (SocketException e) {
      // The framework closed the connection: it does so at each seek
    } catch (IOException e) {
      LOGGER.debug("Serving a video to the framework", e); // NON-NLS
    }
  }

  private static void status(OutputStream out, String status) throws IOException {
    out.write(
        ("HTTP/1.1 " + status + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n") // NON-NLS
            .getBytes(StandardCharsets.ISO_8859_1));
    out.flush();
  }

  private static void answer(OutputStream out, Entry entry, String rangeHeader, boolean head)
      throws IOException {
    RangeSource source = entry.source();
    long length = source.length();
    Range range = rangeHeader == null ? null : parse(rangeHeader, length);
    if (rangeHeader != null && range == null) {
      out.write(
          ("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */" // NON-NLS
                  + length
                  + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n") // NON-NLS
              .getBytes(StandardCharsets.ISO_8859_1));
      out.flush();
      return;
    }
    long first = range == null ? 0 : range.first();
    long last = range == null ? length - 1 : range.last();
    StringBuilder header = new StringBuilder();
    header.append(range == null ? "HTTP/1.1 200 OK\r\n" : "HTTP/1.1 206 Partial Content\r\n");
    header.append("Content-Type: ").append(entry.contentType()).append("\r\n"); // NON-NLS
    if (length >= 0) {
      header.append("Accept-Ranges: bytes\r\n"); // NON-NLS
      header.append("Content-Length: ").append(last - first + 1).append("\r\n"); // NON-NLS
    }
    if (range != null) {
      header
          .append("Content-Range: bytes ") // NON-NLS
          .append(first)
          .append('-')
          .append(last)
          .append('/')
          .append(length)
          .append("\r\n");
    }
    header.append("Connection: close\r\n\r\n"); // NON-NLS
    out.write(header.toString().getBytes(StandardCharsets.ISO_8859_1));
    if (!head) {
      byte[] buffer = new byte[CHUNK];
      long position = first;
      // A length that is not known yet: up to the end of the stream
      while (length < 0 || position <= last) {
        int wanted = length < 0 ? CHUNK : (int) Math.min(CHUNK, last - position + 1);
        int count = source.read(position, buffer, 0, wanted);
        if (count <= 0) {
          break;
        }
        out.write(buffer, 0, count);
        position += count;
      }
    }
    out.flush();
  }

  /**
   * Reads a Range header of one range: {@code bytes=a-b}, {@code bytes=a-} or {@code bytes=-n}.
   *
   * @return null when the range cannot be answered for a stream of this length
   */
  static Range parse(String header, long length) {
    String value = header.trim().toLowerCase(Locale.ROOT);
    if (!value.startsWith("bytes=") || value.indexOf(',') >= 0 || length <= 0) { // NON-NLS
      return null;
    }
    value = value.substring(6).trim();
    int dash = value.indexOf('-');
    if (dash < 0) {
      return null;
    }
    try {
      String from = value.substring(0, dash).trim();
      String to = value.substring(dash + 1).trim();
      if (from.isEmpty()) {
        long count = Long.parseLong(to);
        return count <= 0 ? null : new Range(Math.max(0, length - count), length - 1);
      }
      long first = Long.parseLong(from);
      long last = to.isEmpty() ? length - 1 : Math.min(Long.parseLong(to), length - 1);
      return first < 0 || first >= length || last < first ? null : new Range(first, last);
    } catch (NumberFormatException e) {
      return null;
    }
  }
}
