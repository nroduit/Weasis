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

import java.io.IOException;
import org.weasis.core.api.net.auth.AuthMethod;

/** What the screens of the plugin ask of its services. */
public final class FhirService {

  private FhirService() {}

  /**
   * The authentication method of a standalone SMART launch on a server, built from what the server
   * publishes; nothing is saved.
   *
   * @param name the name of the server, which names the method
   * @param baseUrl the base URL of the FHIR server
   * @param clientId the id the authorization server knows this application by
   */
  public static AuthMethod smartMethod(String name, String baseUrl, String clientId)
      throws IOException, InterruptedException {
    if (!Urls.isHttp(baseUrl)) {
      throw new IOException("The address of the server is not an http or https address");
    }
    FhirClient client = new FhirClient(baseUrl, null);
    return SmartSetup.method(name, client.baseUrl(), clientId, SmartSetup.read(client));
  }
}
