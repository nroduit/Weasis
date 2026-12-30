/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.bootstrap.tool;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.weasis.bootstrap.Integrity;

/**
 * Writes the {@code sha256sum} manifest of a launcher set: {@code Sha256Sum <output> <directory>}
 * digests every {@code .jar} of the directory, the launcher jar first. Run by the distribution
 * build; stage 1 reads the result ({@code weasis.launcher.sha256}).
 */
public final class Sha256Sum {

  private Sha256Sum() {}

  public static void main(String[] args) throws IOException {
    if (args.length != 2) {
      PrintStream err = System.err; // NOSONAR output of the tool
      err.println("usage: Sha256Sum <output file> <directory of jars>"); // NON-NLS
      System.exit(2);
    }
    Path output = Path.of(args[0]);
    Path dir = Path.of(args[1]);
    try (Stream<Path> files = Files.list(dir)) {
      List<Path> jars =
          files
              .filter(p -> p.getFileName().toString().endsWith(".jar")) // NON-NLS
              .sorted(Integrity::launcherFirst)
              .toList();
      Files.createDirectories(output.toAbsolutePath().getParent());
      Files.writeString(output, Integrity.writeManifest(jars), StandardCharsets.UTF_8);
      PrintStream out = System.out; // NOSONAR output of the tool
      out.println("Wrote " + jars.size() + " digests to " + output); // NON-NLS
    }
  }
}
