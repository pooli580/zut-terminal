package org.zutcampus.app;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PortalAddressTest {
    @Test
    public void upgradesActualCasRedirectWithoutChangingItsQuery() {
        String path = "/authserver/login?service=https%3A%2F%2Fi.zut.edu.cn%2Flogin";
        assertEquals("https://authserver.zut.edu.cn" + path,
                PortalAddress.upgradeSchoolGet("http://authserver.zut.edu.cn:80" + path, "GET"));
        assertTrue(PortalAddress.secureSchool("https://authserver.zut.edu.cn" + path));
    }

    @Test
    public void rejectsForeignHostCredentialsAndPlaintextFormReplay() {
        assertNull(PortalAddress.upgradeSchoolGet("http://authserver.zut.edu.cn/authserver/login", "POST"));
        assertNull(PortalAddress.upgradeSchoolGet("http://authserver.zut.edu.cn.example.test/login", "GET"));
        assertFalse(PortalAddress.secureSchool("https://example.test@authserver.zut.edu.cn/login"));
        assertFalse(PortalAddress.secureSchool("http://i.zut.edu.cn/new/index.html"));
    }

    @Test
    public void blankAndNativeErrorPagesNeverCountAsImportablePages() {
        assertTrue(PortalAddress.internalPage("about:blank"));
        assertTrue(PortalAddress.internalPage("chrome-error://chromewebdata/"));
        assertFalse(PortalAddress.secureSchool("about:blank"));
        assertFalse(PortalAddress.secureSchool("chrome-error://chromewebdata/"));
    }
}
