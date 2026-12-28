package org.json;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

public class JSONObject {
    public static final Object NULL = new Object() {
        @Override
        public boolean equals(Object o) {
            return o == null || o == this;
        }

        @Override
        public int hashCode() {
            return 0;
        }

        @Override
        public String toString() {
            return "null";
        }
    };

    private final LinkedHashMap<String, Object> map = new LinkedHashMap<>();

    public JSONObject() {}

    public JSONObject(String json) throws JSONException {
        if (json == null) {
            throw new JSONException("JSON input is null");
        }
        Parser p = new Parser(json);
        p.skipWhitespace();
        Object parsed = p.parseObject();
        p.skipWhitespace();
        if (!p.isEof()) {
            throw p.error("Unexpected trailing content");
        }
        JSONObject obj = (JSONObject) parsed;
        this.map.putAll(obj.map);
    }

    public JSONObject(Map<?, ?> copyFrom) {
        if (copyFrom == null) return;
        for (Map.Entry<?, ?> entry : copyFrom.entrySet()) {
            Object k = entry.getKey();
            if (k == null) continue;
            Object v = entry.getValue();
            if (v == null) {
                map.put(String.valueOf(k), NULL);
            } else {
                map.put(String.valueOf(k), wrap(v));
            }
        }
    }

    public int length() {
        return map.size();
    }

    public boolean has(String name) {
        return name != null && map.containsKey(name);
    }

    public boolean isNull(String name) {
        if (name == null || !map.containsKey(name)) return true;
        Object v = map.get(name);
        return v == null || v == NULL;
    }

    public Object opt(String name) {
        return name == null ? null : map.get(name);
    }

    public Object get(String name) throws JSONException {
        if (name == null || !map.containsKey(name)) {
            throw new JSONException("No value for " + name);
        }
        return map.get(name);
    }

    public String optString(String name) {
        return optString(name, "");
    }

    public String optString(String name, String fallback) {
        if (isNull(name)) return fallback;
        Object v = map.get(name);
        if (v instanceof String) return (String) v;
        return String.valueOf(v);
    }

