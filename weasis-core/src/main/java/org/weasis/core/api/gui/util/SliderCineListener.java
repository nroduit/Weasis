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

import javax.swing.SpinnerNumberModel;
import javax.swing.UIManager;
import javax.swing.border.TitledBorder;
import javax.swing.event.ChangeEvent;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.GuiUtils.IconColor;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.util.MathUtil;

public abstract class SliderCineListener extends SliderChangeListener {

  public enum TIME {
    SECOND,
    MINUTE,
    HOUR
  }

  private static final double DEFAULT_MIN = 0.01;
  private static final double DEFAULT_MAX = CineTimeline.MAX_RATE;

  /**
   * What plays the series of this slider. The slider has no timer of its own: the viewer gives the
   * player of its selected view, so that every control bound to the slider acts on that view.
   */
  public interface CineControl {

    void start();

    void stop();

    boolean isPlaying();

    /** The rate reached, in frames per second; 0 when it is not known. */
    double reachedRate();

    /** The user asked for another rate, in frames per second. */
    void speedChanged(double speed);

    /** The user chose a loop (false) or a sweep forth and back (true). */
    void sweepChanged(boolean sweep);

    /** The user moved the slider by hand while the series plays. */
    void stepped();
  }

  private static final CineControl NO_CONTROL =
      new CineControl() {
        @Override
        public void start() {
          // no player to control
        }

        @Override
        public void stop() {
          // no player to control
        }

        @Override
        public boolean isPlaying() {
          return false;
        }

        @Override
        public double reachedRate() {
          return 0;
        }

        @Override
        public void speedChanged(double speed) {
          // no player to control
        }

        @Override
        public void sweepChanged(boolean sweep) {
          // no player to control
        }

        @Override
        public void stepped() {
          // no player to control
        }
      };

  private volatile CineControl control = NO_CONTROL; // NOSONAR replaced as a whole
  // True while the player moves the slider or sets its speed: not a change by the user
  private boolean driven;

  private final TIME time;
  private final SpinnerNumberModel speedModel;

  protected SliderCineListener(
      Feature<? extends ActionState> action,
      int min,
      int max,
      int value,
      double speed,
      TIME time,
      double mouseSensitivity) {
    this(action, min, max, value, speed, time);
    setMouseSensitivity(mouseSensitivity);
  }

  protected SliderCineListener(
      Feature<? extends ActionState> action, int min, int max, int value, double speed, TIME time) {
    super(action, min, max, value);
    this.time = time;
    speedModel = new SpinnerNumberModel(speed, DEFAULT_MIN, DEFAULT_MAX, 1.0);
    speedModel.addChangeListener(_ -> updateSpeed());
  }

  /** Sets what plays the series; null leaves the slider without a player. */
  public void setCineControl(CineControl control) {
    this.control = control == null ? NO_CONTROL : control;
  }

  public void start() {
    if (!control.isPlaying() && getSliderMax() - getSliderMin() > 0) {
      control.start();
    }
  }

  public void stop() {
    if (control.isPlaying()) {
      control.stop();
    }
  }

  /** Plays when the series stands still, pauses on the current image otherwise. */
  public void toggle() {
    if (isCining()) {
      stop();
    } else {
      start();
    }
  }

  /**
   * Creates the button that plays and pauses. It follows this player until it is unregistered.
   *
   * @param toolbar true for the icon size of the toolbars
   */
  public CineButton createCineButton(boolean toolbar) {
    CineButton button = new CineButton(this, toolbar);
    registerActionState(button);
    return button;
  }

  /**
   * Moves the slider for the player: the views follow as for a change by hand, without pausing the
   * loop.
   */
  public void setSliderValueFromPlayer(int value) {
    boolean old = driven;
    driven = true;
    try {
      setSliderValue(value);
    } finally {
      driven = old;
    }
  }

  /** Shows the speed of the player, without telling the player that the user changed it. */
  public void showSpeed(double speed) {
    boolean old = driven;
    driven = true;
    try {
      setSpeed(speed);
    } finally {
      driven = old;
    }
  }

  @Override
  public void stateChanged(ChangeEvent evt) {
    if (!driven && triggerAction && control.isPlaying()) {
      // A step by hand pauses the loop where the view is
      control.stepped();
    }
    super.stateChanged(evt);
  }

  /** Puts the play buttons and the slider title in the state of the player. */
  public void updateCineState() {
    updateCineButtons();
    GuiExecutor.execute(
        () -> {
          for (Object c : basicState.getComponents()) {
            if (c instanceof JSliderW slider) {
              updateSliderProperties(slider);
            }
          }
        });
  }

  private void updateCineButtons() {
    GuiExecutor.execute(
        () -> {
          for (Object c : basicState.getComponents()) {
            if (c instanceof CineButton button) {
              button.updateState();
            }
          }
        });
  }

  public boolean isCining() {
    return control.isPlaying();
  }

  public double getSpeed() {
    return (Double) speedModel.getValue();
  }

  @Override
  public void updateSliderProperties(JSliderW slider) {
    double rate = getCurrentCineRate();
    StringBuilder buffer =
        new StringBuilder(Bundles.labeled(Messages.common("image"), getValueToDisplay()));

    if (slider.isDisplayValueInTitle() && slider.getBorder() instanceof TitledBorder titledBorder) {
      if (MathUtil.isDifferentFromZero(rate)) {
        buffer.append(" (");
        buffer.append(DecFormatter.twoDecimal(rate));
        if (TIME.SECOND.equals(time)) {
          buffer.append(Messages.getString("SliderCineListener.fps"));
        } else if (TIME.MINUTE.equals(time)) {
          buffer.append(Messages.getString("SliderCineListener.fpm"));
        } else if (TIME.HOUR.equals(time)) {
          buffer.append(Messages.getString("SliderCineListener.fph"));
        }
        buffer.append(")");
      }
      titledBorder.setTitleColor(
          rate > 0 && Math.abs(rate - getSpeed()) > getSpeed() / 20.0
              ? IconColor.ACTIONS_RED.getColor()
              : UIManager.getColor("TitledBorder.titleColor"));
      titledBorder.setTitle(buffer.toString());
      slider.repaint();
    } else {
      slider.setToolTipText(buffer.toString());
    }
  }

  public double getCurrentCineRate() {
    if (isCining()) {
      double reached = control.reachedRate();
      return reached > 0 ? reached : getSpeed();
    }
    return 0.0;
  }

  public void setSpeed(double speed) {
    speedModel.setValue(Math.max(DEFAULT_MIN, Math.min(speed, DEFAULT_MAX)));
  }

  protected void updateSpeed() {
    if (!driven) {
      control.speedChanged(getSpeed());
    }
  }

  public SpinnerNumberModel getSpeedModel() {
    return speedModel;
  }

  public void setSweeping(boolean sweep) {
    control.sweepChanged(sweep);
  }
}
