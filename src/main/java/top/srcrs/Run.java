package top.srcrs;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.srcrs.domain.Cookie;
import top.srcrs.util.Request;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * 程序运行入口：登录 → 拉取关注列表 → 失败重试签到 → 推送结果。
 * <p>
 * 该类只负责业务流程，所有网络访问通过 {@link TiebaApi} 注入，等待逻辑通过
 * {@link Sleeper} 注入，因此可以脱离真实贴吧服务做单元测试。
 *
 * @author srcrs
 * @since 2020-10-31
 */
public final class Run {

    private static final Logger LOGGER = LoggerFactory.getLogger(Run.class);

    /** 最大签到轮数（实际轮数还会受总时间预算限制） */
    static final int MAX_ROUNDS = 4;
    /** 两轮之间等待分钟数（防止风控）；最后一轮结束后不再等待 */
    static final int ROUND_INTERVAL_MINUTES = 2;
    static final long ROUND_INTERVAL_MILLIS = TimeUnit.MINUTES.toMillis(ROUND_INTERVAL_MINUTES);
    /**
     * 签到重试阶段的总时间预算（分钟）。GitHub Actions 的 job 上限设为 10 分钟，
     * 预留启动、网络超时尾部、结果推送与收尾时间，确保程序能主动结束并汇报结果。
     */
    static final int RETRY_BUDGET_MINUTES = 7;
    static final long RETRY_BUDGET_MILLIS = TimeUnit.MINUTES.toMillis(RETRY_BUDGET_MINUTES);
    /** 开启下一轮前至少还要留出的时间：刷新 tbs 并发起至少一次请求 */
    private static final long MIN_NEXT_ROUND_MILLIS = 10_000L;

    static final int EXIT_SUCCESS = 0;
    static final int EXIT_INCOMPLETE = 1;
    static final int EXIT_FATAL = 2;

    private static final String CODE_SUCCESS = "0";
    /** 贴吧接口：今天已经签到过 */
    private static final String CODE_ALREADY_SIGNED = "1101";

    /** 可注入的等待函数，便于测试中断与重试间隔。 */
    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final TiebaApi api;
    private final Sleeper sleeper;
    private final int maxRounds;
    private final long retryIntervalMillis;
    private final long retryBudgetMillis;
    private final LongSupplier nanoClock;

    /** 待签到的原始贴吧名称（去重、保持接口返回顺序） */
    private final Set<String> pending = new LinkedHashSet<>();
    /** 今日已签到的贴吧（列表返回已签 + 签到时接口告知已签） */
    private final Set<String> alreadySigned = new LinkedHashSet<>();
    /** 本次运行新签到成功的贴吧 */
    private final Set<String> signedNow = new LinkedHashSet<>();

    /** 用户的 tbs */
    private String tbs = "";

    public Run(TiebaApi api) {
        this(api, millis -> TimeUnit.MILLISECONDS.sleep(millis), MAX_ROUNDS, ROUND_INTERVAL_MILLIS,
                RETRY_BUDGET_MILLIS, System::nanoTime);
    }

    Run(TiebaApi api, Sleeper sleeper, int maxRounds, long retryIntervalMillis) {
        this(api, sleeper, maxRounds, retryIntervalMillis, RETRY_BUDGET_MILLIS, System::nanoTime);
    }

    Run(TiebaApi api, Sleeper sleeper, int maxRounds, long retryIntervalMillis,
        long retryBudgetMillis, LongSupplier nanoClock) {
        if (api == null || sleeper == null || nanoClock == null) {
            throw new IllegalArgumentException("api、sleeper 和 nanoClock 不能为空");
        }
        if (maxRounds < 1) {
            throw new IllegalArgumentException("maxRounds 必须大于 0");
        }
        if (retryIntervalMillis < 0) {
            throw new IllegalArgumentException("retryIntervalMillis 不能为负数");
        }
        if (retryBudgetMillis < 0) {
            throw new IllegalArgumentException("retryBudgetMillis 不能为负数");
        }
        this.api = api;
        this.sleeper = sleeper;
        this.maxRounds = maxRounds;
        this.retryIntervalMillis = retryIntervalMillis;
        this.retryBudgetMillis = retryBudgetMillis;
        this.nanoClock = nanoClock;
    }

    /**
     * 刷新 tbs。只有接口明确返回已登录且 tbs 非空时才覆盖旧值。
     *
     * @return 是否成功获取到新的 tbs
     */
    public boolean refreshTbs() {
        JSONObject jsonObject = api.getTbs();
        if (jsonObject == null) {
            LOGGER.warn("获取 tbs 失败：接口返回空");
            return false;
        }
        if (!"1".equals(jsonObject.getString("is_login"))) {
            LOGGER.warn("获取 tbs 失败：登录状态无效或 BDUSS 已过期");
            return false;
        }
        String newTbs = jsonObject.getString("tbs");
        if (newTbs == null || newTbs.trim().isEmpty()) {
            LOGGER.warn("获取 tbs 失败：tbs 字段为空");
            return false;
        }
        tbs = newTbs.trim();
        LOGGER.info("获取 tbs 成功");
        return true;
    }

