/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import jakarta.json.JsonObject;
import jakarta.json.JsonValue;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.pf4j.Extension;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.CommandError;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.ResultSchema;
import org.weasis.core.api.command.Returns;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.command.Term;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.codec.AbstractKOSpecialElement.Reference;
import org.weasis.dicom.codec.DicomEncapDocElement;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.codec.KOSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.utils.DicomMediaUtils;
import org.weasis.dicom.codec.utils.KeyObjectCodes;
import org.weasis.dicom.codec.utils.KeyObjectCodes.Code;
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;
import org.weasis.dicom.explorer.hp.HpStudies;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;

/**
 * Command namespace {@code ko}: Key Object Selection Documents (PS3.3 A.35.4, PS3.16 TID 2010) made
 * without the key object toolbar. A document is added to the loaded study like one made with the
 * toolbar: it is an object of the explorer, it can be edited in the viewer, and the send and export
 * pages, {@code dicom:export} and {@code dicom:send} carry it with its study.
 */
@Extension
@Command(
    name = "ko",
    description =
        "Key objects: select the images of a loaded study, a series or an instance under a"
            + " document title (PS3.16 CID 7010), as the key object toolbar does.",
    subcommands = {KoCommands.Create.class})
@Since("5.0")
public class KoCommands implements CommandExtension {

  /**
   * The titles this verb refuses, with the reason. The rejection titles are IOCM rejection notes:
   * an archive hides or deletes the instances they reference, and Weasis hides them as soon as the
   * note is loaded; the others need content the verb does not write.
   */
  static final Map<String, String> REFUSED_TITLES = refusedTitles();

