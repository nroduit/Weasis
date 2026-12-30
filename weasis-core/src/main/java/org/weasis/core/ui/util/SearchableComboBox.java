/*
 * Copyright (c) 2022 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.util;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.icons.FlatClearIcon;
import com.formdev.flatlaf.icons.FlatSearchIcon;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.event.ItemEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.Set;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.ComboBoxModel;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.GuiUtils;

public class SearchableComboBox<E> extends JComboBox<E> {
  /** The keys that move in the list or close it: they do not search again. */
  private static final Set<Integer> NAVIGATION_KEYS =
      Set.of(
          KeyEvent.VK_UP,
          KeyEvent.VK_DOWN,
          KeyEvent.VK_PAGE_UP,
          KeyEvent.VK_PAGE_DOWN,
          KeyEvent.VK_ENTER,
          KeyEvent.VK_ESCAPE);

  private ComboBoxModel<E> baseModel;
  private final AtomicBoolean isFiltering = new AtomicBoolean(false);
  private transient Function<? super E, String> matcher;
  private transient Consumer<String> searchCallback;
  private boolean arrowHidden;

  public SearchableComboBox() {
    this(new DefaultComboBoxModel<>());
  }

  /** The items are data (a patient, a description): the list never shows them as HTML. */
  @Override
  public void setRenderer(ListCellRenderer<? super E> renderer) {
    if (renderer instanceof JComponent component) {
      GuiUtils.disableHtml(component);
    }
    super.setRenderer(renderer);
  }

  public SearchableComboBox(E[] items) {
    this(new DefaultComboBoxModel<>(items));
  }

  public SearchableComboBox(Vector<E> items) {
    this(new DefaultComboBoxModel<>(items));
  }

  public SearchableComboBox(ComboBoxModel<E> comboBoxModel) {
    super(comboBoxModel);
    this.baseModel = comboBoxModel;

    this.addItemListener(
        e -> {
          if (e.getStateChange() == ItemEvent.SELECTED
              && !isFiltering.get()
              && getModel() != baseModel) {
            E item = (E) getSelectedItem();
            super.setModel(baseModel);
            setSelectedItem(item);
          }
        });
    this.setEditable(true);
    JTextField editorComponent = (JTextField) editor.getEditorComponent();
    JButton clearButton = new JButton(new FlatClearIcon());
    clearButton.setToolTipText(Messages.getString("GuiUtils.clear_field"));
    editorComponent.putClientProperty(
        FlatClientProperties.TEXT_FIELD_LEADING_COMPONENT, new JLabel(new FlatSearchIcon(true)));
    editorComponent.putClientProperty(
        FlatClientProperties.TEXT_FIELD_TRAILING_COMPONENT, clearButton);
    editorComponent.addKeyListener(
        new KeyAdapter() {
          @Override
          public void keyReleased(KeyEvent ke) {
            if (!NAVIGATION_KEYS.contains(ke.getKeyCode())) {
              filter(editorComponent.getText());
            }
          }
        });
    clearButton.addActionListener(
        _ -> {
          editorComponent.setText("");
          if (getModel() != baseModel) {
            super.setModel(baseModel);
          }
          setSelectedItem(null);
          if (searchCallback != null) {
            searchCallback.accept("");
          }
        });
  }

  /**
   * Sets the function used to derive the searchable text of an item (defaults to {@code toString}).
   */
  public void setMatcher(Function<? super E, String> matcher) {
    this.matcher = matcher;
  }

  /**
   * Hides the arrow button, for a search field that only suggests: the list opens while typing or
   * with the Down key, and the field takes the whole width.
   */
  public void hideArrow() {
    arrowHidden = true;
    setLayout(new EditorOnlyLayout());
    revalidate();
    repaint();
  }

  @Override
  public void updateUI() {
    super.updateUI();
    // The look and feel installs its own layout
    if (arrowHidden) {
      setLayout(new EditorOnlyLayout());
    }
  }

  /** Registers a callback invoked with the trimmed lowercase text on each keystroke. */
  public void setSearchCallback(Consumer<String> searchCallback) {
    this.searchCallback = searchCallback;
  }

  private String matchText(E value) {
    if (value == null) {
      return null;
    }
    return matcher != null ? matcher.apply(value) : value.toString();
  }

  /** Returns true while the popup shows a filtered subset (used to ignore transient selections). */
  public boolean isFiltering() {
    return isFiltering.get();
  }

  @Override
  public void setModel(ComboBoxModel<E> aModel) {
    this.baseModel = aModel;
    super.setModel(aModel);
  }

  protected void filter(String text) {
    isFiltering.set(true);
    Vector<E> entriesFiltered = new Vector<>();
    String compText = text.trim().toLowerCase();
    if (compText.length() > 1) {
      for (int i = 0; i < baseModel.getSize(); i++) {
        E val = baseModel.getElementAt(i);
        String searchable = matchText(val);
        if (searchable != null && searchable.toLowerCase().contains(compText)) {
          entriesFiltered.add(val);
        }
      }
    }

    if (searchCallback != null) {
      searchCallback.accept(compText);
    }

    SwingUtilities.invokeLater(
        () -> {
          JTextField field = (JTextField) getEditor().getEditorComponent();
          if (!text.equals(field.getText())) {
            // Typed further meanwhile: putting this text back would lose the last characters, and
            // the release of the next key filters again
            isFiltering.set(false);
            return;
          }
          isFiltering.set(true); // An older text skipped above has cleared it
          if (entriesFiltered.isEmpty()) {
            if (getModel() != baseModel) {
              super.setModel(baseModel);
            }
            setSelectedItem(text);
            if (compText.length() > 1) {
              getUI().setPopupVisible(this, false);
            }
          } else {
            DefaultComboBoxModel<E> model = new DefaultComboBoxModel<>(entriesFiltered);
            model.setSelectedItem(entriesFiltered.getFirst());
            super.setModel(model);
            setSelectedItem(text);
            getUI().setPopupVisible(this, true);
          }
          isFiltering.set(false);
        });
  }

  /** Gives the editor the whole width and leaves the arrow button out of the painted area. */
  private static final class EditorOnlyLayout implements LayoutManager {
    @Override
    public void addLayoutComponent(String name, Component comp) {
      // Nothing to keep
    }

    @Override
    public void removeLayoutComponent(Component comp) {
      // Nothing to keep
    }

    @Override
    public Dimension preferredLayoutSize(Container parent) {
      return parent.getPreferredSize();
    }

    @Override
    public Dimension minimumLayoutSize(Container parent) {
      return parent.getMinimumSize();
    }

    @Override
    public void layoutContainer(Container parent) {
      Insets in = parent.getInsets();
      Component editor = ((JComboBox<?>) parent).getEditor().getEditorComponent();
      for (Component c : parent.getComponents()) {
        if (c == editor) {
          int width = parent.getWidth() - in.left - in.right;
          c.setBounds(in.left, in.top, width, parent.getHeight() - in.top - in.bottom);
        } else if (c instanceof JButton) {
          boolean ltr = parent.getComponentOrientation().isLeftToRight();
          c.setBounds(ltr ? 2 * parent.getWidth() : -parent.getWidth(), 0, 0, parent.getHeight());
        }
      }
    }
  }
}
