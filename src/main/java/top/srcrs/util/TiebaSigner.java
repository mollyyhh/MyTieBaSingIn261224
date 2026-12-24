package top.srcrs.util;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 贴吧签到请求的签名与参数构造。
 * <p>
 * 签名输入是贴吧接口约定的 {@code kw=<原始吧名>tbs=<tbs>tiebaclient!!!}：
 * {@code kw=...} 与 {@code tbs=...} 之间<strong>没有</strong> {@code &}，
 * 吧名使用接口返回的原始值（URL 编码只作用于最终表单请求体）。
 */
public final class TiebaSigner {

    private static final String CLIENT_SUFFIX = "tiebaclient!!!";

    private TiebaSigner() {
        throw new AssertionError("工具类不允许实例化");
    }

    /**
     * 计算签到接口要求的 MD5 签名。
     *
     * @param forumName 原始贴吧名称，例如 {@code C++}
     * @param tbs       登录后获取的 tbs
     * @return 32 位小写十六进制签名
     */
    public static String sign(String forumName, String tbs) {
        if (forumName == null || forumName.trim().isEmpty()) {
            throw new IllegalArgumentException("贴吧名称不能为空");
        }
        if (tbs == null || tbs.trim().isEmpty()) {
            throw new IllegalArgumentException("tbs 不能为空");
        }
        return Encryption.md5Hex("kw=" + forumName + "tbs=" + tbs + CLIENT_SUFFIX);
    }

    /**
     * 构造签到表单参数（键为 {@code kw}、{@code tbs}、{@code sign}）。
     * 返回的是原始值，发送时由 HTTP 层统一做表单 URL 编码。
     *
     * @param forumName 原始贴吧名称
     * @param tbs       登录后获取的 tbs
     * @return 保持固定顺序的可变表单参数 Map
     */
    public static Map<String, String> buildSignForm(String forumName, String tbs) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("kw", forumName);
        form.put("tbs", tbs);
        form.put("sign", sign(forumName, tbs));
        return form;
    }
}
