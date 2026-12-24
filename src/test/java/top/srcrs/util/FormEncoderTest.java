package top.srcrs.util;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class FormEncoderTest {

    @Test
    public void encodesReservedCharactersSpacesAndUnicode() {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("kw", "C++ & 贴吧=100%");
        form.put("tbs", "123456");
        form.put("sign", "abc");

        assertEquals("kw=C%2B%2B+%26+%E8%B4%B4%E5%90%A7%3D100%25&tbs=123456&sign=abc",
                FormEncoder.encode(form));
    }

    @Test
    public void encodesLiteralPercentEncodedPlusAndPreservesIterationOrder() {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("forum", "a+b%2Bc");
        form.put("empty", "");

        assertEquals("forum=a%2Bb%252Bc&empty=", FormEncoder.encode(form));
        assertEquals("", FormEncoder.encode(new LinkedHashMap<String, String>()));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNullMap() {
        FormEncoder.encode((Map<String, String>) null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNullValue() {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("kw", null);
        FormEncoder.encode(form);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNullField() {
        FormEncoder.encode((String) null);
    }
}
