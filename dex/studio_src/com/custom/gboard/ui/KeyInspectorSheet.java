package com.custom.gboard.ui;

import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.custom.gboard.StudioFontManager;
import com.custom.gboard.StudioLayoutModel;
import com.custom.gboard.StudioLayoutModel.GestureMeta;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioLayoutModel.SpecialConfig;
import com.custom.gboard.StudioLayoutModel.StateLayerSpec;
import com.custom.gboard.StudioTextUtils;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public final class KeyInspectorSheet extends LinearLayout {

    public interface Listener {
        void onKeyMutated(String reason);
        void onNavigateKey(int deltaCol);
        void onMoveKeyOrder(int deltaCol);
        void onDuplicateCurrentKey();
        void onDeleteCurrentKey();
        void onToggleExpandInspector();
    }

    private static final String[][] SYMBOL_GROUPS = {
        {"Common Symbols", "{", "}", "[", "]", "(", ")", "<", ">", "_", "|", "\\", "/", "~", "`", "@", "#", "$", "%", "^", "&", "*", "?", "!", "'", "\""},
        {"Combining Diacritics", "\u25cc\u0301", "\u25cc\u0300", "\u25cc\u0302", "\u25cc\u0303", "\u25cc\u0304", "\u25cc\u0306", "\u25cc\u0307", "\u25cc\u0308", "\u25cc\u030a", "\u25cc\u030c", "\u25cc\u0323", "\u25cc\u0327", "\u25cc\u0328", "\u25cc\u0329"},
        {"Currency & Typo", "\u20ac", "\u00a3", "\u00a5", "\u20b9", "\u00b0", "\u00b1", "\u00d7", "\u00f7", "\u2026", "\u2014", "\u2022", "\u00a7", "\u2032", "\u2033"},
    };

    private static final String[][] UI_ICON_CATALOG = {
        {"Auto / Default Icon", ""},
        {"Shift", "shift"},
        {"Backspace / Delete", "backspace"},
        {"Enter / Return", "enter"},
        {"Globe (Language)", "globe"},
        {"Voice / Mic", "voice"},
        {"Emoji", "emoji"},
        {"Clipboard", "clipboard"},
        {"Settings Gear", "settings"},
        {"One-Handed", "one_handed"},
        {"Floating Keyboard", "float_keyboard"},
        {"Tab", "tab"},
        {"Hide Keyboard", "HIDE_KEYBOARD"},
        {"Undo", "undo"},
        {"Redo", "redo"},
        {"Arrow Left", "arrow_left"},
        {"Arrow Right", "arrow_right"},
        {"Arrow Up", "arrow_up"},
        {"Arrow Down", "arrow_down"},
        {"Search", "search"},
        {"Done / Check", "check"},
        {"Add / Plus", "add"},
        {"Close / Clear", "close"},
        {"Copy", "copy"},
        {"Edit Pencil", "edit"},
        {"Pin", "pin"},
        {"Tune / Sliders", "tune"},
        {"Palette / Theme", "palette"},
    };

    private static final class InlineDynEntry {
        String mode = "";
        String suffix = "";
        List<String> suffixes = new ArrayList<>();
        String suffixRegex = "";
        String press = "";
        String label = "";
        String shiftPress = "";
        String shiftLabel = "";
        List<String> popups = new ArrayList<>();
        List<String> popupLabels = new ArrayList<>();
        List<String> shiftPopups = new ArrayList<>();
        List<String> shiftPopupLabels = new ArrayList<>();
        boolean autoCase = true;
        boolean replacePrefix = false;
        int priority = 0;

        List<String> effectiveSuffixes() {
            if (!suffixes.isEmpty()) return suffixes;
            if (suffix != null && !suffix.isEmpty()) return java.util.Collections.singletonList(suffix);
            return java.util.Collections.emptyList();
        }
    }

    private final StudioUiTheme theme;
    private final Listener listener;

    private final String[] previewCtxState = new String[] {""};
    private final String[] previewModeState = new String[] {""};
    private final boolean[] previewShiftState = new boolean[] {false};

    private KeySpec currentKey;
    private LayoutSpec parentSpec;
    private int curRow = 0;
    private int curCol = 0;
    private String activeLayer = KeyboardCanvasView.LAYER_BASE;
    private int activeTab = 0; // 0=General, 1=States, 2=Popups, 3=Dynamic
    private boolean isBinding = false;

    private final FrameLayout headerKeyTile;
    private final TextView headerTitle;
    private final View prevKeyBtn;
    private final View nextKeyBtn;
    private final View moveKeyBtn;
    private final View dupKeyBtn;
    private final View delKeyBtn;
    private final FrameLayout expandBtnHolder;
    private final LinearLayout tabStrip;
    private final ScrollView tabScroll;
    private final LinearLayout tabContent;
    private boolean sheetExpanded = false;

    public KeyInspectorSheet(Context ctx, StudioUiTheme theme, Listener listener) {
        super(ctx);
        this.theme = theme;
        this.listener = listener;
        setOrientation(VERTICAL);
        setBackground(theme.roundRect(theme.bgSurface, 16f, theme.border, 0.8f));
        setElevation(theme.dp(1.5f));
        int p = theme.dp(12);
        setPadding(p, p, p, p);

        // Header Bar + Live Keycap Tile + Native Icon Controls
        LinearLayout hdrRow = new LinearLayout(ctx);
        hdrRow.setOrientation(HORIZONTAL);
        hdrRow.setGravity(Gravity.CENTER_VERTICAL);

        headerKeyTile = new FrameLayout(ctx);
        headerKeyTile.setElevation(theme.dp(1f));
        LayoutParams tileLp = new LayoutParams(theme.dp(36), theme.dp(34));
        tileLp.rightMargin = theme.dp(8);
        hdrRow.addView(headerKeyTile, tileLp);

        headerTitle = theme.label(ctx, "Key Inspector", 14.5f, true, theme.textPrimary);
        headerTitle.setMaxLines(1);
        headerTitle.setEllipsize(TextUtils.TruncateAt.END);
        headerTitle.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdrRow.addView(headerTitle);

        prevKeyBtn = theme.iconButton(ctx, "arrow_left", "<", 28, theme.bgSurfaceAlt, theme.textPrimary, theme.border, new OnClickListener() {
            @Override public void onClick(View v) {
                if (isBinding || currentKey == null) return;
                listener.onNavigateKey(-1);
            }
        });
        hdrRow.addView(prevKeyBtn);
        nextKeyBtn = theme.iconButton(ctx, "arrow_right", ">", 28, theme.bgSurfaceAlt, theme.textPrimary, theme.border, new OnClickListener() {
            @Override public void onClick(View v) {
                if (isBinding || currentKey == null) return;
                listener.onNavigateKey(1);
            }
        });
        hdrRow.addView(nextKeyBtn);

        TextView mvChip = theme.actionChip(ctx, "tune", "Move", false, new OnClickListener() {
            @Override public void onClick(View v) {
                if (isBinding || currentKey == null) return;
                showReorderDialog();
            }
        });
        mvChip.setTextSize(11f);
        mvChip.setPadding(theme.dp(8), theme.dp(6), theme.dp(8), theme.dp(6));
        moveKeyBtn = mvChip;
        hdrRow.addView(moveKeyBtn);

        dupKeyBtn = theme.iconButton(ctx, "copy", "Dup", 28, theme.bgSurfaceAlt, theme.textPrimary, theme.border, new OnClickListener() {
            @Override public void onClick(View v) {
                if (isBinding || currentKey == null) return;
                listener.onDuplicateCurrentKey();
            }
        });
        hdrRow.addView(dupKeyBtn);
        delKeyBtn = theme.iconButton(ctx, "delete", "Del", 28, theme.errorBg, theme.errorText, theme.border, new OnClickListener() {
            @Override public void onClick(View v) {
                if (isBinding || currentKey == null) return;
                listener.onDeleteCurrentKey();
            }
        });
        hdrRow.addView(delKeyBtn);

        expandBtnHolder = new FrameLayout(ctx);
        hdrRow.addView(expandBtnHolder);
        renderExpandBtn();
        addView(hdrRow);

        // Sticky Sub-Tabs Strip
        HorizontalScrollView ts = new HorizontalScrollView(ctx);
        ts.setHorizontalScrollBarEnabled(false);
        ts.setHorizontalFadingEdgeEnabled(true);
        ts.setFadingEdgeLength(theme.dp(18));
        tabStrip = new LinearLayout(ctx);
        tabStrip.setOrientation(HORIZONTAL);
        ts.addView(tabStrip);
        LayoutParams tlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = theme.dp(6);
        tlp.bottomMargin = theme.dp(8);
        addView(ts, tlp);

        // Scrollable Tab Body beneath sticky header + tabs
        tabScroll = new ScrollView(ctx);
        tabScroll.setVerticalScrollBarEnabled(true);
        tabContent = new LinearLayout(ctx);
        tabContent.setOrientation(VERTICAL);
        tabScroll.addView(tabContent, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(tabScroll, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    public void setExpandedState(boolean expanded) {
        this.sheetExpanded = expanded;
        renderExpandBtn();
    }

    private void renderExpandBtn() {
        expandBtnHolder.removeAllViews();
        expandBtnHolder.addView(theme.iconButton(
            getContext(),
            sheetExpanded ? "arrow_down" : "arrow_up",
            sheetExpanded ? "v" : "^",
            28,
            sheetExpanded ? theme.accentTonalBg : theme.bgSurfaceAlt,
            sheetExpanded ? theme.accentTonalText : theme.textPrimary,
            theme.border,
            new OnClickListener() {
                @Override public void onClick(View v) {
                    if (listener != null) listener.onToggleExpandInspector();
                }
            }
        ));
    }

    public void bindKey(LayoutSpec spec, KeySpec key, int row, int col, String layer) {
        this.parentSpec = spec;
        this.currentKey = key;
        this.curRow = row;
        this.curCol = col;
        this.activeLayer = layer != null ? layer : KeyboardCanvasView.LAYER_BASE;
        renderInspector();
    }

    private void setHeaderActionsEnabled(boolean enabled) {
        float a = enabled ? 1f : 0.45f;
        for (View v : new View[] {prevKeyBtn, nextKeyBtn, moveKeyBtn, dupKeyBtn, delKeyBtn}) {
            if (v != null) {
                v.setEnabled(enabled);
                v.setAlpha(a);
            }
        }
    }

    private void renderHeaderTile() {
        if (currentKey == null) return;
        Context ctx = getContext();
        headerKeyTile.removeAllViews();
        if (currentKey.spacer) {
            headerKeyTile.setBackground(theme.roundRect(theme.bgPage, 8f, theme.accent, 1.2f));
        } else {
            String role = "ENTER".equals(currentKey.special) ? "action"
                : ("SPACE".equals(currentKey.special) ? "space"
                : (currentKey.special != null ? "dark" : "char"));
            theme.styleKeycap(headerKeyTile, role, true, false, 8f);
        }
        String iconKey = theme.resolveKeyIconKey(currentKey);
        Drawable d = iconKey != null ? theme.nativeIcon(ctx, iconKey, theme.textPrimary) : null;
        if (d != null && !"SPACE".equals(currentKey.special)) {
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageDrawable(d);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(theme.dp(17), theme.dp(17));
            lp.gravity = Gravity.CENTER;
            headerKeyTile.addView(iv, lp);
        } else {
            String t = currentKey.spacer ? "gap" : resolveHeaderPreviewText();
            TextView tv = theme.label(ctx, t, t.length() > 3 ? 9.5f : 13.5f, true, theme.textPrimary);
            Typeface specTf = StudioFontManager.resolveTypeface(ctx, parentSpec);
            float specFontScale = parentSpec != null ? StudioFontManager.clampScale(parentSpec.fontScale) : 1.0f;
            float specBaselineOffset = parentSpec != null ? StudioFontManager.clampBaselineOffset(parentSpec.fontBaselineOffset) : 0.0f;
            if (specTf != null || Math.abs(specFontScale - 1.0f) > 0.005f || Math.abs(specBaselineOffset) > 0.1f) {
                StudioFontManager.applyToTextView(tv, specTf, true, specFontScale, specBaselineOffset);
            }
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.CENTER;
            headerKeyTile.addView(tv, lp);
        }
    }

    private void renderInspector() {
        if (currentKey == null) {
            isBinding = true;
            try {
                headerTitle.setText("No key selected");
                headerKeyTile.removeAllViews();
                headerKeyTile.setBackground(theme.roundRect(theme.bgSurfaceAlt, 8f, theme.border, 0.7f));
                tabStrip.removeAllViews();
                tabContent.removeAllViews();
                tabContent.addView(theme.label(getContext(), "Select a key on the canvas to inspect or edit it.", 12.5f, false, theme.textSecondary));
                setHeaderActionsEnabled(false);
            } finally {
                isBinding = false;
            }
            return;
        }
        isBinding = true;
        try {
            setHeaderActionsEnabled(true);
            String desc;
            if (currentKey.spacer) desc = "Spacer";
            else if (currentKey.special != null) desc = currentKey.special;
            else desc = currentKey.charVal != null && !currentKey.charVal.isEmpty() ? ("'" + currentKey.charVal + "'") : "(empty)";
            headerTitle.setText("R" + (curRow + 1) + ":C" + (curCol + 1) + " • " + desc);
            renderHeaderTile();
            renderTabs();
            tabContent.removeAllViews();
            if (activeTab == 0) renderBasicTab();
            else if (activeTab == 1) renderLayersTab();
            else if (activeTab == 2) renderPopupsAndGesturesTab();
            else renderDynamicTab();
        } finally {
            isBinding = false;
        }
    }

    private void renderTabs() {
        Context ctx = getContext();
        tabStrip.removeAllViews();
        LinearLayout track = theme.segmentedTrack(ctx);
        int popCount = (currentKey.popup != null ? currentKey.popup.size() : 0) + (currentKey.gestures != null ? currentKey.gestures.size() : 0);
        int stCount = (currentKey.states != null ? currentKey.states.size() : 0)
            + (hasShiftOverrides() ? 1 : 0)
            + (hasCapsOverrides() ? 1 : 0)
            + (hasAltOverrides() ? 1 : 0)
            + (currentKey.uppercasePopup != null ? 1 : 0)
            + (currentKey.multiTouch != null ? 1 : 0);
        final List<StudioDynamicBuilder.RuleRef> globalRefs =
            StudioDynamicBuilder.findGlobalRulesTargetingKey(parentSpec, currentKey, curRow, curCol);
        int dynCount = parseInlineDynamicEntries(currentKey.dynamicSpec).size()
            + globalRefs.size()
            + (currentKey.modeToggle != null && !currentKey.modeToggle.isEmpty() ? 1 : 0);
        String[] tabs = {"General", "States", "Popups", "Dynamic"};
        boolean[] dots = {false, stCount > 0, popCount > 0, dynCount > 0};
        int[] dotCols = {0, theme.accent, theme.accent, theme.okText};
        for (int i = 0; i < tabs.length; i++) {
            final int ti = i;
            LinearLayout pill = theme.segmentedDotTab(ctx, tabs[i], activeTab == i, dots[i], dotCols[i], new OnClickListener() {
                @Override public void onClick(View v) {
                    activeTab = ti;
                    renderInspector();
                }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < tabs.length - 1) lp.rightMargin = theme.dp(2);
            track.addView(pill, lp);
        }
        tabStrip.addView(track);
    }

    private boolean isShiftLayer() {
        return KeyboardCanvasView.LAYER_SHIFT.equals(activeLayer);
    }

    private boolean isCapsLayer() {
        return KeyboardCanvasView.LAYER_CAPS.equals(activeLayer);
    }

    private boolean isAltLayer() {
        return KeyboardCanvasView.LAYER_ALT.equals(activeLayer);
    }

    private boolean hasShiftOverrides() {
        if (currentKey == null) return false;
        return (currentKey.shiftChar != null && !currentKey.shiftChar.isEmpty())
            || (currentKey.shiftLabel != null && !currentKey.shiftLabel.isEmpty())
            || (currentKey.shiftKeycode != null && !currentKey.shiftKeycode.isEmpty())
            || (currentKey.shiftIntention != null && !currentKey.shiftIntention.isEmpty())
            || currentKey.shiftPopup != null
            || currentKey.shiftPopupLabels != null;
    }

    private boolean hasCapsOverrides() {
        if (currentKey == null) return false;
        return (currentKey.capsChar != null && !currentKey.capsChar.isEmpty())
            || (currentKey.capsLabel != null && !currentKey.capsLabel.isEmpty())
            || (currentKey.capsKeycode != null && !currentKey.capsKeycode.isEmpty())
            || (currentKey.capsIntention != null && !currentKey.capsIntention.isEmpty())
            || currentKey.capsPopup != null
            || currentKey.capsPopupLabels != null;
    }

    private boolean hasAltOverrides() {
        if (currentKey == null) return false;
        if (currentKey.altChar != null && !currentKey.altChar.isEmpty()) return true;
        StateLayerSpec alt = currentKey.states.get("ALT");
        return alt != null && !isStateLayerEmpty(alt);
    }

    private static boolean isStateLayerEmpty(StateLayerSpec sl) {
        if (sl == null) return true;
        return (sl.charVal == null || sl.charVal.isEmpty())
            && (sl.label == null || sl.label.isEmpty())
            && (sl.keycode == null || sl.keycode.isEmpty())
            && (sl.intention == null || sl.intention.isEmpty())
            && (sl.popup == null)
            && (sl.popupLabels == null)
            && (sl.popupKeycode == null || sl.popupKeycode.isEmpty())
            && (sl.popupIntention == null);
    }

    private StateLayerSpec getOrCreateAltState() {
        StateLayerSpec alt = currentKey.states.get("ALT");
        if (alt == null) {
            alt = new StateLayerSpec();
            currentKey.states.put("ALT", alt);
        }
        return alt;
    }

    private void cleanupAltStateIfEmpty() {
        if (currentKey == null) return;
        StateLayerSpec alt = currentKey.states.get("ALT");
        if (alt != null && isStateLayerEmpty(alt)) {
            currentKey.states.remove("ALT");
        }
    }

    private String resolveHeaderPreviewText() {
        if (currentKey == null) return "";
        if (isShiftLayer()) {
            if (currentKey.shiftLabel != null && !currentKey.shiftLabel.isEmpty()) return currentKey.shiftLabel;
            if (currentKey.shiftChar != null && !currentKey.shiftChar.isEmpty()) return currentKey.shiftChar;
            return currentKey.previewLabel(true);
        }
        if (isCapsLayer()) {
            if (currentKey.capsLabel != null && !currentKey.capsLabel.isEmpty()) return currentKey.capsLabel;
            if (currentKey.capsChar != null && !currentKey.capsChar.isEmpty()) return currentKey.capsChar;
            return currentKey.previewLabel(true);
        }
        if (isAltLayer()) {
            StateLayerSpec alt = currentKey.states.get("ALT");
            if (alt != null && alt.label != null && !alt.label.isEmpty()) return alt.label;
            if (currentKey.altChar != null && !currentKey.altChar.isEmpty()) return currentKey.altChar;
            if (alt != null && alt.charVal != null && !alt.charVal.isEmpty()) return alt.charVal;
            return currentKey.previewLabel(false);
        }
        return currentKey.previewLabel(false);
    }

    private View buildLayerBanner(String text, String resetLabel, final Runnable onReset) {
        Context ctx = getContext();
        LinearLayout banner = new LinearLayout(ctx);
        banner.setOrientation(HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setBackground(theme.roundRect(theme.accentTonalBg, 10f, theme.accent, 0.8f));
        banner.setPadding(theme.dp(10), theme.dp(6), theme.dp(8), theme.dp(6));
        TextView msg = theme.label(ctx, text, 11.5f, true, theme.accentTonalText);
        msg.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        banner.addView(msg);
        if (resetLabel != null && onReset != null) {
            TextView rst = theme.actionChip(ctx, "close", resetLabel, false, new OnClickListener() {
                @Override public void onClick(View v) {
                    if (isBinding || currentKey == null) return;
                    onReset.run();
                }
            });
            rst.setTextSize(10.5f);
            rst.setPadding(theme.dp(8), theme.dp(4), theme.dp(8), theme.dp(4));
            LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.leftMargin = theme.dp(6);
            banner.addView(rst, rlp);
        }
        LayoutParams blp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.bottomMargin = theme.dp(8);
        banner.setLayoutParams(blp);
        return banner;
    }

    private void resetShiftOverrides() {
        currentKey.shiftChar = null;
        currentKey.shiftLabel = null;
        currentKey.shiftKeycode = null;
        currentKey.shiftIntention = null;
        currentKey.shiftPopup = null;
        currentKey.shiftPopupLabels = null;
        notifyChange("Reset SHIFT overrides");
        renderInspector();
    }

    private void resetCapsOverrides() {
        currentKey.capsChar = null;
        currentKey.capsLabel = null;
        currentKey.capsKeycode = null;
        currentKey.capsIntention = null;
        currentKey.capsPopup = null;
        currentKey.capsPopupLabels = null;
        notifyChange("Reset CAPS overrides");
        renderInspector();
    }

    private void resetAltOverrides() {
        currentKey.altChar = null;
        currentKey.states.remove("ALT");
        notifyChange("Reset ALT overrides");
        renderInspector();
    }

    private void renderBasicTab() {
        Context ctx = getContext();

        if (isShiftLayer()) {
            tabContent.addView(buildLayerBanner(
                "Editing SHIFT layer (blank fields inherit from BASE)",
                "Reset SHIFT Overrides",
                new Runnable() { @Override public void run() { resetShiftOverrides(); } }
            ));
            if (currentKey.spacer) {
                tabContent.addView(theme.label(ctx, "Spacer key has no SHIFT output overrides.", 12f, false, theme.textSecondary));
                return;
            }
            LinearLayout topPair = new LinearLayout(ctx);
            topPair.setOrientation(HORIZONTAL);
            LinearLayout col1 = new LinearLayout(ctx);
            col1.setOrientation(VERTICAL);
            String baseChHint = nonEmpty(currentKey.charVal, "inherit");
            final EditText shCharEt = addLabeledInputWithHint(col1, theme.fieldLabel("SHIFT Output", "shift_char"),
                "Base: " + baseChHint, nonEmpty(currentKey.shiftChar, ""), new StrSetter() {
                    @Override public void set(String v) {
                        currentKey.shiftChar = emptyToNull(v);
                        notifyChange("Edit shift_char");
                    }
                });
            LayoutParams c1lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            c1lp.rightMargin = theme.dp(6);
            topPair.addView(col1, c1lp);

            LinearLayout col2 = new LinearLayout(ctx);
            col2.setOrientation(VERTICAL);
            String baseLblHint = nonEmpty(currentKey.label, baseChHint);
            addLabeledInputWithHint(col2, theme.fieldLabel("SHIFT Label", "shift_label"),
                "Base: " + baseLblHint, nonEmpty(currentKey.shiftLabel, ""), new StrSetter() {
                    @Override public void set(String v) {
                        currentKey.shiftLabel = emptyToNull(v);
                        notifyChange("Edit shift_label");
                    }
                });
            topPair.addView(col2, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabContent.addView(topPair);

            LinearLayout kcPair = new LinearLayout(ctx);
            kcPair.setOrientation(HORIZONTAL);
            LinearLayout kCol1 = new LinearLayout(ctx);
            kCol1.setOrientation(VERTICAL);
            addLabeledInputWithHint(kCol1, theme.fieldLabel("SHIFT Keycode", "shift_keycode"),
                "Base: " + nonEmpty(currentKey.keycode, "auto"), nonEmpty(currentKey.shiftKeycode, ""), new StrSetter() {
                    @Override public void set(String v) {
                        currentKey.shiftKeycode = emptyToNull(v);
                        notifyChange("Edit shift_keycode");
                    }
                });
            LayoutParams k1lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            k1lp.rightMargin = theme.dp(6);
            kcPair.addView(kCol1, k1lp);

            LinearLayout kCol2 = new LinearLayout(ctx);
            kCol2.setOrientation(VERTICAL);
            addLabeledInputWithHint(kCol2, theme.fieldLabel("SHIFT Intention", "shift_intention"),
                "Base: " + nonEmpty(currentKey.intention, "auto"), nonEmpty(currentKey.shiftIntention, ""), new StrSetter() {
                    @Override public void set(String v) {
                        currentKey.shiftIntention = emptyToNull(v);
                        notifyChange("Edit shift_intention");
                    }
                });
            kcPair.addView(kCol2, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabContent.addView(kcPair);

            LinearLayout symRow = new LinearLayout(ctx);
            symRow.setOrientation(HORIZONTAL);
            symRow.setPadding(0, theme.dp(6), 0, theme.dp(4));
            symRow.addView(theme.actionChip(ctx, "add", "Insert Symbol / Diacritic (\u25cc)...", false, new OnClickListener() {
                @Override public void onClick(View v) { showSymbolPickerDialog(shCharEt); }
            }));
            tabContent.addView(symRow);
            return;
        }

        if (isCapsLayer()) {
            tabContent.addView(buildLayerBanner(
                "Editing CAPS layer (blank fields inherit from SHIFT/BASE)",
                "Reset CAPS Overrides",
                new Runnable() { @Override public void run() { resetCapsOverrides(); } }
            ));
            if (currentKey.spacer) {
                tabContent.addView(theme.label(ctx, "Spacer key has no CAPS output overrides.", 12f, false, theme.textSecondary));
                return;
            }
            LinearLayout topPair = new LinearLayout(ctx);
            topPair.setOrientation(HORIZONTAL);
            LinearLayout col1 = new LinearLayout(ctx);
            col1.setOrientation(VERTICAL);
            String shChHint = nonEmpty(currentKey.shiftChar, nonEmpty(currentKey.charVal, "inherit"));
            final EditText cpCharEt = addLabeledInputWithHint(col1, theme.fieldLabel("CAPS Output", "caps_char"),
                "Fallback: " + shChHint, nonEmpty(currentKey.capsChar, ""), new StrSetter() {
                    @Override public void set(String v) {
                        currentKey.capsChar = emptyToNull(v);
                        notifyChange("Edit caps_char");
                    }
                });
            LayoutParams c1lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            c1lp.rightMargin = theme.dp(6);
            topPair.addView(col1, c1lp);

            LinearLayout col2 = new LinearLayout(ctx);
            col2.setOrientation(VERTICAL);
            String shLblHint = nonEmpty(currentKey.shiftLabel, nonEmpty(currentKey.label, shChHint));
            addLabeledInputWithHint(col2, theme.fieldLabel("CAPS Label", "caps_label"),
                "Fallback: " + shLblHint, nonEmpty(currentKey.capsLabel, ""), new StrSetter() {
                    @Override public void set(String v) {
                        currentKey.capsLabel = emptyToNull(v);
                        notifyChange("Edit caps_label");
                    }
                });
            topPair.addView(col2, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabContent.addView(topPair);

            LinearLayout kcPair = new LinearLayout(ctx);
            kcPair.setOrientation(HORIZONTAL);
            LinearLayout kCol1 = new LinearLayout(ctx);
            kCol1.setOrientation(VERTICAL);
            addLabeledInputWithHint(kCol1, theme.fieldLabel("CAPS Keycode", "caps_keycode"),
                "Fallback: " + nonEmpty(currentKey.shiftKeycode, nonEmpty(currentKey.keycode, "auto")),
                nonEmpty(currentKey.capsKeycode, ""), new StrSetter() {
                    @Override public void set(String v) {
                        currentKey.capsKeycode = emptyToNull(v);
                        notifyChange("Edit caps_keycode");
                    }
                });
            LayoutParams k1lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            k1lp.rightMargin = theme.dp(6);
            kcPair.addView(kCol1, k1lp);

            LinearLayout kCol2 = new LinearLayout(ctx);
            kCol2.setOrientation(VERTICAL);
            addLabeledInputWithHint(kCol2, theme.fieldLabel("CAPS Intention", "caps_intention"),
                "Fallback: " + nonEmpty(currentKey.shiftIntention, nonEmpty(currentKey.intention, "auto")),
                nonEmpty(currentKey.capsIntention, ""), new StrSetter() {
                    @Override public void set(String v) {
                        currentKey.capsIntention = emptyToNull(v);
                        notifyChange("Edit caps_intention");
                    }
                });
            kcPair.addView(kCol2, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabContent.addView(kcPair);

            LinearLayout symRow = new LinearLayout(ctx);
            symRow.setOrientation(HORIZONTAL);
            symRow.setPadding(0, theme.dp(6), 0, theme.dp(4));
            symRow.addView(theme.actionChip(ctx, "add", "Insert Symbol / Diacritic (\u25cc)...", false, new OnClickListener() {
                @Override public void onClick(View v) { showSymbolPickerDialog(cpCharEt); }
            }));
            tabContent.addView(symRow);
            return;
        }

        if (isAltLayer()) {
            tabContent.addView(buildLayerBanner(
                "Editing ALT layer",
                "Reset ALT Overrides",
                new Runnable() { @Override public void run() { resetAltOverrides(); } }
            ));
            if (currentKey.spacer) {
                tabContent.addView(theme.label(ctx, "Spacer key has no ALT output overrides.", 12f, false, theme.textSecondary));
                return;
            }
            StateLayerSpec altSt = currentKey.states.get("ALT");
            LinearLayout topPair = new LinearLayout(ctx);
            topPair.setOrientation(HORIZONTAL);
            LinearLayout col1 = new LinearLayout(ctx);
            col1.setOrientation(VERTICAL);
            final EditText altCharEt = addLabeledInputWithHint(col1, theme.fieldLabel("ALT Output", "alt_char"),
                "e.g. symbol or glyph", nonEmpty(currentKey.altChar, ""), new StrSetter() {
                    @Override public void set(String v) {
                        currentKey.altChar = emptyToNull(v);
                        notifyChange("Edit alt_char");
                    }
                });
            LayoutParams c1lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            c1lp.rightMargin = theme.dp(6);
            topPair.addView(col1, c1lp);

            LinearLayout col2 = new LinearLayout(ctx);
            col2.setOrientation(VERTICAL);
            addLabeledInputWithHint(col2, theme.fieldLabel("ALT Label", "states.ALT.label"),
                "Optional label", altSt != null ? nonEmpty(altSt.label, "") : "", new StrSetter() {
                    @Override public void set(String v) {
                        String val = emptyToNull(v);
                        if (val != null) getOrCreateAltState().label = val;
                        else {
                            StateLayerSpec s = currentKey.states.get("ALT");
                            if (s != null) { s.label = null; cleanupAltStateIfEmpty(); }
                        }
                        notifyChange("Edit states.ALT.label");
                    }
                });
            topPair.addView(col2, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabContent.addView(topPair);

            LinearLayout kcPair = new LinearLayout(ctx);
            kcPair.setOrientation(HORIZONTAL);
            LinearLayout kCol1 = new LinearLayout(ctx);
            kCol1.setOrientation(VERTICAL);
            addLabeledInputWithHint(kCol1, theme.fieldLabel("ALT Keycode", "states.ALT.keycode"),
                "Optional keycode", altSt != null ? nonEmpty(altSt.keycode, "") : "", new StrSetter() {
                    @Override public void set(String v) {
                        String val = emptyToNull(v);
                        if (val != null) getOrCreateAltState().keycode = val;
                        else {
                            StateLayerSpec s = currentKey.states.get("ALT");
                            if (s != null) { s.keycode = null; cleanupAltStateIfEmpty(); }
                        }
                        notifyChange("Edit states.ALT.keycode");
                    }
                });
            LayoutParams k1lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            k1lp.rightMargin = theme.dp(6);
            kcPair.addView(kCol1, k1lp);

            LinearLayout kCol2 = new LinearLayout(ctx);
            kCol2.setOrientation(VERTICAL);
            addLabeledInputWithHint(kCol2, theme.fieldLabel("ALT Intention", "states.ALT.intention"),
                "COMMIT / DECODE", altSt != null ? nonEmpty(altSt.intention, "") : "", new StrSetter() {
                    @Override public void set(String v) {
                        String val = emptyToNull(v);
                        if (val != null) getOrCreateAltState().intention = val;
                        else {
                            StateLayerSpec s = currentKey.states.get("ALT");
                            if (s != null) { s.intention = null; cleanupAltStateIfEmpty(); }
                        }
                        notifyChange("Edit states.ALT.intention");
                    }
                });
            kcPair.addView(kCol2, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabContent.addView(kcPair);

            LinearLayout symRow = new LinearLayout(ctx);
            symRow.setOrientation(HORIZONTAL);
            symRow.setPadding(0, theme.dp(6), 0, theme.dp(4));
            symRow.addView(theme.actionChip(ctx, "add", "Insert Symbol / Diacritic (\u25cc)...", false, new OnClickListener() {
                @Override public void onClick(View v) { showSymbolPickerDialog(altCharEt); }
            }));
            tabContent.addView(symRow);
            return;
        }

        // 1. Type & Special Selector Row
        LinearLayout roleRow = new LinearLayout(ctx);
        roleRow.setOrientation(HORIZONTAL);
        roleRow.setGravity(Gravity.CENTER_VERTICAL);
        roleRow.setPadding(0, 0, 0, theme.dp(6));

        boolean isSpecial = currentKey.special != null && !currentKey.special.isEmpty();
        boolean isChar = !currentKey.spacer && !isSpecial;
        TextView charChip = theme.pillButton(ctx, "Character", isChar);
        charChip.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (isBinding || currentKey == null) return;
                if (currentKey.spacer || currentKey.special != null) {
                    currentKey.spacer = false;
                    currentKey.special = null;
                    if (currentKey.charVal == null) currentKey.charVal = "a";
                    notifyChange("Switch to Character key");
                    renderInspector();
                }
            }
        });
        LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = theme.dp(5);
        roleRow.addView(charChip, clp);

        TextView spChip = theme.actionChip(ctx, "settings", isSpecial ? currentKey.special : "Special...", isSpecial, new OnClickListener() {
            @Override public void onClick(View v) { showSpecialPicker(); }
        });
        roleRow.addView(spChip, clp);

        TextView spaceChip = theme.pillButton(ctx, "Spacer", currentKey.spacer);
        spaceChip.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (isBinding || currentKey == null) return;
                currentKey.spacer = !currentKey.spacer;
                if (currentKey.spacer) {
                    currentKey.special = null;
                    currentKey.charVal = "";
                }
                notifyChange("Toggle spacer");
                renderInspector();
            }
        });
        roleRow.addView(spaceChip);
        tabContent.addView(roleRow);

        if (currentKey.spacer) {
            addLabeledInput(tabContent, theme.fieldLabel("Spacer Width", "weight"), currentKey.weight != null ? String.valueOf(currentKey.weight) : "", new StrSetter() {
                @Override public void set(String v) { applyWeightStr(v); }
            });
            return;
        }

        // 2. Primary Value, Display Label & Weight
        LinearLayout topPair = new LinearLayout(ctx);
        topPair.setOrientation(HORIZONTAL);
        LinearLayout col1 = new LinearLayout(ctx);
        col1.setOrientation(VERTICAL);
        final EditText charEt = addLabeledInput(col1, theme.fieldLabel("Output Character", "char"), currentKey.charVal != null ? currentKey.charVal : "", new StrSetter() {
            @Override public void set(String v) {
                currentKey.charVal = v;
                notifyChange("Edit char");
            }
        });
        LayoutParams c1lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        c1lp.rightMargin = theme.dp(6);
        topPair.addView(col1, c1lp);

        LinearLayout col2 = new LinearLayout(ctx);
        col2.setOrientation(VERTICAL);
        boolean isSpaceKey = "SPACE".equals(currentKey.special);
        addLabeledInput(
            col2,
            theme.fieldLabel(isSpaceKey ? "Spacebar Text (Lang)" : "Display Label", "label"),
            currentKey.label != null ? currentKey.label : "",
            new StrSetter() {
                @Override public void set(String v) {
                    currentKey.label = emptyToNull(v);
                    notifyChange(isSpaceKey ? "Edit spacebar label" : "Edit label");
                }
            }
        );
        LayoutParams c2lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        c2lp.rightMargin = theme.dp(6);
        topPair.addView(col2, c2lp);

        LinearLayout col3 = new LinearLayout(ctx);
        col3.setOrientation(VERTICAL);
        addLabeledInput(col3, theme.fieldLabel("Key Width", "weight"), currentKey.weight != null ? String.valueOf(currentKey.weight) : "", new StrSetter() {
            @Override public void set(String v) { applyWeightStr(v); }
        });
        topPair.addView(col3, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f));
        tabContent.addView(topPair);

        // Single clean symbol / diacritic picker button instead of dumping 25 chips
        LinearLayout symRow = new LinearLayout(ctx);
        symRow.setOrientation(HORIZONTAL);
        symRow.setPadding(0, theme.dp(4), 0, theme.dp(6));
        symRow.addView(theme.actionChip(ctx, "add", "Insert Symbol / Diacritic (\u25cc)...", false, new OnClickListener() {
            @Override public void onClick(View v) { showSymbolPickerDialog(charEt); }
        }));
        tabContent.addView(symRow);

        // 3. Collapsible Advanced Action, Icon, Data, ExtraFields
        LinearLayout advBody = new LinearLayout(ctx);
        advBody.setOrientation(VERTICAL);

        LinearLayout kcRow = new LinearLayout(ctx);
        kcRow.setOrientation(HORIZONTAL);
        kcRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView kcBtn = theme.pillButton(ctx, "Keycode: " + nonEmpty(currentKey.keycode, "auto"), currentKey.keycode != null);
        kcBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { showKeycodePicker(); }
        });
        TextView intBtn = theme.pillButton(ctx, "Intention: " + nonEmpty(currentKey.intention, "auto"), currentKey.intention != null);
        intBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { showIntentionPicker(); }
        });
        TextView icoBtn = theme.actionChip(ctx, !nonEmpty(currentKey.icon, "").isEmpty() ? currentKey.icon : "palette",
            currentKey.icon != null && !currentKey.icon.isEmpty() ? "Icon: custom" : "Icon: auto",
            currentKey.icon != null && !currentKey.icon.isEmpty(),
            new OnClickListener() {
                @Override public void onClick(View v) { showIconPicker(); }
            });
        LayoutParams plp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.rightMargin = theme.dp(6);
        kcRow.addView(kcBtn, plp);
        kcRow.addView(intBtn, plp);
        kcRow.addView(icoBtn);
        advBody.addView(kcRow);

        LayoutParams dtlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dtlp.topMargin = theme.dp(6);
        LinearLayout dataBox = new LinearLayout(ctx);
        dataBox.setOrientation(VERTICAL);
        addLabeledInput(dataBox, theme.fieldLabel("Action Data", "data"),
            currentKey.data != null ? currentKey.data : "", new StrSetter() {
                @Override public void set(String v) {
                    currentKey.data = emptyToNull(v);
                    notifyChange("Edit action data");
                }
            });
        TextView stBtn = theme.pillButton(ctx, "Studio Shortcut: " + nonEmpty(currentKey.studioAction, "none"), currentKey.studioAction != null);
        stBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { showStudioActionPicker(); }
        });
        LayoutParams stlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = theme.dp(4);
        dataBox.addView(stBtn, stlp);

        dataBox.addView(theme.divider(ctx));
        dataBox.addView(theme.label(ctx, theme.fieldLabel("Additional Key Options", "extraFields"), 12f, true, theme.accent));

        LinearLayout mtRow = new LinearLayout(ctx);
        mtRow.setOrientation(HORIZONTAL);
        mtRow.setGravity(Gravity.CENTER_VERTICAL);
        mtRow.setPadding(0, theme.dp(4), 0, theme.dp(4));
        mtRow.addView(theme.label(ctx, "Multi-Touch: ", 12f, false, theme.textSecondary));
        String mtCur = currentKey.multiTouch == null ? "auto" : (currentKey.multiTouch ? "true" : "false");
        for (final String opt : new String[] {"auto", "true", "false"}) {
            TextView ch = theme.pillButton(ctx, opt, mtCur.equals(opt));
            ch.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (isBinding || currentKey == null) return;
                    if ("auto".equals(opt)) currentKey.multiTouch = null;
                    else currentKey.multiTouch = Boolean.valueOf("true".equals(opt));
                    notifyChange("Edit multi_touch");
                    renderInspector();
                }
            });
            mtRow.addView(ch, plp);
        }
        dataBox.addView(mtRow);

        LinearLayout exPair = new LinearLayout(ctx);
        exPair.setOrientation(HORIZONTAL);
        LinearLayout ex1 = new LinearLayout(ctx);
        ex1.setOrientation(VERTICAL);
        Object alRaw = currentKey.extraFields.get("alpha");
        addLabeledInput(ex1, theme.fieldLabel("Transparency (0–255)", "alpha"), alRaw != null ? String.valueOf(alRaw) : "", new StrSetter() {
            @Override public void set(String v) {
                String t = v != null ? v.trim() : "";
                if (t.isEmpty()) currentKey.extraFields.remove("alpha");
                else {
                    try {
                        currentKey.extraFields.put("alpha", Math.max(0, Math.min(255, Integer.parseInt(t))));
                    } catch (NumberFormatException ignored) {}
                }
                notifyChange("Edit key alpha");
            }
        });
        LayoutParams ex1lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.4f);
        ex1lp.rightMargin = theme.dp(6);
        exPair.addView(ex1, ex1lp);

        LinearLayout ex2 = new LinearLayout(ctx);
        ex2.setOrientation(VERTICAL);
        Object kidRaw = currentKey.extraFields.get("key_id");
        addLabeledInput(ex2, theme.fieldLabel("Custom Resource ID", "key_id"), kidRaw != null ? String.valueOf(kidRaw) : "", new StrSetter() {
            @Override public void set(String v) {
                String t = v != null ? v.trim() : "";
                if (t.isEmpty()) currentKey.extraFields.remove("key_id");
                else currentKey.extraFields.put("key_id", t);
                notifyChange("Edit custom key_id");
            }
        });
        exPair.addView(ex2, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.6f));
        dataBox.addView(exPair);

        Object tipRaw = currentKey.extraFields.get("tooltip");
        addLabeledInput(dataBox, theme.fieldLabel("Accessibility Label", "tooltip"), tipRaw != null ? String.valueOf(tipRaw) : "", new StrSetter() {
            @Override public void set(String v) {
                String t = v != null ? v.trim() : "";
                if (t.isEmpty()) currentKey.extraFields.remove("tooltip");
                else currentKey.extraFields.put("tooltip", t);
                notifyChange("Edit tooltip");
            }
        });

        advBody.addView(dataBox, dtlp);
        boolean hasAdv = currentKey.keycode != null || currentKey.intention != null || currentKey.data != null
            || currentKey.icon != null || currentKey.studioAction != null
            || currentKey.multiTouch != null || !currentKey.extraFields.isEmpty();
        tabContent.addView(theme.collapsibleCard(ctx, "Action, Data, Icon & Advanced",
            hasAdv ? "Customized attributes present" : "Keycode, Data, Icon, Multi-Touch, Alpha",
            hasAdv, advBody));
    }

    private void renderLayersTab() {
        Context ctx = getContext();

        // 1. Inheritance flags
        tabContent.addView(theme.sectionTitle(ctx, "Inheritance Flags"));
        LinearLayout upRow = new LinearLayout(ctx);
        upRow.setOrientation(HORIZONTAL);
        upRow.setGravity(Gravity.CENTER_VERTICAL);
        upRow.setPadding(0, theme.dp(4), 0, theme.dp(6));
        upRow.addView(theme.label(ctx, theme.fieldLabel("Uppercase Popups", "uppercase_popup") + ": ", 12f, true, theme.textSecondary));
        final String curUp = currentKey.uppercasePopup == null ? "inherit" : (currentKey.uppercasePopup ? "on" : "off");
        String[][] upOpts = {{"inherit", "Inherit"}, {"on", "On"}, {"off", "Off"}};
        for (final String[] opt : upOpts) {
            TextView p = theme.pillButton(ctx, opt[1], curUp.equals(opt[0]));
            p.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (isBinding || currentKey == null) return;
                    if ("inherit".equals(opt[0])) currentKey.uppercasePopup = null;
                    else currentKey.uppercasePopup = "on".equals(opt[0]);
                    notifyChange("Set uppercase_popup=" + opt[0]);
                    renderInspector();
                }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = theme.dp(5);
            upRow.addView(p, lp);
        }
        tabContent.addView(upRow);

        LinearLayout mtRow = new LinearLayout(ctx);
        mtRow.setOrientation(HORIZONTAL);
        mtRow.setGravity(Gravity.CENTER_VERTICAL);
        mtRow.setPadding(0, theme.dp(2), 0, theme.dp(8));
        mtRow.addView(theme.label(ctx, theme.fieldLabel("Multi-Touch", "multi_touch") + ": ", 12f, true, theme.textSecondary));
        final String curMt = currentKey.multiTouch == null ? "inherit" : (currentKey.multiTouch ? "on" : "off");
        for (final String[] opt : upOpts) {
            TextView p = theme.pillButton(ctx, opt[1], curMt.equals(opt[0]));
            p.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (isBinding || currentKey == null) return;
                    if ("inherit".equals(opt[0])) currentKey.multiTouch = null;
                    else currentKey.multiTouch = "on".equals(opt[0]);
                    notifyChange("Set multi_touch=" + opt[0]);
                    renderInspector();
                }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = theme.dp(5);
            mtRow.addView(p, lp);
        }
        tabContent.addView(mtRow);

        // 2. Compact override status summary chips
        tabContent.addView(theme.divider(ctx));
        tabContent.addView(theme.sectionTitle(ctx, "Layer Override Status"));
        HorizontalScrollView statusScroll = new HorizontalScrollView(ctx);
        statusScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout statusStrip = new LinearLayout(ctx);
        statusStrip.setOrientation(HORIZONTAL);
        statusStrip.setPadding(0, theme.dp(2), 0, theme.dp(4));
        String[][] layerStatuses = {
            {"SHIFT", hasShiftOverrides() ? "SHIFT: Custom" : "SHIFT: Inherit", hasShiftOverrides() ? "1" : "0"},
            {"CAPS", hasCapsOverrides() ? "CAPS: Custom" : "CAPS: Inherit", hasCapsOverrides() ? "1" : "0"},
            {"ALT", hasAltOverrides() ? "ALT: Custom" : "ALT: Inherit", hasAltOverrides() ? "1" : "0"}
        };
        for (final String[] st : layerStatuses) {
            final boolean hasOv = "1".equals(st[2]);
            TextView chip = theme.badge(ctx, st[1],
                hasOv ? theme.accentTonalBg : theme.bgSurfaceAlt,
                hasOv ? theme.accentTonalText : theme.textSecondary);
            chip.setTextSize(11f);
            chip.setPadding(theme.dp(10), theme.dp(5), theme.dp(10), theme.dp(5));
            chip.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    StudioUiTheme.showSnackbar(KeyInspectorSheet.this,
                        "Select the " + st[0] + " layer tab above the canvas to edit its overrides in General & Popups.");
                }
            });
            LayoutParams slp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.rightMargin = theme.dp(6);
            statusStrip.addView(chip, slp);
        }
        statusScroll.addView(statusStrip);
        tabContent.addView(statusScroll);
        tabContent.addView(theme.label(ctx,
            "Switch the top layer tabs (BASE / SHIFT / CAPS / ALT) to edit outputs, labels, and popups directly in General & Popups.",
            11.5f, false, theme.textSecondary));

        // 3. Custom state overrides (states.*)
        LinearLayout stHdr = new LinearLayout(ctx);
        stHdr.setOrientation(HORIZONTAL);
        stHdr.setGravity(Gravity.CENTER_VERTICAL);
        stHdr.setPadding(0, theme.dp(10), 0, theme.dp(4));
        TextView stTitle = theme.sectionTitle(ctx, theme.fieldLabel("Custom State Overrides", "states.*") + " (" + currentKey.states.size() + ")");
        stTitle.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stHdr.addView(stTitle);
        stHdr.addView(theme.actionChip(ctx, "add", "Add / Edit", true, new OnClickListener() {
            @Override public void onClick(View v) { showAdvancedStateLayerPicker(); }
        }));
        tabContent.addView(stHdr);

        for (final Map.Entry<String, StateLayerSpec> en : currentKey.states.entrySet()) {
            StateLayerSpec sl = en.getValue();
            String summary = "char=" + nonEmpty(sl.charVal, "-")
                + (sl.label != null ? " lbl=" + sl.label : "")
                + (sl.keycode != null ? " kc=" + sl.keycode : "")
                + (sl.popup != null ? " pop=" + sl.popup.size() : "");
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(theme.roundRect(theme.bgSurfaceAlt, 8f, theme.border, 0.7f));
            row.setPadding(theme.dp(9), theme.dp(6), theme.dp(9), theme.dp(6));
            TextView tv = theme.label(ctx, en.getKey() + ": " + summary, 12f, false, theme.textPrimary);
            tv.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv);
            row.addView(theme.iconButton(ctx, "edit", "Edit", 26, theme.bgSurface, theme.textPrimary, theme.border, new OnClickListener() {
                @Override public void onClick(View v) { showEditStateLayerDialog(en.getKey()); }
            }));
            LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = theme.dp(4);
            tabContent.addView(row, rlp);
        }
    }

    private void renderPopupsAndGesturesTab() {
        final Context ctx = getContext();

        if (isShiftLayer()) {
            tabContent.addView(buildLayerBanner(
                "Editing SHIFT layer (blank fields inherit from BASE)",
                "Reset SHIFT Overrides",
                new Runnable() { @Override public void run() { resetShiftOverrides(); } }
            ));
        } else if (isCapsLayer()) {
            tabContent.addView(buildLayerBanner(
                "Editing CAPS layer (blank fields inherit from SHIFT/BASE)",
                "Reset CAPS Overrides",
                new Runnable() { @Override public void run() { resetCapsOverrides(); } }
            ));
        } else if (isAltLayer()) {
            tabContent.addView(buildLayerBanner(
                "Editing ALT layer",
                "Reset ALT Overrides",
                new Runnable() { @Override public void run() { resetAltOverrides(); } }
            ));
        }

        // Visual 5-Way Cross Flick + Center Tap + Long-Press Keypad
        LinearLayout flickCard = theme.card(ctx, 10);
        LayoutParams flp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.bottomMargin = theme.dp(8);

        LinearLayout fHdr = new LinearLayout(ctx);
        fHdr.setOrientation(HORIZONTAL);
        fHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView fTitle = theme.label(ctx, "5-Way Popup & Flick Pad", 13f, true, theme.textPrimary);
        fTitle.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        fHdr.addView(fTitle);
        fHdr.addView(theme.actionChip(ctx, "auto_awesome", "Quick Fill 5", false, new OnClickListener() {
            @Override public void onClick(View v) { showQuickFillFlickDialog(); }
        }));
        flickCard.addView(fHdr);

        LinearLayout crossWrap = new LinearLayout(ctx);
        crossWrap.setOrientation(VERTICAL);
        crossWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        crossWrap.setPadding(0, theme.dp(8), 0, theme.dp(6));
        LinearLayout rowTop = makeCrossRow(ctx);
        rowTop.addView(makeEmptyCrossSlot(ctx), new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        rowTop.addView(makeFlickArmTile(ctx, "\u2191 Up", "slide_up"), new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        rowTop.addView(makeLongPressTile(ctx), new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        LinearLayout rowMid = makeCrossRow(ctx);
        rowMid.addView(makeFlickArmTile(ctx, "\u2190 Left", "slide_left"), new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        rowMid.addView(makeFlickCenterTile(ctx), new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        rowMid.addView(makeFlickArmTile(ctx, "\u2192 Right", "slide_right"), new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        LinearLayout rowBot = makeCrossRow(ctx);
        rowBot.addView(makeEmptyCrossSlot(ctx), new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        rowBot.addView(makeFlickArmTile(ctx, "\u2193 Down", "slide_down"), new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        rowBot.addView(makeEmptyCrossSlot(ctx), new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        crossWrap.addView(rowTop);
        crossWrap.addView(rowMid);
        crossWrap.addView(rowBot);
        flickCard.addView(crossWrap);

        LinearLayout fTogRow = new LinearLayout(ctx);
        fTogRow.setOrientation(HORIZONTAL);
        fTogRow.setGravity(Gravity.CENTER_VERTICAL);
        fTogRow.setPadding(0, theme.dp(4), 0, theme.dp(2));
        TextView fTogLbl = theme.label(ctx, theme.fieldLabel("5-Way Flick Cross Popup", "flick_popup"), 12f, true, theme.textSecondary);
        fTogLbl.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        fTogRow.addView(fTogLbl);
        TextView fOff = theme.pillButton(ctx, "Off", !currentKey.flickPopup);
        fOff.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (isBinding || currentKey == null) return;
                currentKey.flickPopup = false;
                notifyChange("Disable 5-way flick popup");
                renderInspector();
            }
        });
        TextView fOn = theme.pillButton(ctx, "Cross Popup", currentKey.flickPopup);
        fOn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (isBinding || currentKey == null) return;
                currentKey.flickPopup = true;
                if (currentKey.popupTiming == null || currentKey.popupTiming.isEmpty()) {
                    currentKey.popupTiming = "ON_TOUCH";
                }
                if (currentKey.multiTouch == null) {
                    currentKey.multiTouch = Boolean.FALSE;
                }
                notifyChange("Enable 5-way flick cross popup");
                renderInspector();
            }
        });
        LayoutParams plp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = theme.dp(5);
        fTogRow.addView(fOff);
        fTogRow.addView(fOn, plp);
        flickCard.addView(fTogRow);

        flickCard.addView(theme.label(ctx, "Sensitivity:", 11.5f, true, theme.textSecondary));
        HorizontalScrollView sensScroll = new HorizontalScrollView(ctx);
        sensScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout sensStrip = new LinearLayout(ctx);
        sensStrip.setOrientation(HORIZONTAL);
        sensStrip.setPadding(0, theme.dp(3), 0, theme.dp(4));
        String curSens = currentKey.slideSensitivity != null ? currentKey.slideSensitivity : "";
        for (final String[] opt : new String[][] {{"", "Auto"}, {"NORMAL", "Normal"}, {"LESS", "Less"}, {"HIGH", "High"}, {"ABSOLUTE", "Strict"}, {"NO_SLIDE", "Off"}}) {
            TextView p = theme.pillButton(ctx, opt[1], curSens.equalsIgnoreCase(opt[0]));
            p.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (isBinding || currentKey == null) return;
                    currentKey.slideSensitivity = opt[0].isEmpty() ? null : opt[0];
                    notifyChange("Set slide_sensitivity");
                    renderInspector();
                }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            sensStrip.addView(p, lp);
        }
        sensScroll.addView(sensStrip);
        flickCard.addView(sensScroll);

        HorizontalScrollView ptScroll = new HorizontalScrollView(ctx);
        ptScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout ptStrip = new LinearLayout(ctx);
        ptStrip.setOrientation(HORIZONTAL);
        ptStrip.setGravity(Gravity.CENTER_VERTICAL);
        ptStrip.setPadding(0, theme.dp(2), 0, theme.dp(2));
        ptStrip.addView(theme.label(ctx, "Timing: ", 11.5f, true, theme.textSecondary));
        String curPt = currentKey.popupTiming != null ? currentKey.popupTiming : "";
        for (final String[] opt : new String[][] {{"", "Auto"}, {"ON_TOUCH", "On Touch"}, {"ON_GESTURE", "On Gesture"}}) {
            TextView p = theme.pillButton(ctx, opt[1], curPt.equalsIgnoreCase(opt[0]));
            p.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (isBinding || currentKey == null) return;
                    currentKey.popupTiming = opt[0].isEmpty() ? null : opt[0];
                    notifyChange("Set popup_timing");
                    renderInspector();
                }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            ptStrip.addView(p, lp);
        }
        ptStrip.addView(theme.label(ctx, "  Multi-Touch: ", 11.5f, true, theme.textSecondary));
        String curMt = currentKey.multiTouch == null ? "" : (currentKey.multiTouch ? "true" : "false");
        for (final String[] opt : new String[][] {{"", "Auto"}, {"true", "On"}, {"false", "Off"}}) {
            TextView p = theme.pillButton(ctx, opt[1], curMt.equals(opt[0]));
            p.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (isBinding || currentKey == null) return;
                    currentKey.multiTouch = opt[0].isEmpty() ? null : Boolean.valueOf("true".equals(opt[0]));
                    notifyChange("Set multi_touch");
                    renderInspector();
                }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            ptStrip.addView(p, lp);
        }
        ptScroll.addView(ptStrip);
        flickCard.addView(ptScroll);
        tabContent.addView(flickCard, flp);

        if (isShiftLayer()) {
            addPopupListCard(tabContent, theme.fieldLabel("SHIFT Popups", "shift_popup"), currentKey.shiftPopup, true, new PopupListSetter() {
                @Override public void set(List<String> list) { currentKey.shiftPopup = list; }
            });
            addPopupListCard(tabContent, theme.fieldLabel("SHIFT Popup Labels", "shift_popup_labels"), currentKey.shiftPopupLabels, true, new PopupListSetter() {
                @Override public void set(List<String> list) { currentKey.shiftPopupLabels = list; }
            });
        } else if (isCapsLayer()) {
            addPopupListCard(tabContent, theme.fieldLabel("CAPS Popups", "caps_popup"), currentKey.capsPopup, true, new PopupListSetter() {
                @Override public void set(List<String> list) { currentKey.capsPopup = list; }
            });
            addPopupListCard(tabContent, theme.fieldLabel("CAPS Popup Labels", "caps_popup_labels"), currentKey.capsPopupLabels, true, new PopupListSetter() {
                @Override public void set(List<String> list) { currentKey.capsPopupLabels = list; }
            });
        } else if (isAltLayer()) {
            StateLayerSpec altSt = currentKey.states.get("ALT");
            addPopupListCard(tabContent, theme.fieldLabel("ALT Popups", "states.ALT.popup"), altSt != null ? altSt.popup : null, true, new PopupListSetter() {
                @Override public void set(List<String> list) {
                    if (list != null) getOrCreateAltState().popup = list;
                    else {
                        StateLayerSpec s = currentKey.states.get("ALT");
                        if (s != null) { s.popup = null; cleanupAltStateIfEmpty(); }
                    }
                }
            });
            addPopupListCard(tabContent, theme.fieldLabel("ALT Popup Labels", "states.ALT.popup_labels"), altSt != null ? altSt.popupLabels : null, true, new PopupListSetter() {
                @Override public void set(List<String> list) {
                    if (list != null) getOrCreateAltState().popupLabels = list;
                    else {
                        StateLayerSpec s = currentKey.states.get("ALT");
                        if (s != null) { s.popupLabels = null; cleanupAltStateIfEmpty(); }
                    }
                }
            });
        } else {
            addPopupListCard(tabContent, theme.fieldLabel("Long-Press Popups", "popup"), currentKey.popup, false, new PopupListSetter() {
                @Override public void set(List<String> list) { currentKey.popup = list != null ? list : new ArrayList<String>(); }
            });
            addPopupListCard(tabContent, theme.fieldLabel("Popup Display Labels", "popup_labels"), currentKey.popupLabels, true, new PopupListSetter() {
                @Override public void set(List<String> list) { currentKey.popupLabels = list; }
            });

            LinearLayout pRow = new LinearLayout(ctx);
            pRow.setOrientation(HORIZONTAL);
            LinearLayout c1 = new LinearLayout(ctx);
            c1.setOrientation(VERTICAL);
            addLabeledInput(c1, theme.fieldLabel("Popup Keycode", "popup_keycode"), nonEmpty(currentKey.popupKeycode, ""), new StrSetter() {
                @Override public void set(String v) {
                    currentKey.popupKeycode = emptyToNull(v);
                    notifyChange("Edit popup_keycode");
                }
            });
            LayoutParams c1lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            c1lp.rightMargin = theme.dp(6);
            pRow.addView(c1, c1lp);

            LinearLayout c2 = new LinearLayout(ctx);
            c2.setOrientation(VERTICAL);
            String pIntVal = "";
            if (currentKey.popupIntention instanceof List) {
                pIntVal = join(", ", (List<?>) currentKey.popupIntention);
            } else if (currentKey.popupIntention instanceof JSONArray) {
                pIntVal = join(", ", jsonArrToList((JSONArray) currentKey.popupIntention));
            } else if (currentKey.popupIntention != null) {
                pIntVal = String.valueOf(currentKey.popupIntention);
            }
            addLabeledInput(c2, theme.fieldLabel("Popup Action Mode", "popup_intention"), pIntVal, new StrSetter() {
                @Override public void set(String v) {
                    String t = v != null ? v.trim() : "";
                    if (t.isEmpty()) currentKey.popupIntention = null;
                    else if (t.contains(",")) {
                        currentKey.popupIntention = splitList(t);
                    } else {
                        currentKey.popupIntention = t;
                    }
                    notifyChange("Edit popup_intention");
                }
            });
            pRow.addView(c2, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabContent.addView(pRow);
        }

        String[] secondaryProps = {"double_tap", "down", "up"};
        boolean anySecondary = false;
        for (String sp : secondaryProps) {
            String sv = currentKey.gestures.get(sp);
            if (sv != null && !sv.isEmpty()) {
                anySecondary = true;
                break;
            }
        }
        LinearLayout moreGesBody = new LinearLayout(ctx);
        moreGesBody.setOrientation(VERTICAL);
        for (final String prop : secondaryProps) {
            String curVal = currentKey.gestures.get(prop);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(theme.roundRect(theme.bgSurfaceAlt, 8f, theme.border, 0.7f));
            row.setPadding(theme.dp(10), theme.dp(6), theme.dp(8), theme.dp(6));
            TextView tv = theme.label(
                ctx,
                prop + ": " + (curVal != null && !curVal.isEmpty() ? curVal : "none"),
                12.5f,
                curVal != null && !curVal.isEmpty(),
                curVal != null && !curVal.isEmpty() ? theme.accent : theme.textSecondary
            );
            tv.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv);
            row.addView(theme.iconButton(ctx, "edit", "Edit", 26, theme.bgSurface, theme.textPrimary, theme.border, new OnClickListener() {
                @Override public void onClick(View v) { showEditGestureDialog(prop); }
            }));
            LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = theme.dp(4);
            moreGesBody.addView(row, rlp);
        }
        LayoutParams mglp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mglp.topMargin = theme.dp(8);
        tabContent.addView(theme.collapsibleCard(ctx,
            "More Gestures (Double-tap, Down, Up)",
            anySecondary ? "One or more secondary gestures active" : "Tap to configure double_tap, down, or up",
            anySecondary, moreGesBody), mglp);
    }

    private void renderDynamicTab() {
        final Context ctx = getContext();

        // 0. Pinned Live Sequence Preview Strip (Section 3.5)
        View liveStrip = StudioDynamicBuilder.buildLivePreviewStrip(
            ctx, theme, parentSpec, currentKey, curRow, curCol,
            previewCtxState, previewModeState, previewShiftState);
        LayoutParams lslp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lslp.bottomMargin = theme.dp(8);
        tabContent.addView(liveStrip, lslp);

        // 0b. Fast Bulk & Pack Builders
        LinearLayout quickCard = theme.card(ctx, 10);
        quickCard.setBackground(theme.roundRect(theme.bgKeyDynamic, 10f, theme.border, 0.7f));
        quickCard.addView(theme.label(ctx, "Fast Dynamic Key Builders", 12.5f, true, theme.okText));
        LinearLayout qRow = new LinearLayout(ctx);
        qRow.setOrientation(HORIZONTAL);
        LayoutParams qlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.topMargin = theme.dp(6);
        final boolean hasGlobalRules = parentSpec != null && parentSpec.dynamicRules != null
            && parentSpec.dynamicRules.optJSONArray("rules") != null
            && parentSpec.dynamicRules.optJSONArray("rules").length() > 0;
        final boolean defGlob = hasGlobalRules || currentKey.dynamicSpec == null;

        TextView bulkBtn = theme.actionChip(ctx, "add", "+ Bulk Map", true, new OnClickListener() {
            @Override public void onClick(View v) {
                StudioDynamicBuilder.openBatchRuleMatrix(
                    ctx, theme, parentSpec, currentKey, curRow, curCol, defGlob, "",
                    null, false, true, false, new StudioDynamicBuilder.OnApplied() {
                        @Override public void onApplied(String reason) {
                            notifyChange(reason);
                            renderInspector();
                        }
                    });
            }
        });
        LayoutParams bblp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bblp.rightMargin = theme.dp(6);
        qRow.addView(bulkBtn, bblp);

        TextView packsBtn = theme.actionChip(ctx, "auto_awesome", "1-Tap Packs", false, new OnClickListener() {
            @Override public void onClick(View v) {
                StudioDynamicBuilder.openQuickKeyBuilder(ctx, theme, parentSpec, currentKey, curRow, curCol,
                    defGlob, new StudioDynamicBuilder.OnApplied() {
                        @Override public void onApplied(String reason) {
                            notifyChange(reason);
                            renderInspector();
                        }
                    });
            }
        });
        qRow.addView(packsBtn, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        quickCard.addView(qRow, qlp);

        if (currentKey.modeToggle != null && !currentKey.modeToggle.isEmpty()) {
            TextView mapModeBtn = theme.actionChip(ctx, "tune", "Map '" + currentKey.modeToggle + "' Keys on Board", false, new OnClickListener() {
                @Override public void onClick(View v) {
                    StudioDynamicBuilder.openBatchLayerBuilder(ctx, theme, parentSpec, currentKey.modeToggle, "", -1,
                        new StudioDynamicBuilder.OnApplied() {
                            @Override public void onApplied(String reason) {
                                notifyChange(reason);
                                renderInspector();
                            }
                        });
                }
            });
            LayoutParams mblp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mblp.topMargin = theme.dp(6);
            quickCard.addView(mapModeBtn, mblp);
        }
        LayoutParams qclp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qclp.bottomMargin = theme.dp(8);
        tabContent.addView(quickCard, qclp);

        // mode_toggle + quick mode picker
        LinearLayout mtRow = new LinearLayout(ctx);
        mtRow.setOrientation(HORIZONTAL);
        mtRow.setGravity(Gravity.BOTTOM);
        LinearLayout mtInputWrap = new LinearLayout(ctx);
        mtInputWrap.setOrientation(VERTICAL);
        final EditText mtEt = addLabeledInput(mtInputWrap, theme.fieldLabel("Mode Toggle Target", "mode_toggle"), nonEmpty(currentKey.modeToggle, ""), new StrSetter() {
            @Override public void set(String v) {
                currentKey.modeToggle = emptyToNull(v);
                notifyChange("Edit mode_toggle");
            }
        });
        LayoutParams mlw = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mlw.rightMargin = theme.dp(6);
        mtRow.addView(mtInputWrap, mlw);
        mtRow.addView(theme.actionChip(ctx, "tune", "Pick Mode", false, new OnClickListener() {
            @Override public void onClick(View v) { showModeTogglePicker(mtEt); }
        }));
        tabContent.addView(mtRow);

        // dynamic_highlight 3-state
        LinearLayout hlRow = new LinearLayout(ctx);
        hlRow.setOrientation(HORIZONTAL);
        hlRow.setGravity(Gravity.CENTER_VERTICAL);
        hlRow.setPadding(0, theme.dp(6), 0, theme.dp(6));
        hlRow.addView(theme.label(ctx, "Key Highlight Style: ", 12f, true, theme.textSecondary));
        String curHl = currentKey.dynamicHighlight == null ? "auto" : (currentKey.dynamicHighlight ? "on" : "off");
        for (final String[] opt : new String[][] {{"auto", "Auto"}, {"on", "Accent"}, {"off", "Standard"}}) {
            TextView p = theme.pillButton(ctx, opt[1], curHl.equals(opt[0]));
            p.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (isBinding || currentKey == null) return;
                    if ("auto".equals(opt[0])) currentKey.dynamicHighlight = null;
                    else currentKey.dynamicHighlight = "on".equals(opt[0]);
                    notifyChange("Set dynamic_highlight=" + opt[0]);
                    renderInspector();
                }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = theme.dp(5);
            hlRow.addView(p, lp);
        }
        tabContent.addView(hlRow);

        addLabeledInput(tabContent, theme.fieldLabel("Dynamic Trigger Ref", "dynamic_trigger"), nonEmpty(currentKey.dynamicTrigger, ""), new StrSetter() {
            @Override public void set(String v) {
                currentKey.dynamicTrigger = emptyToNull(v);
                notifyChange("Edit dynamic_trigger");
            }
        });

        tabContent.addView(theme.divider(ctx));
        // Layout-level dynamic_rules targeting this key
        final List<StudioDynamicBuilder.RuleRef> globalRefs =
            StudioDynamicBuilder.findGlobalRulesTargetingKey(parentSpec, currentKey, curRow, curCol);
        LinearLayout gHdr = new LinearLayout(ctx);
        gHdr.setOrientation(HORIZONTAL);
        gHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView gTitle = theme.sectionTitle(ctx, "Layout Rules Targeting This Key (" + globalRefs.size() + ")");
        gTitle.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        gHdr.addView(gTitle);
        gHdr.addView(theme.actionChip(ctx, "add", "+ Rule", false, new OnClickListener() {
            @Override public void onClick(View v) {
                StudioDynamicBuilder.openQuickKeyBuilder(ctx, theme, parentSpec, currentKey, curRow, curCol,
                    true, new StudioDynamicBuilder.OnApplied() {
                        @Override public void onApplied(String reason) {
                            notifyChange(reason);
                            renderInspector();
                        }
                    });
            }
        }));
        tabContent.addView(gHdr);

        if (globalRefs.isEmpty()) {
            tabContent.addView(theme.label(ctx, "No layout dynamic_rules target this key.", 11.5f, false, theme.textSecondary));
        } else {
            List<StudioDynamicBuilder.RuleDisplayItem> gItems = new ArrayList<>();
            for (final StudioDynamicBuilder.RuleRef ref : globalRefs) {
                final StudioDynamicBuilder.RuleDisplayItem it = new StudioDynamicBuilder.RuleDisplayItem();
                final List<String> sfxList = !ref.suffixes.isEmpty()
                    ? ref.suffixes
                    : (!ref.suffix.isEmpty() ? java.util.Collections.singletonList(ref.suffix) : java.util.Collections.<String>emptyList());
                String trigPrev = !sfxList.isEmpty()
                    ? StudioDynamicBuilder.formatSuffixPreview(sfxList, 3)
                    : (!ref.suffixRegex.isEmpty() ? ("/" + ref.suffixRegex + "/") : "");
                String fx = ref.matchingTarget != null ? ref.matchingTarget.displayEffect() : "-";
                boolean grouped = sfxList.size() > 1 || ref.totalTargets > 1 || !ref.suffixRegex.isEmpty();
                it.isGrouped = grouped;
                it.hasAa = ref.autoCase || (ref.matchingTarget != null && !ref.matchingTarget.shiftPress.isEmpty());
                if (grouped) {
                    String prefix = (!ref.mode.isEmpty() ? "mode='" + ref.mode + "' " : "")
                        + (!trigPrev.isEmpty() ? "after=" + trigPrev : (ref.mode.isEmpty() ? "(default)" : ""));
                    it.pillTitle = prefix + " \u2192 " + fx;
                    it.badgeText = (sfxList.size() > 1 ? sfxList.size() + " triggers" : "")
                        + (sfxList.size() > 1 && ref.totalTargets > 1 ? " \u2022 " : "")
                        + (ref.totalTargets > 1 ? ref.totalTargets + " target keys" : "");
                    if (sfxList.size() > 1) {
                        it.expandedDetail = "Triggers: " + TextUtils.join(", ", sfxList);
                    }
                } else {
                    String lhs = !trigPrev.isEmpty() ? trigPrev : (!ref.mode.isEmpty() ? "@" + ref.mode : "def");
                    String outShort = ref.matchingTarget != null
                        ? nonEmpty(ref.matchingTarget.label, nonEmpty(ref.matchingTarget.press, "-"))
                        : "-";
                    it.pillTitle = lhs + " \u2192 " + outShort;
                }
                if (ref.sourceType == StudioDynamicBuilder.RuleRef.SRC_RULE) {
                    it.onEdit = new Runnable() {
                        @Override public void run() {
                            StudioDynamicBuilder.openBatchLayerBuilder(ctx, theme, parentSpec, null, null, ref.ruleIndex,
                                new StudioDynamicBuilder.OnApplied() {
                                    @Override public void onApplied(String reason) {
                                        notifyChange(reason);
                                        renderInspector();
                                    }
                                });
                        }
                    };
                    it.onTap = !ref.suffixRegex.isEmpty() ? it.onEdit : new Runnable() {
                        @Override public void run() {
                            final String curOut = ref.matchingTarget != null
                                ? nonEmpty(ref.matchingTarget.press, ref.matchingTarget.label) : "";
                            StudioDynamicBuilder.showQuickInlineRulePopover(
                                ctx, theme, ref.mode, sfxList, curOut, ref.autoCase,
                                new StudioDynamicBuilder.QuickPopoverCallback() {
                                    @Override public void onSave(String newMode, List<String> newTrigs, String newOut, boolean newAc) {
                                        if (isBinding || currentKey == null || parentSpec == null || parentSpec.dynamicRules == null) return;
                                        try {
                                            JSONArray arr = parentSpec.dynamicRules.optJSONArray("rules");
                                            JSONObject ro = arr != null ? arr.optJSONObject(ref.ruleIndex) : null;
                                            if (ro != null) {
                                                boolean prevAc = ro.optBoolean("auto_case", false);
                                                StudioDynamicBuilder.writeRuleMode(ro, newMode);
                                                StudioDynamicBuilder.writeRuleSuffixes(ro, newTrigs);
                                                if (newAc) ro.put("auto_case", true);
                                                else ro.remove("auto_case");
                                                List<StudioDynamicBuilder.DynTarget> tgts = StudioDynamicBuilder.parseRuleTargets(ro);
                                                for (StudioDynamicBuilder.DynTarget t : tgts) {
                                                    if (StudioDynamicBuilder.targetMatchesKey(parentSpec, t, currentKey, curRow, curCol)) {
                                                        String prevPress = t.press;
                                                        t.press = newOut;
                                                        if (t.label.isEmpty() || t.label.equals(prevPress)) {
                                                            t.label = newOut;
                                                        }
                                                        if (newAc) {
                                                            String up = StudioTextUtils.smartUpper(newOut);
                                                            if (!up.equals(newOut)) {
                                                                t.shiftPress = up;
                                                                t.shiftLabel = up;
                                                            }
                                                        } else if (prevAc) {
                                                            String prevUp = StudioTextUtils.smartUpper(prevPress);
                                                            if (t.shiftPress.equals(prevUp)) t.shiftPress = "";
                                                            if (t.shiftLabel.equals(prevUp)) t.shiftLabel = "";
                                                        }
                                                    }
                                                }
                                                StudioDynamicBuilder.writeRuleTargets(ro, tgts);
                                                notifyChange("Quick edit rule");
                                                renderInspector();
                                            }
                                        } catch (Throwable ignored) {}
                                    }
                                    @Override public void onFullEditor() {
                                        if (it.onEdit != null) it.onEdit.run();
                                    }
                                    @Override public void onDelete() {
                                        StudioDynamicBuilder.deleteGlobalRuleRefForKey(parentSpec, ref, currentKey, curRow, curCol);
                                        notifyChange("Remove key dynamic rule");
                                        renderInspector();
                                    }
                                });
                        }
                    };
                }
                it.onDelete = new Runnable() {
                    @Override public void run() {
                        StudioDynamicBuilder.deleteGlobalRuleRefForKey(parentSpec, ref, currentKey, curRow, curCol);
                        notifyChange("Remove key dynamic rule");
                        renderInspector();
                    }
                };
                gItems.add(it);
            }
            LinearLayout gBox = new LinearLayout(ctx);
            gBox.setOrientation(VERTICAL);
            StudioDynamicBuilder.renderAdaptiveRuleGrid(ctx, theme, gBox, gItems);
            tabContent.addView(gBox);
        }

        tabContent.addView(theme.divider(ctx));
        final List<InlineDynEntry> entries = parseInlineDynamicEntries(currentKey.dynamicSpec);
        LinearLayout dynHdr = new LinearLayout(ctx);
        dynHdr.setOrientation(HORIZONTAL);
        dynHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView dTitle = theme.sectionTitle(ctx, "Inline Key Overrides (dynamic: " + entries.size() + ")");
        dTitle.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        dynHdr.addView(dTitle);
        dynHdr.addView(theme.actionChip(ctx, "add", "Add Inline", true, new OnClickListener() {
            @Override public void onClick(View v) { showEditDynEntryDialog(new InlineDynEntry(), -1); }
        }));
        tabContent.addView(dynHdr);

        if (entries.isEmpty()) {
            tabContent.addView(theme.label(ctx, "No inline key.dynamic overrides on this key.", 11.5f, false, theme.textSecondary));
        } else {
            List<StudioDynamicBuilder.RuleDisplayItem> iItems = new ArrayList<>();
            for (int i = 0; i < entries.size(); i++) {
                final int idx = i;
                final InlineDynEntry e = entries.get(i);
                final List<String> sfxList = e.effectiveSuffixes();
                String trigPrev = !sfxList.isEmpty()
                    ? StudioDynamicBuilder.formatSuffixPreview(sfxList, 3)
                    : (!e.suffixRegex.isEmpty() ? ("/" + e.suffixRegex + "/") : "");
                boolean grouped = sfxList.size() > 1 || !e.popups.isEmpty() || !e.shiftPopups.isEmpty() || !e.suffixRegex.isEmpty();

                StudioDynamicBuilder.RuleDisplayItem it = new StudioDynamicBuilder.RuleDisplayItem();
                it.isGrouped = grouped;
                it.hasAa = e.autoCase || !e.shiftPress.isEmpty();
                if (grouped) {
                    String when = (!e.mode.isEmpty() ? "mode='" + e.mode + "' " : "")
                        + (!trigPrev.isEmpty() ? "after=" + trigPrev : (e.mode.isEmpty() ? "(always)" : ""));
                    String what = (!e.press.isEmpty() ? "'" + e.press + "' " : "")
                        + (!e.label.isEmpty() && !e.label.equals(e.press) ? "[" + e.label + "] " : "")
                        + (!e.popups.isEmpty() ? "pop=" + e.popups.size() + " " : "")
                        + (!e.shiftPopups.isEmpty() ? "shPop=" + e.shiftPopups.size() : "");
                    it.pillTitle = when + " \u2192 " + what;
                    if (sfxList.size() > 1) {
                        it.badgeText = sfxList.size() + " triggers";
                        it.expandedDetail = "Triggers: " + TextUtils.join(", ", sfxList);
                    }
                } else {
                    String lhs = !trigPrev.isEmpty() ? trigPrev : (!e.mode.isEmpty() ? "@" + e.mode : "def");
                    String outShort = nonEmpty(e.label, nonEmpty(e.press, "-"));
                    it.pillTitle = lhs + " \u2192 " + outShort;
                }
                it.onEdit = new Runnable() {
                    @Override public void run() { showEditDynEntryDialog(e, idx); }
                };
                it.onTap = !e.suffixRegex.isEmpty() ? it.onEdit : new Runnable() {
                    @Override public void run() {
                        StudioDynamicBuilder.showQuickInlineRulePopover(
                            ctx, theme, e.mode, sfxList, nonEmpty(e.press, e.label), e.autoCase,
                            new StudioDynamicBuilder.QuickPopoverCallback() {
                                @Override public void onSave(String newMode, List<String> newTrigs, String newOut, boolean newAc) {
                                    if (isBinding || currentKey == null) return;
                                    List<InlineDynEntry> all = parseInlineDynamicEntries(currentKey.dynamicSpec);
                                    if (idx < all.size()) {
                                        InlineDynEntry ne = all.get(idx);
                                        String prevPress = ne.press;
                                        boolean prevAc = ne.autoCase;
                                        ne.mode = newMode;
                                        ne.suffixes = new ArrayList<>(newTrigs);
                                        ne.suffix = newTrigs.size() == 1 ? newTrigs.get(0) : "";
                                        ne.press = newOut;
                                        if (ne.label.isEmpty() || ne.label.equals(prevPress)) {
                                            ne.label = newOut;
                                        }
                                        ne.autoCase = newAc;
                                        if (newAc) {
                                            String up = StudioTextUtils.smartUpper(newOut);
                                            if (!up.equals(newOut) && (ne.shiftPress.isEmpty() || ne.shiftPress.equals(StudioTextUtils.smartUpper(prevPress)))) {
                                                ne.shiftPress = up;
                                                if (ne.shiftLabel.isEmpty() || ne.shiftLabel.equals(StudioTextUtils.smartUpper(prevPress))) {
                                                    ne.shiftLabel = up;
                                                }
                                            }
                                        } else if (prevAc) {
                                            String prevUp = StudioTextUtils.smartUpper(prevPress);
                                            if (ne.shiftPress.equals(prevUp)) ne.shiftPress = "";
                                            if (ne.shiftLabel.equals(prevUp)) ne.shiftLabel = "";
                                        }
                                        currentKey.dynamicSpec = serializeInlineDynamicEntries(all);
                                        notifyChange("Quick edit inline dynamic rule");
                                        renderInspector();
                                    }
                                }
                                @Override public void onFullEditor() { showEditDynEntryDialog(e, idx); }
                                @Override public void onDelete() {
                                    List<InlineDynEntry> all = parseInlineDynamicEntries(currentKey.dynamicSpec);
                                    if (idx < all.size()) all.remove(idx);
                                    currentKey.dynamicSpec = serializeInlineDynamicEntries(all);
                                    notifyChange("Delete inline dynamic override");
                                    renderInspector();
                                }
                            });
                    }
                };
                it.onCopy = new Runnable() {
                    @Override public void run() {
                        if (isBinding || currentKey == null) return;
                        List<InlineDynEntry> all = parseInlineDynamicEntries(currentKey.dynamicSpec);
                        if (idx < all.size()) {
                            all.add(idx + 1, all.get(idx));
                            currentKey.dynamicSpec = serializeInlineDynamicEntries(all);
                            notifyChange("Duplicate inline dynamic override");
                            renderInspector();
                        }
                    }
                };
                it.onDelete = new Runnable() {
                    @Override public void run() {
                        if (isBinding || currentKey == null) return;
                        List<InlineDynEntry> all = parseInlineDynamicEntries(currentKey.dynamicSpec);
                        if (idx < all.size()) all.remove(idx);
                        currentKey.dynamicSpec = serializeInlineDynamicEntries(all);
                        notifyChange("Delete inline dynamic override");
                        renderInspector();
                    }
                };
                iItems.add(it);
            }
            LinearLayout iBox = new LinearLayout(ctx);
            iBox.setOrientation(VERTICAL);
            StudioDynamicBuilder.renderAdaptiveRuleGrid(ctx, theme, iBox, iItems);
            tabContent.addView(iBox);
        }

        // Dynamic samples editor
        tabContent.addView(theme.divider(ctx));
        TextView sampBtn = theme.pillButton(ctx, "Dynamic Test Samples (" + currentKey.dynamicSamples.size() + ")", !currentKey.dynamicSamples.isEmpty());
        sampBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { showDynamicSamplesDialog(); }
        });
        tabContent.addView(sampBtn);
    }

    // --- Dialogs ---

    private void showReorderDialog() {
        Context ctx = getContext();
        theme.dialog(ctx, "Reorder Key R" + (curRow + 1) + ":C" + (curCol + 1))
            .setItems(new String[] {"Move Key Left", "Move Key Right"}, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    listener.onMoveKeyOrder(w == 0 ? -1 : 1);
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void showSymbolPickerDialog(final EditText targetEt) {
        final Context ctx = getContext();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(10), theme.dp(14), theme.dp(10));
        for (final String[] grp : SYMBOL_GROUPS) {
            box.addView(theme.sectionTitle(ctx, grp[0]));
            HorizontalScrollView hs = new HorizontalScrollView(ctx);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            for (int i = 1; i < grp.length; i++) {
                final String sym = grp[i];
                TextView pill = theme.pillButton(ctx, sym, false);
                pill.setTextSize(14f);
                pill.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) {
                        targetEt.setText(sym);
                    }
                });
                LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = theme.dp(5);
                row.addView(pill, lp);
            }
            hs.addView(row);
            LayoutParams hlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.bottomMargin = theme.dp(8);
            box.addView(hs, hlp);
        }
        theme.dialog(ctx, "Insert Symbol or Combining Diacritic")
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Done", null)
            .show();
    }

    private void showSpecialPicker() {
        final Context ctx = getContext();
        final List<String> names = new ArrayList<>();
        names.add("(None — Regular Key)");
        names.addAll(StudioLayoutModel.SPECIAL_CONFIGS.keySet());

        ArrayAdapter<String> adapter = new ArrayAdapter<String>(ctx, android.R.layout.select_dialog_item, names) {
            @Override public View getView(int pos, View convertView, ViewGroup parent) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(theme.dp(16), theme.dp(11), theme.dp(16), theme.dp(11));
                String sp = names.get(pos);
                String iconKey = pos == 0 ? "close" : sp.toLowerCase(Locale.ROOT);
                if ("delete".equals(iconKey)) iconKey = "backspace";
                else if ("globe_switch".equals(iconKey)) iconKey = "globe";
                ImageView iv = theme.makeIcon(ctx, iconKey, 20, theme.textPrimary, "");
                LayoutParams ilp = new LayoutParams(theme.dp(20), theme.dp(20));
                ilp.rightMargin = theme.dp(12);
                row.addView(iv, ilp);

                TextView tv = theme.label(ctx, sp, 14f, sp.equals(currentKey.special),
                    sp.equals(currentKey.special) ? theme.accent : theme.textPrimary);
                row.addView(tv);
                return row;
            }
        };

        theme.dialog(ctx, "Select Special Key Type")
            .setAdapter(adapter, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    if (isBinding || currentKey == null) return;
                    if (which == 0) {
                        currentKey.special = null;
                    } else {
                        currentKey.spacer = false;
                        currentKey.special = names.get(which);
                        currentKey.charVal = "";
                    }
                    notifyChange("Change special key");
                    renderInspector();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void showKeycodePicker() {
        final Context ctx = getContext();
        final List<String> codes = new ArrayList<>();
        codes.add("(Auto from Char)");
        codes.addAll(StudioLayoutModel.STANDARD_KEYCODES.keySet());
        codes.add("Custom Keycode...");
        theme.dialog(ctx, "Select Keycode")
            .setItems(codes.toArray(new String[0]), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    if (isBinding || currentKey == null) return;
                    if (which == 0) {
                        currentKey.keycode = null;
                        notifyChange("Clear keycode");
                        renderInspector();
                    } else if (which == codes.size() - 1) {
                        final EditText et = theme.editText(ctx, "e.g. F5 or KEYCODE_ESCAPE or SWITCH_KEYBOARD", nonEmpty(currentKey.keycode, ""), true);
                        theme.dialog(ctx, "Custom Keycode")
                            .setView(et)
                            .setPositiveButton("Set", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    if (isBinding || currentKey == null) return;
                                    currentKey.keycode = emptyToNull(et.getText().toString().trim());
                                    notifyChange("Set custom keycode");
                                    renderInspector();
                                }
                            }).setNegativeButton("Cancel", null).show();
                    } else {
                        currentKey.keycode = codes.get(which);
                        notifyChange("Set keycode " + currentKey.keycode);
                        renderInspector();
                    }
                }
            }).show();
    }

    private void showIntentionPicker() {
        final String[] opts = {"(Auto)", "DECODE", "COMMIT"};
        theme.dialog(getContext(), "Select Action Intention")
            .setItems(opts, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (isBinding || currentKey == null) return;
                    currentKey.intention = (which == 0) ? null : opts[which];
                    notifyChange("Set intention");
                    renderInspector();
                }
            }).show();
    }

    private void showIconPicker() {
        final Context ctx = getContext();
        String[] labels = new String[UI_ICON_CATALOG.length + 1];
        for (int i = 0; i < UI_ICON_CATALOG.length; i++) labels[i] = UI_ICON_CATALOG[i][0];
        labels[UI_ICON_CATALOG.length] = "Enter Custom Resource Ref...";

        ArrayAdapter<String> adapter = new ArrayAdapter<String>(ctx, android.R.layout.select_dialog_item, Arrays.asList(labels)) {
            @Override public View getView(int pos, View convertView, ViewGroup parent) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(theme.dp(16), theme.dp(11), theme.dp(16), theme.dp(11));
                String ref = pos < UI_ICON_CATALOG.length ? UI_ICON_CATALOG[pos][1] : "";
                ImageView iv = theme.makeIcon(ctx, ref.isEmpty() ? "close" : ref, 20, theme.textPrimary, "");
                LayoutParams ilp = new LayoutParams(theme.dp(20), theme.dp(20));
                ilp.rightMargin = theme.dp(12);
                row.addView(iv, ilp);
                row.addView(theme.label(ctx, getItem(pos), 14f, false, theme.textPrimary));
                return row;
            }
        };

        theme.dialog(ctx, "Select Gboard Native Icon")
            .setAdapter(adapter, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (isBinding || currentKey == null) return;
                    if (which == UI_ICON_CATALOG.length) {
                        final EditText et = theme.editText(ctx, "@drawable/...", nonEmpty(currentKey.icon, ""), true);
                        theme.dialog(ctx, "Custom Icon Resource")
                            .setView(et)
                            .setPositiveButton("Set", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface dlg, int w) {
                                    if (isBinding || currentKey == null) return;
                                    currentKey.icon = emptyToNull(et.getText().toString().trim());
                                    notifyChange("Set custom key icon");
                                    renderInspector();
                                }
                            }).setNegativeButton("Cancel", null).show();
                        return;
                    }
                    String uiKey = UI_ICON_CATALOG[which][1];
                    if (uiKey.isEmpty()) {
                        currentKey.icon = null;
                    } else {
                        String nref = theme.tokens != null ? theme.tokens.getUiIconRef(uiKey) : "";
                        currentKey.icon = !nref.isEmpty() ? nref : uiKey;
                    }
                    notifyChange("Set native key icon");
                    renderInspector();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void showModeTogglePicker(final EditText targetEt) {
        Context ctx = getContext();
        List<String> modes = new ArrayList<>();
        modes.add("(None / Clear)");
        if (parentSpec != null && parentSpec.dynamicRules != null) {
            JSONObject modesObj = parentSpec.dynamicRules.optJSONObject("modes");
            if (modesObj != null) {
                Iterator<String> it = modesObj.keys();
                while (it.hasNext()) modes.add(it.next());
            }
        }
        if (modes.size() == 1) {
            modes.add("alt");
            modes.add("tone");
            modes.add("math");
        }
        theme.dialog(ctx, "Pick Mode to Toggle")
            .setItems(modes.toArray(new String[0]), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    targetEt.setText(w == 0 ? "" : modes.get(w));
                }
            }).setNegativeButton("Cancel", null).show();
    }

    private void showStudioActionPicker() {
        final String[] acts = {
            "(None)",
            "@gl_studio:open",
            "@gl_studio:picker",
            "@gl_studio:next",
            "@gl_studio:prev",
            "@gl_studio:toggle_bar",
            "@gl_studio:switch:<layout_id>"
        };
        final Context ctx = getContext();
        theme.dialog(ctx, "Gboard Studio Key Trigger")
            .setItems(acts, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (isBinding || currentKey == null) return;
                    if (which == 0) {
                        currentKey.studioAction = null;
                        notifyChange("Clear studio_action");
                        renderInspector();
                    } else if (which == acts.length - 1) {
                        final EditText et = theme.editText(ctx, "@gl_studio:switch:colemak", "@gl_studio:switch:", true);
                        theme.dialog(ctx, "Switch Layout Trigger")
                            .setView(et)
                            .setPositiveButton("Set", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface dlg, int w) {
                                    if (isBinding || currentKey == null) return;
                                    currentKey.studioAction = emptyToNull(et.getText().toString().trim());
                                    if (currentKey.label == null) currentKey.label = "Switch";
                                    notifyChange("Set studio switch action");
                                    renderInspector();
                                }
                            }).show();
                    } else {
                        currentKey.studioAction = acts[which];
                        if (currentKey.label == null || currentKey.label.isEmpty()) currentKey.label = "Studio";
                        notifyChange("Set studio_action");
                        renderInspector();
                    }
                }
            }).show();
    }

    private void showEditGestureDialog(final String prop) {
        Context ctx = getContext();
        GestureMeta existingGm = currentKey.gestureMeta.get(prop);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(10), theme.dp(14), theme.dp(10));
        box.addView(theme.label(ctx, "Output (text, keycode or alias):", 11.5f, true, theme.textSecondary));
        final EditText et = theme.editText(ctx, "Literal text, emoji, BACKSPACE, TAB, SELECT_ALL, COPY, PASTE...",
            nonEmpty(currentKey.gestures.get(prop), ""), true);
        box.addView(et);
        final EditText etLbl = addInputInBox(box, "Flick / Popup Display Label (optional)", existingGm != null ? nonEmpty(existingGm.label, "") : "");
        final EditText etKc = addInputInBox(box, "Explicit Keycode (optional, e.g. PLAIN_TEXT, 1, K)", existingGm != null ? nonEmpty(existingGm.keycode, "") : "");
        final EditText etInt = addInputInBox(box, "Action Intention (COMMIT / DECODE, optional)", existingGm != null ? nonEmpty(existingGm.intention, "") : "");
        box.addView(theme.label(ctx, "Quick Aliases:", 12f, true, theme.textSecondary));

        HorizontalScrollView hs = new HorizontalScrollView(ctx);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(ctx);
        chips.setOrientation(HORIZONTAL);
        String[] presets = {"BACKSPACE", "SPACE", "ENTER", "TAB", "ESCAPE", "CLEAR", "SELECT_ALL", "COPY", "PASTE", "CUT", "UNDO", "REDO", "ARROW_LEFT", "ARROW_RIGHT"};
        for (final String pv : presets) {
            TextView p = theme.pillButton(ctx, pv, false);
            p.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { et.setText(pv); }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(5);
            chips.addView(p, lp);
        }
        hs.addView(chips);
        box.addView(hs);

        theme.dialog(ctx, "Gesture: " + prop)
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (isBinding || currentKey == null) return;
                    String val = et.getText() != null ? et.getText().toString() : "";
                    String lbl = etLbl.getText() != null ? etLbl.getText().toString().trim() : "";
                    String kc = etKc.getText() != null ? etKc.getText().toString().trim() : "";
                    String intent = etInt.getText() != null ? etInt.getText().toString().trim() : "";
                    if (val.isEmpty()) {
                        currentKey.gestures.remove(prop);
                        currentKey.gestureMeta.remove(prop);
                    } else {
                        currentKey.gestures.put(prop, val);
                        GestureMeta prev = currentKey.gestureMeta.get(prop);
                        String prevPop = prev != null ? prev.popupLayout : null;
                        GestureMeta updated = new GestureMeta(
                            emptyToNull(kc), emptyToNull(intent), emptyToNull(lbl), prevPop
                        );
                        if (updated.isEmpty()) currentKey.gestureMeta.remove(prop);
                        else currentKey.gestureMeta.put(prop, updated);
                    }
                    notifyChange("Edit gesture " + prop);
                    renderInspector();
                }
            })
            .setNeutralButton("Clear", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (isBinding || currentKey == null) return;
                    currentKey.gestures.remove(prop);
                    currentKey.gestureMeta.remove(prop);
                    notifyChange("Clear gesture " + prop);
                    renderInspector();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private LinearLayout makeCrossRow(Context ctx) {
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(HORIZONTAL);
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = theme.dp(4);
        r.setLayoutParams(lp);
        return r;
    }

    private View makeEmptyCrossSlot(Context ctx) {
        View v = new View(ctx);
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(44));
        lp.leftMargin = theme.dp(3);
        lp.rightMargin = theme.dp(3);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout makeFlickArmTile(Context ctx, String dirTitle, final String prop) {
        String out = currentKey.gestures.get(prop);
        GestureMeta gm = currentKey.gestureMeta.get(prop);
        String disp = (gm != null && gm.label != null && !gm.label.isEmpty()) ? gm.label : (out != null ? out : "");
        boolean active = !disp.isEmpty();

        LinearLayout tile = new LinearLayout(ctx);
        tile.setOrientation(VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setMinimumHeight(theme.dp(46));
        tile.setPadding(theme.dp(6), theme.dp(4), theme.dp(6), theme.dp(4));
        tile.setBackground(theme.roundRect(
            active ? theme.accentTonalBg : theme.bgSurfaceAlt,
            9f,
            active ? theme.accent : theme.border,
            active ? 1.1f : 0.7f
        ));
        TextView tHdr = theme.label(ctx, dirTitle, 10f, true, active ? theme.accentTonalText : theme.textSecondary);
        tHdr.setGravity(Gravity.CENTER);
        TextView tVal = theme.label(ctx, active ? disp : "Set", 13f, active, active ? theme.accentTonalText : theme.textSecondary);
        tVal.setGravity(Gravity.CENTER);
        tVal.setSingleLine(true);
        tVal.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(tHdr);
        tile.addView(tVal);
        LayoutParams wrapLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrapLp.leftMargin = theme.dp(3);
        wrapLp.rightMargin = theme.dp(3);
        tile.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { showEditGestureDialog(prop); }
        });
        LinearLayout holder = new LinearLayout(ctx);
        holder.setPadding(theme.dp(3), 0, theme.dp(3), 0);
        holder.addView(tile, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return holder;
    }

    private LinearLayout makeFlickCenterTile(Context ctx) {
        String center;
        if (isShiftLayer() || isCapsLayer() || isAltLayer()) {
            center = resolveHeaderPreviewText();
        } else {
            center = currentKey.flickCenterLabel != null && !currentKey.flickCenterLabel.isEmpty()
                ? currentKey.flickCenterLabel : currentKey.previewLabel(false);
        }
        LinearLayout tile = new LinearLayout(ctx);
        tile.setOrientation(VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setMinimumHeight(theme.dp(46));
        tile.setPadding(theme.dp(6), theme.dp(4), theme.dp(6), theme.dp(4));
        tile.setBackground(theme.roundRect(theme.bgKeyChar, 9f, theme.accent, 1.1f));
        TextView tHdr = theme.label(ctx, "\u2022 Center", 10f, true, theme.accent);
        tHdr.setGravity(Gravity.CENTER);
        TextView tVal = theme.label(ctx, !center.isEmpty() ? center : "\u2022", 14f, true, theme.textPrimary);
        tVal.setGravity(Gravity.CENTER);
        tVal.setSingleLine(true);
        tVal.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(tHdr);
        tile.addView(tVal);
        tile.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { showCenterTapDialog(); }
        });
        LinearLayout holder = new LinearLayout(ctx);
        holder.setPadding(theme.dp(3), 0, theme.dp(3), 0);
        holder.addView(tile, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return holder;
    }

    private LinearLayout makeLongPressTile(Context ctx) {
        String lpGes = currentKey.gestures.get("long_press");
        GestureMeta gm = currentKey.gestureMeta.get("long_press");
        String lpDisp = (gm != null && gm.label != null && !gm.label.isEmpty()) ? gm.label : (lpGes != null ? lpGes : "");
        List<String> layerPops = getActiveLayerPopups();
        int popCnt = layerPops != null ? layerPops.size() : 0;
        boolean active = !lpDisp.isEmpty() || popCnt > 0;
        String valTxt;
        if (!lpDisp.isEmpty()) valTxt = lpDisp;
        else if (popCnt > 0) valTxt = popCnt + " pop";
        else valTxt = "Set";

        LinearLayout tile = new LinearLayout(ctx);
        tile.setOrientation(VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setMinimumHeight(theme.dp(46));
        tile.setPadding(theme.dp(6), theme.dp(4), theme.dp(6), theme.dp(4));
        tile.setBackground(theme.roundRect(
            active ? theme.okBg : theme.bgSurfaceAlt,
            9f,
            active ? theme.okText : theme.border,
            active ? 1.0f : 0.7f
        ));
        TextView tHdr = theme.label(ctx, "Hold / LP", 9.5f, true, active ? theme.okText : theme.textSecondary);
        tHdr.setGravity(Gravity.CENTER);
        TextView tVal = theme.label(ctx, valTxt, 12f, active, active ? theme.okText : theme.textSecondary);
        tVal.setGravity(Gravity.CENTER);
        tVal.setSingleLine(true);
        tVal.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(tHdr);
        tile.addView(tVal);
        tile.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { showLongPressActionDialog(); }
        });
        LinearLayout holder = new LinearLayout(ctx);
        holder.setPadding(theme.dp(3), 0, theme.dp(3), 0);
        holder.addView(tile, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return holder;
    }

    private List<String> getActiveLayerPopups() {
        if (currentKey == null) return null;
        if (isShiftLayer()) return currentKey.shiftPopup;
        if (isCapsLayer()) return currentKey.capsPopup;
        if (isAltLayer()) {
            StateLayerSpec alt = currentKey.states.get("ALT");
            return alt != null ? alt.popup : null;
        }
        return currentKey.popup;
    }

    private void showCenterTapDialog() {
        Context ctx = getContext();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(8), theme.dp(14), theme.dp(8));

        if (isShiftLayer()) {
            final EditText etOut = addInputInBox(box, "SHIFT Output (blank inherits BASE)", nonEmpty(currentKey.shiftChar, ""));
            final EditText etLbl = addInputInBox(box, "SHIFT Display Label (optional)", nonEmpty(currentKey.shiftLabel, ""));
            theme.dialog(ctx, "Center Tap (SHIFT Layer)")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (isBinding || currentKey == null) return;
                        currentKey.shiftChar = emptyToNull(etOut.getText().toString());
                        currentKey.shiftLabel = emptyToNull(etLbl.getText().toString());
                        notifyChange("Edit SHIFT center tap");
                        renderInspector();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
        } else if (isCapsLayer()) {
            final EditText etOut = addInputInBox(box, "CAPS Output (blank inherits SHIFT/BASE)", nonEmpty(currentKey.capsChar, ""));
            final EditText etLbl = addInputInBox(box, "CAPS Display Label (optional)", nonEmpty(currentKey.capsLabel, ""));
            theme.dialog(ctx, "Center Tap (CAPS Layer)")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (isBinding || currentKey == null) return;
                        currentKey.capsChar = emptyToNull(etOut.getText().toString());
                        currentKey.capsLabel = emptyToNull(etLbl.getText().toString());
                        notifyChange("Edit CAPS center tap");
                        renderInspector();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
        } else if (isAltLayer()) {
            StateLayerSpec alt = currentKey.states.get("ALT");
            final EditText etOut = addInputInBox(box, "ALT Output", nonEmpty(currentKey.altChar, ""));
            final EditText etLbl = addInputInBox(box, "ALT Display Label (optional)", alt != null ? nonEmpty(alt.label, "") : "");
            theme.dialog(ctx, "Center Tap (ALT Layer)")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (isBinding || currentKey == null) return;
                        currentKey.altChar = emptyToNull(etOut.getText().toString());
                        String lb = emptyToNull(etLbl.getText().toString());
                        if (lb != null) getOrCreateAltState().label = lb;
                        else {
                            StateLayerSpec s = currentKey.states.get("ALT");
                            if (s != null) { s.label = null; cleanupAltStateIfEmpty(); }
                        }
                        notifyChange("Edit ALT center tap");
                        renderInspector();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
        } else {
            final EditText etOut = addInputInBox(box, "Output Character (BASE)", nonEmpty(currentKey.charVal, ""));
            final EditText etLbl = addInputInBox(box, "Display Label (optional)", nonEmpty(currentKey.label, ""));
            final EditText etFC = addInputInBox(box, "Cross Center Label Override (optional)", nonEmpty(currentKey.flickCenterLabel, ""));
            theme.dialog(ctx, "Center Tap (BASE Layer)")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (isBinding || currentKey == null) return;
                        currentKey.charVal = etOut.getText() != null ? etOut.getText().toString() : "";
                        currentKey.label = emptyToNull(etLbl.getText().toString());
                        currentKey.flickCenterLabel = emptyToNull(etFC.getText().toString().trim());
                        notifyChange("Edit BASE center tap");
                        renderInspector();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
        }
    }

    private void showLongPressActionDialog() {
        final String layerName = isShiftLayer() ? "SHIFT" : (isCapsLayer() ? "CAPS" : (isAltLayer() ? "ALT" : "BASE"));
        List<String> layerPops = getActiveLayerPopups();
        int popCnt = layerPops != null ? layerPops.size() : 0;
        String lpVal = currentKey.gestures.get("long_press");
        String[] opts = {
            "Edit Long-Press Gesture" + (lpVal != null && !lpVal.isEmpty() ? " (" + lpVal + ")" : ""),
            "Edit " + layerName + " Popups CSV (" + (layerPops == null ? "inherit" : String.valueOf(popCnt)) + ")"
        };
        theme.dialog(getContext(), "Long-Press Action")
            .setItems(opts, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) {
                        showEditGestureDialog("long_press");
                    } else {
                        List<String> cur = getActiveLayerPopups();
                        List<String> safe = cur != null ? new ArrayList<>(cur) : new ArrayList<String>();
                        if (isShiftLayer()) {
                            showBulkPopupDialog("SHIFT Popups", safe, new PopupListSetter() {
                                @Override public void set(List<String> list) { currentKey.shiftPopup = list; }
                            });
                        } else if (isCapsLayer()) {
                            showBulkPopupDialog("CAPS Popups", safe, new PopupListSetter() {
                                @Override public void set(List<String> list) { currentKey.capsPopup = list; }
                            });
                        } else if (isAltLayer()) {
                            showBulkPopupDialog("ALT Popups", safe, new PopupListSetter() {
                                @Override public void set(List<String> list) {
                                    if (list != null) getOrCreateAltState().popup = list;
                                    else {
                                        StateLayerSpec s = currentKey.states.get("ALT");
                                        if (s != null) { s.popup = null; cleanupAltStateIfEmpty(); }
                                    }
                                }
                            });
                        } else {
                            showBulkPopupDialog("Long-Press Popups", safe, new PopupListSetter() {
                                @Override public void set(List<String> list) {
                                    currentKey.popup = list != null ? list : new ArrayList<String>();
                                }
                            });
                        }
                    }
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void showQuickFillFlickDialog() {
        Context ctx = getContext();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(8), theme.dp(14), theme.dp(8));
        box.addView(theme.label(ctx, "Configure any subset of 5 directions in one step (enables native Cross Popup on touch):", 11.5f, false, theme.textSecondary));
        final EditText etC = addInputInBox(box, "\u2022 Center Label Override (blank = key label)", nonEmpty(currentKey.flickCenterLabel, ""));
        final EditText etL = addInputInBox(box, "\u2190 Slide Left", nonEmpty(currentKey.gestures.get("slide_left"), ""));
        final EditText etU = addInputInBox(box, "\u2191 Slide Up", nonEmpty(currentKey.gestures.get("slide_up"), ""));
        final EditText etR = addInputInBox(box, "\u2192 Slide Right", nonEmpty(currentKey.gestures.get("slide_right"), ""));
        final EditText etD = addInputInBox(box, "\u2193 Slide Down", nonEmpty(currentKey.gestures.get("slide_down"), ""));

        theme.dialog(ctx, "5-Way Flick Quick Fill")
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Apply", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (isBinding || currentKey == null) return;
                    currentKey.flickCenterLabel = emptyToNull(etC.getText().toString().trim());
                    applyFlickDirQuick("slide_left", etL.getText().toString());
                    applyFlickDirQuick("slide_up", etU.getText().toString());
                    applyFlickDirQuick("slide_right", etR.getText().toString());
                    applyFlickDirQuick("slide_down", etD.getText().toString());
                    boolean hasAnyFlick = !nonEmpty(currentKey.gestures.get("slide_left"), "").isEmpty()
                        || !nonEmpty(currentKey.gestures.get("slide_up"), "").isEmpty()
                        || !nonEmpty(currentKey.gestures.get("slide_right"), "").isEmpty()
                        || !nonEmpty(currentKey.gestures.get("slide_down"), "").isEmpty();
                    currentKey.flickPopup = hasAnyFlick;
                    if (hasAnyFlick) {
                        if (currentKey.popupTiming == null || currentKey.popupTiming.isEmpty()) {
                            currentKey.popupTiming = "ON_TOUCH";
                        }
                        if (currentKey.multiTouch == null) {
                            currentKey.multiTouch = Boolean.FALSE;
                        }
                    }
                    notifyChange("Configure 5-way flick key");
                    renderInspector();
                }
            })
            .setNeutralButton("Clear Cross", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (isBinding || currentKey == null) return;
                    currentKey.flickPopup = false;
                    currentKey.flickCenterLabel = null;
                    for (String p : new String[] {"slide_left", "slide_up", "slide_right", "slide_down"}) {
                        currentKey.gestures.remove(p);
                        currentKey.gestureMeta.remove(p);
                    }
                    notifyChange("Clear 5-way flick directions");
                    renderInspector();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void applyFlickDirQuick(String prop, String val) {
        if (val == null || val.isEmpty()) {
            currentKey.gestures.remove(prop);
            currentKey.gestureMeta.remove(prop);
        } else {
            currentKey.gestures.put(prop, val);
        }
    }

    private void showAdvancedStateLayerPicker() {
        final Context ctx = getContext();
        final String[] names = {"SHIFT", "SHIFTED", "CAPS_LOCK", "CAPS", "ALT", "Custom State..."};
        theme.dialog(ctx, "Edit Key State Override")
            .setItems(names, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == names.length - 1) {
                        final EditText et = theme.editText(ctx, "e.g. SUB_CATEGORY_2 or META", "", true);
                        theme.dialog(ctx, "Custom State Key")
                            .setView(et)
                            .setPositiveButton("Next", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface dd, int ww) {
                                    String st = et.getText() != null ? et.getText().toString().trim().toUpperCase(Locale.ROOT) : "";
                                    if (!st.isEmpty()) showEditStateLayerDialog(st);
                                }
                            }).setNegativeButton("Cancel", null).show();
                    } else {
                        showEditStateLayerDialog(names[which]);
                    }
                }
            }).show();
    }

    private void showEditStateLayerDialog(final String stateName) {
        Context ctx = getContext();
        StateLayerSpec cur = currentKey.states.get(stateName);
        if (cur == null) cur = new StateLayerSpec();

        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(8), theme.dp(14), theme.dp(8));
        final EditText etCh = addInputInBox(box, "char", nonEmpty(cur.charVal, ""));
        final EditText etLb = addInputInBox(box, "label", nonEmpty(cur.label, ""));
        final EditText etKc = addInputInBox(box, "keycode", nonEmpty(cur.keycode, ""));
        final EditText etIn = addInputInBox(box, "intention (DECODE / COMMIT)", nonEmpty(cur.intention, ""));
        final EditText etPop = addInputInBox(box, "popup (comma-separated tokens)", cur.popup != null ? join(", ", cur.popup) : "");
        final EditText etPlb = addInputInBox(box, "popup_labels (comma-separated)", cur.popupLabels != null ? join(", ", cur.popupLabels) : "");
        final EditText etPkc = addInputInBox(box, "popup_keycode", nonEmpty(cur.popupKeycode, ""));
        String stPIntVal = "";
        if (cur.popupIntention instanceof List) {
            stPIntVal = join(", ", (List<?>) cur.popupIntention);
        } else if (cur.popupIntention instanceof JSONArray) {
            stPIntVal = join(", ", jsonArrToList((JSONArray) cur.popupIntention));
        } else if (cur.popupIntention != null) {
            stPIntVal = String.valueOf(cur.popupIntention);
        }
        final EditText etPin = addInputInBox(box, "popup_intention", stPIntVal);

        theme.dialog(ctx, "states." + stateName)
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (isBinding || currentKey == null) return;
                    StateLayerSpec ns = new StateLayerSpec();
                    ns.charVal = emptyToNull(etCh.getText().toString().trim());
                    ns.label = emptyToNull(etLb.getText().toString().trim());
                    ns.keycode = emptyToNull(etKc.getText().toString().trim());
                    ns.intention = emptyToNull(etIn.getText().toString().trim());
                    String pRaw = etPop.getText().toString().trim();
                    if (!pRaw.isEmpty()) ns.popup = splitList(pRaw);
                    String plRaw = etPlb.getText().toString().trim();
                    if (!plRaw.isEmpty()) ns.popupLabels = splitList(plRaw);
                    ns.popupKeycode = emptyToNull(etPkc.getText().toString().trim());
                    String pinRaw = etPin.getText() != null ? etPin.getText().toString().trim() : "";
                    if (pinRaw.isEmpty()) ns.popupIntention = null;
                    else if (pinRaw.contains(",")) ns.popupIntention = splitList(pinRaw);
                    else ns.popupIntention = pinRaw;
                    currentKey.states.put(stateName, ns);
                    notifyChange("Edit states." + stateName);
                    renderInspector();
                }
            })
            .setNeutralButton("Remove", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (isBinding || currentKey == null) return;
                    currentKey.states.remove(stateName);
                    notifyChange("Remove states." + stateName);
                    renderInspector();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private interface PopupListSetter {
        void set(List<String> list);
        default void onClickDummy() {}
    }

    private void addPopupListCard(LinearLayout parent, String title, final List<String> list, final boolean nullableInherit, final PopupListSetter setter) {
        final Context ctx = getContext();
        LinearLayout card = theme.card(ctx, 10);
        LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = theme.dp(6);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        String countTxt = (list == null) ? "inherit" : String.valueOf(list.size());
        TextView t = theme.label(ctx, title + " (" + countTxt + ")", 12.5f, true, theme.textPrimary);
        t.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(t);

        if (nullableInherit && list != null) {
            TextView rst = theme.pillButton(ctx, "Inherit", false);
            rst.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    setter.set(null);
                    notifyChange("Reset to inherit");
                    renderInspector();
                }
            });
            LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.rightMargin = theme.dp(4);
            hdr.addView(rst, rlp);
        }

        final List<String> safeList = list != null ? new ArrayList<>(list) : new ArrayList<String>();
        TextView addBtn = theme.actionChip(ctx, "add", "Add", false, new OnClickListener() {
            @Override public void onClick(View v) { showEditPopupItemDialog(safeList, -1, setter); }
        });
        addBtn.setTextSize(11f);
        addBtn.setPadding(theme.dp(8), theme.dp(4), theme.dp(9), theme.dp(4));
        TextView bulkBtn = theme.actionChip(ctx, "edit", "Edit CSV", false, new OnClickListener() {
            @Override public void onClick(View v) { showBulkPopupDialog(title, safeList, setter); }
        });
        bulkBtn.setTextSize(11f);
        bulkBtn.setPadding(theme.dp(8), theme.dp(4), theme.dp(9), theme.dp(4));
        LayoutParams bp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.leftMargin = theme.dp(4);
        hdr.addView(addBtn);
        hdr.addView(bulkBtn, bp);
        card.addView(hdr);

        if (list != null && !list.isEmpty()) {
            HorizontalScrollView hs = new HorizontalScrollView(ctx);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout strip = new LinearLayout(ctx);
            strip.setOrientation(HORIZONTAL);
            strip.setPadding(0, theme.dp(6), 0, 0);
            for (int i = 0; i < list.size(); i++) {
                final int idx = i;
                TextView p = theme.pillButton(ctx, (i + 1) + ": " + list.get(i), false);
                p.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) { showEditPopupItemDialog(safeList, idx, setter); }
                });
                LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = theme.dp(5);
                strip.addView(p, lp);
            }
            hs.addView(strip);
            card.addView(hs);
        }
        parent.addView(card, clp);
    }

    private void showEditPopupItemDialog(final List<String> srcList, final int index, final PopupListSetter setter) {
        final Context ctx = getContext();
        final EditText et = theme.editText(ctx, "Character or combining mark (e.g. \u00e1, \u25cc\u0301)", index >= 0 ? srcList.get(index) : "", true);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(8), theme.dp(14), theme.dp(8));
        box.addView(et);
        box.addView(theme.actionChip(ctx, "add", "Pick Combining Mark...", false, new OnClickListener() {
            @Override public void onClick(View v) { showSymbolPickerDialog(et); }
        }));

        StudioUiTheme.SheetBuilder b = theme.dialog(ctx, index >= 0 ? "Edit Popup #" + (index + 1) : "Add Popup Token")
            .setView(box)
            .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String val = et.getText() != null ? et.getText().toString() : "";
                    if (val.isEmpty()) return;
                    List<String> updated = new ArrayList<>(srcList);
                    if (index >= 0 && index < updated.size()) updated.set(index, val);
                    else updated.add(val);
                    setter.set(updated);
                    notifyChange("Edit popup item");
                    renderInspector();
                }
            })
            .setNegativeButton("Cancel", null);
        if (index >= 0) {
            b.setNeutralButton("Delete", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    List<String> updated = new ArrayList<>(srcList);
                    updated.remove(index);
                    setter.set(updated);
                    notifyChange("Delete popup item");
                    renderInspector();
                }
            });
        }
        b.show();
    }

    private void showBulkPopupDialog(String title, List<String> srcList, final PopupListSetter setter) {
        Context ctx = getContext();
        final EditText et = theme.editText(ctx, "Comma or space separated items (empty clears to [] list)", join(", ", srcList), false);
        et.setMinLines(3);
        theme.dialog(ctx, "Edit List: " + title)
            .setView(et)
            .setPositiveButton("Apply", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    setter.set(splitList(et.getText().toString()));
                    notifyChange("Bulk edit list");
                    renderInspector();
                }
            })
            .setNeutralButton("Clear List", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    setter.set(new ArrayList<String>());
                    notifyChange("Clear list");
                    renderInspector();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void showEditDynEntryDialog(final InlineDynEntry entry, final int editIdx) {
        Context ctx = getContext();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(8), theme.dp(14), theme.dp(8));
        final EditText etMode = addInputInBox(box, "When Mode (optional, e.g. alt)", entry.mode);
        final EditText etAfter = addInputInBox(box, "After Trigger(s) (comma-separated for group)", join(", ", entry.effectiveSuffixes()));
        final EditText etRegex = addInputInBox(box, "Suffix Regex (optional, e.g. ([aei])o$)", entry.suffixRegex);
        final EditText etPress = addInputInBox(box, "Base Output (set / press)", entry.press);
        final EditText etLbl = addInputInBox(box, "Base Label Override", entry.label);
        final EditText etShPress = addInputInBox(box, "Shift Output (shift)", entry.shiftPress);
        final EditText etShLbl = addInputInBox(box, "Shift Label (shift_label)", entry.shiftLabel);
        final EditText etPop = addInputInBox(box, "Base Popups (popup)", join(", ", entry.popups));
        final EditText etPlbl = addInputInBox(box, "Base Popup Labels (popup_labels)", join(", ", entry.popupLabels));
        final EditText etShPop = addInputInBox(box, "Shift Popups (shift_popup)", join(", ", entry.shiftPopups));
        final EditText etShPlbl = addInputInBox(box, "Shift Popup Labels (shift_popup_labels)", join(", ", entry.shiftPopupLabels));
        final EditText etPri = addInputInBox(box, "Priority (integer)", String.valueOf(entry.priority));
        final CheckBox cbAc = new CheckBox(ctx);
        cbAc.setText("Auto-Case Shift Variants (auto_case)");
        cbAc.setTextColor(theme.textPrimary);
        cbAc.setChecked(entry.autoCase);
        box.addView(cbAc);

        StudioUiTheme.SheetBuilder b = theme.dialog(ctx, editIdx >= 0 ? "Edit Key Dynamic Override" : "Add Key Dynamic Override")
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (isBinding || currentKey == null) return;
                    InlineDynEntry ne = new InlineDynEntry();
                    ne.mode = etMode.getText().toString().trim();
                    ne.suffixes = StudioDynamicBuilder.parseTriggerGroupText(etAfter.getText().toString());
                    ne.suffix = ne.suffixes.size() == 1 ? ne.suffixes.get(0) : "";
                    ne.suffixRegex = etRegex.getText() != null ? etRegex.getText().toString() : "";
                    ne.press = etPress.getText().toString();
                    ne.label = etLbl.getText().toString();
                    ne.shiftPress = etShPress.getText().toString();
                    ne.shiftLabel = etShLbl.getText().toString();
                    ne.popups = splitList(etPop.getText().toString());
                    ne.popupLabels = splitList(etPlbl.getText().toString());
                    ne.shiftPopups = splitList(etShPop.getText().toString());
                    ne.shiftPopupLabels = splitList(etShPlbl.getText().toString());
                    ne.autoCase = cbAc.isChecked();
                    ne.replacePrefix = entry.replacePrefix;
                    try { ne.priority = Integer.parseInt(etPri.getText().toString().trim()); }
                    catch (NumberFormatException ignored) { ne.priority = 0; }

                    List<InlineDynEntry> all = parseInlineDynamicEntries(currentKey.dynamicSpec);
                    if (editIdx >= 0 && editIdx < all.size()) all.set(editIdx, ne);
                    else all.add(ne);
                    currentKey.dynamicSpec = serializeInlineDynamicEntries(all);
                    notifyChange("Save key dynamic override");
                    renderInspector();
                }
            })
            .setNegativeButton("Cancel", null);
        if (editIdx >= 0) {
            b.setNeutralButton("Delete", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (isBinding || currentKey == null) return;
                    List<InlineDynEntry> all = parseInlineDynamicEntries(currentKey.dynamicSpec);
                    if (editIdx < all.size()) all.remove(editIdx);
                    currentKey.dynamicSpec = serializeInlineDynamicEntries(all);
                    notifyChange("Delete key dynamic override");
                    renderInspector();
                }
            });
        }
        b.show();
    }

    private void showDynamicSamplesDialog() {
        Context ctx = getContext();
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> en : currentKey.dynamicSamples.entrySet()) {
            sb.append(en.getKey()).append("=").append(en.getValue()).append("\n");
        }
        final EditText et = theme.editText(ctx, "Lines like BASE=\u25cc or default=x", sb.toString(), false);
        et.setMinLines(4);
        theme.dialog(ctx, "Dynamic Sample Previews")
            .setView(et)
            .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (isBinding || currentKey == null) return;
                    Map<String, String> out = new LinkedHashMap<>();
                    for (String line : et.getText().toString().split("\\r?\\n")) {
                        int eq = line.indexOf('=');
                        if (eq > 0) out.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                    }
                    currentKey.dynamicSamples = out;
                    notifyChange("Edit dynamic samples");
                    renderInspector();
                }
            }).setNegativeButton("Cancel", null).show();
    }

    // --- Inline dynamic serializer/parser ---

    private static List<InlineDynEntry> parseInlineDynamicEntries(Object dynSpec) {
        List<InlineDynEntry> out = new ArrayList<>();
        if (dynSpec == null) return out;
        if (dynSpec instanceof JSONObject) {
            JSONObject obj = (JSONObject) dynSpec;
            boolean defAc = obj.optBoolean("auto_case", false);
            int defPri = obj.optInt("priority", 0);
            for (String ak : new String[] {"after", "suffixes"}) {
                JSONObject after = obj.optJSONObject(ak);
                if (after != null) {
                    Iterator<String> it = after.keys();
                    while (it.hasNext()) {
                        String sfx = it.next();
                        InlineDynEntry e = entryFromValue(after.opt(sfx), StudioDynamicBuilder.readRuleMode(obj), sfx, defAc, defPri);
                        if (e != null) out.add(e);
                    }
                }
            }
            for (String mk : new String[] {"modes", "when_modes"}) {
                JSONObject modes = obj.optJSONObject(mk);
                if (modes != null) {
                    Iterator<String> it = modes.keys();
                    while (it.hasNext()) {
                        String m = it.next();
                        Object mVal = modes.opt(m);
                        if (mVal instanceof JSONObject && (((JSONObject) mVal).has("after") || ((JSONObject) mVal).has("suffixes") || ((JSONObject) mVal).has("rules"))) {
                            JSONObject mo = (JSONObject) mVal;
                            boolean mAc = mo.optBoolean("auto_case", defAc);
                            int mPri = mo.optInt("priority", defPri);
                            for (String sak : new String[] {"after", "suffixes"}) {
                                JSONObject ma = mo.optJSONObject(sak);
                                if (ma != null) {
                                    Iterator<String> ait = ma.keys();
                                    while (ait.hasNext()) {
                                        String sfx = ait.next();
                                        InlineDynEntry e = entryFromValue(ma.opt(sfx), m, sfx, mAc, mPri);
                                        if (e != null) out.add(e);
                                    }
                                }
                            }
                            JSONArray subR = mo.optJSONArray("rules");
                            if (subR != null) {
                                for (int i = 0; i < subR.length(); i++) {
                                    JSONObject ro = subR.optJSONObject(i);
                                    if (ro != null) {
                                        InlineDynEntry e = entryFromValue(ro, m, "", mAc, mPri);
                                        if (e != null) {
                                            e.suffixes = StudioDynamicBuilder.readRuleSuffixes(ro);
                                            e.suffixRegex = StudioDynamicBuilder.readRuleSuffixRegex(ro);
                                            e.suffix = e.suffixes.size() == 1 ? e.suffixes.get(0) : "";
                                            out.add(e);
                                        }
                                    }
                                }
                            }
                        } else {
                            InlineDynEntry e = entryFromValue(mVal, m, "", defAc, defPri);
                            if (e != null) out.add(e);
                        }
                    }
                }
            }
            JSONArray rules = obj.optJSONArray("rules");
            if (rules != null) {
                for (int i = 0; i < rules.length(); i++) {
                    JSONObject ro = rules.optJSONObject(i);
                    if (ro != null) {
                        InlineDynEntry e = entryFromValue(ro, StudioDynamicBuilder.readRuleMode(ro), "", defAc, defPri);
                        if (e != null) {
                            e.suffixes = StudioDynamicBuilder.readRuleSuffixes(ro);
                            e.suffixRegex = StudioDynamicBuilder.readRuleSuffixRegex(ro);
                            e.suffix = e.suffixes.size() == 1 ? e.suffixes.get(0) : "";
                            out.add(e);
                        }
                    }
                }
            }
            if (!obj.has("after") && !obj.has("suffixes") && !obj.has("modes") && !obj.has("when_modes") && rules == null) {
                InlineDynEntry e = entryFromValue(obj, StudioDynamicBuilder.readRuleMode(obj), "", defAc, defPri);
                if (e != null) {
                    e.suffixes = StudioDynamicBuilder.readRuleSuffixes(obj);
                    e.suffixRegex = StudioDynamicBuilder.readRuleSuffixRegex(obj);
                    e.suffix = e.suffixes.size() == 1 ? e.suffixes.get(0) : "";
                    out.add(e);
                }
            }
        } else if (dynSpec instanceof JSONArray) {
            JSONArray arr = (JSONArray) dynSpec;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject ro = arr.optJSONObject(i);
                if (ro != null) {
                    InlineDynEntry e = entryFromValue(ro, StudioDynamicBuilder.readRuleMode(ro), "", ro.optBoolean("auto_case", false), ro.optInt("priority", 0));
                    if (e != null) {
                        e.suffixes = StudioDynamicBuilder.readRuleSuffixes(ro);
                        e.suffixRegex = StudioDynamicBuilder.readRuleSuffixRegex(ro);
                        e.suffix = e.suffixes.size() == 1 ? e.suffixes.get(0) : "";
                        out.add(e);
                    }
                }
            }
        }
        return out;
    }

    private static InlineDynEntry entryFromValue(Object val, String mode, String suffix, boolean defAc, int defPri) {
        InlineDynEntry e = new InlineDynEntry();
        e.mode = mode != null ? mode : "";
        e.suffix = suffix != null ? suffix : "";
        e.autoCase = defAc;
        e.priority = defPri;
        if (val instanceof String) {
            e.press = (String) val;
            return e;
        }
        if (val instanceof JSONArray) {
            JSONArray pa = (JSONArray) val;
            for (int i = 0; i < pa.length(); i++) e.popups.add(pa.optString(i, ""));
            return e;
        }
        if (val instanceof JSONObject) {
            JSONObject o = (JSONObject) val;
            e.press = o.has("press") ? o.optString("press", "") : (o.has("char") ? o.optString("char", "") : o.optString("set", ""));
            e.label = o.optString("label", "");
            e.shiftPress = o.has("shift_press") ? o.optString("shift_press", "") : (o.has("shift_char") ? o.optString("shift_char", "") : o.optString("shift", ""));
            e.shiftLabel = o.optString("shift_label", "");
            e.autoCase = o.optBoolean("auto_case", defAc);
            e.replacePrefix = o.optBoolean("replace_prefix", false);
            e.priority = o.optInt("priority", defPri);
            e.popups = jsonArrToList(o.has("popups") ? o.optJSONArray("popups") : o.optJSONArray("popup"));
            e.popupLabels = jsonArrToList(o.optJSONArray("popup_labels"));
            e.shiftPopups = jsonArrToList(o.has("shift_popups") ? o.optJSONArray("shift_popups") : o.optJSONArray("shift_popup"));
            e.shiftPopupLabels = jsonArrToList(o.optJSONArray("shift_popup_labels"));
            return e;
        }
        return null;
    }

    private static Object serializeInlineDynamicEntries(List<InlineDynEntry> entries) {
        if (entries == null || entries.isEmpty()) return null;
        try {
            JSONObject root = new JSONObject();
            JSONObject after = new JSONObject();
            JSONObject modes = new JSONObject();
            JSONArray extraRules = new JSONArray();
            for (InlineDynEntry e : entries) {
                JSONObject eo = new JSONObject();
                if (!e.press.isEmpty()) eo.put("press", e.press);
                if (!e.label.isEmpty()) eo.put("label", e.label);
                if (!e.shiftPress.isEmpty()) eo.put("shift_press", e.shiftPress);
                if (!e.shiftLabel.isEmpty()) eo.put("shift_label", e.shiftLabel);
                if (!e.popups.isEmpty()) eo.put("popups", new JSONArray(e.popups));
                if (!e.popupLabels.isEmpty()) eo.put("popup_labels", new JSONArray(e.popupLabels));
                if (!e.shiftPopups.isEmpty()) eo.put("shift_popups", new JSONArray(e.shiftPopups));
                if (!e.shiftPopupLabels.isEmpty()) eo.put("shift_popup_labels", new JSONArray(e.shiftPopupLabels));
                if (e.autoCase) eo.put("auto_case", true);
                if (e.replacePrefix) eo.put("replace_prefix", true);
                if (e.priority != 0) eo.put("priority", e.priority);

                List<String> sfxList = e.effectiveSuffixes();
                if (e.mode.isEmpty() && e.suffixRegex.isEmpty() && sfxList.size() == 1 && !after.has(sfxList.get(0))) {
                    after.put(sfxList.get(0), eo);
                } else if (!e.mode.isEmpty() && e.suffixRegex.isEmpty() && sfxList.isEmpty() && !modes.has(e.mode)) {
                    modes.put(e.mode, eo);
                } else {
                    if (!e.mode.isEmpty()) eo.put("when_mode", e.mode);
                    StudioDynamicBuilder.writeRuleSuffixes(eo, sfxList);
                    StudioDynamicBuilder.writeRuleSuffixRegex(eo, e.suffixRegex);
                    extraRules.put(eo);
                }
            }
            if (after.length() > 0) root.put("after", after);
            if (modes.length() > 0) root.put("modes", modes);
            if (extraRules.length() > 0) root.put("rules", extraRules);
            return root;
        } catch (Throwable t) {
            return null;
        }
    }

    // --- Helpers ---

    private void applyWeightStr(String v) {
        if (currentKey == null) return;
        String s = v != null ? v.trim() : "";
        if (s.isEmpty()) {
            currentKey.weight = null;
        } else {
            try {
                double w = Double.parseDouble(s);
                if (!Double.isFinite(w) || w <= 0.0) return;
                currentKey.weight = w;
            } catch (NumberFormatException ignored) {
                return;
            }
        }
        notifyChange("Edit weight");
    }

    private EditText addInputInBox(LinearLayout box, String title, String val) {
        TextView tv = theme.label(box.getContext(), title, 11.5f, true, theme.textSecondary);
        tv.setPadding(0, theme.dp(6), 0, theme.dp(2));
        box.addView(tv);
        EditText et = theme.editText(box.getContext(), "", val, true);
        box.addView(et);
        return et;
    }

    private interface StrSetter {
        void set(String v);
    }

    private EditText addLabeledInput(LinearLayout parent, String title, String val, final StrSetter onChange) {
        return addLabeledInputWithHint(parent, title, "", val, onChange);
    }

    private EditText addLabeledInputWithHint(LinearLayout parent, String title, String hint, String val, final StrSetter onChange) {
        Context ctx = getContext();
        TextView tv = theme.label(ctx, title, 11.5f, true, theme.textSecondary);
        tv.setPadding(0, theme.dp(4), 0, theme.dp(2));
        parent.addView(tv);
        final EditText et = theme.editText(ctx, hint != null ? hint : "", val, true);
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (isBinding || currentKey == null) return;
                onChange.set(s != null ? s.toString() : "");
            }
        });
        parent.addView(et);
        return et;
    }

    private void notifyChange(String reason) {
        if (!isBinding && currentKey != null && listener != null) {
            listener.onKeyMutated(reason);
        }
    }

    private static List<String> jsonArrToList(JSONArray arr) {
        List<String> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) out.add(arr.optString(i, ""));
        }
        return out;
    }

    private static List<String> splitList(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        String[] parts = raw.contains(",") ? raw.split(",") : raw.trim().split("\\s+");
        for (String p : parts) {
            String t = p.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private static String join(String sep, List<?> items) {
        if (items == null || items.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(String.valueOf(items.get(i)));
        }
        return sb.toString();
    }

    private static String nonEmpty(String s, String def) {
        return (s != null && !s.isEmpty()) ? s : def;
    }

    private static String emptyToNull(String s) {
        return (s == null || s.trim().isEmpty()) ? null : s;
    }
}
