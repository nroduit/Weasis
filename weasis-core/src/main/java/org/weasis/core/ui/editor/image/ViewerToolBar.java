/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import com.formdev.flatlaf.extras.FlatSVGIcon;
import com.formdev.flatlaf.extras.FlatSVGIcon.ColorFilter;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.layout.CustomLayouts;
import org.weasis.core.api.gui.layout.MigLayoutModel;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.CineClock;
import org.weasis.core.api.gui.util.ComboItemListener;
import org.weasis.core.api.gui.util.DropButtonIcon;
import org.weasis.core.api.gui.util.DropDownButton;
import org.weasis.core.api.gui.util.Feature;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.util.WtoolBar;

public class ViewerToolBar<E extends ImageElement> extends WtoolBar implements ActionListener {

  protected static final List<Feature<?>> actionsButtons =
      Collections.synchronizedList(
          new ArrayList<>(
              Arrays.asList(
                  ActionW.PAN,
                  ActionW.WINLEVEL,
                  ActionW.SCROLL_SERIES,
                  ActionW.SCROLL_TIME,
                  ActionW.ZOOM,
                  ActionW.ROTATION,
                  ActionW.MEASURE,
                  ActionW.DRAW,
                  ActionW.CONTEXTMENU,
                  ActionW.CROSSHAIR,
                  ActionW.NO_ACTION)));

  protected static final Feature<?>[] actionsScroll = {
    ActionW.SCROLL_SERIES, ActionW.SCROLL_TIME, ActionW.ZOOM, ActionW.ROTATION, ActionW.NO_ACTION
  };
  public static final FlatSVGIcon MouseLeftIcon =
      ResourceUtil.getToolBarIcon(ActionIcon.MOUSE_LEFT);
  public static final FlatSVGIcon MouseRightIcon =
      ResourceUtil.getToolBarIcon(ActionIcon.MOUSE_RIGHT);
  public static final FlatSVGIcon MouseMiddleIcon =
      ResourceUtil.getToolBarIcon(ActionIcon.MOUSE_MIDDLE);
  public static final FlatSVGIcon MouseWheelIcon =
      ResourceUtil.getToolBarIcon(ActionIcon.MOUSE_WHEEL);

  protected final ImageViewerEventManager<E> eventManager;
  private final DropDownButton mouseLeft;
  private final DropDownButton mouseMiddle;
  private final DropDownButton mouseRight;
  private final DropDownButton mouseWheel;