    /**
     * 获取并解析用户关注的贴吧，重置本次运行的统计状态。
     *
     * @return 是否成功获取并解析贴吧列表
     */
    public boolean loadForums() {
        pending.clear();
        alreadySigned.clear();
        signedNow.clear();

        JSONObject jsonObject = api.getFollowedForums();
        if (jsonObject == null) {
            LOGGER.warn("获取贴吧列表失败：接口返回空");
            return false;
        }
        Object rawData = jsonObject.get("data");
        if (!(rawData instanceof JSONObject)) {
            LOGGER.warn("获取贴吧列表失败：data 字段缺失或类型错误");
            return false;
        }
        Object rawArray = ((JSONObject) rawData).get("like_forum");
        if (!(rawArray instanceof JSONArray)) {
            LOGGER.warn("获取贴吧列表失败：like_forum 字段缺失或类型错误");
            return false;
        }

        JSONArray jsonArray = (JSONArray) rawArray;
        int rawCount = jsonArray.size();
        int skipped = 0;
        for (int i = 0; i < rawCount; i++) {
            Object rawItem = jsonArray.get(i);
            if (!(rawItem instanceof JSONObject)) {
                skipped++;
                continue;
            }
            JSONObject item = (JSONObject) rawItem;
            String forumName = item.getString("forum_name");
            if (forumName == null || forumName.trim().isEmpty()) {
                skipped++;
                continue;
            }
            if ("0".equals(item.getString("is_sign"))) {
                pending.add(forumName);
            } else {
                alreadySigned.add(forumName);
            }
        }
        // 极端情况下同一贴吧重复出现且状态矛盾：已签到记录优先，避免重复请求
        pending.removeAll(alreadySigned);

        int valid = pending.size() + alreadySigned.size();
        LOGGER.info("获取贴吧列表成功：接口返回 {}，有效 {}（已签到 {}，待签到 {}{}）",
                rawCount, valid, alreadySigned.size(), pending.size(),
                skipped > 0 ? "，跳过无效 " + skipped + " 条" : "");
        return true;
    }

    /**
     * 对所有待签到贴吧执行签到，失败项在后续轮次重试。
     * <p>
     * 最多执行 {@code maxRounds} 轮，并且整个重试阶段不超过 {@code retryBudgetMillis}。
     * 只在“仍有待签到项、还有下一轮、且预算足够再等一个间隔并留出执行时间”时才等待；
     * 最后一轮结束后立即返回，不会白白消耗一个重试间隔。预算耗尽时停止发起新请求，
     * 直接汇总已有结果，由调用方照常推送通知，避免被 CI 的超时机制强制终止。
     *
     * @return 本次运行的签到统计
     */
    public SignSummary signPending() {
        if (tbs.isEmpty()) {
            LOGGER.warn("tbs 为空，无法签到");
            return buildSummary();
        }

        final long deadlineNanos = nanoClock.getAsLong() + TimeUnit.MILLISECONDS.toNanos(retryBudgetMillis);
        final long minNextRoundNanos = TimeUnit.MILLISECONDS.toNanos(retryIntervalMillis)
                + TimeUnit.MILLISECONDS.toNanos(MIN_NEXT_ROUND_MILLIS);

        int round = 0;
        while (!pending.isEmpty() && round < maxRounds) {
            if (round > 0) {
                if (nanoClock.getAsLong() >= deadlineNanos) {
                    LOGGER.warn("已达到重试时间预算（{} 分钟），提前结束签到", retryBudgetMillis / 60_000L);
                    break;
                }
                if (!refreshTbs()) {
                    LOGGER.warn("刷新 tbs 失败，继续使用上一轮 tbs 尝试签到");
                }
            }
            round++;
            LOGGER.info("-----第 {} 轮签到开始-----", round);
            LOGGER.info("还剩 {} 贴吧需要签到", pending.size());

            boolean attemptedAll = signRound(deadlineNanos);

            if (pending.isEmpty() || round >= maxRounds) {
                break;
            }
            long remainingNanos = deadlineNanos - nanoClock.getAsLong();
            if (!attemptedAll || remainingNanos < minNextRoundNanos) {
                LOGGER.warn("已达到重试时间预算（{} 分钟）或剩余时间不足以再试一轮，停止重试；仍有 {} 个贴吧未成功",
                        retryBudgetMillis / 60_000L, pending.size());
                break;
            }
            if (!waitBeforeNextRound()) {
                break;
            }
        }
        return buildSummary();
    }

