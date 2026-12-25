package com.custom.gboard;

import com.google.android.apps.inputmethod.libs.japanese.keyboard.JapanesePrimeKeyboard;
import com.google.android.libraries.inputmethod.metadata.KeyMappingDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardViewDef;
import com.google.android.libraries.inputmethod.widgets.SoftKeyboardView;

public class CustomStudioJapanesePrimeKeyboard extends JapanesePrimeKeyboard implements StudioHostedKeyboard {
    public long getCurrentStates() { return 0L; }
    public void setKeyboardStates(long states) {}
    public void toggleKeyboardState(long mask, boolean on) {}
    public String getLiveContextText() { return null; }
    public void reloadBodyViewDef(int viewId) {}
    public void refreshMapperOnAttachedView(SoftKeyboardView skv, KeyMappingDef baseMap, KeyMappingDef overlayMap) {}
    public void applyDynamicOverlay(KeyMappingDef overlay) {}
    public KeyMappingDef getActiveBaseMapping() { return null; }
    public KeyboardViewDef getActiveBodyViewDef() { return null; }
    public int getDefaultBodyViewId() { return 0; }
}
