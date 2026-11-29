package org.zutcampus.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PortalActivity extends Activity {
    static final String PORTAL = "https://i.zut.edu.cn/new/index.html";
    static final int IMPORT = 42;
    static final String IMPORTED_DAY = "importedDay";
    private static final String GUIDE = "登录后进入「教务服务 → 个人服务 → 我的课表」";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M月d日 EEE", Locale.SIMPLIFIED_CHINESE);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static Object activeAuthOverride;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::checkPage;
    private final Object overrideOwner = new Object();
    private WebView portal;
    private TextView status;
    private Button back;
    private PortalAuthTunnel authTunnel;
    private boolean authRetryPending;
    private boolean authRetryAttempted;
    private String extraction;
    private String seen;
    private String shown;
    private boolean active;
    private boolean ready;
    private boolean previewing;
    private boolean force;
    private boolean loadFailed;
    private long navigation;
    private String upgradeTarget;
    private long upgradedAt;
    private Long importedDay;

    @Override
    @SuppressLint("SetJavaScriptEnabled")
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        try (InputStream input = getAssets().open("portal-timetable.js");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[2048];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            extraction = output.toString(StandardCharsets.UTF_8.name());
        } catch (IOException unreadable) {
            finish();
            return;
        }

        LinearLayout root = AuxUi.column(this);
        AuxUi.systemBars(root);
        LinearLayout header = AuxUi.column(this);
        header.setPadding(dp(16), dp(9), dp(16), dp(9));
        LinearLayout actions = new LinearLayout(this);
        back = barButton("‹ 返回", false);
        back.setOnClickListener(view -> finish());
        actions.addView(back);
        TextView title = AuxUi.text(this, "教务导入", 21, AuxUi.INK);
        title.setGravity(android.view.Gravity.CENTER);
        actions.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button detect = barButton("重新识别", true);
        detect.setOnClickListener(view -> {
            status.setText("正在识别当前页面…");
            force = true;
            upgradeTarget = null;
            if (!ready) {
                if (PortalAddress.secureSchool(portal.getUrl())) portal.reload();
                else portal.loadUrl(PORTAL);
            }
            schedule(0);
        });
        actions.addView(detect);
        header.addView(actions);
        status = AuxUi.text(this, GUIDE, 13, AuxUi.MUTED);
        status.setPadding(0, dp(6), 0, 0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        header.addView(status);
        root.addView(header);

        portal = new WebView(this);
        portal.getSettings().setJavaScriptEnabled(true);
        portal.getSettings().setDomStorageEnabled(true);
        portal.getSettings().setAllowFileAccess(false);
        portal.getSettings().setAllowContentAccess(false);
        portal.getSettings().setSupportMultipleWindows(false);
        portal.getSettings().setLoadWithOverviewMode(true);
        portal.getSettings().setUseWideViewPort(true);
        portal.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        portal.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                String url = request.getUrl().toString();
                if (PortalAddress.secureSchool(url) || PortalAddress.internalPage(url)) return false;
                if (retryOverHttps(view, url, request.getMethod())) return true;
                blocked(url);
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                if (PortalAddress.internalPage(url)) return;
                navigation++;
                ready = false;
                seen = null;
                loadFailed = false;
                if (!PortalAddress.secureSchool(url)) {
                    view.stopLoading();
                    blocked(url);
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (!loadFailed && PortalAddress.secureSchool(url) && url.equals(view.getUrl())) {
                    ready = true;
                    if (importedDay == null) status.setText(GUIDE);
                    schedule(500);
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (!request.isForMainFrame()) return;
                String url = request.getUrl().toString();
                int code = error.getErrorCode();
                if ((code == WebViewClient.ERROR_HOST_LOOKUP || code == WebViewClient.ERROR_CONNECT
                        || code == WebViewClient.ERROR_TIMEOUT) && "GET".equals(request.getMethod())
                        && retrySchoolLogin(view, url)) {
                    return;
                }
                if (!retryOverHttps(view, url, request.getMethod())) unavailable(url);
            }

            @Override
            public void onReceivedSslError(WebView view, android.webkit.SslErrorHandler handler,
                                           android.net.http.SslError error) {
                handler.cancel();
                if (error.getUrl().equals(view.getUrl()) || !ready) unavailable(error.getUrl());
            }
        });
        root.addView(portal, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if (state != null && state.containsKey(IMPORTED_DAY)) {
            recordImport(state.getLong(IMPORTED_DAY));
        }
        if (state == null || portal.restoreState(state) == null) portal.loadUrl(PORTAL);
    }

    private boolean retrySchoolLogin(WebView view, String url) {
        if (!PortalAddress.secureAuthentication(url)) return false;
        if (authRetryPending) return true;
        if (authRetryAttempted || activeAuthOverride != null
                || !WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
                || !WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE_REVERSE_BYPASS)) {
            return false;
        }
        authRetryAttempted = true;
        authRetryPending = true;
        activeAuthOverride = overrideOwner;
        loadFailed = true;
        ready = false;
        status.setText(R.string.portal_try_ipv4);
        long generation = navigation;
        Thread launcher = new Thread(() -> {
            try {
                PortalAuthTunnel tunnel = new PortalAuthTunnel();
                handler.post(() -> activateAuthRetry(view, url, generation, tunnel));
            } catch (IOException unavailable) {
                handler.post(() -> {
                    endAuthRetry();
                    if (!isDestroyed() && !isFinishing() && navigation == generation) unavailable(url);
                });
            }
        }, "zut-cas-retry");
        launcher.setDaemon(true);
        launcher.start();
        return true;
    }

    private void activateAuthRetry(WebView view, String url, long generation, PortalAuthTunnel tunnel) {
        if (isDestroyed() || isFinishing() || navigation != generation || activeAuthOverride != overrideOwner) {
            tunnel.close();
            endAuthRetry();
            return;
        }
        authTunnel = tunnel;
        try {
            ProxyConfig config = new ProxyConfig.Builder()
                    .addProxyRule(tunnel.endpoint(), ProxyConfig.MATCH_HTTPS)
                    .addBypassRule("https://" + PortalAuthTunnel.AUTH_HOST + ":443")
                    .setReverseBypassEnabled(true)
                    .build();
            ProxyController.getInstance().setProxyOverride(config, handler::post, () -> {
                authRetryPending = false;
                if (authTunnel == tunnel && !isDestroyed() && !isFinishing() && navigation == generation) {
                    view.loadUrl(url);
                }
            });
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException unsupported) {
            endAuthRetry();
            unavailable(url);
        }
    }

    private void endAuthRetry() {
        authRetryPending = false;
        PortalAuthTunnel tunnel = authTunnel;
        authTunnel = null;
        boolean ownsOverride = activeAuthOverride == overrideOwner;
        if (ownsOverride) activeAuthOverride = null;
        if (tunnel == null) return;
        if (ownsOverride) {
            ProxyController.getInstance().clearProxyOverride(handler::post, tunnel::close);
        } else {
            tunnel.close();
        }
    }

    private boolean retryOverHttps(WebView view, String url, String method) {
        String target = PortalAddress.upgradeSchoolGet(url, method);
        if (target == null) return false;
        long now = SystemClock.elapsedRealtime();
        if (target.equals(upgradeTarget) && now - upgradedAt < 10000) {
            unavailable(target);
            return true;
        }
        upgradeTarget = target;
        upgradedAt = now;
        // Keep the school's CAS query intact. Only change the transport.
        view.post(() -> { if (!isDestroyed() && !isFinishing()) view.loadUrl(target); });
        return true;
    }

    private void blocked(String url) {
        loadFailed = true;
        String host = PortalAddress.hostForDisplay(url);
        status.setText(host.isEmpty() ? getString(R.string.portal_address_required)
                : getString(R.string.portal_blocked_host, host));
    }

    private void unavailable(String url) {
        loadFailed = true;
        ready = false;
        String host = PortalAddress.hostForDisplay(url);
        status.setText(host.isEmpty() ? getString(R.string.portal_unreachable)
                : getString(R.string.portal_unreachable_host, host));
    }

    @Override
    protected void onResume() {
        super.onResume();
        active = true;
        if (portal != null) portal.onResume();
        schedule(500);
    }

    @Override
    protected void onPause() {
        active = false;
        handler.removeCallbacks(poll);
        if (portal != null) portal.onPause();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (portal != null) portal.saveState(state);
        if (importedDay != null) state.putLong(IMPORTED_DAY, importedDay);
    }

    @Override
    protected void onDestroy() {
        active = false;
        handler.removeCallbacks(poll);
        if (portal != null) {
            portal.stopLoading();
            ((ViewGroup) portal.getParent()).removeView(portal);
            portal.destroy();
        }
        endAuthRetry();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (importedDay != null) finish();
        else if (portal != null && portal.canGoBack()) portal.goBack();
        else super.onBackPressed();
    }

    private void schedule(long delay) {
        handler.removeCallbacks(poll);
        if (active && !previewing) handler.postDelayed(poll, delay);
    }

    private void checkPage() {
        if (portal == null || !ready || !PortalAddress.secureSchool(portal.getUrl())) return;
        long generation = navigation;
        portal.evaluateJavascript(extraction, raw -> {
            if (!active || generation != navigation || !PortalAddress.secureSchool(portal.getUrl())) return;
            try {
                Object evaluated = new JSONTokener(raw == null ? "null" : raw).nextValue();
                if (!(evaluated instanceof String) || ((String) evaluated).length() > 900_000) return;
                String packet = (String) evaluated;
                if (!force && (!packet.equals(seen) || packet.equals(shown))) {
                    seen = packet;
                    return;
                }
                JSONObject document = new JSONObject(packet);
                List<PortalSchedule.Row> rows = readRows(document.getJSONArray("rows"));
                if (rows.isEmpty()) {
                    if (force) status.setText("暂未识别到课程，请打开「我的课表」并等待页面显示");
                    return;
                }
                shown = packet;
                previewing = true;
                String scope = document.optString("scope");
                preview(rows, scope, firstMonday(scope), null, null);
            } catch (JSONException unreadable) {
                if (force) status.setText("当前教务页面的格式暂时无法读取");
            } finally {
                force = false;
                schedule(1350);
            }
        });
    }

    private List<PortalSchedule.Row> readRows(JSONArray array) throws JSONException {
        List<PortalSchedule.Row> rows = new ArrayList<>();
        for (int index = 0; index < array.length() && index < 1200; index++) {
            JSONObject row = array.getJSONObject(index);
            rows.add(new PortalSchedule.Row(row.optString("title"), row.optString("room"), row.optString("date"),
                    row.optString("weekday"), row.optString("time"), row.optString("period"), row.optString("weeks")));
        }
        return rows;
    }

    private void preview(List<PortalSchedule.Row> rows, String scope, LocalDate anchor, PortalSchedule.Campus campus,
                         LocalDate confirmedMonday) {
        LocalDate today = LocalDate.now(Lesson.CAMPUS_ZONE);
        PortalSchedule.Result result = PortalSchedule.build(rows, scope, anchor, campus, today, confirmedMonday);
        if (result.needsAnchor() && anchor == null) {
            pickFirstMonday(rows, scope, null, campus, confirmedMonday);
            return;
        }
        if (result.needsWeekDate() && confirmedMonday == null) {
            LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1L);
            DatePickerDialog picker = new DatePickerDialog(this, (view, year, month, day) -> {
                LocalDate selected = LocalDate.of(year, month + 1, day);
                if (selected.getDayOfWeek().getValue() != 1) {
                    status.setText("请选择网页所显示那一周的星期一，再点「重新识别」");
                    endPreview();
                    return;
                }
                preview(rows, scope, anchor, campus, selected);
            }, monday.getYear(), monday.getMonthValue() - 1, monday.getDayOfMonth());
            picker.setTitle("确认网页所显示那一周的星期一");
            picker.setOnCancelListener(dialog -> endPreview());
            picker.show();
            return;
        }
        if (result.needsCampus() && campus == null) {
            new AlertDialog.Builder(this).setTitle("课表注明的是大节，请选择校区")
                    .setItems(new String[] {"龙湖校区", "中原校区"}, (dialog, which) ->
                            preview(rows, scope, anchor, PortalSchedule.Campus.values()[which], confirmedMonday))
                    .setNegativeButton("返回网页", (dialog, which) -> endPreview())
                    .setOnCancelListener(dialog -> endPreview()).show();
            return;
        }
        if (result.lessons().isEmpty()) {
            if (result.missingDates() > 0 && result.missingTimes() == 0) {
                status.setText("已找到课程，但缺少日期、星期或周次。可切换课表视图再识别。");
            } else if (result.missingTimes() > 0 && result.missingDates() == 0) {
                status.setText("已识别课程日期，但缺少可换算的节次或起止时间。");
            } else {
                status.setText("已找到课表。页面上暂未识别到可核对的日期和时间。");
            }
            endPreview();
            return;
        }
        List<Lesson> lessons = result.lessons();
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = AuxUi.column(this);
        content.setPadding(dp(20), dp(8), dp(20), dp(12));
        String count = lessons.size() + " 节课 · " + DATE.format(lessons.get(0).starts()) + " 至 "
                + DATE.format(lessons.get(lessons.size() - 1).starts());
        content.addView(AuxUi.text(this, count, 16, AuxUi.INK));
        if (anchor != null) {
            content.addView(AuxUi.text(this, "第 1 周从 " + anchor + " 开始", 13, AuxUi.MUTED));
        }
        if (result.skipped() > 0) {
            content.addView(AuxUi.text(this, "另有 " + result.skipped() + " 条缺少可核对的日期或时间", 13, AuxUi.MUTED));
        }
        for (int i = 0; i < Math.min(lessons.size(), 25); i++) {
            Lesson lesson = lessons.get(i);
            TextView row = AuxUi.text(this, DATE.format(lesson.starts()) + " " + TIME.format(lesson.starts())
                    + "\n" + lesson.title() + (lesson.room().isEmpty() ? "" : " · " + lesson.room()), 14, AuxUi.INK);
            row.setPadding(0, dp(8), 0, dp(5));
            content.addView(row);
        }
        if (lessons.size() > 25) content.addView(AuxUi.text(this, "预览前 25 节课，保存后可按周查看全部", 13, AuxUi.MUTED));
        scroll.addView(content);
        new AlertDialog.Builder(this).setTitle("确认导入教务课表").setView(scroll)
                .setNegativeButton("返回网页", null)
                .setNeutralButton("设首周", (dialog, which) ->
                        handler.post(() -> pickFirstMonday(rows, scope, anchor, campus, confirmedMonday)))
                .setPositiveButton("添加到课表", (dialog, which) -> {
                    CampusStore store = new CampusStore(this);
                    if (store.saveLessons(PortalSchedule.merge(store.lessons(), result))) {
                        LocalDate display = lessons.stream().map(lesson -> lesson.starts().toLocalDate())
                                .filter(date -> !date.isBefore(today)).findFirst().orElse(lessons.get(0).starts().toLocalDate());
                        recordImport(display.toEpochDay());
                        status.setText("已添加。可在网页里切换周次继续导入，或点「返回课表」。");
                    } else {
                        status.setText("保存失败，请点「重新识别」重试");
                    }
                })
                .setOnDismissListener(dialog -> endPreview()).show();
    }

    private LocalDate firstMonday(String scope) {
        String key = PortalSchedule.semesterKey(scope);
        if (!key.isEmpty()) {
            long saved = getSharedPreferences("portal_calendar", MODE_PRIVATE).getLong(key, Long.MIN_VALUE);
            if (saved != Long.MIN_VALUE) return LocalDate.ofEpochDay(saved);
        }
        return PortalSchedule.schoolTermAnchor(scope);
    }

    private void pickFirstMonday(List<PortalSchedule.Row> rows, String scope, LocalDate anchor,
                                 PortalSchedule.Campus campus, LocalDate confirmedMonday) {
        if (isFinishing() || isDestroyed()) return;
        previewing = true;
        handler.removeCallbacks(poll);
        LocalDate today = LocalDate.now(Lesson.CAMPUS_ZONE);
        LocalDate initial = anchor == null ? today.minusDays(today.getDayOfWeek().getValue() - 1L) : anchor;
        DatePickerDialog picker = new DatePickerDialog(this, (view, year, month, day) -> {
            LocalDate selected = LocalDate.of(year, month + 1, day);
            selected = selected.minusDays(selected.getDayOfWeek().getValue() - 1L);
            String key = PortalSchedule.semesterKey(scope);
            if (!key.isEmpty()) getSharedPreferences("portal_calendar", MODE_PRIVATE).edit()
                    .putLong(key, selected.toEpochDay()).apply();
            preview(rows, scope, selected, campus, confirmedMonday);
        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth());
        picker.setTitle("选择第 1 周内任意日期");
        picker.setOnCancelListener(dialog -> endPreview());
        picker.show();
    }

    private void recordImport(long day) {
        importedDay = day;
        back.setText("返回课表");
        setResult(RESULT_OK, new Intent().putExtra(IMPORTED_DAY, day));
    }

    private void endPreview() {
        previewing = false;
        schedule(500);
    }

    private Button barButton(String caption, boolean primary) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(caption);
        button.setTextColor(primary ? Color.WHITE : AuxUi.INK);
        button.setBackground(AuxUi.action(primary ? AuxUi.GREEN : AuxUi.BACKGROUND));
        button.setMinHeight(dp(48));
        return button;
    }

    private int dp(int value) {
        return AuxUi.dp(this, value);
    }
}
