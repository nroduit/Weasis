/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.mpr;

import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.util.UIDUtils;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.image.PseudoColorOp;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.lut.ColorMapRegistry;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.editor.image.ViewState;
import org.weasis.core.ui.editor.image.ViewState.ViewPresentation;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.HiddenSeriesManager;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.VolumetricPrSpecialElement;
import org.weasis.dicom.codec.geometry.GeometryOfSlice;
import org.weasis.dicom.codec.vps.MprPresentation;
import org.weasis.dicom.codec.vps.MprPresentation.Display;
import org.weasis.dicom.codec.vps.MprPresentation.Payload;
import org.weasis.dicom.codec.vps.MprPresentation.Projection;
import org.weasis.dicom.codec.vps.MprPresentationIO;
import org.weasis.dicom.codec.vps.MprPresentationIO.Author;
import org.weasis.dicom.codec.vps.MprPresentationIO.Content;
import org.weasis.dicom.codec.vps.MprViewGeometry;
import org.weasis.dicom.codec.vps.Unapplied;
import org.weasis.dicom.codec.vps.VolumeInput;
import org.weasis.dicom.codec.vps.VolumeInput.Instance;
import org.weasis.dicom.codec.vps.VolumetricAnnotation;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;
import org.weasis.dicom.explorer.LoadDicomObjects;
import org.weasis.dicom.viewer2d.mip.MipView;
import org.weasis.dicom.viewer2d.mpr.MprPlacement.Framing;
import org.weasis.dicom.viewer2d.mpr.MprPlacement.Hint;
import org.weasis.dicom.viewer2d.mpr.MprPlacement.Shown;
import org.weasis.dicom.viewer2d.mpr.MprPlacement.Solution;
import org.weasis.dicom.viewer2d.mpr.MprPlacement.Turn;
import org.weasis.dicom.viewer2d.mpr.MprState.PlaneState;
import org.weasis.dicom.viewer2d.mpr.MprView.Plane;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.ColorLut;
import org.weasis.opencv.op.lut.LutShape;
import org.weasis.opencv.op.lut.colormap.ColorMap;

/**
 * Keeps the views of an MPR as DICOM presentation states (PS3.3 A.80.1: Grayscale Planar MPR, or
 * Compositing Planar MPR for a view with a color map) and goes back to them. One object holds one
 * view; the views saved together share a collection.
 *
 * <p>The geometry is always read from the standard attributes and turned into an {@link MprState},
 * so that a presentation state, a setup and a session drive the MPR the same way. What Weasis adds
 * for itself (the turn of each plane, the color map, the editable drawings) is used only where it
 * agrees with them.
 */
final class MprPresentations {
  private static final Logger LOGGER = LoggerFactory.getLogger(MprPresentations.class);

  private static final String PLANE = "plane"; // NON-NLS

  /**
   * System property (configurable in {@code base.json}) that offers the experimental saving of the
   * views; false by default.
   */
  static final String P_SAVE = "weasis.mpr.presentation.save.enable";

  /** In English, for the commands. */
  static final String SAVING_OFF =
      "Saving the views of an MPR is experimental and off: set " + P_SAVE + " to true"; // NON-NLS

  /** How far apart two values of the slices of a volume may be (mm, or a direction cosine). */
  private static final double SAME = 1e-3;

  /** Why the views of an MPR cannot be kept: what PS3.3 C.11.23.1 asks of an input volume. */
  enum Obstacle {
    NOT_BUILT("The volume of the MPR is not built"),
    NO_POSITION("The images have no position in the patient or no frame of reference"),
    NOT_GRAYSCALE("The images are not MONOCHROME2"),
    NOT_UNIFORM("The images do not all have the same size, spacing, depth and orientation"),
    TILTED("The slices are not stacked at a right angle (gantry tilt)");

    private final String description;

    Obstacle(String description) {
      this.description = description;
    }

    /** In English, for the commands. */
    String description() {
      return description;
    }
  }

