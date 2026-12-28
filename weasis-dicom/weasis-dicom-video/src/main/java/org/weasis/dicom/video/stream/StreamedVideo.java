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

import java.io.FilterInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.net.HttpStream;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.wado.StreamedSeries;
import org.weasis.dicom.video.player.VideoFiles;
import org.weasis.dicom.video.player.VideoLocation;

/**
 * A video left on its DICOMweb server, opened for the player: its stream is read by range requests
 * made with the credentials of its series ({@link RangeSource}), and the video framework reads it
 * at an address of this computer ({@link LocalStreamServer}).
 */
public final class StreamedVideo implements AutoCloseable {

  private final RangeSource source;
  private final URI address;
  private final VideoLocation location;

  /** The file given by {@link #download()}, deleted with this stream. */
  private Path whole;

  private StreamedVideo(RangeSource source, URI address, VideoLocation location) {
    this.source = source;
    this.address = address;
    this.location = location;
  }

  /**
   * Opens the stream of a video that is on its server.
   *
   * @throws IOException when the video is not such a one, or when its server cannot be read
   */
  public static StreamedVideo open(DicomVideoElement video) throws IOException {
    String uid = TagD.getTagValue(video, Tag.SOPInstanceUID, String.class);
    if (!(video.getTagValue(StreamedSeries.TAG) instanceof StreamedSeries series) || uid == null) {
      throw new IOException("not a video on a server"); // NON-NLS
    }
    String syntax = TagD.getTagValue(video, Tag.TransferSyntaxUID, String.class);
    String type = StreamedSeries.videoType(syntax);
    String url = series.videoUrl(uid);
    Path cache = Files.createTempFile(AppProperties.FILE_CACHE_DIR, "stream_", ".video"); // NON-NLS
    RangeSource source = new RangeSource(requester(series, url, type), cache);
    try {
      // The first bytes tell the container: the media type and the transfer syntax may not
      byte[] head = new byte[8];
      int count = source.read(0, head, 0, head.length);
      boolean isoMedia = count >= head.length && VideoFiles.isIsoMedia(head);
      String name = isoMedia ? "video.mp4" : "video.mpg"; // NON-NLS
      URI address = LocalStreamServer.get().publish(source, name, type);
      return new StreamedVideo(source, address, new VideoLocation(null, address, isoMedia));
    } catch (IOException | RuntimeException e) {
      source.close();
      throw e;
    }
  }

  private static RangeRequester requester(StreamedSeries series, String url, String type) {
    return (first, last, eTag) -> {
      Map<String, String> headers = new HashMap<>();
      headers.put("Range", "bytes=" + first + "-" + last); // NON-NLS
      if (eTag != null) {
        headers.put("If-Range", eTag); // NON-NLS
      }
      HttpStream response = series.get(url, type, headers);
      long length = -1;
      try {
        String told = response.getHeaderField("Content-Length"); // NON-NLS
        length = told == null ? -1 : Long.parseLong(told.trim());
      } catch (NumberFormatException e) {
        // Not told
      }
      return new RangeRequester.Answer(
          response.getResponseCode(),
          response.getHeaderField("Content-Range"), // NON-NLS
          response.getHeaderField("ETag"), // NON-NLS
          length,
          new FilterInputStream(response.getInputStream()) {
            @Override
            public void close() throws IOException {
              try {
                super.close();
              } finally {
                try {
                  response.close();
                } catch (IOException e) {
                  throw e;
                } catch (Exception e) {
                  throw new IOException(e);
                }
              }
            }
          });
    };
  }

  /**
   * Fetches the whole stream and gives it as a file: what is left to a player that could not read
   * the stream by pieces. What was read before is not asked again.
   *
   * @return a file named as its container, which lasts as long as this stream
   */
  public synchronized Path download() throws IOException {
    if (whole == null) {
      whole = whole(source, location.isoMedia());
    }
    return whole;
  }

  /** Reads every byte of a source into its cache file and names the file as its container. */
  static Path whole(RangeSource source, boolean isoMedia) throws IOException {
    byte[] bytes = new byte[RangeSource.BLOCK];
    long position = 0;
    int count;
    while ((count = source.read(position, bytes, 0, bytes.length)) > 0) {
      position += count;
    }
    if (!source.complete()) {
      throw new IOException("the stream ends before its length"); // NON-NLS
    }
    // The video frameworks choose their reader by the extension of the file
    Path cache = source.file();
    Path named =
        cache.resolveSibling(cache.getFileName() + (isoMedia ? ".mp4" : ".mpg")); // NON-NLS
    Files.deleteIfExists(named);
    try {
      Files.createLink(named, cache);
    } catch (IOException | UnsupportedOperationException e) {
      Files.copy(cache, named);
    }
    return named;
  }

  /** Where the player reads the stream. */
  public VideoLocation location() {
    return location;
  }

  /** The source of the bytes, for what it tells of the requests. */
  public RangeSource source() {
    return source;
  }

  @Override
  public void close() {
    try {
      LocalStreamServer.get().withdraw(address);
    } catch (IOException e) {
      // No server, no address
    }
    source.close();
    synchronized (this) {
      if (whole != null) {
        try {
          Files.deleteIfExists(whole);
        } catch (IOException e) {
          // It goes with the cache folder
        }
      }
    }
  }
}
