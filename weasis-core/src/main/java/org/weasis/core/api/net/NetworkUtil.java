/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.net;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.util.StreamIOException;
import org.weasis.core.util.StringUtil;

/** Network operations utility for HTTP connections, redirects, and URL handling. */
public final class NetworkUtil {
  private static final Logger LOGGER = LoggerFactory.getLogger(NetworkUtil.class);

  private static final int MAX_REDIRECTS = 20;

  /** The headers that tell nothing about the user, sent to any server a redirect leads to. */
  private static final Set<String> NEUTRAL_HEADERS =
      Set.of("accept", "accept-encoding", "accept-language", "range", "user-agent"); // NON-NLS

  private static final String HTTP_SCHEME_PREFIX = "http";
  private static final String HEADER_LOCATION = "Location";
  private static final String HEADER_COOKIE = "Cookie";
  private static final String HEADER_SET_COOKIE = "Set-Cookie";

  private static final Set<Integer> REDIRECT_CODES =
      Set.of(
          HttpURLConnection.HTTP_MOVED_TEMP,
          HttpURLConnection.HTTP_MOVED_PERM,
          HttpURLConnection.HTTP_SEE_OTHER,
          307,
          308);

  private NetworkUtil() {}

  public static int getUrlConnectTimeoutMillis() {
    return StringUtil.getInt(System.getProperty("UrlConnectionTimeout"), 5000);
  }

  /**
   * Budget for time without progress, not for the total transfer. The {@code UrlReadTimeout}
   * property keeps its name for backward compatibility.
   */
  public static int getUrlInactivityTimeoutMillis() {
    return StringUtil.getInt(System.getProperty("UrlReadTimeout"), 15000);
  }

  /**
   * Budget for the wait between the request being sent and the response headers arriving. Server
   * think-time is not a stall: assembling a WADO-RS bulk retrieve of a large series legitimately
   * takes minutes before the first byte, so this is far more generous than {@link
   * #getUrlInactivityTimeoutMillis()}. Set {@code UrlResponseTimeout} to 0 to wait indefinitely.
   */
  public static int getUrlResponseTimeoutMillis() {
    return StringUtil.getInt(System.getProperty("UrlResponseTimeout"), 300000);
  }

  /**
   * @deprecated renamed to {@link #getUrlConnectTimeoutMillis()}
   */
  @Deprecated(since = "4.7.3")
  public static int getUrlConnectionTimeout() {
    return getUrlConnectTimeoutMillis();
  }

  /**
   * @deprecated renamed to {@link #getUrlInactivityTimeoutMillis()}
   */
  @Deprecated(since = "4.7.3")
  public static int getUrlReadTimeout() {
    return getUrlInactivityTimeoutMillis();
  }

  public static URI getURI(String pathOrUri) {
    if (!pathOrUri.startsWith(HTTP_SCHEME_PREFIX)) {
      var fileUri = tryCreateFileUri(pathOrUri);
      if (fileUri != null) {
        return fileUri;
      }
    }
    return URI.create(pathOrUri);
  }

  private static URI tryCreateFileUri(String pathOrUri) {
    try {
      var path = Path.of(pathOrUri);
      return Files.isReadable(path) ? path.toUri() : null;
    } catch (Exception e) {
      LOGGER.debug("Failed to create file URI for path: {}", pathOrUri, e);
      return null;
    }
  }

  public static HttpStream getHttpResponse(
      String url, URLParameters urlParameters, AuthMethod authMethod) throws IOException {
    return getHttpResponse(url, urlParameters, authMethod, null);
  }

  public static HttpStream getHttpResponse(
      String url, URLParameters urlParameters, AuthMethod authMethod, WebRequest authRequest)
      throws IOException {
    if (HttpUtils.isNoAuthRequired(authMethod)) {
      return prepareConnection(URI.create(url).toURL().openConnection(), urlParameters);
    }
    var request =
        Objects.requireNonNullElseGet(
            authRequest,
            () ->
                new WebRequest(
                    urlParameters.httpPost() ? WebRequest.Method.POST : WebRequest.Method.GET,
                    url));
    return HttpUtils.executeAuthenticatedRequest(request, urlParameters, authMethod);
  }

  public static ClosableURLConnection getUrlConnection(String url, URLParameters urlParameters)
      throws IOException {
    return prepareConnection(URI.create(url).toURL().openConnection(), urlParameters);
  }

  public static ClosableURLConnection getUrlConnection(URL url, URLParameters urlParameters)
      throws IOException {
    return prepareConnection(url.openConnection(), urlParameters);
  }

  private static ClosableURLConnection prepareConnection(
      URLConnection urlConnection, URLParameters urlParameters) throws StreamIOException {
    HttpUtils.applyHeaders(urlParameters.headers(), urlConnection::setRequestProperty);
    configureConnection(urlConnection, urlParameters);

    if (urlConnection instanceof HttpURLConnection httpConn) {
      return handleHttpConnection(httpConn, urlParameters);
    }
    return new ClosableURLConnection(urlConnection);
  }

  private static void configureConnection(URLConnection connection, URLParameters parameters) {
    connection.setConnectTimeout(parameters.connectTimeoutMillis());
    // SO_TIMEOUT: the JDK already applies this per read, so it is an inactivity budget here too.
    connection.setReadTimeout(parameters.inactivityTimeoutMillis());
    connection.setAllowUserInteraction(parameters.allowUserInteraction());
    connection.setUseCaches(parameters.useCaches());
    connection.setIfModifiedSince(parameters.ifModifiedSince());
    connection.setDoInput(true);
    connection.setDoOutput(parameters.httpPost());
  }