  /**
   * What going to a state has done.
   *
   * @param planes the state shown in each plane
   * @param drawings the identifiers of the drawings added to the volume
   */
  record Applied(
      Map<Plane, VolumetricPrSpecialElement> planes,
      Set<Unapplied> unapplied,
      List<String> drawings) {}

  private MprPresentations() {}

  // ------------------------------------------------------------------------------- saving

  /**
   * Whether the views can be saved. Reading a state needs no setting: only the objects Weasis adds
   * to a study wait for more tests.
   */
  static boolean isSavingEnabled(WProperties preferences) {
    return preferences.getBooleanProperty(P_SAVE, false);
  }

  static WProperties systemPreferences() {
    return GuiUtils.getUICore().getSystemPreferences();
  }

  /** What prevents saving the views, empty when they can be. */
  static Optional<Obstacle> obstacle(MprContainer container) {
    Volume<?, ?> volume = container.getMprController().getVolume();
    if (volume == null || volume.getStack() == null) {
      return Optional.of(Obstacle.NOT_BUILT);
    }
    if (volume.isBasic() || frameOfReference(volume) == null) {
      return Optional.of(Obstacle.NO_POSITION);
    }
    return Optional.ofNullable(obstacle(volume.getStack()));
  }

  private static Obstacle obstacle(OriginalStack stack) {
    List<DicomImageElement> images = stack.getSourceStack();
    if (images.size() < 2) {
      return Obstacle.NOT_UNIFORM;
    }
    DicomImageElement first = images.getFirst();
    GeometryOfSlice reference = first.getSliceGeometry();
    if (reference == null) {
      return Obstacle.NO_POSITION;
    }
    Vector3d normal = reference.getNormal();
    Vector3d previous = null;
    for (DicomImageElement image : images) {
      GeometryOfSlice geometry = image.getSliceGeometry();
      if (geometry == null) {
        return Obstacle.NO_POSITION;
      }
      if (!"MONOCHROME2" // NON-NLS
          .equalsIgnoreCase(TagD.getTagValue(image, Tag.PhotometricInterpretation, String.class))) {
        return Obstacle.NOT_GRAYSCALE;
      }
      if (!sameGrid(stack, first, image)
          || geometry.getRow().distance(reference.getRow()) > SAME
          || geometry.getColumn().distance(reference.getColumn()) > SAME
          || geometry.getVoxelSpacing().distance(reference.getVoxelSpacing()) > SAME) {
        return Obstacle.NOT_UNIFORM;
      }
      if (previous != null) {
        Vector3d step = geometry.getTLHC().sub(previous, new Vector3d());
        double along = Math.abs(step.dot(normal));
        if (along < SAME) {
          return Obstacle.NOT_UNIFORM; // two images at the same position
        }
        // a rounded position moves a slice sideways by far less than a tilt does
        if (new Vector3d(step).cross(normal).length() > Math.max(0.05, 0.005 * along)) {
          return Obstacle.TILTED;
        }
      }
      previous = new Vector3d(geometry.getTLHC());
    }
    return null;
  }

  private static boolean sameGrid(OriginalStack stack, DicomImageElement a, DicomImageElement b) {
    for (int tag : new int[] {Tag.Rows, Tag.Columns, Tag.BitsStored}) {
      if (!Objects.equals(TagD.getTagValue(a, tag), TagD.getTagValue(b, tag))) {
        return false;
      }
    }
    return Objects.equals(uid(stack, a, Tag.SOPClassUID), uid(stack, b, Tag.SOPClassUID))
        && Objects.equals(
            uid(stack, a, Tag.FrameOfReferenceUID), uid(stack, b, Tag.FrameOfReferenceUID));
  }

  private static String frameOfReference(Volume<?, ?> volume) {
    OriginalStack stack = volume.getStack();
    return uid(stack, stack.getMiddleImage(), Tag.FrameOfReferenceUID);
  }

