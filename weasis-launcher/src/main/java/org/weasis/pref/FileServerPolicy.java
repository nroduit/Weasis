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

import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.regex.Pattern;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.launcher.Messages;

/**
 * Decides from which file servers a {@code weasis://} link may open files. On Windows, merely
 * looking at {@code \\server\share\file} sends the credentials of the user to that server, so a
 * server the link names is contacted only when the administrator lists it ({@link
 * #P_TRUSTED_SERVERS}) or the user allows it.
 *
 * <p>Only the images come from there: trusting a file server never lets it provide the
 * configuration or the plugins, which is the matter of {@code OriginPolicy}. The other systems open
 * no share by name, and what the user opens is not checked.
 */
public final class FileServerPolicy {
  private static final Logger LOGGER = LoggerFactory.getLogger(FileServerPolicy.class);

  /**
   * The Java option or site setting listing the trusted file servers, comma separated: {@code
   * pacs-nas}, {@code *.hospital.org}, or {@code *} for any. A link cannot set it.
   */
  public static final String P_TRUSTED_SERVERS = "weasis.trusted.file.servers";

  static final String STORE_FILE = "trusted-file-servers.properties"; // NON-NLS

  /** How long a refusal answers the next questions, so that one link does not ask repeatedly. */
  private static final long REFUSAL_NANOS = TimeUnit.SECONDS.toNanos(30);

  /** Also what keeps a name safe to show in the dialog. */
  private static final Pattern SERVER_NAME = Pattern.compile("[\\p{L}\\p{N}._@-]+");

  /** The answer of the user for a server. */
  public enum Decision {
    ONCE,
    ALWAYS,
    REFUSE
  }

  /** Replaces the policy of the application in the tests. */
  static volatile FileServerPolicy testInstance; // NOSONAR replaced as a whole

  private static final class Holder {
    private static final FileServerPolicy INSTANCE =
        new FileServerPolicy(
            System.getProperty("os.name", "").startsWith("Windows"), // NON-NLS
            System.getProperty(P_TRUSTED_SERVERS),
            PlatformDirectories.get(PlatformDirectories.BaseDir.CONFIG).resolve(STORE_FILE),
            FileServerPolicy::askUser);
  }

  private final boolean windows;
  private final List<String> admin;
  private final Path store;
  private final Function<String, Decision> prompt;
  private final Set<String> allowed = ConcurrentHashMap.newKeySet();
  private final Map<String, Long> refused = new ConcurrentHashMap<>();

