/*
 * Copyright (c) 2021 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.net.auth;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.net.auth.OAuth2Service.Pkce;
import org.weasis.core.util.StringUtil;

/** OAuth2 authentication method with automatic token refresh and browser-based authorization. */
public class DefaultAuthMethod implements AuthMethod {
  private static final Logger LOGGER = LoggerFactory.getLogger(DefaultAuthMethod.class);

  private static final Duration POLLING_TIMEOUT = Duration.ofSeconds(60);
  private static final Duration POLLING_INTERVAL = Duration.ofSeconds(1);

  private static final String PARAM_ACCESS_TYPE = "access_type"; // NON-NLS
  private static final String PARAM_PROMPT = "prompt"; // NON-NLS
  private static final String PARAM_AUDIENCE = "audience"; // NON-NLS
  private static final String PARAM_AUD = "aud"; // NON-NLS
  private static final String PARAM_STATE = "state"; // NON-NLS
  private static final String VALUE_OFFLINE = "offline"; // NON-NLS
  private static final String VALUE_CONSENT = "consent"; // NON-NLS

  private final String uid;
  private final AuthProvider authProvider;
  private final AuthRegistration authRegistration;
  private volatile OAuth2Token token; // NOSONAR guarantees visibility of the reference
  private volatile String code;
  private boolean local;

  /**
   * Creates a new authentication method instance.
   *
   * @param uid unique identifier (generates random UUID if null/empty)
   * @param authProvider OAuth provider configuration
   * @param authRegistration OAuth registration details
   */
  public DefaultAuthMethod(
      String uid, AuthProvider authProvider, AuthRegistration authRegistration) {
    this.uid = StringUtil.hasText(uid) ? uid : UUID.randomUUID().toString();
    this.authProvider = Objects.requireNonNull(authProvider);
    this.authRegistration = Objects.requireNonNull(authRegistration);
  }

  @Override
  public String getName() {
    return authProvider.name();
  }

  @Override
  public String toString() {
    return authProvider.name();
  }

  @Override
  public String getCode() {
    return code;
  }

  public void setCode(String code) {
    this.code = code;
  }

  @Override
  public String getUid() {
    return uid;
  }

  @Override
  public boolean isLocal() {
    return local;
  }

  @Override
  public void setLocal(boolean local) {
    this.local = local;
  }

  @Override
  public AuthProvider getAuthProvider() {
    return authProvider;
  }

  @Override
  public AuthRegistration getAuthRegistration() {
    return authRegistration;
  }

  @Override
  public void resetToken() {
    this.token = null;
  }

  @Override
  public OAuth2Token getToken() {
    if (token != null) {
      return token;
    }
    if (authRegistration.isClientCredentialsGrant()) {
      requestClientCredentialsToken();
      return token;
    }
    if (StringUtil.hasText(code)) {
      refreshExistingToken();
    }
    if (token == null) {
      authenticate();
    }
    return token;
  }

  private void requestClientCredentialsToken() {
    var service = OAuth2ServiceFactory.getService(this);
    if (service == null) {
      return;
    }
    try {
      token = service.getClientCredentialsToken();
    } catch (Exception e) {
      token = null;
      LOGGER.error("Client-credentials token request failed", e);
    }
  }

  private void refreshExistingToken() {
    if (!StringUtil.hasText(code)) {
      return;
    }
    var service = OAuth2ServiceFactory.getService(this);
    if (service == null) {
      return;
    }
    try {
      this.token = service.refreshAccessToken(code);
    } catch (Exception e) {
      token = null;
      LOGGER.error("Cannot refresh existing token", e);
    }
  }

  private void authenticate() {
    AsyncCallbackServerHandler authServer = null;
    try {
      authServer = createCallbackHandler();
      authServer.start();
      token = performOAuthFlow(authServer);
      if (token == null) {
        throw new IllegalArgumentException("Authentication failed - unable to obtain access token");
      }
    } catch (IOException e) {
      LOGGER.error("Authentication server error", e);
    } finally {
      shutdownServer(authServer);
    }
  }

