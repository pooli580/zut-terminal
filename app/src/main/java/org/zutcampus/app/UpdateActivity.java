package org.zutcampus.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class UpdateActivity extends Activity {
    static final String EXTRA_INSTALL = "install";
    private static final String LAST_CHECK = "last_github_check";
    private static final long CHECK_INTERVAL = 6L * 60 * 60 * 1000;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private Button check;
    private Button releases;
    private VersionTag installed;
    private UpdateFeed.Release pending;
    private boolean downloading;
    private boolean installable;
    private boolean autoInstall;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String version;
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            installed = VersionTag.parse(version);
        } catch (PackageManager.NameNotFoundException | IllegalArgumentException unavailable) {
            finish();
            return;
        }
        autoInstall = state == null ? getIntent().getBooleanExtra(EXTRA_INSTALL, false) : false;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        AuxUi.systemBars(scroll);
        LinearLayout page = AuxUi.column(this);
        page.setPadding(dp(20), dp(16), dp(20), dp(22));
        scroll.addView(page);
        Button back = button("‹ 返回", false);
        back.setOnClickListener(view -> finish());
        page.addView(back, new LinearLayout.LayoutParams(dp(90), dp(48)));
        add(page, AuxUi.text(this, "软件更新", 29, AuxUi.INK), 12);
        add(page, AuxUi.text(this, "当前版本 " + version, 15, AuxUi.MUTED), 8);
        check = button("检查更新", true);
        check.setOnClickListener(view -> checkNow());
        add(page, check, 22);
        status = AuxUi.text(this, "", 14, AuxUi.MUTED);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(page, status, 12);
        releases = button("打开 GitHub 发布页", false);
        showReleaseLink(null, false);
        add(page, releases, 10);
        setContentView(scroll);
        checkNow();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean granted = UpdateInstaller.allowed(this);
        if (granted && !installable) {
            installable = true;
            if (autoInstall && pending != null) startInstall(pending);
        }
        if (downloading) return;
        if (pending != null && pending.apkUrl() != null) {
            showReleaseLink(pending, true);
        }
    }

    private void checkNow() {
        check.setEnabled(false);
        releases.setEnabled(false);
        status.setText("正在检查最新版本…");
        preferences(this).edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply();
        worker.execute(() -> {
            try {
                UpdateFeed.Release release = UpdateFeed.latest();
                boolean update = release.version().compareTo(installed) > 0;
                show(() -> {
                    status.setText(getString(update ? R.string.update_available : R.string.update_current,
                            release.tag()));
                    showReleaseLink(release, update);
                });
            } catch (IOException | JSONException | IllegalArgumentException unavailable) {
                String text = unavailable.getMessage();
                final String reason = text == null || text.isEmpty() ? "未知错误" : text;
                show(() -> {
                    status.setText(getString(R.string.update_check_failed, reason));
                    showReleaseLink(null, false);
                });
            }
        });
    }

    private void showReleaseLink(UpdateFeed.Release release, boolean update) {
        boolean hasDownload = update && release != null && release.apkUrl() != null;
        if (hasDownload) pending = release;
        releases.setText(hasDownload
                ? getString(R.string.update_install_apk, release.tag())
                : getString(R.string.update_open_release));
        releases.setTextColor(hasDownload ? Color.WHITE : AuxUi.INK);
        releases.setBackground(AuxUi.action(hasDownload ? AuxUi.GREEN : AuxUi.BACKGROUND));
        releases.setEnabled(!downloading);
        if (hasDownload) {
            releases.setOnClickListener(view -> startInstall(release));
        } else {
            String url = release == null ? UpdateFeed.releasesPage() : release.page();
            releases.setOnClickListener(view -> openLink(this, url));
        }
    }

    private void startInstall(UpdateFeed.Release release) {
        if (downloading) return;
        if (!UpdateInstaller.allowed(this)) {
            pending = release;
            new AlertDialog.Builder(this)
                    .setTitle(R.string.update_permission_title)
                    .setMessage(R.string.update_permission_body)
                    .setNegativeButton("稍后", null)
                    .setPositiveButton(R.string.update_permission_action,
                            (dialog, which) -> UpdateInstaller.askForPermission(this))
                    .show();
            return;
        }
        downloading = true;
        autoInstall = false;
        check.setEnabled(false);
        releases.setEnabled(false);
        status.setText(getString(R.string.update_downloading, 0));
        File cache = getCacheDir();
        worker.execute(() -> {
            try {
                File apk = UpdateInstaller.download(release.apkUrl(), release.sha256(), cache, percent ->
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed() && downloading) {
                                status.setText(getString(R.string.update_downloading, percent));
                            }
                        }));
                show(() -> {
                    downloading = false;
                    status.setText(R.string.update_installing);
                    check.setEnabled(true);
                    openInstaller(apk);
                });
            } catch (IOException failed) {
                show(() -> {
                    downloading = false;
                    status.setText(getString(R.string.update_download_failed, failed.getMessage()));
                    check.setEnabled(true);
                    showReleaseLink(release, true);
                });
            }
        });
    }

    private void openInstaller(File apk) {
        try {
            UpdateInstaller.install(this, apk);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            status.setText(R.string.update_install_open_failed);
            releases.setEnabled(true);
        }
    }

    static void checkOnLaunch(Activity activity) {
        long now = System.currentTimeMillis();
        SharedPreferences settings = preferences(activity);
        long last = settings.getLong(LAST_CHECK, 0);
        if (last <= now && now - last < CHECK_INTERVAL) return;
        settings.edit().putLong(LAST_CHECK, now).apply();
        new Thread(() -> {
            try {
                String current = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
                UpdateFeed.Release release = UpdateFeed.latest();
                if (release.version().compareTo(VersionTag.parse(current)) <= 0) return;
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed() || !activity.hasWindowFocus()) return;
                    boolean hasDownload = release.apkUrl() != null;
                    new AlertDialog.Builder(activity)
                            .setTitle(activity.getString(R.string.update_available, release.tag()))
                            .setNegativeButton("稍后", null)
                            .setPositiveButton(hasDownload
                                            ? activity.getString(R.string.update_install_apk, release.tag())
                                            : activity.getString(R.string.update_open_release),
                                    (dialog, which) -> {
                                        if (hasDownload) {
                                            activity.startActivity(new Intent(activity, UpdateActivity.class)
                                                    .putExtra(EXTRA_INSTALL, true));
                                        } else {
                                            openLink(activity, release.page());
                                        }
                                    }).show();
                });
            } catch (IOException | JSONException | PackageManager.NameNotFoundException
                     | IllegalArgumentException ignored) {
                // The update screen shows connection and version errors.
                // Roll the throttle stamp back so the next launch retries
                // instead of silently waiting out the six-hour interval.
                settings.edit().putLong(LAST_CHECK, 0L).apply();
            }
        }, "github-release-check").start();
    }

    private static void openLink(Activity activity, String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(activity, "当前设备没有可用的浏览器", Toast.LENGTH_SHORT).show();
        }
    }

    private static SharedPreferences preferences(Activity activity) {
        return activity.getSharedPreferences("update", MODE_PRIVATE);
    }

    private void show(Runnable change) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            change.run();
            if (!downloading) check.setEnabled(true);
        });
    }

    private Button button(String caption, boolean primary) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(caption);
        button.setTextColor(primary ? Color.WHITE : AuxUi.INK);
        button.setBackground(AuxUi.action(primary ? AuxUi.GREEN : AuxUi.BACKGROUND));
        button.setMinHeight(dp(48));
        return button;
    }

    private void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(top);
        parent.addView(child, size);
    }

    private int dp(int size) {
        return AuxUi.dp(this, size);
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
