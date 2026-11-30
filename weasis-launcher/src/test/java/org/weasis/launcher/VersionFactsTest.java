/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.launcher;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.formdev.flatlaf.json.Json;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.weasis.launcher.VersionFacts.Agent;
import org.weasis.launcher.VersionFacts.Version;

/** Runs the golden cases a package server shares with the launcher. */
class VersionFactsTest {

  private static Map<String, Object> cases;

  @BeforeAll
  @SuppressWarnings("unchecked")
  static void read() throws Exception {
    try (Reader reader =
        new InputStreamReader(
            VersionFactsTest.class.getResourceAsStream("/version-facts-cases.json"),
            StandardCharsets.UTF_8)) {
      cases = (Map<String, Object>) Json.parse(reader);
    }
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> list(Object value) {
    return (List<Map<String, Object>>) value;
  }

  // The JSON reader of the launcher gives every scalar as text, null included

  private static boolean absent(Object value) {
    return value == null || "null".equals(value);
  }

  private static String text(Object value) {
    return absent(value) ? null : value.toString();
  }

  private static int number(Object value) {
    return Integer.parseInt(value.toString());
  }

  private static int[] ints(Object value) {
    return ((List<?>) value).stream().mapToInt(VersionFactsTest::number).toArray();
  }

  @Test
  void limitsAreTheOnesOfTheFixture() {
    Map<?, ?> limits = (Map<?, ?>) cases.get("limits");
    assertEquals(VersionFacts.MAX_VERSION_LENGTH, number(limits.get("version")));
    assertEquals(VersionFacts.MAX_AGENT_LENGTH, number(limits.get("agent")));
    assertEquals(VersionFacts.MAX_MODULES_LENGTH, number(limits.get("modules")));
    assertTrue(VersionFacts.parseAgent("Weasis/5.0.0 (" + "x".repeat(1024) + ")").error() != null);
    assertTrue(VersionFacts.parseModules("a,".repeat(2049)).isEmpty());
    assertTrue(VersionFacts.parse(null).isEmpty());
    assertTrue(VersionFacts.parseAgent(null).foreign());
    assertTrue(VersionFacts.parseModules(null).isEmpty());
  }

  @Test
  void versionsSplitIntoNumericPartAndQualifier() {
    for (Map<String, Object> c : list(cases.get("versions"))) {
      String in = (String) c.get("in");
      Optional<Version> version = VersionFacts.parse(in);
      if (absent(c.get("numeric"))) {
        assertTrue(version.isEmpty(), in);
      } else {
        assertTrue(version.isPresent(), in);
        assertArrayEquals(ints(c.get("numeric")), version.get().numeric(), in);
        assertEquals(c.get("qualifier"), version.get().qualifier(), in);
      }
    }
  }

  @Test
  void versionsCompareByTheirNumericPart() {
    for (Map<String, Object> c : list(cases.get("order"))) {
      Version a = VersionFacts.parse((String) c.get("a")).orElseThrow();
      Version b = VersionFacts.parse((String) c.get("b")).orElseThrow();
      int expected = number(c.get("compare"));
      assertEquals(expected, Integer.signum(a.compareNumeric(b)), a + " / " + b);
      assertEquals(-expected, Integer.signum(b.compareNumeric(a)), b + " / " + a);
      assertEquals(
          Optional.of(expected < 0),
          VersionFacts.isBelow((String) c.get("a"), (String) c.get("b")));
    }
    assertTrue(VersionFacts.isBelow("5.0.0.0.1", "5.0.0").isEmpty());
    assertTrue(VersionFacts.isBelow("5.0.0", null).isEmpty());
  }

  @Test
  void agentStringsGiveTheFactsOfTheClient() {
    for (Map<String, Object> c : list(cases.get("agents"))) {
      String in = (String) c.get("in");
      Agent agent = VersionFacts.parseAgent(in);
      switch ((String) c.get("status")) {
        case "foreign" -> assertTrue(agent.foreign(), in);
        case "error" -> {
          assertNotNull(agent.error(), in);
          assertNull(agent.client(), in);
        }
        default -> {
          assertNull(agent.error(), in);
          assertEquals(c.get("client"), agent.client().toString(), in);
          assertEquals(text(c.get("profile")), agent.profile(), in);
          assertEquals(text(c.get("revision")), agent.revision(), in);
          assertEquals(Boolean.parseBoolean(text(c.get("preSplit"))), agent.preSplit(), in);
          assertEquals(absent(c.get("jdk")) ? null : number(c.get("jdk")), agent.jdk(), in);
          if (absent(c.get("bootstrap"))) {
            assertNull(agent.bootstrapMin(), in);
          } else {
            assertArrayEquals(
                ints(c.get("bootstrap")),
                new int[] {agent.bootstrapMin(), agent.bootstrapMax()},
                in);
          }
        }
      }
    }
  }

  @Test
  void moduleHeadersAreSortedAndDeduplicated() {
    for (Map<String, Object> c : list(cases.get("modules"))) {
      String in = (String) c.get("in");
      assertEquals(
          absent(c.get("out")) ? Optional.empty() : Optional.of(c.get("out")),
          VersionFacts.parseModules(in).map(l -> (Object) l),
          in);
    }
  }

  @Test
  void theSameFactsGiveTheSameKey() {
    for (Map<String, Object> c : list(cases.get("canonical"))) {
      String a = key((Map<?, ?>) c.get("a"));
      String b = key((Map<?, ?>) c.get("b"));
      assertEquals(Boolean.parseBoolean(text(c.get("same"))), a.equals(b), a + " / " + b);
    }
  }

  private static String key(Map<?, ?> side) {
    return VersionFacts.canonical(
        VersionFacts.parseAgent(text(side.get("agent"))),
        VersionFacts.parseModules(text(side.get("modules"))).orElse(null));
  }

  /** The agent the launcher builds is one the grammar reads back. */
  @Test
  void theAgentOfTheBootstrapContractIsReadable() {
    Agent agent =
        VersionFacts.parseAgent(
            "Weasis/5.0.0 (Linux; 7.0.0; amd64; pf:default; rv:5.0.0-SNAPSHOT; jv:"
                + Runtime.version().feature()
                + "; bp:"
                + BootstrapContract.PROTOCOL_MAX
                + ") Java/25");
    assertEquals(Runtime.version().feature(), agent.jdk());
    assertEquals(BootstrapContract.PROTOCOL_MAX, agent.bootstrapMax());
    assertFalse(agent.preSplit());
  }

  /**
   * The selection a server makes, replayed with the check the launcher applies to a served
   * configuration: both sides must agree on which package a client runs.
   */
  @Test
  void theNewestPackageWhoseRequirementsHoldIsServed() {
    Map<?, ?> selection = (Map<?, ?>) cases.get("selection");
    List<Map<String, Object>> packages = list(selection.get("packages"));
    for (Map<String, Object> client : list(selection.get("clients"))) {
      Agent agent = VersionFacts.parseAgent((String) client.get("agent"));
      Set<String> modules =
          new HashSet<>(VersionFacts.parseModules(text(client.get("modules"))).orElse(List.of()));
      String served =
          packages.stream()
              .filter(p -> version(p).major() == agent.client().major())
              .sorted(
                  Comparator.comparing(VersionFactsTest::version, Version::compareNumeric)
                      .reversed())
              .filter(p -> satisfied(p, agent, modules))
              .map(p -> (String) p.get("version"))
              .findFirst()
              .orElse(null);
      assertEquals(text(client.get("served")), served, (String) client.get("about"));
    }
  }

  private static Version version(Map<String, Object> pack) {
    return VersionFacts.parse((String) pack.get("version")).orElseThrow();
  }

  private static boolean satisfied(Map<String, Object> pack, Agent agent, Set<String> modules) {
    if (agent.jdk() == null || agent.bootstrapMin() == null) {
      return false;
    }
    for (int protocol = agent.bootstrapMin(); protocol <= agent.bootstrapMax(); protocol++) {
      if (BootstrapContract.unsatisfiedRequirements(
              (String) pack.get("jdk"),
              (String) pack.get("modules"),
              (String) pack.get("bootstrap"),
              agent.jdk(),
              modules,
              protocol)
          .isEmpty()) {
        return true;
      }
    }
    return false;
  }
}
