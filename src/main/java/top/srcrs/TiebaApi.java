package top.srcrs;

import com.alibaba.fastjson2.JSONObject;

/**
 * 贴吧签到所需的最小远程接口集合。
 * <p>
 * 以接口隔离网络细节，便于在单元测试中注入假实现，而无需访问真实贴吧服务。
 */
public interface TiebaApi extends AutoCloseable {

    /**
     * 获取当前登录用户的 tbs。
     *
     * @return 原始 JSON 响应；网络或 HTTP 失败时为 {@code null}
     */
    JSONObject getTbs();

    /**
     * 获取当前用户关注的贴吧列表（含今日签到状态）。
     *
     * @return 原始 JSON 响应；网络或 HTTP 失败时为 {@code null}
     */
    JSONObject getFollowedForums();

    /**
     * 对单个贴吧发起签到。
     *
     * @param forumName 原始贴吧名称
     * @param tbs       当前有效的 tbs
     * @return 原始 JSON 响应；网络或 HTTP 失败时为 {@code null}
     */
    JSONObject sign(String forumName, String tbs);

    @Override
    default void close() {
        // 默认无需释放资源
    }
}
