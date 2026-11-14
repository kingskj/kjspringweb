package com.turtlepick.agent.core.trace;

import com.turtlepick.agent.core.config.AgentConfig;
import com.turtlepick.agent.core.http.AgentRequestSigner;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 엔진 → agent resume(RESUME_LOGGING·RELOAD_META) 요청 인증. agent 수명 동안 하나만 만들어 nonce를 요청 사이에 공유한다.
 * 본문 읽기·상한 판정·헤더 reflection·형식 파싱·HMAC·nonce 등록을 모두 이 안에서 처리하고 예외를 밖으로 내보내지 않는다.
 * 거부(400·401·413·503)는 agent 상태와 메타를 바꾸지 않는다.
 */
final class ResumeAuth {

    static final int MAX_BODY_BYTES = 4096;
    static final long CLOCK_SKEW_MS = 60_000L;
    static final int NONCE_CAPACITY = 1000;
    static final String PATH = "/agent/resume";

    static final class Decision {
        final int status;
        final String reason;
        final byte[] body;

        private Decision(int status, String reason, byte[] body) {
            this.status = status;
            this.reason = reason;
            this.body = body;
        }

        boolean isOk() {
            return status == 200;
        }

        String resultCode() {
            if (status == 413) return "BODY_TOO_LARGE";
            if (status == 400) return "BODY_READ_FAILED";
            if (status == 503) return "AGENT_AUTH_UNAVAILABLE";
            return "AGENT_AUTH_FAILED";
        }
    }

    private final boolean enabled;
    private final byte[] key;
    private final String serverId;
    /** nonce → 만료 시각(timestamp + skew). expiresAt < now일 때만 만료로 본다. */
    private final Map<String, Long> nonces = new HashMap<String, Long>();

    private ResumeAuth(boolean enabled, byte[] key, String serverId) {
        this.enabled = enabled;
        this.key = key;
        this.serverId = serverId;
    }

    static ResumeAuth fromConfig(AgentConfig config) {
        return new ResumeAuth(config.isAuthEnabled(), config.getAuthKey(), config.getAgentServerId());
    }

    Decision authorize(Object request) {
        try {
            byte[] body;
            try {
                body = readBody(request);
            } catch (BodyTooLargeException e) {
                return new Decision(413, "BODY_TOO_LARGE", null);
            } catch (Exception e) {
                return new Decision(400, "BODY_READ_FAILED", null);
            }
            if (!enabled) {
                return new Decision(200, "OK", body);
            }
            String headerServerId = header(request, AgentRequestSigner.HEADER_SERVER_ID);
            String timestampText = header(request, AgentRequestSigner.HEADER_TIMESTAMP);
            String nonce = header(request, AgentRequestSigner.HEADER_NONCE);
            String signature = header(request, AgentRequestSigner.HEADER_SIGNATURE);
            Long timestamp = AgentRequestSigner.parseTimestamp(timestampText);
            if (headerServerId == null || timestamp == null
                    || !AgentRequestSigner.isNonce(nonce) || !AgentRequestSigner.isSignature(signature)) {
                return new Decision(401, "MALFORMED", null);
            }
            if (!headerServerId.equals(serverId)) {
                return new Decision(401, "UNKNOWN_SERVER", null);
            }
            long now = System.currentTimeMillis();
            long ts = timestamp.longValue();
            if (ts < now - CLOCK_SKEW_MS || ts > now + CLOCK_SKEW_MS) {
                return new Decision(401, "STALE", null);
            }
            String expected = AgentRequestSigner.sign(key, "POST", PATH, timestampText, nonce, body);
            if (!AgentRequestSigner.matches(expected, signature)) {
                return new Decision(401, "BAD_SIGNATURE", null);
            }
            int registered = register(nonce, ts + CLOCK_SKEW_MS, now);
            if (registered == 1) {
                return new Decision(401, "REPLAY", null);
            }
            if (registered == 2) {
                return new Decision(503, "NONCE_CAPACITY", null);
            }
            return new Decision(200, "OK", body);
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError) {
                throw (VirtualMachineError) t;
            }
            if (t instanceof ThreadDeath) {
                throw (ThreadDeath) t;
            }
            return new Decision(401, "AUTH_ERROR:" + t.getClass().getSimpleName(), null);
        }
    }

    /** 0=등록, 1=재사용, 2=용량 부족(유효 항목은 퇴출하지 않는다). 확인과 등록을 한 번에 한다. */
    private synchronized int register(String nonce, long expiresAt, long now) {
        Long existing = nonces.get(nonce);
        if (existing != null && existing.longValue() >= now) {
            return 1;
        }
        if (existing == null && nonces.size() >= NONCE_CAPACITY) {
            Iterator<Map.Entry<String, Long>> it = nonces.entrySet().iterator();
            while (it.hasNext()) {
                if (it.next().getValue().longValue() < now) {
                    it.remove();
                }
            }
            if (nonces.size() >= NONCE_CAPACITY) {
                return 2;
            }
        }
        nonces.put(nonce, Long.valueOf(expiresAt));
        return 0;
    }

    private static String header(Object request, String name) throws Exception {
        Method getHeader = request.getClass().getMethod("getHeader", String.class);
        Object value = getHeader.invoke(request, name);
        return value == null ? null : String.valueOf(value);
    }

    /** 상한+1바이트까지 읽어 넘으면 거부한다(잘라서 처리하지 않는다). */
    private static byte[] readBody(Object request) throws Exception {
        Method getInputStream = request.getClass().getMethod("getInputStream");
        InputStream is = (InputStream) getInputStream.invoke(request);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int total = 0;
        int read;
        while ((read = is.read(buf, 0, Math.min(buf.length, MAX_BODY_BYTES + 1 - total))) > 0) {
            out.write(buf, 0, read);
            total += read;
            if (total > MAX_BODY_BYTES) {
                throw new BodyTooLargeException();
            }
        }
        return out.toByteArray();
    }

    private static final class BodyTooLargeException extends Exception {
        BodyTooLargeException() {
            super("resume body exceeds " + MAX_BODY_BYTES + " bytes");
        }
    }
}