  public ViewerToolBar(
      final ImageViewerEventManager<E> eventManager,
      int activeMouse,
      WProperties props,
      int index) {
    super(Messages.getString("ViewerToolBar.title"), index);
    if (eventManager == null) {
      throw new IllegalArgumentException("EventManager cannot be null");
    }
    this.eventManager = eventManager;

    MouseActions actions = eventManager.getMouseActions();

    if ((activeMouse & InputEvent.BUTTON1_DOWN_MASK) == InputEvent.BUTTON1_DOWN_MASK) {
      mouseLeft = buildMouseButton(actions, MouseActions.T_LEFT);
      mouseLeft.setToolTipText(Messages.getString("ViewerToolBar.change_key"));
      add(mouseLeft);
    } else {
      mouseLeft = null;
    }

    if ((activeMouse & InputEvent.BUTTON3_DOWN_MASK) == InputEvent.BUTTON3_DOWN_MASK) {
      mouseRight = buildMouseButton(actions, MouseActions.T_RIGHT);
      addSecondary(mouseRight);
    } else {
      mouseRight = null;
    }

    if ((activeMouse & MouseActions.SCROLL_MASK) == MouseActions.SCROLL_MASK) {
      mouseWheel =
          new DropDownButton(
              MouseActions.T_WHEEL,
              buildMouseIcon(MouseActions.T_WHEEL, actions.getAction(MouseActions.T_WHEEL))) {

            @Override
            protected JPopupMenu getPopupMenu() {
              return getPopupMenuScroll(this);
            }
          };
      mouseWheel.setToolTipText(Messages.getString("ViewerToolBar.change_wheel"));
      addSecondary(mouseWheel);
    } else {
      mouseWheel = null;
    }

    if ((activeMouse & InputEvent.BUTTON2_DOWN_MASK) == InputEvent.BUTTON2_DOWN_MASK) {
      mouseMiddle = buildMouseButton(actions, MouseActions.T_MIDDLE);
      addSecondary(mouseMiddle);
    } else {
      mouseMiddle = null;
    }

    if (activeMouse > 1) {
      addSeparator();
    }

    if (props.getBooleanProperty("weasis.toolbar.layout.button", true)) {
      final DropDownButton layout =
          new DropDownButton(
              "layout", // NON-NLS
              new DropButtonIcon(ResourceUtil.getToolBarIcon(ActionIcon.LAYOUT))) {

            @Override
            protected JPopupMenu getPopupMenu() {
              return getLayoutPopupMenuButton(this);
            }
          };
      layout.setToolTipText(Messages.getString("ViewerToolBar.layout"));
      add(layout);
    }

    if (props.getBooleanProperty("weasis.toolbar.synch.button", true)) {
      add(buildSynchButton());
    }

    if (props.getBooleanProperty("weasis.toolbar.reset", true)) {
      final JButton resetButton = new JButton();
      resetButton.setToolTipText(Messages.getString("ViewerToolBar.disReset"));
      resetButton.setIcon(ResourceUtil.getToolBarIcon(ActionIcon.RESET));
      resetButton.addActionListener(e -> eventManager.resetDisplay());
      eventManager.getAction(ActionW.RESET).ifPresent(r -> r.registerActionState(resetButton));
      add(resetButton);
    }
  }

  private DropDownButton buildMouseButton(MouseActions actions, String actionLabel) {
    String action = actions.getAction(actionLabel);
    final DropDownButton button =
        new DropDownButton(actionLabel, buildMouseIcon(actionLabel, action)) {

          @Override
          protected JPopupMenu getPopupMenu() {
            return getPopupMenuButton(this);
          }
        };
    button.setActionCommand(action);
    button.setToolTipText(
        MouseActions.T_RIGHT.equals(actionLabel)
            ? Messages.getString("ViewerToolBar.change_right")
            : Messages.getString("ViewerToolBar.change_middle"));
    return button;
  }

  public DropDownButton getMouseLeft() {
    return mouseLeft;
  }

  private JPopupMenu getLayoutPopupMenuButton(DropDownButton dropDownButton) {
    Optional<ComboItemListener<MigLayoutModel>> layout = eventManager.getAction(ActionW.LAYOUT);
    JPopupMenu popupMouseButtons = new JPopupMenu();
    if (layout.isPresent()) {
      JMenu menu = layout.get().createUnregisteredRadioMenu("layout"); // NON-NLS
      popupMouseButtons.setInvoker(dropDownButton);
      Component[] cps = menu.getMenuComponents();
      // The layouts of the user are the last ones of the list, apart from the built-in ones
      long custom =
          java.util.Arrays.stream(layout.get().getAllItem())
              .filter(MigLayoutModel.class::isInstance)
              .map(MigLayoutModel.class::cast)
              .filter(m -> CustomLayouts.isCustom(m.getId()))
              .count();
      for (int i = 0; i < cps.length; i++) {
        if (custom > 0 && i == cps.length - custom) {
          popupMouseButtons.addSeparator();
        }
        popupMouseButtons.add(cps[i]);
      }
      if (eventManager.getSelectedView2dContainer() != null
          && eventManager.getSelectedView2dContainer().supportsViewportPanes()) {
        popupMouseButtons.addSeparator();
        JMenuItem customLayouts =
            new JMenuItem(Messages.getString("ImageViewerEventManager.custom_layouts"));
        customLayouts.addActionListener(e -> eventManager.openCustomLayouts(dropDownButton, false));
        popupMouseButtons.add(customLayouts);
      }
    }
    // The inner layout of the selected viewport (STACK or tiled grid)
    JMenu viewportMenu =
        eventManager.getViewportLayoutMenu("weasis.toolbar.layout.viewport"); // NON-NLS
    if (viewportMenu != null) {
      popupMouseButtons.addSeparator();
      popupMouseButtons.add(viewportMenu);
    }
    return popupMouseButtons;
  }

