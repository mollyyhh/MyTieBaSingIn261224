package top.srcrs;

import com.alibaba.fastjson2.JSONObject;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 业务流程单元测试：使用假接口和假等待函数，不访问网络、不真实睡眠。
 */
public class RunTest {

    @Test
    public void signsPendingForumsWithRetriesAndRefreshesTbs() {
        FakeTiebaApi api = new FakeTiebaApi();
        api.tbsResponses.add(tbsJson("tbs-1"));
        api.tbsResponses.add(tbsJson("tbs-2"));
        api.followResponses.add(json("{\"data\":{\"like_forum\":["
                + "{\"forum_name\":\"java吧\",\"is_sign\":\"1\"},"
                + "{\"forum_name\":\"C++\",\"is_sign\":\"0\"},"
                + "{\"forum_name\":\"a&b=c+d%2Be f\",\"is_sign\":\"0\"},"
                + "{\"forum_name\":\"C++\",\"is_sign\":\"0\"},"
                + "null,\"oops\",{\"is_sign\":\"0\"},{\"forum_name\":\"  \",\"is_sign\":\"0\"}"
                + "]}}"));

        AtomicInteger cppAttempts = new AtomicInteger();
        api.signHandler = (name, tbs) -> {
            if ("C++".equals(name)) {
                return cppAttempts.incrementAndGet() == 1
                        ? json("{\"error_code\":\"500\",\"error_msg\":\"temporary failure\"}")
                        : json("{\"error_code\":\"0\",\"error_msg\":\"\"}");
            }
            if ("a&b=c+d%2Be f".equals(name)) {
                return json("{\"error_code\":\"1101\",\"error_msg\":\"您今天已经签到过了\"}");
            }
            return json("{\"error_code\":\"999\",\"error_msg\":\"unexpected forum\"}");
        };

        List<Long> sleepCalls = new ArrayList<>();
        Run run = new Run(api, millis -> sleepCalls.add(millis), 5, 1234L);

        assertTrue(run.refreshTbs());
        assertTrue(run.loadForums());
        SignSummary summary = run.signPending();

        // 去重后有效贴吧：java吧、C++、a&b=c+d%2Be f；已签到 2（含接口告知 1101），本次成功 1
        assertEquals(3, summary.getTotal());
        assertEquals(2, summary.getAlreadySigned());
        assertEquals(1, summary.getSignedNow());
        assertEquals(3, summary.getSuccessCount());
        assertEquals(0, summary.getFailed());
        assertTrue(summary.getFailedForums().isEmpty());
        assertTrue(summary.isComplete());

        // 未签到的 java吧 从未被请求；吧名保持原始值，不做有损的 %2B 替换
        assertEquals(Arrays.asList("C++", "a&b=c+d%2Be f", "C++"), api.signedNames);
        // 第一轮使用 tbs-1，刷新后第二轮使用 tbs-2
        assertEquals(Arrays.asList("tbs-1", "tbs-1", "tbs-2"), api.signedTbs);
        assertEquals(2, api.tbsCalls);
        assertEquals(1, api.followCalls);
        // 只有第一轮结束后等待过一次；成功后立即结束，没有多余等待
        assertEquals(Collections.singletonList(1234L), sleepCalls);
    }

    @Test
    public void stopsAfterMaxRoundsAndNeverSleepsAfterTheLastRound() {
        FakeTiebaApi api = new FakeTiebaApi();
        api.tbsResponses.add(tbsJson("tb-1"));
        api.tbsResponses.add(tbsJson("tb-2"));
        // 第三轮开始前刷新 tbs 会得到 null，此时应保留上一轮的 tb-2 继续尝试
        api.followResponses.add(json("{\"data\":{\"like_forum\":["
                + "{\"forum_name\":\"Good吧\",\"is_sign\":\"0\"},"
                + "{\"forum_name\":\"Bad吧\",\"is_sign\":\"0\"}"
                + "]}}"));

        api.signHandler = (name, tbs) -> {
            if ("Good吧".equals(name)) {
                return json("{\"error_code\":\"0\"}");
            }
            return json("{\"error_code\":\"110000\",\"error_msg\":\"temporary\\nboom\"}");
        };

        List<Long> sleepCalls = new ArrayList<>();
        Run run = new Run(api, millis -> sleepCalls.add(millis), 3, 42L);
        assertTrue(run.refreshTbs());
        assertTrue(run.loadForums());
        SignSummary summary = run.signPending();

        assertEquals(2, summary.getTotal());
        assertEquals(0, summary.getAlreadySigned());
        assertEquals(1, summary.getSignedNow());
        assertEquals(1, summary.getSuccessCount());
        assertEquals(1, summary.getFailed());
        assertEquals(Collections.singletonList("Bad吧"), summary.getFailedForums());
        assertFalse(summary.isComplete());

        assertEquals(Arrays.asList(42L, 42L), sleepCalls);
        assertEquals(3, api.tbsCalls);
        assertEquals(Arrays.asList("Good吧", "Bad吧", "Bad吧", "Bad吧"), api.signedNames);
        // 第三轮刷新失败，继续沿用上一轮成功获取的 tb-2
        assertEquals(Arrays.asList("tb-1", "tb-1", "tb-2", "tb-2"), api.signedTbs);
    }