    public String getString(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof String) return (String) v;
        throw new JSONException("Value for " + name + " is not a string");
    }

    public boolean optBoolean(String name) {
        return optBoolean(name, false);
    }

    public boolean optBoolean(String name, boolean fallback) {
        if (isNull(name)) return fallback;
        Boolean b = toBoolean(map.get(name));
        return b != null ? b : fallback;
    }

    public boolean getBoolean(String name) throws JSONException {
        Object v = get(name);
        Boolean b = toBoolean(v);
        if (b != null) return b;
        throw new JSONException("Value for " + name + " is not a boolean");
    }

    public int optInt(String name) {
        return optInt(name, 0);
    }

    public int optInt(String name, int fallback) {
        if (isNull(name)) return fallback;
        Integer i = toInteger(map.get(name));
        return i != null ? i : fallback;
    }

    public int getInt(String name) throws JSONException {
        Object v = get(name);
        Integer i = toInteger(v);
        if (i != null) return i;
        throw new JSONException("Value for " + name + " is not an int");
    }

    public long optLong(String name) {
        return optLong(name, 0L);
    }

    public long optLong(String name, long fallback) {
        if (isNull(name)) return fallback;
        Long l = toLong(map.get(name));
        return l != null ? l : fallback;
    }

    public long getLong(String name) throws JSONException {
        Object v = get(name);
        Long l = toLong(v);
        if (l != null) return l;
        throw new JSONException("Value for " + name + " is not a long");
    }

    public double optDouble(String name) {
        return optDouble(name, Double.NaN);
    }

    public double optDouble(String name, double fallback) {
        if (isNull(name)) return fallback;
        Double d = toDouble(map.get(name));
        return d != null ? d : fallback;
    }

    public double getDouble(String name) throws JSONException {
        Object v = get(name);
        Double d = toDouble(v);
        if (d != null) return d;
        throw new JSONException("Value for " + name + " is not a double");
    }

    public JSONObject optJSONObject(String name) {
        Object v = opt(name);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }

    public JSONObject getJSONObject(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof JSONObject) return (JSONObject) v;
        throw new JSONException("Value for " + name + " is not a JSONObject");
    }

    public JSONArray optJSONArray(String name) {
        Object v = opt(name);
        return v instanceof JSONArray ? (JSONArray) v : null;
    }

    public JSONArray getJSONArray(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof JSONArray) return (JSONArray) v;
        throw new JSONException("Value for " + name + " is not a JSONArray");
    }

    public JSONObject put(String name, boolean value) throws JSONException {
        requireKey(name);
        map.put(name, Boolean.valueOf(value));
        return this;
    }

    public JSONObject put(String name, double value) throws JSONException {
        requireKey(name);
        requireFinite(value);
        map.put(name, Double.valueOf(value));
        return this;
    }

    public JSONObject put(String name, int value) throws JSONException {
        requireKey(name);
        map.put(name, Integer.valueOf(value));
        return this;
    }

    public JSONObject put(String name, long value) throws JSONException {
        requireKey(name);
        map.put(name, Long.valueOf(value));
        return this;
    }

    public JSONObject put(String name, Object value) throws JSONException {
        requireKey(name);
        if (value == null) {
            map.remove(name);
            return this;
        }
        if (value instanceof Double) requireFinite((Double) value);
        if (value instanceof Float) requireFinite(((Float) value).doubleValue());
        map.put(name, value == NULL ? NULL : wrap(value));
        return this;
    }

    public JSONObject putOpt(String name, Object value) throws JSONException {
        if (name == null || value == null) return this;
        return put(name, value);
    }

    public Object remove(String name) {
        return name == null ? null : map.remove(name);
    }

    public Iterator<String> keys() {
        return map.keySet().iterator();
    }

    public JSONArray names() {
        if (map.isEmpty()) return null;
        JSONArray arr = new JSONArray();
        for (String k : map.keySet()) {
            arr.put(k);
        }
        return arr;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        writeObject(this, sb, 0, 0);
        return sb.toString();
    }

    public String toString(int indentSpaces) throws JSONException {
        StringBuilder sb = new StringBuilder();
        writeObject(this, sb, Math.max(0, indentSpaces), 0);
        return sb.toString();
    }

    static void requireKey(String name) throws JSONException {
        if (name == null) {
            throw new JSONException("JSONObject key cannot be null");
        }
    }

    static void requireFinite(double value) throws JSONException {
        if (!Double.isFinite(value)) {
            throw new JSONException("Forbidden numeric value: " + value);
        }
    }

    static Object wrap(Object o) {
        if (o == null || o == NULL) return NULL;
        if (o instanceof JSONObject || o instanceof JSONArray
            || o instanceof Boolean || o instanceof Integer
            || o instanceof Long || o instanceof Double
            || o instanceof String) {
            return o;
        }
        if (o instanceof Float) {
            double d = ((Float) o).doubleValue();
            if (!Double.isFinite(d)) throw new IllegalArgumentException("Forbidden numeric value: " + o);
            return Double.valueOf(d);
        }
        if (o instanceof Byte || o instanceof Short) {
            return Integer.valueOf(((Number) o).intValue());
        }
        if (o instanceof Number) {
            double d = ((Number) o).doubleValue();
            if (!Double.isFinite(d)) throw new IllegalArgumentException("Forbidden numeric value: " + o);
            return Double.valueOf(d);
        }
        if (o instanceof Collection) {
            return new JSONArray((Collection<?>) o);
        }
        if (o instanceof Map) {
            return new JSONObject((Map<?, ?>) o);
        }
        if (o.getClass().isArray()) {
            JSONArray arr = new JSONArray();
            int len = Array.getLength(o);
            for (int i = 0; i < len; i++) {
                arr.put(Array.get(o, i));
            }
            return arr;
        }
        return o.toString();
    }

    static Boolean toBoolean(Object v) {
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) {
            String s = (String) v;
            if ("true".equalsIgnoreCase(s)) return Boolean.TRUE;
            if ("false".equalsIgnoreCase(s)) return Boolean.FALSE;
        }
        return null;
    }

    static Integer toInteger(Object v) {
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof Number) return Integer.valueOf(((Number) v).intValue());
        if (v instanceof String) {
            try {
                return Integer.valueOf((int) Double.parseDouble((String) v));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    static Long toLong(Object v) {
        if (v instanceof Long) return (Long) v;
        if (v instanceof Integer || v instanceof Short || v instanceof Byte) {
            return Long.valueOf(((Number) v).longValue());
        }
        if (v instanceof Number) return Long.valueOf(((Number) v).longValue());
        if (v instanceof String) {
            try {
                return Long.valueOf(Long.parseLong((String) v));
            } catch (NumberFormatException ignored) {
                try {
                    return Long.valueOf((long) Double.parseDouble((String) v));
                } catch (NumberFormatException ignored2) {
                    return null;
                }
            }
        }
        return null;
    }

    static Double toDouble(Object v) {
        if (v instanceof Double) return (Double) v;
        if (v instanceof Number) return Double.valueOf(((Number) v).doubleValue());
        if (v instanceof String) {
            try {
                return Double.valueOf(Double.parseDouble((String) v));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    static void writeObject(JSONObject obj, StringBuilder sb, int indent, int depth) {
        if (obj.map.isEmpty()) {
            sb.append("{}");
            return;
        }
        sb.append('{');
        boolean first = true;
        int nextDepth = depth + 1;
        for (Map.Entry<String, Object> entry : obj.map.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            if (indent > 0) {
                sb.append('\n');
                appendSpaces(sb, indent * nextDepth);
            }
            quoteString(entry.getKey(), sb);
            sb.append(indent > 0 ? ": " : ":");
            writeValue(entry.getValue(), sb, indent, nextDepth);
        }
        if (indent > 0) {
            sb.append('\n');
            appendSpaces(sb, indent * depth);
        }
        sb.append('}');
    }

    static void writeValue(Object value, StringBuilder sb, int indent, int depth) {
        if (value == null || value == NULL) {
            sb.append("null");
        } else if (value instanceof JSONObject) {
            writeObject((JSONObject) value, sb, indent, depth);
        } else if (value instanceof JSONArray) {
            JSONArray.writeArray((JSONArray) value, sb, indent, depth);
        } else if (value instanceof Boolean) {
            sb.append(((Boolean) value).booleanValue() ? "true" : "false");
        } else if (value instanceof Integer || value instanceof Long) {
            sb.append(value.toString());
        } else if (value instanceof Number) {
            sb.append(numberToString((Number) value));
        } else {
            quoteString(String.valueOf(value), sb);
        }
    }

    private static String numberToString(Number n) {
        double d = n.doubleValue();
        if (!Double.isFinite(d)) {
            throw new IllegalArgumentException("Non-finite JSON number: " + n);
        }
        if (d == 0.0d) return "0";
        long l = (long) d;
        if (d == (double) l && Math.abs(d) < 1e15) {
            return Long.toString(l);
        }
        String s = Double.toString(d);
        if (s.endsWith(".0")) {
            return s.substring(0, s.length() - 2);
        }
        return s;
    }

    static void appendSpaces(StringBuilder sb, int count) {
        for (int i = 0; i < count; i++) sb.append(' ');
    }

    static void quoteString(String s, StringBuilder sb) {
        sb.append('"');
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        sb.append('"');
    }

    static final class Parser {
        private final String src;
        private final int len;
        private int pos;

        Parser(String src) {
            this.src = src;
            this.len = src.length();
            this.pos = 0;
        }

        boolean isEof() {
            return pos >= len;
        }

        void skipWhitespace() {
            while (pos < len) {
                char c = src.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        JSONException error(String msg) {
            return new JSONException(msg + " at index " + pos);
        }

        private char peek() throws JSONException {
            if (pos >= len) throw error("Unexpected end of input");
            return src.charAt(pos);
        }

        private char next() throws JSONException {
            if (pos >= len) throw error("Unexpected end of input");
            return src.charAt(pos++);
        }

        private void expect(char expected) throws JSONException {
            char c = next();
            if (c != expected) {
                throw error("Expected '" + expected + "' but found '" + c + "'");
            }
        }

        Object parseValue() throws JSONException {
            skipWhitespace();
            char c = peek();
            switch (c) {
                case '{': return parseObject();
                case '[': return parseArray();
                case '"': return parseString();
                case 't': return parseLiteral("true", Boolean.TRUE);
                case 'f': return parseLiteral("false", Boolean.FALSE);
                case 'n': return parseLiteral("null", NULL);
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return parseNumber();
                    }
                    throw error("Unexpected character '" + c + "'");
            }
        }

        JSONObject parseObject() throws JSONException {
            expect('{');
            JSONObject obj = new JSONObject();
            skipWhitespace();
            if (!isEof() && src.charAt(pos) == '}') {
                pos++;
                return obj;
            }
            while (true) {
                skipWhitespace();
                if (peek() != '"') {
                    throw error("Expected string key");
                }
                String key = parseString();
                skipWhitespace();
                expect(':');
                Object val = parseValue();
                obj.map.put(key, val);
                skipWhitespace();
                char sep = next();
                if (sep == '}') {
                    return obj;
                }
                if (sep != ',') {
                    throw error("Expected ',' or '}' in object");
                }
            }
        }

        JSONArray parseArray() throws JSONException {
            expect('[');
            JSONArray arr = new JSONArray();
            skipWhitespace();
            if (!isEof() && src.charAt(pos) == ']') {
                pos++;
                return arr;
            }
            while (true) {
                Object val = parseValue();
                arr.addRaw(val);
                skipWhitespace();
                char sep = next();
                if (sep == ']') {
                    return arr;
                }
                if (sep != ',') {
                    throw error("Expected ',' or ']' in array");
                }
            }
        }

        private String parseString() throws JSONException {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (pos >= len) {
                    throw error("Unterminated string");
                }
                char c = src.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c < 0x20) {
                    throw error("Unescaped control character in string");
                }
                if (c == '\\') {
                    char esc = next();
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > len) {
                                throw error("Incomplete \\u escape");
                            }
                            String hex = src.substring(pos, pos + 4);
                            pos += 4;
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                            } catch (NumberFormatException e) {
                                throw error("Invalid \\u escape '\\u" + hex + "'");
                            }
                            break;
                        default:
                            throw error("Invalid escape sequence '\\" + esc + "'");
                    }
                } else {
                    sb.append(c);
                }
            }
        }

        private Object parseLiteral(String literal, Object value) throws JSONException {
            if (!src.startsWith(literal, pos)) {
                throw error("Expected '" + literal + "'");
            }
            pos += literal.length();
            return value;
        }

        private Number parseNumber() throws JSONException {
            int start = pos;
            boolean isFloat = false;
            if (src.charAt(pos) == '-') {
                pos++;
                if (pos >= len) throw error("Invalid number");
            }
            char firstDigit = src.charAt(pos);
            if (firstDigit == '0') {
                pos++;
            } else if (firstDigit >= '1' && firstDigit <= '9') {
                pos++;
                while (pos < len && isDigit(src.charAt(pos))) pos++;
            } else {
                throw error("Invalid number");
            }
            if (pos < len && src.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                if (pos >= len || !isDigit(src.charAt(pos))) {
                    throw error("Invalid fractional number");
                }
                while (pos < len && isDigit(src.charAt(pos))) pos++;
            }
            if (pos < len && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < len && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) {
                    pos++;
                }
                if (pos >= len || !isDigit(src.charAt(pos))) {
                    throw error("Invalid exponent in number");
                }
                while (pos < len && isDigit(src.charAt(pos))) pos++;
            }
            String token = src.substring(start, pos);
            if (!isFloat) {
                try {
                    long l = Long.parseLong(token);
                    if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
                        return Integer.valueOf((int) l);
                    }
                    return Long.valueOf(l);
                } catch (NumberFormatException ignored) {
                    // Fall through to double
                }
            }
            try {
                double d = Double.parseDouble(token);
                if (!Double.isFinite(d)) {
                    throw error("Non-finite number");
                }
                return Double.valueOf(d);
            } catch (NumberFormatException e) {
                throw error("Invalid number '" + token + "'");
            }
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }
    }
}
