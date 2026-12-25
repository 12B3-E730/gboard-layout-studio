package com.custom.gboard;

import com.google.android.libraries.inputmethod.metadata.KeyMappingDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardViewDef;
import com.google.android.libraries.inputmethod.widgets.SoftKeyboardView;

/** Common host contract implemented by CustomStudio* keyboard subclasses. */
public interface StudioHostedKeyboard {
    long getCurrentStates();
    void setKeyboardStates(long states);
    void toggleKeyboardState(long mask, boolean on);
    String getLiveContextText();
    void reloadBodyViewDef(int viewId);
    void refreshMapperOnAttachedView(SoftKeyboardView skv, KeyMappingDef baseMap, KeyMappingDef overlayMap);
    void applyDynamicOverlay(KeyMappingDef overlay);
    KeyMappingDef getActiveBaseMapping();
    KeyboardViewDef getActiveBodyViewDef();
    int getDefaultBodyViewId();
}
