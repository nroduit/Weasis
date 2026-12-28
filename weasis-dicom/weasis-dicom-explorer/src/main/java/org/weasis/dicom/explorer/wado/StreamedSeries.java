/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.wado;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.dcm4che3.data.UID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.api.net.HttpStatusException;
import org.weasis.core.api.net.HttpStream;
import org.weasis.core.api.net.HttpUtils;
import org.weasis.core.api.net.URLParameters;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;

/**
 * A series whose instances are known by their headers, the pixel data staying on its DICOMweb
 * server: where a viewer asks for the frames it shows. Set on the series under {@link #TAG}.
 *
 * @param seriesUrl the WADO-RS address of the series, without trailing slash
 * @param parameters the headers and the timeouts of a retrieve on this server
 * @param authMethod the authentication of the server, null when it is open
 */
public record StreamedSeries(String seriesUrl, URLParameters parameters, AuthMethod authMethod) {

  private static final Logger LOGGER = LoggerFactory.getLogger(StreamedSeries.class);

  public static final TagW TAG = new TagW("StreamedSeries", TagType.OBJECT); // NON-NLS

  /**
   * The transfer syntaxes the instances of a series are stored with, as its server lists them
   * (Available Transfer Syntax UID). Known before anything is downloaded, they tell a video.
   */
  public static final TagW STORED_SYNTAXES =
      new TagW("StoredTransferSyntaxes", TagType.STRING, 1, Integer.MAX_VALUE); // NON-NLS

  private static final String ACCEPT = "Accept"; // NON-NLS

  public StreamedSeries {
    Objects.requireNonNull(seriesUrl);
    Objects.requireNonNull(parameters);
  }

  /** How many instances of a series are here by their header only: they cannot be written. */
  public static int instancesOnServer(MediaSeries<?> series) {
    if (series == null) {
      return 0;
    }
    int count = 0;
    if (series instanceof DicomSeries dicomSeries && series.getTagValue(TAG) != null) {
      count =
          (int)
              dicomSeries.getAllDicomSpecialElement().stream()
                  .filter(e -> e.getMediaReader() instanceof DicomMediaIO io && io.isHeaderOnly())
                  .count();
    }
    // A video left on its server is an image of its series
    for (Object media : series.getMedias(null, null)) {
      if (media instanceof MediaElement element
          && element.getMediaReader() instanceof DicomMediaIO io
          && io.isHeaderOnly()) {
        count++;
      }
    }
    return count;
  }

  /**
   * Whether the thumbnail of the slide is here. The preview of the server is a tile of it, often
   * blank.
   */
  static boolean hasOwnPicture(MediaSeries<?> series) {
    return series.getTagValue(TAG) != null && series.size(null) > 0;
  }

  public String instanceUrl(String sopInstanceUID) {
    return seriesUrl + "/instances/" + sopInstanceUID; // NON-NLS
  }

  /** The address of the stream of a video instance: the content of its pixel data. */
  public String videoUrl(String sopInstanceUID) {
    return instanceUrl(sopInstanceUID) + "/rendered"; // NON-NLS
  }

  /** The media type of the stream of a video stored with this transfer syntax. */
  public static String videoType(String tsuid) {
    return switch (tsuid == null ? "" : tsuid) {
      case UID.MPEG2MPML, UID.MPEG2MPMLF, UID.MPEG2MPHL, UID.MPEG2MPHLF -> "video/mpeg"; // NON-NLS
      default -> "video/mp4"; // NON-NLS
    };
  }

  /** Whether the instances stored with this transfer syntax are videos. */
  public static boolean isVideoSyntax(String tsuid) {
    return tsuid != null
        && (tsuid.startsWith("1.2.840.10008.1.2.4.10") // NON-NLS MPEG-2, H.264, HEVC
            || tsuid.startsWith("1.2.840.10008.1.2.4.11")); // NON-NLS
  }

  /**
   * Asks the server with the credentials of the series, once more with a new token when it is
   * refused.
   *
   * @param accept the media types of the answer, in place of the ones of the retrieve
   * @return the answer, to close
   * @throws HttpStatusException when the server answers with an error status
   */
  public HttpStream get(String url, String accept) throws IOException {
    return get(url, accept, Map.of());
  }

  /**
   * Same as {@link #get(String, String)} with more headers, as the range of the bytes wanted.
   *
   * @param more headers added to the ones of the series
   */
  public HttpStream get(String url, String accept, Map<String, String> more) throws IOException {
    HttpStream response = send(url, accept, more);
    if (response.getResponseCode() == HttpURLConnection.HTTP_UNAUTHORIZED && authMethod != null) {
      close(response);
      authMethod.resetToken();
      authMethod.getToken();
      response = send(url, accept, more);
    }
    int code = response.getResponseCode();
    if (code >= HttpURLConnection.HTTP_BAD_REQUEST) {
      close(response);
      throw new HttpStatusException(code);
    }
    return response;
  }

  /**
   * Whether the server answers a range request on this address with the bytes asked for, and the
   * total length: what reading a stream by pieces needs.
   */
  public boolean answersRanges(String url, String accept) {
    try {
      HttpStream response = get(url, accept, Map.of("Range", "bytes=0-0")); // NON-NLS
      try {
        String range = response.getHeaderField("Content-Range"); // NON-NLS
        LOGGER.debug("Range request on {}: {} {}", url, response.getResponseCode(), range);
        return response.getResponseCode() == HttpURLConnection.HTTP_PARTIAL
            && range != null
            && !range.trim().endsWith("/*");
      } finally {
        close(response);
      }
    } catch (IOException e) {
      LOGGER.debug("Range request on {}", url, e);
      return false;
    }
  }

  private HttpStream send(String url, String accept, Map<String, String> more) throws IOException {
    Map<String, String> headers = new HashMap<>(parameters.headers());
    headers.keySet().removeIf(ACCEPT::equalsIgnoreCase);
    headers.put(ACCEPT, accept);
    headers.putAll(more);
    return HttpUtils.getHttpResponse(
        url, parameters.toBuilder().headers(headers).build(), authMethod);
  }

  private static void close(HttpStream response) throws IOException {
    try {
      response.close();
    } catch (IOException e) {
      throw e;
    } catch (Exception e) {
      throw new IOException(e);
    }
  }
}
