/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.hp;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import net.miginfocom.swing.MigLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.ScreenRole;
import org.weasis.core.api.gui.layout.CustomLayouts.Span;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.GuiUtils.IconColor;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.image.lut.ColorMapRegistry;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.ui.editor.ScreenRoles;
import org.weasis.core.ui.editor.image.ComponentGrid;
import org.weasis.core.ui.editor.image.DefaultView2d.ZoomType;
import org.weasis.core.ui.util.WindowNotice;
import org.weasis.dicom.codec.display.WindowPresetRegistry;
import org.weasis.dicom.codec.hp.FeatureSelector;
import org.weasis.dicom.codec.hp.FeatureSelector.Extreme;
import org.weasis.dicom.codec.hp.FeatureSelector.Key;
import org.weasis.dicom.codec.hp.FeatureSelector.Usage;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.HangingPlan.Match;
import org.weasis.dicom.codec.hp.ProtocolDraft;
import org.weasis.dicom.codec.hp.ProtocolDraft.Cell;
import org.weasis.dicom.codec.hp.ProtocolDraft.Region;
import org.weasis.dicom.codec.hp.ProtocolDraft.Rule;
import org.weasis.dicom.codec.hp.ProtocolDraft.ScreenView;
import org.weasis.dicom.codec.hp.ProtocolDraft.Step;
import org.weasis.dicom.codec.hp.ProtocolVocabulary;
import org.weasis.dicom.codec.hp.WeasisExtensions.ViewerType;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.hp.ProtocolEditing.Problems;
import org.weasis.dicom.explorer.hp.ProtocolEditing.Sample;
import org.weasis.dicom.ref.RegionGroup;

/**
 * The visual editor of a hanging protocol: the protocol drawn as the display it produces. The
 * reading steps are tabs, each one the grid of its cells; the selected cell shows the rule that
 * chooses its series and its presentation; every cell tells what it would show of a loaded study,
 * computed again on every change, and the status line gives the check of {@code hp:validate
 * --file}. A built-in or site protocol opens read-only and is duplicated to be edited; a save goes
 * to the user layer.
 */
public final class ProtocolEditor extends JDialog {

  private static final Logger LOGGER = LoggerFactory.getLogger(ProtocolEditor.class);

  /** A value of a list with the text shown for it; a null id is the absence of the member. */
  private record Choice(String id, String text) {
    @Override
    public String toString() {
      return text;
    }
  }

  private final transient ProtocolDraft draft;
  private final transient DicomModel model;
  private final boolean fresh;
  private boolean readOnly;
  private boolean building;
  private String savedId;
  private transient Sample sample;
  private transient Map<Integer, List<CellPlan>> preview = Map.of();
  private transient Step step;
  private transient Cell cell;

  private final JTextField name = new JTextField(22);
  private final JTextField modalities = new JTextField(8);
  private final JComboBox<Choice> level = new JComboBox<>();
  private final JCheckBox enabledBox = new JCheckBox(Messages.getString("ProtocolEditor.enabled"));
  private final JCheckBox automatic = new JCheckBox(Messages.getString("ProtocolEditor.automatic"));
  private final JComboBox<Choice> anatomy = new JComboBox<>();
  private final JComboBox<Choice> laterality = new JComboBox<>();
  private final JTabbedPane tabs = new JTabbedPane();
  private final JTextField stepName = new JTextField(14);
  private final JPanel bars = new JPanel(new MigLayout("ins 0, wrap 1")); // NON-NLS
  private final JButton splitSide =
      button("ProtocolEditor.grid.split_side", () -> splitCell(false)); // NON-NLS
  private final JButton splitStack =
      button("ProtocolEditor.grid.split_stack", () -> splitCell(true)); // NON-NLS
  private final JButton mergeSide =
      button("ProtocolEditor.grid.merge_side", () -> mergeCell(false)); // NON-NLS
  private final JButton mergeDown =
      button("ProtocolEditor.grid.merge_down", () -> mergeCell(true)); // NON-NLS
  private final JButton equalSizes =
      button(
          "ProtocolEditor.grid.equal", () -> gridEdit(() -> step.setSizes(List.of(), List.of())));
  private final JButton automaticGrid =
      button("ProtocolEditor.grid.auto", () -> gridEdit(() -> step.resetGrid())); // NON-NLS
  private final JLabel screensNote = new JLabel(Messages.getString("ProtocolEditor.screen.note"));
  private final JPanel header = new JPanel(new MigLayout("ins 0")); // NON-NLS
  private final JPanel inspector = new WidthTrackingPanel();
  private final JLabel status = new JLabel(" ");
  private final JComboBox<Choice> studies = new JComboBox<>();
  private final JButton save = new JButton();
  private final List<Tile> tiles = new ArrayList<>();
  private transient List<MediaSeriesGroup> loaded = List.of();

  private ProtocolEditor(Window owner, ProtocolDraft draft, boolean fresh, boolean readOnly) {
    super(owner, ModalityType.APPLICATION_MODAL);
    this.draft = draft;
    this.fresh = fresh;
    this.readOnly = readOnly;
    this.model = HpStudies.model().orElse(null);
    this.step = draft.steps().getFirst();
    this.cell = step.cells().getFirst();
    build();
    rebuild();
    applyMode();
    setSize(GuiUtils.getScaleLength(1160), GuiUtils.getScaleLength(720));
    setMinimumSize(new Dimension(GuiUtils.getScaleLength(760), GuiUtils.getScaleLength(480)));
    setLocationRelativeTo(owner);
    selectFirstStudy();
  }

  /**
   * Opens the editor on a protocol of the layers and waits for it to close.
   *
   * @return the id the protocol was saved under, empty when the editor was closed without a save
   * @throws IllegalArgumentException when the id is unknown or the entry cannot be read
   */
  public static Optional<String> edit(Component parent, String id) {
    ProtocolDraft draft = ProtocolEditing.open(id);
    ProtocolEditor editor =
        new ProtocolEditor(owner(parent), draft, false, !ProtocolEditing.isOwn(id));
    editor.setVisible(true);
    return Optional.ofNullable(editor.savedId);
  }

  /** Opens the editor on a new protocol of the user; see {@link #edit}. */
  public static Optional<String> create(Component parent) {
    DicomModel model = HpStudies.model().orElse(null);
    String modality = "CT"; // NON-NLS
    if (model != null) {
      for (MediaSeriesGroup study : ProtocolEditing.studies(model)) {
        String[] values =
            org.weasis.dicom.codec.TagD.getTagValue(
                study, org.dcm4che3.data.Tag.ModalitiesInStudy, String[].class);
        if (values != null && values.length > 0) {
          modality = values[0];
          break;
        }
      }
    }
    ProtocolDraft draft =
        ProtocolEditing.create(
            Messages.getString("ProtocolEditor.new_name"),
            modality,
            Messages.format("ProtocolEditor.cell_name", 1));
    ProtocolEditor editor = new ProtocolEditor(owner(parent), draft, true, false);
    editor.setVisible(true);
    return Optional.ofNullable(editor.savedId);
  }

  private static Window owner(Component parent) {
    if (parent instanceof Window window) {
      return window;
    }
    return parent == null
        ? GuiUtils.getUICore().getActiveWindow()
        : SwingUtilities.getWindowAncestor(parent);
  }

  // ---- the frame of the dialog ---------------------------------------------------------------