  private static ClosableURLConnection handleHttpConnection(
      HttpURLConnection httpConn, URLParameters parameters) throws StreamIOException {
    try {
      if (parameters.httpPost()) {
        httpConn.setRequestMethod("POST");
        return new ClosableURLConnection(httpConn);
      }
      // Followed by readResponse, which keeps the headers of the request for their server
      httpConn.setInstanceFollowRedirects(false);
      return new ClosableURLConnection(readResponse(httpConn, parameters.headers()));
    } catch (IOException e) {
      throw e instanceof StreamIOException s ? s : new StreamIOException(e);
    }
  }

  public static URLConnection readResponse(
      HttpURLConnection httpConnection, Map<String, String> headers) throws IOException {
    int responseCode = httpConnection.getResponseCode();

    if (isSuccessResponse(responseCode)) {
      return httpConnection;
    }
    if (REDIRECT_CODES.contains(responseCode)) {
      URLConnection target = applyRedirectionStream(httpConnection, headers);
      if (target instanceof HttpURLConnection http && !isSuccessResponse(http.getResponseCode())) {
        throw errorResponse(http);
      }
      return target;
    }
    throw errorResponse(httpConnection);
  }

  private static StreamIOException errorResponse(HttpURLConnection connection) throws IOException {
    logErrorResponse(connection, connection.getResponseCode());
    return new StreamIOException(connection.getResponseMessage());
  }

  private static boolean isSuccessResponse(int code) {
    return code >= HttpURLConnection.HTTP_OK && code < HttpURLConnection.HTTP_MULT_CHOICE;
  }

  public static String read(URLConnection urlConnection) throws IOException {
    urlConnection.connect();
    try (var inputStream = urlConnection.getInputStream()) {
      return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  /**
   * Follows the redirects of a response. The headers of the request, which can hold credentials,
   * and the cookies are sent only to the server of the request; another server gets the neutral
   * headers.
   */
  public static URLConnection applyRedirectionStream(
      URLConnection urlConnection, Map<String, String> headers) throws IOException {
    var connection = urlConnection;
    boolean sameServer = true;
    var redirectUrl = connection.getHeaderField(HEADER_LOCATION);

    for (int i = 0; i < MAX_REDIRECTS && redirectUrl != null; i++) {
      var target = resolveRedirect(connection.getURL(), redirectUrl);
      sameServer = sameServer && isSameServer(connection.getURL(), target);
      connection = followRedirect(connection, target, headers, sameServer);
      redirectUrl = connection.getHeaderField(HEADER_LOCATION);
    }
    return connection;
  }

  private static URLConnection followRedirect(
      URLConnection current, URL target, Map<String, String> headers, boolean sameServer)
      throws IOException {
    var cookies = sameServer ? current.getHeaderField(HEADER_SET_COOKIE) : null;

    if (current instanceof HttpURLConnection httpConn) {
      httpConn.disconnect();
    }

    var newConnection = target.openConnection();
    newConnection.setConnectTimeout(current.getConnectTimeout());
    newConnection.setReadTimeout(current.getReadTimeout());
    newConnection.setUseCaches(current.getUseCaches());
    if (newConnection instanceof HttpURLConnection next) {
      next.setInstanceFollowRedirects(false);
    }
    if (cookies != null) {
      // Without its attributes (path, expiration), which are for the client
      newConnection.setRequestProperty(HEADER_COOKIE, cookies.split(";", 2)[0].strip());
    }
    if (headers != null) {
      headers.forEach(
          (name, value) -> {
            if (sameServer || NEUTRAL_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
              newConnection.addRequestProperty(name, value);
            }
          });
    }
    return newConnection;
  }

  /** The same scheme, host and port, or the move of a host from http to https on default ports. */
  static boolean isSameServer(URL a, URL b) {
    if (!a.getHost().equalsIgnoreCase(b.getHost())) {
      return false;
    }
    int portA = a.getPort() == -1 ? a.getDefaultPort() : a.getPort();
    int portB = b.getPort() == -1 ? b.getDefaultPort() : b.getPort();
    return a.getProtocol().equalsIgnoreCase(b.getProtocol())
        ? portA == portB
        : "https".equalsIgnoreCase(b.getProtocol()) && portA == 80 && portB == 443; // NON-NLS
  }

  /**
   * The target of a redirect, which the server chooses: only http(s), so that it cannot point to a
   * local file, and never from https down to http. A relative location is resolved.
   */
  static URL resolveRedirect(URL current, String location) throws StreamIOException {
    try {
      URI from = current.toURI();
      URI target = from.resolve(new URI(location));
      if (!URIUtils.isHttpURI(target)) {
        throw new StreamIOException("Redirect refused, not an http(s) location: " + target);
      }
      if (URIUtils.isProtocol(from, "https") && !URIUtils.isProtocol(target, "https")) {
        throw new StreamIOException("Redirect refused, from https to http: " + target);
      }
      return target.toURL();
    } catch (URISyntaxException | MalformedURLException | IllegalArgumentException e) {
      throw new StreamIOException("Invalid redirect location: " + location, e);
    }
  }

  public static boolean isValidUrlLikeUri(String uri) {
    try {
      var parsed = URI.create(uri);
      return parsed.getScheme() != null && parsed.getHost() != null;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private static void logErrorResponse(HttpURLConnection connection, int code) throws IOException {
    LOGGER.warn("HTTP Status {} - {}", code, connection.getResponseMessage());
    if (!LOGGER.isTraceEnabled()) {
      return;
    }
    try (InputStream errorStream = connection.getErrorStream()) {
      if (errorStream == null) {
        return;
      }
      var errorContent = new String(errorStream.readAllBytes(), StandardCharsets.UTF_8);
      if (StringUtil.hasText(errorContent)) {
        LOGGER.trace("HttpURLConnection ERROR, server response: {}", errorContent);
      }
    }
  }
}
