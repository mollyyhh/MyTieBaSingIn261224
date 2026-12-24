package top.srcrs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一次签到任务的不可变统计结果。
 */
public final class SignSummary {

    private final int alreadySigned;
    private final int signedNow;
    private final List<String> failedForums;

    SignSummary(int alreadySigned, int signedNow, List<String> failedForums) {
        if (alreadySigned < 0 || signedNow < 0) {
            throw new IllegalArgumentException("签到数量不能为负数");
        }
        this.alreadySigned = alreadySigned;
        this.signedNow = signedNow;
        this.failedForums = Collections.unmodifiableList(new ArrayList<>(failedForums));
    }

    /** 关注列表中的有效贴吧总数（已去重） */
    public int getTotal() {
        return alreadySigned + signedNow + failedForums.size();
    }

    /** 开始本次任务前或签到过程中发现“今日已签到”的数量 */
    public int getAlreadySigned() {
        return alreadySigned;
    }

    /** 本次运行新签到成功的数量 */
    public int getSignedNow() {
        return signedNow;
    }

    /** 今日已签到的总数量（已签到 + 本次成功） */
    public int getSuccessCount() {
        return alreadySigned + signedNow;
    }

    /** 最终仍未成功的数量 */
    public int getFailed() {
        return failedForums.size();
    }

    /** 最终仍未成功的贴吧名称（只读，保持关注列表顺序） */
    public List<String> getFailedForums() {
        return failedForums;
    }

    public boolean isComplete() {
        return failedForums.isEmpty();
    }
}
