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

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import javax.swing.JOptionPane;

/**
 * Where a launch from a {@code weasis://} link may download from: the configuration, the
 * configuration service, the launcher set. The rules are those of the launcher's {@code
 * org.weasis.pref.OriginPolicy}: the files of the installed package and the origins of {@code
 * weasis.trusted.origins} (a Java option or a site setting, never the link) pass; any other server
 * passes only when the user allows it, once or always ({@code trusted-origins.properties} of the
 * configuration folder). The decisions go to the launcher as {@code weasis.bootstrap.origins.*}, so
 * that the user is asked only once per launch.
 */
final class Origins {

  static final String P_TRUSTED = "weasis.trusted.origins"; // NON-NLS
  static final String P_ALLOWED = "weasis.bootstrap.origins.allowed"; // NON-NLS
  static final String P_REFUSED = "weasis.bootstrap.origins.refused"; // NON-NLS
  static final String STORE_FILE = "trusted-origins.properties"; // NON-NLS

  enum Decision {
    ONCE,
    ALWAYS,
    REFUSE
  }

  private static volatile Origins current; // NOSONAR state guarded by synchronized check

  private final Path installDir;
  private final Set<String> admin;
  private final Path store;
  private final Function<String, Decision> prompt;
  private final Map<String, Boolean> decided = new LinkedHashMap<>();

  Origins(Path installDir, String adminList, Path store, Function<String, Decision> prompt) {
    this.installDir = installDir == null ? null : installDir.toAbsolutePath().normalize();
    this.admin = parseList(adminList);
    this.store = store;
    this.prompt = prompt;
  }

  /** Checks the origins for the rest of this launch, which comes from a link. */
  static void enableForLink(Path appDir) {
    boolean ask =
        !GraphicsEnvironment.isHeadless()
            && !Contract.KIND_CLI.equals(System.getProperty(Contract.P_KIND));
    current =
        new Origins(
            appDir,
            adminList(),
            PlatformDirs.get(PlatformDirs.Dir.CONFIG).resolve(STORE_FILE),
            ask ? Origins::askUser : o -> Decision.REFUSE);
  }

  /**
   * The origins the installation trusts: {@code weasis.trusted.origins}, and the servers its own
   * Java options or the site settings already name as configuration service and as codebase. They
   * are read before the link, which sets none of them as a system property.
   */
  static String adminList() {
    StringBuilder list = new StringBuilder();
    String trusted = System.getProperty(P_TRUSTED);
    if (trusted != null) {
      list.append(trusted);
    }
    for (String key : List.of(Contract.P_CONFIG_URL, Contract.P_CODEBASE_URL)) {
      String url = System.getProperty(key, "").strip();
      String lower = url.toLowerCase(Locale.ROOT);
      if (lower.startsWith("http://") || lower.startsWith("https://")) { // NON-NLS
        list.append(',').append(url);
      }
    }
    return list.toString();
  }

  static void disable() {
    current = null;
  }

  /** For a test: the policy of this launch. */
  static void set(Origins origins) {
    current = origins;
  }

  /** Whether this location may be read; true when the launch does not come from a link. */
  static boolean allows(URI uri, String what) {
    Origins o = current;
    return o == null || o.check(uri, what);
  }

  synchronized boolean check(URI uri, String what) {
    if (uri == null || uri.getScheme() == null) {
      return false;
    }
    String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
    if ("file".equals(scheme)) { // NON-NLS
      if (isLocalAllowed(uri)) {
        return true;
      }
      BootLog.note("refused the " + what + " of a local file outside the package: " + uri);
      return false;
    }
    if (!"http".equals(scheme) && !"https".equals(scheme)) { // NON-NLS
      BootLog.note("refused the " + what + " with the scheme " + scheme); // NON-NLS
      return false;
    }
    String origin = origin(uri);
    if (admin.contains(origin) || stored().contains(origin)) {
      return true;
    }
    Boolean answer = decided.get(origin);
    if (answer == null) {
      Decision d = prompt.apply(origin);
      answer = d != Decision.REFUSE;
      decided.put(origin, answer);
      if (d == Decision.ALWAYS) {
        store(origin);
      }
      publish();
      BootLog.note("origin " + origin + ": " + d); // NON-NLS
    }
    if (!answer) {
      BootLog.note("refused the " + what + " from the untrusted origin " + origin); // NON-NLS
    }
    return answer;
  }

