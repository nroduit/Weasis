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

import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.io.IOException;
import java.net.http.WebSocket;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.event.Event;
import org.weasis.core.api.event.EventBus;
import org.weasis.core.api.event.EventFilter;
import org.weasis.core.api.event.EventType;
import org.weasis.core.api.event.Subscription;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.explorer.pref.node.AuthenticationPersistence;
import org.weasis.dicom.fhir.FhirNodes.Cast;
import org.weasis.dicom.fhir.FhirNodes.Node;
import org.weasis.dicom.fhir.ImagingStudies.Study;

/**
 * A FHIRcast session: the studies shown here are told to the hub ({@code ImagingStudy-open} and
 * {@code -close}), and a study opened in another application of the session opens here.
 *
 * <p>What comes from the hub never becomes a command text: an event gives a Study Instance UID,
 * checked as one, and the two actions of {@link Actions} are all it can start. Nothing is sent
 * while the de-identified display is on, and each event sent or received is an event of the bus
 * ({@code fhir:cast.sent}, {@code fhir:cast.received}) without the identity of the patient.
 */
public final class FhirCast implements AutoCloseable {

  private static final Logger LOGGER = LoggerFactory.getLogger(FhirCast.class);

  static final String STUDY_OPEN = "ImagingStudy-open"; // NON-NLS
  static final String STUDY_CLOSE = "ImagingStudy-close"; // NON-NLS
  static final String EVENTS = STUDY_OPEN + "," + STUDY_CLOSE;

  static final String SENT = "fhir:cast.sent"; // NON-NLS
  static final String RECEIVED = "fhir:cast.received"; // NON-NLS

  private static final String OPENED = "dicom:study.opened"; // NON-NLS
  private static final String CLOSED = "dicom:study.closed"; // NON-NLS
  private static final String STUDY_UID = "studyInstanceUID"; // NON-NLS
  private static final String PATIENT_ID = "patientID"; // NON-NLS
  private static final String HUB_MODE = "hub.mode"; // NON-NLS
  private static final String SINCE = "5.1"; // NON-NLS

  /** How long an event sent or received explains the same event coming back. */
  static final long ECHO_MILLIS = 60_000;

  private static final long FIRST_RETRY_SECONDS = 5;
  private static final long MAX_RETRY_SECONDS = 120;

  private static final AtomicReference<FhirCast> CURRENT = new AtomicReference<>();

  /** What an event of the hub may start here, and nothing else. */
  public interface Actions {
    /**
     * Opens a study that is not on screen.
     *
     * @return whether a view of the study is going to open
     */
    boolean open(String studyUid);

    /** Unloads a study. */
    void close(String studyUid);
  }

  public enum State {
    STOPPED,
    CONNECTING,
    CONNECTED,
    FAILED
  }

  private final Node node;
  private final Cast cast;
  private final CastHub hub;
  private final EventBus bus;
  private final Actions actions;
  private final BooleanSupplier masked;
  private final ScheduledExecutorService scheduler =
      Executors.newSingleThreadScheduledExecutor(
          Thread.ofPlatform().daemon().name("fhircast").factory()); // NON-NLS

  private final Set<String> shown = ConcurrentHashMap.newKeySet();
  private final Map<String, JsonObject> patients = new ConcurrentHashMap<>();
  private final Map<String, Long> marks = new ConcurrentHashMap<>();
  private final AtomicInteger sent = new AtomicInteger();
  private final AtomicInteger received = new AtomicInteger();
  private final AtomicInteger withheld = new AtomicInteger();

  private volatile State state = State.STOPPED;
  private volatile String lastError;
  private volatile WebSocket socket; // NOSONAR thread-safe, replaced as a whole
  private volatile String channel;
  private volatile boolean running;
  private final AtomicLong retrySeconds = new AtomicLong(FIRST_RETRY_SECONDS);
  private Subscription subscription;