  private AsyncCallbackServerHandler createCallbackHandler() throws IOException {
    var service = OAuth2ServiceFactory.getService(this);
    if (service == null) {
      throw new IOException("Cannot build OAuth service for " + getName());
    }
    return new AsyncCallbackServerHandler(
        service.getCallbackPort(), new AcceptCompletionHandler(service));
  }

  private OAuth2Token performOAuthFlow(AsyncCallbackServerHandler server) {
    var service = server.getResponseHandler().service();
    try {
      var pkce = Pkce.generate();
      // The callback is accepted only with the state of this request (RFC 6749, section 10.12)
      var state = OAuth2Service.newState();
      server.getResponseHandler().expectState(state);
      openAuthorizationUrl(service, pkce, state);
      return waitForAuthorizationCode(server)
          .map(authCode -> exchangeAndRefresh(service, authCode, pkce))
          .orElse(null);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      LOGGER.error("Authentication flow interrupted", e);
      return null;
    } catch (Exception e) {
      LOGGER.error("OAuth flow failed", e);
      return null;
    }
  }

  private OAuth2Token exchangeAndRefresh(OAuth2Service service, String authCode, Pkce pkce) {
    try {
      var accessToken = service.exchangeAuthorizationCode(authCode, pkce);
      var refreshToken = accessToken.refreshToken();
      this.code = StringUtil.hasText(refreshToken) ? refreshToken : null;
      if (this.code == null) {
        LOGGER.info(
            "{} did not return a refresh_token; re-authentication will be required when the access token expires",
            getName());
      }
      return accessToken;
    } catch (Exception e) {
      LOGGER.error("Token exchange failed", e);
      return null;
    }
  }

  private void openAuthorizationUrl(OAuth2Service service, Pkce pkce, String state)
      throws IOException {
    var params = createAuthParams();
    if (state != null) {
      params.put(PARAM_STATE, state);
    }
    var authorizationUrl = service.buildAuthorizationUrl(params, pkce);
    GuiUtils.openInDefaultBrowser(null, URI.create(authorizationUrl).toURL());
  }

  /**
   * The audience goes out as {@code audience}, the name several identity providers read, and, when
   * it is the address of a resource server, as {@code aud} too: the name SMART App Launch requires
   * for the base address of the FHIR server. A provider ignores the name it does not know (RFC
   * 6749, section 3.1).
   */
  private Map<String, String> createAuthParams() {
    var params = new LinkedHashMap<String, String>();
    params.put(PARAM_ACCESS_TYPE, VALUE_OFFLINE);
    params.put(PARAM_PROMPT, VALUE_CONSENT);
    var audience = authRegistration.audience();
    if (StringUtil.hasText(audience)) {
      params.put(PARAM_AUDIENCE, audience);
      var lower = audience.toLowerCase(Locale.ROOT);
      if (lower.startsWith("https://") || lower.startsWith("http://")) { // NON-NLS
        params.put(PARAM_AUD, audience);
      }
    }
    return params;
  }

  private static Optional<String> waitForAuthorizationCode(AsyncCallbackServerHandler server)
      throws InterruptedException {
    long deadline = System.nanoTime() + POLLING_TIMEOUT.toNanos();
    var handler = server.getResponseHandler();
    while (System.nanoTime() < deadline) {
      var authCode = handler.code();
      if (authCode.isPresent()) {
        return authCode;
      }
      Thread.sleep(POLLING_INTERVAL.toMillis());
    }
    LOGGER.warn(
        "Timeout waiting for authorization code after {} seconds", POLLING_TIMEOUT.toSeconds());
    return Optional.empty();
  }

  private static void shutdownServer(AsyncCallbackServerHandler server) {
    if (server != null) {
      try {
        server.close();
      } catch (Exception e) {
        LOGGER.debug("Error shutting down auth server", e);
      }
    }
  }
}
