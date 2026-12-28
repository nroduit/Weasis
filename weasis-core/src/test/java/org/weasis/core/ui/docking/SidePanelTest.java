/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.docking;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSplitPane;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import org.junit.jupiter.api.Test;
import org.weasis.core.Messages;
import org.weasis.core.ui.docking.ShellState.ShellSide;
import org.weasis.core.ui.docking.SidePanel.Role;
import org.weasis.core.ui.docking.SidePanel.Side;
import org.weasis.core.ui.docking.ws.WorkspaceManager;

class SidePanelTest {

  /** The shell is driven from the EDT, as the viewers do through the GUI executor. */
  private static void edt(Runnable action) throws Exception {
    SwingUtilities.invokeAndWait(action);
  }

  private static void flush() throws Exception {
    edt(() -> {});
  }

  private static List<String> buttonIds(SidePanel panel) {
    return Arrays.stream(panel.getStripe().getComponents())
        .filter(JToggleButton.class::isInstance)
        .map(c -> ((JToggleButton) c).getName())
        .toList();
  }

  private static Optional<JToggleButton> button(SidePanel panel, String id) {
    return Arrays.stream(panel.getStripe().getComponents())
        .filter(JToggleButton.class::isInstance)
        .map(JToggleButton.class::cast)
        .filter(b -> id.equals(b.getName()))
        .findFirst();
  }

  @Test
  void theExplorerSideOpensItsFirstToolAndTheToolsSideWaitsForAClick() throws Exception {
    SidePanel explorer = new SidePanel(Role.EXPLORER, Side.LEFT);
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    edt(() -> explorer.show(new FakeTool("file-explorer", 10)));
    edt(() -> explorer.show(new FakeTool("dicom-explorer", 20)));
    edt(() -> tools.show(new FakeTool("display", 10)));
    flush();
    assertAll(
        () -> assertEquals(Optional.of("file-explorer"), explorer.toolIn(Slot.TOP)),
        () -> assertEquals(Optional.empty(), explorer.toolIn(Slot.BOTTOM)),
        () -> assertEquals(Optional.empty(), tools.toolIn(Slot.TOP)),
        () -> assertEquals(List.of("file-explorer", "dicom-explorer"), buttonIds(explorer)),
        () -> assertTrue(button(explorer, "file-explorer").orElseThrow().isSelected()));
  }

  @Test
  void aToolWithTheSameIdIsSwappedInPlaceAndTheStripeKeepsItsButton() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    FakeTool display2d = new FakeTool("display", 10);
    FakeTool image = new FakeTool("image", 20);
    edt(() -> tools.show(display2d));
    edt(() -> tools.show(image));
    edt(() -> tools.open("display", Slot.TOP));
    flush();
    JToggleButton before = button(tools, "display").orElseThrow();
    Component shownBefore = tools.getComponent(0);

    // a viewer switch: the 2D tools close and the 3D tools show in one event, same ids
    FakeTool display3d = new FakeTool("display", 10);
    FakeTool volume = new FakeTool("volume", 20);
    edt(
        () -> {
          tools.hide(display2d);
          tools.hide(image);
          tools.show(display3d);
          tools.show(volume);
        });
    flush();

