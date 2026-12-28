/*
 * Copyright (c) 2024 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.net;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ProxySelector;
import java.net.SocketException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.net.auth.JavaNetHttpClient;
import org.weasis.core.api.net.auth.OAuth2ServiceFactory;
import org.weasis.core.util.StreamIOException;

/** HTTP operations utility with OAuth2 authentication support. */
public final class HttpUtils {

  private static final Logger LOGGER = LoggerFactory.getLogger(HttpUtils.class);

  // Use a shared client to enable connection pooling (Keep-Alive) and avoid handshake overhead
  private static final HttpClient SHARED_CLIENT = buildHttpClient();

  // Shared executor for authenticated requests (multipart support, stall-guarded bodies)
  private static final JavaNetHttpClient AUTH_CLIENT = new JavaNetHttpClient();

  private HttpUtils() {}

  public static <S> HttpResponse<S> getHttpConnection(
      URL url, URLParameters urlParameters, HttpResponse.BodyHandler<S> bodyHandler)
      throws IOException {
    return createHttpRequest(SHARED_CLIENT, url.toString(), urlParameters, bodyHandler);
  }

  public static <S> HttpResponse<S> getHttpConnection(
      HttpClient client,
      URL url,
      URLParameters urlParameters,
      HttpResponse.BodyHandler<S> bodyHandler)
      throws IOException {
    return createHttpRequest(client, url.toString(), urlParameters, bodyHandler);
  }

  public static HttpClient getDefaulttHttpClient() {
    return SHARED_CLIENT;
  }

  public static HttpClient buildHttpClient() {
    return buildHttpClient(Duration.ofMillis(NetworkUtil.getUrlConnectionTimeout()));
  }

  public static HttpClient buildHttpClient(Duration timeout) {
    return buildHttpClient(timeout, HttpClient.Redirect.NORMAL, ProxySelector.getDefault());
  }

  public static HttpClient buildHttpClient(
      Duration timeout, HttpClient.Redirect redirect, ProxySelector proxySelector) {
    return HttpClient.newBuilder()
        .connectTimeout(timeout)
        .followRedirects(redirect)
        .proxy(proxySelector)
        .build();
  }

  /**
   * A request builder for an address. Over clear-text HTTP the request stays in HTTP/1.1: the
   * client would otherwise offer an upgrade to HTTP/2 in its headers, which some servers answer
   * with an error instead of ignoring it. Over TLS the version is negotiated as usual.
   */
  public static HttpRequest.Builder newRequest(URI uri) {
    var builder = HttpRequest.newBuilder(uri);
    if ("http".equalsIgnoreCase(uri.getScheme())) { // NON-NLS
      builder.version(HttpClient.Version.HTTP_1_1);
    }
    return builder;
  }

  public static HttpStream getHttpResponse(
      String url, URLParameters urlParameters, AuthMethod authMethod) throws IOException {
    return getHttpResponse(SHARED_CLIENT, url, urlParameters, authMethod, null);
  }

  public static HttpStream getHttpResponse(
      HttpClient client, String url, URLParameters urlParameters, AuthMethod authMethod)
      throws IOException {
    return getHttpResponse(client, url, urlParameters, authMethod, null);
  }

  public static HttpStream getHttpResponse(
      String url, URLParameters urlParameters, AuthMethod authMethod, WebRequest authRequest)
      throws IOException {
    return getHttpResponse(SHARED_CLIENT, url, urlParameters, authMethod, authRequest);
  }

  public static HttpStream getHttpResponse(
      HttpClient client,
      String url,
      URLParameters urlParameters,
      AuthMethod authMethod,
      WebRequest authRequest)
      throws IOException {
    if (isNoAuthRequired(authMethod)) {
      MultipartBody multipart = authRequest == null ? null : authRequest.getMultipartBody();
      if (multipart != null) {
        return sendMultipartRequest(client, url, urlParameters, multipart);
      }
      var response =
          createHttpRequest(client, url, urlParameters, HttpResponse.BodyHandlers.ofInputStream());
      return new HttpResponseStream(response, urlParameters.inactivityTimeoutMillis());
    }
    var request =
        Objects.requireNonNullElseGet(
            authRequest,
            () ->
                new WebRequest(
                    urlParameters.httpPost() ? WebRequest.Method.POST : WebRequest.Method.GET,
                    url));
    return executeAuthenticatedRequest(request, urlParameters, authMethod);
  }

