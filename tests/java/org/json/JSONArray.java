package org.json;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class JSONArray {
    private final List<Object> list = new ArrayList<>();

    public JSONArray() {}

    public JSONArray(String json) throws JSONException {
        if (json == null) {
            throw new JSONException("JSON input is null");
        }
        JSONObject.Parser p = new JSONObject.Parser(json);
        p.skipWhitespace();
        JSONArray parsed = p.parseArray();
        p.skipWhitespace();
        if (!p.isEof()) {
            throw p.error("Unexpected trailing content");
        }
        this.list.addAll(parsed.list);
    }

    public JSONArray(Collection<?> copyFrom) {
        if (copyFrom == null) return;
        for (Object item : copyFrom) {
            list.add(JSONObject.wrap(item));
        }
    }

    public JSONArray(Object array) throws JSONException {
        if (array == null) return;
        if (!array.getClass().isArray()) {
            throw new JSONException("JSONArray initial value must be an array");
        }
        int len = Array.getLength(array);
        for (int i = 0; i < len; i++) {
            list.add(JSONObject.wrap(Array.get(array, i)));
        }
    }

    void addRaw(Object val) {
        list.add(val);
    }

    public int length() {
        return list.size();
    }

    public boolean isNull(int index) {
        if (index < 0 || index >= list.size()) return true;
        Object v = list.get(index);
        return v == null || v == JSONObject.NULL;
    }

    public Object opt(int index) {
        if (index < 0 || index >= list.size()) return null;
        return list.get(index);
    }

    public Object get(int index) throws JSONException {
        if (index < 0 || index >= list.size()) {
            throw new JSONException("Index " + index + " out of range [0.." + list.size() + ")");
        }
        return list.get(index);
    }

    public String optString(int index) {
        return optString(index, "");
    }

    public String optString(int index, String fallback) {
        if (isNull(index)) return fallback;
        Object v = list.get(index);
        if (v instanceof String) return (String) v;
        return String.valueOf(v);
    }

    public String getString(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof String) return (String) v;
        throw new JSONException("Value at index " + index + " is not a string");
    }

    public boolean optBoolean(int index) {
        return optBoolean(index, false);
    }

    public boolean optBoolean(int index, boolean fallback) {
        if (isNull(index)) return fallback;
        Boolean b = JSONObject.toBoolean(list.get(index));
        return b != null ? b : fallback;
    }

    public boolean getBoolean(int index) throws JSONException {
        Object v = get(index);
        Boolean b = JSONObject.toBoolean(v);
        if (b != null) return b;
        throw new JSONException("Value at index " + index + " is not a boolean");
    }

    public int optInt(int index) {
        return optInt(index, 0);
    }

    public int optInt(int index, int fallback) {
        if (isNull(index)) return fallback;
        Integer i = JSONObject.toInteger(list.get(index));
        return i != null ? i : fallback;
    }

    public int getInt(int index) throws JSONException {
        Object v = get(index);
        Integer i = JSONObject.toInteger(v);
        if (i != null) return i;
        throw new JSONException("Value at index " + index + " is not an int");
    }

    public long optLong(int index) {
        return optLong(index, 0L);
    }

    public long optLong(int index, long fallback) {
        if (isNull(index)) return fallback;
        Long l = JSONObject.toLong(list.get(index));
        return l != null ? l : fallback;
    }

    public long getLong(int index) throws JSONException {
        Object v = get(index);
        Long l = JSONObject.toLong(v);
        if (l != null) return l;
        throw new JSONException("Value at index " + index + " is not a long");
    }

    public double optDouble(int index) {
        return optDouble(index, Double.NaN);
    }

    public double optDouble(int index, double fallback) {
        if (isNull(index)) return fallback;
        Double d = JSONObject.toDouble(list.get(index));
        return d != null ? d : fallback;
    }

    public double getDouble(int index) throws JSONException {
        Object v = get(index);
        Double d = JSONObject.toDouble(v);
        if (d != null) return d;
        throw new JSONException("Value at index " + index + " is not a double");
    }

    public JSONObject optJSONObject(int index) {
        Object v = opt(index);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }

    public JSONObject getJSONObject(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof JSONObject) return (JSONObject) v;
        throw new JSONException("Value at index " + index + " is not a JSONObject");
    }

    public JSONArray optJSONArray(int index) {
        Object v = opt(index);
        return v instanceof JSONArray ? (JSONArray) v : null;
    }

    public JSONArray getJSONArray(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof JSONArray) return (JSONArray) v;
        throw new JSONException("Value at index " + index + " is not a JSONArray");
    }

    public JSONArray put(boolean value) {
        list.add(Boolean.valueOf(value));
        return this;
    }

    public JSONArray put(double value) throws JSONException {
        JSONObject.requireFinite(value);
        list.add(Double.valueOf(value));
        return this;
    }

    public JSONArray put(int value) {
        list.add(Integer.valueOf(value));
        return this;
    }

    public JSONArray put(long value) {
        list.add(Long.valueOf(value));
        return this;
    }

    public JSONArray put(Object value) {
        list.add(JSONObject.wrap(value));
        return this;
    }

    public JSONArray put(int index, Object value) throws JSONException {
        if (index < 0) {
            throw new JSONException("Negative index: " + index);
        }
        while (list.size() <= index) {
            list.add(JSONObject.NULL);
        }
        list.set(index, JSONObject.wrap(value));
        return this;
    }

    public Object remove(int index) {
        if (index < 0 || index >= list.size()) return null;
        return list.remove(index);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        writeArray(this, sb, 0, 0);
        return sb.toString();
    }

    public String toString(int indentSpaces) throws JSONException {
        StringBuilder sb = new StringBuilder();
        writeArray(this, sb, Math.max(0, indentSpaces), 0);
        return sb.toString();
    }

    static void writeArray(JSONArray arr, StringBuilder sb, int indent, int depth) {
        if (arr.list.isEmpty()) {
            sb.append("[]");
            return;
        }
        sb.append('[');
        int nextDepth = depth + 1;
        for (int i = 0; i < arr.list.size(); i++) {
            if (i > 0) sb.append(',');
            if (indent > 0) {
                sb.append('\n');
                JSONObject.appendSpaces(sb, indent * nextDepth);
            }
            JSONObject.writeValue(arr.list.get(i), sb, indent, nextDepth);
        }
        if (indent > 0) {
            sb.append('\n');
            JSONObject.appendSpaces(sb, indent * depth);
        }
        sb.append(']');
    }
}