    assertAll(
        () -> assertEquals(Optional.of("display"), tools.toolIn(Slot.TOP)),
        () -> assertSame(before, button(tools, "display").orElseThrow(), "button kept"),
        () -> assertSame(shownBefore, tools.getComponent(0), "slot host kept"),
        () ->
            assertTrue(
                SwingUtilities.isDescendingFrom(display3d.getToolComponent(), shownBefore),
                "content swapped in place"),
        () -> assertEquals(List.of("display", "volume"), buttonIds(tools)));
  }

  @Test
  void aDetailToolOpensAtTheBottomAndTheSideStateReportsBothSlots() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    edt(() -> tools.show(new FakeTool("display", 10)));
    edt(() -> tools.show(new FakeTool("segmentation", 30, Slot.BOTTOM)));
    edt(() -> tools.open("display", Slot.TOP));
    flush();
    edt(() -> button(tools, "segmentation").orElseThrow().doClick());
    flush();
    ShellSide state = tools.captureState();
    assertAll(
        () -> assertEquals(Optional.of("segmentation"), tools.toolIn(Slot.BOTTOM)),
        () -> assertEquals(Arrays.asList("display", "segmentation"), state.slots()),
        () -> assertFalse(state.collapsed()),
        () -> assertTrue(state.width() > 0),
        () ->
            assertTrue(
                button(tools, "segmentation").orElseThrow().getToolTipText().contains("bottom")));
  }

  @Test
  void clickingAShownToolCollapsesItsSlotAndTheMemoryBringsItBack() throws Exception {
    SidePanel explorer = new SidePanel(Role.EXPLORER, Side.LEFT);
    FakeTool dicom = new FakeTool("dicom-explorer", 10);
    edt(() -> explorer.show(dicom));
    flush();
    edt(() -> button(explorer, "dicom-explorer").orElseThrow().doClick());
    flush();
    boolean collapsed = explorer.isCollapsed();
    edt(() -> explorer.expand());
    flush();
    assertAll(
        () -> assertTrue(collapsed),
        () -> assertEquals(Arrays.asList("dicom-explorer", null), explorer.captureState().slots()),
        () -> assertFalse(explorer.isCollapsed()),
        () -> assertEquals(Optional.of("dicom-explorer"), explorer.toolIn(Slot.TOP)));
  }

  @Test
  void aToolIsToggledOrRevealedByItsIdAsByItsButton() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    edt(() -> tools.show(new FakeTool("segmentation", 30, Slot.BOTTOM)));
    flush();
    edt(() -> assertTrue(tools.toggleByUser("segmentation")));
    flush();
    assertTrue(button(tools, "segmentation").orElseThrow().isSelected());
    edt(() -> assertTrue(tools.revealByUser("segmentation")));
    flush();
    assertTrue(button(tools, "segmentation").orElseThrow().isSelected(), "left as it is");
    edt(() -> tools.toggleByUser("segmentation"));
    flush();
    assertFalse(button(tools, "segmentation").orElseThrow().isSelected());
    edt(() -> tools.revealByUser("segmentation"));
    flush();
    assertTrue(button(tools, "segmentation").orElseThrow().isSelected(), "shown again");
    edt(() -> assertFalse(tools.toggleByUser("absent")));
  }

  @Test
  void applyingAStateFillsTheSlotsAndSkipsTheIdsTheSideDoesNotOffer() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    edt(() -> tools.show(new FakeTool("display", 10)));
    edt(() -> tools.show(new FakeTool("measure", 30)));
    flush();
    List<String> skipped =
        tools.applyState(new ShellSide(Arrays.asList("measure", "nope"), 333, 0.4, false));
    flush();
    List<String> cleared =
        tools.applyState(new ShellSide(Arrays.asList("display", null), 0, 0, true));
    flush();
    assertAll(
        () -> assertEquals(List.of("nope"), skipped),
        () -> assertEquals(List.of(), cleared),
        () -> assertEquals(333, tools.getContentWidth()),
        () -> assertEquals(0.4, tools.getRatio(), 1e-9),
        () -> assertEquals(Optional.of("display"), tools.toolIn(Slot.TOP)),
        () -> assertEquals(Optional.empty(), tools.toolIn(Slot.BOTTOM)),
        () -> assertTrue(tools.isCollapsed()));
  }

  @Test
  void aBottomToolWithAShareOfItsOwnOpensAtItAndKeepsTheRatioSetForIt() throws Exception {
    SidePanel explorer = new SidePanel(Role.EXPLORER, Side.LEFT);
    edt(() -> explorer.show(new FakeTool("dicom-explorer", 10)));
    edt(() -> explorer.show(new FakeTool("share-import", 30, Slot.BOTTOM, 0.25)));
    edt(() -> explorer.show(new FakeTool("share-retrieve", 31, Slot.BOTTOM, 0.65)));
    edt(() -> explorer.open("share-import", Slot.BOTTOM));
    flush();
    double importRatio = explorer.getRatio();
    edt(() -> explorer.setRatio(0.5));
    flush();
    edt(() -> explorer.open("share-retrieve", Slot.BOTTOM));
    flush();
    double retrieveRatio = explorer.getRatio();
    edt(() -> explorer.open("share-import", Slot.BOTTOM));
    flush();
    double importAgain = explorer.getRatio();
    edt(() -> explorer.clear(Slot.BOTTOM));
    flush();
    double sideRatio = explorer.getRatio();
    assertAll(
        () -> assertEquals(0.75, importRatio, 1e-9, "opens at its share"),
        () -> assertEquals(0.35, retrieveRatio, 1e-9, "another tool, another share"),
        () -> assertEquals(0.5, importAgain, 1e-9, "the ratio set for it is kept"),
        () -> assertNotEquals(0.5, sideRatio, 1e-9, "the side ratio is not touched"));
  }

  @Test
  void aToolOpenedByTheUserWidensTheSideWhileShownWithoutChangingTheWidthOfTheUser()
      throws Exception {
    SidePanel explorer = new SidePanel(Role.EXPLORER, Side.LEFT);
    edt(() -> explorer.show(new FakeTool("dicom-explorer", 10)));
    edt(() -> explorer.show(new FakeTool("fit-import", 30, Slot.BOTTOM).widthToFit(420)));
    edt(() -> explorer.show(new FakeTool("fit-export", 31, Slot.BOTTOM).widthToFit(380)));
    edt(() -> explorer.show(new FakeTool("fit-narrow", 32, Slot.BOTTOM).widthToFit(150)));
    edt(() -> explorer.setContentWidth(260));
    flush();
    edt(() -> button(explorer, "fit-import").orElseThrow().doClick());
    flush();
    int widened = explorer.getContentWidth();
    int recorded = explorer.captureState().width();
    edt(() -> button(explorer, "fit-export").orElseThrow().doClick());
    flush();
    int switched = explorer.getContentWidth();
    edt(() -> button(explorer, "fit-narrow").orElseThrow().doClick());
    flush();
    int narrow = explorer.getContentWidth();
    edt(() -> button(explorer, "fit-import").orElseThrow().doClick());
    flush();
    edt(() -> button(explorer, "fit-import").orElseThrow().doClick());
    flush();
    int closed = explorer.getContentWidth();
    edt(() -> explorer.open("fit-import", Slot.BOTTOM));
    flush();
    int applied = explorer.getContentWidth();
    assertAll(
        () -> assertEquals(420, widened, "widened for the tool"),
        () -> assertEquals(260, recorded, "a session keeps the width of the user"),
        () -> assertEquals(380, switched, "another tool, its own width"),
        () -> assertEquals(260, narrow, "a narrower tool gets the width of the user back"),
        () -> assertEquals(260, closed, "closing the tool restores the width of the user"),
        () -> assertEquals(260, applied, "an open that is not the user's does not widen"));
  }

  /**
   * The canvas fullscreen collapses the tools side while the window grows to its monitor: the
   * divider set at the old width must not leave the grown space to the empty side.
   */
  @Test
  void aCollapsedTrailingSideGetsNoWidthWhenItsSplitGrowsAfterTheCollapse() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JPanel(), tools);
    split.setResizeWeight(1.0);
    edt(
        () -> {
          split.setSize(1000, 600);
          tools.attachTo(split);
          tools.show(new FakeTool("display", 10));
          tools.setContentWidth(300);
          tools.open("display", Slot.TOP);
        });
    flush();
    edt(split::doLayout);
    int shown = tools.getWidth();
    edt(tools::collapse);
    flush();
    // the window resize of the fullscreen arrives after the collapse
    edt(
        () -> {
          split.setSize(1400, 600);
          split.doLayout();
        });
    flush();
    edt(split::doLayout);
    int collapsed = tools.getWidth();
    // the way back: the side expands, then the window shrinks to its previous bounds
    edt(tools::expand);
    flush();
    edt(
        () -> {
          split.setSize(1000, 600);
          split.doLayout();
        });
    flush();
    edt(split::doLayout);
    assertAll(
        () -> assertTrue(Math.abs(shown - 300) <= 1, "the width of the user while shown"),
        () -> assertEquals(0, collapsed, "no empty space for the collapsed side"),
        () -> assertEquals(shown, tools.getWidth(), "the width of the user on the way back"),
        () -> assertEquals(300, tools.getContentWidth(), "the width of the user is kept"));
  }

  /**
   * At a fractional display scale the look and feel paints a divider larger than the size the split
   * pane tells: the side must not lose the difference at each layout.
   */
  @Test
  void aTrailingSideKeepsItsWidthWithADividerScaledByTheLookAndFeel() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JPanel(), tools);
    split.setResizeWeight(1.0);
    edt(
        () -> {
          split.setBorder(null);
          split.setDividerSize(6);
          ((BasicSplitPaneUI) split.getUI()).getDivider().setDividerSize(9);
          split.setSize(1000, 600);
          tools.attachTo(split);
          tools.show(new FakeTool("display", 10));
          tools.setContentWidth(300);
          tools.open("display", Slot.TOP);
        });
    flush();
    for (int i = 1; i <= 4; i++) {
      int width = 1000 + i * 10;
      edt(split::doLayout);
      edt(
          () -> {
            split.setSize(width, 600);
            split.doLayout();
            tools.collapse();
            tools.expand();
          });
      flush();
      edt(split::doLayout);
    }
    assertAll(
        () -> assertEquals(300, tools.getWidth(), "the width on screen"),
        () -> assertEquals(300, tools.getContentWidth(), "the width of the user"));
  }

  @Test
  void aWidthSetWhileWidenedBecomesTheWidthOfTheUser() throws Exception {
    SidePanel explorer = new SidePanel(Role.EXPLORER, Side.LEFT);
    edt(() -> explorer.show(new FakeTool("dicom-explorer", 10)));
    edt(() -> explorer.show(new FakeTool("fit-send", 30, Slot.BOTTOM).widthToFit(400)));
    edt(() -> explorer.setContentWidth(240));
    edt(() -> explorer.openByUser("fit-send", Slot.BOTTOM));
    flush();
    int widened = explorer.getContentWidth();
    edt(() -> explorer.setContentWidth(500));
    edt(() -> explorer.clear(Slot.BOTTOM));
    flush();
    assertAll(
        () -> assertEquals(400, widened),
        () -> assertEquals(500, explorer.getContentWidth()),
        () -> assertEquals(500, explorer.captureState().width()));
  }

  @Test
  void anActionButtonSitsAmongTheToolsByPositionAndRunsWithoutTouchingTheSlots() throws Exception {
    SidePanel explorer = new SidePanel(Role.EXPLORER, Side.LEFT);
    int[] runs = {0};
    edt(() -> explorer.show(new FakeTool("dicom-explorer", 10)));
    edt(() -> explorer.show(new FakeTool("act-import", 30, Slot.BOTTOM)));
    edt(() -> explorer.show(new FakeTool("act-retrieve", 31, Slot.BOTTOM)));
    edt(() -> explorer.addAction(new StripeAction("act-disc", 30, null, "Disc", () -> runs[0]++)));
    flush();
    List<String> order = stripeIds(explorer);
    ShellSide before = explorer.captureState();
    edt(
        () ->
            Arrays.stream(explorer.getStripe().getComponents())
                .filter(c -> "act-disc".equals(c.getName()))
                .map(javax.swing.AbstractButton.class::cast)
                .findFirst()
                .orElseThrow()
                .doClick());
    flush();
    ShellSide after = explorer.captureState();
    edt(() -> explorer.removeAction("act-disc"));
    flush();
    assertAll(
        () ->
            assertEquals(
                List.of("dicom-explorer", "act-import", "act-disc", "act-retrieve"), order),
        () -> assertEquals(1, runs[0]),
        () -> assertEquals(before.slots(), after.slots(), "an action opens no slot"),
        () ->
            assertEquals(
                List.of("dicom-explorer", "act-import", "act-retrieve"), stripeIds(explorer)),
        () -> assertEquals(List.of(), explorer.actionIds()));
  }

  private static List<String> stripeIds(SidePanel panel) {
    return Arrays.stream(panel.getStripe().getComponents())
        .filter(javax.swing.AbstractButton.class::isInstance)
        .map(Component::getName)
        .filter(name -> !"stripe-more".equals(name)) // the overflow button, not a tool or action
        .toList();
  }

  @Test
  void aToolMovedToTheOtherSlotLeavesTheFirstOne() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    edt(() -> tools.show(new FakeTool("display", 10)));
    edt(() -> tools.open("display", Slot.TOP));
    flush();
    edt(() -> tools.open("display", Slot.BOTTOM));
    flush();
    assertAll(
        () -> assertEquals(Optional.empty(), tools.toolIn(Slot.TOP)),
        () -> assertEquals(Optional.of("display"), tools.toolIn(Slot.BOTTOM)),
        () -> assertFalse(tools.open("nope", Slot.TOP)));
  }

  @Test
  void aToolOpensAsACentralViewAndComesBackToItsSlot() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    WorkspaceManager manager = new WorkspaceManager(null);
    tools.setWorkspace(() -> manager);
    FakeTool display = new FakeTool("display", 10);
    edt(() -> tools.show(display));
    edt(() -> tools.open("display", Slot.TOP));
    flush();
    assertEquals(Optional.of("display"), tools.toolIn(Slot.TOP));

    edt(() -> assertTrue(tools.openAsView("display")));
    flush();
    assertAll(
        () -> assertEquals(Optional.empty(), tools.toolIn(Slot.TOP), "the slot emptied"),
        () -> assertTrue(tools.isView("display")),
        () -> assertEquals(List.of("display"), tools.captureState().views()),
        () ->
            assertEquals(
                List.of("tool:display"), manager.getViews().stream().map(v -> v.viewId()).toList()),
        () -> assertEquals("tool", manager.getViews().getFirst().typeId()),
        () ->
            assertFalse(
                button(tools, "display").orElseThrow().isSelected(),
                "not pressed: not on the side"),
        () ->
            assertEquals(
                Boolean.TRUE,
                button(tools, "display").orElseThrow().getClientProperty("weasis.stripe.asTab"),
                "marked as a tab"),
        () -> assertFalse(tools.openAsView("nope")));

    edt(() -> assertTrue(tools.returnFromView("display")));
    flush();
    assertAll(
        () -> assertEquals(Optional.of("display"), tools.toolIn(Slot.TOP), "back in its slot"),
        () -> assertFalse(tools.isView("display")),
        () -> assertTrue(manager.getViews().isEmpty()),
        () -> assertEquals(List.of(), tools.captureState().views()));

    // a state that names the view opens it again, and a slot entry brings it back
    edt(
        () ->
            tools.applyState(
                new ShellSide(Arrays.asList(null, null), 0, 0, false, List.of("display"))));
    flush();
    assertTrue(tools.isView("display"));
    edt(() -> tools.applyState(new ShellSide(Arrays.asList("display", null), 0, 0, false)));
    flush();
    assertAll(
        () -> assertFalse(tools.isView("display")),
        () -> assertEquals(Optional.of("display"), tools.toolIn(Slot.TOP)),
        () -> assertTrue(manager.getViews().isEmpty()));
  }

  @Test
  void aClosedTabLeavesTheToolOffTheSideUntilItsButtonOpensItWhereItWas() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    WorkspaceManager manager = new WorkspaceManager(null);
    tools.setWorkspace(() -> manager);
    FakeTool display = new FakeTool("display", 10);
    edt(() -> tools.show(display));
    edt(() -> tools.open("display", Slot.BOTTOM));
    edt(() -> tools.openAsView("display"));
    flush();

    edt(() -> manager.getViews().getFirst().requestClose());
    flush();
    assertAll(
        () -> assertFalse(tools.isView("display")),
        () -> assertTrue(manager.getViews().isEmpty()),
        () -> assertEquals(Optional.empty(), tools.toolIn(Slot.BOTTOM), "not back by itself"),
        () -> assertFalse(button(tools, "display").orElseThrow().isSelected()),
        () ->
            assertEquals(
                Boolean.FALSE,
                button(tools, "display").orElseThrow().getClientProperty("weasis.stripe.asTab")));

    edt(() -> button(tools, "display").orElseThrow().doClick());
    flush();
    assertEquals(Optional.of("display"), tools.toolIn(Slot.BOTTOM), "opened in the slot it left");
  }

  @Test
  void aToolReturnsFromItsTabToTheSlotItLeft() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    WorkspaceManager manager = new WorkspaceManager(null);
    tools.setWorkspace(() -> manager);
    FakeTool display = new FakeTool("display", 10);
    edt(() -> tools.show(display));
    edt(() -> tools.open("display", Slot.BOTTOM));
    edt(() -> tools.openAsView("display"));
    flush();
    edt(() -> assertTrue(tools.returnFromView("display")));
    flush();
    assertEquals(Optional.of("display"), tools.toolIn(Slot.BOTTOM));
  }

  @Test
  void focusingACollapsedSideShowsItsToolsFirst() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    FakeTool display = new FakeTool("display", 10);
    edt(() -> tools.show(display));
    edt(() -> tools.open("display", Slot.TOP));
    flush();
    edt(tools::collapse);
    flush();
    assertTrue(tools.isCollapsed());

    edt(() -> assertTrue(tools.focusContent()));
    flush();
    assertAll(
        () -> assertFalse(tools.isCollapsed(), "shown again"),
        () -> assertEquals(Optional.of("display"), tools.toolIn(Slot.TOP)),
        () -> assertFalse(new SidePanel(Role.EXPLORER, Side.LEFT).focusContent(), "no tool"));
  }

  @Test
  void focusingAnEmptySideOpensItsFirstTool() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    FakeTool display = new FakeTool("display", 10);
    edt(() -> tools.show(display));
    edt(() -> tools.clear(Slot.TOP));
    flush();
    edt(() -> assertTrue(tools.focusContent()));
    flush();
    assertEquals(Optional.of("display"), tools.toolIn(Slot.TOP));
  }

  @Test
  void aShortStripeHidesItsTrailingButtonsBehindAnOverflowButton() throws Exception {
    SidePanel explorer = new SidePanel(Role.EXPLORER, Side.LEFT);
    for (int i = 0; i < 8; i++) {
      FakeTool tool = new FakeTool("tool" + i, 10 + i);
      edt(() -> explorer.show(tool));
    }
    flush();
    javax.swing.JPanel stripe = explorer.getStripe();
    int full = stripe.getPreferredSize().height;
    edt(
        () -> {
          stripe.setSize(60, full / 2);
          stripe.doLayout();
        });
    assertAll(
        () -> assertFalse(button(explorer, "tool7").orElseThrow().isVisible(), "clipped"),
        () -> assertTrue(button(explorer, "tool0").orElseThrow().isVisible()),
        () -> assertTrue(overflow(stripe).isVisible(), "the overflow button shows"));

    edt(
        () -> {
          stripe.setSize(60, full + 200);
          stripe.doLayout();
        });
    assertAll(
        () -> assertTrue(button(explorer, "tool7").orElseThrow().isVisible(), "back"),
        () -> assertFalse(overflow(stripe).isVisible()));
  }

  private static java.awt.Component overflow(javax.swing.JPanel stripe) {
    return Arrays.stream(stripe.getComponents())
        .filter(c -> "stripe-more".equals(c.getName()))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void aToolTabOutlivesAViewerWithoutTheToolAndRefillsWithTheNextOne() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    WorkspaceManager manager = new WorkspaceManager(null);
    tools.setWorkspace(() -> manager);
    FakeTool image2d = new FakeTool("image", 10);
    edt(() -> tools.show(image2d));
    edt(() -> tools.openAsView("image"));
    flush();
    ToolView view = (ToolView) manager.getViews().getFirst();
    assertTrue(view.isAvailable());

    // a viewer without the tool is selected: the tab stays, as a placeholder
    edt(() -> tools.hide(image2d));
    flush();
    assertAll(
        () -> assertTrue(manager.isShowing(view), "the tab stays where the user put it"),
        () -> assertFalse(view.isAvailable(), "placeholder"),
        () -> assertTrue(view.isTabDimmed()),
        () -> assertEquals(List.of("image"), tools.captureState().views(), "still in the layout"));

    // a viewer offering a tool with the same id: the same tab shows it
    FakeTool imageOther = new FakeTool("image", 10);
    edt(() -> tools.show(imageOther));
    flush();
    assertAll(
        () -> assertTrue(manager.isShowing(view)),
        () -> assertTrue(view.isAvailable()),
        () -> assertEquals(Optional.of(imageOther), view.tool(), "swapped in place"),
        () -> assertEquals(1, manager.getViews().size(), "no second tab"),
        () -> assertEquals(Optional.empty(), tools.toolIn(Slot.TOP), "not in a slot"));

    // only the user closes it
    edt(view::requestClose);
    flush();
    assertTrue(manager.getViews().isEmpty());
  }

  @Test
  void aRestoredToolTabOfAnAbsentToolIsAPlaceholderWithItsTitle() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    WorkspaceManager manager = new WorkspaceManager(null);
    tools.setWorkspace(() -> manager);
    ToolView view = tools.viewForRestore("volume", "Volume Tools").orElseThrow();
    assertAll(
        () -> assertFalse(view.isAvailable()),
        () -> assertEquals("Volume Tools", view.tabTitle()),
        () -> assertTrue(tools.isView("volume")),
        () -> assertTrue(tools.viewForRestore("other").isEmpty(), "no title, nothing to restore"));
    FakeTool volume = new FakeTool("volume", 10);
    edt(() -> tools.show(volume));
    flush();
    assertTrue(view.isAvailable(), "filled when a viewer offers it");
  }

  @Test
  void aProfileKeepsAToolTabWhereASessionPutsItBackInItsSlot() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    WorkspaceManager manager = new WorkspaceManager(null);
    tools.setWorkspace(() -> manager);
    FakeTool image = new FakeTool("image", 10);
    edt(() -> tools.show(image));
    edt(() -> tools.openAsView("image"));
    flush();
    ShellSide profile = new ShellSide(Arrays.asList("image", null), 0, 0, false);

    edt(() -> tools.applyState(profile, true));
    flush();
    assertAll(
        () -> assertTrue(tools.isView("image"), "the profile leaves the tab of the user"),
        () -> assertEquals(Optional.empty(), tools.toolIn(Slot.TOP)));

    edt(() -> tools.applyState(profile));
    flush();
    assertAll(
        () -> assertFalse(tools.isView("image"), "a session restores its slot"),
        () -> assertEquals(Optional.of("image"), tools.toolIn(Slot.TOP)));
  }

  // ---- families
  // ----------------------------------------------------------------------------------

  /** The ids of the stripe in order, buttons and separators ("|"). */
  private static List<String> groupedIds(SidePanel panel) {
    return Arrays.stream(panel.getStripe().getComponents())
        .filter(c -> c.isVisible() || c instanceof javax.swing.JSeparator)
        .filter(c -> c instanceof javax.swing.AbstractButton || c instanceof javax.swing.JSeparator)
        .map(c -> c instanceof javax.swing.JSeparator ? "|" : c.getName())
        .filter(id -> !"stripe-more".equals(id))
        .toList();
  }

  /** DICOM with import and export, Files without companion, a catalog, and a global action. */
  private static SidePanel familySide() throws Exception {
    SidePanel side = new SidePanel(Role.EXPLORER, Side.LEFT);
    edt(
        () -> {
          side.show(FakeTool.explorer("file-explorer", 20));
          side.show(FakeTool.explorer("dataset-catalog", 30));
          side.show(FakeTool.companion("import", 30, "dicom-explorer"));
          side.show(FakeTool.companion("export", 32, "dicom-explorer"));
          side.show(FakeTool.companion("contents", 34, "dicom-explorer"));
          side.show(FakeTool.explorer("dicom-explorer", 10));
          side.addAction(
              new StripeAction("import-disc", 31, null, "Disc", () -> {}, "dicom-explorer"));
        });
    flush();
    return side;
  }

  @Test
  void theStripeShowsTheExplorersThenOnlyTheCompanionsOfTheFamilyShown() throws Exception {
    SidePanel side = familySide();
    assertAll(
        () -> assertEquals(Optional.of("dicom-explorer"), side.activeFamily()),
        () ->
            assertEquals(
                List.of(
                    "dicom-explorer",
                    "file-explorer",
                    "dataset-catalog",
                    "|",
                    "import",
                    "import-disc",
                    "export",
                    "contents"),
                groupedIds(side)),
        () -> assertEquals(Optional.of("dicom-explorer"), side.toolIn(Slot.TOP)),
        () ->
            assertEquals(
                List.of("import", "import-disc", "export", "contents"),
                side.companionIds("dicom-explorer")),
        () ->
            assertEquals(
                "IMPORT — DICOM-EXPLORER",
                button(side, "import").orElseThrow().getToolTipText(),
                "the tooltip names the explorer the tool serves"));

    edt(() -> side.selectFamily("file-explorer"));
    flush();
    assertAll(
        () -> assertEquals(Optional.of("file-explorer"), side.toolIn(Slot.TOP)),
        () ->
            assertEquals(
                List.of("dicom-explorer", "file-explorer", "dataset-catalog"),
                groupedIds(side),
                "a family without companions has no second group"));
  }

  @Test
  void theDefaultExplorerWinsOverAnExplorerRegisteredBeforeIt() throws Exception {
    SidePanel side = new SidePanel(Role.EXPLORER, Side.LEFT);
    edt(() -> side.show(FakeTool.explorer("file-explorer", 20)));
    flush();
    assertEquals(Optional.of("file-explorer"), side.toolIn(Slot.TOP), "the only explorer");

    edt(() -> side.show(FakeTool.explorer("dicom-explorer", 10)));
    flush();
    assertAll(
        () -> assertEquals(Optional.of("dicom-explorer"), side.activeFamily()),
        () -> assertEquals(Optional.of("dicom-explorer"), side.toolIn(Slot.TOP)));

    edt(() -> side.selectFamily("file-explorer"));
    edt(() -> side.show(FakeTool.explorer("dataset-catalog", 30)));
    flush();
    assertEquals(
        Optional.of("file-explorer"), side.activeFamily(), "a family the user chose stays");
  }

  @Test
  void eachFamilyGetsBackTheBottomToolItHadWhenItWasLeft() throws Exception {
    SidePanel side = familySide();
    edt(() -> side.open("export", Slot.BOTTOM));
    edt(() -> side.selectFamily("dataset-catalog"));
    flush();
    assertAll(
        () -> assertEquals(Optional.of("dataset-catalog"), side.toolIn(Slot.TOP)),
        () -> assertEquals(Optional.empty(), side.toolIn(Slot.BOTTOM), "export left with DICOM"),
        () -> assertEquals("export", side.familyBottoms().get("dicom-explorer")));

    edt(() -> side.selectFamily("dicom-explorer"));
    flush();
    assertAll(
        () -> assertEquals(Optional.of("dicom-explorer"), side.toolIn(Slot.TOP)),
        () -> assertEquals(Optional.of("export"), side.toolIn(Slot.BOTTOM)));
  }

  @Test
  void aCompanionOfAnotherFamilySwitchesToItsFamilyFirst() throws Exception {
    SidePanel side = familySide();
    edt(() -> side.selectFamily("dataset-catalog"));
    edt(() -> side.open("import", Slot.BOTTOM));
    flush();
    assertAll(
        () -> assertEquals(Optional.of("dicom-explorer"), side.activeFamily()),
        () -> assertEquals(Optional.of("dicom-explorer"), side.toolIn(Slot.TOP)),
        () -> assertEquals(Optional.of("import"), side.toolIn(Slot.BOTTOM)));

    edt(() -> side.open("dataset-catalog", Slot.TOP));
    flush();
    assertEquals(
        Optional.of("dataset-catalog"), side.activeFamily(), "an explorer on top is its family");
  }

  @Test
  void anExplorerOpensBelowTheOneShownWithoutSwitchingFamily() throws Exception {
    SidePanel side = familySide();
    edt(() -> assertTrue(side.openBelow("dataset-catalog")));
    edt(() -> assertFalse(side.openBelow("dicom-explorer"), "the explorer shown"));
    flush();
    assertAll(
        () -> assertEquals(Optional.of("dicom-explorer"), side.activeFamily()),
        () -> assertEquals(Optional.of("dicom-explorer"), side.toolIn(Slot.TOP)),
        () -> assertEquals(Optional.of("dataset-catalog"), side.toolIn(Slot.BOTTOM)),
        () -> assertTrue(button(side, "dataset-catalog").orElseThrow().isSelected()));

    // Shift-click on the stripe button of an explorer does the same
    edt(() -> side.clear(Slot.BOTTOM));
    edt(
        () ->
            button(side, "file-explorer")
                .orElseThrow()
                .dispatchEvent(
                    new java.awt.event.ActionEvent(
                        button(side, "file-explorer").orElseThrow(),
                        java.awt.event.ActionEvent.ACTION_PERFORMED,
                        "",
                        java.awt.event.ActionEvent.SHIFT_MASK)));
    flush();
    assertEquals(Optional.of("dicom-explorer"), side.activeFamily());
  }

  @Test
  void theStateCarriesTheFamilyAndTheBottomOfEachFamily() throws Exception {
    SidePanel side = familySide();
    edt(() -> side.open("contents", Slot.BOTTOM));
    edt(() -> side.selectFamily("file-explorer"));
    flush();
    ShellSide state = side.captureState();
    assertAll(
        () -> assertEquals("file-explorer", state.family()),
        () -> assertEquals("contents", state.bottoms().get("dicom-explorer")));

    SidePanel other = familySide();
    edt(() -> other.applyState(state));
    flush();
    assertAll(
        () -> assertEquals(Optional.of("file-explorer"), other.activeFamily()),
        () -> assertEquals(Optional.of("file-explorer"), other.toolIn(Slot.TOP)));
    edt(() -> other.selectFamily("dicom-explorer"));
    flush();
    assertEquals(Optional.of("contents"), other.toolIn(Slot.BOTTOM));

    // a state saved before the families: the explorer on top names the family
    SidePanel old = familySide();
    edt(() -> old.applyState(new ShellSide(Arrays.asList("dataset-catalog", null), 0, 0, false)));
    flush();
    assertEquals(Optional.of("dataset-catalog"), old.activeFamily());
  }

  @Test
  void aCompanionShownAsATabKeepsItsButtonWhenItsFamilyIsLeft() throws Exception {
    SidePanel side = familySide();
    WorkspaceManager manager = new WorkspaceManager(null);
    side.setWorkspace(() -> manager);
    edt(() -> side.openAsView("contents"));
    edt(() -> side.selectFamily("file-explorer"));
    flush();
    assertTrue(groupedIds(side).contains("contents"), "the tab keeps a button on its side");
    assertFalse(groupedIds(side).contains("import"));
  }

  @Test
  void anExplorerStaysOnItsSideWhileItsCompanionsMayBecomeTabs() throws Exception {
    SidePanel side = familySide();
    WorkspaceManager manager = new WorkspaceManager(null);
    side.setWorkspace(() -> manager);
    edt(() -> assertFalse(side.openAsView("dicom-explorer")));
    edt(() -> assertTrue(side.openAsView("contents")));
    flush();
    assertAll(
        () -> assertFalse(side.canBeView("dicom-explorer")),
        () -> assertTrue(side.canBeView("contents")),
        () -> assertFalse(side.isView("dicom-explorer")),
        () -> assertEquals(Optional.of("dicom-explorer"), side.toolIn(Slot.TOP)),
        () -> assertTrue(side.isView("contents")));
  }

  @Test
  void anExplorerSavedAsATabComesBackToItsSlot() throws Exception {
    SidePanel side = familySide();
    WorkspaceManager manager = new WorkspaceManager(null);
    side.setWorkspace(() -> manager);
    ShellSide saved =
        new ShellSide(Arrays.asList(null, null), 0, 0, false, List.of("file-explorer"));
    edt(() -> side.applyState(saved));
    flush();
    assertAll(
        () -> assertFalse(side.isView("file-explorer")),
        () -> assertEquals(Optional.of("file-explorer"), side.toolIn(Slot.TOP)));

    edt(() -> assertTrue(side.viewForRestore("dataset-catalog", "Catalog").isEmpty()));
    flush();
    assertEquals(Optional.of("dataset-catalog"), side.toolIn(Slot.TOP), "a restored tab");
  }

  @Test
  void aToolPutsItsActionsAboveTheEntriesOfItsSlotMenu() throws Exception {
    SidePanel side = new SidePanel(Role.EXPLORER, Side.LEFT);
    edt(() -> side.show(FakeTool.explorer("dataset-catalog", 30).slotActions("Refresh", "Site")));
    edt(() -> side.show(new FakeTool("contents", 34, Slot.BOTTOM)));
    edt(() -> side.open("contents", Slot.BOTTOM));
    flush();
    List<String> top = new java.util.ArrayList<>();
    List<String> bottom = new java.util.ArrayList<>();
    edt(
        () -> {
          for (Component c : side.slotMenu(Slot.TOP).getComponents()) {
            top.add(c instanceof javax.swing.JMenuItem item ? item.getText() : "|");
          }
          for (Component c : side.slotMenu(Slot.BOTTOM).getComponents()) {
            bottom.add(c instanceof javax.swing.JMenuItem item ? item.getText() : "|");
          }
        });
    assertAll(
        () -> assertEquals(List.of("Refresh", "Site", "|"), top.subList(0, 3)),
        () -> assertFalse(top.contains(org.weasis.core.Messages.getString("Docking.open_tab"))),
        () -> assertTrue(bottom.contains(org.weasis.core.Messages.getString("Docking.open_tab"))),
        () -> assertFalse(bottom.getFirst().equals("|"), "no separator without tool actions"));
  }

  @Test
  void aProfileNeverMovesTheExplorersNorSwitchesFamily() throws Exception {
    SidePanel side = familySide();
    edt(() -> side.selectFamily("dataset-catalog"));
    flush();
    // what a profile recorded while the user had the file explorer under the DICOM explorer
    ShellSide profile =
        new ShellSide(Arrays.asList("dicom-explorer", "file-explorer"), 0, 0, false);
    edt(() -> side.applyState(profile, true));
    flush();
    assertAll(
        () -> assertEquals(Optional.of("dataset-catalog"), side.activeFamily()),
        () -> assertEquals(Optional.of("dataset-catalog"), side.toolIn(Slot.TOP)),
        () -> assertEquals(Optional.empty(), side.toolIn(Slot.BOTTOM)));

    // a tool of the family shown is still the profile's to place, or to clear
    edt(() -> side.selectFamily("dicom-explorer"));
    edt(() -> side.applyState(new ShellSide(Arrays.asList(null, "contents"), 0, 0, false), true));
    flush();
    assertAll(
        () -> assertEquals(Optional.of("dicom-explorer"), side.toolIn(Slot.TOP)),
        () -> assertEquals(Optional.of("contents"), side.toolIn(Slot.BOTTOM)));
    edt(() -> side.applyState(new ShellSide(Arrays.asList(null, null), 0, 0, false), true));
    flush();
    assertEquals(Optional.empty(), side.toolIn(Slot.BOTTOM));

    // a session reproduces what it saved, explorers included
    edt(() -> side.applyState(profile, false));
    flush();
    assertEquals(Optional.of("file-explorer"), side.toolIn(Slot.BOTTOM));
  }

  // ---- fit width ---------------------------------------------------------------------------

  /** The item of that text in a menu, or empty. */
  private static Optional<JMenuItem> item(JPopupMenu menu, String key) {
    if (menu == null) {
      return Optional.empty();
    }
    String text = Messages.getString(key);
    return Arrays.stream(menu.getComponents())
        .filter(JMenuItem.class::isInstance)
        .map(JMenuItem.class::cast)
        .filter(i -> text.equals(i.getText()))
        .findFirst();
  }

  @Test
  void fitWidthSetsTheWidthOfTheUserToTheToolWiderOrNarrower() throws Exception {
    SidePanel explorer = new SidePanel(Role.EXPLORER, Side.LEFT);
    edt(() -> explorer.show(new FakeTool("dicom-explorer", 10)));
    edt(() -> explorer.show(new FakeTool("fitw-retrieve", 30, Slot.BOTTOM).widthToFit(520)));
    edt(() -> explorer.show(new FakeTool("fitw-narrow", 31, Slot.BOTTOM).widthToFit(240)));
    edt(() -> explorer.setContentWidth(300));
    boolean[] fitted = new boolean[3];
    edt(() -> fitted[0] = explorer.fitWidthTo("fitw-retrieve"));
    int wider = explorer.getContentWidth();
    int recorded = explorer.captureState().width();
    edt(() -> fitted[1] = explorer.fitWidthTo("fitw-narrow"));
    int narrower = explorer.getContentWidth();
    edt(() -> fitted[2] = explorer.fitWidthTo("dicom-explorer"));
    assertAll(
        () -> assertTrue(fitted[0]),
        () -> assertEquals(520, wider, "widened to the tool"),
        () -> assertEquals(520, recorded, "kept as the width of the user"),
        () -> assertTrue(fitted[1]),
        () -> assertEquals(240, narrower, "a side wider than the tool narrows to it"),
        () -> assertFalse(fitted[2], "a tool that does not tell its width"),
        () -> assertEquals(240, explorer.getContentWidth()));
  }

  @Test
  void aToolNotWidenedOnOpenKeepsTheWidthOfTheUserAndNarrowsBackWhenTurnedOff() throws Exception {
    SidePanel explorer = new SidePanel(Role.EXPLORER, Side.LEFT);
    edt(() -> explorer.show(new FakeTool("dicom-explorer", 10)));
    edt(() -> explorer.show(new FakeTool("fitw-export", 30, Slot.BOTTOM).widthToFit(450)));
    edt(() -> explorer.show(new FakeTool("fitw-send", 31, Slot.BOTTOM).widthToFit(460)));
    edt(() -> explorer.setContentWidth(260));
    try {
      edt(() -> explorer.setWidenedOnOpen("fitw-export", false));
      edt(() -> explorer.openByUser("fitw-export", Slot.BOTTOM));
      flush();
      int kept = explorer.getContentWidth();
      edt(() -> explorer.openByUser("fitw-send", Slot.BOTTOM));
      flush();
      int widened = explorer.getContentWidth();
      edt(() -> explorer.setWidenedOnOpen("fitw-send", false));
      flush();
      assertAll(
          () -> assertFalse(explorer.isWidenedOnOpen("fitw-export")),
          () -> assertEquals(260, kept, "not widened for a tool turned off"),
          () -> assertEquals(460, widened, "still widened for another tool"),
          () -> assertEquals(260, explorer.getContentWidth(), "turned off while widened"));
    } finally {
      edt(() -> explorer.setWidenedOnOpen("fitw-export", true));
      edt(() -> explorer.setWidenedOnOpen("fitw-send", true));
    }
  }

  @Test
  void aDoubleClickOnTheDividerFitsTheSideToTheWidestToolShown() throws Exception {
    SidePanel explorer = new SidePanel(Role.EXPLORER, Side.LEFT);
    JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, explorer, new JPanel());
    edt(
        () -> {
          split.setSize(2000, 800);
          explorer.attachTo(split);
          explorer.show(new FakeTool("dicom-explorer", 10).widthToFit(330));
          explorer.show(new FakeTool("fitw-import", 30, Slot.BOTTOM).widthToFit(610));
          explorer.setContentWidth(250);
          explorer.open("fitw-import", Slot.BOTTOM);
        });
    flush();
    edt(
        () -> {
          Component divider = explorer.splitDivider();
          divider.dispatchEvent(
              new MouseEvent(
                  divider,
                  MouseEvent.MOUSE_CLICKED,
                  System.currentTimeMillis(),
                  InputEvent.BUTTON1_DOWN_MASK,
                  2,
                  2,
                  2,
                  false,
                  MouseEvent.BUTTON1));
        });
    flush();
    assertEquals(610, explorer.getContentWidth());
  }

  @Test
  void theWidthItemsAreOfferedOnlyForAToolThatTellsItsWidth() throws Exception {
    SidePanel explorer = new SidePanel(Role.EXPLORER, Side.LEFT);
    edt(() -> explorer.show(new FakeTool("dicom-explorer", 10)));
    edt(() -> explorer.show(new FakeTool("fitw-qr", 30, Slot.BOTTOM).widthToFit(500)));
    edt(() -> explorer.setContentWidth(250));
    flush();
    JPopupMenu[] menus = new JPopupMenu[4];
    edt(
        () -> {
          menus[0] = explorer.slotMenu(Slot.TOP);
          menus[1] = explorer.buttonMenu("dicom-explorer");
          menus[2] = explorer.buttonMenu("fitw-qr");
        });
    // Fit width from the stripe shows the hidden tool, then fits
    edt(() -> item(menus[2], "Docking.fit_width").orElseThrow().doClick());
    flush();
    edt(() -> menus[3] = explorer.slotMenu(Slot.BOTTOM));
    assertAll(
        () -> assertTrue(item(menus[0], "Docking.fit_width").isEmpty(), "slot menu, no width"),
        () -> assertEquals(null, menus[1], "no stripe menu for a docked tool without width"),
        () -> assertTrue(item(menus[2], "Docking.widen_on_open").orElseThrow().isSelected()),
        () -> assertEquals(Optional.of("fitw-qr"), explorer.toolIn(Slot.BOTTOM)),
        () -> assertEquals(500, explorer.getContentWidth()),
        () -> assertTrue(item(menus[3], "Docking.fit_width").isPresent(), "slot menu, width"));
  }

  /** A view of the workspace that is not a tool. */
  private static final class ImageView extends javax.swing.JPanel
      implements org.weasis.core.ui.docking.ws.WorkspaceView {
    @Override
    public String viewId() {
      return "image-view";
    }

    @Override
    public javax.swing.JComponent component() {
      return this;
    }

    @Override
    public String tabTitle() {
      return "image";
    }
  }

  private static FakeTool besideTool(String id) {
    return new FakeTool(id, 10, Slot.BOTTOM).besideViews();
  }

  @Test
  void aToolBesideTheViewsOpensInASplitAndClosesOnTheNextClick() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    WorkspaceManager manager = new WorkspaceManager(null);
    tools.setWorkspace(() -> manager);
    ImageView image = new ImageView();
    edt(() -> manager.open(image));
    edt(() -> tools.show(besideTool("beside-1")));
    edt(() -> tools.toggleByUser("beside-1"));
    flush();
    assertAll(
        () -> assertTrue(tools.isView("beside-1")),
        () -> assertEquals(2, manager.getTabGroups(null).size(), "a group of its own"),
        () -> assertEquals(Optional.empty(), tools.toolIn(Slot.BOTTOM)),
        () -> assertSame(image, manager.selectedView().orElseThrow(), "the image stays selected"));
    edt(() -> tools.revealByUser("beside-1"));
    assertTrue(tools.isView("beside-1"), "left as it is");

    edt(() -> tools.toggleByUser("beside-1"));
    flush();
    assertAll(
        () -> assertFalse(tools.isView("beside-1")),
        () -> assertEquals(1, manager.getTabGroups(null).size()));
  }

  @Test
  void aToolBesideTheViewsOpensOnTheSideOnceTheUserBroughtItBack() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    WorkspaceManager manager = new WorkspaceManager(null);
    tools.setWorkspace(() -> manager);
    edt(() -> manager.open(new ImageView()));
    edt(() -> tools.show(besideTool("beside-2")));
    edt(() -> tools.toggleByUser("beside-2"));
    edt(() -> tools.returnByUser("beside-2"));
    flush();
    assertEquals(Optional.of("beside-2"), tools.toolIn(Slot.BOTTOM));
    edt(() -> tools.toggleByUser("beside-2"));
    edt(() -> tools.toggleByUser("beside-2"));
    flush();
    assertFalse(tools.isView("beside-2"), "the side is remembered");

    edt(() -> tools.openAsView("beside-2"));
    flush();
    assertEquals(2, manager.getTabGroups(null).size(), "beside the views again");
  }

  @Test
  void aToolBesideTheViewsLeavesWithTheLastOneAndComesBackWithTheNext() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    WorkspaceManager manager = new WorkspaceManager(null);
    tools.setWorkspace(() -> manager);
    ImageView image = new ImageView();
    FakeTool tool = besideTool("beside-3");
    edt(() -> manager.open(image));
    edt(() -> tools.show(tool));
    edt(() -> tools.toggleByUser("beside-3"));
    flush();
    edt(
        () -> {
          manager.close(image);
          tools.hide(tool);
        });
    flush();
    assertTrue(manager.getViews().isEmpty(), "no tool over the whole workspace");

    edt(
        () -> {
          manager.open(image);
          tools.show(tool);
        });
    flush();
    flush();
    assertAll(
        () -> assertTrue(tools.isView("beside-3")),
        () -> assertEquals(2, manager.getTabGroups(null).size()));
  }

  @Test
  void aToolBesideTheViewsNeverFillsTheSideByItself() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    WorkspaceManager manager = new WorkspaceManager(null);
    tools.setWorkspace(() -> manager);
    FakeTool image = new FakeTool("image", 10);
    edt(() -> manager.open(new ImageView()));
    edt(() -> tools.show(image));
    edt(() -> tools.open("image", Slot.TOP));
    flush();
    // the selected viewer changes to one that offers this tool only, as a report does
    edt(
        () -> {
          tools.hide(image);
          tools.show(besideTool("beside-5"));
        });
    flush();
    assertEquals(Optional.empty(), tools.toolIn(Slot.TOP));
    edt(() -> assertFalse(tools.focusContent(), "nothing to focus"));

    edt(() -> tools.toggleByUser("beside-5"));
    flush();
    assertAll(
        () -> assertTrue(tools.isView("beside-5"), "the first click opens it"),
        () -> assertEquals(Optional.empty(), tools.toolIn(Slot.TOP)));
  }

  @Test
  void aNewViewNeverOpensOverAToolBesideTheViews() throws Exception {
    SidePanel tools = new SidePanel(Role.TOOLS, Side.RIGHT);
    WorkspaceManager manager = new WorkspaceManager(null);
    tools.setWorkspace(() -> manager);
    ImageView first = new ImageView();
    ImageView second = new ImageView();
    edt(() -> manager.open(first));
    edt(() -> tools.show(besideTool("beside-4")));
    edt(() -> tools.toggleByUser("beside-4"));
    edt(
        () ->
            manager.split(
                manager.findView("tool:beside-4").orElseThrow(),
                first,
                org.weasis.core.ui.docking.ws.DockSide.LEFT,
                0.3));
    edt(() -> manager.open(second));
    assertSame(manager.groupOf(first).orElseThrow(), manager.groupOf(second).orElseThrow());
  }
}