  public static HttpResponseStream executeAuthenticatedRequest(
      WebRequest request, URLParameters urlParameters, AuthMethod authMethod) throws IOException {
    applyHeaders(urlParameters.headers(), request::addHeader);
    var token = authMethod == null ? null : authMethod.getToken();
    if (token == null) {
      throw new IOException("Cannot get an access token with " + authMethod);
    }
    request.addHeader("Authorization", "Bearer " + token.accessToken()); // NON-NLS
    return AUTH_CLIENT.execute(request);
  }

  static boolean isNoAuthRequired(AuthMethod authMethod) {
    return authMethod == null || OAuth2ServiceFactory.NO_AUTH.equals(authMethod);
  }

  private static HttpStream sendMultipartRequest(
      HttpClient client, String url, URLParameters urlParameters, MultipartBody multipart)
      throws IOException {
    var builder = newRequest(URI.create(url));
    applyHeaders(urlParameters.headers(), builder::header);
    var stallGuard =
        new RequestStallGuard(
            urlParameters.inactivityTimeoutMillis(), urlParameters.responseTimeoutMillis());
    JavaNetHttpClient.applyMultipart(builder, multipart, stallGuard);
    var response =
        send(client, builder.build(), HttpResponse.BodyHandlers.ofInputStream(), stallGuard);
    return new HttpResponseStream(response, urlParameters.inactivityTimeoutMillis());
  }

  private static <S> HttpResponse<S> createHttpRequest(
      HttpClient client,
      String url,
      URLParameters urlParameters,
      HttpResponse.BodyHandler<S> bodyHandler)
      throws IOException {
    var requestBuilder = newRequest(URI.create(url));

    applyHeaders(urlParameters.headers(), requestBuilder::header);

    boolean post = urlParameters.httpPost();
    var request =
        post
            ? requestBuilder.POST(HttpRequest.BodyPublishers.noBody()).build()
            : requestBuilder.GET().build();

    var response =
        sendWithStaleConnectionRetry(
            client,
            request,
            bodyHandler,
            urlParameters.inactivityTimeoutMillis(),
            urlParameters.responseTimeoutMillis());
    // POST responses (e.g. STOW-RS 202/409) carry meaningful non-200 codes the caller inspects.
    if (!post) {
      validateResponseStatus(response.statusCode());
    }
    return response;
  }

  /**
   * Bounds the exchange by time without progress rather than by total duration. The request body
   * keeps the clock alive while it is being uploaded; once it is sent, the wait for the response
   * headers runs on the separate response budget, which server think-time on a large WADO-RS
   * retrieve legitimately consumes. The response body is guarded separately by {@link
   * StallGuardInputStream}. Buffering body handlers complete only once the body has been read, so
   * for those small control-plane responses the response budget also covers the download.
   */
  private static <S> HttpResponse<S> send(
      HttpClient client,
      HttpRequest request,
      HttpResponse.BodyHandler<S> bodyHandler,
      RequestStallGuard stallGuard)
      throws IOException {
    var future = stallGuard.guard(client.sendAsync(request, bodyHandler));
    try {
      return future.get();
    } catch (InterruptedException e) {
      future.cancel(true);
      Thread.currentThread().interrupt();
      throw new StreamIOException("Request interrupted", e);
    } catch (ExecutionException e) {
      var cause = e.getCause();
      throw cause instanceof IOException io ? io : new StreamIOException("Request failed", cause);
    }
  }

  private static final int STALE_RETRY_ATTEMPTS = 3;
  private static final long STALE_RETRY_BACKOFF_MS = 50;

