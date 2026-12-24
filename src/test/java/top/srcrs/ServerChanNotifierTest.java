package top.srcrs;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ServerChanNotifierTest {

    private HttpServer server;

    @Before
    public void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
    }

    @After
    public void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void defaultEndpointIsOfficialHttpsApi() {
        assertEquals("https://sctapi.ftqq.com/", ServerChanNotifier.DEFAULT_BASE_URL);
    }

    @Test
    public void resolvesOfficialEndpointsForTurboSc3AndMaxKeys() {
        assertEquals("https://sctapi.ftqq.com/SCTabc123.send",
                ServerChanNotifier.resolveEndpoint("SCTabc123"));
        assertEquals("https://12345.push.ft07.com/send/sctp12345tAbC_9.send",
                ServerChanNotifier.resolveEndpoint("sctp12345tAbC_9"));
        assertEquals("https://987.max.ft07.com/scx-987-AbC_1.send",
                ServerChanNotifier.resolveEndpoint("scx-987-AbC_1"));

        assertThrows(IllegalArgumentException.class, () -> ServerChanNotifier.resolveEndpoint("scx-0-bad"));
        assertThrows(IllegalArgumentException.class, () -> ServerChanNotifier.resolveEndpoint("sctp123abc"));
    }

    @Test
    public void sendsTitleAndMarkdownBodyToSendKeyEndpoint() throws Exception {
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> rawBody = new AtomicReference<>();
        server.createContext("/", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            method.set(exchange.getRequestMethod());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            rawBody.set(readUtf8(exchange.getRequestBody()));
            respond(exchange, 200, "{\"code\":0,\"message\":\"ok\"}");
        });

        String desp = "共 2 贴吧\n\n- **成功**：1\n- 失败：1 & 注意";
        boolean sent;
        try (ServerChanNotifier notifier = new ServerChanNotifier(baseUrl())) {
            sent = notifier.send(" SCT_test-123 ", "签到 完成\n提醒", desp);
        }

        assertTrue(sent);
        assertEquals("POST", method.get());
        assertEquals("/SCT_test-123.send", path.get());
        assertNotNull(contentType.get());
        assertTrue(contentType.get().toLowerCase().startsWith("application/x-www-form-urlencoded"));
        assertTrue(contentType.get().toLowerCase().contains("charset=utf-8"));

        Map<String, String> form = parseForm(rawBody.get());
        assertEquals("签到 完成 提醒", form.get("title"));
        assertEquals(desp, form.get("desp"));
    }

    @Test
    public void reportsHttpErrorsAsFailure() throws Exception {
        server.createContext("/", exchange -> respond(exchange, 500, "internal error"));
        try (ServerChanNotifier notifier = new ServerChanNotifier(baseUrl())) {
            assertFalse(notifier.send("SCTkey", "title", "body"));
        }
    }

    @Test
    public void reportsNonZeroBusinessCodeAsFailureEvenOnHttp200() throws Exception {
        server.createContext("/", exchange -> respond(exchange, 200, "{\"code\":40001,\"message\":\"invalid key\"}"));
        try (ServerChanNotifier notifier = new ServerChanNotifier(baseUrl())) {
            assertFalse(notifier.send("SCTkey", "title", "body"));
        }
    }

    @Test
    public void rejectsInvalidKeysWithoutCallingRemoteEndpoint() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            respond(exchange, 200, "{\"code\":0}");
        });

        try (ServerChanNotifier notifier = new ServerChanNotifier(baseUrl())) {
            assertFalse(notifier.send(null, "title", "body"));
            assertFalse(notifier.send("   ", "title", "body"));
            assertFalse(notifier.send("../SCTother", "title", "body"));
            assertFalse(notifier.send("SCT key?x=1", "title", "body"));
            assertFalse(notifier.send("SCTkey", " \n ", "body"));
        }
        assertEquals(0, hits.get());
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String readUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static Map<String, String> parseForm(String body) throws Exception {
        Map<String, String> result = new LinkedHashMap<>();
        for (String pair : body.split("&")) {
            int index = pair.indexOf('=');
            assertTrue("Invalid form pair: " + pair, index > 0);
            String key = URLDecoder.decode(pair.substring(0, index), StandardCharsets.UTF_8.name());
            String value = URLDecoder.decode(pair.substring(index + 1), StandardCharsets.UTF_8.name());
            result.put(key, value);
        }
        return result;
    }
}
