/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import java.awt.Component;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import javax.swing.JOptionPane;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.util.ActionState;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.SeriesEvent;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewportPane;
import org.weasis.core.util.LangUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.AbstractKOSpecialElement;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.KOSpecialElement;
import org.weasis.dicom.codec.PhaseFilter;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.utils.DicomMediaUtils;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;
import org.weasis.dicom.explorer.LoadDicomObjects;
import org.weasis.dicom.macro.HierarchicalSOPInstanceReference;
import org.weasis.dicom.macro.KODocumentModule;

public final class KOManager {

  private static final String KO_HELP_TOPIC =
      "read-studies/measure/build-ko-pr/#key-object-selection-ko"; // NON-NLS

  public static List<Object> getKOElementListWithNone(ViewCanvas<DicomImageElement> currentView) {

    Collection<KOSpecialElement> koElements =
        currentView != null ? DicomModel.getKoSpecialElements(currentView.getSeries()) : null;

    int koElementNb = (koElements == null) ? 0 : koElements.size();

    List<Object> koElementListWithNone = new ArrayList<>(koElementNb + 1);
    koElementListWithNone.add(ActionState.NoneLabel.NONE);

    if (koElementNb > 0) {
      koElementListWithNone.addAll(koElements);
    }
    return koElementListWithNone;
  }

  // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////

  /**
   * Test if current sopInstanceUID is referenced in the selected KEY_OBJECT of the given
   * currentView. If not, search if there is a more suitable new KEY_OBJECT element. Ask the user if
   * needed.
   */
  public static KOSpecialElement getValidKOSelection(final ViewCanvas<DicomImageElement> view2d) {

    KOSpecialElement currentSelectedKO = getCurrentKOSelection(view2d);
    DicomImageElement currentImage = view2d.getImage();

    KOSpecialElement newKOSelection = null;
    Attributes newDicomKO = null;

    if (currentSelectedKO == null) {

      KOSpecialElement validKOSelection = findValidKOSelection(view2d);

      if (validKOSelection != null) {

        String message = Messages.getString("KOManager.select_KO_msg");
        Object[] options = {
          Messages.getString("KOManager.select_last_ko"), Messages.getString("KOManager.new_ko")
        };

        int response = showKOOptionDialog(view2d.getJComponent(), message, options);

        if (response == 0) {
          newKOSelection = validKOSelection;
        } else if (response == 1) {
          newDicomKO = createNewDicomKeyObject(currentImage, view2d.getJComponent());
        } else if (response == JOptionPane.CLOSED_OPTION) {
          return null;
        }
      } else {
        newDicomKO = createNewDicomKeyObject(currentImage, view2d.getJComponent());
      }

    } else {
      if (currentSelectedKO.getMediaReader().isEditableDicom()) {

        String studyInstanceUID =
            TagD.getTagValue(currentImage, Tag.StudyInstanceUID, String.class);

        if (currentSelectedKO.isEmpty()
            || currentSelectedKO.containsStudyInstanceUIDReference(studyInstanceUID)) {

          newKOSelection = currentSelectedKO;
        } else {

          String message = Messages.getString("KOManager.no_ko_msg");
          Object[] options = {
            Messages.getString("KOManager.use_ko"), Messages.getString("KOManager.new_ko")
          };

          int response = showKOOptionDialog(view2d.getJComponent(), message, options);

          if (response == 0) {
            newKOSelection = currentSelectedKO;
          } else if (response == 1) {
            newDicomKO = createNewDicomKeyObject(currentImage, view2d.getJComponent());
          } else if (response == JOptionPane.CLOSED_OPTION) {
            return null;
          }
        }

      } else {

        String message = Messages.getString("KOManager.ko_readonly");
        Object[] options = {
          Messages.getString("KOManager.new_ko"), Messages.getString("KOManager.new_ko_from")
        };

        int response = showKOOptionDialog(view2d.getJComponent(), message, options);

        if (response == 0) {
          newDicomKO = createNewDicomKeyObject(currentImage, view2d.getJComponent());
        } else if (response == 1) {
          newDicomKO = createNewDicomKeyObject(currentSelectedKO, view2d.getJComponent());
        } else if (response == JOptionPane.CLOSED_OPTION) {
          return null;
        }
      }
    }

    if (newDicomKO != null) {
      // Deactivate filter for new KO
      view2d.getEventManager().getAction(ActionW.KO_FILTER).ifPresent(b -> b.setSelected(false));
      newKOSelection = loadDicomKeyObject(view2d.getSeries(), newDicomKO);
    }

    return newKOSelection;
  }

  // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////

  public static KOSpecialElement loadDicomKeyObject(
      MediaSeries<DicomImageElement> dicomSeries, Attributes newDicomKO) {

    DicomModel dicomModel = (DicomModel) dicomSeries.getTagValue(TagW.ExplorerModel);
    LoadDicomObjects loadDicomObjects =
        new LoadDicomObjects(dicomModel, OpeningViewer.NONE, newDicomKO);
    GuiExecutor.invokeAndWait(loadDicomObjects);

    for (KOSpecialElement koElement : DicomModel.getKoSpecialElements(dicomSeries)) {
      if (koElement.getMediaReader().getDicomObject().equals(newDicomKO)) {
        return koElement;
      }
    }

    return null;
  }

  // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////

  public static Attributes createNewDicomKeyObject(
      MediaElement dicomMediaElement, Component parentComponent) {

    if (dicomMediaElement != null
        && dicomMediaElement.getMediaReader() instanceof DcmMediaReader reader) {
      Attributes dicomSourceAttribute = reader.getDicomObject();

      String message = Messages.getString("KOManager.ko_desc");
      String defaultDescription = Messages.getString("KOManager.ko_name");

      String description =
          (String)
              JOptionPane.showInputDialog(
                  WinUtil.getValidComponent(parentComponent),
                  message,
                  Messages.getString("KOManager.ko_title"),
                  JOptionPane.INFORMATION_MESSAGE,
                  null,
                  null,
                  defaultDescription);

      // description==null means the user canceled the input
      if (StringUtil.hasText(description)) {
        Attributes ko =
            DicomMediaUtils.createDicomKeyObject(dicomSourceAttribute, description, null);

        if (dicomMediaElement instanceof KOSpecialElement) {
          Collection<HierarchicalSOPInstanceReference> referencedStudySequence =
              new KODocumentModule(dicomSourceAttribute).getCurrentRequestedProcedureEvidences();

          new KODocumentModule(ko).setCurrentRequestedProcedureEvidences(referencedStudySequence);
          // the items that reference the instances, in their order and with their content, then
          // one for each instance of the evidence the source listed without an item (TID 2010)
          Sequence sourceContent = dicomSourceAttribute.getSequence(Tag.ContentSequence);
          if (sourceContent != null) {
            Sequence content = ko.getSequence(Tag.ContentSequence);
            for (Attributes item : sourceContent) {
              if (AbstractKOSpecialElement.isReferenceItem(item)) {
                content.add(new Attributes(item));
              }
            }
          }
          AbstractKOSpecialElement.syncContentItems(ko);
        }
        return ko;
      }
    }
    return null;
  }

  // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////

  /**
   * Get an editable Dicom KeyObject Selection suitable to handle the current Dicom Image. A valid
   * object should either reference the studyInstanceUID of the current Dicom Image or simply be
   * empty ...
   */
  public static KOSpecialElement findValidKOSelection(final ViewCanvas<DicomImageElement> view2d) {

    MediaSeries<DicomImageElement> dicomSeries = view2d.getSeries();
    DicomImageElement currentImage = view2d.getImage();
    if (currentImage != null && dicomSeries != null) {
      String currentStudyInstanceUID =
          TagD.getTagValue(currentImage, Tag.StudyInstanceUID, String.class);
      Collection<KOSpecialElement> validKOElements = DicomModel.getKoSpecialElements(dicomSeries);

      for (KOSpecialElement koElement : validKOElements) {
        if (koElement.getMediaReader().isEditableDicom()) {
          if (koElement.containsStudyInstanceUIDReference(currentStudyInstanceUID)) {
            return koElement;
          }
        }
      }

      for (KOSpecialElement koElement : validKOElements) {
        if (koElement.getMediaReader().isEditableDicom()) {
          if (koElement.isEmpty()) {
            return koElement;
          }
        }
      }
    }
    return null;
  }

  // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////

  public static KOSpecialElement getCurrentKOSelection(final ViewCanvas<DicomImageElement> view2d) {

    Object actionValue = view2d.getActionValue(ActionW.KO_SELECTION.cmd());
    if (actionValue instanceof KOSpecialElement koSpecialElement) {
      return koSpecialElement;
    }

    return null;
  }

  public static boolean setKeyObjectReference(
      boolean selectedState, final ViewCanvas<DicomImageElement> view2d) {

    // Capture the displayed image first: the KO selection change below may trigger actions
    // (scroll reset in tiled mode) that alter which image the view displays
    DicomImageElement currentImage = view2d.getImage();
    if (currentImage == null) {
      return false; // nothing to reference, as in a tile past the end of the series
    }

    KOSpecialElement validKOSelection = getValidKOSelection(view2d);

    if (validKOSelection == null) {
      return false; // canceled
    }

    KOSpecialElement currentSelectedKO = KOManager.getCurrentKOSelection(view2d);

    if (validKOSelection != currentSelectedKO) {
      view2d
          .getEventManager()
          .getAction(ActionW.KO_SELECTION)
          .ifPresent(b -> b.setSelectedItem(validKOSelection));
    }

    boolean hasKeyObjectReferenceChanged = false;

    if (validKOSelection == currentSelectedKO || currentSelectedKO == null) {
      // KO Toggle State is changed only if KO Selection remains the same,
      // or if there was no previous KO Selection
      int videoFrame = view2d instanceof View2d live ? live.playbackFrame() : 0;
      hasKeyObjectReferenceChanged =
          videoFrame > 0
              ? validKOSelection.setKeyObjectReference(
                  selectedState, frameReference(currentImage, videoFrame))
              : validKOSelection.setKeyObjectReference(selectedState, currentImage);

      if (hasKeyObjectReferenceChanged) {
        DicomModel dicomModel = (DicomModel) view2d.getSeries().getTagValue(TagW.ExplorerModel);
        // Fire an event since any view in any View2dContainer may have its KO selected state
        // changed
        if (dicomModel != null) {
          dicomModel.firePropertyChange(
              new ObservableEvent(
                  ObservableEvent.BasicAction.UPDATE, view2d, null, validKOSelection));
        }

        boolean filter =
            LangUtil.nullToFalse((Boolean) view2d.getActionValue(ActionW.KO_FILTER.cmd()));
        if (filter && (view2d.getEventManager().getSelectedViewPane() == view2d)) {
          // When unchecking an image, force to call the filter action to resize the views
          view2d
              .getEventManager()
              .getAction(ActionW.KO_FILTER)
              .ifPresent(
                  b -> {
                    b.setSelectedWithoutTriggerAction(false);
                    b.setSelected(true);
                  });
        }
      }
    }

    return hasKeyObjectReferenceChanged;
  }

  /** The reference to one frame of a video object, counted from 1. */
  static AbstractKOSpecialElement.Reference frameReference(DicomImageElement video, int frame) {
    return new AbstractKOSpecialElement.Reference(
        TagD.getTagValue(video, Tag.StudyInstanceUID, String.class),
        TagD.getTagValue(video, Tag.SeriesInstanceUID, String.class),
        TagD.getTagValue(video, Tag.SOPInstanceUID, String.class),
        TagD.getTagValue(video, Tag.SOPClassUID, String.class),
        TagD.getTagValue(video, Tag.InstanceNumber, Integer.class),
        new int[] {frame});
  }