  public void removeMouseAction(Feature<?> action) {
    if (action != null) {
      actionsButtons.remove(action);
      String cmd = action.cmd();
      MouseActions actions = eventManager.getMouseActions();
      if (cmd.equals(mouseLeft.getActionCommand())) {
        Feature<?> last = actionsButtons.get(0);
        actions.setAction(MouseActions.T_LEFT, last.cmd());
        changeButtonState(MouseActions.T_LEFT, last.cmd());
      }
    }
  }

  private JPopupMenu getPopupMenuButton(DropDownButton dropButton) {
    String type = dropButton.getType();
    String action = eventManager.getMouseActions().getAction(type);
    JPopupMenu popupMouseButtons = new JPopupMenu(type);
    popupMouseButtons.setInvoker(dropButton);
    ButtonGroup groupButtons = new ButtonGroup();
    synchronized (actionsButtons) {
      for (Feature<?> b : actionsButtons) {
        if (eventManager.isActionEnabled(b)) {
          JRadioButtonMenuItem radio =
              new JRadioButtonMenuItem(b.getTitle(), b.getIcon(), b.cmd().equals(action));
          GuiUtils.applySelectedIconEffect(radio);
          radio.setActionCommand(b.cmd());
          radio.addActionListener(this);
          if (MouseActions.T_LEFT.equals(type)) {
            radio.setAccelerator(KeyStroke.getKeyStroke(b.getKeyCode(), b.getModifier()));
          }
          popupMouseButtons.add(radio);
          groupButtons.add(radio);
        }
      }
    }
    return popupMouseButtons;
  }

  private JPopupMenu getPopupMenuScroll(DropDownButton dropButton) {
    String type = dropButton.getType();
    String action = eventManager.getMouseActions().getAction(type);
    JPopupMenu popupMouseScroll = new JPopupMenu(type);
    popupMouseScroll.setInvoker(dropButton);
    ButtonGroup groupButtons = new ButtonGroup();
    for (Feature<?> actionW : actionsScroll) {
      if (eventManager.isActionEnabled(actionW)) {
        JRadioButtonMenuItem radio =
            new JRadioButtonMenuItem(
                actionW.getTitle(), actionW.getIcon(), actionW.cmd().equals(action));
        GuiUtils.applySelectedIconEffect(radio);
        radio.setActionCommand(actionW.cmd());
        radio.addActionListener(this);
        popupMouseScroll.add(radio);
        groupButtons.add(radio);
      }
    }

    return popupMouseScroll;
  }

  @Override
  public void actionPerformed(ActionEvent e) {
    if (e.getSource() instanceof JRadioButtonMenuItem item
        && item.getParent() instanceof JPopupMenu popupMenu) {
      MouseActions mouseActions = eventManager.getMouseActions();
      mouseActions.setAction(popupMenu.getLabel(), item.getActionCommand());
      ImageViewerPlugin<E> view = eventManager.getSelectedView2dContainer();
      if (view != null) {
        view.setMouseActions(mouseActions);
      }
      if (popupMenu.getInvoker() instanceof DropDownButton) {
        changeButtonState(popupMenu.getLabel(), item.getActionCommand());
      }
    }
  }

