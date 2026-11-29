package org.zutcampus.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;

/**
 * Downloads a release APK and hands it to the system installer. The archive is
 * written to a .part file first so an interrupted transfer can never be offered
 * to the installer, and the SHA-256 published by GitHub is verified before the
 * file is renamed into place.
 */
final class UpdateInstaller {
    private static final String DIRECTORY = "updates";
    private static final long MAX_BYTES = 64L * 1024 * 1024;
    private static final int TIMEOUT = 20000;

    interface Progress {
        void update(int percent);
    }

    static boolean allowed(Activity activity) {
        return activity.getPackageManager().canRequestPackageInstalls();
    }

    static void askForPermission(Activity activity) {
        try {
            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())));
        } catch (ActivityNotFoundException unavailable) {
            activity.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
        }
    }

    static File download(String address, String sha256, File cacheRoot, Progress progress) throws IOException {
        File directory = new File(cacheRoot, DIRECTORY);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建下载目录");
        String name = address.substring(address.lastIndexOf('/') + 1);
        if (!name.matches("[A-Za-z0-9._-]{1,64}")) name = "update.apk";
        File target = new File(directory, name);
        File partial = new File(directory, name + ".part");
        HttpsURLConnection connection = (HttpsURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(TIMEOUT);
        connection.setReadTimeout(TIMEOUT);
        connection.setInstanceFollowRedirects(true);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", "application/octet-stream");
        connection.setRequestProperty("User-Agent", "ZutTerminal-Android");
        try {
            int status = connection.getResponseCode();
            if (status != 200) throw new IOException("下载地址返回 HTTP " + status);
            long total = connection.getContentLengthLong();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = connection.getInputStream();
                 OutputStream output = new FileOutputStream(partial)) {
                byte[] buffer = new byte[16384];
                long received = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    received += count;
                    if (received > MAX_BYTES) throw new IOException("安装包超过大小限制");
                    digest.update(buffer, 0, count);
                    output.write(buffer, 0, count);
                    if (total > 0 && progress != null) {
                        progress.update((int) Math.min(100L, received * 100 / total));
                    }
                }
            }
            String actual = hex(digest.digest());
            if (!sha256.isEmpty() && !sha256.equals(actual)) {
                partial.delete();
                throw new IOException("安装包校验不通过，已放弃本次更新");
            }
            if (!partial.renameTo(target)) {
                partial.delete();
                throw new IOException("无法保存安装包");
            }
            return target;
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IOException("设备不支持 SHA-256 校验");
        } finally {
            connection.disconnect();
        }
    }

    static void install(Activity activity, File apk) {
        Uri uri = UpdateFileProvider.uriFor(activity, apk);
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("apk", uri));
        activity.startActivity(intent);
    }

    static void clear(File cacheRoot) {
        File[] files = new File(cacheRoot, DIRECTORY).listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isFile()) file.delete();
        }
    }

    private static String hex(byte[] digest) {
        StringBuilder text = new StringBuilder(digest.length * 2);
        for (byte value : digest) text.append(String.format(Locale.ROOT, "%02x", value));
        return text.toString();
    }

    private UpdateInstaller() {}
}
