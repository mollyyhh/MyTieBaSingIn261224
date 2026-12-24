package top.srcrs;

import com.alibaba.fastjson2.JSONObject;
import org.apache.http.HttpEntity;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.srcrs.util.FormEncoder;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Server酱结果推送客户端。
 * <p>
 * 根据 SendKey 形态自动选择官方入口：{@code SCT...}（Turbo）、
 * {@code sctp<uid>t...}（Server酱³）、{@code scx-<uid>-...}（Server酱 Max）。
 * 统一使用表单参数 {@code title} 与 {@code desp}。SendKey 仅出现在请求 URL 中，
 * 本类不会把 URL、SendKey 或可能包含它们的异常消息写入日志。
 */
public final class ServerChanNotifier implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(ServerChanNotifier.class);

    static final String DEFAULT_BASE_URL = "https://sctapi.ftqq.com/";

    private static final int TIMEOUT_MS = 10_000;
    private static final int MAX_LOG_BODY_LENGTH = 300;

    private static final Pattern MAX_KEY = Pattern.compile("^scx-([1-9][0-9]{0,19})-(.+)$");
    private static final Pattern SC3_KEY = Pattern.compile("^sctp(\\d+)t");

    private final CloseableHttpClient client;
    private final String baseUrl;

    public ServerChanNotifier() {
        this(DEFAULT_BASE_URL);
    }

    /** 允许测试注入本地 HTTP 端点；生产路径始终使用默认 HTTPS 地址。 */
    ServerChanNotifier(String baseUrl) {
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("Server酱接口地址不能为空");
        }
        String normalized = baseUrl.trim();
        this.baseUrl = normalized.endsWith("/") ? normalized : normalized + "/";
        this.client = createClient();
    }

    private static CloseableHttpClient createClient() {
        RequestConfig config = RequestConfig.custom()
                .setConnectTimeout(TIMEOUT_MS)
                .setConnectionRequestTimeout(TIMEOUT_MS)
                .setSocketTimeout(TIMEOUT_MS)
                .build();
        return HttpClients.custom()
                .setDefaultRequestConfig(config)
                .disableAutomaticRetries()
                .disableRedirectHandling()
                .disableCookieManagement()
                .build();
    }

    /**
     * 发送一条 Markdown 通知。
     *
     * @param sendKey Server酱 SendKey（仓库 Secrets 中仍沿用变量名 SCKEY）
     * @param title   消息标题，不能包含换行
     * @param desp    消息正文，支持 Markdown
     * @return HTTP 2xx 且业务码为 0（或未提供业务码）时返回 {@code true}，
     *         否则记录不含密钥的告警并返回 {@code false}
     */
    public boolean send(String sendKey, String title, String desp) {
        String key = sendKey == null ? "" : sendKey.trim();
        if (!isValidKey(key)) {
            LOGGER.warn("Server酱 SendKey 未设置或格式无效，跳过推送");
            return false;
        }
        String safeTitle = title == null ? "" : title.replace('\r', ' ').replace('\n', ' ').trim();
        if (safeTitle.isEmpty()) {
            LOGGER.warn("Server酱消息标题为空，跳过推送");
            return false;
        }

        Map<String, String> form = new LinkedHashMap<>();
        form.put("title", safeTitle);
        form.put("desp", desp == null ? "" : desp);
        String body = FormEncoder.encode(form);

        final String endpoint;
        try {
            endpoint = DEFAULT_BASE_URL.equals(baseUrl)
                    ? resolveEndpoint(key)
                    : baseUrl + key + ".send";
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Server酱 SendKey 格式无效，跳过推送");
            return false;
        }

        try {
            HttpPost post = new HttpPost(endpoint);
            ContentType contentType = ContentType.create(
                    ContentType.APPLICATION_FORM_URLENCODED.getMimeType(), StandardCharsets.UTF_8);
            post.setEntity(new StringEntity(body, contentType));

            try (CloseableHttpResponse response = client.execute(post)) {
                int status = response.getStatusLine().getStatusCode();
                HttpEntity entity = response.getEntity();
                String respContent = entity == null
                        ? ""
                        : EntityUtils.toString(entity, StandardCharsets.UTF_8);
                if (status >= 200 && status < 300) {
                    if (isAccepted(respContent)) {
                        LOGGER.info("Server酱推送正常: HTTP {} {}", status, abbreviate(respContent));
                        return true;
                    }
                    LOGGER.warn("Server酱返回失败: HTTP {}, body={}", status, abbreviate(respContent));
                    return false;
                }
                LOGGER.warn("Server酱推送失败: HTTP {}, body={}", status, abbreviate(respContent));
                return false;
            }
        } catch (Exception e) {
            // 不透传异常消息，避免底层客户端把含 SendKey 的完整 URL 写入日志
            LOGGER.error("Server酱推送异常: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 按官方 SDK 规则根据 SendKey 形态解析推送地址。
     *
     * @throws IllegalArgumentException SendKey 带有 scx- / sctp 前缀但格式不完整
     */
    static String resolveEndpoint(String sendKey) {
        if (sendKey.startsWith("scx-")) {
            Matcher matcher = MAX_KEY.matcher(sendKey);
            if (!matcher.matches()) {
                throw new IllegalArgumentException("Invalid Server酱 Max SendKey");
            }
            return "https://" + matcher.group(1) + ".max.ft07.com/" + sendKey + ".send";
        }
        if (sendKey.startsWith("sctp")) {
            Matcher matcher = SC3_KEY.matcher(sendKey);
            if (!matcher.find()) {
                throw new IllegalArgumentException("Invalid Server酱³ SendKey");
            }
            return "https://" + matcher.group(1) + ".push.ft07.com/send/" + sendKey + ".send";
        }
        return DEFAULT_BASE_URL + sendKey + ".send";
    }

    /** HTTP 2xx 且响应 JSON 未给出非零业务码时视为成功。 */
    private static boolean isAccepted(String responseBody) {
        if (responseBody == null || responseBody.trim().isEmpty()) {
            return true;
        }
        try {
            JSONObject json = JSONObject.parseObject(responseBody);
            if (json == null) {
                return true;
            }
            Integer code = json.getInteger("code");
            return code == null || code.intValue() == 0;
        } catch (RuntimeException e) {
            // 兼容极少数只返回 2xx 空/纯文本响应的网关
            return true;
        }
    }

    private static boolean isValidKey(String key) {
        if (key.isEmpty() || key.length() > 256) {
            return false;
        }
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '.';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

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
            LOGGER.warn("关闭推送客户端时出现异常: {}", e.getClass().getSimpleName());
        }
    }
}