  public boolean isCommandActive(String cmd) {
    int active = eventManager.getMouseActions().getActiveButtons();
    return cmd != null && checkButtonCommand(cmd, mouseLeft)
        || (((active & InputEvent.BUTTON2_DOWN_MASK) == InputEvent.BUTTON2_DOWN_MASK)
            && checkButtonCommand(cmd, mouseMiddle))
        || (((active & InputEvent.BUTTON3_DOWN_MASK) == InputEvent.BUTTON3_DOWN_MASK)
            && checkButtonCommand(cmd, mouseRight));
  }

  private static boolean checkButtonCommand(String cmd, JButton button) {
    return button != null && cmd.equals(button.getActionCommand());
  }

  public void changeButtonState(String type, String cmd) {
    DropDownButton button = getDropDownButton(type);
    if (button != null) {
      Icon icon = buildMouseIcon(type, cmd);
      button.setIcon(icon);
      button.setActionCommand(cmd);
    }
  }

  private Icon buildMouseIcon(String type, String cmd) {
    final Icon mouseIcon = getMouseIcon(type);
    Feature<?> action = getAction(actionsButtons, cmd);
    final Icon smallIcon = action == null ? ActionW.NO_ACTION.getIcon() : action.getIcon();

    return getDopButtonIcon(mouseIcon, smallIcon);
  }

  static Icon getDopButtonIcon(Icon bckIcon, Icon smallIcon) {
    return new DropButtonIcon(
        new Icon() {

          @Override
          public void paintIcon(Component c, Graphics g, int x, int y) {
            if (c instanceof AbstractButton model) {
              Icon icon = null;
              if (!model.isEnabled()) {
                icon = UIManager.getLookAndFeel().getDisabledIcon(model, bckIcon);
              }
              if (icon == null) {
                icon = bckIcon;
              }
              icon.paintIcon(c, g, x, y);
              if (smallIcon != null) {
                Icon sIcon = null;
                if (!model.isEnabled()) {
                  sIcon = UIManager.getLookAndFeel().getDisabledIcon(model, smallIcon);
                }
                if (sIcon == null) {
                  sIcon = smallIcon;
                }
                int sx = x + bckIcon.getIconWidth() - sIcon.getIconWidth();
                int sy = y + bckIcon.getIconHeight() - sIcon.getIconHeight();
                sIcon.paintIcon(c, g, sx, sy);
              }
            }
          }

          @Override
          public int getIconWidth() {
            return bckIcon.getIconWidth();
          }

          @Override
          public int getIconHeight() {
            return bckIcon.getIconHeight();
          }
        });
  }

