package com.turtlepick.agent.core.trace;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 입출력 값의 제한된 구조(pc). 종류(kind)는 V·NULL·OBJ·LIST·MAP·LAZY·CYCLE·DEPTH·CUT·OPAQUE·PROXY·EXCLUDED·ERR다.
 * 실제 중첩 값은 이 구조에만 두고, 호환용 pv·pf에는 복합값을 펼치지 않는다(보호 규칙 우회 방지).
 */
public final class ValueNode {

    public static final String V = "V";
    public static final String NULL = "NULL";
    public static final String OBJ = "OBJ";
    public static final String LIST = "LIST";
    public static final String MAP = "MAP";
    public static final String LAZY = "LAZY";
    public static final String CYCLE = "CYCLE";
    public static final String DEPTH = "DEPTH";
    public static final String CUT = "CUT";
    public static final String OPAQUE = "OPAQUE";
    public static final String PROXY = "PROXY";
    public static final String EXCLUDED = "EXCLUDED";
    public static final String ERR = "ERR";

    private final String kind;
    private final String type;
    private final String value;
    private final Map<String, ValueNode> fields = new LinkedHashMap<String, ValueNode>();
    private final List<ValueNode> elements = new ArrayList<ValueNode>();
    private final List<ValueNode[]> entries = new ArrayList<ValueNode[]>();
    private int size = -1;
    private boolean cut;

    ValueNode(String kind, String type, String value) {
        this.kind = kind;
        this.type = type;
        this.value = value;
    }

    void putField(String name, ValueNode node) {
        fields.put(name, node);
    }

    void addElement(ValueNode node) {
        elements.add(node);
    }

    void addEntry(ValueNode key, ValueNode val) {
        entries.add(new ValueNode[]{key, val});
    }

    void setSize(int size) {
        this.size = size;
    }

    void markCut() {
        this.cut = true;
    }

    public String getKind() {
        return kind;
    }

    public String getType() {
        return type;
    }

    public String getValue() {
        return value;
    }

    public Map<String, ValueNode> getFields() {
        return Collections.unmodifiableMap(fields);
    }

    public List<ValueNode> getElements() {
        return Collections.unmodifiableList(elements);
    }

    public List<ValueNode[]> getEntries() {
        return Collections.unmodifiableList(entries);
    }

    public int getSize() {
        return size;
    }

    public boolean isCut() {
        return cut;
    }

    public boolean isLeaf() {
        return V.equals(kind) || NULL.equals(kind);
    }

    /** 호환용 pv·pf 문자열. 값은 그대로, 복합값은 타입·크기·잘림만 요약한다. */
    public String summary() {
        if (V.equals(kind)) {
            return value;
        }
        if (NULL.equals(kind)) {
            return "null";
        }
        if (EXCLUDED.equals(kind)) {
            return "<excluded: " + type + ">";
        }
        StringBuilder builder = new StringBuilder(48).append('<').append(kind.toLowerCase(Locale.ROOT))
                .append(' ').append(type);
        if (size >= 0) {
            builder.append(" size=").append(size);
        }
        if (cut) {
            builder.append(" truncated");
        }
        return builder.append('>').toString();
    }
}
