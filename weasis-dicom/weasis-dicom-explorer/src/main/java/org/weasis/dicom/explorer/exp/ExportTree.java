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

import java.awt.BorderLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.swing.ButtonGroup;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.gui.util.WrapFlowLayout;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.ui.util.TreeBuilder;
import org.weasis.core.ui.util.tree.CheckboxTree;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.exp.CheckTreeModel.GraphicsNode;
import org.weasis.dicom.explorer.exp.CheckTreeModel.Scope;
import org.weasis.dicom.explorer.exp.CheckTreeModel.ToolTipPatientNode;
import org.weasis.dicom.explorer.exp.CheckTreeModel.ToolTipSeriesNode;
import org.weasis.dicom.explorer.exp.CheckTreeModel.ToolTipStudyNode;
import org.weasis.dicom.explorer.main.DicomExplorer;

/**
 * The checked tree of what an export writes. Above it, when the tree model offers it, the user
 * chooses the scope: the new objects of the current patient, all checked, or every loaded study to
 * choose in.
 */
public class ExportTree extends JPanel {

  private final boolean newFirst;
  private final JToggleButton newScope = new JToggleButton();
  private final JToggleButton allScope = new JToggleButton(Messages.getString("NewObjects.choose"));
  private final Runnable newObjectsListener = this::newObjectsChanged;
  // how many new objects the tree of the new objects was built with
  private int shownNew;
  private CheckTreeModel checkTreeModel;
  private CheckboxTree checkboxTree;

  public ExportTree(DicomModel dicomModel) {
    this(new CheckTreeModel(dicomModel));
  }

  public ExportTree(final CheckTreeModel checkTreeModel) {
    this(checkTreeModel, false);
  }

  /**
   * @param newFirst whether the tree opens on the new objects when there are some: what a send is
   *     most often for
   */
  public ExportTree(final CheckTreeModel checkTreeModel, boolean newFirst) {
    this.newFirst = newFirst;
    this.setLayout(new BorderLayout());
    setCheckboxTreeModel(checkTreeModel);
  }

  /** The model holding what is checked. */
  public CheckTreeModel getCheckTreeModel() {
    return checkTreeModel;
  }

  public void setCheckboxTreeModel(CheckTreeModel checkTreeModel) {
    Objects.requireNonNull(checkTreeModel);
    this.checkTreeModel = checkTreeModel;
    checkboxTree = buildCheckboxTree(checkTreeModel);
    initTree(checkTreeModel, checkboxTree);
    checkboxTree.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            showStateMenu(e);
          }

