/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import java.io.File;
import java.net.URL;
import java.util.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import org.dcm4che3.data.Tag;
import org.dcm4che3.util.UIDUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.GuiUtils.IconColor;
import org.weasis.core.api.media.data.*;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.ui.model.FrameGraphics;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.util.tree.DefaultTreeCheckingModel;
import org.weasis.core.ui.util.tree.TreeCheckingModel;
import org.weasis.core.util.LangUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.DicomSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomSorter;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.dicom.explorer.main.ItemTexts;
import org.weasis.dicom.explorer.pr.DicomPrSerializer;

public class CheckTreeModel {
  private static final Logger LOGGER = LoggerFactory.getLogger(CheckTreeModel.class);

  public static final TagW SourceSeriesForPR = new TagW("SourceSeriesForPR", TagType.OBJECT);

  /** What the tree offers to export. */
  public enum Scope {
    /** Every loaded study, for the user to choose in. */
    ALL,
    /** Only the {@link NewObjects new objects} of one patient, all checked. */
    NEW
  }

  protected final DefaultMutableTreeNode rootNode;
  protected final DefaultTreeModel model;
  protected final TreeCheckingModel checkingModel;
  protected final List<TreePath> defaultSelectedPaths;
  protected final DicomModel dicomModel;
  private final List<Runnable> scopeListeners = new ArrayList<>();
  private Scope scope = Scope.ALL;
  private MediaSeriesGroup scopePatient;
  private boolean scopeOffered = true;

  public CheckTreeModel(DicomModel dicomModel) {
    this.dicomModel = dicomModel == null ? DicomModel.detached() : dicomModel;
    this.rootNode = new DefaultMutableTreeNode();
    this.model = buildModel(this.dicomModel);
    this.checkingModel = new DefaultTreeCheckingModel(model);
    this.defaultSelectedPaths = Collections.synchronizedList(new ArrayList<>());
  }

  public Scope getScope() {
    return scope;
  }

  /** The patient whose new objects are shown, null when every loaded study is. */
  public MediaSeriesGroup getScopePatient() {
    return scopePatient;
  }

  /** Whether the pages let the user switch between the scopes; a dialog with its own filter not. */
  public boolean isScopeOffered() {
    return scopeOffered;
  }

  public void setScopeOffered(boolean scopeOffered) {
    this.scopeOffered = scopeOffered;
  }

  /** Told after the scope, and so the content of the tree, changed. */
  public void addScopeListener(Runnable listener) {
    scopeListeners.add(Objects.requireNonNull(listener));
  }

  /**
   * Shows every loaded study with nothing checked, as the tree is built.
   *
   * @see #showNew(MediaSeriesGroup)
   */
  public void showAll() {
    rebuild(Scope.ALL, null);
  }

  /**
   * Shows only the new objects of a patient, all checked: the objects built in memory and the
   * presentation states of the images whose graphics are new.
   */
  public void showNew(MediaSeriesGroup patient) {
    rebuild(Scope.NEW, Objects.requireNonNull(patient));
    // every node, so the checking does not depend on how the model propagates it
    List<TreePath> paths = new ArrayList<>();
    Enumeration<?> nodes = rootNode.depthFirstEnumeration();
    while (nodes.hasMoreElements()) {
      if (nodes.nextElement() instanceof DefaultMutableTreeNode node && node != rootNode) {
        paths.add(new TreePath(node.getPath()));
      }
    }
    checkingModel.setCheckingPaths(paths.toArray(TreePath[]::new));
  }

  /**
   * Unchecks, among the new objects shown, the ones that are not of that series: what is left is
   * the series built in memory, or the new graphics of the series.
   */
  public void keepOnly(MediaSeries<?> series) {
    List<TreePath> paths = new ArrayList<>();
    Enumeration<?> nodes = rootNode.depthFirstEnumeration();
    while (nodes.hasMoreElements()) {
      if (nodes.nextElement() instanceof DefaultMutableTreeNode node
          && node.isLeaf()
          && node.getParent() instanceof DefaultMutableTreeNode parent
          && parent.getUserObject() instanceof MediaSeries<?> shown
          && (shown == series || shown.getTagValue(SourceSeriesForPR) == series)) {
        paths.add(new TreePath(node.getPath()));
      }
    }
    checkingModel.setCheckingPaths(paths.toArray(TreePath[]::new));
  }

