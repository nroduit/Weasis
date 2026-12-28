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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.net.auth.AuthRegistration;
import org.weasis.dicom.fhir.SmartSetup.Configuration;

class SmartSetupTest {

  private static final String BASE = "https://ehr.example.org/fhir";

  private static Configuration configuration(boolean pkce, String... capabilities) {
    return new Configuration(
        "https://ehr.example.org/auth",
        "https://ehr.example.org/token",
        null,
        List.of(capabilities),
        List.of(),
        pkce);
  }

  @Test
  void the_method_is_a_public_client_with_the_server_as_audience() throws IOException {
    Configuration smart =
        configuration(
            true,
            "launch-standalone",
            "client-public",
            "sso-openid-connect",
            "permission-offline",
            "permission-v2");

    AuthMethod method = SmartSetup.method("ehr", BASE, " weasis ", smart);

    assertAll(
        () -> assertEquals("ehr", method.getAuthProvider().name()),
        () ->
            assertEquals(
                "https://ehr.example.org/auth", method.getAuthProvider().authorizationUri()),
        () -> assertEquals("https://ehr.example.org/token", method.getAuthProvider().tokenUri()),
        () -> assertTrue(method.getAuthProvider().openId()),
        () -> assertEquals("weasis", method.getAuthRegistration().clientId()),
        () -> assertNull(method.getAuthRegistration().clientSecret(), "no secret"),
        () -> assertEquals(BASE, method.getAuthRegistration().audience()),
        () -> assertEquals(AuthRegistration.CODE, method.getAuthRegistration().grantType()),
        () ->
            assertEquals(
                "openid fhirUser offline_access user/Patient.rs user/ImagingStudy.rs"
                    + " user/Endpoint.rs",
                method.getAuthRegistration().scope()),
        () -> assertTrue(method.isLocal(), "saved in the document of the user"));
  }

  @Test
  void the_scopes_follow_the_syntax_the_server_supports_and_ask_for_reading_only() {
    String v1 = SmartSetup.scope(configuration(true, "permission-v1"));
    String unknown = SmartSetup.scope(configuration(true));

    assertAll(
        () -> assertEquals("user/Patient.read user/ImagingStudy.read user/Endpoint.read", v1),
        () -> assertEquals("user/Patient.rs user/ImagingStudy.rs user/Endpoint.rs", unknown),
        () -> assertFalse(v1.contains("write") || v1.contains("*"), v1));
  }

  @Test
  void a_server_without_pkce_or_endpoints_or_a_missing_client_id_gives_no_method() {
    Configuration noEndpoints =
        new Configuration(null, "ftp://ehr.example.org/token", null, List.of(), List.of(), true);

    assertAll(
        () ->
            assertThrows(
                IOException.class,
                () -> SmartSetup.method("ehr", BASE, "weasis", configuration(false))),
        () ->
            assertThrows(
                IOException.class, () -> SmartSetup.method("ehr", BASE, "weasis", noEndpoints)),
        () ->
            assertThrows(
                IOException.class, () -> SmartSetup.method("ehr", BASE, " ", configuration(true))));
  }
}