  public static boolean setKeyObjectReferenceAllSeries(
      boolean selectedState, final ViewCanvas<DicomImageElement> view2d) {

    KOSpecialElement validKOSelection = getValidKOSelection(view2d);

    if (validKOSelection == null) {
      return false; // canceled
    }

    KOSpecialElement currentSelectedKO = KOManager.getCurrentKOSelection(view2d);

    if (validKOSelection != currentSelectedKO) {
      view2d
          .getEventManager()
          .getAction(ActionW.KO_SELECTION)
          .ifPresent(b -> b.setSelectedItem(validKOSelection));
    }

    boolean hasKeyObjectReferenceChanged = false;

    if (validKOSelection == currentSelectedKO || currentSelectedKO == null) {
      // KO Toggle State is changed only if KO Selection remains the same,
      // or if there was no previous KO Selection
      hasKeyObjectReferenceChanged =
          validKOSelection.setKeyObjectReference(selectedState, view2d.getSeries());

      if (hasKeyObjectReferenceChanged) {
        DicomModel dicomModel = (DicomModel) view2d.getSeries().getTagValue(TagW.ExplorerModel);
        // Fire an event since any view in any View2dContainer may have its KO selected state
        // changed
        if (dicomModel != null) {
          dicomModel.firePropertyChange(
              new ObservableEvent(
                  ObservableEvent.BasicAction.UPDATE,
                  view2d,
                  null,
                  new SeriesEvent(SeriesEvent.Action.UPDATE, validKOSelection, "updateAll")));
        }
      }
    }

    return hasKeyObjectReferenceChanged;
  }

  // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////

  /**
   * Applies a KO selection and its filter to a view showing a stack. The tiles of a viewport are
   * updated as a whole by {@link #updateKOFilter(ViewportPane, Object, Boolean)}.
   *
   * @param newSelectedKO the KO to select, {@code null} to keep the selection of the view
   * @param enableFilter whether to show only the images of the KO, {@code null} to keep the state
   */
  public static void updateKOFilter(
      ViewCanvas<DicomImageElement> view2D, Object newSelectedKO, Boolean enableFilter) {

    if (view2D instanceof View2d view2d) {
      boolean koFilter;
      KOSpecialElement selectedKO = null;
      if (newSelectedKO == null) {
        Object actionValue = view2D.getActionValue(ActionW.KO_SELECTION.cmd());
        if (actionValue instanceof KOSpecialElement koSpecialElement) {
          selectedKO = koSpecialElement;

          // test if current ko_selection action in view do still exist
          Collection<KOSpecialElement> koElements =
              view2D.getSeries() != null
                  ? DicomModel.getKoSpecialElements(view2D.getSeries())
                  : null;
          if (koElements != null && !koElements.contains(selectedKO)) {
            selectedKO = null;
            newSelectedKO = ActionState.NoneLabel.NONE;
            view2D.setActionsInView(ActionW.KO_SELECTION.cmd(), newSelectedKO);
          }
        }
      } else {
        if (newSelectedKO instanceof KOSpecialElement koSpecialElement) {
          selectedKO = koSpecialElement;
        }
        view2D.setActionsInView(ActionW.KO_SELECTION.cmd(), newSelectedKO);
      }

      koFilter =
          Objects.requireNonNullElseGet(
              enableFilter,
              () -> LangUtil.nullToFalse((Boolean) view2D.getActionValue(ActionW.KO_FILTER.cmd())));

      view2D.setActionsInView(ActionW.KO_FILTER.cmd(), koFilter);
      view2D.setActionsInView(ActionW.FILTERED_SERIES.cmd(), null);

      if (selectedKO == null || view2D.getSeries() == null || view2D.getImage() == null) {
        if (newSelectedKO != null) {
          updateImage(view2D, null, view2D.getFrameIndex());
          // Update the None KO selection
          view2d.updateKOButtonVisibleState();
        }
        return;
      }

      DicomSeries dicomSeries = (DicomSeries) view2D.getSeries();
      String seriesInstanceUID = TagD.getTagValue(dicomSeries, Tag.SeriesInstanceUID, String.class);
      Filter<DicomImageElement> sopInstanceUIDFilter = null;

      if (koFilter && selectedKO.containsSeriesInstanceUIDReference(seriesInstanceUID)) {
        sopInstanceUIDFilter = selectedKO.getSOPInstanceUIDFilter();
      }
      view2D.setActionsInView(ActionW.FILTERED_SERIES.cmd(), sopInstanceUIDFilter);

      /*
       * The getFrameIndex() returns a valid index for the current image displayed according to the current
       * FILTERED_SERIES and the current SortComparator
       */
      int newImageIndex = view2D.getFrameIndex();

      if (koFilter && newImageIndex < 0) {
        if (dicomSeries.size(sopInstanceUIDFilter) > 0) {
          Double location = (Double) view2D.getImage().getTagValue(TagW.SlicePosition);
          if (location != null) {
            newImageIndex =
                dicomSeries.getNearestImageIndex(
                    location, 0, sopInstanceUIDFilter, view2D.getCurrentSortComparator());
          }
        } else {
          // If there is no more image in KO series filtered then disable the KO_FILTER
          sopInstanceUIDFilter = null;
          view2D.setActionsInView(ActionW.KO_FILTER.cmd(), false);
          view2D.setActionsInView(ActionW.FILTERED_SERIES.cmd(), null);
          newImageIndex = view2D.getFrameIndex();
        }
      }

      updateImage(view2D, sopInstanceUIDFilter, newImageIndex);
      view2d.updateKOButtonVisibleState();
    }
  }

