package org.zutcampus.app;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;

final class ShowerClient {
    private static final String BASE = "https://v3-api.china-qzxy.cn";
    private static final String PROTOCOL_VERSION = "6.5.28";
    private static final int MAX_RESPONSE_BYTES = 65536;

    record Session(String phone, String userId, String accountId, String projectId, String token) {}

    static final class ServiceError extends IOException {
        final boolean expired;

        ServiceError(String message, boolean expired) {
            super(message);
            this.expired = expired;
        }
    }

    static Session login(String phone, String password) throws IOException, JSONException {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("telephone", phone);
        fields.put("password", passwordForProvider(password));
        fields.put("phoneSystem", "android");
        fields.put("type", "0");
        fields.put("version", PROTOCOL_VERSION);
        return parseSession(request("/user/login", fields, true), phone);
    }

    static String balance(Session session) throws IOException, JSONException {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("loginCode", session.token());
        fields.put("userId", session.userId());
        fields.put("accountId", session.accountId());
        fields.put("projectId", session.projectId());
        fields.put("telephone", session.phone());
        fields.put("telPhone", session.phone());
        fields.put("phoneSystem", "android");
        fields.put("version", PROTOCOL_VERSION);
        return parseBalance(request("/account/wallet", fields, false));
    }

    static Session parseSession(JSONObject response, String phone) throws IOException, JSONException {
        if (!response.optBoolean("success")) throw new ServiceError("登录失败，请核对手机号和密码", false);
        JSONObject data = response.getJSONObject("data");
        JSONObject account = data.getJSONObject("userAccount");
        String token = data.optString("loginCode");
        if (token.isEmpty() || token.length() > 256) throw new JSONException("session");
        return new Session(phone, identifier(data, "userId"), identifier(account, "accountId"),
                identifier(account, "projectId"), token);
    }

    static String parseBalance(JSONObject response) throws IOException, JSONException {
        if (!response.optBoolean("success")) {
            String error = response.optString("errorMessage").toLowerCase(Locale.ROOT);
            boolean expired = error.contains("登录") || error.contains("过期") || error.contains("失效")
                    || error.contains("认证") || error.contains("token");
            throw new ServiceError(expired ? "登录已失效，请重新登录" : "趣智校园暂时未返回余额", expired);
        }
        String money = response.getJSONObject("data").optString("money");
        if (!money.matches("-?[0-9]{1,10}(\\.[0-9]{1,3})?")) throw new JSONException("balance");
        BigDecimal amount = new BigDecimal(money).stripTrailingZeros();
        return amount.setScale(Math.max(2, amount.scale())).toPlainString();
    }

    private static String identifier(JSONObject object, String name) throws JSONException {
        String id = object.optString(name);
        if (!id.matches("[1-9][0-9]{0,18}")) throw new JSONException(name);
        return id;
    }

    private static String passwordForProvider(String password) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(password.getBytes(StandardCharsets.UTF_8));
            StringBuilder encoded = new StringBuilder(10);
            for (int i = digest.length - 5; i < digest.length; i++) {
                encoded.append(Character.forDigit((digest[i] >> 4) & 15, 16));
                encoded.append(Character.forDigit(digest[i] & 15, 16));
            }
            return encoded.toString().toUpperCase(Locale.ROOT);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private static JSONObject request(String path, Map<String, String> fields, boolean post) throws IOException, JSONException {
        StringBuilder form = new StringBuilder();
        for (Map.Entry<String, String> field : fields.entrySet()) {
            if (form.length() > 0) form.append('&');
            form.append(field.getKey()).append('=').append(URLEncoder.encode(field.getValue(), "UTF-8"));
        }
        URL address = new URL(BASE + path + (post ? "" : "?" + form));
        HttpsURLConnection connection = (HttpsURLConnection) address.openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(8000);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", "application/json");
        try {
            if (post) {
                byte[] body = form.toString().getBytes(StandardCharsets.UTF_8);
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }
            int code = connection.getResponseCode();
            if (code == 401 || code == 403) {
                throw new ServiceError(post ? "登录申请被趣智校园拒绝" : "登录已失效，请重新登录", !post);
            }
            if (code != 200) throw new IOException("Unexpected response");
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (output.size() + count > MAX_RESPONSE_BYTES) throw new IOException("Response too large");
                    output.write(buffer, 0, count);
                }
                return new JSONObject(output.toString(StandardCharsets.UTF_8.name()));
            }
        } finally {
            connection.disconnect();
        }
    }

    private ShowerClient() {}
}
