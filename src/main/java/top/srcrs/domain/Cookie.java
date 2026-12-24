package top.srcrs.domain;

/**
 * 不可变的用户凭据容器，保存已去除首尾空白的 BDUSS。
 * <p>
 * 不再使用全局单例：每次运行显式创建并注入 HTTP 层，避免隐藏的共享可变状态。
 *
 * @author srcrs
 * @since 2020-10-31
 */
public final class Cookie {

    private final String bduss;

    public Cookie(String bduss) {
        String value = bduss == null ? "" : bduss.trim();
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("BDUSS 不能包含换行符");
        }
        this.bduss = value;
    }

    public String getBDUSS() {
        return bduss;
    }

    /**
     * @return 是否已提供非空的 BDUSS
     */
    public boolean isPresent() {
        return !bduss.isEmpty();
    }

    /**
     * @return 可直接放入 {@code Cookie} 请求头的值
     */
    public String getCookie() {
        return "BDUSS=" + bduss;
    }
}
