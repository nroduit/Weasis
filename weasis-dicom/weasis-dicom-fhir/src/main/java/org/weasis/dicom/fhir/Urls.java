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

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;

/** The checks on the addresses read from the configuration or from a FHIR resource. */
final class Urls {

  private Urls() {}

  static Optional<URI> parse(String url) {
    if (url == null || url.isBlank()) {
      return Optional.empty();
    }
    try {
      URI uri = new URI(url.trim());
      return uri.getHost() == null || uri.getScheme() == null || uri.getUserInfo() != null
          ? Optional.empty()
          : Optional.of(uri);
    } catch (URISyntaxException e) {
      return Optional.empty();
    }
  }

  static boolean isHttp(String url) {
    return parse(url).map(u -> isScheme(u, "http", "https")).orElse(false); // NON-NLS
  }

  static boolean isScheme(URI uri, String... schemes) {
    String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
    for (String candidate : schemes) {
      if (candidate.equals(scheme)) {
        return true;
      }
    }
    return false;
  }

  /** The host of an address in lower case, an empty string for an invalid address. */
  static String host(String url) {
    return parse(url).map(u -> u.getHost().toLowerCase(Locale.ROOT)).orElse("");
  }

  /** Whether {@code url} is {@code base} or a path below it. */
  static boolean isUnder(String base, String url) {
    return url != null && base != null && (url.equals(base) || url.startsWith(base + "/"));
  }
}
