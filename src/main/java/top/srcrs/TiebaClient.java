package top.srcrs;

import com.alibaba.fastjson2.JSONObject;
import top.srcrs.domain.Cookie;
import top.srcrs.util.Request;
import top.srcrs.util.TiebaSigner;

/**
 * 基于 HTTPS 的贴吧接口实现。
 * <p>
 * 所有携带 BDUSS 的请求均使用 HTTPS，避免登录凭据在明文 HTTP 中泄露。
 */
public final class TiebaClient implements TiebaApi {

    /**
     * 获取用户的 tbs。
     * <p>
     * 使用移动端 HTTPS 域名：主站 {@code tieba.baidu.com/dc/common/tbs} 可能以 301
     * 指向明文 HTTP，而客户端禁止跟随重定向，改用可直连 HTTPS 的移动端入口。
     */
    static final String TBS_URL = "https://c.tieba.baidu.com/dc/common/tbs";
    /** 获取用户所有关注贴吧 */
    static final String LIKE_URL = "https://tieba.baidu.com/mo/q/newmoindex";
    /** 贴吧签到接口 */
    static final String SIGN_URL = "https://c.tieba.baidu.com/c/c/forum/sign";

    private final Request request;

    public TiebaClient(Cookie cookie) {
        this(new Request(cookie));
    }

    TiebaClient(Request request) {
        if (request == null) {
            throw new IllegalArgumentException("request 不能为空");
        }
        this.request = request;
    }

    @Override
    public JSONObject getTbs() {
        return request.get(TBS_URL);
    }

    @Override
    public JSONObject getFollowedForums() {
        return request.get(LIKE_URL);
    }

    @Override
    public JSONObject sign(String forumName, String tbs) {
        return request.postForm(SIGN_URL, TiebaSigner.buildSignForm(forumName, tbs));
    }

    @Override
    public void close() {
        request.close();
    }
}
