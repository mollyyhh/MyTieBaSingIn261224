package top.srcrs.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class EncryptionTest {

    @Test
    public void md5MatchesKnownVectors() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", Encryption.md5Hex(""));
        assertEquals("900150983cd24fb0d6963f7d28e17f72", Encryption.md5Hex("abc"));
        assertEquals("9e107d9d372bb6826bd81d3542a419d6",
                Encryption.md5Hex("The quick brown fox jumps over the lazy dog"));
        assertEquals("bb5decd586bfaa3fbd3006c8f63b3185", Encryption.md5Hex("百度贴吧"));
    }

    @Test
    public void md5KeepsLeadingZeroAndAlwaysHas32Characters() {
        String hex = Encryption.md5Hex("27");
        assertEquals("02e74f10e0327ad868d138f2b4fdd6f0", hex);
        assertEquals(32, hex.length());
    }

    @Test
    public void sha256MatchesKnownVectorsAndKeepsLeadingZero() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Encryption.sha256Hex("abc"));
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                Encryption.sha256Hex(""));
        assertEquals("0b918943df0962bc7a1824c0555a389347b4febdc7cf9d1254406d80ce44e3f9",
                Encryption.sha256Hex("39"));
        assertEquals("6ff5ef45cbf632ffca1335f7392e22430b45e92a64b2111535de62bcac60fb5a",
                Encryption.sha256Hex("百度贴吧"));
    }

    @Test
    public void nullInputReturnsEmptyStringForCompatibility() {
        assertEquals("", Encryption.md5Hex(null));
        assertEquals("", Encryption.sha256Hex(null));
    }

    @Test
    @SuppressWarnings("deprecation")
    public void deprecatedAliasDelegatesToMd5Hex() {
        assertEquals(Encryption.md5Hex("tieba"), Encryption.enCodeMd5("tieba"));
    }
}