  private void rebuild(Scope newScope, MediaSeriesGroup patient) {
    scope = newScope;
    scopePatient = patient;
    defaultSelectedPaths.clear();
    checkingModel.clearChecking();
    rootNode.removeAllChildren();
    populate(patient);
    model.reload();
    List.copyOf(scopeListeners).forEach(Runnable::run);
  }

  public DicomModel getDicomModel() {
    return dicomModel;
  }

  public DefaultMutableTreeNode getRootNode() {
    return rootNode;
  }

  public DefaultTreeModel getModel() {
    return model;
  }

  public TreeCheckingModel getCheckingModel() {
    return checkingModel;
  }

  public TreePath[] getCheckingPaths() {
    return checkingModel.getCheckingPaths();
  }

  public void setDefaultSelectionPaths(List<TreePath> selectedPaths) {
    defaultSelectedPaths.clear();
    defaultSelectedPaths.addAll(selectedPaths);
  }

  public List<TreePath> getDefaultSelectedPaths() {
    return defaultSelectedPaths;
  }

  /**
   * Builds the tree of every loaded study under the root node, when the model is created; a model
   * of something else (a query result) adds its own nodes here.
   */
  protected synchronized DefaultTreeModel buildModel(DicomModel dicomModel) {
    populate(null);
    return new DefaultTreeModel(rootNode, false);
  }

  /** Adds the nodes of a series to its study, in the tree of every loaded study. */
  protected void buildSeries(DefaultMutableTreeNode studyNode, Series<?> series) {
    buildObjects(studyNode, series);
    buildGraphics(studyNode, series, false);
  }

  // What is new of a series: the series itself when built in memory, and its new graphics
  private void buildNewSeries(DefaultMutableTreeNode studyNode, Series<?> series) {
    if (NewObjects.isNew(series)) {
      buildObjects(studyNode, series);
    }
    buildGraphics(studyNode, series, true);
  }

  private void buildObjects(DefaultMutableTreeNode studyNode, Series<?> series) {
    DefaultMutableTreeNode seriesNode = new ToolTipSeriesNode(series, true);
    if (series instanceof DicomSeries dicomSeries) {
      List<DicomSpecialElement> specialElements = dicomSeries.getAllDicomSpecialElement();
      if (specialElements != null) {
        for (DicomSpecialElement specialElement : specialElements) {
          seriesNode.add(
              new DefaultMutableTreeNode(specialElement, false) {
                @Override
                public String toString() {
                  DicomSpecialElement d = (DicomSpecialElement) getUserObject();
                  StringBuilder buf = new StringBuilder();
                  boolean newElement = initToolTipText(d, buf);
                  buf.append(
                      newElement ? GuiUtils.escapeHtml(d.getShortLabel()) : d.getShortLabel());
                  if (newElement) {
                    buf.append(GuiUtils.HTML_END);
                    return buf.toString();
                  }
                  return GuiUtils.plainText(buf.toString());
                }
              });
        }
      }
    }

    List<?> children = Collections.list(studyNode.children());
    int index = Collections.binarySearch(children, seriesNode, DicomSorter.SERIES_COMPARATOR);
    index = index < 0 ? -(index + 1) : index;
    studyNode.insert(seriesNode, index);

    synchronized (series) { // NOSONAR lock object is the list for iterating its elements safely
      for (MediaElement dicom : series.getMedias(null, null)) {
        seriesNode.add(
            new DefaultMutableTreeNode(dicom, false) {
              @Override
              public String toString() {
                MediaElement m = (MediaElement) getUserObject();
                Integer val = TagD.getTagValue(m, Tag.InstanceNumber, Integer.class);
                StringBuilder buf = new StringBuilder();
                if (val != null) {
                  buf.append("[");
                  buf.append(val);
                  buf.append("] ");
                }
                String sopUID = TagD.getTagValue(m, Tag.SOPInstanceUID, String.class);
                if (sopUID != null) {
                  buf.append(sopUID);
                }
                return buf.toString();
              }
            });
      }
    }
  }

