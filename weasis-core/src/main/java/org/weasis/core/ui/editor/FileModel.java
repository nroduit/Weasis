/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.Option;
import org.weasis.core.api.command.Options;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.explorer.model.AbstractFileModel;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.net.ClosableURLConnection;
import org.weasis.core.api.net.FileServerPolicy;
import org.weasis.core.api.net.NetworkUtil;
import org.weasis.core.api.net.URLParameters;
import org.weasis.core.util.FileUtil;

// TODO required to change the static ref
// @org.osgi.service.component.annotations.Component(immediate = false, property = {
//    CommandProcessor.COMMAND_SCOPE + "=image", CommandProcessor.COMMAND_FUNCTION + "=get",
//    CommandProcessor.COMMAND_FUNCTION + "=close" }, service = FileModel.class)
public class FileModel extends AbstractFileModel {
  private static final Logger LOGGER = LoggerFactory.getLogger(FileModel.class);

  public static final Path IMAGE_CACHE_DIR =
      AppProperties.buildAccessibleTempDirectory(AppProperties.CACHE_NAME, "image");

  private Path getFile(String url) {
    Path outFile;
    try (ClosableURLConnection http = NetworkUtil.getUrlConnection(url, URLParameters.DEFAULT);
        InputStream in = http.getInputStream()) {
      outFile = Files.createTempFile(IMAGE_CACHE_DIR, "img_", FileUtil.getExtension(url));
      LOGGER.debug("Start to download image {} to {}.", url, outFile);
      FileUtil.writeStreamWithIOException(in, outFile);
    } catch (IOException e) {
      LOGGER.error("Dowloading image", e);
      return null;
    }
    return outFile;
  }

  @Override
  public void get(String[] argv) throws IOException {
    final String[] usage = {
      "Load images remotely or locally", // NON-NLS
      "Usage: image:get ([-f file]... [-u url]...)", // NON-NLS
      "  -f --file=FILE     open an image from a file", // NON-NLS
      "  -u --url=URL       open an image from an URL", // NON-NLS
      "  --link             the command comes from a weasis:// link (set by the launcher)", // NON-NLS
      "  -? --help          show help" // NON-NLS
    };

    final Option opt = Options.compile(usage).parse(argv);
    final List<String> fargs = opt.getList("file"); // NON-NLS
    final List<String> uargs = opt.getList("url"); // NON-NLS

    if (opt.isSet("help") || (fargs.isEmpty() && uargs.isEmpty())) { // NON-NLS
      opt.usage();
      return;
    }
    if (opt.isSet("link") // NON-NLS
        && !Stream.concat(fargs.stream(), uargs.stream())
            .allMatch(FileServerPolicy.get()::allows)) {
      return;
    }
    GuiExecutor.execute(
        () -> {
          AbstractFileModel dataModel = ViewerPluginBuilder.DefaultDataModel;
          dataModel.firePropertyChange(
              new ObservableEvent(ObservableEvent.BasicAction.SELECT, dataModel, null, dataModel));
          if (opt.isSet("file")) { // NON-NLS
            fargs.stream()
                .map(Path::of)
                .filter(Files::isRegularFile)
                .forEach(
                    f -> ViewerPluginBuilder.openInDefaultViewer(f, ViewerOpenOptions.defaults()));
          }
          if (opt.isSet("url")) { // NON-NLS
            uargs.stream()
                .map(this::getFile)
                .forEach(
                    f -> ViewerPluginBuilder.openInDefaultViewer(f, ViewerOpenOptions.defaults()));
          }
        });
  }
}