  FhirCast(Node node, CastHub hub, EventBus bus, Actions actions, BooleanSupplier masked) {
    this.node = node;
    this.cast = node.cast();
    this.hub = hub;
    this.bus = bus;
    this.actions = actions;
    this.masked = masked;
  }

  /** The events this plugin publishes on the bus. */
  public static List<EventType> eventTypes() {
    return List.of(
        castEvent(SENT, "A context event was sent to the FHIRcast hub."),
        castEvent(RECEIVED, "A context event of the FHIRcast hub was applied."));
  }

  private static EventType castEvent(String name, String description) {
    return EventType.of(name, SINCE, description)
        .field("event", String.class, "the FHIRcast event, e.g. ImagingStudy-open") // NON-NLS
        .field(STUDY_UID, String.class, "study instance UID")
        .field("hub", String.class, "host of the hub") // NON-NLS
        .build();
  }

  /** The session of the application, null when there is none. */
  public static FhirCast current() {
    return CURRENT.get();
  }

  /** Starts the session of the first server whose hub is marked {@code auto}. */
  public static void startConfigured() {
    try {
      FhirNodes.all().stream()
          .filter(n -> n.usable() && n.cast().usable() && n.cast().auto())
          .findFirst()
          .ifPresent(n -> start(n, null));
    } catch (RuntimeException e) {
      LOGGER.warn("Cannot start the FHIRcast session of {}", FhirNodes.DOCUMENT, e);
    }
  }

  /**
   * Starts the session of a server, replacing the running one.
   *
   * @param topic the topic to join, null for the one of the configuration
   */
  public static FhirCast start(Node node, String topic) {
    return start(node, topic, false);
  }

  /**
   * Starts the session of a server, replacing the running one.
   *
   * @param topic the topic to join, null for the one of the configuration
   * @param followOnly true for a session that never publishes, whatever the entry says
   */
  public static FhirCast start(Node configured, String topic, boolean followOnly) {
    Node node =
        followOnly
            ? new Node(
                configured.id(),
                configured.url(),
                configured.authUid(),
                configured.enabled(),
                configured.archive(),
                configured.cast().followOnly())
            : configured;
    String joined = topic == null ? node.cast().resolvedTopic() : topic;
    AuthMethod auth =
        node.authUid() == null ? null : AuthenticationPersistence.getAuthMethod(node.authUid());
    FhirCast session =
        new FhirCast(
            node,
            new CastHub(node.cast().hubUrl(), joined, auth),
            EventBus.global(),
            new ViewerActions(node, Archives.configured()),
            IdentityMask::isSessionMasking);
    replace(session);
    session.start();
    return session;
  }

  /** Stops the session of the application. */
  public static void stopCurrent() {
    replace(null);
  }

  private static void replace(FhirCast session) {
    FhirCast previous = CURRENT.getAndSet(session);
    if (previous != null) {
      previous.close();
    }
  }

  /** Listens to the studies shown here and, when the session follows the hub, joins the topic. */
  synchronized void start() {
    if (running) {
      return;
    }
    running = true;
    subscription =
        bus.subscribe(
            EventFilter.parse(OPENED + "," + CLOSED),
            Subscription.Delivery.ASYNC,
            "fhircast", // NON-NLS
            this::onViewerEvent);
    if (cast.follow()) {
      state = State.CONNECTING;
      scheduler.execute(this::connect);
    } else {
      state = State.CONNECTED;
    }
    LOGGER.info(
        "FHIRcast session of {} on hub {}: publish {}, follow {}",
        node.id(),
        hub.host(),
        cast.publish(),
        cast.follow());
  }

