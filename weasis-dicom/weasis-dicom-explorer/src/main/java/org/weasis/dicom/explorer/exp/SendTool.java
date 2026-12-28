/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.swing.ButtonGroup;
import javax.swing.JMenu;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.Timer;
import org.weasis.core.api.event.EventBus;
import org.weasis.core.api.event.EventFilter;
import org.weasis.core.api.event.Subscription;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.util.EmbeddedWizardPanel;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.ShortcutManager;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.docking.SidePanel;
import org.weasis.core.ui.event.GraphicEventBridge;
import org.weasis.dicom.codec.DicomSpecialElement;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.ExplorerSettings;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.TransferKind;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.StorageNodes;

/**
 * The export to the network: the pages of the export plugins whose destination is a network node,
 * the DICOM send page among them. Offered only when a plugin contributes such a page.
 */
public class SendTool extends ExportHostTool {

  public static final String ID = "send"; // NON-NLS

  private static final int SETTLE_MS = 400;
  private static final int MAX_BADGE = 99;

  private final Timer settle = new Timer(SETTLE_MS, _ -> refreshCount());
  private int newCount;

  public SendTool(DicomModel model) {
    super(
        ID,
        Messages.common("send"),
        34,
        ResourceUtil.getIcon(ActionIcon.SEND),
        0.6,
        Messages.common("send"),
        "share-export/dicom-export/#send", // NON-NLS
        model,
        TransferKind.NETWORK);
    settle.setRepeats(false);
    watchNewObjects(model);
    ShortcutManager.getInstance()
        .applicationActions()
        .on(ShortcutManager.ID_SEND_NEW_OBJECTS, () -> NewObjectsSend.run(getModel()));
  }

  // What can make an object new or stored: a load, a key object changed, a graphic drawn, a send
  private void watchNewObjects(DicomModel model) {
    model.addPropertyChangeListener(
        evt -> {
          if (evt instanceof ObservableEvent event) {
            if (event.getActionCommand() == ObservableEvent.BasicAction.UPDATE
                && event.getNewValue() instanceof DicomSpecialElement element) {
              NewObjects.modified(model, element);
            }
            settle.restart();
          }
        });
    NewObjects.addListener(settle::restart);
    EventBus.global()
        .subscribe(
            new EventFilter(
                List.of(
                    GraphicEventBridge.ADDED,
                    GraphicEventBridge.REMOVED,
                    GraphicEventBridge.CHANGED,
                    GraphicEventBridge.COMPLETED),
                Map.of()),
            Subscription.Delivery.EDT,
            "send-new-objects", // NON-NLS
            _ -> settle.restart());
  }

  private void refreshCount() {
    int count = NewObjectsSend.currentCount(getModel());
    if (count == newCount) {
      return;
    }
    newCount = count;
    SidePanel side = GuiUtils.getUICore().getSidePanel(getRole());
    if (side != null) {
      side.updateStripe();
    }
    NewObjects.fireChanged();
  }

  /** The number of new objects of the current patient, while there are some. */
  @Override
  public String getStripeBadge() {
    if (newCount <= 0) {
      return null;
    }
    return newCount > MAX_BADGE ? MAX_BADGE + "+" : String.valueOf(newCount);
  }

  @Override
  public String getStripeBadgeTip() {
    return newCount > 0 ? Messages.format("NewObjects.not_sent", newCount) : null;
  }

  /** The default destination of a send, which lets Send new objects store without the tool. */
  @Override
  public void populateSlotMenu(JPopupMenu menu) {
    JMenu destinations = new JMenu(Messages.getString("NewObjects.default_node"));
    boolean locked = Settings.isLocked(ExplorerSettings.SEND_DEFAULT_NODE);
    AbstractDicomNode current = StorageNodes.defaultNode().orElse(null);
    ButtonGroup group = new ButtonGroup();
    addDestination(
        destinations, group, Messages.getString("NewObjects.no_default"), "", current == null);
    for (AbstractDicomNode node : StorageNodes.list()) {
      addDestination(
          destinations,
          group,
          node.getDisplayName(),
          node.getId(),
          node == current || current != null && Objects.equals(node.getId(), current.getId()));
    }
    destinations.setEnabled(!locked);
    if (locked) {
      destinations.setToolTipText(Origin.lockedName());
    }
    menu.add(destinations);
  }

  private static void addDestination(
      JMenu menu, ButtonGroup group, String name, String id, boolean selected) {
    JRadioButtonMenuItem item = new JRadioButtonMenuItem(name, selected);
    item.addActionListener(_ -> Settings.set(ExplorerSettings.SEND_DEFAULT_NODE, id));
    group.add(item);
    menu.add(item);
  }

  @Override
  public boolean isOffered() {
    return isAllowed() && !factories(TransferKind.NETWORK).isEmpty();
  }

  /** Opens the send tool, on the page of that title when given. */
  public static EmbeddedWizardPanel open(String pageTitle) {
    return open(ID, pageTitle);
  }
}
