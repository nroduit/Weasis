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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import jakarta.json.JsonObject;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.event.Event;
import org.weasis.core.api.event.EventBus;
import org.weasis.core.api.event.EventFilter;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.fhir.FhirNodes.Cast;
import org.weasis.dicom.fhir.FhirNodes.Node;

@DisplayNameGeneration(ReplaceUnderscores.class)
class FhirCastTest {

  private static final String UID = "1.2.826.0.1.3680043.8.498.77";
  private static final String TOPIC = "topic-1";

  private final List<JsonObject> published = new CopyOnWriteArrayList<>();
  private final List<String> acks = new CopyOnWriteArrayList<>();
  private final List<String> actions = new CopyOnWriteArrayList<>();
  private final EventBus bus = new EventBus();
  private volatile boolean masked;
  private volatile boolean opens = true;
  private FhirCast cast;

  @AfterEach
  void stop() {
    if (cast != null) {
      cast.close();
    }
  }

  /** A hub without a wire: it records what is published and never opens a channel. */
  private final class RecordingHub extends CastHub {
    RecordingHub() {
      super("https://hub.example.org/cast", TOPIC, null);
    }

    @Override
    String subscribe(String events, String channel) {
      return "wss://hub.example.org/ws/1";
    }

    @Override
    void unsubscribe(String channel) {
      // nothing to tell
    }

    @Override
    void publish(JsonObject notification) {
      published.add(notification);
    }

    @Override
    CompletableFuture<WebSocket> connect(String channel, WebSocket.Listener listener) {
      return CompletableFuture.completedFuture(socket());
    }
  }

  /** A socket that records the acknowledgements. */
  private WebSocket socket() {
    return (WebSocket)
        Proxy.newProxyInstance(
            WebSocket.class.getClassLoader(),
            new Class<?>[] {WebSocket.class},
            (proxy, method, args) -> {
              if ("sendText".equals(method.getName())) {
                acks.add(String.valueOf(args[0]));
                return CompletableFuture.completedFuture(proxy);
              }
              return null;
            });
  }

  private FhirCast session(boolean publish, boolean follow, boolean closeStudies) {
    Cast config =
        new Cast(
            "https://hub.example.org/cast",
            TOPIC,
            publish,
            follow,
            closeStudies,
            false,
            "urn:oid:1.2.3");
    Node node = new Node("ehr", "https://ehr.example.org/fhir", null, true, "pacs", config);
    FhirCast.Actions recorded =
        new FhirCast.Actions() {
          @Override
          public boolean open(String studyUid) {
            actions.add("open " + studyUid);
            return opens;
          }

          @Override
          public void close(String studyUid) {
            actions.add("close " + studyUid);
          }
        };
    BooleanSupplier mask = () -> masked;
    cast = new FhirCast(node, new RecordingHub(), bus, recorded, mask);
    return cast;
  }

  private static Event opened(String uid) {
    return Event.of("dicom:study.opened")
        .put("studyInstanceUID", uid)
        .identity("patientID", "P001", Event.PATIENT_ID)
        .build();
  }

  private static Event closed(String uid) {
    return Event.of("dicom:study.closed").put("studyInstanceUID", uid).build();
  }

  private static String hubEvent(String name, String topic, String uidValue) {
    return """
    {"timestamp": "2026-12-29T10:00:00Z", "id": "n-1",
     "event": {"hub.topic": "%s", "hub.event": "%s", "context": [
       {"key": "patient", "resource": {"resourceType": "Patient", "id": "p1"}},
       {"key": "study", "resource": {"resourceType": "ImagingStudy", "id": "is1",
         "identifier": [{"system": "urn:dicom:uid", "value": "%s"}]}}]}}
    """
        .formatted(topic, name, uidValue);
  }

