package top.srcrs.util;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * {@code application/x-www-form-urlencoded} 表单编码工具。
 * <p>
 * 统一按 UTF-8 编码，使贴吧名称中的 {@code +}、{@code &}、{@code =}、空格、
 * 中文等字符都能被正确还原，而不是依赖手工替换。
 */
public final class FormEncoder {

    private FormEncoder() {
        throw new AssertionError("工具类不允许实例化");
    }

    /**
     * 按 Map 的迭代顺序编码键值对。
     *
     * @param params 表单参数，键和值均不能为 {@code null}
     * @return 形如 {@code a=1&b=2} 的 UTF-8 百分号编码字符串
     */
    public static String encode(Map<String, String> params) {
        if (params == null) {
            throw new IllegalArgumentException("表单参数不能为空");
        }
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw new IllegalArgumentException("表单参数名和值不能为 null");
            }
            if (body.length() > 0) {
                body.append('&');
            }
            body.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
        }
        return body.toString();
    }

    /**
     * 使用 UTF-8 编码单个表单字段。
     */
    public static String encode(String value) {
        if (value == null) {
            throw new IllegalArgumentException("表单字段不能为 null");
        }
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException e) {
            // 所有 Java 实现都必须支持 UTF-8
            throw new IllegalStateException("UTF-8 编码不可用", e);
        }
    }
}
