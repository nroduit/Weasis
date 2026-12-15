/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.send;

import jakarta.json.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomOutputStream;
import org.dcm4che3.net.Status;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.Capability;
import org.weasis.core.api.command.CommandError;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.Needs;
import org.weasis.core.api.command.ResultSchema;
import org.weasis.core.api.command.Returns;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.command.Term;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.utils.DicomMediaUtils;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomWebOrigin;
import org.weasis.dicom.explorer.hp.HpStudies;
import org.weasis.dicom.explorer.items.ExplorerTarget;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.AuthenticationPersistence;
import org.weasis.dicom.explorer.pref.node.DefaultDicomNode;
import org.weasis.dicom.explorer.pref.node.DicomEcho;
import org.weasis.dicom.explorer.pref.node.DicomWebNode;
import org.weasis.dicom.op.CStore;
import org.weasis.dicom.param.AdvancedParams;
import org.weasis.dicom.param.ConnectOptions;
import org.weasis.dicom.param.DicomNode;
import org.weasis.dicom.param.DicomProgress;
import org.weasis.dicom.param.DicomState;
import org.weasis.dicom.web.ContentType;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;

/**
 * The {@code ko:} verbs of Key Object Selection (PS3.3 A.35.4): building a Key Object Selection
 * Document (SOP Class {@code 1.2.840.10008.5.1.4.1.1.88.59}) that bookmarks a loaded study, series
 * or instance under any CID 7010 title (PS3.16 TID 2010), and transmitting it through the DICOMweb
 * origin of the study (STOW-RS, PS3.18 10.5) or a DICOM node (C-STORE). No verb opens a dialog.
 *
 * <p>Unlike {@code ups:}, the verbs work on a loaded study: the study names the instances the
 * document selects and, with {@code --send}, the origin that receives it.
 */
@Extension
@Command(
    name = "ko",
    description =
        "Key Object Selection bookmarks (PS3.3 A.35.4, TID 2010): build a Key Object Selection "
            + "Document for a loaded study, series or instance under a CID 7010 title and send it.",
    subcommands = {KoCommands.Create.class})
@Since("5.0")
public class KoCommands implements CommandExtension {

  private static final Logger LOGGER = LoggerFactory.getLogger(KoCommands.class);

  private Supplier<DicomModel> modelSupplier = () -> HpStudies.model().orElse(null);