          @Override
          public void mouseReleased(MouseEvent e) {
            showStateMenu(e);
          }
        });
    add(checkboxTree, BorderLayout.CENTER);
    if (checkTreeModel.isScopeOffered()) {
      add(buildScopeBar(), BorderLayout.NORTH);
      checkTreeModel.addScopeListener(this::scopeChanged);
      updateScopeButtons();
      if (newFirst && checkTreeModel.getScope() == Scope.ALL && newCount() > 0) {
        showNew();
      }
    }
  }

  // The series of graphics of an image series becomes one presentation state: the user names it
  private void showStateMenu(MouseEvent e) {
    if (!e.isPopupTrigger()) {
      return;
    }
    TreePath path = checkboxTree.getPathForLocation(e.getX(), e.getY());
    if (path == null
        || !(path.getLastPathComponent() instanceof DefaultMutableTreeNode node)
        || CheckTreeModel.sourceOfGraphics(node.getUserObject()) == null) {
      return;
    }
    JPopupMenu menu = new JPopupMenu();
    JMenuItem item = new JMenuItem(Messages.getString("ExportTree.name_state"));
    item.addActionListener(_ -> nameState(node));
    menu.add(item);
    menu.show(checkboxTree, e.getX(), e.getY());
  }

  private void nameState(DefaultMutableTreeNode node) {
    String current =
        CheckTreeModel.getStateName(CheckTreeModel.sourceOfGraphics(node.getUserObject()));
    Object name =
        JOptionPane.showInputDialog(
            WinUtil.getValidComponent(this),
            Messages.getString("ExportTree.name_state_desc"),
            Messages.getString("ExportTree.name_state_title"),
            JOptionPane.QUESTION_MESSAGE,
            null,
            null,
            current == null ? "" : current);
    // null: the user canceled; an empty name gives the default one back
    if (name != null) {
      checkTreeModel.setStateName(node, name.toString());
    }
  }

  private JPanel buildScopeBar() {
    ButtonGroup group = new ButtonGroup();
    group.add(newScope);
    group.add(allScope);
    newScope.addActionListener(_ -> showNew());
    allScope.addActionListener(_ -> showAll());
    JPanel bar =
        new JPanel(
            new WrapFlowLayout(
                GuiUtils.getScaleLength(AbstractItemDialogPage.ITEM_SEPARATOR_SMALL),
                GuiUtils.getScaleLength(AbstractItemDialogPage.ITEM_SEPARATOR_SMALL)));
    bar.add(newScope);
    bar.add(allScope);
    return bar;
  }

  private static MediaSeriesGroup currentPatient() {
    return GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME)
            instanceof DicomExplorer explorer
        ? explorer.getSelectedPatient()
        : null;
  }

  private int newCount() {
    return NewObjects.count(checkTreeModel.getDicomModel(), currentPatient());
  }

  private int newParts() {
    return NewObjects.parts(checkTreeModel.getDicomModel(), currentPatient());
  }

  private void showNew() {
    MediaSeriesGroup patient = currentPatient();
    if (patient != null) {
      // before the tree: its listeners compare with it
      shownNew = newParts();
      checkTreeModel.showNew(patient);
    }
  }

  private void showAll() {
    checkTreeModel.showAll();
    ExportHostTool.initTreeCheckingModel(checkTreeModel);
    checkStudiesOfCheckedSeries(checkTreeModel, checkboxTree, checkTreeModel.getCheckingPaths());
  }

  private void scopeChanged() {
    updateScopeButtons();
    // new objects are few: all of them are shown; the studies, down to their series
    TreeBuilder.expandTree(
        checkboxTree, checkTreeModel.getRootNode(), checkTreeModel.getScope() == Scope.NEW ? 4 : 2);
  }

  private void updateScopeButtons() {
    int count = newCount();
    newScope.setText(Messages.format("NewObjects.scope", count));
    newScope.setEnabled(count > 0);
    newScope.setToolTipText(count > 0 ? null : Messages.getString("NewObjects.none"));
    (checkTreeModel.getScope() == Scope.NEW ? newScope : allScope).setSelected(true);
  }

  // The tree of the new objects follows them: an object drawn, stored from elsewhere, or the
  // patient of another viewer. What the user unchecked holds while nothing of that changes.
  private void newObjectsChanged() {
    if (checkTreeModel.isScopeOffered()
        && checkTreeModel.getScope() == Scope.NEW
        && (checkTreeModel.getScopePatient() != currentPatient() || shownNew != newParts())) {
      refreshScope();
    } else {
      updateScopeButtons();
      labelsChanged();
    }
  }

  // The mark and the count of the new objects are in the labels of the rows: the tree measures
  // them again, a label that grew would be drawn in the width of the old one
  private void labelsChanged() {
    Enumeration<?> nodes = checkTreeModel.getRootNode().breadthFirstEnumeration();
    while (nodes.hasMoreElements()) {
      if (nodes.nextElement() instanceof DefaultMutableTreeNode node
          && (node.getLevel() <= 3 || node instanceof GraphicsNode)) {
        checkTreeModel.getModel().nodeChanged(node);
      }
    }
    checkboxTree.repaint();
  }

  /** After a send stored objects: the tree of the new objects loses them, the marks follow. */
  public void refreshScope() {
    if (!checkTreeModel.isScopeOffered()) {
      labelsChanged();
      return;
    }
    if (checkTreeModel.getScope() == Scope.NEW) {
      if (newCount() > 0) {
        showNew();
      } else {
        showAll();
      }
    } else {
      updateScopeButtons();
      labelsChanged();
    }
  }

  @Override
  public void addNotify() {
    super.addNotify();
    NewObjects.addListener(newObjectsListener);
  }

  @Override
  public void removeNotify() {
    NewObjects.removeListener(newObjectsListener);
    super.removeNotify();
  }

  public static CheckboxTree buildCheckboxTree(CheckTreeModel checkTreeModel) {
    return new CheckboxTree(checkTreeModel.getModel()) {
      @Override
      public String getToolTipText(MouseEvent evt) {
        if (getRowForLocation(evt.getX(), evt.getY()) == -1) {
          return null;
        }
        TreePath curPath = getPathForLocation(evt.getX(), evt.getY());
        if (curPath != null) {
          Object object = curPath.getLastPathComponent();
          if (object instanceof ToolTipPatientNode tipPatientNode) {
            return tipPatientNode.getToolTipText();
          } else if (object instanceof ToolTipStudyNode tipStudyNode) {
            return tipStudyNode.getToolTipText();
          } else if (object instanceof ToolTipSeriesNode tipSeriesNode) {
            return tipSeriesNode.getToolTipText();
          }
        }
        return null;
      }
    };
  }

  public static void initTree(CheckTreeModel checkTreeModel, CheckboxTree checkboxTree) {
    checkboxTree.setCellRenderer(TreeBuilder.buildNoIconCheckboxTreeCellRenderer());
    // Register tooltips
    checkboxTree.setToolTipText("");

    /*
     At this point checking paths are supposed to be bound at Series Level but depending on the
     CheckingMode it may also contain parents treeNode paths. For medical use the recommendation
     is to default select the whole series related to the studies to be analyzed, so the checking
     is rebuilt at Study Level.
    */
    TreePath[] checkingPaths = checkTreeModel.getCheckingPaths();
    checkboxTree.setCheckingModel(checkTreeModel.getCheckingModel());
    checkStudiesOfCheckedSeries(checkTreeModel, checkboxTree, checkingPaths);

    TreeBuilder.expandTree(
        checkboxTree, checkTreeModel.getRootNode(), 2); // 2 stands for Study Level
  }

  private static void checkStudiesOfCheckedSeries(
      CheckTreeModel checkTreeModel, CheckboxTree checkboxTree, TreePath[] checkingPaths) {
    if (checkingPaths != null && checkingPaths.length > 0) {
      Set<TreePath> studyPathsSet = new HashSet<>();

      for (TreePath checkingPath : checkingPaths) {
        if (checkingPath.getPathCount() == 4) { // 4 stands for Series Level
          studyPathsSet.add(checkingPath.getParentPath());
        }
      }
      checkboxTree.setCheckingPaths(studyPathsSet.toArray(new TreePath[0]));

      List<TreePath> selectedPaths = checkTreeModel.getDefaultSelectedPaths();
      if (!selectedPaths.isEmpty()) {
        checkboxTree.setSelectionPaths(selectedPaths.toArray(new TreePath[0]));
      }
    }
  }
}
