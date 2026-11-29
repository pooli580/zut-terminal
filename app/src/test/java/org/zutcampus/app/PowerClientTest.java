package org.zutcampus.app;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PowerClientTest {
    private static final String DEVICE = "ym-0123456789abcdef0123456789abcdef";

    @Test
    public void signsTheSortedNonEmptyValuesAsTheServiceExpects() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("appVersion", "730");
        params.put("deviceId", DEVICE);
        params.put("platform", "YUNMA_APP");
        params.put("schoolCode", "10465");
        params.put("nt", "1700000000000");
        params.put("sceneCode", "app_user_login");
        assertEquals("qk8nbGchlqhVu79AH69itsil5cCnK5ZoSxPQt27jrhc=", PowerClient.sign(params));
    }

    @Test
    public void signingIgnoresEmptyValuesAndTracksTheDeviceIdentity() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("deviceId", DEVICE);
        params.put("platform", "YUNMA_APP");
        params.put("note", "");
        String signed = PowerClient.sign(params);
        assertEquals(PowerClient.sign(Map.of("platform", "YUNMA_APP", "deviceId", DEVICE)), signed);
        assertNotEquals(signed,
                PowerClient.sign(Map.of("platform", "YUNMA_APP", "deviceId", "ym-ffffffffffffffffffffffffffffffff")));
    }

    @Test
    public void derivesAnAppSecurityTokenThatRoundTripsThroughTheSameKey() throws Exception {
        String key = "abcdefghijklmnop";
        String seed = "1795928171867";
        byte[] encrypted = aes(Cipher.ENCRYPT_MODE, key.getBytes(StandardCharsets.US_ASCII),
                seed.getBytes(StandardCharsets.UTF_8));
        String token = key + "----------------" + Base64.getEncoder().encodeToString(encrypted);
        assertEquals(56, token.length());

        String produced = PowerClient.appSecurityToken(DEVICE, token, 1795928171900L);
        String plain = new String(aes(Cipher.DECRYPT_MODE, key.getBytes(StandardCharsets.US_ASCII),
                Base64.getDecoder().decode(produced)), StandardCharsets.UTF_8);
        assertTrue(plain.startsWith(DEVICE + "|YUNMA_APP|" + seed + "|1795928171900|7.3.6|"));
        String digest = plain.substring(plain.lastIndexOf('|') + 1);
        assertEquals(32, digest.length());
        assertEquals(digest.toUpperCase(), digest);
    }

    @Test
    public void rejectsATicketThatCannotHaveComeFromTheService() {
        PowerClient.ServiceError error = assertThrows(PowerClient.ServiceError.class,
                () -> PowerClient.appSecurityToken(DEVICE, "too-short", 1L));
        assertEquals("token", error.kind);
    }

    @Test
    public void readsTheAuthorisationCodeOutOfARedirectAndStopsAtTheNextParameter() {
        assertEquals("abc123",
                PowerClient.ymCode("https://application.xiaofubao.com/#/electric?ymCode=abc123&state=1"));
        assertEquals("abc123",
                PowerClient.ymCode("https://application.xiaofubao.com/#/electric?ymCode=abc123#/done"));
        assertEquals("", PowerClient.ymCode("https://application.xiaofubao.com/#/electric"));
        assertEquals("", PowerClient.ymCode(null));
    }

    @Test
    public void normalisesMoneyAndKeepsUnknownUnitsOut() {
        assertEquals("23.50", PowerClient.money("23.5"));
        assertEquals("0.00", PowerClient.money("0"));
        assertEquals("3.018", PowerClient.money("3.018"));
        assertEquals("", PowerClient.money(""));
        assertEquals("", PowerClient.money("十二元"));
    }

    @Test
    public void acceptsCaptchaImagesWithOrWithoutADataPrefix() {
        assertEquals("iVBORw0KGgo", PowerClient.captchaImage("data:image/png;base64,iVBORw0KGgo"));
        assertEquals("iVBORw0KGgo", PowerClient.captchaImage("iVBORw0KGg o\n"));
        assertEquals("", PowerClient.captchaImage(null));
    }

    @Test
    public void roomLabelFallsBackToTheRoomCodeWhenTheServiceOmitsNames() {
        assertEquals("已绑定房间", new PowerClient.Room("1", "2", "3", "4", "").caption());
        assertEquals("1号楼 302", new PowerClient.Room("1", "2", "3", "4", "1号楼 302").caption());
    }

    @Test
    public void joinsTheManuallyChosenRoomPathIntoALabel() {
        assertEquals("龙湖校区 1号楼 302", PowerClient.joinLabel("龙湖校区", "1号楼", "302"));
        assertEquals("1号楼 302", PowerClient.joinLabel("", "1号楼", null, "302"));
        assertEquals("", PowerClient.joinLabel("", null));
    }

    private static byte[] aes(int mode, byte[] key, byte[] input) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(mode, new SecretKeySpec(key, "AES"));
        return cipher.doFinal(input);
    }
}