  /** The decisions as Java properties, which the stage-2 JVM receives. */
  private void publish() {
    StringBuilder allowed = new StringBuilder();
    StringBuilder refused = new StringBuilder();
    decided.forEach(
        (o, yes) -> {
          StringBuilder b = yes ? allowed : refused;
          b.append(b.isEmpty() ? "" : ",").append(o);
        });
    System.setProperty(P_ALLOWED, allowed.toString());
    System.setProperty(P_REFUSED, refused.toString());
  }

  private boolean isLocalAllowed(URI uri) {
    try {
      Path path = toPath(uri).toAbsolutePath().normalize();
      if (installDir != null && path.startsWith(installDir)) {
        return true;
      }
      for (String o : admin) {
        if (o.startsWith("file:") // NON-NLS
            && path.startsWith(toPath(URI.create(o)).toAbsolutePath().normalize())) {
          return true;
        }
      }
    } catch (RuntimeException e) {
      return false;
    }
    return false;
  }

  /**
   * The path of a file URI, also in the opaque form {@code file:C:/dir/a.jar} of Windows; only an
   * absolute one is accepted.
   */
  private static Path toPath(URI uri) {
    if (!uri.isOpaque()) {
      return Path.of(uri);
    }
    Path path = Path.of(uri.getSchemeSpecificPart());
    if (!path.isAbsolute()) {
      throw new IllegalArgumentException("Not an absolute path: " + uri);
    }
    return path;
  }

  static String origin(URI uri) {
    String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
    if ("file".equals(scheme)) { // NON-NLS
      String s = uri.normalize().toString();
      return s.endsWith("/") ? s : s + "/";
    }
    String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
    int port = uri.getPort();
    boolean defaultPort =
        port < 0
            || ("http".equals(scheme) && port == 80) // NON-NLS
            || ("https".equals(scheme) && port == 443); // NON-NLS
    return scheme + "://" + host + (defaultPort ? "" : ":" + port);
  }

  static Set<String> parseList(String list) {
    Set<String> set = new LinkedHashSet<>();
    if (list != null) {
      for (String s : list.split(",")) {
        try {
          URI uri = new URI(s.strip());
          if (uri.getScheme() != null) {
            set.add(origin(uri));
          }
        } catch (Exception e) {
          // not an origin
        }
      }
    }
    return set;
  }

  private Set<String> stored() {
    Set<String> set = new LinkedHashSet<>();
    if (store != null && Files.isReadable(store)) {
      Properties p = new Properties();
      try (InputStream in = Files.newInputStream(store)) {
        p.load(in);
        p.stringPropertyNames().stream()
            .filter(k -> Boolean.parseBoolean(p.getProperty(k)))
            .forEach(set::add);
      } catch (IOException e) {
        BootLog.note("trusted origins unreadable: " + e.getMessage()); // NON-NLS
      }
    }
    return set;
  }

  private void store(String origin) {
    if (store == null) {
      return;
    }
    Properties p = new Properties();
    try {
      if (Files.isReadable(store)) {
        try (InputStream in = Files.newInputStream(store)) {
          p.load(in);
        }
      }
      p.setProperty(origin, "true"); // NON-NLS
      Files.createDirectories(store.getParent());
      try (OutputStream out = Files.newOutputStream(store)) {
        p.store(out, "Origins allowed to provide the Weasis configuration and plugins"); // NON-NLS
      }
    } catch (IOException e) {
      BootLog.note("trusted origin not stored: " + e.getMessage()); // NON-NLS
    }
  }

  private static Decision askUser(String origin) {
    Bootstrap.closeSplash();
    String[] options = {"Allow once", "Always allow", "Refuse"}; // NON-NLS
    int choice =
        JOptionPane.showOptionDialog(
            null,
            "<html>This link loads plugins from <b>" // NON-NLS
                + origin
                + "</b>.<br>Plugins can run any code on this computer:" // NON-NLS
                + " allow only a server you trust.</html>", // NON-NLS
            "Untrusted server", // NON-NLS
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.WARNING_MESSAGE,
            null,
            options,
            options[2]);
    return switch (choice) {
      case 0 -> Decision.ONCE;
      case 1 -> Decision.ALWAYS;
      default -> Decision.REFUSE;
    };
  }
}
