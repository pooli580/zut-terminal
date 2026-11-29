package org.zutcampus.app;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONException;

import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ShowerAccountActivity extends Activity {
    static final int REQUEST = 43;
    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.SIMPLIFIED_CHINESE)
            .withZone(Lesson.CAMPUS_ZONE);

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private ShowerAccountStore store;
    private ShowerAccountStore.Account account;

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        store = new ShowerAccountStore(this);
        account = store.read();
        render("");
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private void render(String message) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        AuxUi.systemBars(scroll);
        LinearLayout content = AuxUi.column(this);
        content.setPadding(dp(20), dp(16), dp(20), dp(20));
        scroll.addView(content);
        Button back = button("‹ 返回", false);
        back.setOnClickListener(view -> finish());
        content.addView(back, new LinearLayout.LayoutParams(dp(90), dp(48)));
        add(content, AuxUi.text(this, "趣智校园账号", 29, AuxUi.INK), 12);
        if (account == null) {
            add(content, AuxUi.text(this, "使用已注册的趣智校园手机号和密码登录。", 14, AuxUi.MUTED), 8);
            loginForm(content, message);
        } else {
            balanceView(content, message);
        }
        setContentView(scroll);
    }

    private void loginForm(LinearLayout content, String message) {
        EditText phone = input("趣智校园手机号", InputType.TYPE_CLASS_PHONE);
        EditText password = input("趣智校园密码",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        add(content, phone, 16);
        add(content, password, 6);
        Button login = button("登录", true);
        TextView status = status(message);
        add(content, login, 14);
        add(content, status, 10);
        login.setOnClickListener(view -> {
            String number = phone.getText().toString().trim();
            if (!number.matches("1[3-9][0-9]{9}")) {
                phone.requestFocus();
                status.setText(R.string.shower_phone_required);
                return;
            }
            String secret = password.getText().toString();
            if (secret.isEmpty() || secret.length() > 128) {
                password.requestFocus();
                status.setText("请填写趣智校园密码");
                return;
            }
            InputMethodManager keyboard = getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(password.getWindowToken(), 0);
            password.getText().clear();
            phone.setEnabled(false);
            password.setEnabled(false);
            login.setEnabled(false);
            status.setText("正在登录…");
            worker.execute(() -> {
                try {
                    ShowerClient.Session session = ShowerClient.login(number, secret);
                    ShowerAccountStore.Account loggedIn = new ShowerAccountStore.Account(session, "", 0);
                    try {
                        ShowerAccountStore.Account withBalance = loggedIn.withBalance(ShowerClient.balance(session));
                        show(() -> { if (remember(withBalance)) render(""); });
                    } catch (ShowerClient.ServiceError failed) {
                        show(() -> {
                            if (failed.expired) render(failed.getMessage());
                            else if (remember(loggedIn)) render(failed.getMessage());
                        });
                    } catch (IOException | JSONException unavailable) {
                        show(() -> { if (remember(loggedIn)) render("已登录，暂时无法读取余额"); });
                    }
                } catch (ShowerClient.ServiceError denied) {
                    show(() -> render(denied.getMessage()));
                } catch (IOException | JSONException unavailable) {
                    show(() -> render("趣智校园暂时无法登录，请稍后再试"));
                }
            });
        });
    }

    private void balanceView(LinearLayout content, String message) {
        add(content, AuxUi.text(this, "趣智钱包余额", 15, AuxUi.MUTED), 18);
        String amount = account.amount().isEmpty() ? "暂无查询结果" : "¥" + account.amount();
        add(content, AuxUi.text(this, amount, 29, AuxUi.INK), 5);
        if (account.checkedAt() > 0) {
            String checked = STAMP.format(Instant.ofEpochMilli(account.checkedAt()));
            add(content, AuxUi.text(this, "查询于 " + checked, 13, AuxUi.MUTED), 5);
        }
        Button refresh = button("刷新余额", true);
        Button logout = button("退出账号", false);
        TextView status = status(message);
        add(content, refresh, 18);
        add(content, logout, 6);
        add(content, status, 10);
        refresh.setOnClickListener(view -> {
            refresh.setEnabled(false);
            logout.setEnabled(false);
            status.setText("正在查询趣智钱包…");
            ShowerAccountStore.Account current = account;
            worker.execute(() -> {
                try {
                    ShowerAccountStore.Account checked = current.withBalance(ShowerClient.balance(current.session()));
                    show(() -> { if (remember(checked)) render(""); });
                } catch (ShowerClient.ServiceError failed) {
                    show(() -> {
                        if (failed.expired) leave(failed.getMessage());
                        else render(failed.getMessage());
                    });
                } catch (IOException | JSONException unavailable) {
                    show(() -> render("暂时无法读取余额，可稍后刷新"));
                }
            });
        });
        logout.setOnClickListener(view -> leave("已退出账号"));
    }

    private boolean remember(ShowerAccountStore.Account value) {
        if (!store.save(value)) {
            render("无法在手机上保存本次登录，请重试");
            return false;
        }
        account = value;
        setResult(RESULT_OK);
        return true;
    }

    private void leave(String message) {
        if (!store.clear()) {
            render("无法清除本机登录状态，请重试");
            return;
        }
        account = null;
        setResult(RESULT_OK);
        render(message);
    }

    private void show(Runnable result) {
        runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) result.run(); });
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

    private TextView status(String message) {
        TextView text = AuxUi.text(this, message, 14, AuxUi.MUTED);
        text.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        return text;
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
