/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.hp;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where the studies read from files in this run came from: the file, the folder or the disc the
 * user gave, by Study Instance UID. A session writes them beside the study identifiers as a hint
 * for loading the study again; the identifiers stay the reference, so a folder that moved only
 * costs a question.
 *
 * <p>The path is the one given, never the copy a slow medium gets in the cache. Files given one by
 * one beyond {@link #MAX_FILES} per study are replaced by their folders.
 */
public final class LocalSources {

  /** The files a study keeps one by one before their folders stand for them. */
  static final int MAX_FILES = 32;

  private static final Map<String, Set<Path>> ROOTS = new ConcurrentHashMap<>();

  private LocalSources() {}

  /** Remembers that a study was read from that file or folder. */
  public static void loadedFrom(String studyUid, Path source) {
    if (studyUid == null || studyUid.isBlank() || source == null) {
      return;
    }
    Path path = source.toAbsolutePath().normalize();
    ROOTS.compute(
        studyUid,
        (uid, known) -> {
          Set<Path> paths = known == null ? new LinkedHashSet<>() : new LinkedHashSet<>(known);
          paths.add(path);
          return paths.size() > MAX_FILES ? folders(paths) : paths;
        });
  }

  private static Set<Path> folders(Set<Path> paths) {
    Set<Path> folders = new LinkedHashSet<>();
    for (Path path : paths) {
      Path parent = path.getParent();
      folders.add(java.nio.file.Files.isDirectory(path) || parent == null ? path : parent);
    }
    return folders;
  }

  /** The files and folders a study was read from in this run, empty when it was not. */
  public static List<String> of(String studyUid) {
    Set<Path> paths = studyUid == null ? null : ROOTS.get(studyUid);
    return paths == null ? List.of() : paths.stream().map(Path::toString).toList();
  }

  /** The files and folders of several studies, each once, a folder standing for what it holds. */
  public static List<String> of(Iterable<String> studyUids) {
    Set<Path> all = new LinkedHashSet<>();
    for (String uid : studyUids) {
      Set<Path> paths = ROOTS.get(uid);
      if (paths != null) {
        all.addAll(paths);
      }
    }
    return all.stream()
        .filter(p -> all.stream().noneMatch(other -> !other.equals(p) && p.startsWith(other)))
        .map(Path::toString)
        .toList();
  }

  /** Forgets everything, for tests. */
  static void clear() {
    ROOTS.clear();
  }
}
