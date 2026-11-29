package org.zutcampus.app;

import java.net.URI;
import java.util.Locale;

final class PortalAddress {
    static boolean secureSchool(String raw) {
        URI address = parse(raw);
        return isSchool(address) && "https".equalsIgnoreCase(address.getScheme());
    }

    static String upgradeSchoolGet(String raw, String method) {
        URI address = parse(raw);
        if (!"GET".equals(method) || !isSchool(address) || !"http".equalsIgnoreCase(address.getScheme())) {
            return null;
        }
        String authority = address.getHost();
        int port = address.getPort();
        if (port != -1 && port != 80 && port != 443) authority += ":" + port;
        String query = address.getRawQuery() == null ? "" : "?" + address.getRawQuery();
        String fragment = address.getRawFragment() == null ? "" : "#" + address.getRawFragment();
        return "https://" + authority + address.getRawPath() + query + fragment;
    }

    static String hostForDisplay(String raw) {
        URI address = parse(raw);
        return address == null || address.getHost() == null ? "" : address.getHost();
    }

    static boolean secureAuthentication(String raw) {
        URI address = parse(raw);
        return isSchool(address) && "https".equalsIgnoreCase(address.getScheme())
                && PortalAuthTunnel.AUTH_HOST.equalsIgnoreCase(address.getHost())
                && (address.getPort() == -1 || address.getPort() == 443);
    }

    static boolean internalPage(String raw) {
        return "about:blank".equals(raw) || "chrome-error://chromewebdata/".equals(raw);
    }

    private static boolean isSchool(URI address) {
        if (address == null || address.getHost() == null || address.getRawUserInfo() != null) return false;
        String host = address.getHost().toLowerCase(Locale.ROOT);
        int port = address.getPort();
        return (host.equals("zut.edu.cn") || host.endsWith(".zut.edu.cn"))
                && (port == -1 || port > 0 && port <= 65535);
    }

    private static URI parse(String raw) {
        if (raw == null) return null;
        try {
            return URI.create(raw);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private PortalAddress() {}
}
