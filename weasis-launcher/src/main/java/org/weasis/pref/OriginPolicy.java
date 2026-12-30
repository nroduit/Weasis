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

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.regex.Pattern;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.launcher.Messages;

/**
 * Decides where a launch from a {@code weasis://} link may load its configuration and its plugins
 * from. The link names the codebase, the configuration service and the configuration files, so
 * without a check any web page could make Weasis run the code of its own server.
 *
 * <p>Accepted without asking: the files of the installed package and the origins (scheme, host and
 * port) listed by the Java option {@link #P_TRUSTED_ORIGINS}. Any other server is accepted only
 * when the user allows it; the answer "always" is kept in {@code trusted-origins.properties} of the
 * configuration folder of the user. A local file outside the installed package is refused unless an
 * administrator lists its folder, or the installation names it as the Maven repository of a
 * development build.
 *
 * <p>A launch that does not come from a link (command line, shortcut) is not restricted.
 */
public final class OriginPolicy {
  private static final Logger LOGGER = LoggerFactory.getLogger(OriginPolicy.class);

  /**
   * The Java option listing the trusted origins, comma separated: {@code https://pacs.org}, {@code
   * https://hub.org:8443} or a folder {@code file:/srv/weasis/}. A link cannot set it.
   */
  public static final String P_TRUSTED_ORIGINS = "weasis.trusted.origins"; // NON-NLS

  /** A scheme of two letters or more: one letter is the drive of a Windows path. */
  private static final Pattern URL_LIKE = Pattern.compile("[A-Za-z][A-Za-z0-9+.-]+:"); // NON-NLS

  static final String STORE_FILE = "trusted-origins.properties"; // NON-NLS

  /**
   * The origins the bootstrap already allowed or refused for this launch (comma separated), so that
   * the user is asked only once. A link cannot set them ({@code weasis.bootstrap.*}).
   */
  public static final String P_BOOTSTRAP_ALLOWED = "weasis.bootstrap.origins.allowed"; // NON-NLS

  public static final String P_BOOTSTRAP_REFUSED = "weasis.bootstrap.origins.refused"; // NON-NLS

  /** The answer of the user for an origin. */
  public enum Decision {
    ONCE,
    ALWAYS,
    REFUSE
  }

  /** Replaces the dialog in the tests. */
  static volatile Function<String, Decision> testPrompt; // NOSONAR replaced as a whole

  private static final OriginPolicy NO_CHECK = new OriginPolicy();
  private static volatile OriginPolicy current = NO_CHECK; // NOSONAR synchronized class

  private final boolean enabled;
  private final Path installDir;
  private final Set<String> adminOrigins;
  private final Path store;
  private final Function<String, Decision> prompt;
  private final Map<String, Boolean> decided = new HashMap<>();
  private final Set<Path> trustedFolders = new LinkedHashSet<>();

  private OriginPolicy() {
    this.enabled = false;
    this.installDir = null;
    this.adminOrigins = Set.of();
    this.store = null;
    this.prompt = null;
  }

  OriginPolicy(Path installDir, String adminList, Path store, Function<String, Decision> prompt) {
    this.enabled = true;
    this.installDir = normalize(installDir);
    this.adminOrigins = parseList(adminList);
    this.store = store;
    this.prompt = prompt;
  }

  /** The policy of this launch: it checks nothing unless {@link #enableForLink()} was called. */
  public static OriginPolicy get() {
    return current;
  }

  /** Checks the origins for the rest of this launch, which comes from a link. */
  static void enableForLink() {
    Path store = PlatformDirectories.get(PlatformDirectories.BaseDir.CONFIG).resolve(STORE_FILE);
    OriginPolicy policy =
        new OriginPolicy(
            ConfigData.findLocalCodebase().toPath(),
            adminList(),
            store,
            testPrompt == null ? OriginPolicy::askUser : testPrompt);
    policy.decide(System.getProperty(P_BOOTSTRAP_ALLOWED), true);
    policy.decide(System.getProperty(P_BOOTSTRAP_REFUSED), false);
    set(policy);
  }

  /**
   * The origins the installation trusts: {@link #P_TRUSTED_ORIGINS}, and the servers its own Java
   * options or the site settings already name as configuration service and as codebase. They are
   * read before the link, which sets none of them as a system property.
   */
  static String adminList() {
    StringBuilder list = new StringBuilder();
    String trusted = System.getProperty(P_TRUSTED_ORIGINS);
    if (trusted != null) {
      list.append(trusted);
    }
    for (String key : List.of(ConfigData.P_WEASIS_CONFIG_URL, ConfigData.P_WEASIS_CODEBASE_URL)) {
      String url = System.getProperty(key, "").strip();
      String lower = url.toLowerCase(Locale.ROOT);
      if (lower.startsWith("http://") || lower.startsWith("https://")) { // NON-NLS
        list.append(',').append(url);
      }
    }
    return list.toString();
  }

