package top.srcrs.domain;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CookieTest {

    @Test
    public void trimsAndBuildsCookieHeader() {
        Cookie cookie = new Cookie("  abc+/=");

        assertTrue(cookie.isPresent());
        assertEquals("abc+/=", cookie.getBDUSS());
        assertEquals("BDUSS=abc+/=", cookie.getCookie());
    }

    @Test
    public void nullAndBlankValuesAreNotPresent() {
        assertFalse(new Cookie(null).isPresent());
        assertFalse(new Cookie("   ").isPresent());
        assertEquals("", new Cookie(null).getBDUSS());
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsHeaderInjectionAttempt() {
        new Cookie("abc\r\nX-Evil: 1");
    }
}