  private DropDownButton buildSynchButton() {
    ComboItemListener<SynchView> synch = eventManager.getAction(ActionW.SYNCH).orElse(null);
    SynchView synchView = SynchView.DEFAULT_STACK;
    synchView.resetSynchData();
    if (synch != null && synch.getSelectedItem() instanceof SynchView sel) {
      synchView = sel;
    }

    final JCheckBoxMenuItem jButtonSynch =
        new JCheckBoxMenuItem(
            Messages.getString("ViewerToolBar.synch_all_views"),
            ResourceUtil.getToolBarIcon(ActionIcon.SYNCH).derive(20, 20),
            false);
    jButtonSynch.setToolTipText(Messages.getString("ViewerToolBar.synch_all_views_tooltip"));
    eventManager.getAction(ActionW.SYNCH_MODE).ifPresent(b -> b.registerActionState(jButtonSynch));

    final DropDownButton button =
        new DropDownButton(ActionW.SYNCH.cmd(), buildSynchIcon(synchView), null) {
          @Override
          protected JPopupMenu getPopupMenu() {
            JPopupMenu menu = new JPopupMenu();

            // The toolbar synch popup mirrors the SELECTED view: checkbox states reflect that
            // view's effective configuration (per-view overrides + shared template) and toggles
            // are applied to that view, exactly like the per-view popup. This keeps the two UIs
            // consistent. If no view is selected, fall back to the global SynchView template.
            ImageViewerPlugin<E> popupContainer = eventManager.getSelectedView2dContainer();
            ViewCanvas<E> selectedView =
                popupContainer != null ? popupContainer.getSelectedViewCanvas() : null;
            ViewSynchData selectedViewSynch =
                (selectedView != null
                        && selectedView.getActionValue(ActionW.SYNCH_LINK.cmd())
                            instanceof ViewSynchData vsd)
                    ? vsd
                    : null;
            ViewportPane<E> selectedPane =
                popupContainer != null ? popupContainer.getSelectedViewportPane() : null;
            boolean tiled = selectedPane != null && selectedPane.isTiled();

            // Tiled viewports are isolated from cross-view synchronization: the global
            // Synchronize toggle has no effect on them.
            jButtonSynch.setEnabled(!tiled);
            menu.add(jButtonSynch);

            // Several views that can play: their loops can go at the same image
            if (eventManager.cineViews(popupContainer).size() > 1) {
              CineClock<ViewCanvas<E>> clock = eventManager.getCineClock();
              JCheckBoxMenuItem linkLoops =
                  new JCheckBoxMenuItem(
                      Messages.getString("Cine.link_frame"),
                      clock.getLink() == CineClock.Link.FRAME);
              linkLoops.setToolTipText(Messages.getString("Cine.link_frame.tooltip"));
              linkLoops.addActionListener(
                  _ ->
                      clock.setLink(
                          linkLoops.isSelected() ? CineClock.Link.FRAME : CineClock.Link.NONE));
              menu.add(linkLoops);
            }
            menu.addSeparator();

            // The series description acts as the title for the per-view sync options below it.
            MediaSeries<E> series = selectedView != null ? selectedView.getSeries() : null;
            if (series != null) {
              menu.add(createSeriesTitle(series.toString()));
            }

            // Build the effective state shown by the checkboxes: start from the selected view's
            // shared template (or the global template if no view is selected), then layer the
            // per-view overrides on top.
            ComboItemListener<SynchView> synchAction =
                eventManager.getAction(ActionW.SYNCH).orElse(null);
            Map<String, Boolean> effective = new HashMap<>();
            if (selectedViewSynch != null) {
              effective.putAll(selectedViewSynch.getActions());
              effective.putAll(selectedViewSynch.getUserActionOverrides());
            } else if (synchAction != null
                && synchAction.getSelectedItem() instanceof SynchView sv) {
              effective.putAll(sv.getSynchData().getActions());
            }

            // Stay-open checkboxes (same behavior as the per-view popup): the user can flip
            // several options without the menu closing.
            List<SynchOptionsCheckBoxGroup.SyncOption> opts =
                popupContainer != null
                    ? popupContainer.getSyncOptions()
                    : SynchOptionsCheckBoxGroup.getSyncOptions();
            new SynchOptionsCheckBoxGroup(opts)
                .addStayOpenItemsTo(
                    menu,
                    effective,
                    (cmd, selected) -> {
                      // Re-resolve the selected view at click time (it may have changed between
                      // popup display and the click).
                      ImageViewerPlugin<E> c = eventManager.getSelectedView2dContainer();
                      ViewCanvas<E> sel = c != null ? c.getSelectedViewCanvas() : null;
                      ViewSynchData sd =
                          (sel != null
                                  && sel.getActionValue(ActionW.SYNCH_LINK.cmd())
                                      instanceof ViewSynchData v)
                              ? v
                              : null;
                      if (sd != null) {
                        // Manual sync mandates Scroll on; ignore an attempt to disable it.
                        if (sd.isManualSynchActivated()
                            && ActionW.SCROLL_SERIES.cmd().equals(cmd)
                            && !selected) {
                          return;
                        }
                        // Persist the choice as a per-view override on the selected view, so
                        // it survives view-selection changes and other refresh paths.
                        sd.setUserActionOverride(cmd, selected);
                        sd.setOriginal(false);
                        sel.getJComponent().repaint();
                      } else {
                        // No selected view: fall back to updating the global template so the
                        // choice still has an effect on future views.
                        ComboItemListener<SynchView> a =
                            eventManager.getAction(ActionW.SYNCH).orElse(null);
                        if (a != null && a.getSelectedItem() instanceof SynchView sv2) {
                          sv2.setActionEnabled(cmd, selected);
                        }
                      }
                    });

            // Lock the Scroll checkbox if the selected view has manual sync active (manual
            // sync is built on top of scroll); the per-view popup applies the same rule.
            if (selectedViewSynch != null && selectedViewSynch.isManualSynchActivated()) {
              for (Component c : menu.getComponents()) {
                if (c instanceof JCheckBoxMenuItem item
                    && ActionW.SCROLL_SERIES.cmd().equals(item.getActionCommand())) {
                  item.setSelected(true);
                  item.setEnabled(false);
                  break;
                }
              }
            }
            menu.setInvoker(this);

            if (selectedViewSynch != null) {
              menu.addSeparator();
              JMenuItem applyToAll;
              if (tiled) {
                // The options of a tiled canvas only propagate to the tiles of its viewport
                applyToAll =
                    new JMenuItem(Messages.getString("ViewerToolBar.synch_apply_to_tiled"));
                applyToAll.addActionListener(e -> applySyncOptionsToTiledSiblings());
              } else {
                applyToAll = new JMenuItem(Messages.common("apply_to_all_views"));
                applyToAll.setIcon(
                    resolveChipSwatch(selectedViewSynch.getFrameOfReferenceUID(), popupContainer));
                applyToAll.addActionListener(e -> applySyncOptionsToOtherViews(selectedViewSynch));
              }
              menu.add(applyToAll);
            }

            menu.addSeparator();
            JMenuItem closeItem = new JMenuItem(Messages.common("close"));
            closeItem.addActionListener(e -> menu.setVisible(false));
            menu.add(closeItem);
            return menu;
          }
        };
    button.setToolTipText(Messages.getString("ViewerToolBar.synch"));
    if (synch != null) {
      synch.registerActionState(button);
    }
    return button;
  }