  /** Records the decisions taken before this launcher started. */
  synchronized void decide(String origins, boolean allowed) {
    for (String o : parseList(origins)) {
      decided.putIfAbsent(o, allowed);
    }
  }

  static void set(OriginPolicy policy) {
    current = policy == null ? NO_CHECK : policy;
  }

  public boolean isEnabled() {
    return enabled;
  }

  /** Trusts a local folder named by the installation, never by a link. */
  synchronized void trustFolder(Path folder) {
    if (enabled && folder != null) {
      trustedFolders.add(normalize(folder));
    }
  }

  /**
   * Whether a resource can be loaded from this location: a configuration file, a configuration
   * service or a plugin. The user may be asked once per origin.
   *
   * @param location a URI, or a path of the local file system
   * @param what what is loaded, for the log
   */
  public synchronized boolean allows(String location, String what) {
    if (!enabled) {
      return true;
    }
    URI uri = toUri(location);
    if (uri == null) {
      LOGGER.warn("Refuse the {} from an invalid location: {}", what, location);
      return false;
    }
    String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
    if ("file".equals(scheme)) { // NON-NLS
      if (isLocalAllowed(uri)) {
        return true;
      }
      LOGGER.warn(
          "Refuse the {} from a local file outside the installed package: {}", what, location);
      return false;
    }
    if (!"http".equals(scheme) && !"https".equals(scheme)) { // NON-NLS
      LOGGER.warn("Refuse the {} from the scheme {}: {}", what, scheme, location);
      return false;
    }
    String origin = origin(uri);
    if (adminOrigins.contains(origin) || storedOrigins().contains(origin)) {
      return true;
    }
    Boolean answer = decided.get(origin);
    if (answer == null) {
      Decision decision = prompt == null ? Decision.REFUSE : prompt.apply(origin);
      answer = decision != Decision.REFUSE;
      decided.put(origin, answer);
      if (decision == Decision.ALWAYS) {
        storeOrigin(origin);
      }
      LOGGER.info("Origin {}: {}", origin, decision);
    }
    if (!answer) {
      LOGGER.warn("Refuse the {} from the untrusted origin {}: {}", what, origin, location);
    }
    return answer;
  }

  /**
   * Whether credentials can be sent to this location: always without a link, else only to an origin
   * already allowed. Never asks the user.
   */
  public synchronized boolean isTrusted(String location) {
    if (!enabled) {
      return true;
    }
    URI uri = toUri(location);
    if (uri == null) {
      return false;
    }
    String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
    if ("file".equals(scheme)) { // NON-NLS
      return isLocalAllowed(uri);
    }
    String origin = origin(uri);
    return adminOrigins.contains(origin)
        || Boolean.TRUE.equals(decided.get(origin))
        || storedOrigins().contains(origin);
  }

  private boolean isLocalAllowed(URI uri) {
    Path path;
    try {
      path = normalize(toPath(uri));
    } catch (Exception e) {
      return false;
    }
    if (installDir != null && path.startsWith(installDir)
        || trustedFolders.stream().anyMatch(path::startsWith)) {
      return true;
    }
    for (String o : adminOrigins) {
      if (o.startsWith("file:")) { // NON-NLS
        try {
          if (path.startsWith(normalize(toPath(URI.create(o))))) {
            return true;
          }
        } catch (Exception e) {
          LOGGER.debug("Not a folder: {}", o);
        }
      }
    }
    return false;
  }

  /**
   * The path of a file URI. The configuration files also use the opaque form {@code
   * file:C:/dir/a.jar}, which Felix accepts; only an absolute one is accepted here.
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

  private static URI toUri(String location) {
    if (location == null || location.isBlank()) {
      return null;
    }
    String loc = location.strip();
    if (loc.regionMatches(true, 0, "file:", 0, 5)) { // NON-NLS
      // A Windows folder written with backslashes (file:C:\share\) is not a valid URI
      loc = loc.replace('\\', '/');
    }
    if (loc.chars().anyMatch(Character::isISOControl)) {
      // java.net.URL drops the leading control characters, so the string could still be a URL
      return null;
    }
    try {
      URI uri = new URI(loc);
      if (uri.getScheme() != null && uri.getScheme().length() > 1) {
        return hasNoHost(uri) ? null : uri;
      }
    } catch (Exception e) {
      if (URL_LIKE.matcher(loc).lookingAt()) {
        // Never a file name: java.net.URL accepts characters that java.net.URI refuses, so the
        // loader would still open this string as a URL of another origin than the one checked
        return null;
      }
      // Not a URI, try a path
    }
    try {
      if (File.separatorChar == '\\' && loc.replace('\\', '/').startsWith("//")) {
        return shareUri(loc);
      }
      return new File(loc).toURI();
    } catch (Exception e) {
      return null;
    }
  }

  /**
   * A web address the origin cannot be read from, as {@code http:/path} or {@code http://a@b@c}.
   */
  private static boolean hasNoHost(URI uri) {
    String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
    return ("http".equals(scheme) || "https".equals(scheme)) // NON-NLS
        && (uri.getHost() == null || uri.getHost().isEmpty());
  }

