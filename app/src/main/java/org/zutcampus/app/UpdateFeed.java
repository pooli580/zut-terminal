package org.zutcampus.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;

final class UpdateFeed {
    private static final String REPOSITORY = "pooli580/zut-terminal";
    private static final String RELEASES = "https://github.com/" + REPOSITORY + "/releases/";
    private static final int MAX_RESPONSE_BYTES = 256 * 1024;

    record Release(String tag, VersionTag version, String apkUrl, String sha256) {
        String page() {
            return RELEASES + "tag/" + tag;
        }
    }

    static Release latest() throws IOException, JSONException {
        URL endpoint = new URL("https://api.github.com/repos/" + REPOSITORY + "/releases/latest");
        HttpsURLConnection connection = (HttpsURLConnection) endpoint.openConnection();
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "ZutTerminal-Android");
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(8000);
        connection.setInstanceFollowRedirects(false);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Cannot fetch the latest release");
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int size;
                while ((size = input.read(buffer)) != -1) {
                    if (output.size() + size > MAX_RESPONSE_BYTES) throw new IOException("Response too large");
                    output.write(buffer, 0, size);
                }
                return parse(new JSONObject(output.toString(StandardCharsets.UTF_8.name())));
            }
        } finally {
            connection.disconnect();
        }
    }

    static Release parse(JSONObject data) throws JSONException {
        if (data.optBoolean("draft") || data.optBoolean("prerelease")) {
            throw new JSONException("Expected a stable release");
        }
        String tag = data.getString("tag_name");
        VersionTag version = VersionTag.parse(tag);
        String apkName = "ZutTerminal-" + tag + ".apk";
        String expectedUrl = RELEASES + "download/" + tag + "/" + apkName;
        JSONArray assets = data.optJSONArray("assets");
        if (assets != null) {
            for (int index = 0; index < assets.length(); index++) {
                JSONObject asset = assets.optJSONObject(index);
                if (asset != null && apkName.equals(asset.optString("name"))
                        && "uploaded".equals(asset.optString("state"))
                        && asset.optLong("size") > 0
                        && expectedUrl.equals(asset.optString("browser_download_url"))) {
                    return new Release(tag, version, expectedUrl, digest(asset));
                }
            }
        }
        return new Release(tag, version, null, "");
    }

    static String digest(JSONObject asset) {
        String value = asset.optString("digest", "").trim().toLowerCase(Locale.ROOT);
        if (!value.startsWith("sha256:")) return "";
        String checksum = value.substring(7);
        return checksum.matches("[0-9a-f]{64}") ? checksum : "";
    }

    static String releasesPage() {
        return RELEASES + "latest";
    }

    private UpdateFeed() {}
}