  /**
   * Title row showing the selected series description. Rendered as a prominent bold label that
   * serves as the heading for the per-view sync options listed below it.
   */
  private static Component createSeriesTitle(String text) {
    JLabel label = new JLabel(text);
    Font base = label.getFont();
    label.setFont(base.deriveFont(Font.BOLD, base.getSize2D() + 1f));
    label.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));
    return label;
  }

  /**
   * Build a small swatch icon coloured with the source view's FoR chip — the same scheme as the
   * per-view popup. Returns {@code null} (no icon) when the UID is missing or the container only
   * holds one distinct FoR (nothing to disambiguate). The color itself is resolved against the
   * global set of FoRs across every open container, so the same UID keeps a stable color in all
   * containers.
   */
  private Icon resolveChipSwatch(String fruid, ImageViewerPlugin<E> container) {
    if (fruid == null || fruid.isBlank() || container == null) {
      return null;
    }
    LinkedHashSet<String> localDistinct = new LinkedHashSet<>();
    for (ViewCanvas<E> v : container.getImagePanels()) {
      if (v.getActionValue(ActionW.SYNCH_LINK.cmd()) instanceof ViewSynchData vsd) {
        String uid = vsd.getFrameOfReferenceUID();
        if (uid != null && !uid.isBlank()) {
          localDistinct.add(uid);
        }
      }
    }
    if (localDistinct.size() < 2) {
      return null;
    }
    LinkedHashSet<String> globalDistinct = new LinkedHashSet<>();
    List<ViewerPlugin<?>> plugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (plugins) {
      for (ViewerPlugin<?> p : plugins) {
        if (p instanceof ImageViewerPlugin<?> ivp) {
          for (ViewCanvas<?> v : ivp.getImagePanels()) {
            if (v.getActionValue(ActionW.SYNCH_LINK.cmd()) instanceof ViewSynchData vsd) {
              String uid = vsd.getFrameOfReferenceUID();
              if (uid != null && !uid.isBlank()) {
                globalDistinct.add(uid);
              }
            }
          }
        }
      }
    }
    int size = GuiUtils.getScaleLength(12);
    return FrameOfReferenceColor.swatch(
        FrameOfReferenceColor.colorFor(fruid, globalDistinct), size);
  }

  /**
   * Copy {@code source}'s effective sync options (shared template + per-view overrides) as explicit
   * overrides on every other synchronized view — both auto-synced and manual-synced. Scope: every
   * open container by default; only the source container when its auto-sync is container-scoped
   * (e.g. the 3D volume viewer). Manual targets keep Scroll forced on (manual sync is built on top
   * of scroll). Views with neither sync mode active are skipped.
   */
  private void applySyncOptionsToOtherViews(ViewSynchData source) {
    if (source == null) {
      return;
    }
    ImageViewerPlugin<E> sourceContainer = eventManager.getSelectedView2dContainer();
    if (sourceContainer == null) {
      return;
    }
    ViewCanvas<E> selectedView = sourceContainer.getSelectedViewCanvas();
    Map<String, Boolean> effective = new HashMap<>(source.getActions());
    effective.putAll(source.getUserActionOverrides());
    List<String> managedCommands =
        SynchOptionsCheckBoxGroup.getAllManagedCommands(sourceContainer.getSyncOptions());

    if (sourceContainer.isAutoSyncContainerScoped()) {
      applyToContainer(sourceContainer, selectedView, effective, managedCommands);
      return;
    }
    List<ViewerPlugin<?>> plugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (plugins) {
      for (ViewerPlugin<?> p : plugins) {
        if (p instanceof ImageViewerPlugin<?> ivp) {
          applyToContainer(ivp, selectedView, effective, managedCommands);
        }
      }
    }
  }

  private static void applyToContainer(
      ImageViewerPlugin<?> container,
      ViewCanvas<?> selectedView,
      Map<String, Boolean> effective,
      List<String> managedCommands) {
    // Tiled viewports are isolated from cross-view synchronization: their canvases are excluded
    for (ViewCanvas<?> v : container.getSynchableImagePanels()) {
      if (v == selectedView
          || !(v.getActionValue(ActionW.SYNCH_LINK.cmd()) instanceof ViewSynchData target)) {
        continue;
      }
      // Apply overrides even when the target's sync is currently OFF — the values are stored on
      // the per-view SynchData and become effective the moment sync is re-enabled.
      target.setOriginal(false);
      for (String cmd : managedCommands) {
        if (target.isManualSynchActivated() && ActionW.SCROLL_SERIES.cmd().equals(cmd)) {
          target.setUserActionOverride(cmd, true);
          continue;
        }
        target.setUserActionOverride(cmd, Boolean.TRUE.equals(effective.get(cmd)));
      }
      v.updateSynchState();
    }
  }

  /**
   * Copy the selected tiled canvas's effective sync options as per-view overrides on the other
   * canvases of the same {@link ViewportPane}. Tiled viewports never propagate their options
   * outside their own pane.
   */
  private void applySyncOptionsToTiledSiblings() {
    ImageViewerPlugin<E> container = eventManager.getSelectedView2dContainer();
    ViewportPane<E> pane = container != null ? container.getSelectedViewportPane() : null;
    ViewCanvas<E> selectedView = container != null ? container.getSelectedViewCanvas() : null;
    if (pane == null
        || !pane.isTiled()
        || selectedView == null
        || !(selectedView.getActionValue(ActionW.SYNCH_LINK.cmd())
            instanceof ViewSynchData source)) {
      return;
    }
    Map<String, Boolean> effective = new HashMap<>(source.getActions());
    effective.putAll(source.getUserActionOverrides());
    List<String> managedCommands =
        SynchOptionsCheckBoxGroup.getAllManagedCommands(container.getSyncOptions());
    for (ViewCanvas<E> v : pane.getAllViewCanvases()) {
      if (v == selectedView
          || !(v.getActionValue(ActionW.SYNCH_LINK.cmd()) instanceof ViewSynchData target)) {
        continue;
      }
      target.setOriginal(false);
      for (String cmd : managedCommands) {
        target.setUserActionOverride(cmd, Boolean.TRUE.equals(effective.get(cmd)));
      }
      v.updateSynchState();
    }
  }

  private static Icon buildSynchIcon(SynchView synch) {
    final Icon mouseIcon = ResourceUtil.getToolBarIcon(ActionIcon.SYNCH_LARGE);
    final FlatSVGIcon smallIcon =
        GuiUtils.getDerivedIcon(
            synch.getIcon(), new ColorFilter().add(new Color(0x6E6E6E), new Color(0x389FD6)));
    return new DropButtonIcon(
        new Icon() {

          @Override
          public void paintIcon(Component c, Graphics g, int x, int y) {
            if (c instanceof AbstractButton model) {
              Icon icon = null;
              if (!model.isEnabled()) {
                icon = UIManager.getLookAndFeel().getDisabledIcon(model, mouseIcon);
              }
              if (icon == null) {
                icon = mouseIcon;
              }
              Icon sIcon = null;
              if (!model.isEnabled()) {
                sIcon = UIManager.getLookAndFeel().getDisabledIcon(model, smallIcon);
              }
              if (sIcon == null) {
                sIcon = smallIcon;
              }
              int x2 = x + mouseIcon.getIconWidth() / 2 - sIcon.getIconWidth() / 2;
              int y2 = y + mouseIcon.getIconHeight() / 2 - sIcon.getIconHeight() / 2;
              sIcon.paintIcon(c, g, x2, y2);
              icon.paintIcon(c, g, x, y);
            }
          }

          @Override
          public int getIconWidth() {
            return mouseIcon.getIconWidth();
          }

          @Override
          public int getIconHeight() {
            return mouseIcon.getIconHeight();
          }
        });
  }

  public DropDownButton getDropDownButton(String type) {
    if (MouseActions.T_LEFT.equals(type)) {
      return mouseLeft;
    } else if (MouseActions.T_RIGHT.equals(type)) {
      return mouseRight;
    } else if (MouseActions.T_MIDDLE.equals(type)) {
      return mouseMiddle;
    } else if (MouseActions.T_WHEEL.equals(type)) {
      return mouseWheel;
    }
    return null;
  }

  public Feature<?> getToolBarAction(String command) {
    return getAction(actionsButtons, command);
  }

  public Feature<?> getAction(List<Feature<?>> buttons, String command) {
    if (buttons != null) {
      synchronized (buttons) { // NOSONAR lock object is the list for iterating its elements safely
        for (Feature<?> a : buttons) {
          if (a.cmd().equals(command)) {
            return a;
          }
        }
      }
    }
    return null;
  }

  private static FlatSVGIcon getMouseIcon(String type) {
    if (MouseActions.T_LEFT.equals(type)) {
      return MouseLeftIcon;
    } else if (MouseActions.T_RIGHT.equals(type)) {
      return MouseRightIcon;
    } else if (MouseActions.T_MIDDLE.equals(type)) {
      return MouseMiddleIcon;
    } else if (MouseActions.T_WHEEL.equals(type)) {
      return MouseWheelIcon;
    }
    return MouseLeftIcon;
  }

  public static Feature<?> getNextCommand(List<Feature<?>> buttons, String command) {
    if (buttons != null && !buttons.isEmpty()) {
      int index = 0;
      synchronized (buttons) { // NOSONAR lock object is the list for iterating its elements safely
        for (int i = 0; i < buttons.size(); i++) {
          Feature<?> b = buttons.get(i);
          if (b.cmd().equals(command)) {
            index = (i == buttons.size() - 1) ? 0 : i + 1;
            break;
          }
        }
        return buttons.get(index);
      }
    }
    return null;
  }
}
