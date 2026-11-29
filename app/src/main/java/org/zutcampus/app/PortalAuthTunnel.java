package org.zutcampus.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Semaphore;

/** A loopback CONNECT listener for the school's CAS hostname. The WebView owns the TLS connection. */
final class PortalAuthTunnel implements AutoCloseable {
    static final String AUTH_HOST = "authserver.zut.edu.cn";
    private static final String ADDRESS_SOURCE = "i.zut.edu.cn";
    private static final int CONNECT_TIMEOUT = 5000;
    private static final int IDLE_TIMEOUT = 60000;
    private static final int MAX_HEADERS = 16384;
    private static final String OPEN = "HTTP/1.1 200 Connection Established\r\n\r\n";
    private static final String FORBIDDEN = "HTTP/1.1 403 Forbidden\r\nConnection: close\r\nContent-Length: 0\r\n\r\n";
    private static final String UNAVAILABLE = "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\nContent-Length: 0\r\n\r\n";

    private final ServerSocket listener;
    private final Semaphore sessions = new Semaphore(8);
    private final Set<Socket> sockets = new HashSet<>();
    private boolean closed;

    PortalAuthTunnel() throws IOException {
        listener = new ServerSocket(0, 8, InetAddress.getByAddress(new byte[] {127, 0, 0, 1}));
        start("zut-cas-listener", this::listen);
    }

    String endpoint() {
        return "http://127.0.0.1:" + listener.getLocalPort();
    }

    private void listen() {
        try {
            while (!listener.isClosed()) {
                Socket browser = listener.accept();
                if (!sessions.tryAcquire()) {
                    closeSocket(browser);
                    continue;
                }
                if (!track(browser)) {
                    sessions.release();
                    return;
                }
                start("zut-cas-connection", () -> handle(browser));
            }
        } catch (IOException unavailable) {
            close();
        }
    }

    private void handle(Socket browser) {
        Socket school = new Socket();
        try {
            if (!track(school)) return;
            browser.setSoTimeout(CONNECT_TIMEOUT);
            InputStream clientInput = browser.getInputStream();
            OutputStream clientOutput = browser.getOutputStream();
            if (!isExpectedConnect(readRequestLine(clientInput))) {
                respond(clientOutput, FORBIDDEN);
                return;
            }
            try {
                InetAddress ipv4 = schoolAddress();
                school.connect(new InetSocketAddress(ipv4, 443), CONNECT_TIMEOUT);
            } catch (IOException unavailable) {
                respond(clientOutput, UNAVAILABLE);
                return;
            }
            browser.setSoTimeout(IDLE_TIMEOUT);
            school.setSoTimeout(IDLE_TIMEOUT);
            OutputStream schoolOutput = school.getOutputStream();
            respond(clientOutput, OPEN);
            start("zut-cas-outbound", () -> {
                try {
                    transfer(clientInput, schoolOutput);
                    school.shutdownOutput();
                } catch (IOException closed) {
                    closeSocket(school);
                }
            });
            transfer(school.getInputStream(), clientOutput);
        } catch (IOException closed) {
            // A closed page or stalled connection ends the session.
        } finally {
            untrack(browser);
            untrack(school);
            sessions.release();
        }
    }

    private static InetAddress schoolAddress() throws IOException {
        // The school's HTTPS portal and CAS share an IPv4 endpoint, while CAS DNS may only provide IPv6.
        for (InetAddress candidate : InetAddress.getAllByName(ADDRESS_SOURCE)) {
            if (candidate instanceof Inet4Address && !candidate.isLoopbackAddress()
                    && !candidate.isAnyLocalAddress() && !candidate.isLinkLocalAddress()) return candidate;
        }
        throw new IOException("School portal has no usable IPv4 address");
    }

    static String readRequestLine(InputStream input) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        String request = null;
        boolean previousCr = false;
        for (int count = 0; count < MAX_HEADERS; count++) {
            int next = input.read();
            if (next < 0) break;
            if (previousCr && next == '\n') {
                if (line.size() == 0) return request;
                if (request == null) request = line.toString(StandardCharsets.US_ASCII.name());
                line.reset();
                previousCr = false;
            } else {
                if (next != '\r') line.write(next);
                previousCr = next == '\r';
            }
        }
        throw new IOException("Incomplete CONNECT request");
    }

    static boolean isExpectedConnect(String line) {
        return ("CONNECT " + AUTH_HOST + ":443 HTTP/1.1").equalsIgnoreCase(line)
                || ("CONNECT " + AUTH_HOST + ":443 HTTP/1.0").equalsIgnoreCase(line);
    }

    private static void respond(OutputStream output, String response) throws IOException {
        output.write(response.getBytes(StandardCharsets.US_ASCII));
        output.flush();
    }

    private static void transfer(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[16384];
        int count;
        while ((count = input.read(buffer)) != -1) {
            output.write(buffer, 0, count);
        }
    }

    private static void start(String name, Runnable task) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }

    private synchronized boolean track(Socket socket) {
        if (closed) {
            closeSocket(socket);
            return false;
        }
        sockets.add(socket);
        return true;
    }

    private synchronized void untrack(Socket socket) {
        sockets.remove(socket);
        closeSocket(socket);
    }

    private static void closeSocket(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // The session is already closing.
        }
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        try {
            listener.close();
        } catch (IOException ignored) {
            // The listener is already closing.
        }
        for (Socket socket : sockets) closeSocket(socket);
        sockets.clear();
    }
}