  /**
   * An identifier the series holds for its images, unless an image has its own; the data set, which
   * may be read again from the file, comes last.
   */
  private static String uid(OriginalStack stack, DicomImageElement image, int tag) {
    String uid = TagD.getTagValue(image, tag, String.class);
    if (!StringUtil.hasText(uid)) {
      uid = TagD.getTagValue(stack.getSeries(), tag, String.class);
    }
    if (!StringUtil.hasText(uid)) {
      Attributes header = image.getMediaReader().getDicomObject();
      uid = header == null ? null : header.getString(tag);
    }
    return StringUtil.hasText(uid) ? uid : null;
  }

  /**
   * Adds the views of the planes to the study as presentation states; on the event dispatch thread.
   *
   * @param planes the planes to keep, null for the ones the MPR shows
   * @return the objects, in the order of the planes
   */
  static List<VolumetricPrSpecialElement> save(
      MprContainer container, String name, Collection<Plane> planes) {
    if (!isSavingEnabled(systemPreferences())) {
      throw new IllegalStateException(SAVING_OFF);
    }
    obstacle(container)
        .ifPresent(
            o -> {
              throw new IllegalStateException(o.description());
            });
    List<Plane> kept = new ArrayList<>();
    for (Plane plane : Plane.values()) {
      if ((planes == null || planes.contains(plane)) && container.getMprView(plane) != null) {
        kept.add(plane);
      }
    }
    if (kept.isEmpty()) {
      throw new IllegalArgumentException("The MPR does not show that plane");
    }
    Volume<?, ?> volume = container.getMprController().getVolume();
    Attributes header = volume.getStack().getMiddleImage().getMediaReader().getDicomObject();
    if (!(volume.getStack().getSeries().getTagValue(TagW.ExplorerModel)
        instanceof DicomModel model)) {
      throw new IllegalStateException("The series does not belong to a study");
    }

    String collection = kept.size() > 1 ? UIDUtils.createUID() : null;
    String series = UIDUtils.createUID();
    MprState state = MprState.capture(container);
    Map<Plane, List<Graphic>> drawings = drawings(container, kept);
    Author author = author();
    Attributes[] objects = new Attributes[kept.size()];
    for (int i = 0; i < objects.length; i++) {
      Plane plane = kept.get(i);
      MprPresentation view = view(container, state, plane, drawings.get(plane), name, collection);
      objects[i] = MprPresentationIO.write(view, header, series, i + 1, author);
    }
    GuiExecutor.invokeAndRethrow(new LoadDicomObjects(model, OpeningViewer.NONE, objects));

    List<VolumetricPrSpecialElement> loaded = of(container);
    List<VolumetricPrSpecialElement> saved = new ArrayList<>();
    for (Attributes object : objects) {
      String uid = object.getString(Tag.SOPInstanceUID);
      loaded.stream().filter(e -> uid.equals(e.getSopInstanceUID())).forEach(saved::add);
    }
    if (saved.size() != objects.length) {
      throw new IllegalStateException("The presentation states could not be added to the study");
    }
    return saved;
  }

  private static Author author() {
    String station = null;
    try {
      station = InetAddress.getLocalHost().getHostName();
    } catch (UnknownHostException e) {
      LOGGER.debug("No station name", e);
    }
    return new Author(
        AppProperties.WEASIS_USER,
        AppProperties.WEASIS_NAME,
        AppProperties.WEASIS_VERSION,
        station,
        new Date());
  }

  /**
   * The drawings of the volume, each one in the first plane it lies in. The ones that lie in none
   * go with the first plane: they show as soon as a view reaches them.
   */
  private static Map<Plane, List<Graphic>> drawings(MprContainer container, List<Plane> planes) {
    Map<Plane, List<Graphic>> byPlane = new EnumMap<>(Plane.class);
    planes.forEach(p -> byPlane.put(p, new ArrayList<>()));
    for (Graphic graphic : container.collectDrawings()) {
      Plane home =
          planes.stream()
              .filter(
                  p -> container.getMprView(p).getGraphicManager().getModels().contains(graphic))
              .findFirst()
              .orElse(planes.getFirst());
      byPlane.get(home).add(graphic);
    }
    return byPlane;
  }