  /**
   * The presentation states the graphics of a series would give, as a series of its own after the
   * series: one object for the series, with a leaf for each image with graphics. With {@code
   * newOnly}, only a series whose graphics changed since the last send, with all its images: the
   * state is written again as a whole.
   */
  private void buildGraphics(DefaultMutableTreeNode studyNode, Series<?> series, boolean newOnly) {
    if (newOnly && !NewObjects.hasNewGraphics(series)) {
      return;
    }
    DefaultMutableTreeNode prVirtualNode = null;
    synchronized (series) { // NOSONAR lock object is the list for iterating its elements safely
      for (MediaElement dicom : series.getMedias(null, null)) {
        // The graphics of the image, or of every frame of a video that has drawings
        List<GraphicModel> models = FrameGraphics.modelsOf(dicom);
        if (models.isEmpty()) {
          continue;
        }
        if (prVirtualNode == null) {
          prVirtualNode = new ToolTipSeriesNode(graphicsSeries(series), true);
          studyNode.insert(prVirtualNode, graphicsIndex(studyNode, series));
        }
        prVirtualNode.add(new GraphicsNode(dicom, models.getFirst()));
      }
    }
  }

  // After the series the graphics belong to, or at its place when the tree does not show it
  private static int graphicsIndex(DefaultMutableTreeNode studyNode, Series<?> series) {
    List<?> children = Collections.list(studyNode.children());
    for (int i = 0; i < children.size(); i++) {
      if (children.get(i) instanceof DefaultMutableTreeNode node
          && node.getUserObject() == series) {
        return i + 1;
      }
    }
    int index =
        Collections.binarySearch(
            children, new DefaultMutableTreeNode(series), DicomSorter.SERIES_COMPARATOR);
    return index < 0 ? -(index + 1) : index + 1;
  }

  private static Series<?> graphicsSeries(Series<?> series) {
    String seriesInstanceUID = UIDUtils.createUID();
    Series<?> prSeries = new DicomSeries(seriesInstanceUID);
    prSeries.setTag(
        TagD.get(Tag.SeriesNumber), TagD.getTagValue(series, Tag.SeriesNumber, Integer.class));
    prSeries.setTag(TagD.get(Tag.Modality), "PR");
    prSeries.setTag(TagD.get(Tag.SeriesInstanceUID), seriesInstanceUID);
    prSeries.setTag(TagW.ObjectToSave, Boolean.TRUE);
    prSeries.setTag(SourceSeriesForPR, series);
    prSeries.setTag(TagD.get(Tag.SeriesDescription), graphicsDescription(series));
    return prSeries;
  }

  // The description of the image series, the mark of the graphics and the name given to their state
  private static String graphicsDescription(MediaSeries<?> series) {
    String description =
        Optional.ofNullable(TagD.getTagValue(series, Tag.SeriesDescription, String.class))
                .orElse("")
            + " [GRAPHICS]"; // NON-NLS
    return series.getTagValue(DicomPrSerializer.STATE_NAME) instanceof String name
            && StringUtil.hasText(name)
        ? description + " " + name
        : description;
  }

  /** The image series of a series of graphics of the tree, null for another series. */
  public static MediaSeries<?> sourceOfGraphics(Object series) {
    return series instanceof MediaSeries<?> graphics
            && graphics.getTagValue(SourceSeriesForPR) instanceof MediaSeries<?> source
        ? source
        : null;
  }

  /** The name the state written for the graphics of an image series gets, null for the default. */
  public static String getStateName(MediaSeries<?> source) {
    return source != null
            && source.getTagValue(DicomPrSerializer.STATE_NAME) instanceof String name
            && StringUtil.hasText(name)
        ? name
        : null;
  }

  /** Names the state of the graphics of the series a node of graphics stands for. */
  public void setStateName(DefaultMutableTreeNode graphicsNode, String name) {
    if (graphicsNode.getUserObject() instanceof Series<?> graphics
        && sourceOfGraphics(graphics) instanceof MediaSeries<?> source) {
      source.setTag(DicomPrSerializer.STATE_NAME, StringUtil.hasText(name) ? name.strip() : null);
      graphics.setTag(TagD.get(Tag.SeriesDescription), graphicsDescription(source));
      model.nodeChanged(graphicsNode);
    }
  }

  /** The graphics of one image, a part of the presentation state of its series. */
  public static final class GraphicsNode extends DefaultMutableTreeNode {
    private final transient MediaElement image;