  @Override
  public String getNamespace() {
    return "ko"; // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  @Override
  public List<Term> getTerms() {
    return List.of(
        Term.of("bookmark", "a Key Object Selection Document"), // NON-NLS
        Term.of("title", "a CID 7010 Key Object Selection Document Title"), // NON-NLS
        Term.of(
            "modifier",
            "the CID 7011 rejection reason for a Rejected for Quality Reasons or Quality Issue title"), // NON-NLS
        Term.of("sop", "a SOP Instance UID, the handle of a composite instance"), // NON-NLS
        Term.of("send", "transmit the built document to its destination"), // NON-NLS
        Term.of("sent", "the built document was transmitted to its destination"), // NON-NLS
        Term.of(
            "references",
            "the composite instances a Key Object Selection Document selects")); // NON-NLS
  }

  /** Replaces the model lookup, for headless tests. */
  KoCommands with(Supplier<DicomModel> model) {
    this.modelSupplier = Objects.requireNonNull(model);
    return this;
  }

  /** What every verb shares: the loaded DICOM model. */
  abstract static class Verb extends AbstractVerb implements Returns {
    @ParentCommand KoCommands parent;
  }

  /**
   * A target resolved against the model: the study, the target scope and the selected instances.
   */
  record Resolution(
      MediaSeriesGroup study,
      String studyUid,
      Attributes source,
      String scope,
      List<Reference> references) {}

  @Command(
      name = "create",
      description =
          "Builds a Key Object Selection Document bookmarking a loaded study, series or instance "
              + "under a CID 7010 title (PS3.16 TID 2010), and sends it with --send.")
  @Since("5.0")
  @Needs(Capability.SEND_DICOM)
  static class Create extends Verb {
    @Parameters(
        index = "0",
        paramLabel = "<study/series/sop>",
        description = "Study, Series or SOP Instance UID of a loaded study.")
    String target;

    @Option(
        names = "--title",
        required = true,
        paramLabel = "<code|meaning>",
        description =
            "CID 7010 Key Object Selection Document Title: the code value (113004) or its meaning "
                + "(For Teaching).")
    String title;

    @Option(
        names = "--frame",
        paramLabel = "<n>",
        description = "With a SOP Instance UID target: bookmark only this frame (1-based).")
    Integer frame;

    @Option(
        names = "--send",
        description =
            "Transmit the document: through the DICOMweb origin of the study (STOW-RS), else "
                + "C-STORE to the --node DICOM node, or to the last selected storage node without "
                + "--node. With neither a DICOMweb origin nor a node the command fails. Without "
                + "--send the command builds and validates the document and reports the SOP "
                + "Instance UID it would have sent, then discards it.")
    boolean send;

    @Option(
        names = "--node",
        paramLabel = "<id|description>",
        description =
            "With --send and no DICOMweb origin: the DICOM storage node to C-STORE "
                + "to, by id or description. Without it the last selected node is "
                + "used; if none was ever selected the command fails.")
    String node;

    @Option(
        names = "--modifier",
        paramLabel = "<code|meaning>",
        description =
            "The CID 7011 rejection reason, as a code (111219) or its meaning (Inappropriate image "
                + "processing). Required with --title 113001 (IHE RAD-66), optional with 113010.")
    String modifier;

    /** Best In Set names a study or series, not a single instance (PS3.16 CID 7012). */
    private static final String BEST_IN_SET_SCOPE_ERROR =
        "--title 113013 Best In Set needs a study or series target, not a single instance";

    @Override
    protected void run() throws IOException {
      if (frame != null && frame < 1) {
        // ReferencedFrameNumber is 1-based (PS3.3): frame 1 is the first frame.
        throw invalid("--frame is 1-based (PS3.3): " + frame); // NON-NLS
      }
      DicomModel model = parent.modelSupplier.get();
      if (model == null) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "No DICOM explorer open (headless): load the study first")); // NON-NLS
      }
      Resolution resolution = resolve(model);
      if (resolution.source() == null || resolution.references().isEmpty()) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "The target has no readable instance in the model")); // NON-NLS
      }
      String[] code = titleCode();
      if ("113013".equals(code[0])
          && !"study".equals(resolution.scope())
          && !"series".equals(resolution.scope())) {
        // Best In Set names a study or series: CID 7012 (PS3.16) has no single-instance value, and
        // 113017 "Stage-View" identifies a stress-echo stage/view, not an arbitrary SOP Instance.
        throw invalid(BEST_IN_SET_SCOPE_ERROR);
      }
      String[] modifier = resolveModifier(code[0], resolution.scope());
      Attributes ko = buildDocument(resolution, code, modifier);
      Path file = write(ko);
      try {
        boolean sent = false;
        if (send) {
          send(file, model, resolution.study());
          sent = true;
        }
        print(
            Json.createObjectBuilder()
                .add("sop", ko.getString(Tag.SOPInstanceUID)) // NON-NLS
                .add("study", resolution.studyUid()) // NON-NLS
                .add("title", code[1]) // NON-NLS
                .add("titleValue", code[0]) // NON-NLS
                .add("references", resolution.references().size()) // NON-NLS
                .add("sent", sent) // NON-NLS
                .build()
                .toString());
      } finally {
        // The temporary document carries PHI; remove it whether the send succeeded or failed.
        try {
          Files.deleteIfExists(file);
        } catch (IOException e) {
          LOGGER.warn(
              "Cannot delete the temporary Key Object Selection file {}", file, e); // NON-NLS
        }
      }
    }

    /**
     * Builds the document for the resolved target with the already-resolved Document Title Modifier
     * (PS3.16 TID 2010): {@code null} for a plain title, a CID 7012 scope for Best In Set and a CID
     * 7011 reason for the quality titles.
     */
    static Attributes buildDocument(Resolution resolution, String[] code, String[] modifier) {
      Attributes ko =
          DicomMediaUtils.createDicomKeyObject(
              resolution.source(),
              null, // no Key Object Description item
              null, // random series UID, as before
              code[0],
              code[1],
              modifier == null ? null : modifier[0],
              modifier == null ? null : modifier[1]);
      ko.setString(Tag.SeriesDescription, VR.LO, code[1]);
      addReferences(ko, resolution.references());
      return ko;
    }

    /**
     * Binds the document to one study (PS3.3 C.17.6.2): every reference must belong to the study
     * the document bookmarks. The builder writes no Identical Documents Sequence, so a reference
     * from another study would leave that study without a duplicate document and is rejected
     * instead of being listed non-conformantly.
     */
    private static void addReferences(Attributes ko, List<Reference> references) {
      String studyUid = ko.getString(Tag.StudyInstanceUID);
      for (Reference reference : references) {
        if (!studyUid.equals(reference.studyUid())) {
          throw new IllegalArgumentException(
              "A Key Object Selection Document references one study only");
        }
      }
      addEvidence(ko, references);
      addContent(ko, references);
    }

    /**
     * The content items under the root CONTAINER: one IMAGE per referenced SOP, the same SOP and
     * frame as the evidence. The IMAGE content item references its instance through the Referenced
     * SOP Sequence (PS3.3 C.17.3, Image Reference Macro), which is the reference the Content
     * Sequence must carry.
     */
    private static void addContent(Attributes ko, List<Reference> references) {
      Sequence content = ko.getSequence(Tag.ContentSequence);
      for (Reference reference : references) {
        Attributes item = new Attributes(3);
        item.setString(Tag.RelationshipType, VR.CS, "CONTAINS");
        item.setString(Tag.ValueType, VR.CS, "IMAGE");
        item.newSequence(Tag.ReferencedSOPSequence, 1).add(sopItem(reference));
        content.add(item);
      }
    }

    /**
     * Current Requested Procedure Evidence Sequence (0040,A375): the Type 1 list of every composite
     * instance referenced in the Content Sequence, in the Hierarchical SOP Instance Reference Macro
     * shape (PS3.3 C.17.6.2, Table C.17-3) — Study Instance UID, Referenced Series Sequence, and
     * within each series the Referenced SOP Sequence.
     */
    private static void addEvidence(Attributes ko, List<Reference> references) {
      Map<String, Map<String, List<Reference>>> byStudy = new LinkedHashMap<>();
      for (Reference reference : references) {
        byStudy
            .computeIfAbsent(reference.studyUid(), k -> new LinkedHashMap<>())
            .computeIfAbsent(reference.seriesUid(), k -> new ArrayList<>())
            .add(reference);
      }
      Sequence evidence = ko.getSequence(Tag.CurrentRequestedProcedureEvidenceSequence);
      for (Map.Entry<String, Map<String, List<Reference>>> studyEntry : byStudy.entrySet()) {
        Attributes studyItem = new Attributes(2);
        studyItem.setString(Tag.StudyInstanceUID, VR.UI, studyEntry.getKey());
        Sequence seriesSeq =
            studyItem.newSequence(Tag.ReferencedSeriesSequence, studyEntry.getValue().size());
        for (Map.Entry<String, List<Reference>> seriesEntry : studyEntry.getValue().entrySet()) {
          Attributes seriesItem = new Attributes(2);
          seriesItem.setString(Tag.SeriesInstanceUID, VR.UI, seriesEntry.getKey());
          Sequence sopSeq =
              seriesItem.newSequence(Tag.ReferencedSOPSequence, seriesEntry.getValue().size());
          for (Reference reference : seriesEntry.getValue()) {
            sopSeq.add(sopItem(reference));
          }
          seriesSeq.add(seriesItem);
        }
        evidence.add(studyItem);
      }
    }

    private static Attributes sopItem(Reference reference) {
      Attributes item = new Attributes(3);
      item.setString(Tag.ReferencedSOPClassUID, VR.UI, reference.sopClassUid());
      item.setString(Tag.ReferencedSOPInstanceUID, VR.UI, reference.sopInstanceUid());
      if (reference.frame() != null) {
        item.setInt(Tag.ReferencedFrameNumber, VR.IS, reference.frame());
      }
      return item;
    }

    /**
     * The CID 7012 Best in Set modifier (PS3.16) for a target scope. A single instance has no CID
     * 7012 value: 113017 "Stage-View" identifies a stress-echo stage/view, not an arbitrary SOP
     * Instance, so a SOP target is rejected instead of guessed.
     */
    private static String[] bestInSetModifier(String scope) {
      return switch (scope) {
        case "study" -> new String[] {"113014", "Study"};
        case "series" -> new String[] {"113015", "Series"};
        default -> throw new IllegalArgumentException(BEST_IN_SET_SCOPE_ERROR);
      };
    }

    /**
     * The Document Title Modifier for the resolved title, as {code, meaning}. Best In Set (113013)
     * derives it from the target scope (CID 7012, PS3.16 TID 2010); Rejected for Quality Reasons
     * (113001) requires the user's CID 7011 reason (IHE RAD-66); Quality Issue (113010) accepts one
     * but does not require it (TID 2010 User-optional); any other title takes none and rejects a
     * stray --modifier.
     */
    String[] resolveModifier(String titleCodeValue, String scope) {
      if ("113013".equals(titleCodeValue)) {
        if (modifier != null) {
          throw invalid(
              "--modifier is not used with Best In Set; the modifier is derived from the target scope");
        }
        return bestInSetModifier(scope);
      }
      if ("113001".equals(titleCodeValue)) {
        if (modifier == null) {
          throw invalid("--title 113001 requires --modifier (a CID 7011 reason, IHE RAD-66)");
        }
        return modifierCode();
      }
      if ("113010".equals(titleCodeValue)) {
        // TID 2010 (PS3.16) keeps the Document Title Modifier User-optional for Quality Issue:
        // --modifier may be absent, and the document is then written without a modifier item.
        return modifier == null ? null : modifierCode();
      }
      if (modifier != null) {
        throw invalid("--modifier is only valid with --title 113001 or 113010");
      }
      return null;
    }

    /**
     * The CID 7011 modifier as its code value and meaning, resolved exactly like the title: an
     * all-digit value is a code looked up in the map, anything else is a meaning matched
     * case-insensitively; an unknown value is a usage error (PS3.16 CID 7011).
     */
    private String[] modifierCode() {
      String code;
      String meaning;
      if (modifier.chars().allMatch(Character::isDigit)) {
        code = modifier;
        meaning = MODIFIER_MEANINGS.get(modifier);
        if (meaning == null) {
          throw invalid("--modifier is a CID 7011 code or one of its meanings: " + modifier);
        }
      } else {
        code = null;
        meaning = null;
        for (Map.Entry<String, String> entry : MODIFIER_MEANINGS.entrySet()) {
          if (entry.getValue().equalsIgnoreCase(modifier)) {
            code = entry.getKey();
            meaning = entry.getValue();
            break;
          }
        }
        if (code == null) {
          throw invalid("--modifier is a CID 7011 code or one of its meanings: " + modifier);
        }
      }
      return new String[] {code, meaning};
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field(
              "sop",
              String.class,
              "SOP Instance UID of the Key Object Selection Document") // NON-NLS
          .field("study", String.class, "Study Instance UID the document bookmarks") // NON-NLS
          .field("title", String.class, "the Code Meaning of the CID 7010 title") // NON-NLS
          .field("titleValue", String.class, "the code value of the CID 7010 title") // NON-NLS
          .field(
              "references",
              int.class,
              "how many composite instances the document selects") // NON-NLS
          .field("sent", boolean.class, "true when --send transmitted the document") // NON-NLS
          .build();
    }

    /** The target: the whole study, one series, or one SOP Instance (with the optional frame). */
    private Resolution resolve(DicomModel model) {
      MediaSeriesGroup study = model.getStudyNode(target);
      if (study != null) {
        if (frame != null) {
          throw invalid("--frame needs a SOP Instance UID target, not a study");
        }
        return studyResolution(model, study);
      }
      MediaSeriesGroup series = model.getSeriesNode(target);
      if (series != null) {
        if (frame != null) {
          throw invalid("--frame needs a SOP Instance UID target, not a series");
        }
        return seriesResolution(model, series);
      }
      return sopResolution(model);
    }

    private Resolution studyResolution(DicomModel model, MediaSeriesGroup study) {
      String studyUid = TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
      List<Reference> references = new ArrayList<>();
      Attributes source = null;
      for (DicomSeries series : ExplorerTarget.ofStudy(model, study).series()) {
        source = fill(references, studyUid, series, source);
      }
      return new Resolution(study, studyUid, source, "study", references);
    }

    private Resolution seriesResolution(DicomModel model, MediaSeriesGroup seriesNode) {
      if (!(seriesNode instanceof DicomSeries series)) {
        throw invalid("The series is not an image series");
      }
      MediaSeriesGroup study = model.getParent(seriesNode, DicomModel.study);
      if (study == null) {
        throw invalid("The series has no study in the model");
      }
      String studyUid = TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
      List<Reference> references = new ArrayList<>();
      Attributes source = fill(references, studyUid, series, null);
      return new Resolution(study, studyUid, source, "series", references);
    }

    Resolution sopResolution(DicomModel model) {
      for (MediaSeriesGroup patient : model.getChildren(MediaSeriesGroupNode.rootNode)) {
        for (MediaSeriesGroup study : model.getChildren(patient)) {
          for (MediaSeriesGroup seriesNode : model.getChildren(study)) {
            if (seriesNode instanceof DicomSeries series) {
              String studyUid = TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
              String seriesUid = TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
              for (DicomImageElement media : series.getMedias(null, null)) {
                if (!target.equals(TagD.getTagValue(media, Tag.SOPInstanceUID, String.class))) {
                  continue;
                }
                String sopClass = TagD.getTagValue(media, Tag.SOPClassUID, String.class);
                List<Reference> references =
                    List.of(new Reference(studyUid, seriesUid, sopClass, target, frame));
                Attributes source =
                    media.getMediaReader() == null ? null : media.getMediaReader().getDicomObject();
                if (frame != null && source != null) {
                  // ReferencedFrameNumber must be within the referenced instance (PS3.3 C.17.6.2,
                  // Table C.17-3); single-frame instances have no NumberOfFrames.
                  int numberOfFrames = source.getInt(Tag.NumberOfFrames, 1);
                  if (frame > numberOfFrames) {
                    throw invalid("--frame " + frame + " exceeds NumberOfFrames " + numberOfFrames);
                  }
                }
                return new Resolution(study, studyUid, source, "sop", references);
              }
            }
          }
        }
      }
      throw CommandFailure.unknownHandle(
          "The instance " + target + " is not loaded; load it, or name a loaded study", // NON-NLS
          "dicom:list"); // NON-NLS
    }

    /** Adds the instances of the series to the references and keeps the first readable header. */
    private static Attributes fill(
        List<Reference> references, String studyUid, DicomSeries series, Attributes source) {
      String seriesUid = TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
      Attributes header = source;
      for (MediaElement media : series.getMedias(null, null)) {
        String sop = TagD.getTagValue(media, Tag.SOPInstanceUID, String.class);
        String sopClass = TagD.getTagValue(media, Tag.SOPClassUID, String.class);
        if (seriesUid == null || sop == null || sopClass == null) {
          continue;
        }
        references.add(new Reference(studyUid, seriesUid, sopClass, sop, null));
        if (header == null
            && media instanceof DicomImageElement image
            && image.getMediaReader() != null) {
          header = image.getMediaReader().getDicomObject();
        }
      }
      return header;
    }

    /**
     * The title as its code value and meaning: a known code passes through, a meaning is resolved
     * to its code; anything else is a usage error. A title whose TID 2010 content the command
     * cannot build is rejected with the reason (PS3.16 TID 2010).
     */
    private String[] titleCode() {
      String code;
      String meaning;
      if (title.chars().allMatch(Character::isDigit)) {
        code = title;
        meaning = TITLE_MEANINGS.get(title);
        if (meaning == null) {
          throw invalid("--title is a CID 7010 code or one of its meanings: " + title);
        }
      } else {
        code = null;
        meaning = null;
        for (Map.Entry<String, String> entry : TITLE_MEANINGS.entrySet()) {
          if (entry.getValue().equalsIgnoreCase(title)) {
            code = entry.getKey();
            meaning = entry.getValue();
            break;
          }
        }
        if (code == null) {
          throw invalid("--title is a CID 7010 code or one of its meanings: " + title);
        }
      }
      String reason = UNSUPPORTED_TITLES.get(code);
      if (reason != null) {
        throw invalid("--title " + code + " is not supported by this command: " + reason);
      }
      return new String[] {code, meaning};
    }

    /** Writes the document to a temporary DICOM file for the caller or the send. */
    private static Path write(Attributes ko) throws IOException {
      Path file = Files.createTempFile("weasis-ko-", ".dcm"); // NON-NLS
      try (DicomOutputStream out = new DicomOutputStream(file.toFile())) {
        out.writeFileMetaInformation(ko.createFileMetaInformation(UID.ExplicitVRLittleEndian));
        ko.writeTo(out);
      } catch (IOException | RuntimeException e) {
        // A partial document still carries PHI; do not leave it behind on a failed write. If the
        // cleanup itself fails, attach it to the original error instead of replacing it, so the
        // write failure stays the cause the caller sees.
        try {
          Files.deleteIfExists(file);
        } catch (IOException cleanup) {
          e.addSuppressed(cleanup);
        }
        throw e;
      }
      return file;
    }

    /** STOW-RS to the study origin, else C-STORE to the configured DICOM node. */
    private void send(Path file, DicomModel model, MediaSeriesGroup study) {
      DicomWebOrigin origin = DicomWebOrigin.of(model, study);
      if (origin != null) {
        stow(file, origin);
      } else {
        store(file);
      }
    }

    private void stow(Path file, DicomWebOrigin origin) {
      AuthMethod auth =
          origin.authMethodUid() == null
              ? null
              : AuthenticationPersistence.getAuthMethod(origin.authMethodUid());
      Map<String, String> headers =
          origin.findNode().map(DicomWebNode::getHeaders).orElse(Map.of());
      try (StowRS stow =
          new StowRS(
              origin.baseUrl() + "/studies", ContentType.APPLICATION_DICOM, "WEASIS", headers)) {
        DicomState state = stow.uploadDicom(List.of(file.toString()), false, auth);
        if (state.getStatus() != Status.Success) {
          throw new CommandFailure(
              CommandError.of(CommandError.FAILED, String.valueOf(state.getMessage())));
        }
      } catch (CommandFailure e) {
        // The status check above throws a CommandFailure carrying the server's status message;
        // rethrow it unchanged so that message reaches the caller, instead of the generic catch
        // wrapping it as a new failure whose text is only "STOW-RS failed".
        throw e;
      } catch (Exception e) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.FAILED, e.getMessage() == null ? "STOW-RS failed" : e.getMessage()));
      }
    }

    private void store(Path file) {
      DefaultDicomNode node = destinationNode(this.node);
      AdvancedParams params = new AdvancedParams();
      ConnectOptions connect = new ConnectOptions();
      connect.setConnectTimeout(3000);
      connect.setAcceptTimeout(5000);
      params.setConnectOptions(connect);
      try {
        node.applyTls(params);
        DicomState state =
            CStore.process(
                params,
                new DicomNode(DicomEcho.defaultCallingAet()),
                node.getDicomNode(),
                List.of(file.toString()),
                new DicomProgress());
        if (state.getStatus() != Status.Success) {
          throw new CommandFailure(
              CommandError.of(CommandError.FAILED, String.valueOf(state.getMessage())));
        }
      } catch (IOException e) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.FAILED, e.getMessage() == null ? "C-STORE failed" : e.getMessage()));
      }
    }

    /** The DICOM node named by --node, else the one the user last selected; never the first. */
    private static DefaultDicomNode destinationNode(String nodeArg) {
      return destinationNode(
          AbstractDicomNode.loadDicomNodes(
              AbstractDicomNode.Type.DICOM, AbstractDicomNode.UsageType.STORAGE),
          nodeArg,
          org.weasis.dicom.send.internal.Activator.EXPORT_PERSISTENCE.getProperty(
              "lastSelNode")); // NON-NLS
    }

    /**
     * The node named by the wanted selection (the --node option, else the saved selection), matched
     * by id or description. When nothing names a node, or the wanted node is not configured, the
     * document goes nowhere: sending a document that carries patient identifiers to a node other
     * than the one the user chose would disclose them to an unintended destination.
     */
    static DefaultDicomNode destinationNode(
        List<AbstractDicomNode> nodes, String nodeArg, String savedSelection) {
      String wanted = StringUtil.hasText(nodeArg) ? nodeArg : savedSelection;
      if (!StringUtil.hasText(wanted)) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "No DICOM storage node is selected: pass --node <id|description>")); // NON-NLS
      }
      for (AbstractDicomNode node : nodes) {
        if (node instanceof DefaultDicomNode dicom
            && (wanted.equals(dicom.getId()) || wanted.equals(dicom.getDescription()))) {
          return dicom;
        }
      }
      throw new CommandFailure(
          CommandError.of(
              CommandError.NOT_APPLICABLE,
              "The DICOM storage node is not configured: " + wanted)); // NON-NLS
    }
  }

  /** The CID 7010 titles a physician bookmarks under (PS3.16 CID 7010), code to meaning. */
  private static final Map<String, String> TITLE_MEANINGS = titleMeanings();

  /**
   * The CID 7011 rejection reasons a physician names for the quality titles (PS3.16 CID 7011), code
   * to meaning.
   */
  private static final Map<String, String> MODIFIER_MEANINGS = modifierMeanings();

  /**
   * The CID 7010 titles this command cannot build conformantly: each needs TID 2010 content the
   * builder does not produce (PS3.16 TID 2010). The signed titles need a digital signature;
   * Complete Study Content (113032) and Complete Acquisition Content (113034) need a completeness
   * the command cannot verify; Collection of Presentation States (113022) names Presentation State
   * instances where the command selects IMAGE instances; Manifest with Description (131560) needs
   * the TID 2010 Image Library. The full CID 7010 map stays in TITLE_MEANINGS, so the error and the
   * help text can still name the title.
   */
  private static final Map<String, String> UNSUPPORTED_TITLES = unsupportedTitles();

  private static Map<String, String> unsupportedTitles() {
    Map<String, String> titles = new LinkedHashMap<>();
    titles.put("113022", "the builder selects IMAGE instances, not Presentation State instances");
    titles.put("113031", "Signed Manifest requires signatures");
    titles.put("113032", "the command cannot verify the selection is complete");
    titles.put("113033", "Signed Complete Study Content requires signatures");
    titles.put("113034", "the command cannot verify the selection is complete");
    titles.put("113035", "Signed Complete Acquisition Content requires signatures");
    titles.put("131560", "Manifest with Description requires the TID 2010 Image Library");
    return Map.copyOf(titles);
  }

  private static Map<String, String> titleMeanings() {
    Map<String, String> titles = new LinkedHashMap<>();
    titles.put("113000", "Of Interest");
    titles.put("113001", "Rejected for Quality Reasons");
    titles.put("113002", "For Referring Provider");
    titles.put("113003", "For Surgery");
    titles.put("113004", "For Teaching");
    titles.put("113005", "For Conference");
    titles.put("113006", "For Therapy");
    titles.put("113007", "For Patient");
    titles.put("113008", "For Peer Review");
    titles.put("113009", "For Research");
    titles.put("113010", "Quality Issue");
    titles.put("113013", "Best In Set");
    titles.put("113018", "For Printing");
    titles.put("113020", "For Report Attachment");
    titles.put("113021", "For Litigation");
    titles.put("113022", "Collection of Presentation States");
    titles.put("113030", "Manifest");
    titles.put("113031", "Signed Manifest");
    titles.put("131560", "Manifest with Description");
    titles.put("113032", "Complete Study Content");
    titles.put("113033", "Signed Complete Study Content");
    titles.put("113034", "Complete Acquisition Content");
    titles.put("113035", "Signed Complete Acquisition Content");
    titles.put("113036", "Group of Frames for Display");
    titles.put("113037", "Rejected for Patient Safety Reasons");
    titles.put("131360", "Rejection Withdrawn");
    titles.put("113038", "Incorrect Modality Worklist Entry");
    titles.put("113039", "Data Retention Policy Expired");
    titles.put("128180", "For RT Workflow");
    titles.put("128181", "Diagnostic Source Images");
    titles.put("128182", "Segmentation Result");
    titles.put("128183", "Registration Result");
    titles.put("128184", "Pre-Planning Result");
    titles.put("128185", "RT Prescription Result");
    titles.put("128186", "Dose Calculation Image Series");
    titles.put("128187", "Coordinate Alignment Image Series");
    titles.put("128188", "RT Treatment Simulation Result");
    titles.put("128189", "RT Planning Result");
    titles.put("128190", "Dosimetric Result");
    titles.put("128191", "Patient Setup Verification Result");
    titles.put("128192", "RT Treatment Session Result");
    titles.put("128193", "RT Treatment Course Summary");
    titles.put("128194", "RT Treatment QA Result");
    titles.put("128195", "For Diagnosis");
    titles.put("128196", "For Segmentation");
    titles.put("128197", "For RT Prescription");
    titles.put("128198", "For RT Treatment Planning");
    titles.put("128199", "For Plan Comparison");
    titles.put("128200", "For RT Plan Summation");
    titles.put("128201", "For Physician Review");
    titles.put("128202", "For Physicist Review");
    titles.put("128203", "For Tumor Board");
    titles.put("128204", "For Plan Quality Assurance");
    titles.put("128205", "For Machine Quality Assurance");
    titles.put("128206", "For Patient Setup Verification");
    titles.put("128207", "For Clinical Trial Submission");
    titles.put("128208", "For Tumor Registry");
    titles.put("128209", "RT Workflow Input Used");
    titles.put("128210", "RT Prescription Input Used");
    titles.put("128211", "RT Treatment Planning Input Used");
    titles.put("128212", "RT Plan Summation Input Used");
    titles.put("128213", "Physician Review Input Used");
    titles.put("128214", "Physicist Review Input Used");
    titles.put("128215", "Plan Quality Assurance Input Used");
    titles.put("128216", "Machine Quality Assurance Input Used");
    titles.put("128217", "Patient Setup Verification Input Used");
    titles.put("128218", "Diagnosis Input Used");
    titles.put("128219", "Contouring Input Used");
    titles.put("128220", "Plan Comparison Input Used");
    titles.put("128221", "Tumor Board Input Used");
    titles.put("128222", "Tumor Registry Input Used");
    titles.put("128223", "Clinical Trial Submission Input Used");
    titles.put("128710", "For Teaching File Export");
    titles.put("128711", "For Clinical Trial Export");
    titles.put("128713", "For Research Collection Export");
    titles.put("128714", "For Publication Export");
    titles.put("130370", "RTV Rendition");
    titles.put("130371", "RTV Audio and Video Rendition");
    titles.put("130372", "RTV Stereo Video Rendition");
    titles.put("130373", "RTV Audio and Stereo Video Rendition");
    return Map.copyOf(titles);
  }

  private static Map<String, String> modifierMeanings() {
    Map<String, String> modifiers = new LinkedHashMap<>();
    modifiers.put("111207", "Image artifact(s)");
    modifiers.put("111208", "Grid artifact(s)");
    modifiers.put("111209", "Positioning");
    modifiers.put("111210", "Motion blur");
    modifiers.put("111211", "Under exposed");
    modifiers.put("111212", "Over exposed");
    modifiers.put("111213", "No image");
    modifiers.put("111214", "Detector artifact(s)");
    modifiers.put("111215", "Artifact(s) other than grid or detector artifact");
    modifiers.put("111216", "Mechanical failure");
    modifiers.put("111217", "Electrical failure");
    modifiers.put("111218", "Software failure");
    modifiers.put("111219", "Inappropriate image processing");
    modifiers.put("111220", "Other failure");
    modifiers.put("111221", "Unknown failure");
    modifiers.put("113026", "Double exposure");
    return Map.copyOf(modifiers);
  }
}

/** One referenced composite instance: a SOP, or one frame of a SOP. */
record Reference(
    String studyUid, String seriesUid, String sopClassUid, String sopInstanceUid, Integer frame) {}
