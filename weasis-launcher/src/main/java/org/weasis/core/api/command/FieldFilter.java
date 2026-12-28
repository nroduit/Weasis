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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps the named fields of a JSON answer and drops the rest, so a caller with a small context pays
 * for what it reads. A field is a key, or a path of keys joined by dots; an array on the way is
 * crossed, the path applying to each of its entries. The values kept are copied as written: no
 * number is reformatted.
 */
public final class FieldFilter {

  private FieldFilter() {}

  /** A value of the answer: an object, an array, or the text of anything else. */
  private sealed interface Node {}

  private record ObjectNode(Map<String, Node> members) implements Node {}

  private record ArrayNode(List<Node> items) implements Node {}

  private record Scalar(String text) implements Node {}

  /** The fields of a {@code --fields} value: separated by commas, blanks ignored. */
  public static List<String> parse(String value) {
    List<String> fields = new ArrayList<>();
    for (String field : value.split(",")) {
      if (!field.isBlank()) {
        fields.add(field.strip());
      }
    }
    if (fields.isEmpty()) {
      throw new IllegalArgumentException("--fields names one field at least");
    }
    return fields;
  }

  /**
   * {@code body} with only {@code fields}, as compact JSON. A body that is not a JSON object or
   * array is returned as it is, and so is one that holds none of the fields: the verb has already
   * done its work, and the whole answer shows the caller the fields there are.
   */
  public static String apply(String body, List<String> fields) {
    String text = body == null ? "" : body.strip();
    if (!text.startsWith("{") && !text.startsWith("[")) {
      return body;
    }
    Node root;
    try {
      Parser parser = new Parser(text);
      root = parser.value();
      parser.end();
    } catch (IllegalStateException | IndexOutOfBoundsException e) {
      return body;
    }
    List<List<String>> paths = new ArrayList<>();
    for (String field : fields) {
      paths.add(List.of(field.split("\\."))); // NON-NLS
    }
    boolean[] found = new boolean[1];
    Node kept = keep(root, paths, found);
    if (!found[0]) {
      // the verb has done its work: the whole answer, which shows the fields there are
      return body;
    }
    StringBuilder out = new StringBuilder(text.length());
    write(kept, out);
    return out.toString();
  }

  private static Node keep(Node node, List<List<String>> paths, boolean[] found) {
    switch (node) {
      case ArrayNode array -> {
        List<Node> items = new ArrayList<>(array.items().size());
        for (Node item : array.items()) {
          items.add(keep(item, paths, found));
        }
        return new ArrayNode(items);
      }
      case ObjectNode object -> {
        Map<String, Node> members = new LinkedHashMap<>();
        for (Map.Entry<String, Node> member : object.members().entrySet()) {
          List<List<String>> deeper = new ArrayList<>();
          boolean whole = false;
          for (List<String> path : paths) {
            if (path.getFirst().equals(member.getKey())) {
              if (path.size() == 1) {
                whole = true;
              } else {
                deeper.add(path.subList(1, path.size()));
              }
            }
          }
          if (whole) {
            found[0] = true;
            members.put(member.getKey(), member.getValue());
          } else if (!deeper.isEmpty()) {
            members.put(member.getKey(), keep(member.getValue(), deeper, found));
          }
        }
        return new ObjectNode(members);
      }
      case Scalar scalar -> {
        return scalar;
      }
    }
  }

  private static void write(Node node, StringBuilder out) {
    switch (node) {
      case Scalar scalar -> out.append(scalar.text());
      case ArrayNode array -> {
        out.append('[');
        for (int i = 0; i < array.items().size(); i++) {
          if (i > 0) {
            out.append(',');
          }
          write(array.items().get(i), out);
        }
        out.append(']');
      }
      case ObjectNode object -> {
        out.append('{');
        boolean first = true;
        for (Map.Entry<String, Node> member : object.members().entrySet()) {
          if (!first) {
            out.append(',');
          }
          first = false;
          out.append('"').append(JsonWriter.escape(member.getKey())).append("\":"); // NON-NLS
          write(member.getValue(), out);
        }
        out.append('}');
      }
    }
  }

  /** Reads the structure of a JSON text and keeps every scalar as the text it was written with. */
  private static final class Parser {
    private final String text;
    private int at;

    Parser(String text) {
      this.text = text;
    }

    Node value() {
      blanks();
      char c = text.charAt(at);
      if (c == '{') {
        return object();
      }
      if (c == '[') {
        return array();
      }
      int start = at;
      if (c == '"') {
        string();
      } else {
        while (at < text.length() && ",]}".indexOf(text.charAt(at)) < 0) { // NON-NLS
          at++;
        }
      }
      String scalar = text.substring(start, at).strip();
      if (scalar.isEmpty()) {
        throw new IllegalStateException("value expected at " + start);
      }
      return new Scalar(scalar);
    }

    void end() {
      blanks();
      if (at != text.length()) {
        throw new IllegalStateException("text after the value at " + at);
      }
    }

    private Node object() {
      Map<String, Node> members = new LinkedHashMap<>();
      at++;
      blanks();
      if (text.charAt(at) == '}') {
        at++;
        return new ObjectNode(members);
      }
      while (true) {
        blanks();
        String key = unescape(string());
        blanks();
        expect(':');
        members.put(key, value());
        blanks();
        if (text.charAt(at) == ',') {
          at++;
        } else {
          expect('}');
          return new ObjectNode(members);
        }
      }
    }

    private Node array() {
      List<Node> items = new ArrayList<>();
      at++;
      blanks();
      if (text.charAt(at) == ']') {
        at++;
        return new ArrayNode(items);
      }
      while (true) {
        items.add(value());
        blanks();
        if (text.charAt(at) == ',') {
          at++;
        } else {
          expect(']');
          return new ArrayNode(items);
        }
      }
    }

    /** Passes a string and returns what is between its quotes, escapes left as written. */
    private String string() {
      expect('"');
      int start = at;
      while (text.charAt(at) != '"') {
        at += text.charAt(at) == '\\' ? 2 : 1;
      }
      at++;
      return text.substring(start, at - 1);
    }

    private static String unescape(String raw) {
      if (raw.indexOf('\\') < 0) {
        return raw;
      }
      StringBuilder out = new StringBuilder(raw.length());
      for (int i = 0; i < raw.length(); i++) {
        char c = raw.charAt(i);
        if (c != '\\') {
          out.append(c);
          continue;
        }
        char next = raw.charAt(++i);
        switch (next) {
          case 'n' -> out.append('\n');
          case 't' -> out.append('\t');
          case 'r' -> out.append('\r');
          case 'b' -> out.append('\b');
          case 'f' -> out.append('\f');
          case 'u' -> {
            out.append((char) Integer.parseInt(raw.substring(i + 1, i + 5), 16));
            i += 4;
          }
          default -> out.append(next);
        }
      }
      return out.toString();
    }

    private void expect(char c) {
      if (text.charAt(at) != c) {
        throw new IllegalStateException(c + " expected at " + at);
      }
      at++;
    }

    private void blanks() {
      while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
        at++;
      }
    }
  }
}
