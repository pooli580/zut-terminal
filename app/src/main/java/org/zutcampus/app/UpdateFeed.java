package org.zutcampus.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

/**
 * Resolves the newest release through three independent channels, because on
 * mainland networks api.github.com is often rate limited (403, 60 requests
 * per hour per shared IP) or outright unreachable:
 *
 * <ol>
 *   <li>GitHub Releases API — authoritative, carries the asset digest;</li>
 *   <li>jsDelivr CDN serving {@code update.json} on main and the APK on the
 *       release tag — domestic-friendly edge nodes, no API quota;</li>
 *   <li>the {@code releases/latest} HTML redirect — quota free, tag only,
 *       so it can point at the release page but not download in-app.</li>
 * </ol>
 */
final class UpdateFeed {
    private static final String REPOSITORY = "pooli580/zut-terminal";
    private static final String RELEASES = "https://github.com/" + REPOSITORY + "/releases/";
    private static final int MAX_RESPONSE_BYTES = 256 * 1024;
    private static final int TIMEOUT = 8000;
    private static final String[] CDN_HOSTS = {
            "https://cdn.jsdelivr.net/gh/", "https://fastly.jsdelivr.net/gh/"};
    private static final Pattern TAG_IN_LOCATION =
            Pattern.compile("releases/tag/(v?[0-9]{1,9}\\.[0-9]{1,9}\\.[0-9]{1,9})$");

    record Release(String tag, VersionTag version, String apkUrl, String sha256) {
        String page() {
            return RELEASES + "tag/" + tag;
        }
    }

    static Release latest() throws IOException, JSONException {
        List<String> failures = new ArrayList<>();
        try {
            return fromApi();
        } catch (IOException | JSONException error) {
            failures.add("接口：" + describe(error));
        }
        try {
            return fromCdn();
        } catch (IOException | JSONException error) {
            failures.add("备用源：" + describe(error));
        }
        try {
            return fromRedirect();
        } catch (IOException error) {
            failures.add("发布页：" + describe(error));
        }
        throw new IOException(join(failures));
    }

    static Release fromApi() throws IOException, JSONException {
        URL endpoint = new URL("https://api.github.com/repos/" + REPOSITORY + "/releases/latest");
        return parse(new JSONObject(fetch(endpoint)));
    }

    static Release fromCdn() throws IOException, JSONException {
        IOException failure = null;
        for (String host : CDN_HOSTS) {
            try {
                URL endpoint = new URL(host + REPOSITORY + "@main/update.json");
                return parseUpdate(new JSONObject(fetch(endpoint)));
            } catch (IOException error) {
                failure = error;
            }
        }
        throw failure == null ? new IOException("没有可用的备用源") : failure;
    }

    static Release fromRedirect() throws IOException {
        URL endpoint = new URL(RELEASES + "latest");
        HttpsURLConnection connection = (HttpsURLConnection) endpoint.openConnection();
        connection.setRequestProperty("User-Agent", "ZutTerminal-Android");
        connection.setConnectTimeout(TIMEOUT);
        connection.setReadTimeout(TIMEOUT);
        connection.setInstanceFollowRedirects(false);
        try {
            int code = connection.getResponseCode();
            if (code < 300 || code >= 400) throw new IOException("HTTP " + code);
            String location = connection.getHeaderField("Location");
            if (location == null) throw new IOException("缺少跳转地址");
            String tag = tagFromLocation(location);
            if (tag == null) throw new IOException("跳转地址不含版本号");
            return new Release(tag, VersionTag.parse(tag), null, "");
        } finally {
            connection.disconnect();
        }
    }

    static String tagFromLocation(String location) {
        Matcher match = TAG_IN_LOCATION.matcher(location);
        return match.find() ? match.group(1) : null;
    }

    static Release parse(JSONObject data) throws JSONException {
        if (data.optBoolean("draft") || data.optBoolean("prerelease")) {
            throw new JSONException("Expected a stable release");
        }
        String tag = data.getString("tag_name");
        VersionTag version = VersionTag.parse(tag);
        String apkName = apkName(tag);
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

    static Release parseUpdate(JSONObject data) throws JSONException {
        String tag = data.getString("tag");
        VersionTag version;
        try {
            version = VersionTag.parse(tag);
        } catch (IllegalArgumentException invalid) {
            throw new JSONException("无效的版本号：" + tag);
        }
        String checksum = data.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
        if (!checksum.matches("[0-9a-f]{64}")) checksum = "";
        return new Release(tag, version, cdnApkUrl(tag), checksum);
    }

    static String digest(JSONObject asset) {
        String value = asset.optString("digest", "").trim().toLowerCase(Locale.ROOT);
        if (!value.startsWith("sha256:")) return "";
        String checksum = value.substring(7);
        return checksum.matches("[0-9a-f]{64}") ? checksum : "";
    }

    static String apkName(String tag) {
        return "ZutTerminal-" + tag + ".apk";
    }

    static String cdnApkUrl(String tag) {
        return CDN_HOSTS[0] + REPOSITORY + "@" + tag + "/" + apkName(tag);
    }

    static String releasesPage() {
        return RELEASES + "latest";
    }

    private static String fetch(URL endpoint) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) endpoint.openConnection();
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "ZutTerminal-Android");
        connection.setConnectTimeout(TIMEOUT);
        connection.setReadTimeout(TIMEOUT);
        connection.setInstanceFollowRedirects(false);
        try {
            if (connection.getResponseCode() != 200) {
                throw new IOException("HTTP " + connection.getResponseCode());
            }
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int size;
                while ((size = input.read(buffer)) != -1) {
                    if (output.size() + size > MAX_RESPONSE_BYTES) {
                        throw new IOException("响应超过大小限制");
                    }
                    output.write(buffer, 0, size);
                }
                return output.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            connection.disconnect();
        }
    }

    private static String describe(Exception error) {
        String text = error.getMessage();
        if (text == null || text.isEmpty()) text = error.getClass().getSimpleName();
        if (error instanceof UnknownHostException) return "无法解析 " + text;
        if (error instanceof SocketTimeoutException) return "连接超时";
        if (error instanceof ConnectException) return "无法连接";
        return text;
    }

    private static String join(List<String> failures) {
        StringBuilder text = new StringBuilder();
        for (String failure : failures) {
            if (text.length() > 0) text.append("；");
            text.append(failure);
        }
        return text.toString();
    }

    private UpdateFeed() {}
}
