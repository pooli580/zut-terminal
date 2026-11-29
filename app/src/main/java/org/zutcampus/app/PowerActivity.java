package org.zutcampus.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONException;

import java.io.IOException;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Consumer;

public final class PowerActivity extends Activity {
    static final int REQUEST = 44;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private PowerAccountStore store;
    private PowerAccountStore.Account account;
    private PowerClient.Captcha captcha;
    private ImageView captchaView;
    private TextView status;

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        store = new PowerAccountStore(this);
        account = store.read();
        render("");
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private void render(String notice) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        AuxUi.systemBars(scroll);
        LinearLayout content = AuxUi.column(this);
        content.setPadding(dp(20), dp(16), dp(20), dp(20));
        scroll.addView(content);
        Button back = button("‹ 返回", false);
        back.setOnClickListener(view -> finish());
        content.addView(back, new LinearLayout.LayoutParams(dp(90), dp(48)));
        add(content, AuxUi.text(this, "易校园电费", 29, AuxUi.INK), 12);
        add(content, AuxUi.text(this, "用易校园手机号登录后，直接读取本寝室余额。", 14, AuxUi.MUTED), 8);
        status = AuxUi.text(this, notice, 14, AuxUi.MUTED);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if (account == null) {
            loginForm(content);
        } else if (account.room() == null) {
            roomPrompt(content);
        } else {
            balanceView(content);
        }
        add(content, status, 12);
        setContentView(scroll);
    }

    private void loginForm(LinearLayout content) {
        EditText phone = input("易校园手机号", InputType.TYPE_CLASS_PHONE);
        EditText school = input("学校代码，默认 10465（中原工学院）", InputType.TYPE_CLASS_NUMBER);
        school.setText(PowerClient.DEFAULT_SCHOOL_CODE);
        captchaView = new ImageView(this);
        captchaView.setAdjustViewBounds(true);
        captchaView.setMaxHeight(dp(120));
        EditText typed = input("图形验证码", InputType.TYPE_CLASS_TEXT);
        Button refreshCaptcha = button("换一张", false);
        Button send = button("获取短信验证码", true);
        EditText code = input("6 位短信验证码", InputType.TYPE_CLASS_NUMBER);
        Button login = button("登录", true);
        add(content, phone, 16);
        add(content, school, 6);
        add(content, captchaView, 10);
        add(content, typed, 6);
        add(content, refreshCaptcha, 6);
        add(content, send, 10);
        add(content, code, 10);
        add(content, login, 10);
        refreshCaptcha.setOnClickListener(view -> loadCaptcha(school.getText().toString().trim()));
        send.setOnClickListener(view -> {
            String number = phone.getText().toString().trim();
            if (!number.matches("1[3-9][0-9]{9}")) {
                phone.requestFocus();
                status.setText("请输入 11 位手机号");
                return;
            }
            String schoolCode = validSchool(school);
            if (schoolCode == null) return;
            if (captcha == null) {
                status.setText("验证码图片还没加载好，请点「换一张」重试");
                return;
            }
            send.setEnabled(false);
            status.setText("正在发送短信…");
            String typedCode = typed.getText().toString().trim();
            worker.execute(() -> {
                try {
                    PowerClient.sendCode(store.deviceId(), schoolCode, captcha, number, typedCode);
                    show(() -> {
                        send.setEnabled(true);
                        status.setText("短信已发送，请查收后填写验证码");
                        code.requestFocus();
                    });
                } catch (IOException | JSONException error) {
                    show(() -> {
                        send.setEnabled(true);
                        fail(error);
                        loadCaptcha(schoolCode);
                    });
                }
            });
        });
        login.setOnClickListener(view -> {
            String number = phone.getText().toString().trim();
            if (!number.matches("1[3-9][0-9]{9}")) {
                phone.requestFocus();
                status.setText("请输入 11 位手机号");
                return;
            }
            String schoolCode = validSchool(school);
            if (schoolCode == null) return;
            String sms = code.getText().toString().trim();
            if (!sms.matches("[0-9]{4,8}")) {
                code.requestFocus();
                status.setText("请填写短信验证码");
                return;
            }
            InputMethodManager keyboard = getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(code.getWindowToken(), 0);
            login.setEnabled(false);
            send.setEnabled(false);
            status.setText("正在登录…");
            worker.execute(() -> {
                try {
                    PowerClient.Session session = PowerClient.login(store.deviceId(), schoolCode, number, sms);
                    PowerAccountStore.Account fresh = new PowerAccountStore.Account(session, null, "", "", "", 0);
                    show(() -> {
                        if (!remember(fresh)) return;
                        render("登录成功");
                        chooseRoom();
                    });
                } catch (IOException | JSONException error) {
                    show(() -> {
                        login.setEnabled(true);
                        send.setEnabled(true);
                        fail(error);
                    });
                }
            });
        });
        loadCaptcha(PowerClient.DEFAULT_SCHOOL_CODE);
    }

    private String validSchool(EditText school) {
        String code = school.getText().toString().trim();
        if (!code.matches("[0-9]{5,8}")) {
            school.requestFocus();
            status.setText("学校代码应为 5 到 8 位数字");
            return null;
        }
        return code;
    }

    private void loadCaptcha(String schoolCode) {
        status.setText("正在获取图形验证码…");
        worker.execute(() -> {
            try {
                PowerClient.Captcha fresh = PowerClient.begin(store.deviceId(), schoolCode);
                Bitmap bitmap = decode(fresh.image());
                show(() -> {
                    captcha = fresh;
                    if (bitmap != null) {
                        captchaView.setImageBitmap(bitmap);
                        status.setText("请填写图里的字符，再获取短信验证码");
                    } else {
                        status.setText("图形验证码无法显示，请点「换一张」重试");
                        captcha = null;
                    }
                });
            } catch (IOException | JSONException error) {
                show(() -> {
                    captcha = null;
                    fail(error);
                });
            }
        });
    }

    private void roomPrompt(LinearLayout content) {
        add(content, AuxUi.text(this, "还没有绑定寝室。可以读取易校园里已绑定的房间，也可以手动选择。", 14, AuxUi.MUTED), 16);
        Button choose = button("读取我的寝室", true);
        Button manual = button("手动选择校区与房间", false);
        Button logout = button("退出登录", false);
        add(content, choose, 16);
        add(content, manual, 6);
        add(content, logout, 6);
        choose.setOnClickListener(view -> chooseRoom());
        manual.setOnClickListener(view -> chooseArea());
        logout.setOnClickListener(view -> leave("已退出易校园登录"));
    }

    private void balanceView(LinearLayout content) {
        add(content, AuxUi.text(this, "已绑定房间", 15, AuxUi.MUTED), 18);
        add(content, AuxUi.text(this, account.display(), 22, AuxUi.INK), 5);
        add(content, AuxUi.text(this, "当前余额", 15, AuxUi.MUTED), 18);
        String amount = account.amount().isEmpty() ? "暂无查询结果" : account.unit() + account.amount();
        add(content, AuxUi.text(this, amount, 29, AuxUi.INK), 5);
        if (account.checkedAt() > 0) {
            String checked = ShowerAccountActivity.STAMP.format(Instant.ofEpochMilli(account.checkedAt()));
            add(content, AuxUi.text(this, "查询于 " + checked, 13, AuxUi.MUTED), 5);
        }
        Button refresh = button("刷新余额", true);
        Button change = button("切换寝室", false);
        Button logout = button("退出登录", false);
        add(content, refresh, 18);
        add(content, change, 6);
        add(content, logout, 6);
        refresh.setOnClickListener(view -> refresh());
        change.setOnClickListener(view -> chooseRoom());
        logout.setOnClickListener(view -> leave("已退出易校园登录"));
        if (account.amount().isEmpty()) refresh();
    }

    private void chooseRoom() {
        PowerAccountStore.Account current = account;
        if (current == null) return;
        status.setText("正在读取绑定的寝室…");
        worker.execute(() -> {
            try {
                List<PowerClient.Room> rooms = PowerClient.rooms(current.session());
                show(() -> {
                    if (rooms.isEmpty()) {
                        new AlertDialog.Builder(this)
                                .setTitle("没有读到已绑定的寝室")
                                .setMessage("可以手动选择校区、楼栋、楼层和房间，选好后会记住这个房间。")
                                .setNegativeButton("取消", null)
                                .setPositiveButton("手动选择", (dialog, which) -> chooseArea())
                                .show();
                        return;
                    }
                    if (rooms.size() == 1) {
                        bind(rooms.get(0));
                        return;
                    }
                    String[] names = new String[rooms.size()];
                    for (int index = 0; index < rooms.size(); index++) names[index] = rooms.get(index).caption();
                    new AlertDialog.Builder(this).setTitle("选择寝室")
                            .setItems(names, (dialog, which) -> bind(rooms.get(which)))
                            .setNegativeButton("取消", null)
                            .show();
                });
            } catch (IOException | JSONException error) {
                show(() -> fail(error));
            }
        });
    }

    private void chooseArea() {
        PowerAccountStore.Account current = account;
        if (current == null) return;
        status.setText("正在读取校区…");
        worker.execute(() -> {
            try {
                List<PowerClient.Choice> list = PowerClient.areas(current.session());
                show(() -> pick("选择校区", list, area -> chooseBuilding(area)));
            } catch (IOException | JSONException error) {
                show(() -> fail(error));
            }
        });
    }

    private void chooseBuilding(PowerClient.Choice area) {
        PowerAccountStore.Account current = account;
        if (current == null) return;
        status.setText("正在读取宿舍楼…");
        worker.execute(() -> {
            try {
                List<PowerClient.Choice> list = PowerClient.buildings(current.session(), area.code());
                show(() -> pick("选择宿舍楼", list, building -> chooseFloor(area, building)));
            } catch (IOException | JSONException error) {
                show(() -> fail(error));
            }
        });
    }

    private void chooseFloor(PowerClient.Choice area, PowerClient.Choice building) {
        PowerAccountStore.Account current = account;
        if (current == null) return;
        status.setText("正在读取楼层…");
        worker.execute(() -> {
            try {
                List<PowerClient.Choice> list = PowerClient.floors(current.session(), area.code(), building.code());
                show(() -> pick("选择楼层", list, floor -> chooseManualRoom(area, building, floor)));
            } catch (IOException | JSONException error) {
                show(() -> fail(error));
            }
        });
    }

    private void chooseManualRoom(PowerClient.Choice area, PowerClient.Choice building, PowerClient.Choice floor) {
        PowerAccountStore.Account current = account;
        if (current == null) return;
        status.setText("正在读取房间…");
        worker.execute(() -> {
            try {
                List<PowerClient.Choice> list = PowerClient.roomChoices(current.session(), area.code(),
                        building.code(), floor.code());
                show(() -> pick("选择房间", list, room -> bind(new PowerClient.Room(area.code(), building.code(),
                        floor.code(), room.code(),
                        PowerClient.joinLabel(area.name(), building.name(), floor.name(), room.name())))));
            } catch (IOException | JSONException error) {
                show(() -> fail(error));
            }
        });
    }

    private void pick(String title, List<PowerClient.Choice> choices, Consumer<PowerClient.Choice> chosen) {
        if (isFinishing() || isDestroyed()) return;
        if (choices.isEmpty()) {
            status.setText("易校园没有返回「" + title.replace("选择", "") + "」列表，可能接口已调整");
            return;
        }
        String[] names = new String[choices.size()];
        for (int index = 0; index < choices.size(); index++) names[index] = choices.get(index).caption();
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(names, (dialog, which) -> chosen.accept(choices.get(which)))
                .setNegativeButton("取消", null)
                .show();
    }

    private void bind(PowerClient.Room room) {
        if (account == null) return;
        PowerAccountStore.Account updated = account.withRoom(room);
        if (!store.save(updated)) {
            status.setText("无法在本机保存寝室，请重试");
            return;
        }
        account = updated;
        render("已绑定 " + room.caption());
        refresh();
    }

    private void refresh() {
        PowerAccountStore.Account current = account;
        if (current == null || current.room() == null) return;
        status.setText("正在查询电费…");
        worker.execute(() -> {
            try {
                PowerClient.Balance balance = PowerClient.balance(current.session(), current.room());
                PowerAccountStore.Account checked = current.withBalance(balance);
                show(() -> {
                    if (store.save(checked)) {
                        account = checked;
                        render("余额已更新");
                    } else {
                        status.setText("查询成功，但无法在本机保存结果");
                    }
                });
            } catch (IOException | JSONException error) {
                show(() -> fail(error));
            }
        });
    }

    private boolean remember(PowerAccountStore.Account value) {
        if (!store.save(value)) {
            status.setText("无法在手机上保存登录状态，请重试");
            return false;
        }
        account = value;
        setResult(RESULT_OK);
        return true;
    }

    private void leave(String notice) {
        if (!store.clear()) {
            status.setText("无法清除本机登录状态，请重试");
            return;
        }
        account = null;
        captcha = null;
        setResult(RESULT_OK);
        render(notice);
    }

    private void fail(Exception error) {
        if (error instanceof PowerClient.ServiceError denied) {
            status.setText(denied.getMessage());
        } else if (error instanceof JSONException) {
            status.setText("易校园返回的数据与预期不符，接口可能已调整");
        } else {
            status.setText("暂时无法连接易校园，请检查网络后重试");
        }
    }

    private Bitmap decode(String image) {
        try {
            byte[] bytes = Base64.getDecoder().decode(image);
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (IllegalArgumentException unusable) {
            return null;
        }
    }

    private void show(Runnable result) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) result.run();
        });
    }

    private EditText input(String hint, int type) {
        EditText entry = new EditText(this);
        entry.setSingleLine(true);
        entry.setInputType(type);
        entry.setHint(hint);
        entry.setTextColor(AuxUi.INK);
        entry.setSaveEnabled(false);
        return entry;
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

    private void add(LinearLayout content, View view, int top) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(top);
        content.addView(view, size);
    }

    private int dp(int value) {
        return AuxUi.dp(this, value);
    }
}
