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

  public static final TagW TAG = new TagW("StreamedSeries", TagType.OBJECT); // NON-NLS

  private static final String ACCEPT = "Accept"; // NON-NLS

  public StreamedSeries {
    Objects.requireNonNull(seriesUrl);
    Objects.requireNonNull(parameters);
  }

  /** How many instances of a series are here by their header only: they cannot be written. */
  public static int instancesOnServer(MediaSeries<?> series) {
    if (series instanceof DicomSeries dicomSeries && series.getTagValue(TAG) != null) {
      return (int)
          dicomSeries.getAllDicomSpecialElement().stream()
              .filter(e -> e.getMediaReader() instanceof DicomMediaIO io && io.isHeaderOnly())
              .count();
    }
    return 0;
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

  /**
   * Asks the server with the credentials of the series, once more with a new token when it is
   * refused.
   *
   * @param accept the media types of the answer, in place of the ones of the retrieve
   * @return the answer, to close
   * @throws HttpStatusException when the server answers with an error status
   */
  public HttpStream get(String url, String accept) throws IOException {
    HttpStream response = send(url, accept);
    if (response.getResponseCode() == HttpURLConnection.HTTP_UNAUTHORIZED && authMethod != null) {
      close(response);
      authMethod.resetToken();
      authMethod.getToken();
      response = send(url, accept);
    }
    int code = response.getResponseCode();
    if (code >= HttpURLConnection.HTTP_BAD_REQUEST) {
      close(response);
      throw new HttpStatusException(code);
    }
    return response;
  }

  private HttpStream send(String url, String accept) throws IOException {
    Map<String, String> headers = new HashMap<>(parameters.headers());
    headers.keySet().removeIf(ACCEPT::equalsIgnoreCase);
    headers.put(ACCEPT, accept);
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