  /**
   * Applies a KO selection and its filter to a tiled viewport. The tiles of a viewport show one
   * series at successive positions: they share the selection and the filter, and they are laid out
   * again as a whole.
   *
   * <p>The image of the selected tile stays in its tile when the filter keeps it. When the filter
   * being turned on hides it, the nearest image of the KO takes its place. When it leaves the KO
   * the filter shows, the images that follow move up. A tile past the last image is empty.
   *
   * @param pane the viewport; nothing happens when it is not tiled
   * @param newSelectedKO the KO to select, {@code null} to keep the selection of the viewport
   * @param enableFilter whether to show only the images of the KO, {@code null} to keep the state
   */
  public static void updateKOFilter(
      ViewportPane<DicomImageElement> pane, Object newSelectedKO, Boolean enableFilter) {
    if (pane == null || !pane.isTiled()) {
      return;
    }
    List<ViewCanvas<DicomImageElement>> tiles = pane.getAllViewCanvases();
    // The tile giving the position: the selected one, unless it is empty past the series end
    ViewCanvas<DicomImageElement> anchor = pane.getSelectedCanvas();
    if (anchor.getImage() == null) {
      anchor = tiles.stream().filter(t -> t.getImage() != null).findFirst().orElse(anchor);
    }
    if (!(anchor.getSeries() instanceof DicomSeries dicomSeries)) {
      return;
    }

    // A KO removed from the model is no longer selected
    Object selection =
        newSelectedKO == null ? anchor.getActionValue(ActionW.KO_SELECTION.cmd()) : newSelectedKO;
    KOSpecialElement selectedKO =
        selection instanceof KOSpecialElement ko
                && DicomModel.getKoSpecialElements(dicomSeries).contains(ko)
            ? ko
            : null;
    // Without a KO there is nothing to filter
    boolean koFilter =
        selectedKO != null
            && (enableFilter == null
                ? LangUtil.nullToFalse((Boolean) anchor.getActionValue(ActionW.KO_FILTER.cmd()))
                : enableFilter);

    Filter<DicomImageElement> sopInstanceUIDFilter = null;
    if (koFilter) {
      String seriesInstanceUID = TagD.getTagValue(dicomSeries, Tag.SeriesInstanceUID, String.class);
      if (selectedKO.containsSeriesInstanceUIDReference(seriesInstanceUID)) {
        sopInstanceUIDFilter = selectedKO.getSOPInstanceUIDFilter();
        if (dicomSeries.size(sopInstanceUIDFilter) == 0) {
          // If there is no more image in KO series filtered then disable the KO_FILTER
          sopInstanceUIDFilter = null;
          koFilter = false;
        }
      }
    }

    DicomImageElement anchorImage = anchor.getImage();
    boolean wasFiltered =
        PhaseFilter.innerOf(anchor.getActionValue(ActionW.FILTERED_SERIES.cmd())) != null;
    int position = pane.getTileScrollIndex();

    for (ViewCanvas<DicomImageElement> tile : tiles) {
      tile.setActionsInView(
          ActionW.KO_SELECTION.cmd(), selectedKO == null ? ActionState.NoneLabel.NONE : selectedKO);
      tile.setActionsInView(ActionW.KO_FILTER.cmd(), koFilter);
      tile.setActionsInView(ActionW.FILTERED_SERIES.cmd(), sopInstanceUIDFilter);
    }

    if (anchorImage != null) {
      Comparator<DicomImageElement> sort = anchor.getCurrentSortComparator();
      int index = dicomSeries.getImageIndex(anchorImage, sopInstanceUIDFilter, sort);
      if (index >= 0) {
        position = index - anchor.getTileOffset();
      } else if (!wasFiltered) {
        // The filter turned on hides the image: the nearest image of the KO takes its place
        Double location = (Double) anchorImage.getTagValue(TagW.SlicePosition);
        index =
            location == null
                ? -1
                : dicomSeries.getNearestImageIndex(location, 0, sopInstanceUIDFilter, sort);
        position = Math.max(index, 0) - anchor.getTileOffset();
      }
      // Otherwise the image left the KO the filter shows: the images that follow move up
    }
    pane.scrollTilesTo(position);

    for (ViewCanvas<DicomImageElement> tile : tiles) {
      if (tile instanceof View2d view2d) {
        view2d.updateKOButtonVisibleState();
      }
    }
    selectTileAfterLayout(pane, anchorImage);
  }

