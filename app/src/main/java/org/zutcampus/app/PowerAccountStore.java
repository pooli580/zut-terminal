package org.zutcampus.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Stores the Yixiaoyuan session plus the room being watched. The shiroJID cookie
 * is a bearer credential, so the record is only kept encrypted; the device id is
 * not secret and stays in plain preferences because it must survive reinstalls of
 * the key.
 */
final class PowerAccountStore {
    private static final String ALIAS = "zut_power_session";
    private static final String DEVICE = "power.deviceId";
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String RECORD = "powerAccount";
    private final SharedPreferences preferences;

    record Account(PowerClient.Session session, PowerClient.Room room, String amount, String unit,
                   String roomLabel, long checkedAt) {

        Account withBalance(PowerClient.Balance balance) {
            return new Account(session, room, balance.amount(), balance.unit(), balance.roomLabel(),
                    System.currentTimeMillis());
        }

        Account withRoom(PowerClient.Room value) {
            return new Account(session, value, amount, unit, roomLabel, checkedAt);
        }

        String display() {
            String name = roomLabel.isEmpty() ? (room == null ? "" : room.caption()) : roomLabel;
            return name.isEmpty() ? "已绑定房间" : name;
        }
    }

    PowerAccountStore(Context context) {
        preferences = context.getSharedPreferences("power", Context.MODE_PRIVATE);
    }

    String deviceId() {
        String stored = preferences.getString(DEVICE, "");
        if (stored != null && stored.matches("ym-[0-9a-f]{32}")) return stored;
        String created = "ym-" + UUID.randomUUID().toString().replace("-", "");
        preferences.edit().putString(DEVICE, created).apply();
        return created;
    }

    Account read() {
        String record = preferences.getString(RECORD, "");
        if (record.isEmpty()) return null;
        try {
            String[] fields = record.split("\\.", 2);
            if (fields.length != 2) return null;
            SecretKey key = key(false);
            if (key == null) return null;
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key,
                    new GCMParameterSpec(128, Base64.decode(fields[0], Base64.NO_WRAP)));
            JSONObject saved = new JSONObject(new String(cipher.doFinal(Base64.decode(fields[1], Base64.NO_WRAP)),
                    StandardCharsets.UTF_8));
            PowerClient.Session session = new PowerClient.Session(saved.getString("phone"),
                    saved.getString("schoolCode"), saved.getString("userId"), saved.getString("shiroJid"));
            if (session.shiroJid().isEmpty() || session.userId().isEmpty()) return null;
            JSONObject stored = saved.optJSONObject("room");
            PowerClient.Room room = stored == null ? null : new PowerClient.Room(stored.optString("areaId"),
                    stored.optString("buildingCode"), stored.optString("floorCode"),
                    stored.optString("roomCode"), stored.optString("label"));
            if (room != null && room.roomCode().isEmpty()) room = null;
            return new Account(session, room, saved.optString("amount"), saved.optString("unit"),
                    saved.optString("roomLabel"), saved.optLong("checkedAt"));
        } catch (GeneralSecurityException | IOException | JSONException | IllegalArgumentException unavailable) {
            return null;
        }
    }

    boolean save(Account account) {
        try {
            JSONObject saved = new JSONObject()
                    .put("phone", account.session().phone())
                    .put("schoolCode", account.session().schoolCode())
                    .put("userId", account.session().userId())
                    .put("shiroJid", account.session().shiroJid())
                    .put("amount", account.amount())
                    .put("unit", account.unit())
                    .put("roomLabel", account.roomLabel())
                    .put("checkedAt", account.checkedAt());
            PowerClient.Room room = account.room();
            if (room != null) {
                saved.put("room", new JSONObject()
                        .put("areaId", room.areaId()).put("buildingCode", room.buildingCode())
                        .put("floorCode", room.floorCode()).put("roomCode", room.roomCode())
                        .put("label", room.label()));
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            String encoded = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + "."
                    + Base64.encodeToString(cipher.doFinal(saved.toString().getBytes(StandardCharsets.UTF_8)),
                    Base64.NO_WRAP);
            return preferences.edit().putString(RECORD, encoded).commit();
        } catch (GeneralSecurityException | IOException | JSONException unavailable) {
            return false;
        }
    }

    boolean clear() {
        return preferences.edit().remove(RECORD).commit();
    }

    private static synchronized SecretKey key(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(KEYSTORE);
        store.load(null);
        SecretKey existing = (SecretKey) store.getKey(ALIAS, null);
        if (existing != null || !create) return existing;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return generator.generateKey();
    }
}