    GraphicsNode(MediaElement image, GraphicModel model) {
      super(model, false);
      this.image = image;
    }

    public MediaElement getImage() {
      return image;
    }

    @Override
    public String toString() {
      String sopUid = TagD.getTagValue(image, Tag.SOPInstanceUID, String.class);
      Integer instance = TagD.getTagValue(image, Tag.InstanceNumber, Integer.class);
      StringBuilder buf = new StringBuilder();
      boolean isNew = NewObjects.hasNewGraphics(image);
      if (isNew) {
        appendNewMark(buf);
      }
      if (instance != null) {
        buf.append("[");
        buf.append(instance);
        buf.append("] ");
      }
      if (sopUid != null) {
        buf.append(isNew ? GuiUtils.escapeHtml(sopUid) : sopUid);
      }
      if (isNew) {
        buf.append(GuiUtils.HTML_END);
      }
      return buf.toString();
    }
  }

  /**
   * Fills the root: every patient with all its series, or one patient with its new objects only.
   *
   * @param newOf the patient whose new objects are shown, null for every loaded study
   */
  private synchronized void populate(MediaSeriesGroup newOf) {
    Collection<MediaSeriesGroup> patients =
        newOf == null ? dicomModel.getChildren(MediaSeriesGroupNode.rootNode) : List.of(newOf);
    rootNode.setUserObject(
        patients.isEmpty() ? Messages.getString("no.patient.found") : DicomExplorer.ALL_PATIENTS);
    for (MediaSeriesGroup pt : patients) {
      DefaultMutableTreeNode patientNode = new ToolTipPatientNode(pt, true);
      for (MediaSeriesGroup study : dicomModel.getChildren(pt)) {
        DefaultMutableTreeNode studyNode = new ToolTipStudyNode(study, true);
        for (MediaSeriesGroup item : dicomModel.getChildren(study)) {
          if (item instanceof Series) {
            if (newOf == null) {
              buildSeries(studyNode, (Series<?>) item);
            } else {
              buildNewSeries(studyNode, (Series<?>) item);
            }
          }
        }
        if (newOf != null && studyNode.isLeaf()) {
          continue;
        }
        List<?> children = Collections.list(patientNode.children());
        int index = Collections.binarySearch(children, studyNode, DicomSorter.STUDY_COMPARATOR);
        patientNode.insert(studyNode, index < 0 ? -(index + 1) : index);
      }
      if (newOf != null && patientNode.isLeaf()) {
        continue;
      }
      List<?> children = Collections.list(rootNode.children());
      int index = Collections.binarySearch(children, patientNode, DicomSorter.PATIENT_COMPARATOR);
      rootNode.insert(patientNode, index < 0 ? -(index + 1) : index);
    }
  }

  /** How many new objects the nodes under that one stand for. */
  static int newCount(DefaultMutableTreeNode parent) {
    int count = 0;
    Enumeration<?> nodes = parent.depthFirstEnumeration();
    while (nodes.hasMoreElements()) {
      Object node = nodes.nextElement();
      if (node instanceof DefaultMutableTreeNode seriesNode
          && seriesNode.getUserObject() instanceof MediaSeries<?> graphics
          && graphics.getTagValue(SourceSeriesForPR) instanceof MediaSeries<?> source) {
        // the graphics of a series are one object
        count += NewObjects.hasNewGraphics(source) ? 1 : 0;
      } else if (node instanceof GraphicsNode) {
        continue;
      } else if (node instanceof DefaultMutableTreeNode leaf
          && leaf.isLeaf()
          && leaf.getParent() instanceof DefaultMutableTreeNode seriesNode
          && seriesNode.getUserObject() instanceof MediaSeries<?> series
          && NewObjects.isNew(series)) {
        count++;
      }
    }
    return count;
  }

  private static String withNewCount(DefaultMutableTreeNode node, String label) {
    int count = newCount(node);
    if (count == 0) {
      return label;
    }
    return GuiUtils.HTML_START
        + GuiUtils.escapeHtml(label)
        + " <font color='" // NON-NLS
        + IconColor.ACTIONS_YELLOW.getHtmlCode()
        + "'>" // NON-NLS
        + GuiUtils.escapeHtml(Messages.format("NewObjects.count", count))
        + "</font>" // NON-NLS
        + GuiUtils.HTML_END;
  }

