package com.turtlepick.agent.core.http;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

/**
 * spool 표시(.ready v2) 서명 규칙. 엔진 com.turtlepick.security.SpoolMarkerSignature와 같은 규칙이다(Java 8).
 * 원문: 용도 문자열 + 고정 순서 "key=value\n". 서명: HmacSHA256(agent secret, 원문) 소문자 hex.
 * 용도 문자열이 HTTP 서명 원문(METHOD\n...)·.accept 원문과 달라 서로 옮겨 쓸 수 없다.
 */
public final class SpoolMarkerSigner {

    public static final String READY_PURPOSE = "TP-READY-V2\n";

    private SpoolMarkerSigner() {
    }

    /** fields는 {key, value} 쌍의 고정 순서 배열이다. 값에 CR·LF가 있으면 원문 경계가 모호해지므로 거부한다. */
    public static String canonical(String purpose, String[][] fields) {
        StringBuilder sb = new StringBuilder(purpose);
        for (String[] field : fields) {
            String value = field[1];
            if (value == null || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
                throw new IllegalArgumentException("marker value invalid key=" + field[0]);
            }
            sb.append(field[0]).append('=').append(value).append('\n');
        }
        return sb.toString();
    }

    public static String sign(byte[] key, String canonical) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return toHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    public static String toHex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            out[i * 2] = Character.forDigit((bytes[i] >> 4) & 0xF, 16);
            out[i * 2 + 1] = Character.forDigit(bytes[i] & 0xF, 16);
        }
        return new String(out);
    }
}
