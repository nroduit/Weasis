/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import java.awt.Component;
import java.net.URL;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Set;
import javax.swing.text.AttributeSet;
import javax.swing.text.ComponentView;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.StyleConstants;
import javax.swing.text.View;
import javax.swing.text.ViewFactory;
import javax.swing.text.html.CSS;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLDocument;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;

/**
 * The HTML kit of a page built from data that comes from outside (a DICOM file, a server). The
 * default kit of Swing creates the Java component named by an {@code <object>} tag and calls its
 * setters, builds form controls and frames, and downloads the images and the style sheets of any
 * address. This kit shows none of them: the values of the page must still be escaped, this is the
 * second barrier.
 */
public class SafeHtmlKit extends HTMLEditorKit {

  private static final Set<HTML.Tag> BLOCKED =
      Set.of(
          HTML.Tag.OBJECT,
          HTML.Tag.APPLET,
          HTML.Tag.FRAME,
          HTML.Tag.INPUT,
          HTML.Tag.SELECT,
          HTML.Tag.TEXTAREA);

  private final transient ViewFactory factory = new SafeFactory();

  @Override
  public ViewFactory getViewFactory() {
    return factory;
  }

  @Override
  public Document createDefaultDocument() {
    StyleSheet styles = new LocalStyleSheet();
    styles.addStyleSheet(getStyleSheet());
    HTMLDocument doc = new HTMLDocument(styles);
    doc.setParser(getParser());
    doc.setAsynchronousLoadPriority(4);
    doc.setTokenThreshold(100);
    return doc;
  }

  /** Whether the kit shows nothing for this element. */
  static boolean isBlocked(Element elem) {
    Object name = elem.getAttributes().getAttribute(StyleConstants.NameAttribute);
    if (name instanceof HTML.Tag tag) {
      if (tag == HTML.Tag.IMG) {
        return !isEmbeddedImage(elem.getAttributes().getAttribute(HTML.Attribute.SRC));
      }
      return BLOCKED.contains(tag);
    }
    return false;
  }

  /** An image of the application itself, never one of a server, a folder or a network share. */
  static boolean isEmbeddedImage(Object src) {
    if (src instanceof String s) {
      String location = s.strip().toLowerCase(Locale.ROOT);
      // "jar:file://server/share" is a network share
      return (location.startsWith("jar:file:/") && !location.startsWith("jar:file://")) // NON-NLS
          || location.startsWith("bundle:") // NON-NLS
          || location.startsWith("bundleresource:"); // NON-NLS
    }
    return false;
  }

  /** The styles of the page itself: it imports no other sheet and loads no image. */
  private static final class LocalStyleSheet extends StyleSheet {
    @Override
    public void importStyleSheet(URL url) {
      // The page has all its styles
    }

    @Override
    public BoxPainter getBoxPainter(AttributeSet a) {
      return super.getBoxPainter(new WithoutImages(a));
    }

    @Override
    public ListPainter getListPainter(AttributeSet a) {
      return super.getListPainter(new WithoutImages(a));
    }
  }

  /** The attributes of a view without the images of its style. */
  private record WithoutImages(AttributeSet set) implements AttributeSet {
    private static boolean isImage(Object name) {
      return name == CSS.Attribute.BACKGROUND_IMAGE || name == CSS.Attribute.LIST_STYLE_IMAGE;
    }

    @Override
    public Object getAttribute(Object key) {
      return isImage(key) ? null : set.getAttribute(key);
    }

    @Override
    public boolean isDefined(Object name) {
      return !isImage(name) && set.isDefined(name);
    }

    @Override
    public int getAttributeCount() {
      return set.getAttributeCount();
    }

    @Override
    public boolean isEqual(AttributeSet attr) {
      return set.isEqual(attr);
    }

    @Override
    public AttributeSet copyAttributes() {
      return new WithoutImages(set.copyAttributes());
    }

    @Override
    public Enumeration<?> getAttributeNames() {
      return set.getAttributeNames();
    }

    @Override
    public boolean containsAttribute(Object name, Object value) {
      return !isImage(name) && set.containsAttribute(name, value);
    }

    @Override
    public boolean containsAttributes(AttributeSet attributes) {
      return set.containsAttributes(attributes);
    }

    @Override
    public AttributeSet getResolveParent() {
      return set.getResolveParent();
    }
  }

  private static final class SafeFactory extends HTMLFactory {
    @Override
    public View create(Element elem) {
      if (isBlocked(elem)) {
        return new ComponentView(elem) {
          @Override
          protected Component createComponent() {
            return null;
          }
        };
      }
      return super.create(elem);
    }
  }
}
