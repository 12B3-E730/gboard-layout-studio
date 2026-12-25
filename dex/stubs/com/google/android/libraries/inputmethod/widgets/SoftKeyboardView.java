package com.google.android.libraries.inputmethod.widgets;

import android.content.Context;
import android.util.SparseArray;
import android.widget.FrameLayout;

public class SoftKeyboardView extends FrameLayout {
    public final SparseArray F = new SparseArray();
    public final SparseArray E = new SparseArray();

    public SoftKeyboardView(Context context) {
        super(context);
    }
}