  FileServerPolicy(
      boolean windows, String adminList, Path store, Function<String, Decision> prompt) {
    this.windows = windows;
    this.admin =
        adminList == null
            ? List.of()
            : Arrays.stream(adminList.split(","))
                .map(s -> s.strip().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .toList();
    this.store = store;
    this.prompt = prompt;
  }

  public static FileServerPolicy get() {
    FileServerPolicy test = testInstance;
    return test == null ? Holder.INSTANCE : test;
  }

  /**
   * Whether a link may open this location. The user may be asked. The location itself is never
   * accessed.
   *
   * @param location a path or a URI
   */
  public boolean allows(String location) {
    if (!windows) {
      return true;
    }
    Optional<String> server = server(location);
    if (server.isEmpty()) {
      return true;
    }
    String name = server.get();
    boolean ok = SERVER_NAME.matcher(name).matches() && decide(name);
    if (!ok) {
      LOGGER.warn("Refuse a file of the server {} named by a link: {}", name, location);
    }
    return ok;
  }

  /**
   * The file server a location names, in lower case, or empty when it names none: a local or mapped
   * drive, a relative path, an http(s) URL. Every spelling Windows or Java accepts for a share is
   * recognized, as a missed one would be opened without asking.
   */
  public static Optional<String> server(String location) {
    if (location == null) {
      return Optional.empty();
    }
    String loc = location.strip().trim();
    while (startsWith(loc, "jar:") || startsWith(loc, "url:")) { // NON-NLS
      loc = loc.substring(4);
    }
    boolean uri = startsWith(loc, "file:"); // NON-NLS
    if (uri) {
      loc = decode(loc.substring(5));
    }
    loc = loc.replace('\\', '/');
    int slashes = 0;
    while (slashes < loc.length() && loc.charAt(slashes) == '/') {
      slashes++;
    }
    // file:///dir is local, but ///server/share is not
    if (slashes < 2 || (uri && slashes == 3)) {
      return Optional.empty();
    }
    String rest = loc.substring(slashes);
    String name = firstSegment(rest);
    if ("?".equals(name) || ".".equals(name)) {
      // The device paths: \\?\C:\dir and \\?\UNC\server\share
      String device = rest.substring(Math.min(2, rest.length()));
      if (startsWith(device, "UNC/")) { // NON-NLS
        name = firstSegment(device.substring(4));
      } else if (device.length() > 1 && device.charAt(1) == ':') {
        return Optional.empty();
      }
    }
    if ("localhost".equalsIgnoreCase(name)) { // NON-NLS
      return server(rest.substring(name.length()));
    }
    return name.isEmpty() ? Optional.empty() : Optional.of(name.toLowerCase(Locale.ROOT));
  }

  private static boolean startsWith(String s, String prefix) {
    return s.regionMatches(true, 0, prefix, 0, prefix.length());
  }

  private static String firstSegment(String path) {
    int end = path.indexOf('/');
    return end < 0 ? path : path.substring(0, end);
  }

  private static String decode(String s) {
    try {
      return URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      return s;
    }
  }

  /**
   * The user is asked on the event thread only, without a lock: a loading thread waiting for the
   * answer must not block a command that runs on the event thread.
   */
  private boolean decide(String server) {
    Boolean known = known(server);
    if (known != null) {
      return known;
    }
    if (EventQueue.isDispatchThread()) {
      return ask(server);
    }
    AtomicBoolean answer = new AtomicBoolean();
    try {
      EventQueue.invokeAndWait(
          () -> {
            // Another thread may have asked meanwhile
            Boolean now = known(server);
            answer.set(now == null ? ask(server) : now);
          });
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    } catch (InvocationTargetException e) {
      LOGGER.error("Cannot ask for the file server {}", server, e);
      return false;
    }
    return answer.get();
  }

  /** The decision already taken, or null when the user must be asked. */
  private Boolean known(String server) {
    if (allowed.contains(server)) {
      return true;
    }
    if (admin.stream().anyMatch(p -> matches(p, server)) || isStored(server)) {
      allowed.add(server);
      return true;
    }
    Long since = refused.get(server);
    return since != null && System.nanoTime() - since < REFUSAL_NANOS ? false : null;
  }

  private static boolean matches(String pattern, String server) {
    return "*".equals(pattern)
        || pattern.equals(server)
        || (pattern.startsWith("*.") && server.endsWith(pattern.substring(1)));
  }

  private boolean ask(String server) {
    Decision decision = prompt.apply(server);
    LOGGER.info("File server {}: {}", server, decision);
    if (decision == Decision.REFUSE) {
      refused.put(server, System.nanoTime());
      return false;
    }
    allowed.add(server);
    if (decision == Decision.ALWAYS) {
      store(server);
    }
    return true;
  }

  private boolean isStored(String server) {
    return Boolean.parseBoolean(readStore().getProperty(server));
  }

  private Properties readStore() {
    Properties p = new Properties();
    if (Files.isReadable(store)) {
      try (InputStream in = Files.newInputStream(store)) {
        p.load(in);
      } catch (IOException | IllegalArgumentException e) {
        LOGGER.warn("Cannot read the trusted file servers {}", store, e);
      }
    }
    return p;
  }

  private void store(String server) {
    Properties p = readStore();
    p.setProperty(server, Boolean.TRUE.toString());
    try {
      Files.createDirectories(store.getParent());
      try (OutputStream out = Files.newOutputStream(store)) {
        p.store(out, "File servers a weasis:// link may open files from"); // NON-NLS
      }
    } catch (IOException e) {
      LOGGER.warn("Cannot store the trusted file server {}", server, e);
    }
  }

  private static Decision askUser(String server) {
    if (GraphicsEnvironment.isHeadless()) {
      return Decision.REFUSE;
    }
    String[] options = {
      Messages.getString("OriginPolicy.once"),
      Messages.getString("OriginPolicy.always"),
      Messages.getString("OriginPolicy.refuse")
    };
    JOptionPane pane =
        new JOptionPane(
            Messages.format("FileServerPolicy.msg", server),
            JOptionPane.WARNING_MESSAGE,
            JOptionPane.DEFAULT_OPTION,
            null,
            options,
            options[2]);
    JDialog dialog = pane.createDialog(null, Messages.getString("FileServerPolicy.title"));
    dialog.setAlwaysOnTop(true); // The browser that opened the link is in front
    dialog.setVisible(true);
    dialog.dispose();
    Object choice = pane.getValue();
    if (options[0].equals(choice)) {
      return Decision.ONCE;
    }
    return options[1].equals(choice) ? Decision.ALWAYS : Decision.REFUSE;
  }
}