  /**
   * Sends a request with retries when the failure looks like a stale pooled connection (server
   * closed idle keep-alive sockets; client sends and gets {@code Connection reset} surfaced as
   * {@code "HTTP/1.1 header parser received no bytes"}). Each failed attempt evicts one stale
   * connection from the JDK HttpClient pool, so a small retry budget drains a batch of timed-out
   * sockets. RFC 7230 §6.3.1 explicitly permits retrying idempotent requests on premature close.
   * POST is not retried.
   */
  private static <S> HttpResponse<S> sendWithStaleConnectionRetry(
      HttpClient client,
      HttpRequest request,
      HttpResponse.BodyHandler<S> bodyHandler,
      int inactivityTimeoutMillis,
      int responseTimeoutMillis)
      throws IOException {
    IOException last = null;
    for (int attempt = 0; attempt <= STALE_RETRY_ATTEMPTS; attempt++) {
      try {
        return send(
            client,
            request,
            bodyHandler,
            new RequestStallGuard(inactivityTimeoutMillis, responseTimeoutMillis));
      } catch (IOException e) {
        last = e;
        if (!isIdempotent(request) || !isStaleConnectionFailure(e)) {
          throw e;
        }
        if (attempt == STALE_RETRY_ATTEMPTS) {
          LOGGER.error(
              "Stale connection retries exhausted ({} attempts) for {}",
              STALE_RETRY_ATTEMPTS,
              request.uri());
          throw e;
        }
        LOGGER.warn(
            "Stale pooled connection detected for {} (attempt {}/{}, {})",
            request.uri(),
            attempt + 1,
            STALE_RETRY_ATTEMPTS,
            e.getMessage());
        sleepQuietly(STALE_RETRY_BACKOFF_MS * (attempt + 1));
      }
    }
    throw last; // unreachable, loop above always throws or returns
  }

  private static void sleepQuietly(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException ie) {
      Thread.currentThread().interrupt();
    }
  }

  static boolean isIdempotent(HttpRequest request) {
    var method = request.method();
    return "GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method);
  }

  static boolean isStaleConnectionFailure(Throwable t) {
    for (Throwable cur = t; cur != null; cur = cur.getCause()) {
      if (cur instanceof SocketException
          && containsIgnoreCase(cur.getMessage(), "connection reset")) {
        return true;
      }
      if (containsIgnoreCase(cur.getMessage(), "header parser received no bytes")) {
        return true;
      }
    }
    return false;
  }

  private static boolean containsIgnoreCase(String haystack, String needle) {
    return haystack != null && haystack.toLowerCase().contains(needle.toLowerCase());
  }

  /**
   * Applies user-supplied headers followed by the standard application headers (skipping nulls).
   */
  static void applyHeaders(Map<String, String> headers, HeaderSetter setter) {
    headers.forEach((k, v) -> setIfPresent(setter, k, v));
    setIfPresent(setter, "User-Agent", AppProperties.WEASIS_USER_AGENT);
    setIfPresent(setter, "Weasis-User", AppProperties.WEASIS_USER);
  }

  private static void setIfPresent(HeaderSetter setter, String name, String value) {
    if (value != null) {
      setter.set(name, encodeHeaderValue(value));
    }
  }

  /**
   * Returns an ASCII-only header value. java.net.http rejects characters above U+00FF and sends
   * Latin-1 ones as '?', so a non-ASCII value (e.g. an OS user name) is percent-encoded as UTF-8.
   * Pure ASCII values are returned unchanged.
   */
  static String encodeHeaderValue(String value) {
    if (value.chars().allMatch(c -> c < 0x80)) {
      return value;
    }
    HexFormat hex = HexFormat.of().withUpperCase();
    StringBuilder sb = new StringBuilder(value.length() * 3);
    for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
      if (b > 0x20 && b < 0x7F && b != '%') {
        sb.append((char) b);
      } else {
        sb.append('%').append(hex.toHexDigits(b));
      }
    }
    return sb.toString();
  }

  @FunctionalInterface
  interface HeaderSetter {
    void set(String name, String value);
  }

  private static void validateResponseStatus(int statusCode) throws IOException {
    // 206 is the answer to a request for a range of bytes
    if (statusCode != HttpURLConnection.HTTP_OK && statusCode != HttpURLConnection.HTTP_PARTIAL) {
      throw new HttpStatusException(statusCode);
    }
  }
}
