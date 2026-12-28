package com.custom.gboard;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Capped pure-Java snapshot history stack for Studio Editor Undo/Redo.
 */
public final class StudioHistoryStack {
    public static final int DEFAULT_MAX_ENTRIES = 50;
    private static final long COALESCE_WINDOW_MS = 1200L;

    private final int maxEntries;
    private final Deque<String> undoStack = new ArrayDeque<>();
    private final Deque<String> redoStack = new ArrayDeque<>();
    private String currentSnapshot;
    private String lastReason;
    private long lastTimestampMs;

    public StudioHistoryStack() {
        this(DEFAULT_MAX_ENTRIES);
    }

    public StudioHistoryStack(int maxEntries) {
        this.maxEntries = maxEntries > 0 ? maxEntries : DEFAULT_MAX_ENTRIES;
    }

    public void reset(String initialSnapshot) {
        undoStack.clear();
        redoStack.clear();
        currentSnapshot = initialSnapshot;
        lastReason = null;
        lastTimestampMs = 0L;
    }

    public void clear() {
        reset(null);
    }

    public void record(String currentSnapshot, String reason) {
        record(currentSnapshot, reason, System.currentTimeMillis());
    }

    public void record(String currentSnapshot, String reason, long nowMs) {
        if (currentSnapshot == null) return;
        if (this.currentSnapshot == null) {
            this.currentSnapshot = currentSnapshot;
            this.lastReason = reason;
            this.lastTimestampMs = nowMs;
            this.redoStack.clear();
            return;
        }
        if (currentSnapshot.equals(this.currentSnapshot)) {
            return;
        }
        boolean canCoalesce = !undoStack.isEmpty()
            && reason != null && !reason.isEmpty()
            && reason.equals(lastReason)
            && (nowMs - lastTimestampMs) >= 0L
            && (nowMs - lastTimestampMs) <= COALESCE_WINDOW_MS;
        if (canCoalesce) {
            this.currentSnapshot = currentSnapshot;
            this.lastTimestampMs = nowMs;
            this.redoStack.clear();
            return;
        }
        undoStack.addLast(this.currentSnapshot);
        while (undoStack.size() > maxEntries) {
            undoStack.removeFirst();
        }
        this.currentSnapshot = currentSnapshot;
        this.lastReason = reason;
        this.lastTimestampMs = nowMs;
        this.redoStack.clear();
    }

    public boolean canUndo() {
        return !undoStack.isEmpty();
    }

    public boolean canRedo() {
        return !redoStack.isEmpty();
    }

    public int undoSize() {
        return undoStack.size();
    }

    public int redoSize() {
        return redoStack.size();
    }

    public String undo() {
        if (undoStack.isEmpty()) return null;
        if (currentSnapshot != null) {
            redoStack.addLast(currentSnapshot);
        }
        currentSnapshot = undoStack.removeLast();
        lastReason = null;
        lastTimestampMs = 0L;
        return currentSnapshot;
    }

    public String redo() {
        if (redoStack.isEmpty()) return null;
        if (currentSnapshot != null) {
            undoStack.addLast(currentSnapshot);
            while (undoStack.size() > maxEntries) {
                undoStack.removeFirst();
            }
        }
        currentSnapshot = redoStack.removeLast();
        lastReason = null;
        lastTimestampMs = 0L;
        return currentSnapshot;
    }

    public String peekCurrent() {
        return currentSnapshot;
    }
}
