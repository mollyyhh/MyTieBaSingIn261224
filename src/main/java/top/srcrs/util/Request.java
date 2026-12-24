package top.srcrs.util;

import com.alibaba.fastjson2.JSONObject;
import org.apache.http.HttpEntity;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.methods.HttpRequestBase;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;
import org.apache.http.util.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.srcrs.domain.Cookie;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 带连接池的 HTTP 请求客户端。
 * <p>
 * 一个实例复用一个 {@link CloseableHttpClient}（及其连接池），自动注入 Cookie 与
 * User-Agent，并把响应解析为 JSON。网络异常、HTTP 3xx/4xx/5xx、空响应或非 JSON 响应
 * 统一返回 {@code null}，调用方必须判空。使用完毕请调用 {@link #close()}。
 * <p>
 * 自动重定向已被关闭：避免 HTTPS 接口返回指向明文 HTTP 的 {@code Location} 时，
 * 客户端跟随跳转并把包含 BDUSS 的 Cookie 头发送到不安全连接。
 *
 * @author srcrs
 * @since 2020-10-31
 */
public final class Request implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(Request.class);

    /** 模拟手机端 UA，避免被百度识别为爬虫 */
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    /** 连接 / 从池中获取连接 / 读取响应的超时（毫秒） */
    static final int TIMEOUT_MS = 15_000;

    private static final int MAX_CONNECTIONS = 20;
    private static final int MAX_LOG_BODY_LENGTH = 500;

    private final Cookie cookie;
    private final CloseableHttpClient client;

    public Request(Cookie cookie) {
        if (cookie == null) {
            throw new IllegalArgumentException("cookie 不能为空");
        }
        this.cookie = cookie;
        this.client = createClient();
    }

    private static CloseableHttpClient createClient() {
        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager();
        connectionManager.setMaxTotal(MAX_CONNECTIONS);
        connectionManager.setDefaultMaxPerRoute(MAX_CONNECTIONS);

        RequestConfig config = RequestConfig.custom()
                .setConnectTimeout(TIMEOUT_MS)
                .setConnectionRequestTimeout(TIMEOUT_MS)
                .setSocketTimeout(TIMEOUT_MS)
                .build();

        return HttpClients.custom()
                .setConnectionManager(connectionManager)
                .setDefaultRequestConfig(config)
                .disableAutomaticRetries()
                .disableRedirectHandling()
                // Cookie 头由本类显式设置；不解析服务端 Set-Cookie，避免其内容（可能回显 BDUSS）进入日志
                .disableCookieManagement()
                .build();
    }

    /**
     * 发送 GET 请求并解析为 JSONObject。
     *
     * @param url HTTPS 目标地址
     * @return 解析后的 JSON；请求失败返回 {@code null}
     */
    public JSONObject get(String url) {
        return execute(new HttpGet(url));
    }

    /**
     * 以 {@code application/x-www-form-urlencoded; charset=UTF-8} 发送表单 POST 并解析 JSON。
     *
     * @param url    HTTPS 目标地址
     * @param params 原始表单键值对，由本方法统一进行 URL 编码
     * @return 解析后的 JSON；请求失败返回 {@code null}
     */
    public JSONObject postForm(String url, Map<String, String> params) {
        HttpPost post = new HttpPost(url);
        ContentType contentType = ContentType.create(
                ContentType.APPLICATION_FORM_URLENCODED.getMimeType(), StandardCharsets.UTF_8);
        post.setEntity(new StringEntity(FormEncoder.encode(params), contentType));
        return execute(post);
    }

    private JSONObject execute(HttpRequestBase request) {
        if (!cookie.isPresent()) {
            LOGGER.error("BDUSS 未设置，无法发起请求");
            return null;
        }
        request.setHeader("Cookie", cookie.getCookie());
        request.setHeader("User-Agent", USER_AGENT);
        request.setHeader("Referer", "https://tieba.baidu.com/");
        request.setHeader("Accept", "application/json, text/plain, */*");

        try (CloseableHttpResponse response = client.execute(request)) {
            int status = response.getStatusLine().getStatusCode();
            HttpEntity entity = response.getEntity();
            String content = entity == null
                    ? ""
                    : EntityUtils.toString(entity, StandardCharsets.UTF_8);

            if (status < 200 || status >= 300) {
                LOGGER.warn("HTTP 请求失败或返回未处理的状态: {} status={} body={}",
                        request.getURI(), status, abbreviate(content));
                return null;
            }
            if (content.isEmpty()) {
                LOGGER.warn("HTTP 响应为空: {}", request.getURI());
                return null;
            }
            try {
                JSONObject json = JSONObject.parseObject(content);
                if (json == null) {
                    LOGGER.warn("HTTP 响应不是 JSON 对象: {}", request.getURI());
                }
                return json;
            } catch (RuntimeException e) {
                LOGGER.warn("HTTP 响应无法解析为 JSON: {} ({})",
                        request.getURI(), e.getClass().getSimpleName());
                return null;
            }
        } catch (Exception e) {
            LOGGER.error("HTTP 请求异常: {} ({})",
                    request.getURI(), e.getClass().getSimpleName());
            return null;
        }
    }

    /** 日志里截断超长响应并压成单行，避免日志被冲爆或换行注入 */
    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        String singleLine = s.replace('\r', ' ').replace('\n', ' ');
        return singleLine.length() <= MAX_LOG_BODY_LENGTH
                ? singleLine
                : singleLine.substring(0, MAX_LOG_BODY_LENGTH) + "...(truncated)";
    }

    @Override
    public void close() {
        try {
            client.close();
        } catch (Exception e) {
            LOGGER.warn("关闭 HTTP 连接池时出现异常: {}", e.getClass().getSimpleName());
        }
    }
}
