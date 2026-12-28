/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.service;

import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Properties;
import java.util.prefs.Preferences;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.util.GzipManager;
import org.weasis.core.util.StringUtil;

public class WProperties extends Properties {

  private static final Logger LOGGER = LoggerFactory.getLogger(WProperties.class);

  private final transient Map<String, String> appProps;
  private final transient SiteValues siteValues;

  public WProperties() {
    this(null);
  }

  public WProperties(Map<String, String> appProps) {
    this.appProps = appProps;
    this.siteValues = new SiteValues(appProps);
  }

  @Override
  public synchronized Object setProperty(String key, String value) {
    // Limit value size to 64KB, issue with cyclic paths
    if (isValid(key, value) && value.length() < 65536) {
      return super.setProperty(key, value);
    }
    return null;
  }

  // Get value from: 1) Local preferences 2) Java System properties 3) base.json
  @Override
  public String getProperty(String key) {
    String value = super.getProperty(key);
    if (value == null) {
      value = getSiteValue(key);
    }
    return value;
  }

  private String getSiteValue(String key) {
    return siteValues == null ? null : siteValues.get(key); // null while the super constructor runs
  }

  private String getAppString(String key) {
    return appProps == null ? null : appProps.get(key);
  }

  /** Sets the value back to the one of the site, else to the default value. */
  public void resetProperty(String key, String defaultValue) {
    if (isKeyValid(key)) {
      String value = getSiteValue(key);
      if (value == null) {
        value = defaultValue;
      }
      if (isValid(key, value) && value.length() < 65536) {
        this.put(key, value);
      }
    }
  }

  // Special property propagated through the launcher system properties
  public void resetServiceProperty(String key, String defaultValue) {
    if (isKeyValid(key)) {
      String value = System.getProperty(key, null);
      if (value == null) {
        value = getAppString("def." + key);
        if (value == null) {
          value = defaultValue;
        }
      }
      if (isValid(key, value) && value.length() < 65536) {
        this.put(key, value);
      }
    }
  }

  public void putIntProperty(String key, int value) {
    if (isKeyValid(key)) {
      this.put(key, String.valueOf(value));
    }
  }

  public int getIntProperty(String key, int def) {
    int result = def;
    if (isKeyValid(key)) {
      final String value = this.getProperty(key);
      if (value != null) {
        try {
          result = Integer.parseInt(value);
        } catch (NumberFormatException ignore) {
          // return the default value
        }
      }
    }
    return result;
  }

  public void putLongProperty(String key, long value) {
    if (isKeyValid(key)) {
      this.put(key, String.valueOf(value));
    }
  }

  public long getLongProperty(String key, long def) {
    long result = def;
    if (isKeyValid(key)) {
      final String value = this.getProperty(key);
      if (value != null) {
        try {
          result = Long.parseLong(value);
        } catch (NumberFormatException ignore) {
          // return the default value
        }
      }
    }
    return result;
  }

  public void putBooleanProperty(String key, boolean value) {
    if (isKeyValid(key)) {
      this.put(key, String.valueOf(value));
    }
  }

  public boolean getBooleanProperty(String key, boolean def) {
    boolean result = def;
    if (isKeyValid(key)) {
      final String value = this.getProperty(key);
      if (value != null) {
        if (Boolean.TRUE.toString().equalsIgnoreCase(value)) {
          result = true;
        } else if (Boolean.FALSE.toString().equalsIgnoreCase(value)) {
          result = false;
        }
      }
    }
    return result;
  }

  public void putFloatProperty(String key, float value) {
    if (isKeyValid(key)) {
      this.put(key, String.valueOf(value));
    }
  }

  public float getFloatProperty(String key, float def) {
    float result = def;
    if (isKeyValid(key)) {
      final String value = this.getProperty(key);
      if (value != null) {
        try {
          result = Float.parseFloat(value);
        } catch (NumberFormatException ignore) {
          // return the default value
        }
      }
    }
    return result;
  }

  public void putDoubleProperty(String key, double value) {
    if (isKeyValid(key)) {
      this.put(key, String.valueOf(value));
    }
  }

  public double getDoubleProperty(String key, double def) {
    double result = def;
    if (isKeyValid(key)) {
      final String value = this.getProperty(key);
      if (value != null) {
        try {
          result = Double.parseDouble(value);
        } catch (NumberFormatException ignore) {
          // return the default value
        }
      }
    }
    return result;
  }

  public Color getColorProperty(String key) {
    return hexadecimal2Color(this.getProperty(key));
  }

  public Color getColorProperty(String key, Color defaultColor) {
    String val = this.getProperty(key);
    if (!StringUtil.hasText(val)) {
      return defaultColor;
    }
    return hexadecimal2Color(val);
  }

  public void putColorProperty(String key, Color color) {
    if (isValid(key, color)) {
      this.put(key, color2Hexadecimal(color, true));
    }
  }

  public void putByteArrayProperty(String key, byte[] value) {
    if (isKeyValid(key)) {
      try {
        String val = StringUtil.EMPTY_STRING;
        if (value != null && value.length > 0) {
          val =
              new String(
                  Base64.getEncoder().encode(GzipManager.gzipCompressToByte(value)),
                  StandardCharsets.UTF_8);
        }
        this.put(key, val);
      } catch (IOException e) {
        LOGGER.error("Set byte property", e);
      }
    }
  }

  public byte[] getByteArrayProperty(String key, byte[] def) {
    byte[] result = def;
    if (isKeyValid(key)) {
      String value = this.getProperty(key);
      if (StringUtil.hasText(value)) {
        try {
          var bytes = value.getBytes(StandardCharsets.UTF_8); // NOSONAR hasText does the job
          result = GzipManager.gzipUncompressToByte(Base64.getDecoder().decode(bytes));
        } catch (IOException e) {
          LOGGER.error("Get byte property", e);
        }
      }
    }
    return result;
  }

  private static boolean isValid(String key, Object value) {
    return key != null && value != null;
  }

  private static boolean isKeyValid(String key) {
    return key != null;
  }

  public static String color2Hexadecimal(Color c, boolean alpha) {
    int val;
    if (c == null) {
      val = 0;
    } else {
      if (alpha) {
        val = c.getRGB();
      } else {
        val = c.getRGB() & 0x00ffffff;
      }
    }
    return Integer.toHexString(val);
  }

  public static Color hexadecimal2Color(String hexColor) {
    int intValue = 0xff000000;

    try {
      if (hexColor != null && hexColor.length() > 6) {
        intValue = (int) (Long.parseLong(hexColor, 16));
      } else if (hexColor != null) {
        intValue |= Integer.parseInt(hexColor, 16);
      }
    } catch (NumberFormatException e) {
      LOGGER.error("Cannot parse color {} into int", hexColor);
    }
    return new Color(intValue, true);
  }

  public static void setProperty(
      WProperties properties, String key, Preferences prefNode, String defaultValue) {
    if (properties != null && key != null) {
      String val = prefNode.get(key, null);
      if (val == null) {
        val = properties.getProperty(key, defaultValue);
      }
      properties.setProperty(key, val);
    }
  }
}
