package org.zutcampus.app;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PortalAuthTunnelTest {
    @Test
    public void acceptsTheSchoolTlsEndpointAndLeavesTheTlsStreamUntouched() throws IOException {
        String expected = "CONNECT authserver.zut.edu.cn:443 HTTP/1.1";
        ByteArrayInputStream stream = bytes(expected + "\r\nHost: authserver.zut.edu.cn:443\r\n\r\nX");
        assertEquals(expected, PortalAuthTunnel.readRequestLine(stream));
        assertTrue(PortalAuthTunnel.isExpectedConnect(expected));
        assertEquals('X', stream.read());
    }

    @Test
    public void cannotOpenOtherHostsOrPlainHttp() {
        assertFalse(PortalAuthTunnel.isExpectedConnect("CONNECT example.com:443 HTTP/1.1"));
        assertFalse(PortalAuthTunnel.isExpectedConnect("CONNECT authserver.zut.edu.cn:80 HTTP/1.1"));
        assertFalse(PortalAuthTunnel.isExpectedConnect("GET http://authserver.zut.edu.cn/ HTTP/1.1"));
        assertThrows(IOException.class, () -> PortalAuthTunnel.readRequestLine(bytes("CONNECT ")));
    }

    @Test
    public void onlyTheExactHttpsAuthenticationOriginCanTriggerRetry() {
        assertTrue(PortalAddress.secureAuthentication("https://authserver.zut.edu.cn/authserver/login?service=example"));
        assertFalse(PortalAddress.secureAuthentication("https://i.zut.edu.cn/login"));
        assertFalse(PortalAddress.secureAuthentication("http://authserver.zut.edu.cn/authserver/login"));
        assertFalse(PortalAddress.secureAuthentication("https://authserver.zut.edu.cn.example.com/login"));
        assertFalse(PortalAddress.secureAuthentication("https://authserver.zut.edu.cn:8080/login"));
    }

    private static ByteArrayInputStream bytes(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.US_ASCII));
    }
}