    /**
     * 执行一轮签到。
     *
     * @return 本轮是否在所有待签到项上都发起了尝试；预算耗尽导致中途跳过剩余项时返回 {@code false}
     */
    private boolean signRound(long deadlineNanos) {
        Iterator<String> iterator = pending.iterator();
        while (iterator.hasNext()) {
            if (nanoClock.getAsLong() >= deadlineNanos) {
                LOGGER.warn("重试时间预算已用尽，本轮剩余 {} 个贴吧不再发起请求", pending.size());
                return false;
            }
            String forumName = iterator.next();
            try {
                JSONObject response = api.sign(forumName, tbs);
                if (response == null) {
                    LOGGER.warn("{}: 签到失败（未获取到有效响应）", forumName);
                    continue;
                }
                String errorCode = response.getString("error_code");
                if (CODE_SUCCESS.equals(errorCode)) {
                    iterator.remove();
                    signedNow.add(forumName);
                    LOGGER.info("{}: 签到成功", forumName);
                } else if (CODE_ALREADY_SIGNED.equals(errorCode)) {
                    iterator.remove();
                    alreadySigned.add(forumName);
                    LOGGER.info("{}: 今日已签到", forumName);
                } else {
                    LOGGER.warn("{}: 签到失败（error_code={}, error_msg={}）",
                            forumName, errorCode, abbreviate(response.getString("error_msg")));
                }
            } catch (Exception e) {
                LOGGER.warn("{}: 签到异常（{}）", forumName, e.getClass().getSimpleName());
            }
        }
        return true;
    }

    private boolean waitBeforeNextRound() {
        try {
            sleeper.sleep(retryIntervalMillis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.warn("签到等待被中断，提前结束");
            return false;
        }
    }

    private SignSummary buildSummary() {
        return new SignSummary(alreadySigned.size(), signedNow.size(), new ArrayList<>(pending));
    }

    private static String abbreviate(String message) {
        if (message == null) {
            return "";
        }
        String singleLine = message.replace('\r', ' ').replace('\n', ' ').trim();
        return singleLine.length() <= 120 ? singleLine : singleLine.substring(0, 120) + "...";
    }

    public static void main(String[] args) {
        int exitCode = runApplication(System.getenv(), args);
        if (exitCode != EXIT_SUCCESS) {
            // 非零退出码让 GitHub Actions 等调度方能够感知失败
            System.exit(exitCode);
        }
    }

    /**
     * 读取配置并执行完整流程。环境变量优先于命令行参数（兼容旧用法）。
     * 命令行参数形式：{@code BDUSS [SCKEY]}。
     */
    static int runApplication(Map<String, String> env, String[] args) {
        String bduss = resolveSetting(env, "BDUSS", args, 0);
        if (bduss == null) {
            LOGGER.error("请设置环境变量 BDUSS（或在命令行中作为第一个参数传入）");
            return EXIT_FATAL;
        }
        String sckey = resolveSetting(env, "SCKEY", args, 1);

        final Cookie cookie;
        try {
            cookie = new Cookie(bduss);
        } catch (IllegalArgumentException e) {
            LOGGER.error("BDUSS 格式无效：不能包含换行符");
            return EXIT_FATAL;
        }
        if (!cookie.isPresent()) {
            LOGGER.error("BDUSS 不能为空");
            return EXIT_FATAL;
        }

        try (TiebaApi api = new TiebaClient(new Request(cookie));
             ServerChanNotifier notifier = sckey == null ? null : new ServerChanNotifier()) {

            Run run = new Run(api);
            if (!run.refreshTbs()) {
                LOGGER.error("tbs 获取失败，终止签到");
                return EXIT_FATAL;
            }
            if (!run.loadForums()) {
                LOGGER.error("获取贴吧列表失败，终止签到");
                return EXIT_FATAL;
            }

            SignSummary summary = run.signPending();
            LOGGER.info("签到结束：共 {} 个贴吧 - 今日已签到 {}（本次成功 {}）- 失败: {}",
                    summary.getTotal(), summary.getSuccessCount(), summary.getSignedNow(), summary.getFailed());

            boolean notified = true;
            if (notifier != null) {
                notified = notifier.send(sckey, buildNotificationTitle(summary), buildNotificationBody(summary));
            }
            return summary.isComplete() && notified ? EXIT_SUCCESS : EXIT_INCOMPLETE;
        } catch (Exception e) {
            LOGGER.error("程序运行异常: {}", e.getClass().getSimpleName(), e);
            return EXIT_FATAL;
        }
    }

    private static String resolveSetting(Map<String, String> env, String name, String[] args, int argIndex) {
        String value = env == null ? null : env.get(name);
        if (hasText(value)) {
            return value;
        }
        if (args != null && args.length > argIndex && hasText(args[argIndex])) {
            return args[argIndex];
        }
        return null;
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static String buildNotificationTitle(SignSummary summary) {
        return "贴吧签到：" + summary.getSuccessCount() + "/" + summary.getTotal() + " 成功";
    }

    private static String buildNotificationBody(SignSummary summary) {
        StringBuilder body = new StringBuilder();
        body.append("共 ").append(summary.getTotal()).append(" 个贴吧\n\n")
                .append("- 今日已签到：").append(summary.getAlreadySigned()).append('\n')
                .append("- 本次签到成功：").append(summary.getSignedNow()).append('\n')
                .append("- 失败：").append(summary.getFailed());
        if (!summary.getFailedForums().isEmpty()) {
            body.append("\n\n**失败贴吧**\n\n");
            for (String forum : summary.getFailedForums()) {
                body.append("- ").append(forum).append('\n');
            }
        }
        return body.toString();
    }
}
