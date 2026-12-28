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

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObjectBuilder;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.Capability;
import org.weasis.core.api.command.CommandContext;
import org.weasis.core.api.command.CommandError;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.Needs;
import org.weasis.core.api.command.ResultSchema;
import org.weasis.core.api.command.Returns;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.command.Term;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.hp.HpStudies;
import org.weasis.dicom.explorer.pref.node.AuthenticationPersistence;
import org.weasis.dicom.fhir.FhirNodes.Node;
import org.weasis.dicom.fhir.FhirOpen.Found;
import org.weasis.dicom.fhir.FhirOpen.Loader;
import org.weasis.dicom.fhir.FhirOpen.Query;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;

/**
 * The {@code fhir:} verbs: the studies of a FHIR server ({@code ImagingStudy}) opened from the
 * DICOMweb archive of the configuration, the SMART configuration of a server, and the FHIRcast
 * session.
 *
 * <p>A server is named by its id in {@code fhirNodes.json}; no verb takes an address. The namespace
 * is not one a {@code weasis://} link may call.
 */
@Extension
@Command(
    name = "fhir",
    description =
        "FHIR imaging: find the studies of a FHIR server (ImagingStudy) and open them from the "
            + "configured DICOMweb archive, read the SMART configuration of a server, and share "
            + "the opened study with a FHIRcast hub. Servers come from fhirNodes.json.",
    subcommands = {
      FhirCommands.Nodes.class,
      FhirCommands.Search.class,
      FhirCommands.Open.class,
      FhirCommands.PatientSearch.class,
      FhirCommands.Smart.class,
      FhirCommands.CastStatus.class,
      FhirCommands.CastConnect.class,
      FhirCommands.CastFollow.class,
      FhirCommands.CastDisconnect.class
    })
@Since("5.1")
public class FhirCommands implements CommandExtension {

  private static final Logger LOGGER = LoggerFactory.getLogger(FhirCommands.class);

  private static final String SERVER = "server"; // NON-NLS
  private static final int MAX_TOPIC_LENGTH = 256;
  private static final String STUDIES = "studies"; // NON-NLS

  private Supplier<DicomModel> modelSupplier = () -> HpStudies.model().orElse(null);
  private Function<DicomModel, Loader> loaderFactory = FhirOpen::loader;
  private Supplier<Archives> archives = Archives::configured;
  private Supplier<List<Node>> nodes = FhirNodes::all;

