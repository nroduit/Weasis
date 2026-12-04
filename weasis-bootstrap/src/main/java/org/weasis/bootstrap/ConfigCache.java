/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.bootstrap;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * The remote configuration fetched by stage 1, written for stage 2 so that it is not fetched twice.
 * Stage 2 checks its integrity on that file and looks for the signature beside it, so the signature
 * served beside the remote configuration is written beside the file too.
 */
final class ConfigCache {

  /** The detached signature of a configuration: its address plus this suffix. */
  static final String SIG_SUFFIX = ".sig"; // NON-NLS

  private ConfigCache() {}

  /** The address of the signature of a configuration, as stage 2 builds it. */
  static URI signatureUri(URI config) {
    return URI.create(config + SIG_SUFFIX);
  }

  /**
   * Writes the configuration, and its signature or the removal of a previous one, into the first
   * folder that accepts it.
   *
   * @param signature the signature served beside the configuration, null when there is none
   * @return the configuration file, null when no folder is writable
   */
  static Path write(List<Path> dirs, URI uri, byte[] json, byte[] signature) {
    String name =
        Integrity.sha256(uri.toString().getBytes(StandardCharsets.UTF_8)).substring(0, 16)
            + ".json"; // NON-NLS
    for (Path dir : dirs) {
      try {
        Files.createDirectories(dir);
        Path sig = dir.resolve(name + SIG_SUFFIX);
        // The signature first: stage 2 never reads a new configuration beside an old signature
        if (signature == null) {
          Files.deleteIfExists(sig);
        } else {
          replace(dir, sig, signature);
        }
        Path file = dir.resolve(name);
        replace(dir, file, json);
        return file;
      } catch (IOException e) {
        BootLog.note(
            "configuration cache not writable in " + dir + ": " + e.getMessage()); // NON-NLS
      }
    }
    return null;
  }

  private static void replace(Path dir, Path target, byte[] bytes) throws IOException {
    Path tmp =
        dir.resolve(target.getFileName() + ".part-" + ProcessHandle.current().pid()); // NON-NLS
    Files.write(tmp, bytes);
    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
  }
}
