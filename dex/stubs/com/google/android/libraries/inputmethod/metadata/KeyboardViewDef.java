package com.google.android.libraries.inputmethod.metadata;

public final class KeyboardViewDef {
    public final int b;
    public final boolean d;
    public final int e;
    public final boolean f;
    public final boolean g;
    public final KeyMappingDef i;
    public final MotionEventHandlerInfo[] j;

    public KeyboardViewDef() {
        this.b = 0;
        this.d = false;
        this.e = 0;
        this.f = false;
        this.g = false;
        this.i = null;
        this.j = null;
    }

    public static final class MotionEventHandlerInfo {
        public final String b;
        public final String c;
        public final boolean d;

        public MotionEventHandlerInfo(String className, String prefKey, boolean reversePref) {
            this.b = className;
            this.c = prefKey;
            this.d = reversePref;
        }
    }
}
