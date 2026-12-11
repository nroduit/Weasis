/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.docking.ws.setup;

import jakarta.json.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.setting.Scope;
import org.weasis.core.api.util.DocumentStore;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.LayeredDocument;
import org.weasis.core.api.util.LayeredDocument.Entry;
import org.weasis.core.api.util.ListDocument;
import org.weasis.core.api.util.SiteDocuments;

/**
 * The setups an installation names: built-in, site and user layers of the document {@value
 * #DOCUMENT}, as the UI profiles. Only setups without data live here: one that names a study is a
 * file of its owner, never an entry of a shared document.
 */
public final class Setups {

  private static final Logger LOGGER = LoggerFactory.getLogger(Setups.class);

  public static final String DOCUMENT = "setups.json"; // NON-NLS
  public static final String ENTRIES = "setups"; // NON-NLS

  private static final LayeredDocument SETUPS = new LayeredDocument(DOCUMENT, ENTRIES);
  private static final java.util.Map<String, JsonObject> LENT =
      new java.util.concurrent.ConcurrentHashMap<>();

  private Setups() {}

  /** Reads the site and user documents; called once the document store is configured. */
  public static void configure() {
    SETUPS.configure(SiteDocuments.read(DOCUMENT), DocumentStore.locate(Scope.USER, DOCUMENT));
    SiteDocuments.onReload(DOCUMENT, () -> SETUPS.reload(SiteDocuments.read(DOCUMENT)));
    DocumentStore.registerIds(ListDocument.documentId(Path.of(DOCUMENT)), SETUPS::ids);
  }

  public static LayeredDocument document() {
    return SETUPS;
  }

  /** The valid setups of every layer; one that holds data or is malformed is logged and left. */
  public static List<Entry> entries() {
    List<Entry> list = new ArrayList<>();
    for (Entry entry : SETUPS.entries()) {
      if (valid(entry)) {
        list.add(entry);
      }
    }
    return list;
  }

  public static Optional<JsonObject> find(String id) {
    if (id == null) {
      return Optional.empty();
    }
    Optional<JsonObject> named = SETUPS.find(id).filter(Setups::valid).map(Entry::json);
    return named.isPresent() ? named : Optional.ofNullable(LENT.get(id));
  }

  /**
   * Makes a setup without data known under that id until the application closes, below the layers:
   * the setup a lesson brings in a file beside it.
   *
   * @throws IllegalArgumentException when it is not a setup, or holds data
   */
  public static void lend(String id, JsonObject setup) {
    Setup.check(setup);
    if (Setup.withData(setup)) {
      throw new IllegalArgumentException("A setup brought by a lesson holds no data");
    }
    LENT.put(id, setup);
  }

  private static boolean valid(Entry entry) {
    try {
      Setup.check(entry.json());
      if (Setup.withData(entry.json())) {
        throw new IllegalArgumentException("a named setup holds no data");
      }
      return true;
    } catch (RuntimeException e) {
      LOGGER.warn("Setup {} of the {} layer is refused: {}", entry.id(), entry.origin(), e + "");
      return false;
    }
  }

  /**
   * Keeps a setup without data in the user layer under that id.
   *
   * @throws IllegalArgumentException when the setup holds data
   */
  public static void put(String id, JsonObject setup) throws IOException {
    if (Setup.withData(setup) || !Setup.identifiers(setup).isEmpty()) {
      throw new IllegalArgumentException("A setup with data is saved to a file, not under a name");
    }
    SETUPS.put(JsonUtil.createObjectBuilder(setup).add(ListDocument.ID, id).build());
  }

  public static boolean remove(String id) throws IOException {
    return SETUPS.remove(id);
  }
}
