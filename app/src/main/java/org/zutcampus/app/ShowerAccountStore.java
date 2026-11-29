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

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class ShowerAccountStore {
    private static final String ALIAS = "zut_shower_session";
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String RECORD = "showerAccount";
    private final SharedPreferences preferences;

    record Account(ShowerClient.Session session, String amount, long checkedAt) {
        Account withBalance(String value) {
            return new Account(session, value, System.currentTimeMillis());
        }
    }

    ShowerAccountStore(Context context) {
        preferences = context.getSharedPreferences("shower", Context.MODE_PRIVATE);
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
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, Base64.decode(fields[0], Base64.NO_WRAP)));
            JSONObject saved = new JSONObject(new String(cipher.doFinal(Base64.decode(fields[1], Base64.NO_WRAP)),
                    StandardCharsets.UTF_8));
            ShowerClient.Session session = new ShowerClient.Session(saved.getString("phone"), saved.getString("user"),
                    saved.getString("account"), saved.getString("project"), saved.getString("token"));
            return new Account(session, saved.optString("balance"), saved.optLong("checkedAt"));
        } catch (GeneralSecurityException | IOException | JSONException | IllegalArgumentException unavailable) {
            return null;
        }
    }

    boolean save(Account account) {
        try {
            ShowerClient.Session session = account.session();
            JSONObject saved = new JSONObject().put("phone", session.phone()).put("user", session.userId())
                    .put("account", session.accountId()).put("project", session.projectId())
                    .put("token", session.token()).put("balance", account.amount()).put("checkedAt", account.checkedAt());
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            String encoded = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + "."
                    + Base64.encodeToString(cipher.doFinal(saved.toString().getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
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
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return generator.generateKey();
    }
}
