package com.turtlepick.agent.core.trace;

/**
 * 오류·slow trace의 입력·출력 수집 옵션. 키 이름은 호환을 위해 turtlepick.agent.error.args.*를 유지한다.
 * 구조 수집 상한: 깊이·원소 수(컬렉션·배열·Map)·객체 필드 수·값 하나의 전체 항목 수.
 */
public final class ErrorArgCaptureOptions {

    public static final int DEFAULT_MAX_DEPTH = 3;
    public static final int DEFAULT_MAX_ELEMENTS = 20;
    public static final int DEFAULT_MAX_FIELDS = 12;
    public static final int DEFAULT_MAX_ENTRIES = 200;

    private final boolean enabled;
    private final int maxLength;
    private final String[] excludeClassPatterns;
    private final int maxDepth;
    private final int maxElements;
    private final int maxFields;
    private final int maxEntries;

    public ErrorArgCaptureOptions(boolean enabled, int maxLength, String[] excludeClassPatterns) {
        this(enabled, maxLength, excludeClassPatterns,
                DEFAULT_MAX_DEPTH, DEFAULT_MAX_ELEMENTS, DEFAULT_MAX_FIELDS, DEFAULT_MAX_ENTRIES);
    }

    public ErrorArgCaptureOptions(boolean enabled, int maxLength, String[] excludeClassPatterns,
                                  int maxDepth, int maxElements, int maxFields, int maxEntries) {
        this.enabled = enabled;
        this.maxLength = maxLength;
        this.excludeClassPatterns = copyOf(excludeClassPatterns);
        this.maxDepth = maxDepth;
        this.maxElements = maxElements;
        this.maxFields = maxFields;
        this.maxEntries = maxEntries;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getMaxLength() {
        return maxLength;
    }

    public String[] getExcludeClassPatterns() {
        return copyOf(excludeClassPatterns);
    }

    public int getMaxDepth() {
        return maxDepth;
    }

    public int getMaxElements() {
        return maxElements;
    }

    public int getMaxFields() {
        return maxFields;
    }

    public int getMaxEntries() {
        return maxEntries;
    }

    private static String[] copyOf(String[] value) {
        if (value == null || value.length == 0) {
            return new String[0];
        }
        String[] copy = new String[value.length];
        System.arraycopy(value, 0, copy, 0, value.length);
        return copy;
    }
}
