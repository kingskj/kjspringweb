package com.turtlepick.agent.core.http;

import com.turtlepick.agent.core.config.AgentConfig;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.HttpURLConnection;
import java.nio.charset.Charset;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * agent↔엔진 HMAC 서명 규칙. 엔진 com.turtlepick.security.AgentSignature와 같은 규칙이다(Java 8).
 * 원문: METHOD\nPATH\ntimestamp\nnonce\nsha256hex(body). PATH는 context path·query를 뺀 경로, hex는 소문자다.
 * 호출(재시도)마다 새 timestamp·nonce로 서명한다.
 */
public final class AgentRequestSigner {

    public static final String SECRET_ENV = "TURTLEPICK_AGENT_SECRET";
    public static final int MIN_SECRET_BYTES = 32;
    public static final String HEADER_SERVER_ID = "X-TP-Server-Id";
    public static final String HEADER_TIMESTAMP = "X-TP-Timestamp";
    public static final String HEADER_NONCE = "X-TP-Nonce";
    public static final String HEADER_SIGNATURE = "X-TP-Signature";
    public static final String PATH_META = "/api/agent/meta";
    public static final String PATH_LOG_READY = "/api/agent/log-ready";

    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final Charset US_ASCII = Charset.forName("US-ASCII");
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern STANDARD_BASE64 = Pattern.compile("^[A-Za-z0-9+/]+={0,2}$");

    private AgentRequestSigner() {
    }

    /** 인증이 켜져 있으면 서명 헤더를 붙인다. 본문을 쓰기 전에 불러야 한다. */
    public static void apply(HttpURLConnection connection, AgentConfig config, String method, String path, byte[] body) {
        if (!config.isAuthEnabled()) {
            return;
        }
        String timestamp = Long.toString(System.currentTimeMillis());
        String nonce = newNonce();
        connection.setRequestProperty(HEADER_SERVER_ID, config.getAgentServerId());
        connection.setRequestProperty(HEADER_TIMESTAMP, timestamp);
        connection.setRequestProperty(HEADER_NONCE, nonce);
        connection.setRequestProperty(HEADER_SIGNATURE, sign(config.getAuthKey(), method, path, timestamp, nonce, body));
    }

    public static String sign(byte[] key, String method, String path, String timestamp, String nonce, byte[] body) {
        String canonical = method + "\n" + path + "\n" + timestamp + "\n" + nonce + "\n" + sha256Hex(body);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return hex(mac.doFinal(canonical.getBytes(UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    /** 상수 시간 비교. */
    public static boolean matches(String expectedHex, String actualHex) {
        if (expectedHex == null || actualHex == null) {
            return false;
        }
        return MessageDigest.isEqual(expectedHex.getBytes(US_ASCII), actualHex.getBytes(US_ASCII));
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static boolean isNonce(String value) {
        return isLowerHex(value, 32);
    }

    public static boolean isSignature(String value) {
        return isLowerHex(value, 64);
    }

    /** 10진수 1~13자리만 받는다. 그 밖은 null. */
    public static Long parseTimestamp(String value) {
        if (value == null || value.isEmpty() || value.length() > 13) {
            return null;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return null;
            }
        }
        return Long.valueOf(Long.parseLong(value));
    }

    /**
     * Base64 secret을 디코딩한다. 값은 예외 메시지에 쓰지 않는다.
     * 엔진·runbook 공통 형식 규칙: 앞뒤의 U+0000~U+0020 문자만 제거하고(String.trim), 표준 Base64 알파벳에
     * 길이 4의 배수(필요한 '=' 포함)여야 한다. Unicode 공백은 제거하지 않으므로 거부된다.
     */
    public static byte[] decodeSecret(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalStateException("agent auth secret invalid reason=MISSING env=" + SECRET_ENV);
        }
        if (trimmed.length() % 4 != 0 || !STANDARD_BASE64.matcher(trimmed).matches()) {
            throw new IllegalStateException("agent auth secret invalid reason=NOT_BASE64 env=" + SECRET_ENV);
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(trimmed);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("agent auth secret invalid reason=NOT_BASE64 env=" + SECRET_ENV);
        }
        if (decoded.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("agent auth secret invalid reason=TOO_SHORT bytes=" + decoded.length
                    + " min=" + MIN_SECRET_BYTES + " env=" + SECRET_ENV);
        }
        return decoded;
    }

    static String newNonce() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return hex(bytes);
    }

    private static boolean isLowerHex(String value, int length) {
        if (value == null || value.length() != length) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                return false;
            }
        }
        return true;
    }

    private static String hex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            out[i * 2] = HEX[(bytes[i] >> 4) & 0x0f];
            out[i * 2 + 1] = HEX[bytes[i] & 0x0f];
        }
        return new String(out);
    }
}
