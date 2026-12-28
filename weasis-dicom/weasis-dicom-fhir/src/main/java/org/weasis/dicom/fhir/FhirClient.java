/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.fhir;

import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import org.weasis.core.api.net.HttpUtils;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.net.auth.OAuth2Token;
import org.weasis.core.api.util.JsonUtil;

/**
 * Reads JSON from one FHIR server. Every request stays under the base URL of the server and no
 * redirect is followed, so the token of the user is only sent to the configured address.
 */
class FhirClient {

  /** A search answer larger than this is refused rather than read. */
  static final int MAX_BODY_BYTES = 8 * 1024 * 1024;

  private static final Duration TIMEOUT = Duration.ofSeconds(30);

  private final String baseUrl;
  private final AuthMethod auth;
  private final HttpClient client;

  FhirClient(String baseUrl, AuthMethod auth) {
    this.baseUrl = baseUrl;
    this.auth = auth;
    this.client =
        HttpUtils.buildHttpClient(
            Duration.ofSeconds(10), HttpClient.Redirect.NEVER, ProxySelector.getDefault());
  }

  String baseUrl() {
    return baseUrl;
  }

  /**
   * The path of a reference on this server: a relative one ({@code Endpoint/7}), or an absolute one
   * under the base URL; empty for a contained one ({@code #id}) and for another server.
   */
  Optional<String> localPath(String reference) {
    if (reference == null || reference.isBlank() || reference.startsWith("#")) {
      return Optional.empty();
    }
    if (reference.contains("://")) {
      return Urls.isUnder(baseUrl, reference) && reference.length() > baseUrl.length()
          ? Optional.of(reference.substring(baseUrl.length() + 1))
          : Optional.empty();
    }
    return reference.startsWith("/") || reference.contains("..")
        ? Optional.empty()
        : Optional.of(reference);
  }

  /** Reads the JSON object at a path below the base URL. */
  JsonObject get(String path) throws IOException, InterruptedException {
    HttpResponse<InputStream> response = send(path, token());
    if (response.statusCode() == 401 && auth != null) {
      response.body().close();
      auth.resetToken();
      response = send(path, token());
    }
    try (InputStream body = response.body()) {
      if (response.statusCode() != 200) {
        throw new IOException(
            "The FHIR server answered " + response.statusCode() + " to " + pathOnly(path));
      }
      byte[] bytes = body.readNBytes(MAX_BODY_BYTES + 1);
      if (bytes.length > MAX_BODY_BYTES) {
        throw new IOException("The answer of the FHIR server is too large: " + pathOnly(path));
      }
      try (JsonReader reader = JsonUtil.createReader(new ByteArrayInputStream(bytes))) {
        return reader.readObject();
      } catch (JsonException | IllegalStateException e) {
        throw new IOException("The answer of the FHIR server is not a JSON object", e);
      }
    }
  }

  private HttpResponse<InputStream> send(String path, String token)
      throws IOException, InterruptedException {
    HttpRequest.Builder request =
        HttpUtils.newRequest(URI.create(baseUrl + "/" + path))
            .timeout(TIMEOUT)
            .header("Accept", "application/fhir+json, application/json") // NON-NLS
            .GET();
    if (token != null) {
      request.header("Authorization", "Bearer " + token); // NON-NLS
    }
    return client.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
  }

  /** The access token of the authentication method, null for an open server. */
  String token() throws IOException {
    if (auth == null) {
      return null;
    }
    OAuth2Token token = auth.getToken();
    if (token == null || token.accessToken() == null || token.accessToken().isEmpty()) {
      throw new IOException("No access token for the FHIR server (authentication failed)");
    }
    return token.accessToken();
  }

  void resetToken() {
    if (auth != null) {
      auth.resetToken();
    }
  }

  /** The path without its query, which may hold a patient identifier. */
  private static String pathOnly(String path) {
    int query = path.indexOf('?');
    return query < 0 ? path : path.substring(0, query);
  }
}