  @Override
  public synchronized void close() {
    if (!running) {
      return;
    }
    running = false;
    state = State.STOPPED;
    if (subscription != null) {
      subscription.close();
      subscription = null;
    }
    WebSocket open = socket;
    String joined = channel;
    socket = null;
    channel = null;
    scheduler.shutdownNow();
    if (open != null) {
      open.abort();
    }
    if (joined != null) {
      // The lease ends by itself when the hub cannot be told
      Thread.ofVirtual()
          .name("fhircast-leave") // NON-NLS
          .start(
              () -> {
                try {
                  hub.unsubscribe(joined);
                } catch (IOException e) {
                  LOGGER.debug("FHIRcast unsubscribe failed", e);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
              });
    }
  }

  // ---- channel ----

  private void connect() {
    if (!running) {
      return;
    }
    try {
      String joined = hub.subscribe(EVENTS, null);
      channel = joined;
      socket = hub.connect(joined, new Channel()).get(30, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Exception e) {
      lost(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
    }
  }

  private void renew() {
    String joined = channel;
    if (!running || joined == null) {
      return;
    }
    try {
      hub.subscribe(EVENTS, joined);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (IOException e) {
      lost(e.getMessage());
    }
  }

  /** The channel is gone: tries again later, each time after a longer wait. */
  private void lost(String reason) {
    if (!running) {
      return;
    }
    lastError = reason;
    state = State.FAILED;
    WebSocket open = socket;
    socket = null;
    channel = null;
    if (open != null) {
      open.abort();
    }
    long wait = retrySeconds.getAndUpdate(s -> Math.min(MAX_RETRY_SECONDS, s * 2));
    LOGGER.warn("FHIRcast channel lost ({}), next try in {} s", reason, wait);
    schedule(this::connect, wait);
  }

  private void schedule(Runnable task, long seconds) {
    try {
      scheduler.schedule(task, seconds, TimeUnit.SECONDS);
    } catch (java.util.concurrent.RejectedExecutionException e) {
      // the session was closed meanwhile
    }
  }

  private final class Channel implements WebSocket.Listener {
    private final StringBuilder text = new StringBuilder();

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
      text.append(data);
      if (last) {
        String message = text.toString();
        text.setLength(0);
        onMessage(webSocket, message);
      } else if (text.length() > FhirClient.MAX_BODY_BYTES) {
        text.setLength(0);
        webSocket.abort();
      }
      webSocket.request(1);
      return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
      if (webSocket == socket) {
        lost("closed by the hub: " + statusCode); // NON-NLS
      }
      return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
      if (webSocket == socket) {
        lost(error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
      }
    }
  }

  /** One message of the channel: the answer to the subscription, or a notification. */
  void onMessage(WebSocket webSocket, String message) {
    JsonObject json;
    try {
      json = JsonUtil.readObject(message);
    } catch (JsonException | IllegalStateException e) {
      LOGGER.debug("FHIRcast message ignored: not a JSON object");
      return;
    }
    if (json == null) {
      return;
    }
    if (json.containsKey(HUB_MODE)) {
      onSubscriptionAnswer(json);
      return;
    }
    String id = ImagingStudies.string(json.get("id")); // NON-NLS
    if (id != null && webSocket != null) {
      webSocket.sendText(
          JsonUtil.createObjectBuilder()
              .add("id", id) // NON-NLS
              .add("status", "200") // NON-NLS
              .build()
              .toString(),
          true);
    }
    JsonObject event = ImagingStudies.object(json.get("event")); // NON-NLS
    if (event != null) {
      onHubEvent(event);
    }
  }

  private void onSubscriptionAnswer(JsonObject json) {
    if ("denied".equals(json.getString(HUB_MODE, null))) { // NON-NLS
      lost("denied by the hub: " + json.getString("hub.reason", "no reason given")); // NON-NLS
      return;
    }
    state = State.CONNECTED;
    lastError = null;
    retrySeconds.set(FIRST_RETRY_SECONDS);
    int lease = JsonUtil.getInt(json, "hub.lease_seconds", CastHub.LEASE_SECONDS); // NON-NLS
    schedule(this::renew, Math.max(30, lease * 4L / 5));
  }

  // ---- from the hub ----

  private void onHubEvent(JsonObject event) {
    String name = event.getString("hub.event", ""); // NON-NLS
    boolean open = STUDY_OPEN.equalsIgnoreCase(name);
    boolean close = STUDY_CLOSE.equalsIgnoreCase(name);
    if ("syncerror".equalsIgnoreCase(name)) { // NON-NLS
      LOGGER.warn("FHIRcast hub {} reported a synchronization error", hub.host());
      return;
    }
    if (!(open || close) || !hub.topic().equals(event.getString("hub.topic", null))) { // NON-NLS
      return;
    }
    String uid = studyOf(event);
    if (uid == null) {
      LOGGER.warn("FHIRcast {} ignored: no valid Study Instance UID", name);
      return;
    }
    String kind = open ? "open:" : "close:"; // NON-NLS
    if (consume("out-" + kind + uid)) { // NON-NLS
      return; // the hub sends back what this application asked for
    }
    if (!cast.follow() || (close && !cast.closeStudies())) {
      return;
    }
    if (open == shown.contains(uid)) {
      return; // already in that state here
    }
    received.incrementAndGet();
    audit(RECEIVED, open ? STUDY_OPEN : STUDY_CLOSE, uid);
    mark("in-" + kind + uid); // NON-NLS
    try {
      scheduler.execute(() -> apply(open, uid));
    } catch (java.util.concurrent.RejectedExecutionException e) {
      // the session was closed meanwhile
    }
  }

  private void apply(boolean open, String uid) {
    try {
      if (!open) {
        actions.close(uid);
      } else if (!actions.open(uid)) {
        marks.remove("in-open:" + uid); // NON-NLS
      }
    } catch (RuntimeException e) {
      LOGGER.warn("FHIRcast event could not be applied", e);
    }
  }

  /** The Study Instance UID of the {@code study} context of an event, null when it has none. */
  static String studyOf(JsonObject event) {
    for (JsonObject context : ImagingStudies.objects(event.get("context"))) { // NON-NLS
      if ("study".equals(context.getString("key", null))) { // NON-NLS
        JsonObject resource = ImagingStudies.object(context.get("resource")); // NON-NLS
        String uid = resource == null ? null : ImagingStudies.studyUid(resource);
        return ImagingStudies.isUid(uid) ? uid : null;
      }
    }
    return null;
  }

  // ---- to the hub ----

  void onViewerEvent(Event event) {
    String uid = event.get(STUDY_UID) == null ? null : String.valueOf(event.get(STUDY_UID));
    if (!ImagingStudies.isUid(uid)) {
      return;
    }
    boolean open = OPENED.equals(event.name());
    if (open) {
      shown.add(uid);
    } else {
      shown.remove(uid);
    }
    String kind = open ? "open:" : "close:"; // NON-NLS
    if (consume("in-" + kind + uid) || !cast.publish()) { // NON-NLS
      if (!open) {
        patients.remove(uid);
      }
      return;
    }
    JsonObject patient = open ? patientOf(event, uid) : patients.remove(uid);
    if (masked.getAsBoolean() || patient == null) {
      // De-identified display, or a study whose opening was not told: the hub hears nothing
      withheld.incrementAndGet();
      return;
    }
    if (open) {
      patients.put(uid, patient);
    }
    String name = open ? STUDY_OPEN : STUDY_CLOSE;
    mark("out-" + kind + uid); // NON-NLS
    try {
      hub.publish(notification(name, patient, uid));
      sent.incrementAndGet();
      audit(SENT, name, uid);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (IOException e) {
      marks.remove("out-" + kind + uid); // NON-NLS
      lastError = e.getMessage();
      LOGGER.warn("FHIRcast {} not sent: {}", name, e.getMessage());
    }
  }

  /** The Patient of the context: its id on the FHIR server when known, and its identifier. */
  private JsonObject patientOf(Event event, String uid) {
    Object id = event.get(PATIENT_ID);
    String reference = FhirOpen.known(uid).map(Study::patient).orElse(null);
    if (id == null && reference == null) {
      return null;
    }
    JsonObjectBuilder patient =
        JsonUtil.createObjectBuilder().add("resourceType", "Patient"); // NON-NLS
    if (reference != null && reference.startsWith("Patient/")) { // NON-NLS
      patient.add("id", reference.substring("Patient/".length())); // NON-NLS
    }
    if (id != null) {
      JsonObjectBuilder identifier = JsonUtil.createObjectBuilder();
      JsonUtil.addIfPresent(identifier, "system", cast.patientSystem()); // NON-NLS
      identifier.add("value", String.valueOf(id)); // NON-NLS
      patient.add("identifier", JsonUtil.createArrayBuilder().add(identifier)); // NON-NLS
    }
    return patient.build();
  }

  JsonObject notification(String name, JsonObject patient, String uid) {
    JsonObjectBuilder study =
        JsonUtil.createObjectBuilder().add("resourceType", "ImagingStudy"); // NON-NLS
    FhirOpen.known(uid).map(Study::id).ifPresent(id -> study.add("id", id)); // NON-NLS
    study
        .add(
            "identifier", // NON-NLS
            JsonUtil.createArrayBuilder()
                .add(
                    JsonUtil.createObjectBuilder()
                        .add("system", ImagingStudies.DICOM_UID_SYSTEM) // NON-NLS
                        .add("value", ImagingStudies.OID_PREFIX + uid))) // NON-NLS
        .add("status", "unknown"); // NON-NLS
    if (patient.containsKey("id")) { // NON-NLS
      study.add(
          "subject", // NON-NLS
          JsonUtil.createObjectBuilder()
              .add("reference", "Patient/" + patient.getString("id"))); // NON-NLS
    }
    return JsonUtil.createObjectBuilder()
        .add("timestamp", Instant.now().toString()) // NON-NLS
        .add("id", UUID.randomUUID().toString()) // NON-NLS
        .add(
            "event", // NON-NLS
            JsonUtil.createObjectBuilder()
                .add("hub.topic", hub.topic()) // NON-NLS
                .add("hub.event", name) // NON-NLS
                .add(
                    "context", // NON-NLS
                    JsonUtil.createArrayBuilder()
                        .add(context("patient", patient)) // NON-NLS
                        .add(context("study", study.build())))) // NON-NLS
        .build();
  }

  private static JsonObjectBuilder context(String key, JsonObject resource) {
    return JsonUtil.createObjectBuilder().add("key", key).add("resource", resource); // NON-NLS
  }

  private void audit(String busEvent, String name, String uid) {
    LOGGER.info("FHIRcast {} {} hub {}", name, SENT.equals(busEvent) ? "to" : "from", hub.host());
    bus.publish(
        Event.of(busEvent)
            .put("event", name) // NON-NLS
            .put(STUDY_UID, uid)
            .put("hub", hub.host())); // NON-NLS
  }

  private void mark(String key) {
    long now = System.currentTimeMillis();
    marks.values().removeIf(time -> now - time > ECHO_MILLIS);
    marks.put(key, now);
  }

  private boolean consume(String key) {
    Long time = marks.remove(key);
    return time != null && System.currentTimeMillis() - time <= ECHO_MILLIS;
  }

  // ---- state ----

  public State state() {
    return state;
  }

  public Node node() {
    return node;
  }

  /** The state of the session, for {@code fhir:cast}. */
  public JsonObjectBuilder toJson() {
    JsonObjectBuilder json =
        JsonUtil.createObjectBuilder()
            .add("server", node.id()) // NON-NLS
            .add("hub", hub.host()) // NON-NLS
            .add("state", state.name().toLowerCase(Locale.ROOT)) // NON-NLS
            .add("publish", cast.publish()) // NON-NLS
            .add("follow", cast.follow()) // NON-NLS
            .add("sent", sent.get()) // NON-NLS
            .add("received", received.get()) // NON-NLS
            .add("withheld", withheld.get()); // NON-NLS
    JsonUtil.addIfPresent(json, "error", lastError); // NON-NLS
    return json;
  }
}