  private void await(BooleanSupplier condition) throws InterruptedException {
    long end = System.currentTimeMillis() + 5000;
    while (!condition.getAsBoolean() && System.currentTimeMillis() < end) {
      Thread.sleep(10);
    }
    assertTrue(condition.getAsBoolean(), "condition not reached in time");
  }

  @Test
  void a_study_opened_here_is_sent_with_its_patient_and_its_uid() throws Exception {
    FhirCast session = session(true, false, false);
    session.onViewerEvent(opened(UID));
    session.onViewerEvent(closed(UID));

    JsonObject event = published.getFirst().getJsonObject("event");
    String text = published.getFirst().toString();
    assertAll(
        () -> assertEquals(2, published.size()),
        () -> assertEquals(TOPIC, event.getString("hub.topic")),
        () -> assertEquals("ImagingStudy-open", event.getString("hub.event")),
        () -> assertEquals(UID, FhirCast.studyOf(event)),
        () -> assertTrue(text.contains("\"value\":\"P001\""), text),
        () -> assertTrue(text.contains("\"system\":\"urn:oid:1.2.3\""), text),
        () ->
            assertEquals(
                "ImagingStudy-close",
                published.get(1).getJsonObject("event").getString("hub.event")),
        () -> assertTrue(published.get(1).toString().contains("P001")));
    await(() -> bus.recent(0, 10, EventFilter.parse("fhir:cast.sent")).size() == 2);
    Event audit = bus.recent(0, 10, EventFilter.parse("fhir:cast.sent")).getFirst();
    assertAll(
        () -> assertEquals(UID, audit.get("studyInstanceUID")),
        () -> assertEquals("hub.example.org", audit.get("hub")),
        () -> assertFalse(audit.payload().containsValue("P001"), "no identity in the audit event"));
  }

  @Test
  void nothing_is_sent_while_the_display_is_de_identified() {
    FhirCast session = session(true, false, false);
    masked = true;
    session.onViewerEvent(opened(UID));
    masked = false;
    session.onViewerEvent(closed(UID));

    assertAll(
        () -> assertTrue(published.isEmpty(), published.toString()),
        () -> assertTrue(session.toJson().build().toString().contains("\"withheld\":2")));
  }

  @Test
  void a_session_that_only_follows_sends_nothing() {
    FhirCast session = session(false, true, false);
    session.onViewerEvent(opened(UID));

    assertTrue(published.isEmpty());
  }

  @Test
  void a_study_opened_elsewhere_is_acknowledged_opened_here_and_not_sent_back() throws Exception {
    FhirCast session = session(true, true, false);
    session.start();
    session.onMessage(socket(), hubEvent("ImagingStudy-open", TOPIC, "urn:oid:" + UID));

    await(() -> actions.contains("open " + UID));
    session.onViewerEvent(opened(UID));
    assertAll(
        () -> assertEquals(1, acks.size()),
        () -> assertEquals("n-1", JsonUtil.readObject(acks.getFirst()).getString("id")),
        () -> assertEquals("200", JsonUtil.readObject(acks.getFirst()).getString("status")),
        () -> assertTrue(published.isEmpty(), "the opening the hub asked for is not sent back"));
  }

  @Test
  void the_event_the_hub_sends_back_to_its_requester_starts_nothing() throws Exception {
    FhirCast session = session(true, true, true);
    session.start();
    session.onViewerEvent(opened(UID));
    session.onMessage(socket(), hubEvent("imagingstudy-open", TOPIC, "urn:oid:" + UID));
    Thread.sleep(100);

    assertAll(
        () -> assertEquals(1, published.size()),
        () -> assertTrue(actions.isEmpty(), actions.toString()));
  }

  @Test
  void an_event_can_only_name_a_study_uid_of_the_joined_topic() throws Exception {
    FhirCast session = session(false, true, true);
    session.start();
    session.onMessage(socket(), hubEvent("ImagingStudy-open", TOPIC, "1.2 --all; dicom:unload"));
    session.onMessage(socket(), hubEvent("ImagingStudy-open", "other-topic", "urn:oid:" + UID));
    session.onMessage(socket(), hubEvent("Patient-open", TOPIC, "urn:oid:" + UID));
    session.onMessage(socket(), "not json");
    session.onMessage(socket(), "[1, 2]");
    Thread.sleep(100);

    assertTrue(actions.isEmpty(), actions.toString());
  }