  @Override
  public String getNamespace() {
    return "fhir"; // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  @Override
  public List<Term> getTerms() {
    return List.of(
        Term.of(SERVER, "a FHIR server of fhirNodes.json, by its id"), // NON-NLS
        Term.of("imaging", "the FHIR ImagingStudy resource of a study"), // NON-NLS
        Term.of("identifier", "a patient identifier: system|value, or a value"), // NON-NLS
        Term.of("accession", "the accession number of a study"), // NON-NLS
        Term.of("archive", "the DICOMweb node of the configuration holding the images"), // NON-NLS
        Term.of("located", "how the archive of a study was found, or why not"), // NON-NLS
        Term.of("cast", "the FHIRcast session with the hub of a server"), // NON-NLS
        Term.of("hub", "the FHIRcast hub of a server"), // NON-NLS
        Term.of("topic", "the FHIRcast session the applications of a user share"), // NON-NLS
        Term.of("publish", "telling the hub which study is opened or closed here"), // NON-NLS
        Term.of("follow", "opening here the study another application opened"), // NON-NLS
        Term.of("withheld", "events not sent, the de-identified display being on"), // NON-NLS
        Term.of("smart", "the SMART App Launch configuration of a FHIR server"), // NON-NLS
        Term.of("pkce", "proof key for code exchange (RFC 7636)"), // NON-NLS
        Term.of("limit", "the most studies opened by one call"), // NON-NLS
        Term.of("patients", "the Patient resources of a FHIR server"), // NON-NLS
        Term.of("name", "a part of the name of a patient"), // NON-NLS
        Term.of("birthdate", "a birth date: a year, a month or a day"), // NON-NLS
        Term.of("birth", "the birth date of a patient"), // NON-NLS
        Term.of("gender", "the administrative gender of a patient"), // NON-NLS
        Term.of("identifiers", "the values of the identifiers of a patient"), // NON-NLS
        Term.of("loading", "the study is being read from its archive"), // NON-NLS
        Term.of("authenticated", "an authentication method of the user is set"), // NON-NLS
        Term.of("authorization", "the OAuth 2 authorization of the user"), // NON-NLS
        Term.of("token", "an OAuth 2 access token"), // NON-NLS
        Term.of("endpoint", "an address of the authorization server"), // NON-NLS
        Term.of("client", "this application, as the authorization server knows it"), // NON-NLS
        Term.of("public", "a client that holds no secret"), // NON-NLS
        Term.of("standalone", "a launch that does not start in the EHR"), // NON-NLS
        Term.of("configured", "set in the configuration of the user"), // NON-NLS
        Term.of("active", "a FHIRcast session is running"), // NON-NLS
        Term.of("sent", "events told to the hub"), // NON-NLS
        Term.of("received", "events of the hub applied here"), // NON-NLS
        Term.of("error", "the last failure of the session")); // NON-NLS
  }

  /** Replaces the model, the loading, the archives and the servers, for headless tests. */
  FhirCommands with(
      Supplier<DicomModel> model,
      Function<DicomModel, Loader> loader,
      Supplier<Archives> archives,
      Supplier<List<Node>> nodes) {
    this.modelSupplier = Objects.requireNonNull(model);
    this.loaderFactory = Objects.requireNonNull(loader);
    this.archives = Objects.requireNonNull(archives);
    this.nodes = Objects.requireNonNull(nodes);
    return this;
  }

  /** What the verbs share: the server of the configuration and the errors of its requests. */
  abstract static class Verb extends AbstractVerb implements Returns {
    @ParentCommand FhirCommands parent;

    Node node(String id) {
      return parent.nodes.get().stream()
          .filter(n -> n.usable() && n.id().equals(id))
          .findFirst()
          .orElseThrow(
              () ->
                  CommandFailure.unknownHandle(
                      "No enabled FHIR server " + id + " in " + FhirNodes.DOCUMENT, // NON-NLS
                      "fhir:nodes")); // NON-NLS
    }

    /** The client of a server, once the policy of the caller allows its address. */
    FhirClient client(Node node, boolean authenticated) {
      allowed(node.url(), false);
      AuthMethod auth =
          authenticated && node.authUid() != null
              ? AuthenticationPersistence.getAuthMethod(node.authUid())
              : null;
      if (authenticated && node.authUid() != null && auth == null) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "The authentication method of the FHIR server " // NON-NLS
                    + node.id()
                    + " does not exist")); // NON-NLS
      }
      return new FhirClient(node.url(), auth);
    }

    static void allowed(String url, boolean write) {
      if (CommandContext.isBound()) {
        CommandContext context = CommandContext.current();
        context
            .policy()
            .checkLocation(context.origin(), url, write)
            .ifPresent(
                refusal -> {
                  throw new CommandFailure(CommandError.refused(refusal));
                });
      }
    }

    <T> T call(Transaction<T> transaction) {
      try {
        return transaction.run();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new CommandFailure(CommandError.of(CommandError.FAILED, "interrupted")); // NON-NLS
      } catch (IOException e) {
        LOGGER.warn("FHIR request failed: {}", e.getMessage());
        throw new CommandFailure(
            CommandError.of(
                CommandError.FAILED,
                e.getMessage() == null ? "FHIR request failed" : e.getMessage())); // NON-NLS
      }
    }
  }

  @FunctionalInterface
  interface Transaction<T> {
    T run() throws IOException, InterruptedException;
  }

  /** The verbs that search studies: one way to name them, and the located result. */
  abstract static class StudyVerb extends Verb {
    @Option(
        names = "--server",
        required = true,
        paramLabel = "<server-id>",
        description = "Id of the FHIR server, from 'fhir:nodes'.")
    String server;

    @Option(
        names = "--imaging-study",
        paramLabel = "<id>",
        description = "Logical id of an ImagingStudy resource.")
    String imagingStudy;

    @Option(names = "--study", paramLabel = "<study-uid>", description = "Study Instance UID.")
    String study;

    @Option(
        names = "--patient",
        paramLabel = "<patient-id>",
        description = "Logical id of the Patient resource whose studies are wanted.")
    String patient;

    @Option(
        names = "--identifier",
        paramLabel = "<text>",
        description = "Patient identifier whose studies are wanted: system|value, or a value.")
    String identifier;

    @Option(
        names = "--accession",
        paramLabel = "<accession>",
        description = "Accession number of the study.")
    String accession;

    Query query() {
      long given =
          Stream.of(imagingStudy, study, patient, identifier, accession)
              .filter(Objects::nonNull)
              .count();
      if (given != 1) {
        throw invalid(
            "give one of --imaging-study, --study, --patient, --identifier, --accession"); // NON-NLS
      }
      if (study != null && !ImagingStudies.isUid(study)) {
        throw invalid("--study is a Study Instance UID: " + study); // NON-NLS
      }
      return new Query(imagingStudy, study, patient, identifier, accession);
    }

    List<Found> find() {
      Query query = query();
      Node node = node(server);
      FhirClient client = client(node, true);
      return call(() -> FhirOpen.find(node, client, parent.archives.get(), query));
    }

    static JsonObjectBuilder row(Found found) {
      JsonObjectBuilder row =
          JsonUtil.createObjectBuilder().add("study", found.study().studyUid()); // NON-NLS
      JsonUtil.addIfPresent(row, "imagingStudy", found.study().id()); // NON-NLS
      row.add("located", found.reason()); // NON-NLS
      if (found.origin() != null) {
        JsonUtil.addIfPresent(row, "archive", found.origin().nodeId()); // NON-NLS
      }
      return row;
    }

    static ResultSchema.Builder schema() {
      return ResultSchema.of()
          .field(SERVER, String.class, "id of the FHIR server")
          .field(STUDIES, "object[]", "one entry per study, most recent first")
          .field("studies[].study", String.class, "Study Instance UID") // NON-NLS
          .field("studies[].imagingStudy", String.class, "id of the resource") // NON-NLS
          .field(
              "studies[].located", // NON-NLS
              String.class,
              "endpoint (an endpoint of the study is a configured archive), archive (the archive "
                  + "of the server entry), not-configured (its endpoints are under no configured "
                  + "archive), no-endpoint")
          .field("studies[].archive", String.class, "id of the DICOMweb node"); // NON-NLS
    }
  }

  @Command(
      name = "nodes",
      description = "The FHIR servers of fhirNodes.json, with their archive and FHIRcast hub.")
  @Since("5.1")
  static class Nodes extends Verb {
    @Override
    protected void run() {
      JsonArrayBuilder rows = JsonUtil.createArrayBuilder();
      for (Node node : parent.nodes.get()) {
        JsonObjectBuilder row = JsonUtil.createObjectBuilder();
        JsonUtil.addIfPresent(row, "id", node.id()); // NON-NLS
        JsonUtil.addIfPresent(row, "url", node.url()); // NON-NLS
        row.add("enabled", node.usable()) // NON-NLS
            .add("authenticated", node.authUid() != null); // NON-NLS
        JsonUtil.addIfPresent(row, "archive", node.archive()); // NON-NLS
        if (node.cast().hubUrl() != null) {
          row.add("cast", node.cast().toJson()); // NON-NLS
        }
        rows.add(row);
      }
      print(JsonUtil.createObjectBuilder().add("nodes", rows).build().toString()); // NON-NLS
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("nodes", "object[]", "one entry per server") // NON-NLS
          .field("nodes[].id", String.class, "id of the server") // NON-NLS
          .field("nodes[].url", String.class, "base URL") // NON-NLS
          .field("nodes[].enabled", boolean.class, "usable by the verbs") // NON-NLS
          .field("nodes[].authenticated", boolean.class, "has an authentication method") // NON-NLS
          .field("nodes[].archive", String.class, "id of its DICOMweb node") // NON-NLS
          .field("nodes[].cast", "object", "hubUrl, topic, publish, follow, closeStudies, auto")
          .build();
    }
  }

  @Command(
      name = "search",
      description =
          "The studies of a FHIR server (ImagingStudy) for a patient, an accession number or a "
              + "Study Instance UID, each with the configured DICOMweb archive holding its "
              + "images. Loads nothing.")
  @Since("5.1")
  @Needs(Capability.NETWORK_READ)
  static class Search extends StudyVerb {
    @Override
    protected void run() {
      JsonArrayBuilder rows = JsonUtil.createArrayBuilder();
      find().forEach(found -> rows.add(row(found)));
      print(
          JsonUtil.createObjectBuilder().add(SERVER, server).add(STUDIES, rows).build().toString());
    }

    @Override
    public ResultSchema result() {
      return schema().build();
    }
  }

  @Command(
      name = "open",
      description =
          "Finds studies on a FHIR server as 'fhir:search' does and loads them from the "
              + "configured DICOMweb archive, where they open as any loaded study. The address an "
              + "ImagingStudy gives only selects a configured archive: a study whose endpoints "
              + "are under none is not loaded.")
  @Since("5.1")
  @Needs(Capability.NETWORK_READ)
  static class Open extends StudyVerb {
    @Option(
        names = "--limit",
        paramLabel = "<count>",
        description = "Most studies loaded, the most recent first (default: 5).")
    int limit = 5;

    @Override
    protected void run() {
      if (limit < 1) {
        throw invalid("--limit is at least 1"); // NON-NLS
      }
      List<Found> found = find();
      DicomModel model = parent.modelSupplier.get();
      if (model == null) {
        throw new CommandFailure(
            CommandError.of(CommandError.NOT_APPLICABLE, "No DICOM explorer is open")); // NON-NLS
      }
      List<Found> wanted = found.stream().filter(f -> f.origin() != null).limit(limit).toList();
      wanted.forEach(f -> allowed(f.origin().baseUrl(), false));
      List<Found> loading = FhirOpen.load(wanted, parent.loaderFactory.apply(model));
      JsonArrayBuilder rows = JsonUtil.createArrayBuilder();
      for (Found f : found) {
        rows.add(row(f).add("loading", loading.contains(f))); // NON-NLS
      }
      print(
          JsonUtil.createObjectBuilder().add(SERVER, server).add(STUDIES, rows).build().toString());
    }

    @Override
    public ResultSchema result() {
      return schema()
          .field("studies[].loading", boolean.class, "the study is being loaded") // NON-NLS
          .build();
    }
  }

  @Command(
      name = "patients",
      description =
          "The patients of a FHIR server (Patient) for a part of a name, an identifier or a "
              + "birth date; the id of a patient is what 'fhir:search --patient' takes. A remote "
              + "caller gets the ids only, without names, birth dates or identifiers.")
  @Since("5.1")
  @Needs(Capability.NETWORK_READ)
  static class PatientSearch extends Verb {
    @Option(
        names = "--server",
        required = true,
        paramLabel = "<server-id>",
        description = "Id of the FHIR server, from 'fhir:nodes'.")
    String server;

    @Option(names = "--name", paramLabel = "<text>", description = "A part of the name.")
    String name;

    @Option(
        names = "--identifier",
        paramLabel = "<text>",
        description = "Patient identifier: system|value, or a value.")
    String identifier;

    @Option(
        names = "--birthdate",
        paramLabel = "<date>",
        description = "Birth date: yyyy, yyyy-MM or yyyy-MM-dd.")
    String birthdate;

    @Override
    protected void run() {
      Patients.Query query = new Patients.Query(name, identifier, birthdate);
      if (query.isEmpty()) {
        throw invalid("give at least one of --name, --identifier, --birthdate"); // NON-NLS
      }
      if (query.birthDate() != null && !Patients.isDate(query.birthDate())) {
        throw invalid("--birthdate is yyyy, yyyy-MM or yyyy-MM-dd: " + birthdate); // NON-NLS
      }
      Node node = node(server);
      FhirClient client = client(node, true);
      List<Patients.Patient> found = call(() -> Patients.find(client, query));
      // Names, dates and identifiers come from the server, not from DICOM attributes a masking
      // profile knows: a remote caller gets the ids alone
      boolean identity = !CommandContext.isBound() || !CommandContext.current().isRemote();
      JsonArrayBuilder rows = JsonUtil.createArrayBuilder();
      for (Patients.Patient patient : found) {
        JsonObjectBuilder row = JsonUtil.createObjectBuilder().add("patient", patient.id());
        if (identity) {
          JsonUtil.addIfPresent(row, "name", patient.name()); // NON-NLS
          JsonUtil.addIfPresent(row, "birthDate", patient.birthDate()); // NON-NLS
          JsonUtil.addIfPresent(row, "gender", patient.gender()); // NON-NLS
          row.add("identifiers", JsonUtil.createArrayBuilder(patient.identifiers())); // NON-NLS
        }
        rows.add(row);
      }
      print(
          JsonUtil.createObjectBuilder()
              .add(SERVER, server)
              .add("patients", rows) // NON-NLS
              .build()
              .toString());
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field(SERVER, String.class, "id of the FHIR server")
          .field("patients", "object[]", "one entry per patient") // NON-NLS
          .field("patients[].patient", String.class, "logical id of the resource") // NON-NLS
          .field("patients[].name", String.class, "name (local caller only)") // NON-NLS
          .field("patients[].birthDate", String.class, "birth date (local caller only)") // NON-NLS
          .field("patients[].gender", String.class, "gender code (local caller only)") // NON-NLS
          .field("patients[].identifiers", "array", "identifier values (local caller only)")
          .build();
    }
  }

  @Command(
      name = "smart",
      description =
          "The SMART App Launch configuration a FHIR server publishes "
              + "(.well-known/smart-configuration), and whether the authentication method of its "
              + "entry uses those endpoints. Changes nothing.")
  @Since("5.1")
  @Needs(Capability.NETWORK_READ)
  static class Smart extends Verb {
    @Option(
        names = "--server",
        required = true,
        paramLabel = "<server-id>",
        description = "Id of the FHIR server, from 'fhir:nodes'.")
    String server;

    @Override
    protected void run() {
      Node node = node(server);
      FhirClient client = client(node, false);
      SmartSetup.Configuration smart = call(() -> SmartSetup.read(client));
      String authorization = smart.authorization();
      String token = smart.token();
      List<String> capabilities = smart.capabilities();
      JsonObjectBuilder out = JsonUtil.createObjectBuilder().add(SERVER, server);
      JsonUtil.addIfPresent(out, "authorizationEndpoint", authorization); // NON-NLS
      JsonUtil.addIfPresent(out, "tokenEndpoint", token); // NON-NLS
      out.add("pkce", smart.pkce()) // NON-NLS
          .add("standalone", capabilities.contains("launch-standalone")) // NON-NLS
          .add("publicClient", capabilities.contains("client-public")) // NON-NLS
          .add("capabilities", JsonUtil.createArrayBuilder(capabilities)); // NON-NLS
      AuthMethod auth =
          node.authUid() == null ? null : AuthenticationPersistence.getAuthMethod(node.authUid());
      if (auth != null) {
        out.add(
            "configured", // NON-NLS
            Objects.equals(authorization, auth.getAuthProvider().authorizationUri())
                && Objects.equals(token, auth.getAuthProvider().tokenUri()));
      }
      print(out.build().toString());
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field(SERVER, String.class, "id of the FHIR server")
          .field("authorizationEndpoint", String.class, "where the user signs in") // NON-NLS
          .field("tokenEndpoint", String.class, "where the code is exchanged") // NON-NLS
          .field("pkce", boolean.class, "S256 code challenge supported") // NON-NLS
          .field("standalone", boolean.class, "standalone launch supported") // NON-NLS
          .field("publicClient", boolean.class, "clients without a secret accepted") // NON-NLS
          .field("capabilities", "array", "the capabilities the server lists") // NON-NLS
          .field(
              "configured", // NON-NLS
              boolean.class,
              "the authentication method of the entry uses these two endpoints")
          .build();
    }
  }

  private static ResultSchema castSchema() {
    return ResultSchema.of()
        .field("active", boolean.class, "a session is running") // NON-NLS
        .field(SERVER, String.class, "id of the FHIR server of the session")
        .field("hub", String.class, "host of the hub") // NON-NLS
        .field("state", String.class, "connecting, connected, failed or stopped") // NON-NLS
        .field("publish", boolean.class, "the studies opened here are sent") // NON-NLS
        .field("follow", boolean.class, "the studies opened elsewhere open here") // NON-NLS
        .field("sent", int.class, "events sent") // NON-NLS
        .field("received", int.class, "events applied") // NON-NLS
        .field("withheld", int.class, "events not sent (de-identified display)") // NON-NLS
        .field("error", String.class, "the last failure") // NON-NLS
        .build();
  }

  private static String castJson(FhirCast session) {
    JsonObjectBuilder json = session == null ? JsonUtil.createObjectBuilder() : session.toJson();
    return json.add("active", session != null).build().toString(); // NON-NLS
  }

  @Command(name = "cast", description = "The state of the FHIRcast session.")
  @Since("5.1")
  static class CastStatus extends Verb {
    @Override
    protected void run() {
      print(castJson(FhirCast.current()));
    }

    @Override
    public ResultSchema result() {
      return castSchema();
    }
  }

  @Command(
      name = "cast-connect",
      description =
          "Starts the FHIRcast session of a server, replacing the running one: the studies "
              + "opened and closed here are sent to its hub (publish) and the study another "
              + "application opens is opened here (follow), as its entry of fhirNodes.json says. "
              + "Nothing is sent while the de-identified display is on.")
  @Since("5.1")
  @Needs(Capability.NETWORK_WRITE)
  static class CastConnect extends Verb {
    @Option(
        names = "--server",
        required = true,
        paramLabel = "<server-id>",
        description = "Id of the FHIR server, from 'fhir:nodes'.")
    String server;

    @Option(
        names = "--topic",
        paramLabel = "<text>",
        description = "Topic to join (default: the one of the entry).")
    String topic;

    @Override
    protected void run() {
      Node node = node(server);
      if (node.cast().hubUrl() == null || !Urls.isHttp(node.cast().hubUrl())) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "The entry " + server + " has no FHIRcast hub (cast.hubUrl)")); // NON-NLS
      }
      if (!(node.cast().publish() || node.cast().follow())) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "The entry " + server + " neither publishes nor follows")); // NON-NLS
      }
      if (topic == null && node.cast().topic() == null) {
        throw invalid("--topic is required: the entry names none"); // NON-NLS
      }
      allowed(node.cast().hubUrl(), true);
      print(castJson(FhirCast.start(node, topic)));
    }

    @Override
    public ResultSchema result() {
      return castSchema();
    }
  }

  @Command(
      name = "cast-follow",
      description =
          "Joins a topic of the FHIRcast hub of a server to follow it only, replacing the "
              + "running session: the study another application opens is opened here, and "
              + "nothing is sent to the hub. The entry of fhirNodes.json must allow follow. "
              + "A weasis:// link may call it, to hand over the topic of a launch.")
  @Since("5.1")
  @Needs(Capability.NETWORK_READ)
  static class CastFollow extends Verb {
    @Option(
        names = "--server",
        required = true,
        paramLabel = "<server-id>",
        description = "Id of the FHIR server, from 'fhir:nodes'.")
    String server;

    @Option(
        names = "--topic",
        required = true,
        paramLabel = "<text>",
        description = "Topic to join.")
    String topic;

    @Override
    protected void run() {
      Node node = node(server);
      if (node.cast().hubUrl() == null || !Urls.isHttp(node.cast().hubUrl())) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "The entry " + server + " has no FHIRcast hub (cast.hubUrl)")); // NON-NLS
      }
      if (!node.cast().follow()) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "The entry " + server + " does not follow its hub (cast.follow)")); // NON-NLS
      }
      if (topic.isBlank() || topic.length() > MAX_TOPIC_LENGTH) {
        throw invalid("--topic is empty or too long"); // NON-NLS
      }
      allowed(node.cast().hubUrl(), false);
      print(castJson(FhirCast.start(node, topic.trim(), true)));
    }

    @Override
    public ResultSchema result() {
      return castSchema();
    }
  }

  @Command(name = "cast-disconnect", description = "Stops the FHIRcast session.")
  @Since("5.1")
  static class CastDisconnect extends Verb {
    @Override
    protected void run() {
      FhirCast.stopCurrent();
      print(castJson(null));
    }

    @Override
    public ResultSchema result() {
      return castSchema();
    }
  }
}