  /**
   * The URL to open for a location. A launch from a link opens only a valid URI, the form {@link
   * #allows(String, String)} has checked: {@code java.net.URL} alone would also accept a string
   * that the check has read in another way.
   *
   * @throws MalformedURLException when the location is not a URL, or not a valid URI for a link
   */
  public static URL toUrl(String location) throws MalformedURLException {
    if (location == null) {
      throw new MalformedURLException("No location");
    }
    try {
      return new URI(location.strip()).toURL();
    } catch (URISyntaxException | IllegalArgumentException e) {
      if (current.enabled) {
        throw new MalformedURLException("Not a valid URI: " + location);
      }
      return new URL(location);
    }
  }

  /**
   * The URI of a Windows network path. Not {@code File.toURI()}, which looks at the file: that
   * alone sends the credentials of the user to the server, before the location is refused.
   */
  static URI shareUri(String path) throws URISyntaxException {
    String s = path.replace('\\', '/').replaceFirst("^/+", "");
    int end = s.indexOf('/');
    return end < 0
        ? new URI("file", s, "/", null, null) // NON-NLS
        : new URI("file", s.substring(0, end), s.substring(end), null, null); // NON-NLS
  }

  /** The origin of a URI: scheme, host and port, in lower case, the default port omitted. */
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

  private static Set<String> parseList(String list) {
    Set<String> set = new LinkedHashSet<>();
    if (list != null) {
      for (String s : list.split(",")) {
        URI uri = toUri(s);
        if (uri != null && uri.getScheme() != null) {
          set.add(origin(uri));
        }
      }
    }
    return set;
  }

  private static Path normalize(Path path) {
    return path == null ? null : path.toAbsolutePath().normalize();
  }

  private Set<String> storedOrigins() {
    Set<String> set = new LinkedHashSet<>();
    if (store != null && Files.isReadable(store)) {
      Properties p = new Properties();
      try (InputStream in = Files.newInputStream(store)) {
        p.load(in);
        for (String key : p.stringPropertyNames()) {
          if (Boolean.parseBoolean(p.getProperty(key))) {
            set.add(key);
          }
        }
      } catch (IOException e) {
        LOGGER.warn("Cannot read the trusted origins {}", store, e);
      }
    }
    return set;
  }

  private void storeOrigin(String origin) {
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
      p.setProperty(origin, Boolean.TRUE.toString());
      Files.createDirectories(store.getParent());
      try (OutputStream out = Files.newOutputStream(store)) {
        p.store(out, "Origins allowed to provide the Weasis configuration and plugins"); // NON-NLS
      }
    } catch (IOException e) {
      LOGGER.warn("Cannot store the trusted origin {}", origin, e);
    }
  }

  private static Decision askUser(String origin) {
    if (GraphicsEnvironment.isHeadless()) {
      return Decision.REFUSE;
    }
    AtomicReference<Decision> result = new AtomicReference<>(Decision.REFUSE);
    Runnable ask =
        () -> {
          String[] options = {
            Messages.getString("OriginPolicy.once"),
            Messages.getString("OriginPolicy.always"),
            Messages.getString("OriginPolicy.refuse")
          };
          JOptionPane pane =
              new JOptionPane(
                  Messages.format("OriginPolicy.msg", origin),
                  JOptionPane.WARNING_MESSAGE,
                  JOptionPane.DEFAULT_OPTION,
                  null,
                  options,
                  options[2]);
          JDialog dialog = pane.createDialog(null, Messages.getString("OriginPolicy.title"));
          dialog.setAlwaysOnTop(true); // The browser that opened the link is in front
          dialog.setVisible(true);
          dialog.dispose();
          Object choice = pane.getValue();
          if (options[0].equals(choice)) {
            result.set(Decision.ONCE);
          } else if (options[1].equals(choice)) {
            result.set(Decision.ALWAYS);
          }
        };
    try {
      if (SwingUtilities.isEventDispatchThread()) {
        ask.run();
      } else {
        SwingUtilities.invokeAndWait(ask);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (InvocationTargetException e) {
      LOGGER.error("Cannot ask for the origin {}", origin, e);
    }
    return result.get();
  }
}