  private Supplier<DicomModel> modelSupplier = () -> HpStudies.model().orElse(null);
  private BiConsumer<DicomModel, Attributes> loader = KoCommands::load;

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
        Term.of(
            "title",
            "the name a document or a section carries; of a key object, a document title of"
                + " PS3.16 CID 7010"), // NON-NLS
        Term.of(
            "modifier",
            "the Document Title Modifier that qualifies a title: a CID 7011 reason for Quality"
                + " Issue, the CID 7012 scope of Best In Set"), // NON-NLS
        Term.of("references", "the instances a key object selects")); // NON-NLS
  }

  /** Replaces the model lookup and the loading of the document, for headless tests. */
  KoCommands with(Supplier<DicomModel> model, BiConsumer<DicomModel, Attributes> load) {
    this.modelSupplier = Objects.requireNonNull(model);
    this.loader = Objects.requireNonNull(load);
    return this;
  }

  /** Adds the document to the model as the key object toolbar does. */
  private static void load(DicomModel model, Attributes ko) {
    GuiExecutor.invokeAndRethrow(new LoadDicomObjects(model, OpeningViewer.NONE, ko));
  }

  private static Map<String, String> refusedTitles() {
    Map<String, String> map = new LinkedHashMap<>();
    String rejection = "an IOCM rejection note, not a selection"; // NON-NLS
    map.put("113001", rejection);
    map.put("113037", rejection);
    map.put("113038", rejection);
    map.put("113039", rejection);
    map.put("131360", "withdraws a rejection note"); // NON-NLS
    String signed = "needs a digital signature"; // NON-NLS
    map.put("113031", signed);
    map.put("113033", signed);
    map.put("113035", signed);
    String complete = "needs a selection known to be complete"; // NON-NLS
    map.put("113032", complete);
    map.put("113034", complete);
    map.put("113022", "selects presentation states, not images"); // NON-NLS
    map.put("131560", "needs an image library (TID 1600)"); // NON-NLS
    String video = "describes a real-time video rendition, not a selection"; // NON-NLS
    map.put("130370", video);
    map.put("130371", video);
    map.put("130372", video);
    map.put("130373", video);
    return Collections.unmodifiableMap(map);
  }

  abstract static class Verb extends AbstractVerb {
    @ParentCommand KoCommands parent;

    DicomModel model() {
      DicomModel model = parent.modelSupplier.get();
      if (model == null) {
        throw new CommandFailure(
            CommandError.of(CommandError.NOT_APPLICABLE, "No DICOM explorer")); // NON-NLS
      }
      return model;
    }
  }

  /** What a target names: the scope of the selection, a source header and the instances. */
  record Selection(String scope, Attributes source, List<Reference> references) {}

  @Command(
      name = "create",
      description =
          "Creates a key object that selects the images of a loaded study, series or instance"
              + " under a document title, and adds it to the study as the key object toolbar does:"
              + " it is listed in the explorer, editable in the viewer, and carried with its study"
              + " by the send and export pages, dicom:export and dicom:send. Nothing is sent. The"
              + " rejection titles of IOCM and the titles that need a signature, a complete"
              + " selection, an image library or describe a video rendition are refused. Returns"
              + " the document and its series.")
  @Since("5.0")
  static class Create extends Verb implements Returns {
    @Option(
        names = "--study",
        paramLabel = "<study-uid>",
        description = "Study Instance UID from 'dicom:list': select its images.")
    StudyUid study;

    @Option(
        names = "--series",
        paramLabel = "<series-uid>",
        description = "Series Instance UID, or series id, from 'dicom:list': select its images.")
    SeriesUid series;

    @Option(
        names = "--instance",
        paramLabel = "<sop-uid>",
        description =
            "SOP Instance UID of a loaded image, e.g. from 'dicom:list --images': select it. One"
                + " of --study, --series and --instance.")
    String instance;

    @Option(
        names = "--title",
        required = true,
        paramLabel = "<code|meaning>",
        description = "Document title of CID 7010: its code (113004) or meaning (For Teaching).")
    String title;

    @Option(
        names = "--modifier",
        paramLabel = "<code|meaning>",
        description =
            "With the title 113010 Quality Issue: the reason, a code (111219) or meaning"
                + " (Inappropriate image processing) of CID 7011. Best In Set takes its modifier"
                + " from the target (Study or Series).")
    String modifier;

    @Option(
        names = "--frame",
        paramLabel = "<n>",
        description = "With --instance: select only this frame, from 1.")
    Integer frame;

    @Option(
        names = "--description",
        paramLabel = "<text>",
        description = "Key Object Description, the name shown for the document.")
    String description;

    @Override
    protected void run() {
      KeyObjectCodes codes = KeyObjectCodes.builtIn();
      Code titleCode =
          codes
              .title(title)
              .orElseThrow(() -> invalid("Unknown title of CID 7010: " + title)); // NON-NLS
      String refused = REFUSED_TITLES.get(titleCode.value());
      if (refused != null) {
        throw invalid(
            "The title "
                + titleCode.value()
                + " "
                + titleCode.meaning()
                + " "
                + refused); // NON-NLS
      }
      int targets = (study == null ? 0 : 1) + (series == null ? 0 : 1) + (instance == null ? 0 : 1);
      if (targets != 1) {
        throw invalid("Give one of --study, --series and --instance"); // NON-NLS
      }
      if (frame != null && instance == null) {
        throw invalid("--frame needs --instance"); // NON-NLS
      }
      if (frame != null && frame < 1) {
        throw invalid("--frame starts at 1: " + frame); // NON-NLS
      }
      DicomModel model = model();
      Selection selection = GuiExecutor.invokeAndRethrow(() -> select(model));
      Code modifierCode = modifier(codes, titleCode, selection.scope());

      Attributes ko =
          DicomMediaUtils.createDicomKeyObject(
              selection.source(), description, null, titleCode, modifierCode);
      if (description == null || description.isBlank()) {
        ko.setString(Tag.SeriesDescription, VR.LO, titleCode.meaning());
      }
      KOSpecialElement builder;
      try {
        builder = new KOSpecialElement(new DicomMediaIO(ko));
      } catch (URISyntaxException e) {
        throw new IllegalStateException("Cannot read the key object", e); // NON-NLS
      }
      for (Reference reference : selection.references()) {
        builder.addKeyObject(reference);
      }
      parent.loader.accept(model, ko);

      JsonObject body =
          JsonUtil.createObjectBuilder()
              .add("object", ko.getString(Tag.SOPInstanceUID)) // NON-NLS
              .add("series", ko.getString(Tag.SeriesInstanceUID)) // NON-NLS
              .add("study", ko.getString(Tag.StudyInstanceUID)) // NON-NLS
              .add("title", titleCode.value()) // NON-NLS
              .add("label", titleCode.meaning()) // NON-NLS
              .add(
                  "modifier", // NON-NLS
                  modifierCode == null
                      ? JsonValue.NULL
                      : JsonUtil.createValue(modifierCode.value()))
              .add("references", selection.references().size()) // NON-NLS
              .build();
      print(
          isJson()
              ? body.toString()
              : "Key object "
                  + titleCode.meaning()
                  + " created with "
                  + selection.references().size()
                  + " instances, series "
                  + ko.getString(Tag.SeriesInstanceUID)); // NON-NLS
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("object", String.class, "SOP Instance UID of the key object") // NON-NLS
          .field("series", "series-uid", "its Series Instance UID") // NON-NLS
          .field("study", "study-uid", "the Study Instance UID it belongs to") // NON-NLS
          .field("title", String.class, "the code of the title") // NON-NLS
          .field("label", String.class, "the meaning of the title") // NON-NLS
          .field("modifier", String.class, "the code of the modifier, or null") // NON-NLS
          .field("references", int.class, "how many instances it selects") // NON-NLS
          .build();
    }

    /**
     * The Document Title Modifier (PS3.16 TID 2010): derived from the target for Best In Set, the
     * reason given for Quality Issue, none for the other titles.
     */
    Code modifier(KeyObjectCodes codes, Code titleCode, String scope) {
      if ("113013".equals(titleCode.value())) {
        if (modifier != null) {
          throw invalid(
              "Best In Set takes its modifier from the target, not --modifier"); // NON-NLS
        }
        String value =
            switch (scope) {
              case "study" -> "113014"; // NON-NLS
              case "series" -> "113015"; // NON-NLS
              default ->
                  throw invalid("Best In Set needs --study or --series, not --instance"); // NON-NLS
            };
        return codes.modifier(titleCode, value).orElseThrow();
      }
      if (modifier == null) {
        return null;
      }
      if (titleCode.modifier() == null) {
        throw invalid("The title " + titleCode.value() + " takes no --modifier"); // NON-NLS
      }
      return codes
          .modifier(titleCode, modifier)
          .orElseThrow(
              () ->
                  invalid(
                      "Unknown modifier of CID "
                          + titleCode.modifier().group()
                          + ": "
                          + modifier)); // NON-NLS
    }

    /** The scope and instances the target names, read on the event thread. */
    Selection select(DicomModel model) {
      if (study != null) {
        MediaSeriesGroup studyNode = model.getStudyNode(study.value());
        if (studyNode == null) {
          throw CommandFailure.unknownHandle(
              "Not a loaded study: " + study, "dicom:list"); // NON-NLS
        }
        List<Reference> references = new ArrayList<>();
        Attributes source = null;
        for (MediaSeriesGroup node : model.getChildren(studyNode)) {
          if (node instanceof DicomSeries s) {
            source = collect(s, studyNode, references, source);
          }
        }
        return selection("study", source, references); // NON-NLS
      }
      if (series != null) {
        if (!(model.getSeriesNode(series.value()) instanceof DicomSeries s)) {
          throw CommandFailure.unknownHandle(
              "Not a loaded series: " + series, "dicom:list"); // NON-NLS
        }
        MediaSeriesGroup parentStudy = model.getParent(s, DicomModel.study);
        List<Reference> references = new ArrayList<>();
        Attributes source = collect(s, parentStudy, references, null);
        return selection("series", source, references); // NON-NLS
      }
      return instance(model);
    }

    private static Selection selection(
        String scope, Attributes source, List<Reference> references) {
      if (source == null || references.isEmpty()) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "No loaded image to select in the " + scope)); // NON-NLS
      }
      return new Selection(scope, source, List.copyOf(references));
    }

    /** One reference per instance of the series, the frames of a multiframe instance included. */
    private static Attributes collect(
        DicomSeries series, MediaSeriesGroup study, List<Reference> references, Attributes source) {
      String studyUid = TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
      String seriesUid = TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
      Map<String, Reference> bySop = new LinkedHashMap<>();
      Attributes header = source;
      for (MediaElement media : series.getMedias(null, null)) {
        if (!selectable(media)) {
          continue;
        }
        String sop = TagD.getTagValue(media, Tag.SOPInstanceUID, String.class);
        bySop.computeIfAbsent(
            sop,
            k ->
                new Reference(
                    studyUid,
                    seriesUid,
                    k,
                    TagD.getTagValue(media, Tag.SOPClassUID, String.class),
                    TagD.getTagValue(media, Tag.InstanceNumber, Integer.class),
                    null));
        if (header == null) {
          header = ((DicomImageElement) media).getMediaReader().getDicomObject();
        }
      }
      references.addAll(bySop.values());
      return header;
    }

    /** An image a key object can select: not an encapsulated document, with its UIDs. */
    private static boolean selectable(MediaElement media) {
      return media instanceof DicomImageElement image
          && !(media instanceof DicomEncapDocElement)
          && image.getMediaReader() != null
          && TagD.getTagValue(media, Tag.SOPInstanceUID, String.class) != null
          && TagD.getTagValue(media, Tag.SOPClassUID, String.class) != null;
    }

    private Selection instance(DicomModel model) {
      for (MediaSeriesGroup patient : model.getChildren(MediaSeriesGroupNode.rootNode)) {
        for (MediaSeriesGroup studyNode : model.getChildren(patient)) {
          for (MediaSeriesGroup node : model.getChildren(studyNode)) {
            if (node instanceof DicomSeries s) {
              for (MediaElement media : s.getMedias(null, null)) {
                if (selectable(media)
                    && instance.equals(TagD.getTagValue(media, Tag.SOPInstanceUID, String.class))) {
                  return instance(studyNode, s, (DicomImageElement) media);
                }
              }
            }
          }
        }
      }
      throw CommandFailure.unknownHandle(
          "Not a loaded image: " + instance, "dicom:list"); // NON-NLS
    }

    private Selection instance(
        MediaSeriesGroup studyNode, DicomSeries seriesNode, DicomImageElement image) {
      Attributes source = image.getMediaReader().getDicomObject();
      int[] frames = null;
      if (frame != null) {
        int count = source.getInt(Tag.NumberOfFrames, 1);
        // The header of a video does not always count its frames: the stream does
        boolean uncounted = image instanceof DicomVideoElement && count <= 1;
        if (frame > count && !uncounted) {
          throw invalid("--frame " + frame + " but the instance has " + count); // NON-NLS
        }
        frames = new int[] {frame};
      }
      Reference reference =
          new Reference(
              TagD.getTagValue(studyNode, Tag.StudyInstanceUID, String.class),
              TagD.getTagValue(seriesNode, Tag.SeriesInstanceUID, String.class),
              instance,
              TagD.getTagValue(image, Tag.SOPClassUID, String.class),
              TagD.getTagValue(image, Tag.InstanceNumber, Integer.class),
              frames);
      return new Selection("instance", source, List.of(reference)); // NON-NLS
    }
  }
}
