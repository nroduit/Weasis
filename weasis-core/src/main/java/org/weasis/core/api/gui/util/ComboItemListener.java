/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import java.awt.Component;
import java.awt.Dimension;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Function;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import org.weasis.core.api.service.AuditLog;

public abstract class ComboItemListener<T> extends BasicActionState
    implements ListDataListener, ChangeListener {

  protected final DefaultComboBoxModel<T> model;
  private Function<Object, String> labels;

  protected ComboItemListener(Feature<? extends ActionState> action, T[] objects) {
    super(action);
    model = (objects != null) ? new DefaultComboBoxModel<>(objects) : new DefaultComboBoxModel<>();
    model.addListDataListener(this);
  }

  @Override
  public void contentsChanged(ListDataEvent e) {
    Object val = model.getSelectedItem();
    itemStateChanged(val);
    AuditLog.LOGGER.info("action:{} val:{}", action.cmd(), val);
  }

  @Override
  public void intervalAdded(ListDataEvent e) {
    // Do nothing
  }

  @Override
  public void intervalRemoved(ListDataEvent e) {
    // Do nothing
  }

  @Override
  public void stateChanged(ChangeEvent evt) {
    // Do nothing
  }

  @Override
  public String toString() {
    return action.getTitle();
  }

  @Override
  public Feature<? extends ActionState> getActionW() {
    return action;
  }

  public abstract void itemStateChanged(Object object);

  @Override
  public boolean registerActionState(Object c) {
    if (super.registerActionState(c)) {
      if (c instanceof ComboBoxModelAdapter) {
        ((ComboBoxModelAdapter<T>) c).setModel(model);
      }
      return true;
    }
    return false;
  }

  @Override
  public void unregisterActionState(Object c) {
    super.unregisterActionState(c);
    if (c instanceof ComboBoxModelAdapter) {
      ((ComboBoxModelAdapter<T>) c).setModel(new DefaultComboBoxModel<>());
    }
  }

  public synchronized Object[] getAllItem() {
    Object[] array = new Object[model.getSize()];
    for (int i = 0; i < array.length; i++) {
      array[i] = model.getElementAt(i);
    }
    return array;
  }

  public synchronized Object getFirstItem() {
    return model.getElementAt(0);
  }

  public synchronized Object getSelectedItem() {
    return model.getSelectedItem();
  }

  public synchronized void setSelectedItem(Object object) {
    model.setSelectedItem(object);
  }

  public synchronized void setSelectedItemWithoutTriggerAction(Object object) {
    model.removeListDataListener(this);
    model.setSelectedItem(object);
    model.addListDataListener(this);
  }

  public synchronized void setDataListWithoutTriggerAction(T[] objects) {
    setDataList(objects, false);
  }

  public synchronized void setDataList(T[] objects) {
    setDataList(objects, true);
  }

  private boolean isDataEquals(Object[] objects) {
    if (objects == null) {
      return model.getSize() == 0;
    }
    if (model.getSize() != objects.length) {
      return false;
    }
    Object[] data = new Object[objects.length];
    for (int i = 0; i < data.length; i++) {
      data[i] = model.getElementAt(i);
    }
    return Arrays.equals(data, objects);
  }

  protected synchronized void setDataList(T[] objects, boolean doTriggerAction) {
    if (isDataEquals(objects)) {
      // Do not update model and menu model,
      return;
    }
    Object oldSelection = model.getSelectedItem();
    model.removeListDataListener(this);
    model.removeAllElements();
    if (objects == null || objects.length == 0) {
      // No list is an empty list. The listener goes back in every case: without it the action
      // would stay silent for good once it had been emptied
      model.addListDataListener(this);
    } else {
      boolean oldSelectionStillExist = false;

      for (T object : objects) {
        model.addElement(object);
        if (Objects.equals(object, oldSelection)) {
          oldSelectionStillExist = true;
        }
      }

      for (Object c : components) {
        if (c instanceof ComboBoxModelAdapter) {
          ((ComboBoxModelAdapter<T>) c).setModel(model);
        }
      }
      model.setSelectedItem(null);

      if (doTriggerAction) {
        model.addListDataListener(this);
      }

      if (oldSelection != null && oldSelectionStillExist) {
        model.setSelectedItem(oldSelection);
      } else {
        model.setSelectedItem(objects[0]);
      }

      if (!doTriggerAction) {
        model.addListDataListener(this);
      }
    }
  }

  public DefaultComboBoxModel<T> getModel() {
    return model;
  }

  /**
   * How the items are shown in the lists and the menus of this action, for items whose own name
   * stays in English because it also identifies them. Set before the lists are created.
   */
  public ComboItemListener<T> setLabels(Function<Object, String> labels) {
    this.labels = labels;
    return this;
  }

  private GroupRadioMenu<T> newRadioMenu() {
    GroupRadioMenu<T> radioMenu =
        labels == null ? new GroupRadioMenu<>() : new GroupRadioMenu<>(labels);
    radioMenu.setModel(model);
    return radioMenu;
  }

  public JToggleButtonGroup<T> createButtonGroup() {
    final JToggleButtonGroup<T> group = new JToggleButtonGroup<>();
    registerActionState(group);
    return group;
  }

  public JComboBox<T> createCombo() {
    final ComboItems combo = new ComboItems();
    registerActionState(combo);
    return combo;
  }

  public JComboBox<T> createCombo(int width) {
    final ComboItems combo = new ComboItems();
    registerActionState(combo);
    GuiUtils.setPreferredWidth(combo, width, width);
    return combo;
  }

  public JMenu createUnregisteredRadioMenu(String title) {
    return createUnregisteredRadioMenu(title, null);
  }

  public JMenu createUnregisteredRadioMenu(String title, Icon icon) {
    GroupRadioMenu<T> radioMenu = newRadioMenu();
    JMenu menu = radioMenu.createMenu(title, icon);
    if (!enabled) {
      menu.setEnabled(false);
    }
    return menu;
  }

  public GroupPopup createGroupRadioMenu() {
    GroupRadioMenu<T> radioMenu = newRadioMenu();
    registerActionState(radioMenu);
    return radioMenu;
  }

  public GroupPopup createUnregisteredGroupRadioMenu() {
    GroupRadioMenu<T> radioMenu = newRadioMenu();
    return radioMenu;
  }

  // Trick to wrap JComboBox in the same interface as the GroupRadioMenu
  class ComboItems extends JComboBox<T> implements ComboBoxModelAdapter<T> {
    ComboItems() {
      if (labels != null) {
        setRenderer(
            new DefaultListCellRenderer() {
              @Override
              public Component getListCellRendererComponent(
                  JList<?> list, Object value, int index, boolean selected, boolean focus) {
                Object shown = value == null ? null : labels.apply(value);
                return super.getListCellRendererComponent(list, shown, index, selected, focus);
              }
            });
      }
    }

    @Override
    public Dimension getMaximumSize() {
      Dimension max = super.getMaximumSize();
      max.height = getPreferredSize().height;
      return max;
    }
  }
}
