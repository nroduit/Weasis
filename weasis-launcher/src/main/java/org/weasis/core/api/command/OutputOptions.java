/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.command;

import picocli.CommandLine.Option;

/**
 * Picocli mixin shared by verbs that return data: {@code --json} asks for a structured body, which
 * remote origins get by default. Verbs that write a file declare their own {@code --out} option.
 */
public class OutputOptions {

  @Option(names = "--json", description = "Structured JSON output (default for remote calls).")
  private boolean json;

  @Option(
      names = "--fields",
      paramLabel = "<names>",
      description =
          "Keep only these fields of the JSON answer: names separated by commas, a.b for a field"
              + " inside another, arrays crossed; the whole answer when it has none of them.")
  @Since("5.0")
  private String fields;

  public boolean isJson() {
    return json || fields != null || CommandContext.current().isRemote();
  }

  /** The answer as the caller asked for it: the whole of it, or the fields it named. */
  public String select(String body) {
    return fields == null ? body : FieldFilter.apply(body, FieldFilter.parse(fields));
  }
}
