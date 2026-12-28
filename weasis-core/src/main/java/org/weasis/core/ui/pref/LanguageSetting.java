/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.pref;

import java.awt.Component;
import java.awt.FlowLayout;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Arrays;
import java.util.Locale;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTextPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.GuiUtils.IconColor;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.Bundles;
import org.weasis.launcher.UiOrientation;

public class LanguageSetting extends AbstractItemDialogPage {
  private static final Logger LOGGER = LoggerFactory.getLogger(LanguageSetting.class);

  public static final String PAGE_NAME = Messages.getString("GeneralSetting.language");

  private final JTextPane textPane = new JTextPane();
  private final RestartNotice restartNotice = new RestartNotice("language"); // NON-NLS
  private boolean ready;
  private final JLabel labelLocale =
      new JLabel(Bundles.field(Messages.getString("GeneralSetting.language")));
  private final JLabel labelLocale2 =
      new JLabel(Bundles.field(Messages.getString("GeneralSetting.language.data")));
  private final JLabel labelOrientation =
      new JLabel(Bundles.field(Messages.getString("GeneralSetting.orientation")));
  private final JComboBox<String> comboBoxOrientation =
      new JComboBox<>(new String[] {UiOrientation.AUTO, UiOrientation.LTR, UiOrientation.RTL});

  private final JLocaleFormat comboBoxFormat =
      new JLocaleFormat() {
        @Override
        public void valueHasChanged() {
          textPane.setText(getText());
          followRestart();
        }
      };
  private final JLocaleLanguage comboBoxLang =
      new JLocaleLanguage() {
        @Override
        public void valueHasChanged() {
          comboBoxFormat.refresh();
          followRestart();
        }
      };

  public LanguageSetting() {
    super(PAGE_NAME, 101);

    try {
      jbInit();
      initialize();
      comboBoxLang.addItemListener(comboBoxLang);
    } catch (Exception e) {
      LOGGER.error("Cannot initialize GeneralSetting", e);
    }
  }

  private void jbInit() {
    GuiUtils.setPreferredWidth(comboBoxLang, 300, 150);
    GuiUtils.setPreferredWidth(comboBoxFormat, 300, 150);
    add(
        GuiUtils.getFlowLayoutPanel(
            FlowLayout.LEADING,
            ITEM_SEPARATOR_SMALL,
            ITEM_SEPARATOR_LARGE,
            labelLocale,
            comboBoxLang));
    add(
        GuiUtils.getFlowLayoutPanel(
            FlowLayout.LEADING,
            ITEM_SEPARATOR_SMALL,
            ITEM_SEPARATOR,
            labelLocale2,
            comboBoxFormat));
    comboBoxOrientation.setRenderer(
        new DefaultListCellRenderer() {
          @Override
          public Component getListCellRendererComponent(
              JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
            String text = Messages.getString("GeneralSetting.orientation." + value); // NON-NLS
            return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
          }
        });
    comboBoxOrientation.addActionListener(
        e -> {
          GuiUtils.getUICore()
              .getSystemPreferences()
              .setProperty(
                  UiOrientation.PREFERENCE, (String) comboBoxOrientation.getSelectedItem());
          followRestart();
        });
    add(
        GuiUtils.getFlowLayoutPanel(
            FlowLayout.LEADING,
            ITEM_SEPARATOR_SMALL,
            ITEM_SEPARATOR,
            labelOrientation,
            comboBoxOrientation));
    add(GuiUtils.getFlowLayoutPanel(ITEM_SEPARATOR_SMALL, ITEM_SEPARATOR, restartNotice));
    textPane.setPreferredSize(GuiUtils.getDimension(300, 150));
    textPane.setContentType("text/html");
    textPane.setEditable(false);
    textPane.addHyperlinkListener(GuiUtils.buildHyperlinkListener());
    add(textPane);

    // Do not add an element for margin, this lets the text pane grow
    getProperties().setProperty(PreferenceDialog.KEY_SHOW_RESTORE, Boolean.TRUE.toString());
    getProperties().setProperty(PreferenceDialog.KEY_HELP, "workstation/locale/"); // NON-NLS
  }

  private String getText() {
    ZonedDateTime now = ZonedDateTime.now(ZoneId.systemDefault());

    int translationPercentage = 100;
    if (comboBoxLang.getSelectedItem() instanceof JLocalePercentage jLocalePercentage) {
      translationPercentage = jLocalePercentage.getPercentage();
    }

    // Base formatted HTML
    String baseText =
        """
            <html>
              <h3>%s</h3>
              <font size="-1">
              %s (%s): %s<BR>
              %2$s (%s): %s<BR>
              %2$s (%s): %s<BR>
              %2$s (%s): %s<BR>
              %s: %s
              </font>
            </html>
            """
            .formatted(
                Messages.getString("GeneralSetting.regionalTitle"),
                Messages.common("date"),
                Messages.getString("GeneralSetting.short"),
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(now),
                Messages.getString("GeneralSetting.medium"),
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).format(now),
                Messages.getString("GeneralSetting.long"),
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG).format(now),
                Messages.getString("GeneralSetting.full"),
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.FULL).format(now),
                Messages.getString("GeneralSetting.nb"),
                NumberFormat.getNumberInstance().format(2543456.3465));

    // Append translation note if the translation percentage is less than 100%
    if (translationPercentage < 100) {
      String transifexUrl = "https://app.transifex.com/weasis/weasis/";
      String translationNote =
          """
                <p><font color="%s">%s</font></p>
                """
              .formatted(
                  IconColor.ACTIONS_BLUE.getHtmlCode(),
                  Bundles.labeled(
                      Messages.format("GeneralSetting.translation.msg", translationPercentage),
                      "<a href=\"%s\">%s</a>".formatted(transifexUrl, transifexUrl)));

      baseText = baseText.replace("</html>", translationNote + "</html>");
    }

    return baseText;
  }

  protected void initialize() {
    WProperties preferences = GuiUtils.getUICore().getSystemPreferences();
    comboBoxLang.selectLocale(preferences.getProperty("locale.lang.code"));
    comboBoxFormat.selectLocale();
    String orientation = preferences.getProperty(UiOrientation.PREFERENCE, UiOrientation.AUTO);
    comboBoxOrientation.setSelectedItem(
        switch (orientation) {
          case UiOrientation.LTR, UiOrientation.RTL -> orientation;
          default -> UiOrientation.AUTO;
        });
    textPane.setText(getText());
    ready = true;
    followRestart();
  }

  private void followRestart() {
    if (ready) {
      restartNotice.follow(
          Arrays.asList(
              comboBoxLang.getSelectedItem(),
              comboBoxFormat.getSelectedItem(),
              comboBoxOrientation.getSelectedItem()));
    }
  }

  @Override
  public void closeAdditionalWindow() {
    // save preferences
    GuiUtils.getUICore().saveSystemPreferences();
  }

  @Override
  public void resetToDefaultValues() {
    WProperties preferences = GuiUtils.getUICore().getSystemPreferences();
    preferences.resetProperty("locale.lang.code", "en"); // NON-NLS
    // Reset cache of locale format
    Locale.setDefault(Locale.ENGLISH);
    // The base.json value, else the default of the launcher: the format of the operating system
    preferences.resetProperty("locale.format.code", "system"); // NON-NLS
    preferences.resetProperty(UiOrientation.PREFERENCE, UiOrientation.AUTO);

    initialize();
  }
}
