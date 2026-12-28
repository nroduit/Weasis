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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Append-only JSON Lines log of the command calls of a remote caller and of a {@code weasis://}
 * link or a configuration service: names and statuses only, never argument values, so identifiers
 * cannot land in the log.
 *
 * <p>The full trace ({@code weasis.commands.remote.audit=full}) is the opt-in exception, meant for
 * analyzing what an automated caller chose to do: a line then also carries the argument values, the
 * label of the caller's session, the error text and the start of the answer, and the help requests
 * and the calls refused before a verb ran get a line too. Such a file may hold identifiers, which
 * is why this mode is never the default.
 */
public final class CommandAudit {
  private static final Logger LOGGER = LoggerFactory.getLogger(CommandAudit.class);
  public static final String ENABLED_PROP = "weasis.commands.remote.audit";

  /** How many characters of an answer a full trace line keeps; 0 keeps the length only. */
  public static final String BODY_MAX_PROP = "weasis.commands.remote.audit.body.max";

  static final int DEFAULT_BODY_MAX = 8192;
  static final int MAX_SESSION_LENGTH = 64;

  /** What a line carries. */
  public enum Mode {
    /** Nothing is written. */
    OFF,
    /** Names and statuses only: the default. */
    NAMES,
    /** Argument values, session label and answers too: opt-in, may hold identifiers. */
    FULL;

    /** {@code false} is off, {@code full} the full trace, anything else the default. */
    public static Mode of(String value) {
      String v = value == null ? "" : value.trim();
      if ("false".equalsIgnoreCase(v)) {
        return OFF;
      }
      return "full".equalsIgnoreCase(v) ? FULL : NAMES; // NON-NLS
    }
  }

  private static final String HIDDEN = "***";

  /** The options whose value is an HTTP header line, in any namespace. */
  private static final java.util.regex.Pattern HEADER_OPTION =
      java.util.regex.Pattern.compile("(-H|--[a-z-]*header)(=.*)?"); // NON-NLS

  private static final java.util.regex.Pattern URL_USER =
      java.util.regex.Pattern.compile("(?<=://)[^/@\\s]+@");

  private static final java.util.regex.Pattern QUERY_TOKEN =
      java.util.regex.Pattern.compile(
          "(?i)([?&](?:access_token|id_token|token|api_key|apikey|key|password|secret|sig"
              + "|signature)=)[^&\\s]+"); // NON-NLS

  /** The label the caller gave to its session, bound while its command runs. */
  private static final ScopedValue<String> SESSION = ScopedValue.newInstance();

  private final Path directory;
  private final Mode mode;
  private final int bodyMax;

  public CommandAudit(Path directory) {
    this(directory, Mode.of(System.getProperty(ENABLED_PROP)), bodyMaxProperty());
    if (isFull()) {
      LOGGER.warn(
          "The command audit keeps a full trace ({}=full): the files of {} hold the argument"
              + " values and the answers of the remote commands, which may contain identifiers",
          ENABLED_PROP,
          directory);
    }
  }

  public CommandAudit(Path directory, boolean enabled) {
    this(directory, enabled ? Mode.NAMES : Mode.OFF);
  }

  public CommandAudit(Path directory, Mode mode) {
    this(directory, mode, DEFAULT_BODY_MAX);
  }

  public CommandAudit(Path directory, Mode mode, int bodyMax) {
    this.directory = directory;
    this.mode = directory == null || mode == null ? Mode.OFF : mode;
    this.bodyMax = Math.max(0, bodyMax);
  }

  public static CommandAudit disabled() {
    return new CommandAudit(null, false);
  }

  public boolean isEnabled() {
    return mode != Mode.OFF;
  }

  /** Whether the lines carry the argument values and the answers. */
  public boolean isFull() {
    return mode == Mode.FULL;
  }

  public Mode mode() {
    return mode;
  }

  private static int bodyMaxProperty() {
    try {
      return Integer.parseInt(System.getProperty(BODY_MAX_PROP, "" + DEFAULT_BODY_MAX).trim());
    } catch (NumberFormatException e) {
      return DEFAULT_BODY_MAX;
    }
  }

  /**
   * Runs {@code op} for a caller that named its session: the lines of a full trace written
   * meanwhile on this thread, those of the steps of a script included, carry the label.
   */
  /** The session label bound to this thread, or an empty string: to carry it to another thread. */
  public static String session() {
    return SESSION.isBound() ? SESSION.get() : "";
  }

  public static <T, X extends Throwable> T withSession(
      String session, ScopedValue.CallableOp<T, X> op) throws X {
    String label = sessionLabel(session);
    return label.isEmpty() ? op.call() : ScopedValue.where(SESSION, label).call(op);
  }

  /** A label is one short printable line; whatever else the caller sent is dropped. */
  static String sessionLabel(String session) {
    if (session == null) {
      return "";
    }
    String label =
        session
            .codePoints()
            .filter(c -> !Character.isISOControl(c))
            .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
            .toString()
            .strip();
    return label.length() > MAX_SESSION_LENGTH ? label.substring(0, MAX_SESSION_LENGTH) : label;
  }

  public synchronized void record(
      CommandOrigin origin,
      String namespace,
      String verb,
      String[] args,
      CommandResult result,
      long durationMillis) {
    if (mode == Mode.OFF) {
      return;
    }
    String line =
        "{\"time\":\""
            + Instant.now()
            + "\",\"origin\":\""
            + origin
            + "\",\"namespace\":\""
            + escape(namespace)
            + "\",\"verb\":\""
            + escape(verb)
            + "\",\"options\":"
            + jsonArray(optionNames(args))
            + ",\"status\":"
            + result.status()
            + ",\"durationMs\":"
            + durationMillis
            + ",\"files\":"
            + jsonArray(result.files().stream().map(Path::toString).toList())
            + policy(result)
            + (mode == Mode.FULL ? trace(args, result) : "")
            + "}\n";
    try {
      Files.createDirectories(directory);
      Path file = directory.resolve("commands-" + LocalDate.now(ZoneOffset.UTC) + ".jsonl");
      Files.writeString(
          file, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (IOException e) {
      LOGGER.warn("Cannot write the command audit line", e);
    }
  }

  /**
   * What only a full trace keeps: the argument values as the caller sent them, its session label,
   * whether the call is a step of a script or a verb run by another one, the error text and the
   * start of the answer the caller read before its next call.
   */
  private String trace(String[] args, CommandResult result) {
    StringBuilder sb = new StringBuilder();
    sb.append(",\"args\":").append(jsonArray(redacted(args)));
    if (SESSION.isBound()) {
      sb.append(",\"session\":\"").append(escape(SESSION.get())).append('"');
    }
    if (CommandContext.isNested()) {
      sb.append(",\"nested\":true");
    }
    if (!result.error().isEmpty()) {
      sb.append(",\"error\":\"")
          .append(escape(clip(result.error(), Math.max(bodyMax, 1024))))
          .append('"');
    }
    String body = result.body();
    sb.append(",\"bodyChars\":").append(body.length());
    if (bodyMax > 0 && !body.isEmpty()) {
      sb.append(",\"body\":\"").append(escape(clip(body, bodyMax))).append('"');
    }
    return sb.toString();
  }

  /**
   * The arguments of a full trace without the credentials they may carry: the value of an HTTP
   * header ({@code --header "Authorization: Bearer ..."} keeps the header name), the user and
   * password inside a URL and the usual token parameters of a query string. What a caller chose is
   * still readable; what would let someone else sign in is not kept in a log file.
   */
  static List<String> redacted(String[] args) {
    if (args == null) {
      return List.of();
    }
    List<String> out = new java.util.ArrayList<>(args.length);
    boolean headerValue = false;
    for (String arg : args) {
      String value = arg;
      if (headerValue) {
        value = headerName(arg);
        headerValue = false;
      } else if (HEADER_OPTION.matcher(arg).matches()) {
        int eq = arg.indexOf('=');
        if (eq < 0) {
          headerValue = true;
        } else {
          value = arg.substring(0, eq + 1) + headerName(arg.substring(eq + 1));
        }
      }
      value = URL_USER.matcher(value).replaceAll(HIDDEN + "@");
      value = QUERY_TOKEN.matcher(value).replaceAll("$1" + HIDDEN);
      out.add(value);
    }
    return out;
  }

  /** {@code Name: value} without its value; a value that is no header line is kept. */
  private static String headerName(String header) {
    int colon = header.indexOf(':');
    return colon <= 0 ? header : header.substring(0, colon + 1) + " " + HIDDEN;
  }

  private static String clip(String text, int max) {
    if (text.length() <= max) {
      return text;
    }
    // never cut a surrogate pair in two
    int end = Character.isHighSurrogate(text.charAt(max - 1)) ? max - 1 : max;
    return text.substring(0, end);
  }

  /** The policy key of a refusal, so a site can see what its policy closed and how often. */
  static String policy(CommandResult result) {
    if (result.status() != CommandResult.FORBIDDEN) {
      return "";
    }
    String key = CommandPolicy.Refusal.keyOf(result.error().lines().findFirst().orElse(""));
    return key == null ? "" : ",\"policy\":\"" + escape(key) + "\""; // NON-NLS
  }

  static List<String> optionNames(String[] args) {
    if (args == null) {
      return List.of();
    }
    return Arrays.stream(args)
        .filter(a -> a.startsWith("-") && a.length() > 1)
        .map(a -> a.contains("=") ? a.substring(0, a.indexOf('=')) : a)
        .toList();
  }

  private static String jsonArray(List<String> values) {
    return values.stream()
        .map(v -> "\"" + escape(v) + "\"")
        .collect(Collectors.joining(",", "[", "]"));
  }

  static String escape(String s) {
    return JsonWriter.escape(s);
  }
}