  private static boolean initToolTipText(TagReadable tagReadable, StringBuilder buf) {
    boolean newElement = isMarkedNew(tagReadable);
    if (newElement) {
      appendNewMark(buf);
    }
    return newElement;
  }

  private static boolean isMarkedNew(TagReadable item) {
    if (item instanceof MediaSeries<?> series) {
      return series.getTagValue(SourceSeriesForPR) instanceof MediaSeries<?> source
          ? NewObjects.hasNewGraphics(source)
          : NewObjects.isNew(series);
    }
    return LangUtil.nullToFalse((Boolean) item.getTagValue(TagW.ObjectToSave));
  }

  private static void appendNewMark(StringBuilder buf) {
    buf.append(GuiUtils.HTML_COLOR_START);
    buf.append(IconColor.ACTIONS_YELLOW.getHtmlCode());
    buf.append("'><b>NEW </b></font>"); // NON-NLS
  }

  private static String getTags(TagReadable tagReadable) {
    StringBuilder toolTips = new StringBuilder();
    toolTips.append(GuiUtils.HTML_START);
    tagReadable
        .getTagEntrySetIterator()
        .forEachRemaining(
            i -> {
              TagW tag = i.getKey();
              if (tag == null || tag == TagW.Timezone) {
                return;
              }
              String f = tag.addGMTOffset(null, tagReadable);
              toolTips.append(
                  Bundles.labeled(
                      "<b>" + tag.getDisplayedName() + "</b>",
                      GuiUtils.escapeHtml(
                          tag.getFormattedTagValue(IdentityMask.maskValue(tag, i.getValue()), f))));
              toolTips.append(GuiUtils.HTML_BR);
            });
    toolTips.append(GuiUtils.HTML_END);
    return toolTips.toString();
  }

  public static class ToolTipPatientNode extends DefaultMutableTreeNode {

    public ToolTipPatientNode(TagReadable userObject, boolean allowsChildren) {
      super(Objects.requireNonNull(userObject), allowsChildren);
    }

    public String getToolTipText() {
      return getTags((TagReadable) getUserObject());
    }

    @Override
    public String toString() {
      return withNewCount(this, String.valueOf(getUserObject()));
    }
  }

  public static class ToolTipStudyNode extends DefaultMutableTreeNode {

    public ToolTipStudyNode(TagReadable userObject, boolean allowsChildren) {
      super(Objects.requireNonNull(userObject), allowsChildren);
    }

    public String getToolTipText() {
      return getTags((TagReadable) getUserObject());
    }

    @Override
    public String toString() {
      return withNewCount(this, String.valueOf(getUserObject()));
    }
  }

  public static class ToolTipSeriesNode extends DefaultMutableTreeNode {

    public ToolTipSeriesNode(TagReadable userObject, boolean allowsChildren) {
      super(Objects.requireNonNull(userObject), allowsChildren);
    }

    public String getToolTipText() {
      return buildToolTipText((TagReadable) getUserObject());
    }

    @Override
    public String toString() {
      MediaSeries<?> s = (MediaSeries<?>) getUserObject();
      StringBuilder buf = new StringBuilder();
      boolean newElement = initToolTipText(s, buf);
      String line = ItemTexts.seriesLine(s, s.size(null));
      buf.append(newElement ? GuiUtils.escapeHtml(line) : line);
      if (newElement) {
        buf.append(GuiUtils.HTML_END);
      }
      return buf.toString();
    }
  }

  public static String buildToolTipText(TagReadable s) {
    Thumbnailable thumb = (Thumbnailable) s.getTagValue(TagW.Thumbnail);
    if (thumb != null) {
      try {
        File path = thumb.getThumbnailPath();
        if (path != null) {
          URL url = path.toURI().toURL();
          StringBuilder buf = new StringBuilder();
          buf.append(GuiUtils.HTML_START);
          buf.append("<img src=\""); // NON-NLS
          buf.append(url);
          buf.append("\"><br>"); // NON-NLS
          buf.append(DcmMediaReader.buildDateTimeWithTimeZone(s, Tag.SeriesDate, Tag.SeriesTime));
          buf.append(GuiUtils.HTML_END);
          return buf.toString();
        }
      } catch (Exception e) {
        LOGGER.error("Display tooltip", e);
      }
    }
    return null;
  }
}