  /** What a view of the MPR shows. */
  private static MprPresentation view(
      MprContainer container,
      MprState state,
      Plane plane,
      List<Graphic> graphics,
      String name,
      String collection) {
    MprView view = container.getMprView(plane);
    Volume<?, ?> volume = container.getMprController().getVolume();
    List<VolumetricAnnotation> annotations =
        graphics.stream().flatMap(g -> MprDrawings.toAnnotations(g).stream()).toList();
    String json =
        state.writeTo(JsonUtil.createObjectBuilder().add(PLANE, plane.name())).build().toString();
    return new MprPresentation(
        name,
        collection,
        frameOfReference(volume),
        input(volume.getStack()),
        geometry(container, plane),
        projection(state.mip()),
        display(view),
        annotations,
        new Payload(json, graphics.isEmpty() ? null : MprGraphicStore.toXml(graphics)));
  }

  /** The plane, the area and the slab a view shows, in patient coordinates. */
  static MprViewGeometry geometry(MprContainer container, Plane plane) {
    MprController controller = container.getMprController();
    MprView view = container.getMprView(plane);
    AxesControl axes = controller.getAxesControl();
    VolumeFrame frame =
        VolumeFrame.of(controller.getVolume())
            .orElseThrow(() -> new IllegalStateException(Obstacle.NO_POSITION.description()));
    int extension = controller.getMprAxis(plane).getThicknessExtension();
    boolean laidOut = view.getWidth() > 0 && view.getHeight() > 0;
    Framing framing =
        laidOut
            ? new Framing(
                view.getViewModel().getViewScale(),
                view.getViewModel().getModelOffsetX(),
                view.getViewModel().getModelOffsetY(),
                view.getWidth(),
                view.getHeight())
            : new Framing(1, 0, 0, frame.sliceSize(), frame.sliceSize());
    int degrees = view.getActionValue(ActionW.ROTATION.cmd()) instanceof Integer d ? d : 0;
    return MprPlacement.describe(
        frame,
        plane,
        axes.getCenter(),
        axes.getGlobalRotation(),
        new Turn(
            axes.getRotationOffset(plane),
            degrees,
            Boolean.TRUE.equals(view.getActionValue(ActionW.FLIP.cmd()))),
        framing,
        extension > 0 ? (2 * extension + 1) * frame.unit() : 0);
  }

  private static Projection projection(String mip) {
    if ("min".equalsIgnoreCase(mip)) { // NON-NLS
      return Projection.MINIMUM_IP;
    }
    return "mean".equalsIgnoreCase(mip) ? Projection.AVERAGE_IP : Projection.MAXIMUM_IP; // NON-NLS
  }

  private static MipView.Type type(Projection projection) {
    return switch (projection) {
      case MINIMUM_IP -> MipView.Type.MIN;
      case AVERAGE_IP -> MipView.Type.MEAN;
      case MAXIMUM_IP -> MipView.Type.MAX;
    };
  }

  private static Display display(MprView view) {
    LutShape shape = value(view, ActionW.LUT_SHAPE.cmd(), LutShape.class);
    return new Display(
        value(view, ActionW.WINDOW.cmd(), Double.class),
        value(view, ActionW.LEVEL.cmd(), Double.class),
        shape != null && shape.isFunction() ? shape.getFunctionType().name() : null,
        Boolean.TRUE.equals(value(view, ActionW.INVERT_LUT.cmd(), Boolean.class)),
        view.getDisplayOpManager()
            .getParamValue(PseudoColorOp.OP_NAME, PseudoColorOp.P_LUT, ByteLut.class)
            .filter(PseudoColorOp::mapsColors)
            .map(ColorMap::fromByteLut)
            .orElse(null));
  }

  private static <T> T value(MprView view, String param, Class<T> type) {
    return view.getDisplayOpManager().getParamValue(WindowOp.OP_NAME, param, type).orElse(null);
  }

