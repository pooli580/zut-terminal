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

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class UpdateActivity extends Activity {
    private static final String LAST_CHECK = "last_github_check";
    private static final long CHECK_INTERVAL = 6L * 60 * 60 * 1000;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private Button check;
    private Button releases;
    private VersionTag installed;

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
                    status.setText(getString(update ? R.string.update_available : R.string.update_current, release.tag()));
                    showReleaseLink(release, update);
                });
            } catch (IOException | JSONException | IllegalArgumentException unavailable) {
                show(() -> {
                    status.setText(R.string.update_unavailable);
                    showReleaseLink(null, false);
                });
            }
        });
    }

    private void showReleaseLink(UpdateFeed.Release release, boolean update) {
        boolean hasDownload = update && release != null && release.apkUrl() != null;
        releases.setText(hasDownload ? R.string.update_download_apk : R.string.update_open_release);
        releases.setTextColor(hasDownload ? Color.WHITE : AuxUi.INK);
        releases.setBackground(AuxUi.action(hasDownload ? AuxUi.GREEN : AuxUi.BACKGROUND));
        releases.setEnabled(true);
        String url = hasDownload ? release.apkUrl() : release == null ? UpdateFeed.releasesPage() : release.page();
        releases.setOnClickListener(view -> openLink(this, url));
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
                    new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.update_available, release.tag()))
                            .setNegativeButton("稍后", null)
                            .setPositiveButton(hasDownload ? R.string.update_download_apk : R.string.update_open_release,
                                    (dialog, which) -> openLink(activity, hasDownload ? release.apkUrl() : release.page())).show();
                });
            } catch (IOException | JSONException | PackageManager.NameNotFoundException | IllegalArgumentException ignored) {
                // The update screen shows connection and version errors.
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
            check.setEnabled(true);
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