  @Test
  void a_study_closed_elsewhere_is_unloaded_only_when_the_entry_says_so() throws Exception {
    FhirCast keeps = session(false, true, false);
    keeps.start();
    keeps.onViewerEvent(opened(UID));
    keeps.onMessage(socket(), hubEvent("ImagingStudy-close", TOPIC, "urn:oid:" + UID));
    Thread.sleep(100);
    assertTrue(actions.isEmpty(), actions.toString());
    keeps.close();

    FhirCast closes = session(false, true, true);
    closes.start();
    closes.onViewerEvent(opened(UID));
    closes.onMessage(socket(), hubEvent("ImagingStudy-close", TOPIC, "urn:oid:" + UID));
    await(() -> actions.contains("close " + UID));
  }

  @Test
  void the_subscription_answer_sets_the_state() throws Exception {
    FhirCast session = session(false, true, false);
    session.start();
    session.onMessage(
        socket(),
        """
        {"hub.mode": "subscribe", "hub.topic": "topic-1",
         "hub.events": "ImagingStudy-open,ImagingStudy-close", "hub.lease_seconds": 7200}
        """);

    assertEquals(FhirCast.State.CONNECTED, session.state());
  }

  @Test
  void the_channel_must_be_on_the_configured_hub_and_encrypted_like_it() throws IOException {
    CastHub hub = new CastHub("https://hub.example.org/cast", TOPIC, null);

    assertAll(
        () ->
            assertEquals(
                "wss://hub.example.org/ws/1", hub.checkChannel("wss://hub.example.org/ws/1")),
        () ->
            assertThrows(IOException.class, () -> hub.checkChannel("wss://evil.example.net/ws/1")),
        () -> assertThrows(IOException.class, () -> hub.checkChannel("ws://hub.example.org/ws/1")),
        () -> assertThrows(IOException.class, () -> hub.checkChannel("https://hub.example.org/x")),
        () ->
            assertEquals(
                "wss://hub.example.com/ee30",
                CastHub.channelOf("{\"hub.channel.endpoint\": wss://hub.example.com/ee30}")
                    .orElseThrow()));
  }

  @Test
  void the_hub_is_asked_with_the_form_and_the_json_of_the_specification() throws Exception {
    List<String> bodies = new CopyOnWriteArrayList<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/hub",
        exchange -> {
          bodies.add(
              exchange.getRequestHeaders().getFirst("Content-Type")
                  + " "
                  + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          byte[] answer =
              "{\"hub.channel.endpoint\": \"ws://127.0.0.1/ws/abc\"}"
                  .getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(202, answer.length);
          exchange.getResponseBody().write(answer);
          exchange.close();
        });
    server.start();
    try {
      CastHub hub =
          new CastHub("http://127.0.0.1:" + server.getAddress().getPort() + "/hub", "t 1", null);
      String channel = hub.subscribe(FhirCast.EVENTS, null);
      hub.publish(JsonUtil.createObjectBuilder().add("id", "x").build());

      assertAll(
          () -> assertEquals("ws://127.0.0.1/ws/abc", channel),
          () ->
              assertEquals(
                  "application/x-www-form-urlencoded hub.channel.type=websocket&hub.mode=subscribe"
                      + "&hub.topic=t+1&hub.events=ImagingStudy-open%2CImagingStudy-close"
                      + "&hub.lease_seconds=3600",
                  bodies.getFirst()),
          () -> assertEquals("application/json {\"id\":\"x\"}", bodies.get(1)));
    } finally {
      server.stop(0);
    }
  }
}