  private void build() {
    JPanel content = new JPanel(new BorderLayout(8, 8));
    content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
    setContentPane(content);

    header.add(label("ProtocolEditor.name")); // NON-NLS
    header.add(name);
    header.add(new JLabel(Bundles.field(Messages.common("modalities"))), "gapbefore 12"); // NON-NLS
    header.add(modalities);
    header.add(label("ProtocolEditor.level"), "gapbefore 12"); // NON-NLS
    header.add(level);
    header.add(enabledBox, "gapbefore 12, wrap"); // NON-NLS
    header.add(label("ProtocolEditor.anatomy")); // NON-NLS
    header.add(anatomy, "growx"); // NON-NLS
    header.add(label("ProtocolEditor.laterality"), "gapbefore 12"); // NON-NLS
    header.add(laterality, "span 3, growx 0"); // NON-NLS
    header.add(automatic, "gapbefore 12"); // NON-NLS
    modalities.setToolTipText(Messages.getString("ProtocolEditor.modalities.tip"));
    enabledBox.setToolTipText(Messages.getString("ProtocolEditor.enabled.tip"));
    automatic.setToolTipText(Messages.getString("ProtocolEditor.automatic.tip"));
    content.add(header, BorderLayout.NORTH);

    name.setText(draft.name() == null ? "" : draft.name());
    modalities.setText(String.join(", ", draft.modalities()));
    for (String value : ProtocolDraft.LEVELS) {
      level.addItem(
          new Choice(
              value,
              Messages.getString(
                  "ProtocolEditor.level." + value.toLowerCase(Locale.ROOT)))); // NON-NLS
    }
    select(level, draft.level());
    enabledBox.setSelected(draft.enabled());
    automatic.setSelected(draft.automatic());
    anatomy.addItem(new Choice(null, Messages.getString("ProtocolEditor.anatomy.any")));
    for (RegionGroup group : RegionGroup.values()) {
      anatomy.addItem(new Choice(regionId(SNOMED, group.getSnomedCode()), group.getLabel()));
    }
    Region region = draft.anatomy();
    String regionId = region == null ? null : regionId(region.scheme(), region.code());
    if (regionId != null && !select(anatomy, regionId)) {
      // a region of the protocol that is no region group: kept, and shown as it is written
      anatomy.addItem(new Choice(regionId, region.meaning() == null ? regionId : region.meaning()));
      select(anatomy, regionId);
    }
    anatomy.setToolTipText(Messages.getString("ProtocolEditor.anatomy.tip"));
    anatomy.addActionListener(e -> apply(() -> draft.setAnatomy(regionOf(idOf(anatomy))), false));
    laterality.addItem(new Choice(null, Messages.getString("ProtocolEditor.laterality.any")));
    for (String side : ProtocolDraft.LATERALITIES) {
      laterality.addItem(
          new Choice(
              side,
              Messages.getString(
                  "ProtocolEditor.laterality." + side.toLowerCase(Locale.ROOT)))); // NON-NLS
    }
    select(laterality, draft.laterality());
    laterality.setToolTipText(Messages.getString("ProtocolEditor.laterality.tip"));
    laterality.addActionListener(e -> apply(() -> draft.setLaterality(idOf(laterality)), false));
    onText(
        name,
        text -> {
          draft.setName(text);
          applyTitle();
        });
    onText(
        modalities,
        text -> {
          List<String> list =
              Arrays.stream(text.split("[,; ]+")).filter(m -> !m.isBlank()).toList(); // NON-NLS
          if (!list.isEmpty()) {
            draft.setModalities(list);
          }
        });
    level.addActionListener(e -> apply(() -> draft.setLevel(idOf(level)), false));
    enabledBox.addActionListener(
        e -> {
          apply(() -> draft.setEnabled(enabledBox.isSelected()), false);
          automatic.setEnabled(enabledBox.isSelected());
        });
    automatic.addActionListener(
        e -> apply(() -> draft.setAutomatic(automatic.isSelected()), false));

    JButton addStep = button("ProtocolEditor.step.add", () -> addStep()); // NON-NLS
    JButton removeStep = button("ProtocolEditor.step.remove", () -> removeStep()); // NON-NLS
    JButton stepEarlier = button("ProtocolEditor.earlier", () -> moveStep(-1)); // NON-NLS
    JButton stepLater = button("ProtocolEditor.later", () -> moveStep(1)); // NON-NLS
    JButton addCell = button("ProtocolEditor.cell.add", () -> addCell()); // NON-NLS
    JButton removeCell = button("ProtocolEditor.cell.remove", () -> removeCell()); // NON-NLS
    JButton cellEarlier = button("ProtocolEditor.earlier", () -> moveCell(-1)); // NON-NLS
    JButton cellLater = button("ProtocolEditor.later", () -> moveCell(1)); // NON-NLS
    onText(
        stepName,
        text -> {
          step.setLabel(text);
          int index = draft.steps().indexOf(step);
          if (index >= 0 && index < tabs.getTabCount()) {
            tabs.setTitleAt(index, stepTitle(step, index));
          }
        });
    bars.add(
        GuiUtils.getFlowLayoutPanel(
            0,
            0,
            label("ProtocolEditor.step"), // NON-NLS
            gap(),
            stepName,
            gap(),
            addStep,
            gap(),
            removeStep,
            gap(),
            stepEarlier,
            gap(),
            stepLater));
    bars.add(
        GuiUtils.getFlowLayoutPanel(
            0,
            0,
            label("ProtocolEditor.cell"), // NON-NLS
            gap(),
            addCell,
            gap(),
            removeCell,
            gap(),
            cellEarlier,
            gap(),
            cellLater));
    mergeSide.setToolTipText(Messages.getString("ProtocolEditor.grid.merge_side.tip"));
    mergeDown.setToolTipText(Messages.getString("ProtocolEditor.grid.merge_down.tip"));
    equalSizes.setToolTipText(Messages.getString("ProtocolEditor.grid.equal.tip"));
    automaticGrid.setToolTipText(Messages.getString("ProtocolEditor.grid.auto.tip"));
    // two rows: the six actions do not fit the width beside the panel of the cell
    JPanel gridBar = new JPanel(new MigLayout("ins 0, gap 6 4")); // NON-NLS
    gridBar.add(label("ProtocolEditor.grid"), "spany 2, aligny top, gaptop 5"); // NON-NLS
    gridBar.add(splitSide);
    gridBar.add(splitStack);
    gridBar.add(mergeSide);
    gridBar.add(mergeDown, "wrap"); // NON-NLS
    gridBar.add(equalSizes);
    gridBar.add(automaticGrid);
    bars.add(gridBar);
    screensNote.setEnabled(false);
    bars.add(screensNote, "hidemode 3"); // NON-NLS

    tabs.addChangeListener(
        e -> {
          int index = tabs.getSelectedIndex();
          if (!building && index >= 0 && index < draft.steps().size()) {
            step = draft.steps().get(index);
            cell = step.cells().getFirst();
            showStep();
            showCell();
          }
        });
    JPanel center = new JPanel(new BorderLayout(0, 6));
    center.add(tabs, BorderLayout.CENTER);
    center.add(bars, BorderLayout.SOUTH);
    content.add(center, BorderLayout.CENTER);

    JScrollPane scroll = new JScrollPane(inspector);
    scroll.setBorder(BorderFactory.createEmptyBorder());
    scroll.setPreferredSize(new Dimension(GuiUtils.getScaleLength(450), 10));
    scroll.getVerticalScrollBar().setUnitIncrement(16);
    content.add(scroll, BorderLayout.LINE_END);

    JPanel bottom = new JPanel(new MigLayout("ins 0, fillx", "[][][grow,fill][][][]")); // NON-NLS
    bottom.add(label("ProtocolEditor.preview")); // NON-NLS
    bottom.add(studies, "wmax 320"); // NON-NLS
    bottom.add(status, "gapbefore 12, wmin 0"); // NON-NLS
    JButton dryRun = button("ProtocolEditor.dry_run", () -> dryRun()); // NON-NLS
    dryRun.setToolTipText(Messages.getString("ProtocolEditor.dry_run.tip"));
    dryRun.setEnabled(model != null);
    bottom.add(dryRun);
    save.addActionListener(e -> save());
    bottom.add(save);
    JButton cancel = new JButton(Messages.common("cancel"));
    cancel.addActionListener(e -> dispose());
    bottom.add(cancel);
    content.add(bottom, BorderLayout.SOUTH);

    studies.addItem(new Choice(null, Messages.getString("ProtocolEditor.preview.none")));
    if (model != null) {
      loaded = ProtocolEditing.studies(model);
      for (int i = 0; i < loaded.size(); i++) {
        MediaSeriesGroup study = loaded.get(i);
        MediaSeriesGroup patient = model.getParent(study, DicomModel.patient);
        studies.addItem(
            new Choice(String.valueOf(i), (patient == null ? "" : patient + " – ") + study));
      }
    }
    studies.addActionListener(e -> loadSample());
    status.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            showProblems(ProtocolEditing.check(draft));
          }
        });
  }

  private void applyMode() {
    applyTitle();
    save.setText(
        readOnly ? Messages.getString("ProtocolEditor.duplicate") : Messages.common("save"));
    setTreeEnabled(header, !readOnly);
    // a disabled protocol is no candidate: how it applies is then of no use
    automatic.setEnabled(!readOnly && enabledBox.isSelected());
    setTreeEnabled(bars, !readOnly);
    setTreeEnabled(inspector, !readOnly);
    showGridActions();
  }

  private void applyTitle() {
    setTitle(
        Messages.format(
            readOnly ? "ProtocolEditor.title.read_only" : "ProtocolEditor.title",
            draft.name() == null ? draft.id() : draft.name()));
  }

  private static void setTreeEnabled(Container container, boolean enabled) {
    for (Component child : container.getComponents()) {
      if (!(child instanceof JLabel)) {
        child.setEnabled(enabled);
      }
      if (child instanceof Container nested) {
        setTreeEnabled(nested, enabled);
      }
    }
  }

  private void selectFirstStudy() {
    if (studies.getItemCount() > 1) {
      studies.setSelectedIndex(1);
    }
  }

  /** The series and features of the preview study are read off the event dispatch thread. */
  private void loadSample() {
    String index = idOf(studies);
    if (index == null || model == null) {
      sample = null;
      refresh();
      return;
    }
    MediaSeriesGroup study = loaded.get(Integer.parseInt(index));
    new SwingWorker<Sample, Void>() {
      @Override
      protected Sample doInBackground() {
        return ProtocolEditing.sample(model, study);
      }

      @Override
      protected void done() {
        try {
          if (index.equals(idOf(studies))) {
            sample = get();
            refresh();
          }
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException e) {
          LOGGER.warn("Cannot read the study of the preview", e);
        }
      }
    }.execute();
  }

  // ---- steps and cells -----------------------------------------------------------------------

  /** Draws the steps again after a change of structure, keeping the selection. */
  private void rebuild() {
    building = true;
    try {
      if (!draft.steps().contains(step)) {
        step = draft.steps().getFirst();
      }
      if (!step.cells().contains(cell)) {
        cell = step.cells().getFirst();
      }
      tabs.removeAll();
      tiles.clear();
      int rank = 0;
      List<Step> steps = draft.steps();
      for (int s = 0; s < steps.size(); s++) {
        Step each = steps.get(s);
        GridPanel panel = new GridPanel(each);
        for (Cell c : each.cells()) {
          rank++;
          Tile tile = new Tile(each, c, rank);
          tiles.add(tile);
          panel.add(tile);
        }
        tabs.addTab(stepTitle(each, s), panel);
      }
      tabs.setSelectedIndex(steps.indexOf(step));
    } finally {
      building = false;
    }
    showStep();
    showCell();
    refresh();
  }

  private static String stepTitle(Step step, int index) {
    return step.label() == null
        ? Messages.format("ProtocolEditor.step_name", index + 1)
        : step.label();
  }

  private void showStep() {
    building = true;
    stepName.setText(step.label() == null ? "" : step.label());
    building = false;
  }

  private void addStep() {
    step = draft.addStep(Messages.format("ProtocolEditor.cell_name", 1));
    cell = step.cells().getFirst();
    rebuild();
  }

  private void removeStep() {
    if (draft.removeStep(step)) {
      rebuild();
    }
  }

  private void moveStep(int delta) {
    if (draft.moveStep(step, delta)) {
      rebuild();
    }
  }

  private void addCell() {
    cell =
        draft.addCell(step, Messages.format("ProtocolEditor.cell_name", step.cells().size() + 1));
    rebuild();
  }

  private void removeCell() {
    if (draft.removeCell(step, cell)) {
      rebuild();
    }
  }

  private void moveCell(int delta) {
    if (draft.moveCell(step, cell, delta)) {
      rebuild();
    }
  }

  /** Cuts the selected cell in two; the new half is selected, ready to get its rule. */
  private void splitCell(boolean down) {
    Cell added =
        draft.splitCell(
            step, cell, down, Messages.format("ProtocolEditor.cell_name", step.cells().size() + 1));
    if (added != null) {
      cell = added;
      rebuild();
    }
  }

  private void mergeCell(boolean down) {
    if (draft.mergeCell(step, cell, down)) {
      rebuild();
    }
  }

  private void gridEdit(Runnable edit) {
    edit.run();
    rebuild();
  }

  /** The actions on the grid that make sense for the selected cell. */
  private void showGridActions() {
    // cells on several screens: each screen has the grid of its number of cells, not one to edit
    boolean separate = step != null && separate(draft.screensOf(step));
    screensNote.setVisible(separate);
    boolean edit = !readOnly && step != null && cell != null && !separate;
    splitSide.setEnabled(edit);
    splitStack.setEnabled(edit);
    mergeSide.setEnabled(edit && draft.mergeDrops(step, cell, false).isPresent());
    mergeDown.setEnabled(edit && draft.mergeDrops(step, cell, true).isPresent());
    equalSizes.setEnabled(edit && step.isSized());
    automaticGrid.setEnabled(edit && step.isCustomGrid());
  }

  private static final String NEW_LINK = "new"; // NON-NLS
  private static final String SNOMED = "SCT"; // NON-NLS

  /** The id of a coded region in the list of the header: {@code <scheme>:<code>}. */
  private static String regionId(String scheme, String code) {
    return (scheme == null ? SNOMED : scheme) + ":" + code;
  }

  /**
   * The region of an id of the list: a region group with its English meaning, as the bundled
   * protocols write it, else the region the protocol already names.
   */
  private Region regionOf(String id) {
    if (id == null) {
      return null;
    }
    for (RegionGroup group : RegionGroup.values()) {
      if (id.equals(regionId(SNOMED, group.getSnomedCode()))) {
        return new Region(SNOMED, group.getSnomedCode(), group.getLabel(Locale.ENGLISH));
      }
    }
    Region current = draft.anatomy();
    return current != null && id.equals(regionId(current.scheme(), current.code()))
        ? current
        : null;
  }

  /** The colors of the link groups of a step, taken in turn; the letter of a group says it too. */
  private static final Color[] LINK_COLORS = {
    new Color(0x4C9AFF),
    new Color(0x3DBE8B),
    new Color(0xB07CF0),
    new Color(0x2BB5C4),
    new Color(0xE86FA8),
    new Color(0x9AA5B1)
  };

  /** The rank of the link group of a cell among the groups of its step, -1 for a cell alone. */
  private int linkRank(Step owner, Cell c) {
    return c.link() == null ? -1 : draft.linksOf(owner).indexOf(c.link());
  }

  private static Color linkColor(int rank) {
    return LINK_COLORS[rank % LINK_COLORS.length];
  }

  /** The name of a link group: a letter, then a number past the alphabet. */
  private static String linkName(int rank) {
    return rank < 26 ? String.valueOf((char) ('A' + rank)) : String.valueOf(rank + 1);
  }

  /** The number a cell shows in its title: its rank among the cells of all the steps. */
  private int rankOf(Cell c) {
    int rank = 0;
    for (Step each : draft.steps()) {
      for (Cell other : each.cells()) {
        rank++;
        if (other == c) {
          return rank;
        }
      }
    }
    return 0;
  }

  /** Whether the screens of a step each have a grid of their own, apart from the grid of it. */
  private static boolean separate(List<ScreenView> screens) {
    return screens.size() > 1 && screens.getFirst().grid() != null;
  }

  /** The name of a screen of a step: its role, or the screen the step is hung on. */
  private static String screenName(String role) {
    if (role.isEmpty()) {
      return Messages.getString("ProtocolEditor.screen.step");
    }
    return ScreenRoles.label(ScreenRole.parse(role));
  }

  /** Runs an edit of the draft made in the dialog and shows what it changes. */
  /** Runs the preview and the check once the typing in a text field pauses. */
  private final javax.swing.Timer typed = pauseTimer();

  private javax.swing.Timer pauseTimer() {
    javax.swing.Timer timer = new javax.swing.Timer(200, _ -> refresh());
    timer.setRepeats(false);
    return timer;
  }

  private void apply(Runnable edit, boolean structure) {
    if (building) {
      return;
    }
    edit.run();
    if (structure) {
      rebuild();
    } else {
      refresh();
    }
  }

  /** The preview and the check, after any change. */
  private void refresh() {
    typed.stop();
    preview = sample == null ? Map.of() : ProtocolEditing.preview(draft, sample);
    tiles.forEach(Tile::refresh);
    Problems problems = ProtocolEditing.check(draft);
    if (problems.isClean()) {
      status.setText(Messages.getString("ProtocolEditor.check.ok"));
      status.setForeground(UIManager.getColor("Label.foreground")); // NON-NLS
      status.setToolTipText(null);
    } else {
      status.setText(
          Messages.format(
              "ProtocolEditor.check.problems",
              problems.errors().size(),
              problems.warnings().size()));
      status.setForeground(
          problems.errors().isEmpty()
              ? IconColor.ACTIONS_YELLOW.getColor()
              : IconColor.ACTIONS_RED.getColor());
      status.setToolTipText(Messages.getString("ProtocolEditor.check.tip"));
    }
  }

  private void showProblems(Problems problems) {
    if (problems.isClean()) {
      return;
    }
    StringBuilder text = new StringBuilder();
    problems.errors().forEach(e -> text.append(e).append('\n'));
    problems
        .warnings()
        .forEach(w -> text.append(Messages.format("ProtocolEditor.check.warning", w)).append('\n'));
    javax.swing.JTextArea area = new javax.swing.JTextArea(text.toString().stripTrailing(), 8, 60);
    area.setEditable(false);
    area.setLineWrap(true);
    area.setWrapStyleWord(true);
    JOptionPane.showMessageDialog(
        this,
        new JScrollPane(area),
        getTitle(),
        problems.errors().isEmpty() ? JOptionPane.WARNING_MESSAGE : JOptionPane.ERROR_MESSAGE);
  }

  private void dryRun() {
    try {
      int[] result = ProtocolEditing.dryRun(draft, model);
      WindowNotice.show(
          this, Messages.format("ProtocolEditor.dry_run.result", result[0], result[1]));
    } catch (RuntimeException e) {
      showProblems(ProtocolEditing.check(draft));
    }
  }

  private void save() {
    if (readOnly) {
      ProtocolEditing.toOwn(draft);
      readOnly = false;
      building = true;
      select(level, draft.level());
      building = false;
      applyMode();
      showCell();
      refresh();
      return;
    }
    Problems problems = ProtocolEditing.check(draft);
    if (!problems.errors().isEmpty()) {
      showProblems(problems);
      return;
    }
    try {
      if (fresh) {
        draft.setId(
            ProtocolEditing.freeId(org.weasis.dicom.codec.hp.ProtocolDeriver.idOf(draft.name())));
      }
      savedId = ProtocolEditing.save(draft);
      dispose();
    } catch (IOException | RuntimeException e) {
      LOGGER.error("Cannot store the protocol {}", draft.id(), e);
      WinUtil.showError(this, getTitle(), Messages.common("save_failed"), e);
    }
  }

  /**
   * The grid of a step: its cells at the places of the grid, merged places and sizes included. The
   * line between two columns or two rows is dragged to size them.
   */
  private final class GridPanel extends JPanel {
    private static final int GAP = 8;
    private static final double SMALLEST = 0.08;
    private final transient Step owner;
    private transient double[] columns;
    private transient double[] rows;
    private int line = -1;
    private boolean rowLine;
    private transient List<ScreenView> screens = List.of();

    GridPanel(Step owner) {
      super(null);
      this.owner = owner;
      setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
      MouseAdapter mouse =
          new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
              int[] at = readOnly ? null : lineAt(e);
              setCursor(
                  at == null
                      ? Cursor.getDefaultCursor()
                      : Cursor.getPredefinedCursor(
                          at[1] == 1 ? Cursor.N_RESIZE_CURSOR : Cursor.E_RESIZE_CURSOR));
            }

            @Override
            public void mousePressed(MouseEvent e) {
              int[] at = readOnly ? null : lineAt(e);
              line = at == null ? -1 : at[0];
              rowLine = at != null && at[1] == 1;
              if (at != null) {
                ComponentGrid grid = GridPanel.this.owner.layout();
                columns = grid.columnShares();
                rows = grid.rowShares();
              }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
              if (line < 1) {
                return;
              }
              double[] shares = rowLine ? rows : columns;
              double low = 0;
              for (int i = 0; i < line - 1; i++) {
                low += shares[i];
              }
              double high = low + shares[line - 1] + shares[line];
              if (high - low < 2 * SMALLEST) {
                return;
              }
              double at = Math.clamp(fraction(e, rowLine), low + SMALLEST, high - SMALLEST);
              shares[line - 1] = at - low;
              shares[line] = high - at;
              revalidate();
              repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
              if (line < 1) {
                return;
              }
              ComponentGrid grid = GridPanel.this.owner.layout();
              List<Integer> columnWeights = rowLine ? grid.columnWeights() : percents(columns);
              List<Integer> rowWeights = rowLine ? percents(rows) : grid.rowWeights();
              line = -1;
              columns = null;
              rows = null;
              GridPanel.this.owner.setSizes(columnWeights, rowWeights);
              revalidate();
              repaint();
              showGridActions();
              refresh();
            }
          };
      addMouseListener(mouse);
      addMouseMotionListener(mouse);
    }

    /** Reads the screens of the step and keeps the room of their names above the grid. */
    private void frame() {
      screens = draft.screensOf(owner);
      int top = screens.isEmpty() ? 8 : 8 + getFontMetrics(getFont()).getHeight() + 6;
      if (getInsets().top != top) {
        setBorder(BorderFactory.createEmptyBorder(top, 8, 8, 8));
      }
    }

    /** The area of a screen inside the grid, before the mirroring of a right-to-left locale. */
    private java.awt.Rectangle region(ScreenView screen) {
      Insets in = getInsets();
      int width = getWidth() - in.left - in.right + GAP;
      int height = getHeight() - in.top - in.bottom + GAP;
      double[] area = screen.area();
      int x = (int) Math.round(area[0] * width);
      int y = (int) Math.round(area[1] * height);
      return new java.awt.Rectangle(
          x,
          y,
          Math.max(0, (int) Math.round(area[2] * width) - GAP - x),
          Math.max(0, (int) Math.round(area[3] * height) - GAP - y));
    }

    /**
     * A bar across the gap between two cells of a link group that lie side by side or one above the
     * other, in the color of the group, so the cells that scroll together are seen joined.
     */
    private void paintLinks(Graphics g) {
      List<Cell> cells = owner.cells();
      Graphics2D g2 = (Graphics2D) g.create();
      g2.setRenderingHint(
          java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
      int count = Math.min(cells.size(), getComponentCount());
      for (int i = 0; i < count; i++) {
        Integer link = cells.get(i).link();
        if (link == null) {
          continue;
        }
        java.awt.Rectangle a = getComponent(i).getBounds();
        for (int k = i + 1; k < count; k++) {
          if (!link.equals(cells.get(k).link())) {
            continue;
          }
          java.awt.Rectangle b = getComponent(k).getBounds();
          if (a.isEmpty() || b.isEmpty()) {
            continue;
          }
          g2.setColor(linkColor(linkRank(owner, cells.get(i))));
          java.awt.Rectangle first = a.x <= b.x ? a : b;
          java.awt.Rectangle second = first == a ? b : a;
          int top = Math.max(a.y, b.y);
          int bottom = Math.min(a.y + a.height, b.y + b.height);
          if (second.x - (first.x + first.width) == GAP && bottom - top > 2 * LINK_BAR) {
            g2.fillRoundRect(
                first.x + first.width - 3,
                (top + bottom - LINK_BAR) / 2,
                GAP + 6,
                LINK_BAR,
                LINK_BAR,
                LINK_BAR);
            continue;
          }
          first = a.y <= b.y ? a : b;
          second = first == a ? b : a;
          int left = Math.max(a.x, b.x);
          int right = Math.min(a.x + a.width, b.x + b.width);
          if (second.y - (first.y + first.height) == GAP && right - left > 2 * LINK_BAR) {
            g2.fillRoundRect(
                (left + right - LINK_BAR) / 2,
                first.y + first.height - 3,
                LINK_BAR,
                GAP + 6,
                LINK_BAR,
                LINK_BAR);
          }
        }
      }
      g2.dispose();
    }

    private static final int LINK_BAR = 6;

    /** The frame and the name of every screen of the step, over its cells. */
    @Override
    protected void paintChildren(Graphics g) {
      super.paintChildren(g);
      paintLinks(g);
      if (screens.isEmpty()) {
        return;
      }
      Insets in = getInsets();
      boolean ltr = getComponentOrientation().isLeftToRight();
      Graphics2D g2 = (Graphics2D) g.create();
      g2.setRenderingHint(
          java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
          java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      // not the color of the selected cell: a screen is not a selection
      Color text = UIManager.getColor("Label.disabledForeground"); // NON-NLS
      Color frame = text;
      java.awt.FontMetrics metrics = g2.getFontMetrics();
      for (ScreenView screen : screens) {
        java.awt.Rectangle r = region(screen);
        int left = ltr ? in.left + r.x : getWidth() - in.right - r.x - r.width;
        int top = in.top + r.y;
        g2.setColor(frame == null ? Color.GRAY : frame);
        g2.drawRoundRect(left - 4, top - 4, r.width + 7, r.height + 7, 8, 8);
        String name = screenName(screen.role());
        int width = metrics.stringWidth(name);
        int x = ltr ? left : left + r.width - width;
        if (screen.area()[1] < 0.001) {
          // above the screen, in the room kept for the names
          g2.setColor(text == null ? Color.GRAY : text);
          g2.drawString(name, x, top - 7 - metrics.getDescent());
        } else {
          // a screen below another one: its name on its upper corner
          g2.setColor(getBackground());
          g2.fillRect(x - 2, top - 2, width + 4, metrics.getHeight());
          g2.setColor(text == null ? Color.GRAY : text);
          g2.drawString(name, x, top - 2 + metrics.getAscent());
        }
      }
      g2.dispose();
    }

    private static List<Integer> percents(double[] shares) {
      List<Integer> list = new ArrayList<>();
      for (double share : shares) {
        list.add(Math.max(1, (int) Math.round(share * 100)));
      }
      return list;
    }

    /** Where the pointer is along the width (or the height) of the grid, from 0 to 1. */
    private double fraction(MouseEvent e, boolean vertical) {
      Insets in = getInsets();
      if (vertical) {
        return (e.getY() - in.top + GAP / 2.0) / (getHeight() - in.top - in.bottom + GAP);
      }
      double f = (e.getX() - in.left + GAP / 2.0) / (getWidth() - in.left - in.right + GAP);
      return getComponentOrientation().isLeftToRight() ? f : 1 - f;
    }

    /** The line between two columns (0) or two rows (1) under the pointer, from 1. */
    private int[] lineAt(MouseEvent e) {
      if (separate(screens)) {
        return null; // no grid of the step to size
      }
      ComponentGrid grid = owner.layout();
      for (int vertical = 0; vertical <= 1; vertical++) {
        double[] shares = vertical == 1 ? grid.rowShares() : grid.columnShares();
        Insets in = getInsets();
        int size =
            vertical == 1
                ? getHeight() - in.top - in.bottom + GAP
                : getWidth() - in.left - in.right + GAP;
        double f = fraction(e, vertical == 1);
        double edge = 0;
        for (int i = 1; i < shares.length; i++) {
          edge += shares[i - 1];
          if (Math.abs(f - edge) * size <= GAP / 2.0 + 1) {
            return new int[] {i, vertical};
          }
        }
      }
      return null;
    }

    /** The edges of the columns (or rows) in pixels, the gap after each one included. */
    private static int[] edges(double[] shares, int size) {
      int[] edges = new int[shares.length + 1];
      double sum = 0;
      for (int i = 0; i < shares.length; i++) {
        sum += shares[i];
        edges[i + 1] = (int) Math.round(sum * (size + GAP));
      }
      return edges;
    }

    private java.awt.Rectangle bounds(Span place, int[] xs, int[] ys) {
      return bounds(place, xs, ys, 0, 0);
    }

    /**
     * @param ox the start of the grid along the width of the panel, inside its border
     * @param oy the start of the grid along its height
     */
    private java.awt.Rectangle bounds(Span place, int[] xs, int[] ys, int ox, int oy) {
      Insets in = getInsets();
      int x = ox + xs[place.col()];
      int width = ox + xs[place.col() + place.colSpan()] - GAP - x;
      int y = oy + ys[place.row()];
      int height = oy + ys[place.row() + place.rowSpan()] - GAP - y;
      int left =
          getComponentOrientation().isLeftToRight()
              ? in.left + x
              : getWidth() - in.right - x - width;
      return new java.awt.Rectangle(left, in.top + y, Math.max(0, width), Math.max(0, height));
    }

    @Override
    public void doLayout() {
      frame();
      if (separate(screens)) {
        // a frame per screen, each one with the grid of its own cells
        for (ScreenView screen : screens) {
          java.awt.Rectangle r = region(screen);
          int[] xs = edges(screen.grid().columnShares(), r.width);
          int[] ys = edges(screen.grid().rowShares(), r.height);
          List<Span> places = screen.grid().cells();
          for (int i = 0; i < screen.cells().size(); i++) {
            int index = owner.cells().indexOf(screen.cells().get(i));
            if (index >= 0 && index < getComponentCount() && i < places.size()) {
              getComponent(index).setBounds(bounds(places.get(i), xs, ys, r.x, r.y));
            }
          }
        }
        return;
      }
      ComponentGrid grid = owner.layout();
      Insets in = getInsets();
      int[] xs =
          edges(columns == null ? grid.columnShares() : columns, getWidth() - in.left - in.right);
      int[] ys = edges(rows == null ? grid.rowShares() : rows, getHeight() - in.top - in.bottom);
      List<Span> places = grid.cells();
      for (int i = 0; i < getComponentCount(); i++) {
        if (i < places.size()) {
          getComponent(i).setBounds(bounds(places.get(i), xs, ys));
        } else {
          getComponent(i).setBounds(0, 0, 0, 0);
        }
      }
    }

    /** The places of the grid no cell takes, as dashed frames. */
    @Override
    protected void paintComponent(Graphics g) {
      super.paintComponent(g);
      ComponentGrid grid = owner.layout();
      List<Span> places = grid.cells();
      if (separate(screens) || places.size() <= getComponentCount()) {
        return;
      }
      Insets in = getInsets();
      int[] xs = edges(grid.columnShares(), getWidth() - in.left - in.right);
      int[] ys = edges(grid.rowShares(), getHeight() - in.top - in.bottom);
      Graphics2D g2 = (Graphics2D) g.create();
      Color color = UIManager.getColor("Component.borderColor"); // NON-NLS
      g2.setColor(color == null ? Color.GRAY : color);
      g2.setStroke(
          new java.awt.BasicStroke(
              1f,
              java.awt.BasicStroke.CAP_BUTT,
              java.awt.BasicStroke.JOIN_MITER,
              10f,
              new float[] {4f, 4f},
              0f));
      for (int i = getComponentCount(); i < places.size(); i++) {
        java.awt.Rectangle r = bounds(places.get(i), xs, ys);
        g2.drawRect(r.x, r.y, r.width - 1, r.height - 1);
      }
      g2.dispose();
    }
  }

  /** A cell of the grid of a step: its label, its rule and what it shows of the preview study. */
  private final class Tile extends JPanel {
    private static final int CHIP = 20;
    private final transient Step owner;
    private final transient Cell shown;
    private final int rank;
    private final JLabel title = new JLabel();
    private final JLabel rule = new JLabel();
    private final JLabel match = new JLabel();
    private final JLabel series = new JLabel();
    private final JLabel extra = new JLabel();

    Tile(Step owner, Cell shown, int rank) {
      super(new MigLayout("ins 8, fillx, wrap 1", "[grow,fill]")); // NON-NLS
      this.owner = owner;
      this.shown = shown;
      this.rank = rank;
      title.setFont(title.getFont().deriveFont(java.awt.Font.BOLD));
      rule.setFont(UIManager.getFont("small.font")); // NON-NLS
      extra.setFont(UIManager.getFont("small.font")); // NON-NLS
      add(title, "wmin 0"); // NON-NLS
      add(rule, "wmin 0"); // NON-NLS
      add(match, "wmin 0, gaptop 6"); // NON-NLS
      add(series, "wmin 0"); // NON-NLS
      // room on the side for the chip of the link group
      add(extra, "wmin 0, pushy, aligny bottom, gapafter 24"); // NON-NLS
      addMouseListener(
          new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
              step = owner;
              cell = Tile.this.shown;
              tiles.forEach(Tile::refresh);
              showCell();
            }
          });
    }

    /** The chip of the link group of the cell, its letter on its color, in the lower corner. */
    @Override
    protected void paintChildren(Graphics g) {
      super.paintChildren(g);
      int group = linkRank(owner, shown);
      if (group < 0) {
        return;
      }
      Graphics2D g2 = (Graphics2D) g.create();
      g2.setRenderingHint(
          java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(
          java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
          java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      int x = getComponentOrientation().isLeftToRight() ? getWidth() - CHIP - 8 : 8;
      int y = getHeight() - CHIP - 8;
      g2.setColor(linkColor(group));
      g2.fillRoundRect(x, y, CHIP, CHIP, 8, 8);
      g2.setFont(title.getFont());
      java.awt.FontMetrics metrics = g2.getFontMetrics();
      String name = linkName(group);
      g2.setColor(new Color(0x1E1E1E));
      g2.drawString(
          name,
          x + (CHIP - metrics.stringWidth(name)) / 2,
          y + (CHIP - metrics.getHeight()) / 2 + metrics.getAscent());
      g2.dispose();
    }

    void refresh() {
      boolean selected = shown == cell;
      Color line =
          UIManager.getColor(
              selected ? "Component.focusColor" : "Component.borderColor"); // NON-NLS
      setBorder(
          BorderFactory.createCompoundBorder(
              BorderFactory.createLineBorder(line == null ? Color.GRAY : line, selected ? 2 : 1),
              BorderFactory.createEmptyBorder(selected ? 0 : 1, selected ? 0 : 1, 0, 0)));
      title.setText(rank + " · " + (shown.label() == null ? "" : shown.label())); // NON-NLS
      Rule r = shown.rule();
      List<String> criteria = new ArrayList<>(r.dicomSelectors());
      r.selectors().forEach(s -> criteria.add(describe(s)));
      boolean prior = r.prior() > 0;
      if (prior) {
        criteria.addFirst(Messages.format("ProtocolEditor.time.prior", r.prior()));
      }
      StringBuilder lines = new StringBuilder("<html>"); // NON-NLS
      for (int i = 0; i < criteria.size() && i < MAX_LINES; i++) {
        lines.append(i == 0 ? "" : "<br>").append(GuiUtils.escapeHtml(criteria.get(i))); // NON-NLS
      }
      if (criteria.size() > MAX_LINES) {
        lines.append("<br>…"); // NON-NLS
      }
      rule.setText(lines.toString());
      List<String> more = new ArrayList<>();
      if (shown.viewer() != null) {
        more.add(shown.viewer());
      }
      if (shown.tileColumns() > 1 || shown.tileRows() > 1) {
        more.add(shown.tileColumns() + "×" + shown.tileRows()); // NON-NLS
      }
      for (String member : List.of("preset", "colorMap", "preset3d")) { // NON-NLS
        if (shown.display(member) != null) {
          more.add(shown.display(member));
        }
      }
      extra.setText(String.join(" · ", more)); // NON-NLS
      setToolTipText(criteria.isEmpty() ? null : String.join(" · ", criteria)); // NON-NLS

      List<CellPlan> plans = preview.getOrDefault(rank, List.of());
      if (sample == null) {
        match.setText("");
        series.setText("");
      } else if (plans.isEmpty()) {
        match.setForeground(UIManager.getColor("Label.disabledForeground")); // NON-NLS
        match.setText(Messages.getString("ProtocolEditor.match.left_out"));
        series.setText("");
      } else {
        CellPlan plan = plans.getFirst();
        match.setForeground(color(plan.match()));
        String kind = plan.match().name().toLowerCase(Locale.ROOT);
        match.setText("\u25CF " + Messages.getString("ProtocolEditor.match." + kind)); // NON-NLS
        String text = plan.isEmpty() ? "" : sample.describe(plan.series());
        if (plans.size() > 1) {
          text = Messages.format("ProtocolEditor.match.repeated", text, plans.size() - 1);
        }
        series.setText(text);
      }
    }
  }

  /** The criteria a cell lists before it says there are more. */
  private static final int MAX_LINES = 7;

  private static Color color(Match match) {
    return switch (match) {
      case EXACT -> IconColor.ACTIONS_GREEN.getColor();
      case PREFERRED -> IconColor.ACTIONS_BLUE.getColor();
      case FALLBACK, SHARED -> IconColor.ACTIONS_YELLOW.getColor();
      case EMPTY -> IconColor.ACTIONS_RED.getColor();
      case CORRECTED -> UIManager.getColor("Label.foreground"); // NON-NLS
    };
  }

  private static String describe(FeatureSelector selector) {
    String feature = HangingWords.featureName(selector.feature());
    if (selector.prefer() != null) {
      return Messages.format(
          selector.prefer() == Extreme.MIN
              ? "ProtocolEditor.rule.smallest"
              : "ProtocolEditor.rule.largest",
          feature);
    }
    String values = String.join(", ", selector.values().stream().sorted().toList());
    return Messages.format(
        switch (selector.usage()) {
          case MATCH -> "ProtocolEditor.rule.is";
          case NO_MATCH -> "ProtocolEditor.rule.is_not";
          case PREFER -> "ProtocolEditor.rule.rather";
        },
        feature,
        values);
  }

  // ---- the selected cell ---------------------------------------------------------------------

  /** Builds the panel of the selected cell: its rule, then its presentation. */
  private void showCell() {
    showGridActions();
    building = true;
    try {
      inspector.removeAll();
      inspector.setLayout(new MigLayout("ins 4 8 4 4, fillx, wrap 2", "[][grow,fill]")); // NON-NLS
      Cell c = cell;
      Rule rule = c.rule();

      section("ProtocolEditor.section.cell"); // NON-NLS
      JTextField cellLabel = new JTextField(c.label() == null ? "" : c.label());
      onText(cellLabel, c::setLabel);
      row("ProtocolEditor.cell.label", cellLabel); // NON-NLS

      section("ProtocolEditor.section.rule"); // NON-NLS
      JComboBox<Choice> rules = new JComboBox<>();
      List<Rule> all = draft.rules();
      for (int i = 0; i < all.size(); i++) {
        Rule each = all.get(i);
        int users = draft.cellsOf(each).size();
        String text = each.label() == null ? String.valueOf(i + 1) : each.label();
        rules.addItem(
            new Choice(
                String.valueOf(i),
                users > 1 ? Messages.format("ProtocolEditor.rule.shared", text, users) : text));
      }
      rules.setSelectedIndex(all.indexOf(rule));
      rules.addActionListener(
          e -> apply(() -> draft.assignRule(c, all.get(rules.getSelectedIndex())), true));
      rules.setToolTipText(Messages.getString("ProtocolEditor.rule.tip"));
      row("ProtocolEditor.rule", rules); // NON-NLS
      if (draft.cellsOf(rule).size() > 1) {
        JButton own =
            button(
                "ProtocolEditor.rule.own", () -> apply(() -> draft.detachRule(c), true)); // NON-NLS
        own.setToolTipText(Messages.getString("ProtocolEditor.rule.own.tip"));
        inspector.add(own, "skip, growx 0"); // NON-NLS
      }
      JComboBox<Choice> time = new JComboBox<>();
      time.addItem(new Choice("0", Messages.getString("ProtocolEditor.time.current"))); // NON-NLS
      for (int rank = 1; rank <= 3; rank++) {
        time.addItem(
            new Choice(String.valueOf(rank), Messages.format("ProtocolEditor.time.prior", rank)));
      }
      if (rule.prior() < 0 || rule.prior() > 3) {
        time.addItem(
            new Choice(
                String.valueOf(rule.prior()), Messages.getString("ProtocolEditor.time.other")));
      }
      select(time, String.valueOf(rule.prior()));
      time.addActionListener(
          e -> {
            int rank = Integer.parseInt(idOf(time));
            if (rank >= 0 && rank <= 3) {
              apply(() -> rule.setPrior(rank), false);
            }
          });
      row("ProtocolEditor.time", time); // NON-NLS
      JCheckBox required =
          new JCheckBox(Messages.getString("ProtocolEditor.required"), rule.required());
      required.setToolTipText(Messages.getString("ProtocolEditor.required.tip"));
      required.addActionListener(e -> apply(() -> rule.setRequired(required.isSelected()), false));
      inspector.add(required, "span"); // NON-NLS

      List<String> raw = rule.dicomSelectors();
      for (int i = 0; i < raw.size(); i++) {
        int index = i;
        JButton remove = removeButton(() -> apply(() -> rule.removeDicomSelector(index), true));
        inspector.add(
            GuiUtils.getFlowLayoutPanel(0, 0, new JLabel(raw.get(i)), gap(), remove),
            "span"); // NON-NLS
      }
      List<FeatureSelector> selectors = new ArrayList<>(rule.selectors());
      for (int i = 0; i < selectors.size(); i++) {
        inspector.add(new Criterion(rule, selectors, i), "span, growx"); // NON-NLS
      }
      JButton add =
          button(
              "ProtocolEditor.criterion.add", // NON-NLS
              () ->
                  apply(
                      () -> {
                        selectors.add(FeatureSelector.match(Key.ORIENTATION, "AXIAL")); // NON-NLS
                        rule.setSelectors(selectors);
                      },
                      true));
      inspector.add(add, "span, growx 0"); // NON-NLS

      section("ProtocolEditor.section.presentation"); // NON-NLS
      List<Choice> viewers = new ArrayList<>();
      for (ViewerType type : ViewerType.values()) {
        viewers.add(new Choice(type.name(), type.name()));
      }
      row(
          "ProtocolEditor.viewer", // NON-NLS
          choice(viewers, c.viewer(), "ProtocolEditor.viewer.default", c::setViewer)); // NON-NLS
      List<Choice> roles = new ArrayList<>();
      for (ScreenRole role : ScreenRole.values()) {
        roles.add(new Choice(role.key(), ScreenRoles.label(role)));
      }
      JComboBox<Choice> screen = new JComboBox<>();
      screen.addItem(new Choice(null, Messages.getString("ProtocolEditor.screen.step")));
      roles.forEach(screen::addItem);
      select(screen, c.screen());
      screen.setToolTipText(Messages.getString("ProtocolEditor.screen.tip"));
      // the cells change place: the screens of the step are drawn again
      screen.addActionListener(e -> apply(() -> draft.setScreen(c, idOf(screen)), true));
      row("ProtocolEditor.screen", screen); // NON-NLS
      Set<String> modalitySet = new LinkedHashSet<>(draft.modalities());
      List<Choice> presets = new ArrayList<>();
      WindowPresetRegistry.getInstance().presets().stream()
          .filter(
              p ->
                  p.modalities() == null
                      || p.modalities().isEmpty()
                      || p.modalities().stream().anyMatch(modalitySet::contains))
          .forEach(p -> presets.add(new Choice(p.id(), named(p.name(), p.id()))));
      row("ProtocolEditor.preset", display(presets, c, "preset")); // NON-NLS
      List<Choice> maps = new ArrayList<>();
      List<Choice> volumes = new ArrayList<>();
      ColorMapRegistry.getInstance()
          .maps()
          .forEach(
              m ->
                  (m.lighting() == null ? maps : volumes)
                      .add(new Choice(m.id(), named(m.name(), m.id()))));
      row("ProtocolEditor.color_map", display(maps, c, "colorMap")); // NON-NLS
      if (ViewerType.VOLUME_3D.name().equals(c.viewer())) {
        row("ProtocolEditor.preset3d", display(volumes, c, "preset3d")); // NON-NLS
      }
      List<Choice> shapes = new ArrayList<>();
      for (String shape :
          List.of("LINEAR", "SIGMOID", "SIGMOID_NORM", "LOG", "LOG_INV")) { // NON-NLS
        shapes.add(new Choice(shape, shape));
      }
      row("ProtocolEditor.lut_shape", display(shapes, c, "lutShape")); // NON-NLS
      List<Choice> zooms = new ArrayList<>();
      for (ZoomType zoom : ZoomType.values()) {
        String id = zoom.name().toLowerCase(Locale.ROOT);
        zooms.add(new Choice(id, id));
      }
      row("ProtocolEditor.zoom", display(zooms, c, "zoomMode")); // NON-NLS
      List<Choice> starts = new ArrayList<>();
      ProtocolVocabulary.POSITIONS.forEach(p -> starts.add(new Choice(p, p)));
      row("ProtocolEditor.start", display(starts, c, "position")); // NON-NLS

      JCheckBox inverted =
          new JCheckBox(Messages.getString("ProtocolEditor.inverted"), c.inverted());
      inverted.addActionListener(e -> apply(() -> c.setInverted(inverted.isSelected()), false));
      inspector.add(inverted, "span"); // NON-NLS

      List<Choice> sorts = new ArrayList<>();
      ProtocolDraft.SORTS.forEach(s -> sorts.add(new Choice(s, s)));
      JCheckBox decreasing =
          new JCheckBox(Messages.getString("ProtocolEditor.sort.decreasing"), c.sortDecreasing());
      JComboBox<Choice> sort =
          choice(
              sorts,
              c.sort(),
              "ProtocolEditor.sort.series", // NON-NLS
              id -> c.setSort(id, decreasing.isSelected()));
      decreasing.addActionListener(
          e -> apply(() -> c.setSort(idOf(sort), decreasing.isSelected()), false));
      row("ProtocolEditor.sort", sort); // NON-NLS
      inspector.add(decreasing, "skip"); // NON-NLS

      List<Choice> horizontal = new ArrayList<>();
      List.of("LEFT", "CENTER", "RIGHT").forEach(s -> horizontal.add(new Choice(s, s))); // NON-NLS
      List<Choice> vertical = new ArrayList<>();
      List.of("TOP", "CENTER", "BOTTOM").forEach(s -> vertical.add(new Choice(s, s))); // NON-NLS
      row(
          "ProtocolEditor.justification", // NON-NLS
          GuiUtils.getFlowLayoutPanel(
              0,
              0,
              choice(
                  horizontal,
                  c.horizontalJustification(),
                  "ProtocolEditor.unset", // NON-NLS
                  c::setHorizontalJustification),
              gap(),
              choice(
                  vertical,
                  c.verticalJustification(),
                  "ProtocolEditor.unset", // NON-NLS
                  c::setVerticalJustification)));

      JTextField scale =
          new JTextField(c.display("scaleGroup") == null ? "" : c.display("scaleGroup")); // NON-NLS
      scale.setToolTipText(Messages.getString("ProtocolEditor.scale_group.tip"));
      onText(scale, text -> c.setDisplay("scaleGroup", text)); // NON-NLS
      row("ProtocolEditor.scale_group", scale); // NON-NLS

      JSpinner columns = new JSpinner(new SpinnerNumberModel(c.tileColumns(), 1, 10, 1));
      JSpinner rows = new JSpinner(new SpinnerNumberModel(c.tileRows(), 1, 10, 1));
      Runnable tile =
          () ->
              apply(
                  () -> c.setTiles((Integer) columns.getValue(), (Integer) rows.getValue()), false);
      columns.addChangeListener(e -> tile.run());
      rows.addChangeListener(e -> tile.run());
      JComponent tilePanel =
          GuiUtils.getFlowLayoutPanel(0, 0, columns, new JLabel(" × "), rows); // NON-NLS
      tilePanel.setToolTipText(Messages.getString("ProtocolEditor.tiles.tip"));
      row("ProtocolEditor.tiles", tilePanel); // NON-NLS

      List<Integer> groups = draft.linksOf(step);
      JComboBox<Choice> link = new JComboBox<>();
      link.addItem(new Choice(null, Messages.getString("ProtocolEditor.link.none")));
      for (int i = 0; i < groups.size(); i++) {
        List<Cell> members = draft.linked(step, groups.get(i));
        String numbers =
            members.stream()
                .map(m -> String.valueOf(rankOf(m)))
                .collect(java.util.stream.Collectors.joining(", ")); // NON-NLS
        link.addItem(
            new Choice(
                String.valueOf(groups.get(i)),
                Messages.format(
                    members.size() == 1 ? "ProtocolEditor.link.alone" : "ProtocolEditor.link.group",
                    linkName(i),
                    numbers)));
      }
      boolean alone = c.link() != null && draft.linked(step, c.link()).size() == 1;
      if (!alone) {
        link.addItem(new Choice(NEW_LINK, Messages.getString("ProtocolEditor.link.new")));
      }
      select(link, c.link() == null ? null : String.valueOf(c.link()));
      link.setToolTipText(Messages.getString("ProtocolEditor.link.tip"));
      // the groups change: the cells and the list are drawn again
      link.addActionListener(
          e -> {
            String id = idOf(link);
            apply(
                () ->
                    c.setLink(
                        id == null
                            ? null
                            : NEW_LINK.equals(id) ? draft.newLink() : Integer.valueOf(id)),
                true);
          });
      row("ProtocolEditor.link", link); // NON-NLS
    } finally {
      building = false;
    }
    setTreeEnabled(inspector, !readOnly);
    inspector.revalidate();
    inspector.repaint();
  }

  /** The panel of the selected cell takes the width of its scroll pane and scrolls down only. */
  private static final class WidthTrackingPanel extends JPanel implements javax.swing.Scrollable {
    @Override
    public Dimension getPreferredScrollableViewportSize() {
      return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(java.awt.Rectangle visible, int orientation, int dir) {
      return 16;
    }

    @Override
    public int getScrollableBlockIncrement(java.awt.Rectangle visible, int orientation, int dir) {
      return Math.max(16, visible.height - 16);
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
      return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
      return false;
    }
  }

  /** One feature selector of a rule: its usage, its feature and its values. */
  private final class Criterion extends JPanel {

    Criterion(Rule rule, List<FeatureSelector> selectors, int index) {
      super(
          new MigLayout(
              "ins 0, fillx", // NON-NLS
              "["
                  + GuiUtils.getScaleLength(118)
                  + "!, fill]["
                  + GuiUtils.getScaleLength(92)
                  + "!, fill][grow,fill][]")); // NON-NLS
      FeatureSelector selector = selectors.get(index);
      Key feature = selector.feature();
      boolean extreme = selector.prefer() != null;

      JComboBox<Choice> usage = new JComboBox<>();
      for (Usage u : Usage.values()) {
        usage.addItem(
            new Choice(
                u.name(),
                Messages.getString(
                    "ProtocolEditor.usage." + u.name().toLowerCase(Locale.ROOT)))); // NON-NLS
      }
      select(usage, selector.usage().name());
      JComboBox<Choice> features = new JComboBox<>();
      for (Key key : Key.values()) {
        features.addItem(new Choice(key.name(), HangingWords.featureName(key)));
      }
      select(features, feature.name());
      features.setMaximumRowCount(16);

      Consumer<FeatureSelector> replace =
          changed -> {
            selectors.set(index, changed);
            rule.setSelectors(selectors);
          };
      usage.addActionListener(
          e -> {
            Usage u = Usage.valueOf(idOf(usage));
            apply(
                () ->
                    replace.accept(
                        new FeatureSelector(
                            feature,
                            selector.values(),
                            u,
                            selector.weight(),
                            u == Usage.PREFER ? selector.prefer() : null)),
                true);
          });
      features.addActionListener(
          e -> {
            Key key = Key.valueOf(idOf(features));
            List<String> values = ProtocolVocabulary.valuesOf(key);
            apply(
                () ->
                    replace.accept(
                        new FeatureSelector(
                            key,
                            values.isEmpty() ? Set.of() : Set.of(values.getFirst()),
                            selector.usage(),
                            selector.weight(),
                            null)),
                true);
          });
      add(features, "wmin 0"); // NON-NLS
      add(usage, "wmin 0"); // NON-NLS

      if (ProtocolVocabulary.typeOf(feature) == ProtocolVocabulary.Type.NUMBER
          && selector.usage() == Usage.PREFER) {
        JComboBox<Choice> end = new JComboBox<>();
        end.addItem(new Choice(null, Messages.getString("ProtocolEditor.extreme.value")));
        end.addItem(
            new Choice(Extreme.MIN.name(), Messages.getString("ProtocolEditor.extreme.min")));
        end.addItem(
            new Choice(Extreme.MAX.name(), Messages.getString("ProtocolEditor.extreme.max")));
        select(end, extreme ? selector.prefer().name() : null);
        end.addActionListener(
            e -> {
              String id = idOf(end);
              apply(
                  () ->
                      replace.accept(
                          new FeatureSelector(
                              feature,
                              id == null ? selector.values() : Set.of(),
                              Usage.PREFER,
                              selector.weight(),
                              id == null ? null : Extreme.valueOf(id))),
                  true);
            });
        add(end, extreme ? "growx" : "split 2, growx 0"); // NON-NLS
      }
      if (!extreme) {
        JTextField values =
            new JTextField(String.join(", ", selector.values().stream().sorted().toList()), 4);
        List<String> closed = ProtocolVocabulary.valuesOf(feature);
        onText(
            values,
            text -> {
              Set<String> set = new LinkedHashSet<>();
              Arrays.stream(text.split(",")) // NON-NLS
                  .map(String::trim)
                  .filter(v -> !v.isEmpty())
                  .forEach(set::add);
              FeatureSelector current = selectors.get(index);
              replace.accept(
                  new FeatureSelector(
                      feature, set, current.usage(), current.weight(), current.prefer()));
            });
        if (closed.isEmpty()) {
          values.setToolTipText(Messages.getString("ProtocolEditor.values.tip"));
          add(values, "growx, wmin 40"); // NON-NLS
        } else {
          values.setEditable(false);
          values.setToolTipText(values.getText());
          values.setCaretPosition(0);
          JButton pick = new JButton("\u25BE"); // NON-NLS
          pick.setToolTipText(Messages.getString("ProtocolEditor.values.pick"));
          pick.addActionListener(
              e -> {
                JPopupMenu menu = new JPopupMenu();
                Set<String> chosen = new LinkedHashSet<>(selectors.get(index).values());
                for (String value : closed) {
                  JCheckBoxMenuItem item = new JCheckBoxMenuItem(value, chosen.contains(value));
                  item.addActionListener(
                      a -> {
                        if (item.isSelected()) {
                          chosen.add(value);
                        } else {
                          chosen.remove(value);
                        }
                        values.setText(String.join(", ", chosen.stream().sorted().toList()));
                        values.setToolTipText(values.getText());
                        values.setCaretPosition(0);
                      });
                  menu.add(item);
                }
                menu.show(pick, 0, pick.getHeight());
              });
          add(values, "split 2, growx, wmin 40"); // NON-NLS
          add(pick, "growx 0"); // NON-NLS
        }
      }
      add(
          removeButton(
              () ->
                  apply(
                      () -> {
                        selectors.remove(index);
                        rule.setSelectors(selectors);
                      },
                      true)));
    }
  }

  // ---- small helpers -------------------------------------------------------------------------

  private void section(String key) {
    JLabel title = new JLabel(Messages.getString(key));
    title.setFont(title.getFont().deriveFont(java.awt.Font.BOLD));
    inspector.add(title, "span, gaptop 8"); // NON-NLS
  }

  /** A labeled field of the selected cell; the field is named by its key, for scripted checks. */
  private void row(String key, JComponent field) {
    JLabel label = label(key);
    label.setLabelFor(field);
    field.setName(key);
    inspector.add(label);
    inspector.add(field, "wmin 0"); // NON-NLS
  }

  private static JLabel label(String key) {
    return new JLabel(Bundles.field(Messages.getString(key)));
  }

  private static JComponent gap() {
    return GuiUtils.boxHorizontalStrut(6);
  }

  private static JButton button(String key, Runnable action) {
    JButton button = new JButton(Messages.getString(key));
    button.addActionListener(e -> action.run());
    return button;
  }

  /** The small button that removes the criterion of its line. */
  private static JButton removeButton(Runnable action) {
    JButton button = new JButton("\u2715"); // NON-NLS
    button.setToolTipText(Messages.getString("ProtocolEditor.criterion.remove"));
    button.setMargin(new java.awt.Insets(1, 5, 1, 5));
    button.addActionListener(e -> action.run());
    return button;
  }

  private static String named(String name, String id) {
    return name == null || name.isBlank() || name.equals(id) ? id : name + " (" + id + ")";
  }

  private static String idOf(JComboBox<Choice> combo) {
    return combo.getSelectedItem() instanceof Choice choice ? choice.id() : null;
  }

  /** Selects the item of an id; false when the list has none. */
  private static boolean select(JComboBox<Choice> combo, String id) {
    for (int i = 0; i < combo.getItemCount(); i++) {
      if (java.util.Objects.equals(combo.getItemAt(i).id(), id)) {
        combo.setSelectedIndex(i);
        return true;
      }
    }
    return false;
  }

  /** A list of ids with the absence first; an id the instance does not know stays in the list. */
  private JComboBox<Choice> choice(
      List<Choice> known, String current, String noneKey, Consumer<String> setter) {
    JComboBox<Choice> combo = new JComboBox<>();
    combo.addItem(new Choice(null, Messages.getString(noneKey)));
    known.forEach(combo::addItem);
    if (current != null && known.stream().noneMatch(k -> k.id().equals(current))) {
      combo.addItem(new Choice(current, current));
    }
    select(combo, current);
    combo.addActionListener(e -> apply(() -> setter.accept(idOf(combo)), false));
    return combo;
  }

  private JComboBox<Choice> display(List<Choice> known, Cell c, String member) {
    return choice(
        known,
        c.display(member),
        "ProtocolEditor.unset", // NON-NLS
        id -> c.setDisplay(member, id));
  }

  /** Applies the text of a field to the draft as it is typed. */
  private void onText(JTextField field, Consumer<String> setter) {
    field
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              private void changed() {
                if (!building) {
                  // the draft has the text at once; the preview and the check, which each write
                  // and read the whole protocol, wait for a pause in the typing
                  setter.accept(field.getText());
                  typed.restart();
                }
              }

              @Override
              public void insertUpdate(DocumentEvent e) {
                changed();
              }

              @Override
              public void removeUpdate(DocumentEvent e) {
                changed();
              }

              @Override
              public void changedUpdate(DocumentEvent e) {
                changed();
              }
            });
  }
}
