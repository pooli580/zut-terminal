package org.zutcampus.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class UpdateFeedTest {
    @Test
    public void comparesVersionPartsNumerically() {
        assertTrue(VersionTag.parse("v0.2.10").compareTo(VersionTag.parse("0.2.9")) > 0);
        assertTrue(VersionTag.parse("v1.0.0").compareTo(VersionTag.parse("0.99.99")) > 0);
        assertEquals(0, VersionTag.parse("v0.2.1").compareTo(VersionTag.parse("0.2.1")));
    }

    @Test
    public void monitorUsesTheExpectedRepositoryReleasePage() throws Exception {
        UpdateFeed.Release release = UpdateFeed.parse(new JSONObject(
                "{\"tag_name\":\"v0.2.1\",\"html_url\":\"https://example.test/ignored\"}"));
        assertEquals("https://github.com/pooli580/zut-terminal/releases/tag/v0.2.1", release.page());
    }

    @Test
    public void previewAndUnexpectedTagsAreNotTreatedAsUpdates() {
        assertThrows(JSONException.class, () -> UpdateFeed.parse(new JSONObject(
                "{\"tag_name\":\"v0.3.0\",\"prerelease\":true}")));
        assertThrows(IllegalArgumentException.class, () -> UpdateFeed.parse(new JSONObject(
                "{\"tag_name\":\"v0.3.0-dev\"}")));
    }

    @Test
    public void acceptsOnlyTheUploadedApkForThatRelease() throws Exception {
        String url = "https://github.com/pooli580/zut-terminal/releases/download/v0.2.3/ZutTerminal-v0.2.3.apk";
        JSONObject apk = new JSONObject().put("name", "ZutTerminal-v0.2.3.apk")
                .put("size", 123).put("state", "uploaded").put("browser_download_url", url);
        JSONObject release = new JSONObject().put("tag_name", "v0.2.3")
                .put("assets", new JSONArray().put(new JSONObject().put("name", "SHA256SUMS")).put(apk));
        assertEquals(url, UpdateFeed.parse(release).apkUrl());

        apk.put("browser_download_url", url.replace("pooli580", "another-owner"));
        assertNull(UpdateFeed.parse(release).apkUrl());
        apk.put("browser_download_url", url).put("size", 0);
        assertNull(UpdateFeed.parse(release).apkUrl());
        apk.put("size", 123).put("state", "new");
        assertNull(UpdateFeed.parse(release).apkUrl());
    }

    @Test
    public void carriesThePublishedChecksumOnlyWhenItIsASha256Digest() throws Exception {
        String url = "https://github.com/pooli580/zut-terminal/releases/download/v0.2.3/ZutTerminal-v0.2.3.apk";
        String checksum = "a".repeat(64);
        JSONObject apk = new JSONObject().put("name", "ZutTerminal-v0.2.3.apk")
                .put("size", 123).put("state", "uploaded").put("browser_download_url", url)
                .put("digest", "sha256:" + checksum);
        JSONObject release = new JSONObject().put("tag_name", "v0.2.3")
                .put("assets", new JSONArray().put(apk));
        assertEquals(checksum, UpdateFeed.parse(release).sha256());

        apk.put("digest", "md5:" + checksum);
        assertEquals("", UpdateFeed.parse(release).sha256());
        apk.put("digest", "sha256:not-a-checksum");
        assertEquals("", UpdateFeed.parse(release).sha256());
    }

    @Test
    public void parsesTheCdnUpdateManifest() throws Exception {
        String checksum = "b".repeat(64);
        UpdateFeed.Release release = UpdateFeed.parseUpdate(new JSONObject()
                .put("tag", "v0.3.9").put("sha256", checksum));
        assertEquals("v0.3.9", release.tag());
        assertEquals("https://cdn.jsdelivr.net/gh/pooli580/zut-terminal@v0.3.9/ZutTerminal-v0.3.9.apk",
                release.apkUrl());
        assertEquals(checksum, release.sha256());
        assertTrue(UpdateFeed.parseUpdate(new JSONObject().put("tag", "v0.3.9")).sha256().isEmpty());
        assertThrows(JSONException.class, () -> UpdateFeed.parseUpdate(new JSONObject()
                .put("tag", "v0.3.9-dev").put("sha256", "c".repeat(64))));
    }

    @Test
    public void readsTheTagFromTheReleasePageRedirect() {
        assertEquals("v0.3.9", UpdateFeed.tagFromLocation(
                "https://github.com/pooli580/zut-terminal/releases/tag/v0.3.9"));
        assertEquals("v0.3.9", UpdateFeed.tagFromLocation(
                "/pooli580/zut-terminal/releases/tag/v0.3.9"));
        assertNull(UpdateFeed.tagFromLocation("/pooli580/zut-terminal/releases/atom"));
        assertNull(UpdateFeed.tagFromLocation("/pooli580/zut-terminal/releases/tag/v0.3.9-beta"));
    }
}
