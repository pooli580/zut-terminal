package org.zutcampus.app;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ShowerClientTest {
    @Test
    public void parsesAccountIdentifiersAndTokenReturnedByLogin() throws Exception {
        JSONObject response = new JSONObject("{\"success\":true,\"data\":{\"userId\":11,"
                + "\"loginCode\":\"fixture-only\",\"userAccount\":{\"accountId\":42,\"projectId\":15}}}");
        ShowerClient.Session session = ShowerClient.parseSession(response, "13800000000");
        assertEquals("42", session.accountId());
        assertEquals("15", session.projectId());
        assertEquals("fixture-only", session.token());
    }

    @Test
    public void balanceKeepsThreeDecimalPlacesWhenNeeded() throws Exception {
        assertEquals("3.018", ShowerClient.parseBalance(new JSONObject("{\"success\":true,\"data\":{\"money\":\"3.018\"}}")));
        assertEquals("0.00", ShowerClient.parseBalance(new JSONObject("{\"success\":true,\"data\":{\"money\":\"0.000\"}}")));
    }

    @Test
    public void missingAndExpiredBalancesAreNeverDisplayedAsZero() {
        assertThrows(JSONException.class,
                () -> ShowerClient.parseBalance(new JSONObject("{\"success\":true,\"data\":{}}")));
        ShowerClient.ServiceError error = assertThrows(ShowerClient.ServiceError.class,
                () -> ShowerClient.parseBalance(new JSONObject("{\"success\":false,\"errorMessage\":\"登录失效\"}")));
        assertTrue(error.expired);
    }
}