  /**
   * Keeps the selection of a tiled viewport on an image once its tiles are laid out again: it
   * follows the image that gave the position when another tile shows it now, and it leaves a tile
   * that became empty for the last one showing an image.
   */
  private static void selectTileAfterLayout(
      ViewportPane<DicomImageElement> pane, DicomImageElement anchorImage) {
    ViewCanvas<DicomImageElement> selected = pane.getSelectedCanvas();
    ViewCanvas<DicomImageElement> target = null;
    for (ViewCanvas<DicomImageElement> tile : pane.getAllViewCanvases()) {
      DicomImageElement image = tile.getImage();
      if (image != null && image == anchorImage) {
        target = tile;
        break;
      }
      if (image != null && selected.getImage() == null) {
        target = tile;
      }
    }

    ImageViewerEventManager<DicomImageElement> manager = selected.getEventManager();
    boolean paneSelected = selected == manager.getSelectedViewPane();
    if (target != null && target != selected) {
      if (paneSelected && manager.getSelectedView2dContainer() != null) {
        // Also brings the actions in line with the new selected tile
        manager.getSelectedView2dContainer().setSelectedImagePane(target);
        return;
      }
      pane.setSelectedCanvas(target);
    } else if (paneSelected && manager instanceof EventManager eventManager) {
      eventManager.updateKeyObjectComponentsListener(selected);
    }
  }

  private static int showKOOptionDialog(
      Component parentComponent, String message, Object[] options) {
    return JOptionPane.showOptionDialog(
        WinUtil.getValidComponent(parentComponent),
        GuiUtils.buildHelpMessagePanel(message, KO_HELP_TOPIC),
        Messages.getString("KOManager.ko_title"),
        JOptionPane.YES_NO_OPTION,
        JOptionPane.WARNING_MESSAGE,
        null,
        options,
        options[0]);
  }

  private static void updateImage(
      ViewCanvas<DicomImageElement> view2D,
      Filter<DicomImageElement> sopInstanceUIDFilter,
      int newImageIndex) {
    int imgIndex = Math.max(newImageIndex, 0);
    if (view2D == view2D.getEventManager().getSelectedViewPane()) {
      /*
       * Update the sliceAction action according to the nearest image when the filter hides the image of the previous
       * state. And update the action min and max.
       */
      view2D
          .getEventManager()
          .getAction(ActionW.SCROLL_SERIES)
          .ifPresent(
              s ->
                  s.setSliderMinMaxValue(
                      1, view2D.getSeries().size(sopInstanceUIDFilter), imgIndex + 1));
    }

    DicomImageElement newImage = null;
    if (view2D.getSeries() != null) {
      newImage =
          view2D
              .getSeries()
              .getMedia(imgIndex, sopInstanceUIDFilter, view2D.getCurrentSortComparator());
    }
    if (newImage != null && !newImage.isImageAvailable()) {
      newImage.getImage();
    }
    ((View2d) view2D).setImage(newImage);
  }
}
