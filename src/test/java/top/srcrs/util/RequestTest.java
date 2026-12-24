package top.srcrs.util;

import com.alibaba.fastjson2.JSONObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import top.srcrs.domain.Cookie;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 使用本机回环地址上的临时 HTTP 服务验证真实 HttpClient 行为，不访问外部网络。
 */
public class RequestTest {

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
    public void getInjectsCredentialsAndParsesJson() throws Exception {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> cookie = new AtomicReference<>();
        AtomicReference<String> userAgent = new AtomicReference<>();
        AtomicReference<String> referer = new AtomicReference<>();
        AtomicReference<String> accept = new AtomicReference<>();
        server.createContext("/tbs", exchange -> {
            method.set(exchange.getRequestMethod());
            cookie.set(exchange.getRequestHeaders().getFirst("Cookie"));
            userAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
            referer.set(exchange.getRequestHeaders().getFirst("Referer"));
            accept.set(exchange.getRequestHeaders().getFirst("Accept"));
            respond(exchange, 200, "{\"is_login\":\"1\",\"tbs\":\"abc123\"}");
        });

        try (Request request = new Request(new Cookie("  secret-value  "))) {
            JSONObject json = request.get(url("/tbs"));
            assertNotNull(json);
            assertEquals("1", json.getString("is_login"));
            assertEquals("abc123", json.getString("tbs"));
        }

        assertEquals("GET", method.get());
        assertEquals("BDUSS=secret-value", cookie.get());
        assertTrue(userAgent.get().contains("Mobile Safari"));
        assertEquals("https://tieba.baidu.com/", referer.get());
        assertEquals("application/json, text/plain, */*", accept.get());
    }

    @Test
    public void postFormSendsUtf8UrlEncodedBodyAndParsesJson() throws Exception {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> cookie = new AtomicReference<>();
        server.createContext("/sign", exchange -> {
            method.set(exchange.getRequestMethod());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            cookie.set(exchange.getRequestHeaders().getFirst("Cookie"));
            body.set(readUtf8(exchange.getRequestBody()));
            respond(exchange, 200, "{\"error_code\":\"0\",\"error_msg\":\"\"}");
        });

        Map<String, String> form = new LinkedHashMap<>();
        form.put("kw", "C++ & 贴吧=100%");
        form.put("tbs", "123456");
        form.put("sign", "abc");

        try (Request request = new Request(new Cookie("bduss-value"))) {
            JSONObject json = request.postForm(url("/sign"), form);
            assertNotNull(json);
            assertEquals("0", json.getString("error_code"));
        }

        assertEquals("POST", method.get());
        assertEquals("BDUSS=bduss-value", cookie.get());
        assertEquals("kw=C%2B%2B+%26+%E8%B4%B4%E5%90%A7%3D100%25&tbs=123456&sign=abc", body.get());
        assertNotNull(contentType.get());
        assertTrue(contentType.get().toLowerCase().startsWith("application/x-www-form-urlencoded"));
        assertTrue(contentType.get().toLowerCase().contains("charset=utf-8"));
    }

    @Test
    public void returnsNullForHttpErrorsEmptyAndInvalidJson() throws Exception {
        server.createContext("/500", exchange -> respond(exchange, 500, "{\"error\":\"boom\"}"));
        server.createContext("/empty", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.createContext("/html", exchange -> respond(exchange, 200, "<html>not json</html>"));
        server.createContext("/null", exchange -> respond(exchange, 200, "null"));

        try (Request request = new Request(new Cookie("value"))) {
            assertNull(request.get(url("/500")));
            assertNull(request.get(url("/empty")));
            assertNull(request.get(url("/html")));
            assertNull(request.get(url("/null")));
        }
    }

    @Test
    public void missingCookieShortCircuitsBeforeAnyNetworkCall() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/never", exchange -> {
            hits.incrementAndGet();
            respond(exchange, 200, "{\"ok\":true}");
        });

        try (Request request = new Request(new Cookie("   "))) {
            assertNull(request.get(url("/never")));
            assertNull(request.postForm(url("/never"), new LinkedHashMap<String, String>()));
        }
        assertEquals(0, hits.get());
    }

    @Test
    public void neverFollowsRedirectsSoCredentialsCannotDowngradeToHttp() throws Exception {
        AtomicInteger targetHits = new AtomicInteger();
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", url("/redirect-target"));
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/redirect-target", exchange -> {
            targetHits.incrementAndGet();
            respond(exchange, 200, "{\"ok\":true}");
        });

        try (Request request = new Request(new Cookie("sensitive-bduss"))) {
            assertNull(request.get(url("/redirect")));
        }
        assertEquals("重定向目标不应收到请求", 0, targetHits.get());
    }

    @Test
    public void connectionPoolServesRepeatedRequests() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/ping", exchange -> {
            int hit = hits.incrementAndGet();
            respond(exchange, 200, "{\"hit\":" + hit + "}");
        });

        try (Request request = new Request(new Cookie("value"))) {
            assertEquals("1", request.get(url("/ping")).getString("hit"));
            assertEquals("2", request.get(url("/ping")).getString("hit"));
            assertEquals("3", request.get(url("/ping")).getString("hit"));
        }
        assertEquals(3, hits.get());
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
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
}
