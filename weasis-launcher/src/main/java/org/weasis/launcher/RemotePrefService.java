/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.launcher;

import com.formdev.flatlaf.util.SystemInfo;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import org.slf4j.LoggerFactory;
import org.weasis.pref.OriginPolicy;

public class RemotePrefService {
  private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(RemotePrefService.class);

  public static final String P_REMOTE_PREF_USER = "user"; // NON-NLS
  public static final String P_REMOTE_PREF_PROFILE = "profile"; // NON-NLS

  private static final String TEXT_X_JAVA_PROP = "text/x-java-properties"; // NON-NLS

  private final String remotePrefURL;
  private final String user;
  private final String profile;
  private final boolean localSessionUser;
  private final boolean storeLocalSession;

  public RemotePrefService(
      String url, Map<String, String> serverProp, String user, String profile) {
    this.remotePrefURL = Objects.requireNonNull(url);
    this.user = getUserName(Objects.requireNonNull(user));
    this.localSessionUser = Utils.emptyToFalse(serverProp.get("weasis.pref.local.session"));
    this.storeLocalSession = Utils.emptyToFalse(serverProp.get("weasis.pref.store.local.session"));
    this.profile = Objects.requireNonNull(profile);
  }

  private static String getUserName(String user) {
    return SystemInfo.isWindows ? user.trim().toUpperCase() : user.trim();
  }

  public final String getUser() {
    return user;
  }

  public String getProfile() {
    return profile;
  }

  public boolean isLocalSessionUser() {
    return localSessionUser;
  }

  private String getEncodedValue(String val) {
    return URLEncoder.encode(val, StandardCharsets.UTF_8);
  }

  private String getRemoteLauncherUrl() {
    return String.format(
        "%s?%s=%s&%s=%s", // NON-NLS
        remotePrefURL,
        P_REMOTE_PREF_USER,
        getEncodedValue(user),
        P_REMOTE_PREF_PROFILE,
        getEncodedValue(profile));
  }

  public Properties readLauncherPref(Properties props) throws IOException {
    Properties p = props == null ? new Properties() : props;
    if (!localSessionUser || storeLocalSession) {
      readRemoteProperties(p);
    }
    return p;
  }

  private void readRemoteProperties(Properties props) throws IOException {
    String remoteURL = getRemoteLauncherUrl();
    URLConnection prefSv = FileUtil.getAdaptedConnection(OriginPolicy.toUrl(remoteURL), false);
    prefSv.setRequestProperty("Accept", TEXT_X_JAVA_PROP);
    prefSv.setConnectTimeout(7000);
    prefSv.setReadTimeout(10000);
    // Do not write if not content (HTTP_NO_CONTENT)
    if (FileUtil.followRedirects(prefSv) instanceof HttpURLConnection httpURLConnection
        && httpURLConnection.getResponseCode() == HttpURLConnection.HTTP_OK) {
      try (InputStream is = httpURLConnection.getInputStream()) {
        props.load(is);
      } catch (Exception e) {
        LOGGER.error("Loading {}", remoteURL, e);
      }
    }
  }
}
