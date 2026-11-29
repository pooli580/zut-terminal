package org.zutcampus.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int IMPORT_CALENDAR = 41;
    private static final int PAPER = 0xfff5f3ee;
    private static final int PANEL = 0xfffcfaf6;
    private static final int INK = 0xff242a24;
    private static final int MUTED = 0xff565f55;
    private static final int LINE = 0xffd6d9ce;
    private static final int FAINT = 0xffeaece2;
    private static final int GREEN = 0xff173d32;
    private static final int ON_GREEN = 0xffe8f1de;
    private static final int ACCENT = 0xffb9d998;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.SIMPLIFIED_CHINESE);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.SIMPLIFIED_CHINESE)
            .withZone(Lesson.CAMPUS_ZONE);
    private static final String[] WEEK = {"一", "二", "三", "四", "五", "六", "日"};

    private final ExecutorService fileReader = Executors.newSingleThreadExecutor();
    private CampusStore store;
    private ShowerAccountStore.Account showerAccount;
    private PowerAccountStore.Account powerAccount;
    private String screen = "home";
    private String serviceBack = "home";
    private CampusService openedService;
    private LocalDate selectedDay;
    private LinearLayout content;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new CampusStore(this);
        showerAccount = new ShowerAccountStore(this).read();
        powerAccount = new PowerAccountStore(this).read();
        selectedDay = today();
        if (state != null) {
            screen = state.getString("screen", "home");
            serviceBack = state.getString("serviceBack", "home");
            String service = state.getString("service");
            if (service != null) openedService = CampusService.valueOf(service);
            String day = state.getString("selectedDay");
            if (day != null) selectedDay = LocalDate.parse(day);
        }
        render();
        if (state == null) UpdateActivity.checkOnLaunch(this);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("screen", screen);
        state.putString("serviceBack", serviceBack);
        if (openedService != null) state.putString("service", openedService.name());
        state.putString("selectedDay", selectedDay.toString());
    }

    @Override
    protected void onDestroy() {
        fileReader.shutdownNow();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (openedService != null) {
            openedService = null;
            show(serviceBack);
        } else if (!screen.equals("home")) {
            show("home");
        } else {
            super.onBackPressed();
        }
    }

    private void render() {
        LinearLayout root = column();
        root.setBackgroundColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets system = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(system.left, system.top, system.right, system.bottom);
                return insets;
            });
        }
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 35) root.requestApplyInsets();

        LinearLayout masthead = row();
        masthead.setGravity(Gravity.CENTER_VERTICAL);
        masthead.setPadding(dp(20), dp(13), dp(20), dp(13));
        if (openedService != null) {
            View back = iconButton("left", "返回", this::onBackPressed);
            masthead.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        } else {
            FrameLayout brand = new FrameLayout(this);
            brand.setBackgroundColor(GREEN);
            LineIcon icon = new LineIcon(this, "building", ACCENT);
            brand.addView(icon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            masthead.addView(brand, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }
        LinearLayout heading = column();
        heading.setPadding(dp(11), 0, 0, 0);
        heading.addView(label(getString(R.string.app_name), 22, INK, true));
        heading.addView(label("中原工学院", 11, MUTED, false));
        masthead.addView(heading, weight());
        if (openedService == null) {
            TextView software = button("更新", false, () -> startActivity(new Intent(this, UpdateActivity.class)));
            software.setContentDescription("软件更新");
            LinearLayout.LayoutParams shortcut = new LinearLayout.LayoutParams(-2, dp(44));
            shortcut.setMarginEnd(dp(6));
            masthead.addView(software, shortcut);
            masthead.addView(iconButton("arrow", "自动导入教务课表", this::openPortalImport),
                    new LinearLayout.LayoutParams(dp(44), dp(44)));
        }
        root.addView(masthead);
        rule(root, LINE);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        content = column();
        content.setPadding(dp(20), dp(18), dp(20), dp(24));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        if (openedService != null) {
            servicePage(openedService);
        } else {
            switch (screen) {
                case "week": weekPage(); break;
                case "life": lifePage(); break;
                default: homePage(); break;
            }
            rule(root, LINE);
            addNavigation(root);
        }
    }

    private void show(String target) {
        openedService = null;
        screen = target;
        render();
    }

    private void showService(CampusService service) {
        serviceBack = screen;
        openedService = service;
        render();
    }

    private void homePage() {
        LocalDate date = today();
        List<Lesson> lessons = onDate(store.lessons(), date);
        LinearLayout overview = column();
        overview.setBackgroundColor(GREEN);
        overview.setPadding(dp(18), dp(17), dp(18), dp(18));
        overview.addView(label(DAY.format(date), 13, ACCENT, false));
        gap(overview, 8);
        overview.addView(label("今日课程", 29, Color.WHITE, true));
        gap(overview, 8);
        if (lessons.isEmpty()) {
            overview.addView(label("今天暂无课程记录", 14, ON_GREEN, false));
        } else {
            Lesson currentOrNext = lessons.stream().filter(lesson ->
                    lesson.ends().isAfter(java.time.LocalDateTime.now(Lesson.CAMPUS_ZONE)))
                    .findFirst().orElse(null);
            if (currentOrNext == null) {
                overview.addView(label("今天 " + lessons.size() + " 节课 · 已结束", 14, ON_GREEN, false));
            } else {
                overview.addView(label(CLOCK.format(currentOrNext.starts()) + "  " + currentOrNext.title(),
                        15, ON_GREEN, false));
            }
        }
        gap(overview, 10);
        TextView todayLink = button("查看课表  →", false, () -> {
            selectedDay = date;
            show("week");
        });
        todayLink.setTextColor(ACCENT);
        todayLink.setBackground(press(GREEN, 0xff678775));
        overview.addView(todayLink);
        content.addView(overview);

        gap(content, 24);
        content.addView(label("校园服务", 19, INK, true));
        gap(content, 10);
        LinearLayout first = row();
        first.addView(tile("课表", "金智教务", "calendar", lessons.isEmpty() ? "查看与导入" : lessons.size() + " 节课",
                () -> show("week")), weight());
        separate(first);
        first.addView(serviceTile(CampusService.WATER), weight());
        content.addView(first);
        gap(content, 8);
        LinearLayout second = row();
        second.addView(serviceTile(CampusService.SHOWER), weight());
        separate(second);
        second.addView(serviceTile(CampusService.POWER), weight());
        content.addView(second);
        if (!lessons.isEmpty()) {
            gap(content, 22);
            for (Lesson lesson : lessons) lessonRow(lesson);
        }
    }

    private View serviceTile(CampusService service) {
        CampusStore.Reading reading = store.reading(service);
        String summary = reading == null ? "打开服务" : formatReading(reading) + " · 手动记录";
        if (service == CampusService.SHOWER && showerAccount != null) {
            summary = showerAccount.amount().isEmpty() ? "已登录 · 待查询" : "¥" + showerAccount.amount() + " · 上次查询";
        }
        if (service == CampusService.POWER && powerAccount != null && powerAccount.room() != null) {
            summary = powerAccount.amount().isEmpty()
                    ? "已登录 · 待查询"
                    : powerAccount.unit() + powerAccount.amount() + " · 上次查询";
        }
        return tile(service.title, service.subtitle, service.name().toLowerCase(Locale.ROOT),
                summary, () -> showService(service));
    }

    private View tile(String title, String subtitle, String symbol, String info, Runnable action) {
        LinearLayout tile = column();
        tile.setPadding(dp(13), dp(12), dp(13), dp(12));
        tile.setBackground(press(PANEL, LINE));
        tile.setOnClickListener(view -> action.run());
        tile.setFocusable(true);
        tile.setContentDescription(title + "，" + subtitle + "，" + info);
        LinearLayout top = row();
        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackgroundColor(FAINT);
        iconBox.addView(new LineIcon(this, symbol, GREEN), new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER));
        top.addView(iconBox, new LinearLayout.LayoutParams(dp(36), dp(36)));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(new LineIcon(this, "right", MUTED), new LinearLayout.LayoutParams(dp(20), dp(26)));
        tile.addView(top);
        gap(tile, 10);
        tile.addView(label(title, 17, INK, true));
        tile.addView(label(subtitle, 11, MUTED, false));
        gap(tile, 5);
        tile.addView(label(info, 12, GREEN, false));
        return tile;
    }

    private void lifePage() {
        content.addView(label("生活服务", 27, INK, true));
        gap(content, 15);
        for (CampusService service : CampusService.values()) {
            content.addView(serviceTile(service));
            gap(content, 8);
        }
    }

    private void servicePage(CampusService service) {
        content.addView(label(service.title, 29, INK, true));
        gap(content, 5);
        content.addView(label(service.subtitle, 14, MUTED, false));
        gap(content, 22);
        LinearLayout box = column();
        box.setBackground(outline(PANEL, LINE));
        box.setPadding(dp(16), dp(15), dp(16), dp(15));
        CampusStore.Reading reading = store.reading(service);
        box.addView(label("最近手动记录", 13, MUTED, false));
        gap(box, 7);
        box.addView(label(reading == null ? "暂无记录" : formatReading(reading), 28, INK, true));
        if (reading != null) {
            gap(box, 5);
            box.addView(label("记录于 " + STAMP.format(reading.savedAt()), 12, MUTED, false));
        }
        gap(box, 13);
        box.addView(button(reading == null ? "添加记录" : "更新记录", false, () -> editReading(service, reading)));
        content.addView(box);
        gap(content, 22);
        if (service == CampusService.POWER) {
            if (powerAccount != null && powerAccount.room() != null) {
                content.addView(label("易校园 · " + powerAccount.display(), 13, MUTED, false));
                gap(content, 7);
            }
            content.addView(button(powerAccount == null ? "登录易校园" : "查看电费", true,
                    () -> startActivityForResult(new Intent(this, PowerActivity.class), PowerActivity.REQUEST)));
            gap(content, 8);
        }
        if (service == CampusService.SHOWER) {
            content.addView(button(showerAccount == null ? "登录趣智校园" : "查看趣智钱包", true,
                    () -> startActivityForResult(new Intent(this, ShowerAccountActivity.class), ShowerAccountActivity.REQUEST)));
            gap(content, 8);
        }
        content.addView(button(primaryLabel(service), service != CampusService.SHOWER
                && service != CampusService.POWER, () -> openProvider(service)));
        gap(content, 10);
        content.addView(label(service.instructions, 14, MUTED, false));
        if (service == CampusService.WATER) {
            gap(content, 18);
            content.addView(button(store.waterLink().isEmpty() ? "设置支付宝分享链接" : "编辑支付宝分享链接",
                    false, this::editWaterLink));
        }
    }

    private String primaryLabel(CampusService service) {
        if (service != CampusService.WATER) return "打开" + service.vendor + "  ↗";
        return store.waterLink().isEmpty() ? "打开支付宝  ↗" : "打开社慧通链接  ↗";
    }

    private void openProvider(CampusService service) {
        if (service == CampusService.WATER && !store.waterLink().isEmpty()) {
            openUrl(store.waterLink());
            return;
        }
        Intent launch = getPackageManager().getLaunchIntentForPackage(service.packageName);
        if (launch != null && startSafely(launch)) return;
        String appName = service == CampusService.WATER ? "支付宝" : service.vendor;
        if (!service.infoUrl.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("未找到" + appName)
                    .setMessage("可从易校园官网查看下载方式。")
                    .setNegativeButton("返回", null)
                    .setPositiveButton("打开官网", (dialog, which) -> openUrl(service.infoUrl)).show();
        } else {
            new AlertDialog.Builder(this).setTitle("未找到" + appName)
                    .setMessage("可以在手机应用商店搜索「" + appName + "」。")
                    .setNegativeButton("返回", null)
                    .setPositiveButton("搜索应用", (dialog, which) -> openUrl(
                            "market://search?q=" + Uri.encode(appName))).show();
        }
    }

    private void openUrl(String url) {
        if (!startSafely(new Intent(Intent.ACTION_VIEW, Uri.parse(url)))) {
            message("手机上没有能打开此链接的应用");
        }
    }

    private boolean startSafely(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }

    private void editWaterLink() {
        LinearLayout fields = dialogFields();
        fields.addView(label("可粘贴社慧通公开分享的支付宝链接。留空时打开支付宝。", 14, MUTED, false));
        EditText link = input("https://qr.alipay.com/…", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        link.setText(store.waterLink());
        fields.addView(link);
        AlertDialog dialog = form("社慧通入口", fields, "保存");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = link.getText().toString().trim();
            if (!value.isEmpty() && !supportedAlipayLink(value)) {
                link.setError("请使用支付宝官方二维码分享链接");
                return;
            }
            if (!store.saveWaterLink(value)) {
                message("保存失败，请重试");
                return;
            }
            dialog.dismiss();
            render();
        });
    }

    private static boolean supportedAlipayLink(String raw) {
        if (raw.length() > 2048) return false;
        try {
            URI uri = URI.create(raw);
            return "https".equalsIgnoreCase(uri.getScheme()) && "qr.alipay.com".equalsIgnoreCase(uri.getHost())
                    && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443)
                    && uri.getRawPath() != null && uri.getRawPath().matches("/[A-Za-z0-9_-]{4,100}")
                    && uri.getRawQuery() == null && uri.getRawFragment() == null;
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private void editReading(CampusService service, CampusStore.Reading reading) {
        LinearLayout fields = dialogFields();
        EditText amount = input(service == CampusService.POWER ? "金额或剩余电量" : "余额（元）",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if (reading != null) amount.setText(reading.amount());
        fields.addView(amount);
        android.widget.RadioGroup unitChoice = new android.widget.RadioGroup(this);
        int kwhId = View.generateViewId();
        if (service == CampusService.POWER) {
            unitChoice.setOrientation(LinearLayout.HORIZONTAL);
            android.widget.RadioButton yuan = new android.widget.RadioButton(this);
            yuan.setText("元");
            yuan.setId(View.generateViewId());
            android.widget.RadioButton kwh = new android.widget.RadioButton(this);
            kwh.setText("千瓦时");
            kwh.setId(kwhId);
            unitChoice.addView(yuan);
            unitChoice.addView(kwh);
            unitChoice.check(reading != null && reading.unit().equals("kWh") ? kwhId : yuan.getId());
            fields.addView(unitChoice);
        }
        AlertDialog dialog = form("记录" + service.title, fields, "保存");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String raw = amount.getText().toString().trim();
            if (!raw.matches("[0-9]{1,6}(\\.[0-9]{1,3})?")) {
                amount.setError("请输入 0 到 999999.999 之间的数字");
                return;
            }
            String unit = unitChoice.getCheckedRadioButtonId() == kwhId ? "kWh" : service.defaultUnit;
            String normalized = new BigDecimal(raw).stripTrailingZeros().toPlainString();
            if (!store.saveReading(service, normalized, unit)) {
                message("保存失败，请重试");
                return;
            }
            dialog.dismiss();
            render();
        });
    }

    private static String formatReading(CampusStore.Reading reading) {
        return reading.unit().equals("¥") ? "¥" + reading.amount() : reading.amount() + " " + reading.unit();
    }

    private void weekPage() {
        content.addView(label("课表", 29, INK, true));
        gap(content, 6);
        content.addView(label("中原工学院 · 金智教务", 14, MUTED, false));
        gap(content, 20);
        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER_VERTICAL);
        View previous = iconButton("left", "上一周", () -> changeDay(selectedDay.minusWeeks(1)));
        controls.addView(previous, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = label(DAY.format(selectedDay), 16, INK, true);
        title.setGravity(Gravity.CENTER);
        controls.addView(title, weight());
        View next = iconButton("right", "下一周", () -> changeDay(selectedDay.plusWeeks(1)));
        controls.addView(next, new LinearLayout.LayoutParams(dp(44), dp(44)));
        content.addView(controls);
        LinearLayout days = row();
        LocalDate monday = selectedDay.with(ChronoField.DAY_OF_WEEK, 1);
        for (int index = 0; index < 7; index++) {
            LocalDate date = monday.plusDays(index);
            boolean active = date.equals(selectedDay);
            TextView day = label(WEEK[index] + "\n" + date.getDayOfMonth(), 13, active ? Color.WHITE : INK, active);
            day.setContentDescription(DAY.format(date));
            day.setGravity(Gravity.CENTER);
            day.setMinHeight(dp(49));
            day.setBackground(press(active ? GREEN : PANEL, LINE));
            day.setFocusable(true);
            day.setSelected(active);
            day.setOnClickListener(view -> changeDay(date));
            days.addView(day, weight());
        }
        content.addView(days);
        gap(content, 15);
        List<Lesson> lessons = onDate(store.lessons(), selectedDay);
        if (lessons.isEmpty()) {
            LinearLayout empty = column();
            empty.setPadding(dp(14), dp(14), dp(14), dp(14));
            empty.setBackground(outline(PANEL, LINE));
            empty.addView(label("这一天暂无课程记录", 15, INK, true));
            content.addView(empty);
        } else {
            for (Lesson lesson : lessons) lessonRow(lesson);
        }
        gap(content, 18);
        content.addView(button("从教务自动导入", true, this::openPortalImport));
        gap(content, 8);
        content.addView(label("登录并打开「我的课表」后，自动识别所选周或学期。", 13, MUTED, false));
        gap(content, 13);
        LinearLayout actions = row();
        actions.addView(button("导入 ICS 课表", false, this::chooseCalendar), weight());
        separate(actions);
        actions.addView(button("手动添加", false, () -> editLesson(null)), weight());
        content.addView(actions);
        gap(content, 8);
        content.addView(button("回到今天", false, () -> changeDay(today())));
    }

    private void openPortalImport() {
        startActivityForResult(new Intent(this, PortalActivity.class), PortalActivity.IMPORT);
    }

    private void changeDay(LocalDate date) {
        selectedDay = date;
        render();
    }

    private void lessonRow(Lesson lesson) {
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(0), dp(10), dp(0), dp(10));
        LinearLayout time = column();
        time.addView(label(CLOCK.format(lesson.starts()), 16, GREEN, true));
        time.addView(label(CLOCK.format(lesson.ends()), 12, MUTED, false));
        row.addView(time, new LinearLayout.LayoutParams(dp(70), -2));
        LinearLayout description = column();
        description.addView(label(lesson.title(), 16, INK, true));
        if (!lesson.room().isEmpty()) description.addView(label(lesson.room(), 13, MUTED, false));
        row.addView(description, weight());
        if (!lesson.imported()) {
            row.addView(new LineIcon(this, "right", MUTED), new LinearLayout.LayoutParams(dp(22), dp(24)));
            row.setFocusable(true);
            row.setOnClickListener(view -> editLesson(lesson));
            row.setContentDescription("编辑 " + lesson.title() + "，" + CLOCK.format(lesson.starts()));
        }
        content.addView(row);
        rule(content, LINE);
    }

    private void chooseCalendar() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, IMPORT_CALENDAR);
        } catch (ActivityNotFoundException unavailable) {
            message("系统文件选择器不可用");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == ShowerAccountActivity.REQUEST && resultCode == RESULT_OK) {
            showerAccount = new ShowerAccountStore(this).read();
            render();
            return;
        }
        if (requestCode == PowerActivity.REQUEST) {
            powerAccount = new PowerAccountStore(this).read();
            render();
            return;
        }
        if (requestCode == PortalActivity.IMPORT && resultCode == RESULT_OK && data != null) {
            selectedDay = LocalDate.ofEpochDay(data.getLongExtra(PortalActivity.IMPORTED_DAY, today().toEpochDay()));
            show("week");
            return;
        }
        if (requestCode != IMPORT_CALENDAR || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        fileReader.execute(() -> {
            try (InputStream stream = getContentResolver().openInputStream(uri)) {
                if (stream == null) throw new IOException("无法打开文件");
                CalendarImport.Result result = CalendarImport.read(new InputStreamReader(stream, StandardCharsets.UTF_8), today());
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) confirmCalendar(result);
                });
            } catch (IOException | RuntimeException error) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) message("无法读取课表，请选择有效的 UTF-8 ICS 文件");
                });
            }
        });
    }

    private void confirmCalendar(CalendarImport.Result result) {
        if (result.lessons().isEmpty()) {
            message("这个文件没有可导入的课程");
            return;
        }
        String hint = "找到 " + result.lessons().size() + " 条课程记录。会替换上次导入的课表，保留手动添加的课程。";
        if (result.skipped() > 0) hint += " 跳过 " + result.skipped() + " 条无法导入或超出日期范围的日历事件。";
        new AlertDialog.Builder(this).setTitle("导入课表").setMessage(hint)
                .setNegativeButton("取消", null)
                .setPositiveButton("导入", (dialog, which) -> {
                    List<Lesson> combined = store.lessons();
                    combined.removeIf(lesson -> lesson.source() == Lesson.Source.ICS);
                    for (Lesson lesson : result.lessons()) {
                        boolean duplicate = combined.stream().anyMatch(other -> other.title().equals(lesson.title())
                                && other.room().equals(lesson.room()) && other.starts().equals(lesson.starts())
                                && other.ends().equals(lesson.ends()));
                        if (!duplicate) combined.add(lesson);
                    }
                    combined.sort(Comparator.comparing(Lesson::starts));
                    if (store.saveLessons(combined)) {
                        LocalDate now = today();
                        selectedDay = result.lessons().stream().filter(item -> !item.starts().toLocalDate().isBefore(now))
                                .findFirst().orElse(result.lessons().get(0)).starts().toLocalDate();
                        show("week");
                        message("课表已导入");
                    } else {
                        message("保存失败，请重试");
                    }
                }).show();
    }

    private void editLesson(Lesson original) {
        LinearLayout fields = dialogFields();
        EditText name = input("课程名称", InputType.TYPE_CLASS_TEXT);
        EditText room = input("教室（选填）", InputType.TYPE_CLASS_TEXT);
        EditText weeks = input("重复周数（含本周，默认 1）", InputType.TYPE_CLASS_NUMBER);
        LocalDate[] date = {original == null ? selectedDay : original.starts().toLocalDate()};
        LocalTime[] time = {original == null ? LocalTime.of(8, 0) : original.starts().toLocalTime(),
                original == null ? LocalTime.of(8, 50) : original.ends().toLocalTime()};
        if (original != null) {
            name.setText(original.title());
            room.setText(original.room());
        }
        fields.addView(name);
        fields.addView(room);
        TextView dateButton = button(DAY.format(date[0]), false, () -> {});
        dateButton.setOnClickListener(view -> new DatePickerDialog(this, (picker, year, month, day) -> {
            date[0] = LocalDate.of(year, month + 1, day);
            dateButton.setText(DAY.format(date[0]));
        }, date[0].getYear(), date[0].getMonthValue() - 1, date[0].getDayOfMonth()).show());
        fields.addView(dateButton);
        gap(fields, 5);
        LinearLayout times = row();
        times.addView(timeButton("开始", time, 0), weight());
        separate(times);
        times.addView(timeButton("结束", time, 1), weight());
        fields.addView(times);
        if (original == null) {
            fields.addView(weeks);
        }
        AlertDialog dialog = form(original == null ? "添加课程" : "编辑课程", fields, "保存");
        if (original != null) {
            gap(fields, 8);
            fields.addView(button("移除当日课程", false, () -> new AlertDialog.Builder(this)
                    .setTitle("移除这次课程")
                    .setMessage(DAY.format(original.starts()) + " · " + original.title())
                    .setNegativeButton("取消", null)
                    .setPositiveButton("移除", (confirmation, which) -> {
                        List<Lesson> lessons = store.lessons();
                        lessons.remove(original);
                        if (store.saveLessons(lessons)) {
                            dialog.dismiss();
                            render();
                        } else {
                            message("保存失败，请重试");
                        }
                    }).show()));
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String title = name.getText().toString().trim();
            if (title.isEmpty() || title.length() > 120) {
                name.setError("请填写课程名称（最多 120 字）");
                return;
            }
            if (!time[1].isAfter(time[0])) {
                message("结束时间需要晚于开始时间");
                return;
            }
            String repeat = weeks.getText().toString().trim();
            if (!repeat.isEmpty() && !repeat.matches("([1-9]|[1-4][0-9]|5[0-2])")) {
                weeks.setError("周数须在 1 到 52 之间");
                return;
            }
            List<Lesson> lessons = store.lessons();
            if (original != null) lessons.remove(original);
            int count = repeat.isEmpty() ? 1 : Integer.parseInt(repeat);
            for (int week = 0; week < count; week++) {
                LocalDate occurrence = date[0].plusWeeks(week);
                Lesson lesson = new Lesson(title, room.getText().toString().trim(), occurrence.atTime(time[0]),
                        occurrence.atTime(time[1]), Lesson.Source.MANUAL);
                if (!lessons.contains(lesson)) lessons.add(lesson);
            }
            if (!store.saveLessons(lessons)) {
                message("保存失败，请重试");
                return;
            }
            dialog.dismiss();
            changeDay(date[0]);
        });
    }

    private TextView timeButton(String caption, LocalTime[] times, int index) {
        TextView button = button(getString(R.string.time_button, caption, CLOCK.format(times[index])), false, () -> {});
        button.setOnClickListener(view -> new TimePickerDialog(this, (picker, hour, minute) -> {
            times[index] = LocalTime.of(hour, minute);
            button.setText(getString(R.string.time_button, caption, CLOCK.format(times[index])));
        }, times[index].getHour(), times[index].getMinute(), true).show());
        return button;
    }

    private void addNavigation(LinearLayout root) {
        LinearLayout navigation = row();
        String[] tabs = {"home", "week", "life"};
        String[] titles = {"首页", "课表", "生活"};
        String[] icons = {"home", "calendar", "water"};
        for (int index = 0; index < tabs.length; index++) {
            String target = tabs[index];
            boolean active = screen.equals(target);
            LinearLayout item = column();
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, dp(5), 0, dp(7));
            View marker = new View(this);
            marker.setBackgroundColor(active ? GREEN : PAPER);
            item.addView(marker, new LinearLayout.LayoutParams(dp(22), dp(2)));
            gap(item, 4);
            item.addView(new LineIcon(this, icons[index], active ? GREEN : MUTED),
                    new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView caption = label(titles[index], 12, active ? GREEN : MUTED, active);
            caption.setGravity(Gravity.CENTER);
            item.addView(caption);
            item.setBackground(press(PAPER, PAPER));
            item.setOnClickListener(view -> show(target));
            item.setFocusable(true);
            item.setContentDescription(titles[index]);
            item.setSelected(active);
            navigation.addView(item, weight());
        }
        root.addView(navigation);
    }

    private List<Lesson> onDate(List<Lesson> lessons, LocalDate date) {
        List<Lesson> result = new ArrayList<>();
        for (Lesson lesson : lessons) {
            if (lesson.starts().toLocalDate().equals(date)) result.add(lesson);
        }
        return result;
    }

    private AlertDialog form(String title, LinearLayout fields, String positive) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        return new AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton("取消", null)
                .setPositiveButton(positive, null).show();
    }

    private LinearLayout dialogFields() {
        LinearLayout fields = column();
        fields.setPadding(dp(22), dp(10), dp(22), dp(10));
        return fields;
    }

    private EditText input(String hint, int type) {
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setInputType(type);
        field.setHint(hint);
        field.setTextSize(16);
        field.setMinHeight(dp(48));
        return field;
    }

    private TextView button(String caption, boolean primary, Runnable action) {
        TextView button = label(caption, 14, primary ? Color.WHITE : GREEN, true);
        button.setMinHeight(dp(45));
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(9), dp(8), dp(9), dp(8));
        button.setBackground(press(primary ? GREEN : PANEL, primary ? GREEN : LINE));
        button.setOnClickListener(view -> action.run());
        button.setFocusable(true);
        return button;
    }

    private View iconButton(String icon, String description, Runnable action) {
        FrameLayout frame = new FrameLayout(this);
        frame.addView(new LineIcon(this, icon, GREEN), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        frame.setBackground(press(PANEL, LINE));
        frame.setContentDescription(description);
        frame.setOnClickListener(view -> action.run());
        frame.setFocusable(true);
        return frame;
    }

    private TextView label(String text, float size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(color);
        label.setTextSize(size);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    private int dp(float units) {
        return Math.round(units * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        return new LinearLayout(this);
    }

    private static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, -2, 1f);
    }

    private void gap(LinearLayout layout, int size) {
        layout.addView(new View(this), new LinearLayout.LayoutParams(1, dp(size)));
    }

    private void separate(LinearLayout row) {
        row.addView(new View(this), new LinearLayout.LayoutParams(dp(8), 1));
    }

    private void rule(LinearLayout layout, int color) {
        View rule = new View(this);
        rule.setBackgroundColor(color);
        layout.addView(rule, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private GradientDrawable outline(int fill, int border) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setStroke(dp(1), border);
        return shape;
    }

    private RippleDrawable press(int fill, int border) {
        return new RippleDrawable(ColorStateList.valueOf(0x2621624f), outline(fill, border), null);
    }

    private void message(String notice) {
        Toast.makeText(this, notice, Toast.LENGTH_SHORT).show();
    }

    private static LocalDate today() {
        return LocalDate.now(Lesson.CAMPUS_ZONE);
    }
}
