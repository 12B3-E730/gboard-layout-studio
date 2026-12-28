package android.util;

import java.util.TreeMap;

public class SparseArray<E> {
    private final TreeMap<Integer, E> data = new TreeMap<>();

    public SparseArray() {}

    public SparseArray(int initialCapacity) {}

    public E get(int key) {
        return data.get(key);
    }

    public E get(int key, E valueIfKeyNotFound) {
        return data.containsKey(key) ? data.get(key) : valueIfKeyNotFound;
    }

    public void put(int key, E value) {
        data.put(key, value);
    }

    public void remove(int key) {
        data.remove(key);
    }

    public int size() {
        return data.size();
    }

    public int keyAt(int index) {
        int i = 0;
        for (Integer k : data.keySet()) {
            if (i++ == index) return k;
        }
        throw new IndexOutOfBoundsException("Index " + index);
    }

    public E valueAt(int index) {
        int i = 0;
        for (E v : data.values()) {
            if (i++ == index) return v;
        }
        throw new IndexOutOfBoundsException("Index " + index);
    }

    public void clear() {
        data.clear();
    }
}
