package top.srcrs.util;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class TiebaSignerTest {

    @Test
    public void signsRawForumNameWithProtocolFormula() {
        // 期望值由 Python hashlib 对 MD5("kw=<原始吧名>tbs=<tbs>tiebaclient!!!") 独立计算
        assertEquals("783d0ec246432546eb546ae9365bb696", TiebaSigner.sign("java吧", "123456"));
        assertEquals("a6cb40e20e454077f70fb19c79a39921", TiebaSigner.sign("C++", "tbs-789"));
        assertEquals("a5e5a31afecc4d82317b0f03024443aa", TiebaSigner.sign("a&b=c+d%2Be f", "42"));
        assertEquals("d2cb0873d29d2ef3d96dcc046e35bd31", TiebaSigner.sign("百度贴吧", "123456"));
    }

    @Test
    public void buildSignFormKeepsRawValuesAndFixedOrder() {
        Map<String, String> form = TiebaSigner.buildSignForm("a&b=c+d%2Be f", "42");

        assertEquals(Arrays.asList("kw", "tbs", "sign"), new ArrayList<>(form.keySet()));
        assertEquals("a&b=c+d%2Be f", form.get("kw"));
        assertEquals("42", form.get("tbs"));
        assertEquals("a5e5a31afecc4d82317b0f03024443aa", form.get("sign"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsEmptyForumName() {
        TiebaSigner.sign("", "123");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsEmptyTbs() {
        TiebaSigner.sign("java吧", " ");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNullTbs() {
        TiebaSigner.sign("java吧", null);
    }
}
