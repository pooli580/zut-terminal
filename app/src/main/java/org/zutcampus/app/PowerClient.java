package org.zutcampus.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Yixiaoyuan (小富宝) electricity client.
 *
 * <p>Signing in takes a phone number, a graphic captcha and an SMS code; the
 * resulting session is exchanged for the shiroJID cookie that the electricity
 * endpoints require. The scheme is not documented by the vendor and mirrors the
 * official app, so every step stays defensive about its own assumptions.
 */
final class PowerClient {
    static final String DEFAULT_SCHOOL_CODE = "10465";
    private static final String COMPUS_BASE = "https://compus.xiaofubao.com";
    private static final String APPLICATION_BASE = "https://application.xiaofubao.com";
    private static final String AUTH_BASE = "https://auth.xiaofubao.com";
    private static final String APP_VERSION = "730";
    private static final String APP_ALL_VERSION = "7.3.6";
    private static final String PLATFORM = "YUNMA_APP";
    private static final String CLIENT_ID = "65l3attk4r095ib";
    private static final String ELECTRICITY_APP_ID = "1810181825222034";
    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 12; Android for arm64; wv)"
            + " AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/126.0.6478.186 Mobile Safari/537.36"
            + " ZJYXYwebviewbroswer ZJYXYAndroid tourCustomer/yunmaapp.NET/7.3.6/%s";
    private static final int TIMEOUT = 15000;
    private static final int MAX_BYTES = 262144;

    record Captcha(String securityToken, String image) {}

    record Session(String phone, String schoolCode, String userId, String shiroJid) {}

    record Room(String areaId, String buildingCode, String floorCode, String roomCode, String label) {
        String caption() {
            return label.isEmpty() ? "已绑定房间" : label;
        }
    }

    record Balance(String amount, String unit, String roomLabel) {}

    record Choice(String code, String name) {
        String caption() {
            return name.isEmpty() ? code : name;
        }
    }

    record Building(String areaId, String areaName, String code, String name) {
        String caption() {
            String label = joinLabel(areaName, name.isEmpty() ? code : name);
            return name.isEmpty() ? label : label + "（" + code + "）";
        }
    }

    static final class ServiceError extends IOException {
        final String kind;

        ServiceError(String message, String kind) {
            super(message);
            this.kind = kind;
        }
    }

    static Captcha begin(String deviceId, String schoolCode) throws IOException, JSONException {
        String token = object(compus(deviceId, schoolCode, "/common/security/token",
                fields("sceneCode", "app_user_login")), "securityToken").optString("securityToken").trim();
        if (token.length() != 56) throw new ServiceError("易校园没有返回有效的登录票据", "token");
        String image = captchaImage(compus(deviceId, schoolCode, "/common/security/imageCaptcha",
                fields("securityToken", token)).opt("data"));
        if (image.isEmpty()) throw new ServiceError("易校园没有下发图形验证码", "captcha");
        return new Captcha(token, image);
    }

    static void sendCode(String deviceId, String schoolCode, Captcha captcha, String phone, String typed)
            throws IOException, JSONException {
        LinkedHashMap<String, String> form = new LinkedHashMap<>();
        form.put("securityToken", captcha.securityToken());
        form.put("mobilePhone", phone);
        form.put("sendCount", "1");
        form.put("appSecurityToken", appSecurityToken(deviceId, captcha.securityToken(),
                System.currentTimeMillis()));
        if (!typed.isEmpty()) form.put("imageCaptchaValue", typed);
        compus(deviceId, schoolCode, "/compus/user/sendLoginVerificationCode", form);
    }

    static Session login(String deviceId, String schoolCode, String phone, String code)
            throws IOException, JSONException {
        LinkedHashMap<String, String> form = new LinkedHashMap<>();
        form.put("mobilePhone", phone);
        form.put("verificationCode", code);
        form.put("appAllVersion", APP_ALL_VERSION);
        form.put("appPlatform", "Android");
        form.put("brand", "Android");
        form.put("clientId", CLIENT_ID);
        form.put("invitationCode", "");
        form.put("mobileType", "Android for arm64");
        form.put("osType", "Android");
        form.put("osVersion", "12");
        String userId = object(compus(deviceId, schoolCode, "/login/doLoginByVerificationCode", form),
                "用户信息").optString("id").trim();
        if (userId.isEmpty()) throw new ServiceError("登录成功，但没有拿到用户标识", "upstream");
        return new Session(phone, schoolCode, userId,
                sessionToken(deviceId, authorizeCode(deviceId, schoolCode, userId)));
    }

    static List<Room> rooms(Session session) throws IOException, JSONException {
        JSONObject body = application("/app/electric/queryBind",
                fields("bindType", "1", "platform", PLATFORM), session.shiroJid());
        JSONArray rows = body.optJSONArray("rows");
        if (rows == null) {
            JSONObject data = body.optJSONObject("data");
            rows = data == null ? null : data.optJSONArray("rows");
        }
        List<Room> rooms = new ArrayList<>();
        if (rows == null) return rooms;
        for (int index = 0; index < rows.length() && index < 50; index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            String roomCode = first(row, "roomCode", "roomNo");
            if (roomCode.isEmpty()) continue;
            rooms.add(new Room(first(row, "areaId", "areaNo"), first(row, "buildingCode", "buildNo"),
                    first(row, "floorCode", "floorNo"), roomCode, label(row)));
        }
        return rooms;
    }

    static Balance balance(Session session, Room room) throws IOException, JSONException {
        LinkedHashMap<String, String> form = new LinkedHashMap<>();
        form.put("areaId", room.areaId());
        form.put("buildingCode", room.buildingCode());
        form.put("floorCode", room.floorCode());
        form.put("roomCode", room.roomCode());
        form.put("platform", PLATFORM);
        JSONObject data = object(application("/app/electric/queryRoomSurplus", form, session.shiroJid()), "电费");
        String name = data.optString("displayRoomName").trim();
        if (name.isEmpty()) name = room.label();
        String amount = money(data.optString("amount"));
        String energy = money(data.optString("surplus"));
        if (data.optInt("isShowMoney", 1) != 0 && !amount.isEmpty()) return new Balance(amount, "¥", name);
        if (!energy.isEmpty()) return new Balance(energy, "度", name);
        if (amount.isEmpty()) throw new ServiceError("易校园没有返回可用的余额", "upstream");
        return new Balance(amount, "¥", name);
    }

    static List<Choice> areas(Session session) throws IOException, JSONException {
        return choices(application("/app/electric/queryArea",
                fields("type", "1", "platform", PLATFORM), session.shiroJid()),
                new String[] {"id", "areaId"}, new String[] {"name", "areaName"});
    }

    static List<Choice> buildings(Session session, String areaId) throws IOException, JSONException {
        return choices(application("/app/electric/queryBuilding",
                fields("areaId", areaId, "platform", PLATFORM), session.shiroJid()),
                new String[] {"buildingCode", "buildNo"}, new String[] {"buildingName", "name"});
    }

    static List<Building> allBuildings(Session session) throws IOException, JSONException {
        List<Building> result = new ArrayList<>();
        for (Choice area : areas(session)) {
            for (Choice building : buildings(session, area.code())) {
                result.add(new Building(area.code(), area.name(), building.code(), building.name()));
            }
        }
        return result;
    }

    static List<Choice> floors(Session session, String areaId, String buildingCode)
            throws IOException, JSONException {
        return choices(application("/app/electric/queryFloor",
                fields("areaId", areaId, "buildingCode", buildingCode, "platform", PLATFORM),
                session.shiroJid()),
                new String[] {"floorCode", "floorNo"}, new String[] {"floorName", "name"});
    }

    static List<Choice> roomChoices(Session session, String areaId, String buildingCode, String floorCode)
            throws IOException, JSONException {
        return choices(application("/app/electric/queryRoom",
                fields("areaId", areaId, "buildingCode", buildingCode, "floorCode", floorCode,
                        "platform", PLATFORM), session.shiroJid()),
                new String[] {"roomCode", "roomNo"}, new String[] {"roomName", "displayRoomName", "name"});
    }

    static String joinLabel(String... parts) {
        StringBuilder text = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.isEmpty()) continue;
            if (text.length() > 0) text.append(' ');
            text.append(part);
        }
        return text.toString();
    }

    private static List<Choice> choices(JSONObject body, String[] codes, String[] names) {
        JSONArray rows = body.optJSONArray("rows");
        if (rows == null) {
            JSONObject data = body.optJSONObject("data");
            rows = data == null ? null : data.optJSONArray("rows");
        }
        List<Choice> list = new ArrayList<>();
        if (rows == null) return list;
        for (int index = 0; index < rows.length() && index < 500; index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            String code = "";
            for (String key : codes) {
                code = row.optString(key, "").trim();
                if (!code.isEmpty()) break;
            }
            if (code.isEmpty() || code.length() > 64) continue;
            String name = "";
            for (String key : names) {
                name = row.optString(key, "").trim();
                if (!name.isEmpty()) break;
            }
            list.add(new Choice(code, name));
        }
        return list;
    }

    static String ymCode(String location) {
        if (location == null) return "";
        int start = location.indexOf("ymCode=");
        if (start < 0) return "";
        String rest = location.substring(start + 7);
        int end = rest.length();
        for (int index = 0; index < rest.length(); index++) {
            char mark = rest.charAt(index);
            if (mark == '&' || mark == '#') {
                end = index;
                break;
            }
        }
        return decode(rest.substring(0, end));
    }

    static String sign(Map<String, String> params) {
        StringBuilder payload = new StringBuilder();
        for (String value : new TreeMap<>(params).values()) {
            if (value == null || value.isEmpty()) continue;
            if (payload.length() > 0) payload.append('|');
            payload.append(value);
        }
        StringBuilder secret = new StringBuilder();
        String userId = params.get("ymId");
        if (userId != null && userId.length() >= 13) secret.append(userId, userId.length() - 13, userId.length());
        String deviceId = params.get("deviceId");
        if (deviceId != null && deviceId.length() >= 29) {
            secret.append(deviceId, deviceId.length() - 29, deviceId.length());
        }
        try {
            String digest = sha256Hex(secret.toString());
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(digest.substring(32).getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(
                    mac.doFinal(payload.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static String appSecurityToken(String deviceId, String securityToken, long stamp) throws ServiceError {
        if (securityToken.length() != 56) throw new ServiceError("易校园的登录票据格式已变化", "token");
        byte[] key = securityToken.substring(0, 16).getBytes(StandardCharsets.US_ASCII);
        try {
            String seed = new String(aes(Cipher.DECRYPT_MODE, key,
                    Base64.getDecoder().decode(securityToken.substring(32))), StandardCharsets.UTF_8);
            String raw = deviceId + "|YUNMA_APP|" + seed + "|" + stamp + "|" + APP_ALL_VERSION;
            String digest = md5Hex(md5Hex(raw).toUpperCase(Locale.ROOT)).toUpperCase(Locale.ROOT);
            return Base64.getEncoder().encodeToString(
                    aes(Cipher.ENCRYPT_MODE, key, (raw + "|" + digest).getBytes(StandardCharsets.UTF_8)));
        } catch (IllegalArgumentException | GeneralSecurityException unusable) {
            throw new ServiceError("易校园的登录票据无法解析", "token");
        }
    }

    static String money(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (!text.matches("-?[0-9]{1,9}(\\.[0-9]{1,4})?")) return "";
        try {
            BigDecimal amount = new BigDecimal(text);
            return amount.setScale(Math.max(2, amount.scale())).toPlainString();
        } catch (NumberFormatException unusable) {
            return "";
        }
    }

    static String captchaImage(Object data) {
        String text;
        if (data instanceof String) {
            text = (String) data;
        } else if (data instanceof JSONObject) {
            JSONObject object = (JSONObject) data;
            text = "";
            for (String key : new String[] {"image", "base64", "captcha", "img", "data"}) {
                text = object.optString(key, "").trim();
                if (!text.isEmpty()) break;
            }
            if (text.isEmpty()) {
                for (Iterator<String> keys = object.keys(); keys.hasNext(); ) {
                    String key = keys.next();
                    String lower = key.toLowerCase(Locale.ROOT);
                    if (lower.contains("image") || lower.contains("captcha")) {
                        text = object.optString(key, "").trim();
                        if (!text.isEmpty()) break;
                    }
                }
            }
        } else {
            text = "";
        }
        if (text.startsWith("data:")) {
            int comma = text.indexOf(',');
            if (comma > 0) text = text.substring(comma + 1);
        }
        return text.replaceAll("\\s", "");
    }

    private static String label(JSONObject row) {
        StringBuilder text = new StringBuilder();
        for (String key : new String[] {"areaName", "buildingName", "floorName", "roomName"}) {
            String part = row.optString(key, "").trim();
            if (part.isEmpty()) continue;
            if (text.length() > 0) text.append(' ');
            text.append(part);
        }
        if (text.length() > 0) return text.toString();
        String display = row.optString("displayRoomName", "").trim();
        return display.isEmpty() ? row.optString("roomCode", "").trim() : display;
    }

    private static String first(JSONObject row, String key, String alternate) {
        String value = row.optString(key, "").trim();
        return value.isEmpty() ? row.optString(alternate, "").trim() : value;
    }

    private static Map<String, String> fields(String... pairs) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) fields.put(pairs[index], pairs[index + 1]);
        return fields;
    }

    private static JSONObject compus(String deviceId, String schoolCode, String path,
                                     Map<String, String> fields) throws IOException, JSONException {
        TreeMap<String, String> params = new TreeMap<>();
        params.put("appVersion", APP_VERSION);
        params.put("deviceId", deviceId);
        params.put("platform", PLATFORM);
        params.put("schoolCode", schoolCode);
        params.put("nt", String.valueOf(System.currentTimeMillis()));
        for (Map.Entry<String, String> field : fields.entrySet()) {
            if (field.getValue() != null) params.put(field.getKey(), field.getValue());
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", String.format(Locale.ROOT, USER_AGENT, deviceId));
        headers.put("sign", sign(params));
        headers.put("Content-Type", "application/json;charset=UTF-8");
        JSONObject body = parse(send(COMPUS_BASE + path, "POST", json(params), headers), path);
        succeed(body);
        return body;
    }

    private static JSONObject application(String path, Map<String, String> fields, String session)
            throws IOException, JSONException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", String.format(Locale.ROOT, USER_AGENT, ""));
        if (!session.isEmpty()) headers.put("Cookie", "shiroJID=" + session);
        headers.put("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8");
        JSONObject body = parse(send(APPLICATION_BASE + path, "POST",
                form(fields).getBytes(StandardCharsets.UTF_8), headers), path);
        succeed(body);
        return body;
    }

    private static String authorizeCode(String deviceId, String schoolCode, String userId)
            throws IOException, JSONException {
        LinkedHashMap<String, String> query = new LinkedHashMap<>();
        query.put("bindSkip", "1");
        query.put("authType", "2");
        query.put("ymAppId", ELECTRICITY_APP_ID);
        query.put("callbackUrl", APPLICATION_BASE + "/");
        query.put("unionid", userId);
        query.put("schoolCode", schoolCode);
        query.put("ymAuthToken", "");
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", String.format(Locale.ROOT, USER_AGENT, deviceId));
        Reply reply = send(AUTH_BASE + "/authoriz/getCodeV2?" + form(query), "GET", null, headers);
        String code = ymCode(reply.header("Location"));
        if (!code.isEmpty()) return code;
        if (reply.body().contains("用户不存在")) {
            throw new ServiceError("这个手机号在电费系统里没有账号", "phone");
        }
        throw new ServiceError("没能换取电费系统的授权码，易校园可能已经改版", "upstream");
    }

    private static String sessionToken(String deviceId, String code) throws IOException, JSONException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", String.format(Locale.ROOT, USER_AGENT, deviceId));
        headers.put("Content-Type", "application/json;charset=UTF-8");
        Reply reply = send(APPLICATION_BASE + "/app/login/getUser4Authorize", "POST",
                new JSONObject().put("authType", "2").put("code", code)
                        .toString().getBytes(StandardCharsets.UTF_8), headers);
        String token = "";
        for (String cookie : reply.cookies()) {
            String pair = cookie.split(";", 2)[0];
            int equals = pair.indexOf('=');
            if (equals <= 0) continue;
            if (!pair.substring(0, equals).trim().equalsIgnoreCase("shiroJID")) continue;
            String value = pair.substring(equals + 1).trim();
            if (!value.isEmpty()) token = value;
        }
        if (!token.isEmpty()) return token;
        if (!reply.body().isEmpty()) succeed(parse(reply, "/app/login/getUser4Authorize"));
        throw new ServiceError("登录成功，但易校园没有下发会话票据", "expired");
    }

    private static void succeed(JSONObject body) throws ServiceError {
        if (body.optInt("statusCode", 0) == 204) {
            throw new ServiceError("易校园登录已失效，请重新登录", "expired");
        }
        if (body.optBoolean("success")) return;
        String message = body.optString("message", "").trim();
        String kind = message.contains("验证码") ? "captcha"
                : message.contains("手机") ? "phone"
                : message.contains("登录") ? "expired" : "upstream";
        throw new ServiceError(message.isEmpty() || message.length() > 120 ? "易校园暂时没有返回结果" : message, kind);
    }

    private static JSONObject object(JSONObject body, String key) throws ServiceError {
        JSONObject data = body.optJSONObject(key);
        if (data == null) data = body.optJSONObject("data");
        if (data == null) throw new ServiceError("易校园返回的数据缺少" + key, "upstream");
        return data;
    }

    private static JSONObject parse(Reply reply, String path) throws IOException, JSONException {
        if (reply.body().isEmpty()) throw new ServiceError("易校园没有返回内容（" + path + "）", "upstream");
        return new JSONObject(reply.body());
    }

    private static byte[] json(Map<String, String> params) {
        JSONObject body = new JSONObject();
        try {
            for (Map.Entry<String, String> entry : params.entrySet()) body.put(entry.getKey(), entry.getValue());
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        return body.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String form(Map<String, String> fields) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            if (text.length() > 0) text.append('&');
            text.append(entry.getKey()).append('=').append(encode(entry.getValue()));
        }
        return text.toString();
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String decode(String value) {
        try {
            return java.net.URLDecoder.decode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException impossible) {
            return value;
        }
    }

    private static byte[] aes(int mode, byte[] key, byte[] input) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(mode, new SecretKeySpec(key, "AES"));
        return cipher.doFinal(input);
    }

    private static String sha256Hex(String text) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String md5Hex(String text) {
        try {
            return hex(MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            text.append(Character.forDigit((value >> 4) & 15, 16));
            text.append(Character.forDigit(value & 15, 16));
        }
        return text.toString();
    }

    record Reply(int status, String body, Map<String, List<String>> headers) {
        String header(String name) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                    List<String> values = entry.getValue();
                    return values == null || values.isEmpty() ? "" : values.get(0);
                }
            }
            return "";
        }

        List<String> cookies() {
            List<String> cookies = new ArrayList<>();
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase("Set-Cookie")
                        && entry.getValue() != null) {
                    cookies.addAll(entry.getValue());
                }
            }
            return cookies;
        }
    }

    private static Reply send(String address, String method, byte[] payload, Map<String, String> headers)
            throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(TIMEOUT);
        connection.setReadTimeout(TIMEOUT);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setRequestMethod(method);
        for (Map.Entry<String, String> header : headers.entrySet()) {
            connection.setRequestProperty(header.getKey(), header.getValue());
        }
        if (payload != null) {
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(payload.length);
            try (OutputStream body = connection.getOutputStream()) {
                body.write(payload);
            }
        }
        int status = connection.getResponseCode();
        Map<String, List<String>> received = connection.getHeaderFields();
        try (InputStream input = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (input != null) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (output.size() + count > MAX_BYTES) throw new IOException("响应过大");
                    output.write(buffer, 0, count);
                }
            }
            return new Reply(status, output.toString(StandardCharsets.UTF_8.name()), received);
        } finally {
            connection.disconnect();
        }
    }

    private PowerClient() {}
}
