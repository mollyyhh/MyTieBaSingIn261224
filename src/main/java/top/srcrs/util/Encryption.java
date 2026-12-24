package top.srcrs.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 字符串摘要（哈希）工具类，兼容 JDK 8。
 * <p>
 * 使用查表法直接把摘要字节转换为小写十六进制，避免
 * {@code BigInteger} 与 {@code String.format} 带来的额外开销，并保证前导零不丢失。
 * <p>
 * 注意：MD5 仅用于兼容贴吧旧版签名协议，不应作为现代密码学安全措施。
 *
 * @author srcrs
 * @since 2020-10-31
 */
public final class Encryption {

    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    private Encryption() {
        throw new AssertionError("工具类不允许实例化");
    }

    /**
     * 对字符串进行 MD5 摘要（兼容旧接口，命名不符合 Java 规范）。
     *
     * @param str 原始字符串；为 {@code null} 返回空串
     * @return 固定 32 位小写十六进制字符串
     * @deprecated 请使用 {@link #md5Hex(String)} 或 {@link #sha256Hex(String)}
     */
    @Deprecated
    public static String enCodeMd5(String str) {
        return md5Hex(str);
    }

    /**
     * 对 UTF-8 字符串计算 MD5 摘要。
     *
     * @param str 原始字符串；为 {@code null} 返回空串
     * @return 固定 32 位小写十六进制字符串
     */
    public static String md5Hex(String str) {
        return digestHex("MD5", str);
    }

    /**
     * 对 UTF-8 字符串计算 SHA-256 摘要。
     *
     * @param str 原始字符串；为 {@code null} 返回空串
     * @return 固定 64 位小写十六进制字符串
     */
    public static String sha256Hex(String str) {
        return digestHex("SHA-256", str);
    }

    private static String digestHex(String algorithm, String str) {
        if (str == null) {
            return "";
        }
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance(algorithm);
        } catch (NoSuchAlgorithmException e) {
            // MD5 / SHA-256 是 JCA 强制要求的算法；静默返回空串会生成错误签名，因此直接失败
            throw new IllegalStateException("JCA 摘要算法不可用: " + algorithm, e);
        }
        byte[] bytes = digest.digest(str.getBytes(StandardCharsets.UTF_8));
        char[] hex = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xFF;
            hex[i * 2] = HEX_DIGITS[value >>> 4];
            hex[i * 2 + 1] = HEX_DIGITS[value & 0x0F];
        }
        return new String(hex);
    }
}
