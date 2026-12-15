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
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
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
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomWebOrigin;
import org.weasis.dicom.explorer.hp.HpStudies;
import org.weasis.dicom.explorer.items.ExplorerTarget;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.AuthenticationPersistence;
import org.weasis.dicom.explorer.pref.node.DefaultDicomNode;
import org.weasis.dicom.explorer.pref.node.DicomEcho;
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

  /** A target resolved against the model: the study, and the instances the document selects. */
  private record Resolution(
      MediaSeriesGroup study,
      String studyUid,
      Attributes source,
      List<KoBuilder.Reference> references) {}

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
                + "C-STORE to the selected DICOM node.")
    boolean send;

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
      Attributes ko =
          KoBuilder.build(resolution.source(), code[0], code[1], resolution.references());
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
          LOGGER.warn("Cannot delete the temporary Key Object Selection file {}", file, e); // NON-NLS
        }
      }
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
      List<KoBuilder.Reference> references = new ArrayList<>();
      Attributes source = null;
      for (DicomSeries series : ExplorerTarget.ofStudy(model, study).series()) {
        source = fill(references, studyUid, series, source);
      }
      return new Resolution(study, studyUid, source, references);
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
      List<KoBuilder.Reference> references = new ArrayList<>();
      Attributes source = fill(references, studyUid, series, null);
      return new Resolution(study, studyUid, source, references);
    }

    private Resolution sopResolution(DicomModel model) {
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
                List<KoBuilder.Reference> references =
                    List.of(new KoBuilder.Reference(studyUid, seriesUid, sopClass, target, frame));
                Attributes source =
                    media.getMediaReader() == null ? null : media.getMediaReader().getDicomObject();
                return new Resolution(study, studyUid, source, references);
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
        List<KoBuilder.Reference> references,
        String studyUid,
        DicomSeries series,
        Attributes source) {
      String seriesUid = TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
      Attributes header = source;
      for (MediaElement media : series.getMedias(null, null)) {
        String sop = TagD.getTagValue(media, Tag.SOPInstanceUID, String.class);
        String sopClass = TagD.getTagValue(media, Tag.SOPClassUID, String.class);
        if (seriesUid == null || sop == null || sopClass == null) {
          continue;
        }
        references.add(new KoBuilder.Reference(studyUid, seriesUid, sopClass, sop, null));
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
     * to its code; anything else is a usage error.
     */
    private String[] titleCode() {
      if (title.chars().allMatch(Character::isDigit)) {
        String meaning = TITLE_MEANINGS.get(title);
        if (meaning == null) {
          throw invalid("--title is a CID 7010 code or one of its meanings: " + title);
        }
        return new String[] {title, meaning};
      }
      for (Map.Entry<String, String> entry : TITLE_MEANINGS.entrySet()) {
        if (entry.getValue().equalsIgnoreCase(title)) {
          return new String[] {entry.getKey(), entry.getValue()};
        }
      }
      throw invalid("--title is a CID 7010 code or one of its meanings: " + title);
    }

    /** Writes the document to a temporary DICOM file for the caller or the send. */
    private static Path write(Attributes ko) throws IOException {
      Path file = Files.createTempFile("weasis-ko-", ".dcm"); // NON-NLS
      try (DicomOutputStream out = new DicomOutputStream(file.toFile())) {
        out.writeFileMetaInformation(ko.createFileMetaInformation(UID.ExplicitVRLittleEndian));
        ko.writeTo(out);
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
      try (StowRS stow =
          new StowRS(
              origin.baseUrl() + "/studies", ContentType.APPLICATION_DICOM, "WEASIS", Map.of())) {
        DicomState state = stow.uploadDicom(List.of(file.toString()), false, auth);
        if (state.getStatus() != Status.Success) {
          throw new CommandFailure(
              CommandError.of(CommandError.FAILED, String.valueOf(state.getMessage())));
        }
      } catch (Exception e) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.FAILED, e.getMessage() == null ? "STOW-RS failed" : e.getMessage()));
      }
    }

    private void store(Path file) {
      DefaultDicomNode node = destinationNode();
      if (node == null) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "The study has no DICOMweb origin and no DICOM node is configured")); // NON-NLS
      }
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

    /** The DICOM node the user last sent to, else the first configured storage node. */
    private static DefaultDicomNode destinationNode() {
      List<AbstractDicomNode> nodes =
          AbstractDicomNode.loadDicomNodes(
              AbstractDicomNode.Type.DICOM, AbstractDicomNode.UsageType.STORAGE);
      String last =
          org.weasis.dicom.send.internal.Activator.EXPORT_PERSISTENCE.getProperty(
              "lastSelNode"); // NON-NLS
      if (StringUtil.hasText(last)) {
        for (AbstractDicomNode node : nodes) {
          if (node instanceof DefaultDicomNode dicom && last.equals(dicom.getId())) {
            return dicom;
          }
        }
        for (AbstractDicomNode node : nodes) {
          if (node instanceof DefaultDicomNode dicom && last.equals(dicom.getDescription())) {
            return dicom;
          }
        }
      }
      for (AbstractDicomNode node : nodes) {
        if (node instanceof DefaultDicomNode dicom) {
          return dicom;
        }
      }
      return null;
    }
  }

  /** The CID 7010 titles a physician bookmarks under (PS3.16 CID 7010), code to meaning. */
  private static final Map<String, String> TITLE_MEANINGS = titleMeanings();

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
    titles.put("113013", "Best In Set");
    titles.put("113020", "For Report Attachment");
    titles.put("113036", "Group of Frames for Display");
    titles.put("113037", "Rejected for Patient Safety Reasons");
    titles.put("113038", "Incorrect Modality Worklist Entry");
    titles.put("113039", "Data Retention Policy Expired");
    titles.put("128195", "For Diagnosis");
    titles.put("128203", "For Tumor Board");
    titles.put("131360", "Rejection Withdrawn");
    return Map.copyOf(titles);
  }
}
