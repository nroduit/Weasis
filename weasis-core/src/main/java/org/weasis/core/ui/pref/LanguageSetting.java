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

import java.awt.FlowLayout;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import javax.swing.JLabel;
import javax.swing.JTextPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.GuiUtils.IconColor;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.Bundles;

public class LanguageSetting extends AbstractItemDialogPage {
  private static final Logger LOGGER = LoggerFactory.getLogger(LanguageSetting.class);

  public static final String PAGE_NAME = Messages.getString("GeneralSetting.language");

  private final JTextPane textPane = new JTextPane();
  private final JLabel labelLocale =
      new JLabel(Bundles.field(Messages.getString("GeneralSetting.language")));
  private final JLabel labelLocale2 =
      new JLabel(Bundles.field(Messages.getString("GeneralSetting.language.data")));

  private final JLocaleFormat comboBoxFormat =
      new JLocaleFormat() {
        @Override
        public void valueHasChanged() {
          textPane.setText(getText());
        }
      };
  private final JLocaleLanguage comboBoxLang =
      new JLocaleLanguage() {
        @Override
        public void valueHasChanged() {
          comboBoxFormat.refresh();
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
    textPane.setPreferredSize(GuiUtils.getDimension(300, 150));
    textPane.setContentType("text/html");
    textPane.setEditable(false);
    textPane.addHyperlinkListener(GuiUtils.buildHyperlinkListener());
    add(textPane);

    // Do not add an element for margin, this lets the text pane grow
    getProperties().setProperty(PreferenceDialog.KEY_SHOW_RESTORE, Boolean.TRUE.toString());
    getProperties().setProperty(PreferenceDialog.KEY_HELP, "locale"); // NON-NLS
  }

  private String getText() {
    ZonedDateTime now = ZonedDateTime.now(ZoneId.systemDefault());

    int translationPercentage = 100;
    if (comboBoxLang.getSelectedItem() instanceof JLocalePercentage jLocalePercentage) {
      translationPercentage = jLocalePercentage.getPercentage();
    }

    // Base formatted HTML
    String date = Messages.getString("GeneralSetting.date");
    String baseText =
        """
            <html>
              <h3>%s</h3>
              <font size="-1">
              %s<BR>
              %s<BR>
              %s<BR>
              %s<BR>
              %s
              </font>
              <p><font color="%s">%s</font></p>
            </html>
            """
            .formatted(
                Messages.getString("GeneralSetting.regionalTitle"),
                dateLine(date, "GeneralSetting.short", FormatStyle.SHORT, now),
                dateLine(date, "GeneralSetting.medium", FormatStyle.MEDIUM, now),
                dateLine(date, "GeneralSetting.long", FormatStyle.LONG, now),
                dateLine(date, "GeneralSetting.full", FormatStyle.FULL, now),
                Bundles.labeled(
                    Messages.getString("GeneralSetting.nb"),
                    NumberFormat.getNumberInstance().format(2543456.3465)),
                IconColor.ACTIONS_RED.getHtmlCode(),
                Messages.getString("GeneralSetting.alertNote"));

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
                      Bundles.format(
                          Messages.getString("GeneralSetting.translation.msg"),
                          translationPercentage),
                      "<a href=\"%s\">%s</a>".formatted(transifexUrl, transifexUrl)));

      baseText = baseText.replace("</html>", translationNote + "</html>");
    }

    return baseText;
  }

  private static String dateLine(
      String date, String styleKey, FormatStyle style, ZonedDateTime now) {
    return Bundles.labeled(
        date + " (" + Messages.getString(styleKey) + ")",
        DateTimeFormatter.ofLocalizedDateTime(style).format(now));
  }

  protected void initialize() {
    WProperties preferences = GuiUtils.getUICore().getSystemPreferences();
    comboBoxLang.selectLocale(preferences.getProperty("locale.lang.code"));
    comboBoxFormat.selectLocale();
    textPane.setText(getText());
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
    // Reset format to the base.json value or null (default system value)
    preferences.resetProperty("locale.format.code", null);

    initialize();
  }
}
