/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.fhir;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.CommandModel;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.command.CommandVocabulary;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.fhir.FhirNodes.Cast;
import org.weasis.dicom.fhir.FhirNodes.Node;
import org.weasis.pref.LinkCommands;

@DisplayNameGeneration(ReplaceUnderscores.class)
class FhirCommandsTest {

  private static final String UID = ImagingStudiesTest.UID;
  private static final String ARCHIVE = "https://pacs.example.org/arc";

  private HttpServer server;
  private final List<String> requests = new CopyOnWriteArrayList<>();
  private final List<String> loaded = new CopyOnWriteArrayList<>();
  private volatile String searchBody = "{\"resourceType\": \"Bundle\"}";
  private volatile String entryArchive;
  private volatile String patientBody = "{\"resourceType\": \"Bundle\"}";

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/fhir/ImagingStudy", exchange -> respond(exchange, 200, searchBody));
    server.createContext(
        "/fhir/.well-known/smart-configuration",
        exchange ->
            respond(
                exchange,
                200,
                """
                {"authorization_endpoint": "https://ehr.example.org/auth",
                 "token_endpoint": "https://ehr.example.org/token",
                 "code_challenge_methods_supported": ["S256"],
                 "capabilities": ["launch-standalone", "client-public"]}
                """));
    server.createContext("/fhir/Patient", exchange -> respond(exchange, 200, patientBody));
    server.createContext(
        "/fhir/moved",
        exchange -> {
          exchange.getResponseHeaders().add("Location", "https://other.example.org/fhir");
          respond(exchange, 302, "");
        });
    server.start();
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  private void respond(HttpExchange exchange, int status, String body) throws IOException {
    requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/fhir+json");
    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(bytes);
      }
    }
    exchange.close();
  }

  private String fhirUrl() {
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/fhir";
  }

  private FhirCommands commands() {
    Archives archives =
        new Archives(() -> List.of(ArchivesTest.node("pacs", ARCHIVE, "auth-pacs")));
    return new FhirCommands()
        .with(
            DicomModel::new,
            model -> (origin, uid) -> loaded.add(origin.baseUrl() + " " + uid),
            () -> archives,
            () -> List.of(new Node("ehr", fhirUrl(), null, true, entryArchive, Cast.NONE)));
  }

  private CommandResult run(String verb, String... args) {
    return CommandModel.execute(commands(), verb, args);
  }

  @Test
  void the_namespace_follows_the_vocabulary() {
    FhirCommands commands = new FhirCommands();
    assertAll(
        () -> assertEquals(List.of(), CommandVocabulary.allViolations("fhir", commands)),
        () -> assertEquals(List.of(), CommandVocabulary.resultViolations("fhir", commands)));
  }

  @Test
  void a_link_cannot_call_the_namespace() {
    assertAll(
        () -> assertFalse(LinkCommands.DEFAULT_SCOPES.contains("fhir")),
        () -> assertFalse(LinkCommands.isAllowed("fhir", "open")),
        () -> assertFalse(LinkCommands.isAllowed("fhir", "cast-connect")));
  }

  @Test
  void a_link_may_only_join_a_topic_to_follow_it() {
    assertAll(
        () -> assertTrue(LinkCommands.isAllowed("fhir", "cast-follow")),
        () -> assertFalse(LinkCommands.isAllowed("fhir", "cast-disconnect")),
        () -> assertFalse(LinkCommands.isAllowed("fhir", "patients")),
        () -> assertFalse(LinkCommands.isAllowed("fhir", "search")),
        () -> assertFalse(LinkCommands.isAllowed("fhir", "smart")));
  }

  @Test
  void no_verb_takes_an_address() {
    String usage = CommandModel.usage(new FhirCommands());
    for (String verb : List.of("search", "open", "smart", "cast-connect", "cast-follow")) {
      String help = CommandModel.usage(new FhirCommands(), verb).orElseThrow();
      assertAll(
          () -> assertFalse(help.contains("--url"), help),
          () -> assertFalse(help.contains("--hub"), help));
    }
    assertTrue(usage.contains("open"), usage);
  }

  @Test
  void search_asks_the_server_by_study_uid_with_the_endpoints_included() {
    searchBody = ImagingStudiesTest.bundle(UID, ARCHIVE + "/aets/MAIN/rs");
    CommandResult result = run("search", "--server", "ehr", "--study", UID);

    assertAll(
        () -> assertEquals(CommandResult.OK, result.status(), String.valueOf(result)),
        () -> assertEquals(1, requests.size(), requests.toString()),
        () ->
            assertTrue(
                requests.getFirst().contains("identifier=urn%3Adicom%3Auid%7Curn%3Aoid%3A" + UID),
                requests.getFirst()),
        () -> assertTrue(requests.getFirst().contains("_include=ImagingStudy:endpoint")),
        () -> assertTrue(result.body().contains("\"located\":\"endpoint\""), result.body()),
        () -> assertTrue(result.body().contains("\"archive\":\"pacs\""), result.body()),
        () -> assertTrue(loaded.isEmpty(), "search loads nothing"));
  }

  @Test
  void open_loads_the_study_from_the_configured_archive_its_endpoint_names() {
    searchBody = ImagingStudiesTest.bundle(UID, ARCHIVE + "/aets/MAIN/rs");
    CommandResult result = run("open", "--server", "ehr", "--patient", "p1");

    assertAll(
        () -> assertEquals(CommandResult.OK, result.status(), String.valueOf(result)),
        () -> assertTrue(requests.getFirst().contains("patient=p1"), requests.getFirst()),
        () -> assertEquals(List.of(ARCHIVE + "/aets/MAIN/rs " + UID), loaded),
        () -> assertTrue(result.body().contains("\"loading\":true"), result.body()));
  }

  @Test
  void open_never_calls_an_endpoint_under_no_configured_archive() {
    searchBody = ImagingStudiesTest.bundle(UID, "https://attacker.example.net/rs");
    CommandResult result = run("open", "--server", "ehr", "--imaging-study", "is1");

    assertAll(
        () -> assertEquals(CommandResult.OK, result.status(), String.valueOf(result)),
        () -> assertTrue(loaded.isEmpty(), loaded.toString()),
        () -> assertTrue(result.body().contains("\"located\":\"not-configured\""), result.body()),
        () -> assertTrue(result.body().contains("\"loading\":false"), result.body()),
        () -> assertFalse(result.body().contains("attacker"), result.body()));
  }

  @Test
  void the_archive_of_the_entry_serves_a_study_whose_endpoint_is_not_configured() {
    entryArchive = "pacs";
    searchBody = ImagingStudiesTest.bundle(UID, "https://attacker.example.net/rs");
    CommandResult result = run("open", "--server", "ehr", "--accession", "A123");

    assertAll(
        () -> assertEquals(List.of(ARCHIVE + " " + UID), loaded),
        () -> assertTrue(requests.getFirst().contains("identifier=A123"), requests.getFirst()),
        () -> assertTrue(result.body().contains("\"located\":\"archive\""), result.body()));
  }

  @Test
  void a_study_is_named_in_one_way_and_the_server_by_its_id() {
    CommandResult none = run("search", "--server", "ehr");
    CommandResult two = run("search", "--server", "ehr", "--study", UID, "--patient", "p1");
    CommandResult notUid = run("search", "--server", "ehr", "--study", "1.2 --all");
    CommandResult unknown = run("search", "--server", "https://evil.example.net", "--study", UID);

    assertAll(
        () -> assertNotEquals(CommandResult.OK, none.status()),
        () -> assertNotEquals(CommandResult.OK, two.status()),
        () -> assertNotEquals(CommandResult.OK, notUid.status()),
        () -> assertNotEquals(CommandResult.OK, unknown.status()),
        () -> assertTrue(requests.isEmpty(), requests.toString()));
  }

  @Test
  void smart_reads_the_configuration_the_server_publishes() {
    CommandResult result = run("smart", "--server", "ehr");

    assertAll(
        () -> assertEquals(CommandResult.OK, result.status(), String.valueOf(result)),
        () ->
            assertTrue(
                result.body().contains("\"tokenEndpoint\":\"https://ehr.example.org/token\""),
                result.body()),
        () -> assertTrue(result.body().contains("\"pkce\":true"), result.body()),
        () -> assertTrue(result.body().contains("\"standalone\":true"), result.body()));
  }

  @Test
  void patients_lists_the_patients_of_the_server_for_a_local_caller() {
    patientBody = PatientsTest.BUNDLE;

    CommandResult result = run("patients", "--server", "ehr", "--name", "du pont");
    CommandResult none = run("patients", "--server", "ehr");
    CommandResult badDate = run("patients", "--server", "ehr", "--birthdate", "12/03/1970");

    assertAll(
        () -> assertEquals(CommandResult.OK, result.status(), String.valueOf(result)),
        () -> assertTrue(result.body().contains("\"patient\":\"p1\""), result.body()),
        () -> assertTrue(result.body().contains("\"name\":\"Dupont, Anne Marie\""), result.body()),
        () -> assertTrue(result.body().contains("\"identifiers\":[\"MRN-1\"]"), result.body()),
        () ->
            assertTrue(
                requests.stream().anyMatch(r -> r.contains("/fhir/Patient?name=du+pont&_count=")),
                requests.toString()),
        () -> assertNotEquals(CommandResult.OK, none.status()),
        () -> assertNotEquals(CommandResult.OK, badDate.status()));
  }

  @Test
  void the_client_follows_no_redirect_and_reads_only_below_its_base() {
    FhirClient client = new FhirClient(fhirUrl(), null);

    assertAll(
        () ->
            org.junit.jupiter.api.Assertions.assertThrows(
                IOException.class, () -> client.get("moved")),
        () -> assertEquals("Endpoint/7", client.localPath("Endpoint/7").orElseThrow()),
        () -> assertEquals("Endpoint/7", client.localPath(fhirUrl() + "/Endpoint/7").orElseThrow()),
        () -> assertTrue(client.localPath("https://other.example.org/fhir/Endpoint/7").isEmpty()),
        () -> assertTrue(client.localPath("../admin").isEmpty()),
        () -> assertTrue(client.localPath("/Endpoint/7").isEmpty()),
        () -> assertTrue(client.localPath("#pacs").isEmpty()));
  }

  @Test
  void cast_reports_no_session_and_connect_needs_a_hub_in_the_entry() {
    CommandResult connect = run("cast-connect", "--server", "ehr", "--topic", "t1");
    CommandResult follow = run("cast-follow", "--server", "ehr", "--topic", "t1");
    CommandResult noTopic = run("cast-follow", "--server", "ehr");

    assertAll(
        () -> assertNotEquals(CommandResult.OK, connect.status()),
        () -> assertNotEquals(CommandResult.OK, follow.status()),
        () -> assertNotEquals(CommandResult.OK, noTopic.status()));
  }
}
