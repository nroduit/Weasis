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

import jakarta.json.JsonObject;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.weasis.core.api.net.HttpUtils;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.net.auth.OAuth2Token;

/**
 * The wire of a FHIRcast hub (STU2 and STU3, WebSocket channel): subscription, context change
 * request and the channel. The hub is the one of the configuration; the channel it answers must be
 * on the same host, and encrypted when the hub is.
 */
class CastHub {

  /** The lease asked for; the hub may shorten it. */
  static final int LEASE_SECONDS = 3600;

  private static final Duration TIMEOUT = Duration.ofSeconds(20);
  private static final Pattern CHANNEL = Pattern.compile("wss?://[^\\s\"'}]+"); // NON-NLS

  private final String hubUrl;
  private final String topic;
  private final AuthMethod auth;
  private final HttpClient client;

  CastHub(String hubUrl, String topic, AuthMethod auth) {
    this.hubUrl = hubUrl;
    this.topic = topic;
    this.auth = auth;
    this.client =
        HttpUtils.buildHttpClient(
            Duration.ofSeconds(10), HttpClient.Redirect.NEVER, ProxySelector.getDefault());
  }

  String topic() {
    return topic;
  }

  String host() {
    return Urls.host(hubUrl);
  }

  /**
   * Subscribes to the events, or renews the subscription of a channel.
   *
   * @param channel the channel to renew, null for a new subscription
   * @return the address of the channel
   */
  String subscribe(String events, String channel) throws IOException, InterruptedException {
    String form =
        "hub.channel.type=websocket&hub.mode=subscribe&hub.topic=" // NON-NLS
            + encode(topic)
            + "&hub.events=" // NON-NLS
            + encode(events)
            + "&hub.lease_seconds=" // NON-NLS
            + LEASE_SECONDS
            + (channel == null ? "" : "&hub.channel.endpoint=" + encode(channel)); // NON-NLS
    HttpResponse<String> response = post("application/x-www-form-urlencoded", form); // NON-NLS
    if (response.statusCode() / 100 != 2) {
      throw new IOException("The FHIRcast hub refused the subscription: " + response.statusCode());
    }
    Optional<String> answered = channelOf(response.body());
    if (answered.isEmpty() && channel != null) {
      return channel;
    }
    return checkChannel(
        answered.orElseThrow(() -> new IOException("The FHIRcast hub named no channel")));
  }

  /** Ends the subscription of a channel. */
  void unsubscribe(String channel) throws IOException, InterruptedException {
    post(
        "application/x-www-form-urlencoded", // NON-NLS
        "hub.channel.type=websocket&hub.mode=unsubscribe&hub.topic=" // NON-NLS
            + encode(topic)
            + "&hub.channel.endpoint=" // NON-NLS
            + encode(channel));
  }

  /** Requests a context change. */
  void publish(JsonObject notification) throws IOException, InterruptedException {
    HttpResponse<String> response = post("application/json", notification.toString()); // NON-NLS
    if (response.statusCode() / 100 != 2) {
      throw new IOException("The FHIRcast hub refused the event: " + response.statusCode());
    }
  }

  CompletableFuture<WebSocket> connect(String channel, WebSocket.Listener listener) {
    return client
        .newWebSocketBuilder()
        .connectTimeout(TIMEOUT)
        .buildAsync(URI.create(channel), listener);
  }

  /**
   * The channel of a subscription answer. Read by pattern: the example of the STU2 text is not
   * valid JSON (the address is not quoted) and some hubs copied it.
   */
  static Optional<String> channelOf(String body) {
    if (body == null) {
      return Optional.empty();
    }
    Matcher matcher = CHANNEL.matcher(body);
    return matcher.find() ? Optional.of(matcher.group()) : Optional.empty();
  }

  /** Refuses a channel on another host than the hub, or in clear when the hub is encrypted. */
  String checkChannel(String channel) throws IOException {
    URI uri = Urls.parse(channel).orElseThrow(() -> new IOException("Invalid FHIRcast channel"));
    boolean secureHub = hubUrl.regionMatches(true, 0, "https:", 0, 6); // NON-NLS
    if (!Urls.isScheme(
            uri, secureHub ? new String[] {"wss"} : new String[] {"ws", "wss"}) // NON-NLS
        || !host().equals(Urls.host(channel))) {
      throw new IOException("The FHIRcast channel is not on the configured hub");
    }
    return channel;
  }

  private HttpResponse<String> post(String contentType, String body)
      throws IOException, InterruptedException {
    HttpResponse<String> response = send(contentType, body);
    if (response.statusCode() == 401 && auth != null) {
      auth.resetToken();
      response = send(contentType, body);
    }
    return response;
  }

  private HttpResponse<String> send(String contentType, String body)
      throws IOException, InterruptedException {
    HttpRequest.Builder request =
        HttpUtils.newRequest(URI.create(hubUrl))
            .timeout(TIMEOUT)
            .header("Content-Type", contentType) // NON-NLS
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
    if (auth != null) {
      OAuth2Token token = auth.getToken();
      if (token == null || token.accessToken() == null || token.accessToken().isEmpty()) {
        throw new IOException("No access token for the FHIRcast hub (authentication failed)");
      }
      request.header("Authorization", "Bearer " + token.accessToken()); // NON-NLS
    }
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