    @Test
    public void interruptionDuringWaitStopsRetryingAndRestoresInterruptFlag() {
        FakeTiebaApi api = new FakeTiebaApi();
        api.tbsResponses.add(tbsJson("tb-1"));
        api.followResponses.add(json("{\"data\":{\"like_forum\":["
                + "{\"forum_name\":\"Bad吧\",\"is_sign\":\"0\"}]}}"));
        api.signHandler = (name, tbs) -> json("{\"error_code\":\"1\"}");

        List<Long> sleepCalls = new ArrayList<>();
        Run run = new Run(api, millis -> {
            sleepCalls.add(millis);
            throw new InterruptedException("test stop");
        }, 3, 99L);

        try {
            assertTrue(run.refreshTbs());
            assertTrue(run.loadForums());
            SignSummary summary = run.signPending();

            assertTrue("中断标记应被恢复", Thread.currentThread().isInterrupted());
            assertEquals(1, summary.getFailed());
            assertEquals(1, api.signedNames.size());
            assertEquals(Collections.singletonList(99L), sleepCalls);
        } finally {
            // 清除可能残留的中断标记，避免影响其他测试
            Thread.interrupted();
        }
    }

    @Test
    public void validatesTbsAndFollowListResponses() {
        FakeTiebaApi api = new FakeTiebaApi();
        Run run = new Run(api, millis -> { }, 5, 0L);

        assertFalse(run.refreshTbs());
        api.tbsResponses.add(json("{\"is_login\":\"0\",\"tbs\":\"x\"}"));
        assertFalse(run.refreshTbs());
        api.tbsResponses.add(json("{\"is_login\":\"1\",\"tbs\":\"   \"}"));
        assertFalse(run.refreshTbs());
        api.tbsResponses.add(json("{\"is_login\":1,\"tbs\":\" good \"}"));
        assertTrue(run.refreshTbs());
        assertEquals(4, api.tbsCalls);

        assertFalse(run.loadForums());
        api.followResponses.add(json("{}"));
        assertFalse(run.loadForums());
        api.followResponses.add(json("{\"data\":\"bad-type\"}"));
        assertFalse(run.loadForums());
        api.followResponses.add(json("{\"data\":{\"like_forum\":\"bad-type\"}}"));
        assertFalse(run.loadForums());
        api.followResponses.add(json("{\"data\":{\"like_forum\":[]}}"));
        assertTrue(run.loadForums());
        assertEquals(5, api.followCalls);

        SignSummary empty = run.signPending();
        assertEquals(0, empty.getTotal());
        assertTrue(empty.isComplete());
        assertTrue(api.signedNames.isEmpty());
    }

    @Test
    public void signWithoutTbsFailsWithoutCallingApiOrSleeping() {
        FakeTiebaApi api = new FakeTiebaApi();
        api.followResponses.add(json("{\"data\":{\"like_forum\":["
                + "{\"forum_name\":\"C++\",\"is_sign\":\"0\"}]}}"));
        List<Long> sleepCalls = new ArrayList<>();
        Run run = new Run(api, millis -> sleepCalls.add(millis), 5, 100L);

        assertTrue(run.loadForums());
        SignSummary summary = run.signPending();

        assertEquals(1, summary.getFailed());
        assertEquals(Collections.singletonList("C++"), summary.getFailedForums());
        assertTrue(api.signedNames.isEmpty());
        assertTrue(sleepCalls.isEmpty());
    }

    @Test
    public void applicationRejectsMissingOrMalformedCredentialsWithoutNetwork() {
        assertEquals(Run.EXIT_FATAL, Run.runApplication(Collections.<String, String>emptyMap(), new String[0]));
        assertEquals(Run.EXIT_FATAL, Run.runApplication(Collections.<String, String>emptyMap(), new String[]{"   "}));

        Map<String, String> env = new HashMap<>();
        env.put("BDUSS", "abc\r\nX-Injected: 1");
        assertEquals(Run.EXIT_FATAL, Run.runApplication(env, new String[0]));
    }

    private static JSONObject json(String text) {
        return JSONObject.parseObject(text);
    }

    private static JSONObject tbsJson(String tbs) {
        return json("{\"is_login\":\"1\",\"tbs\":\"" + tbs + "\"}");
    }

    private static final class FakeTiebaApi implements TiebaApi {
        final Deque<JSONObject> tbsResponses = new ArrayDeque<>();
        final Deque<JSONObject> followResponses = new ArrayDeque<>();
        final List<String> signedNames = new ArrayList<>();
        final List<String> signedTbs = new ArrayList<>();
        BiFunction<String, String, JSONObject> signHandler = (name, tbs) -> null;
        int tbsCalls;
        int followCalls;

        @Override
        public JSONObject getTbs() {
            tbsCalls++;
            return tbsResponses.pollFirst();
        }

        @Override
        public JSONObject getFollowedForums() {
            followCalls++;
            return followResponses.pollFirst();
        }

        @Override
        public JSONObject sign(String forumName, String tbs) {
            signedNames.add(forumName);
            signedTbs.add(tbs);
            return signHandler.apply(forumName, tbs);
        }
    }
}
