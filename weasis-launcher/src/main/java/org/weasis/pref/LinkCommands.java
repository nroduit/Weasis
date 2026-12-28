/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.pref;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The command namespaces a {@code weasis://} link or a configuration service may call (the {@link
 * org.weasis.core.api.command.CommandOrigin#URI} origin). A link names what to open: the other
 * namespaces change the settings, the plugins or the files of the workstation, and are refused
 * unless the administrator adds them.
 */
public final class LinkCommands {

  /**
   * The Java property (or site setting) that adds namespaces to the list, comma separated, for the
   * commands of a site plugin. A link cannot set it.
   */
  public static final String P_SCOPES = "weasis.link.command.scopes"; // NON-NLS

  /**
   * The namespaces of the commands meant to be called from a link: the ones a portal writes into a
   * link since Weasis 4 ({@code dicom:get}, {@code image:get}, {@code weasis:info}…) and the
   * Dicomizer ({@code acquire:patient}). Their verbs that write files or stop the application are
   * refused to a link by the command policy.
   */
  public static final Set<String> DEFAULT_SCOPES =
      Set.of("dicom", "image", "acquire", "weasis"); // NON-NLS

  /**
   * The verbs a link may call in a namespace that is otherwise closed to links. {@code guide:run}
   * starts a lesson by its name: a lesson packaged with Weasis or shipped by the site, never a file
   * or an address the link gives, so whoever writes the link only chooses which of them plays.
   * {@code fhir:cast-follow} joins a topic of the FHIRcast hub of a server of the configuration, to
   * follow it only (the link of a SMART launch hands over the topic of the session): the link gives
   * the id of an entry and a topic, never an address, and the session sends nothing to the hub.
   */
  public static final Set<String> LINK_VERBS = Set.of("guide:run", "fhir:cast-follow"); // NON-NLS

  private LinkCommands() {}

  /** The allowed namespaces: the defaults plus those of the {@link #P_SCOPES} property. */
  public static Set<String> allowedScopes() {
    Set<String> scopes = new HashSet<>(DEFAULT_SCOPES);
    String extra = System.getProperty(P_SCOPES);
    if (extra != null) {
      for (String s : extra.split(",")) {
        String scope = s.strip().toLowerCase(Locale.ROOT);
        if (!scope.isEmpty()) {
          scopes.add(scope);
        }
      }
    }
    return scopes;
  }

  /** Whether a link may call this verb: its namespace is open to links, or the verb itself is. */
  public static boolean isAllowed(String namespace, String verb) {
    return isAllowed(namespace)
        || (namespace != null
            && verb != null
            && LINK_VERBS.contains(
                namespace.toLowerCase(Locale.ROOT) + ":" + verb.toLowerCase(Locale.ROOT)));
  }

  /** Whether a link may call this namespace (its current name, after the aliases). */
  public static boolean isAllowed(String namespace) {
    return namespace != null && allowedScopes().contains(namespace.toLowerCase(Locale.ROOT));
  }
}