  private static VolumeInput input(OriginalStack stack) {
    Map<String, List<Integer>> frames = new LinkedHashMap<>();
    Map<String, String> classes = new LinkedHashMap<>();
    for (DicomImageElement image : stack.getSourceStack()) {
      String uid = TagD.getTagValue(image, Tag.SOPInstanceUID, String.class);
      classes.put(uid, uid(stack, image, Tag.SOPClassUID));
      List<Integer> numbers = frames.computeIfAbsent(uid, _ -> new ArrayList<>());
      Integer count = TagD.getTagValue(image, Tag.NumberOfFrames, Integer.class);
      if (count != null && count > 1 && image.getKey() instanceof Integer index) {
        numbers.add(index + 1);
      }
    }
    List<Instance> instances = new ArrayList<>(frames.size());
    frames.forEach(
        (uid, numbers) ->
            instances.add(
                new Instance(
                    classes.get(uid),
                    uid,
                    numbers.isEmpty()
                        ? null
                        : numbers.stream().mapToInt(Integer::intValue).sorted().toArray())));
    return new VolumeInput(
        TagD.getTagValue(stack.getSeries(), Tag.SeriesInstanceUID, String.class), instances);
  }

  // ------------------------------------------------------------------------------- listing

  /** The states of the volume the MPR shows, the most recent first. */
  static List<VolumetricPrSpecialElement> of(MprContainer container) {
    Volume<?, ?> volume = container.getMprController().getVolume();
    if (volume == null || volume.getStack() == null) {
      return List.of();
    }
    Set<String> images = new HashSet<>();
    for (DicomImageElement image : volume.getStack().getSourceStack()) {
      images.add(TagD.getTagValue(image, Tag.SOPInstanceUID, String.class));
    }
    String patient = DicomModel.getPatientPseudoUID(volume.getStack().getSeries());
    List<VolumetricPrSpecialElement> states = new ArrayList<>();
    for (VolumetricPrSpecialElement state :
        HiddenSeriesManager.getHiddenElementsFromPatient(
            VolumetricPrSpecialElement.class, patient)) {
      if (state.isPlanarMpr() && state.getReferencedImages().stream().anyMatch(images::contains)) {
        states.add(state);
      }
    }
    states.sort(
        Comparator.comparing(
                MprPresentations::creation, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(s -> s.getDicomObject().getInt(Tag.InstanceNumber, 0)));
    return states;
  }

  static Date creation(VolumetricPrSpecialElement state) {
    return state.getDicomObject().getDate(Tag.PresentationCreationDateAndTime);
  }

  /** The states with one entry for the ones saved together, the first of them. */
  static List<VolumetricPrSpecialElement> choices(MprContainer container) {
    List<VolumetricPrSpecialElement> choices = new ArrayList<>();
    Set<String> collections = new HashSet<>();
    for (VolumetricPrSpecialElement state : of(container)) {
      if (state.getCollectionUID() == null || collections.add(state.getCollectionUID())) {
        choices.add(state);
      }
    }
    return choices;
  }

  // ------------------------------------------------------------------------------- applying

  private record View(VolumetricPrSpecialElement element, Content content, JsonObject payload) {
    MprPresentation presentation() {
      return content.presentation();
    }

    Plane plane() {
      String name = payload == null ? "" : payload.getString(PLANE, "");
      for (Plane plane : Plane.values()) {
        if (plane.name().equals(name)) {
          return plane;
        }
      }
      return null;
    }
  }

  /**
   * Shows the view of a state and the ones saved with it; on the event dispatch thread, once the
   * volume is built.
   *
   * @throws IllegalArgumentException when the state cannot be shown, with the reason
   */
  static Applied apply(MprContainer container, VolumetricPrSpecialElement state) {
    Volume<?, ?> volume = container.getMprController().getVolume();
    VolumeFrame frame =
        VolumeFrame.of(volume)
            .orElseThrow(() -> new IllegalStateException(Obstacle.NO_POSITION.description()));
    List<VolumetricPrSpecialElement> candidates = of(container);
    if (!candidates.contains(state)) {
      throw new IllegalArgumentException("The presentation state is not for this volume");
    }
    // the one asked for comes first: it is the one that must be shown
    List<VolumetricPrSpecialElement> elements = new ArrayList<>(state.collection(candidates));
    elements.remove(state);
    elements.addFirst(state);
    String frameOfReference = frameOfReference(volume);
    Set<Unapplied> unapplied = EnumSet.noneOf(Unapplied.class);
    List<View> views = new ArrayList<>();
    for (VolumetricPrSpecialElement element : elements) {
      try {
        Content content = MprPresentationIO.read(element.getDicomObject());
        if (!content.presentation().frameOfReferenceUID().equals(frameOfReference)) {
          throw new IllegalArgumentException(
              "The presentation state has another frame of reference than the volume");
        }
        views.add(new View(element, content, json(content.presentation().payload().state())));
        unapplied.addAll(content.unapplied());
      } catch (IllegalArgumentException e) {
        if (element == state) {
          throw e;
        }
        LOGGER.warn("A view of {} is left out: {}", state.getName(), e.getMessage());
        unapplied.add(Unapplied.OTHER_PLANES);
      }
    }

    Solution solution =
        MprPlacement.solve(
            frame, views.stream().map(v -> v.presentation().geometry()).toList(), hint(views));
    if (!solution.others().isEmpty()) {
      unapplied.add(Unapplied.OTHER_PLANES);
    }
    Map<Plane, VolumetricPrSpecialElement> shown = new EnumMap<>(Plane.class);
    solution.planes().forEach((p, s) -> shown.put(p, views.get(s.index()).element()));
    List<String> drawings = addDrawings(container, views);
    toState(container, frame, views, solution, unapplied).applyTo(container);
    container.rebuildDrawings();
    return new Applied(shown, unapplied, drawings);
  }

  private static JsonObject json(String text) {
    if (text == null) {
      return null;
    }
    try (JsonReader reader = JsonUtil.createReader(new StringReader(text))) {
      return reader.readObject();
    } catch (JsonException | IllegalStateException e) {
      LOGGER.warn("The state kept in the presentation state cannot be read", e);
      return null;
    }
  }

  private static MprState stateOf(View view) {
    try {
      return view.payload() == null ? null : MprState.fromJson(view.payload());
    } catch (RuntimeException e) {
      LOGGER.warn("The state kept in the presentation state cannot be read", e);
      return null;
    }
  }

  private static Hint hint(List<View> views) {
    MprState state = stateOf(views.getFirst());
    if (state == null) {
      return Hint.NONE;
    }
    double[] c = state.crosshair();
    double[] r = state.rotation();
    Map<Plane, Turn> turns = new EnumMap<>(Plane.class);
    state
        .planes()
        .forEach(
            (plane, p) ->
                turns.put(plane, new Turn(p.offset(), p.view().rotation(), p.view().flip())));
    return new Hint(
        c != null && c.length == 3 ? new Vector3d(c) : null,
        r != null && r.length == 4 ? new Quaterniond(r[0], r[1], r[2], r[3]) : null,
        views.stream().map(View::plane).toList(),
        turns);
  }

  /** The state of the MPR that shows the solution; the other planes keep their presentation. */
  private static MprState toState(
      MprContainer container,
      VolumeFrame frame,
      List<View> views,
      Solution solution,
      Set<Unapplied> unapplied) {
    MprState current = MprState.capture(container);
    Map<Plane, PlaneState> planes = new EnumMap<>(Plane.class);
    planes.putAll(current.planes());
    Projection projection = null;
    for (Map.Entry<Plane, Shown> entry : solution.planes().entrySet()) {
      Plane plane = entry.getKey();
      Shown shown = entry.getValue();
      View view = views.get(shown.index());
      MprPresentation presentation = view.presentation();
      MprViewGeometry geometry = presentation.geometry();
      if (geometry.slab() > 0) {
        if (projection == null) {
          projection = presentation.projection();
        } else if (projection != presentation.projection()) {
          unapplied.add(Unapplied.PROJECTION);
        }
      }
      MprView canvas = container.getMprView(plane);
      PlaneState now = current.planes().get(plane);
      if (canvas == null || now == null) {
        continue;
      }
      boolean laidOut = canvas.getWidth() > 0 && canvas.getHeight() > 0;
      int size = frame.sliceSize();
      double scale =
          shown
              .area()
              .scale(laidOut ? canvas.getWidth() : size, laidOut ? canvas.getHeight() : size);
      ViewPresentation framed =
          grayLevels(view, plane, now.view(), presentation.display())
              .withFraming(
                  now.view().context(),
                  scale,
                  shown.area().panX(scale),
                  shown.area().panY(scale),
                  shown.turn().degrees(),
                  shown.turn().flip());
      int thickness = geometry.slab() > 0 ? MprState.extentOf(geometry.slab(), frame.unit()) : 0;
      planes.put(plane, new PlaneState(thickness, shown.turn().offset(), framed));
    }
    Vector3d c = solution.crosshair();
    Quaterniond r = solution.rotation();
    return new MprState(
        current.series(),
        current.grid(),
        new double[] {c.x, c.y, c.z},
        new double[] {r.x, r.y, r.z, r.w},
        projection == null ? current.mip() : type(projection).name().toLowerCase(Locale.ROOT),
        null,
        planes);
  }

  /**
   * The window and the colors of a state. What Weasis kept for itself (the preset, the name of the
   * color map) is used where it shows the same as the standard attributes, which decide.
   */
  private static ViewPresentation grayLevels(
      View view, Plane plane, ViewPresentation now, Display display) {
    MprState kept = stateOf(view);
    PlaneState own = kept == null || view.plane() != plane ? null : kept.planes().get(plane);
    return withDisplay(own == null ? now : own.view(), own != null, display);
  }

  /**
   * @param kept whether the presentation is the one Weasis kept in the state, rather than the
   *     current one of the view
   */
  static ViewPresentation withDisplay(ViewPresentation base, boolean kept, Display display) {
    boolean levels = display.window() != null;
    boolean sameLevels =
        !levels
            || (kept
                && near(base.window(), display.window())
                && near(base.level(), display.level()));
    boolean sameColors = displayOf(base).hasColorsOf(display);
    if (sameLevels && sameColors) {
      return base;
    }
    return base.withGrayLevels(
        levels ? display.window() : base.window(),
        levels ? display.level() : base.level(),
        levels ? functionOf(display) : base.lutShape(),
        sameColors ? base.colorMap() : register(display.colorMap()),
        sameColors ? base.invert() : display.inverse());
  }

  private static Display displayOf(ViewPresentation view) {
    return new Display(
        view.window(),
        view.level(),
        view.lutShape(),
        view.invert(),
        ViewState.colorMapOf(view.colorMap())
            .filter(PseudoColorOp::mapsColors)
            .map(ColorMap::fromByteLut)
            .orElse(null));
  }

  private static String functionOf(Display display) {
    return display.function() == null
        ? LutShape.LINEAR.getFunctionType().name()
        : display.function();
  }

  /** The identifier of the color map, added to those of this session; null is no color map. */
  private static String register(ColorMap map) {
    if (map == null) {
      return ColorLut.IMAGE.getByteLut().name();
    }
    ColorMapRegistry.getInstance().addImported(map);
    return map.id();
  }

  private static boolean near(Double a, double b) {
    return a != null && Math.abs(a - b) <= 1e-6 * Math.max(1, Math.abs(b));
  }

  /** Adds the drawings of the views to the ones of the volume, the same ones being replaced. */
  private static List<String> addDrawings(MprContainer container, List<View> views) {
    MprGraphicStore store = container.getMprController().getGraphicStore();
    container.collectDrawings();
    List<String> added = new ArrayList<>();
    for (View view : views) {
      MprPresentation presentation = view.presentation();
      List<Graphic> graphics = MprGraphicStore.fromXml(presentation.payload().graphics());
      if (!MprDrawings.describe(graphics, presentation.annotations())) {
        graphics = MprDrawings.toGraphics(presentation, view.element().getSopInstanceUID());
      }
      for (Graphic graphic : graphics) {
        if (store.put(graphic)) {
          added.add(graphic.getUuid());
        }
      }
    }
    return added;
  }
}
