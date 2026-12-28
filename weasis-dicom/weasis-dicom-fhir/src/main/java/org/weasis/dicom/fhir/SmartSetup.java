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
import java.util.ArrayList;
import java.util.List;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.net.auth.AuthProvider;
import org.weasis.core.api.net.auth.AuthRegistration;
import org.weasis.core.api.net.auth.DefaultAuthMethod;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.util.StringUtil;

/**
 * SMART App Launch for a FHIR server: what the server publishes at {@code
 * .well-known/smart-configuration}, and the authentication method of a standalone launch built from
 * it. The viewer is a public client: authorization code with PKCE, no secret.
 */
final class SmartSetup {

  static final String WELL_KNOWN = ".well-known/smart-configuration"; // NON-NLS

  /** The resources the viewer reads. */
  private static final List<String> RESOURCES = List.of("Patient", "ImagingStudy", "Endpoint");

  private SmartSetup() {}

  /**
   * The configuration a server publishes.
   *
   * @param authorization where the user signs in
   * @param token where the code is exchanged
   * @param revocation where a token is revoked, null when the server has none
   * @param capabilities the capabilities the server lists
   * @param scopes the scopes the server lists, empty when it lists none
   * @param pkce whether the S256 code challenge is supported
   */
  record Configuration(
      String authorization,
      String token,
      String revocation,
      List<String> capabilities,
      List<String> scopes,
      boolean pkce) {

    static Configuration of(JsonObject json) {
      return new Configuration(
          json.getString("authorization_endpoint", null), // NON-NLS
          json.getString("token_endpoint", null), // NON-NLS
          json.getString("revocation_endpoint", null), // NON-NLS
          JsonUtil.getStringList(json, "capabilities"), // NON-NLS
          JsonUtil.getStringList(json, "scopes_supported"), // NON-NLS
          JsonUtil.getStringList(json, "code_challenge_methods_supported") // NON-NLS
              .contains("S256")); // NON-NLS
    }

    boolean has(String capability) {
      return capabilities.contains(capability);
    }

    /** Whether a standalone launch can be set up: both endpoints are http or https addresses. */
    boolean usable() {
      return Urls.isHttp(authorization) && Urls.isHttp(token);
    }
  }

  /** Reads the configuration of a server; the request carries no token. */
  static Configuration read(FhirClient client) throws IOException, InterruptedException {
    return Configuration.of(client.get(WELL_KNOWN));
  }

  /**
   * The scopes of a standalone launch: reading patients, imaging studies and endpoints as the
   * signed-in user, in the syntax the server supports, plus the sign-in and offline scopes it
   * offers.
   */
  static String scope(Configuration configuration) {
    List<String> scopes = new ArrayList<>();
    if (configuration.has("sso-openid-connect")) { // NON-NLS
      scopes.add("openid"); // NON-NLS
      scopes.add("fhirUser"); // NON-NLS
    }
    if (configuration.has("permission-offline")) { // NON-NLS
      scopes.add("offline_access"); // NON-NLS
    }
    // SMART 2 names the read and search interactions "rs"; SMART 1 names them "read"
    boolean v1 = configuration.has("permission-v1") && !configuration.has("permission-v2");
    for (String resource : RESOURCES) {
      scopes.add("user/" + resource + (v1 ? ".read" : ".rs")); // NON-NLS
    }
    return String.join(" ", scopes);
  }

  /**
   * The authentication method of a standalone launch on a server.
   *
   * @param name the name of the method in the preferences
   * @param baseUrl the base URL of the FHIR server, sent as the audience
   * @param clientId the id the authorization server knows this application by
   * @throws IOException when the configuration does not allow a standalone launch
   */
  static AuthMethod method(
      String name, String baseUrl, String clientId, Configuration configuration)
      throws IOException {
    if (!StringUtil.hasText(clientId)) {
      throw new IOException("A client id is required");
    }
    if (!configuration.usable()) {
      throw new IOException("The server publishes no authorization and token endpoints");
    }
    if (!configuration.pkce()) {
      throw new IOException("The server does not support PKCE (S256), required for this client");
    }
    AuthProvider provider =
        new AuthProvider(
            name,
            configuration.authorization(),
            configuration.token(),
            Urls.isHttp(configuration.revocation()) ? configuration.revocation() : null,
            configuration.has("sso-openid-connect")); // NON-NLS
    AuthRegistration registration =
        new AuthRegistration(
            clientId.trim(), null, scope(configuration), baseUrl, null, AuthRegistration.CODE);
    DefaultAuthMethod method = new DefaultAuthMethod(null, provider, registration);
    method.setLocal(true);
    return method;
  }
}
