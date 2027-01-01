package com.custom.gboard.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import com.custom.gboard.StudioFontManager;
import com.custom.gboard.StudioFontManager.FontEntry;
import com.custom.gboard.StudioJsonCodec;
import com.custom.gboard.StudioLayoutModel.ConditionSpec;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioRuleEngine;
import com.custom.gboard.StudioStore;
import com.custom.gboard.StudioTextUtils;
import com.custom.gboard.StudioValidator;
import com.custom.gboard.StudioXmlExporter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public final class LayoutSettingsView extends LinearLayout {

    public interface Listener {
        void onSpecMutated(String reason);
        void onSpecReplaced(LayoutSpec newSpec, String reason);
        void onRequestImportFont(LayoutSpec spec);
    }

    public static final int MODE_SETTINGS = 0;
    public static final int MODE_DYNAMIC = 1;
    public static final int MODE_JSON = 2;

    private static final String[] KEYBOARD_CLASS_PRESETS = {
        "com.custom.gboard.CustomStudioPrimeKeyboard",
        "com.custom.gboard.CustomStudioJapanesePrimeKeyboard",
        "com.custom.gboard.CustomStudioNumberModePrimeKeyboard",
        "com.custom.gboard.CustomDynamicPrimeKeyboard",
        "com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard",
        "com.google.android.apps.inputmethod.latin.keyboard.LatinNumberKeyboard"
    };

    private static final String[] STATE_MASK_TOKENS = {
        "NONE", "LOCK_KEYBOARD", "CAPS_LOCK", "SHIFT", "ALT"
    };

    private static final String[] LANG_PRESETS = {
        "en-GB", "en-US", "fr-FR", "de-DE", "es-ES", "it-IT", "vai", "bn-IN", "lzz"
    };

    private final StudioUiTheme theme;
    private final Listener listener;
    private final LinearLayout bodyContainer;

    private LayoutSpec spec;
    private int viewMode = MODE_SETTINGS;
    private int jsonFormatMode = 0; // 0=Clean, 1=Studio Meta, 2=Moshi
    private boolean isBinding = false;
    private boolean engExpanded = false;
    private boolean rawJsonDirty = false;
    private String lastRenderedJson = "";
    private final String[] previewCtxState = new String[] {""};
    private final String[] previewModeState = new String[] {""};
    private final boolean[] previewShiftState = new boolean[] {false};
    private EditText variantSlugEt;
    private EditText internalIdEt;

    public LayoutSettingsView(Context ctx, StudioUiTheme theme, Listener listener) {
        super(ctx);
        this.theme = theme;
        this.listener = listener;
        setOrientation(VERTICAL);
        setBackgroundColor(theme.bgPage);

        ScrollView sv = new ScrollView(ctx);
        sv.setLayoutParams(new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        bodyContainer = new LinearLayout(ctx);
        bodyContainer.setOrientation(VERTICAL);
        int p = theme.dp(12);
        bodyContainer.setPadding(p, p, p, p);
        sv.addView(bodyContainer);
        addView(sv);
    }

    public void bind(LayoutSpec spec, boolean rawJsonMode) {
        bindMode(spec, rawJsonMode ? MODE_JSON : MODE_SETTINGS);
    }

    public boolean isRawJsonDirty() {
        return viewMode == MODE_JSON && rawJsonDirty;
    }

    public void clearRawJsonDirty() {
        this.rawJsonDirty = false;
    }

    public void bindMode(LayoutSpec spec, int mode) {
        this.spec = spec;
        this.viewMode = mode;
        this.rawJsonDirty = false;
        render();
    }

    public void render() {
        bodyContainer.removeAllViews();
        if (spec == null) return;
        isBinding = true;
        try {
            if (viewMode == MODE_DYNAMIC) {
                renderDynamicRulesMode();
            } else if (viewMode == MODE_JSON) {
                renderRawJsonMode();
            } else {
                renderSettingsMode();
            }
        } finally {
            isBinding = false;
        }
    }

    public void sanitizeIdentityFields() {
        if (spec == null) return;
        String cleanVar = StudioTextUtils.sanitizeAsciiSlug(spec.variant);
        String cleanName = StudioTextUtils.sanitizeAsciiSlug(spec.name);
        boolean changed = !cleanVar.equals(spec.variant) || !cleanName.equals(spec.name);
        spec.variant = cleanVar;
        spec.name = cleanName;
        boolean prevBind = isBinding;
        isBinding = true;
        try {
            if (variantSlugEt != null && !cleanVar.equals(variantSlugEt.getText().toString())) {
                variantSlugEt.setText(cleanVar);
            }
            if (internalIdEt != null && !cleanName.equals(internalIdEt.getText().toString())) {
                internalIdEt.setText(cleanName);
            }
        } finally {
            isBinding = prevBind;
        }
        if (changed) listener.onSpecMutated("Sanitize ASCII slugs");
    }

    // --- Tab 2: Settings ---

    private static final float[] CANDIDATE_SCALE_PRESETS = {0.75f, 0.90f, 1.00f, 1.15f, 1.30f, 1.50f};

    private void renderSettingsMode() {
        final Context ctx = getContext();

        // 1. General Identity & Language Card (Expanded by default)
        LinearLayout genBody = new LinearLayout(ctx);
        genBody.setOrientation(VERTICAL);

        addStrInput(genBody, theme.fieldLabel("Keyboard Name", "display_name"), spec.displayName, new Setter() {
            @Override public void set(String v) {
                spec.displayName = v;
                listener.onSpecMutated("Edit display_name");
            }
        });

        LinearLayout vnPair = new LinearLayout(ctx);
        vnPair.setOrientation(HORIZONTAL);
        LinearLayout vCol = new LinearLayout(ctx);
        vCol.setOrientation(VERTICAL);
        variantSlugEt = addSlugInput(vCol, theme.fieldLabel("Variant Slug", "variant"), spec.variant, new Setter() {
            @Override public void set(String v) {
                spec.variant = v.trim();
                listener.onSpecMutated("Edit variant");
            }
        });
        LayoutParams vlp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vlp.rightMargin = theme.dp(6);
        vnPair.addView(vCol, vlp);

        LinearLayout nCol = new LinearLayout(ctx);
        nCol.setOrientation(VERTICAL);
        internalIdEt = addSlugInput(nCol, theme.fieldLabel("Internal Identifier", "name"), spec.name, new Setter() {
            @Override public void set(String v) {
                spec.name = v.trim();
                listener.onSpecMutated("Edit name");
            }
        });
        vnPair.addView(nCol, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        genBody.addView(vnPair);

        addStrInput(genBody, theme.fieldLabel("Group / Variant Tag (optional)", "group_tag"),
            nonEmpty(spec.groupTag, ""), new Setter() {
                @Override public void set(String v) {
                    String t = v != null ? v.trim() : "";
                    spec.groupTag = t.isEmpty() ? null : t;
                    listener.onSpecMutated("Edit group_tag");
                }
            });

        addStrInput(genBody, theme.fieldLabel("Language Code", "language"), spec.language, new Setter() {
            @Override public void set(String v) {
                spec.language = v.trim();
                listener.onSpecMutated("Edit language");
            }
        });
        HorizontalScrollView lhs = new HorizontalScrollView(ctx);
        lhs.setHorizontalScrollBarEnabled(false);
        LinearLayout lStrip = new LinearLayout(ctx);
        lStrip.setOrientation(HORIZONTAL);
        lStrip.setPadding(0, theme.dp(4), 0, theme.dp(4));
        for (final String lpTag : LANG_PRESETS) {
            TextView pill = theme.pillButton(ctx, lpTag, lpTag.equalsIgnoreCase(spec.language));
            pill.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    spec.language = lpTag;
                    listener.onSpecMutated("Set language " + lpTag);
                    render();
                }
            });
            LayoutParams plp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.rightMargin = theme.dp(5);
            lStrip.addView(pill, plp);
        }
        lhs.addView(lStrip);
        genBody.addView(lhs);

        addStrInput(genBody, theme.fieldLabel("Spacebar Label (Language Text)", "SPACE.label"), getSpacebarLabel(spec), new Setter() {
            @Override public void set(String v) {
                setSpacebarLabel(spec, v);
                listener.onSpecMutated("Edit spacebar label");
            }
        });

        // Suggestion Text Scale Slider (0.50x to 2.00x, step 0.05) + preset chips
        final float clampedRatio = Math.max(0.50f, Math.min(2.00f, spec.candidateTextSizeRatio > 0f ? spec.candidateTextSizeRatio : 1.0f));
        LinearLayout ratioHdr = new LinearLayout(ctx);
        ratioHdr.setOrientation(HORIZONTAL);
        ratioHdr.setGravity(Gravity.CENTER_VERTICAL);
        ratioHdr.setPadding(0, theme.dp(8), 0, theme.dp(2));
        TextView ratioLbl = theme.label(ctx, theme.fieldLabel("Suggestion Text Scale", "candidate_text_size_ratio"), 11.5f, true, theme.textSecondary);
        ratioLbl.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ratioHdr.addView(ratioLbl);
        final TextView ratioReadout = theme.label(ctx, String.format(Locale.US, "%.2fx", clampedRatio), 12f, true, theme.accent);
        ratioHdr.addView(ratioReadout);
        genBody.addView(ratioHdr);

        final SeekBar ratioBar = new SeekBar(ctx);
        theme.styleSeekBar(ratioBar);
        ratioBar.setMax(30); // (2.00 - 0.50) / 0.05
        ratioBar.setProgress(Math.round((clampedRatio - 0.50f) / 0.05f));
        ratioBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                float val = 0.50f + progress * 0.05f;
                ratioReadout.setText(String.format(Locale.US, "%.2fx", val));
                if (!isBinding && fromUser) {
                    spec.candidateTextSizeRatio = val;
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {
                if (isBinding) return;
                float val = 0.50f + sb.getProgress() * 0.05f;
                spec.candidateTextSizeRatio = val;
                listener.onSpecMutated("Set candidate ratio " + String.format(Locale.US, "%.2fx", val));
                render();
            }
        });
        genBody.addView(ratioBar);

        HorizontalScrollView rhs = new HorizontalScrollView(ctx);
        rhs.setHorizontalScrollBarEnabled(false);
        LinearLayout rStrip = new LinearLayout(ctx);
        rStrip.setOrientation(HORIZONTAL);
        rStrip.setPadding(0, theme.dp(3), 0, theme.dp(6));
        for (final float preset : CANDIDATE_SCALE_PRESETS) {
            boolean sel = Math.abs(spec.candidateTextSizeRatio - preset) < 0.025f;
            TextView pill = theme.pillButton(ctx, String.format(Locale.US, "%.2fx", preset), sel);
            pill.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    spec.candidateTextSizeRatio = preset;
                    listener.onSpecMutated("Set candidate ratio " + String.format(Locale.US, "%.2fx", preset));
                    render();
                }
            });
            LayoutParams plp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.rightMargin = theme.dp(5);
            rStrip.addView(pill, plp);
        }
        rhs.addView(rStrip);
        genBody.addView(rhs);

        LayoutParams swGap = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swGap.topMargin = theme.dp(6);
        genBody.addView(theme.switchRow(ctx,
            theme.fieldLabel("Suppress Auto-Correction", "suppress_autocorrect"),
            "Disable automatic word replacement while this layout is active",
            spec.suppressAutocorrect,
            new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean chk) {
                    if (isBinding) return;
                    spec.suppressAutocorrect = chk;
                    listener.onSpecMutated("Toggle suppress_autocorrect");
                }
            }), swGap);

        genBody.addView(theme.switchRow(ctx,
            theme.fieldLabel("Suppress Suggestion Strip", "suppress_suggestions"),
            "Hide suggestion commits when typing with this layout",
            spec.suppressSuggestions,
            new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean chk) {
                    if (isBinding) return;
                    spec.suppressSuggestions = chk;
                    listener.onSpecMutated("Toggle suppress_suggestions");
                }
            }), swGap);

        CheckBox cbUp = new CheckBox(ctx);
        cbUp.setText("Uppercase Shift Popups Automatically");
        cbUp.setTextColor(theme.textPrimary);
        cbUp.setChecked(spec.uppercasePopup);
        cbUp.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean chk) {
                if (isBinding) return;
                spec.uppercasePopup = chk;
                listener.onSpecMutated("Toggle uppercase_popup");
            }
        });
        genBody.addView(cbUp);

        CheckBox cbGes = new CheckBox(ctx);
        cbGes.setText("Enable Gesture Typing Handler");
        cbGes.setTextColor(theme.textPrimary);
        cbGes.setChecked(spec.gestureTyping);
        cbGes.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean chk) {
                if (isBinding) return;
                spec.gestureTyping = chk;
                listener.onSpecMutated("Toggle gesture_typing");
            }
        });
        genBody.addView(cbGes);

        genBody.addView(theme.label(ctx, "Note: Studio hosts Prime, Japanese Mozc, 9-Key NumberMode, and Dynamic layouts cleanly using matching CustomStudio* hosts.", 11.5f, false, theme.textSecondary));

        LinearLayout genCard = theme.collapsibleCard(ctx, "General Identity & Language",
            spec.language + " • " + spec.variant, true, genBody);
        bodyContainer.addView(genCard);

        // 1b. Typography & Custom Font (Per-Keyboard)
        LinearLayout fontCard = buildTypographyCard(ctx);
        LayoutParams fclp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fclp.topMargin = theme.dp(10);
        bodyContainer.addView(fontCard, fclp);

        // 1c. Promoted App & Input Auto-Rules Card
        LinearLayout autoCard = buildAutoRulesCard(ctx);
        LayoutParams aclp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aclp.topMargin = theme.dp(10);
        bodyContainer.addView(autoCard, aclp);

        // Gate developer-only metadata and <if> conditions behind Developer Schema Labels
        if (!StudioStore.isDevLabels(ctx)) {
            return;
        }

        // 2. Gboard Engine, States & Interpreters Card
        LinearLayout engBody = new LinearLayout(ctx);
        engBody.setOrientation(VERTICAL);

        TextView clsBtn = theme.actionChip(ctx, "tune", "Class: " + shortClass(spec.keyboardClass), false, new OnClickListener() {
            @Override public void onClick(View v) { showKeyboardClassPicker(); }
        });
        engBody.addView(clsBtn);

        addStateMaskRow(engBody, "initial_states", spec.initialStates, new Setter() {
            @Override public void set(String v) {
                spec.initialStates = v;
                listener.onSpecMutated("Edit initial_states");
            }
        });
        addStateMaskRow(engBody, "session_states", spec.sessionStates, new Setter() {
            @Override public void set(String v) {
                spec.sessionStates = v;
                listener.onSpecMutated("Edit session_states");
            }
        });
        addStateMaskRow(engBody, "persistent_states", nonEmpty(spec.persistentStates, ""), new Setter() {
            @Override public void set(String v) {
                spec.persistentStates = v.trim().isEmpty() ? null : v.trim();
                listener.onSpecMutated("Edit persistent_states");
            }
        });
        addStrInput(engBody, "persistent_states_pref_key", nonEmpty(spec.persistentStatesPrefKey, ""), new Setter() {
            @Override public void set(String v) {
                spec.persistentStatesPrefKey = v.trim().isEmpty() ? null : v.trim();
                listener.onSpecMutated("Edit persistent pref key");
            }
        });

        LinearLayout dynLayRow = new LinearLayout(ctx);
        dynLayRow.setOrientation(HORIZONTAL);
        dynLayRow.setGravity(Gravity.BOTTOM);
        LinearLayout dlCol = new LinearLayout(ctx);
        dlCol.setOrientation(VERTICAL);
        addStrInput(dlCol, theme.fieldLabel("Built-in Dynamic Script", "dynamic_layout"), nonEmpty(spec.dynamicLayout, ""), new Setter() {
            @Override public void set(String v) {
                spec.dynamicLayout = v.trim().isEmpty() ? null : v.trim();
                listener.onSpecMutated("Edit dynamic_layout");
            }
        });
        LayoutParams dlw = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dlw.rightMargin = theme.dp(6);
        dynLayRow.addView(dlCol, dlw);
        dynLayRow.addView(theme.actionChip(ctx, "search", "Browse (" + (theme.tokens != null ? theme.tokens.dynamicLayouts.size() : 0) + ")", false, new OnClickListener() {
            @Override public void onClick(View v) { showDynamicLayoutPicker(); }
        }));
        engBody.addView(dynLayRow);

        addStrInput(engBody, theme.fieldLabel("Custom Key Event Interpreter", "keyevent_interpreter"), nonEmpty(spec.keyeventInterpreter, ""), new Setter() {
            @Override public void set(String v) {
                spec.keyeventInterpreter = v.trim().isEmpty() ? null : v.trim();
                listener.onSpecMutated("Edit keyevent_interpreter");
            }
        });
        addStrInput(engBody, theme.fieldLabel("Physical Keyboard Language Tag", "pk_language_tag"), nonEmpty(spec.pkLanguageTag, ""), new Setter() {
            @Override public void set(String v) {
                spec.pkLanguageTag = v.trim().isEmpty() ? null : v.trim();
                listener.onSpecMutated("Edit pk_language_tag");
            }
        });
        addStrInput(engBody, theme.fieldLabel("Physical Keyboard Layout Type", "pk_layout_type"), nonEmpty(spec.pkLayoutType, ""), new Setter() {
            @Override public void set(String v) {
                spec.pkLayoutType = v.trim().isEmpty() ? null : v.trim();
                listener.onSpecMutated("Edit pk_layout_type");
            }
        });
        addStrInput(engBody, theme.fieldLabel("Recent Keys Category", "recent_key_type"), nonEmpty(spec.recentKeyType, ""), new Setter() {
            @Override public void set(String v) {
                spec.recentKeyType = v.trim().isEmpty() ? null : v.trim();
                listener.onSpecMutated("Edit recent_key_type");
            }
        });
        addStrInput(engBody, theme.fieldLabel("Recent Keys Layout", "recent_key_layout"), nonEmpty(spec.recentKeyLayout, ""), new Setter() {
            @Override public void set(String v) {
                spec.recentKeyLayout = v.trim().isEmpty() ? null : v.trim();
                listener.onSpecMutated("Edit recent_key_layout");
            }
        });

        String engSummary = shortClass(spec.keyboardClass)
            + (spec.dynamicLayout != null ? " • dyn:" + spec.dynamicLayout : "")
            + (!spec.motionEventHandlers.isEmpty() ? " • " + spec.motionEventHandlers.size() + " handlers" : "");
        LinearLayout engCard = theme.collapsibleCard(
            ctx, "Keyboard Class, States & IME Metadata", engSummary, engExpanded, engBody,
            new StudioUiTheme.ToggleCallback() {
                @Override public void onToggled(boolean expanded) { engExpanded = expanded; }
            });
        LayoutParams eclp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eclp.topMargin = theme.dp(10);
        bodyContainer.addView(engCard, eclp);

        // 3. Conditions Card (<if>)
        LinearLayout condBody = new LinearLayout(ctx);
        condBody.setOrientation(VERTICAL);
        condBody.addView(theme.actionChip(ctx, "add", "Add Condition", true, new OnClickListener() {
            @Override public void onClick(View v) { showEditConditionDialog(-1); }
        }));
        for (int i = 0; i < spec.conditions.size(); i++) {
            final int cIdx = i;
            ConditionSpec cs = spec.conditions.get(i);
            String desc = cs.ifExpr
                + (cs.scaling != null ? "  scaling=" + cs.scaling : "")
                + (cs.rows != null ? "  rows=" + cs.rows.length() : "");
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(theme.roundRect(theme.bgSurfaceAlt, 8f, theme.border, 0.7f));
            row.setPadding(theme.dp(10), theme.dp(7), theme.dp(8), theme.dp(7));
            TextView tv = theme.label(ctx, desc, 12f, false, theme.textPrimary);
            tv.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv);
            row.addView(theme.iconButton(ctx, "edit", "Edit", 26, theme.bgSurface, theme.textPrimary, theme.border, new OnClickListener() {
                @Override public void onClick(View v) { showEditConditionDialog(cIdx); }
            }));
            LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = theme.dp(6);
            condBody.addView(row, rlp);
        }
        LinearLayout condCard = theme.collapsibleCard(ctx, "Responsive Conditions (<if>)",
            spec.conditions.size() + " condition(s)", !spec.conditions.isEmpty(), condBody);
        bodyContainer.addView(condCard, eclp);
    }

    // --- Tab 1: Dedicated Dynamic Rules Workspace ---

    private void renderDynamicRulesMode() {
        final Context ctx = getContext();

        // 0. Pinned Live Sequence Preview Strip (Section 3.5)
        View liveStrip = StudioDynamicBuilder.buildLivePreviewStrip(
            ctx, theme, spec, null, -1, -1,
            previewCtxState, previewModeState, previewShiftState);
        LayoutParams lslp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lslp.bottomMargin = theme.dp(10);
        bodyContainer.addView(liveStrip, lslp);

        // 1. Global Dynamic Engine Options
        LinearLayout cfgCard = theme.card(ctx, 12);
        cfgCard.addView(theme.sectionTitle(ctx, "Dynamic Rule Engine Settings"));

        boolean autoCase = spec.dynamicRules != null && spec.dynamicRules.optBoolean("auto_case", false);
        LayoutParams swGap = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swGap.topMargin = theme.dp(6);
        cfgCard.addView(theme.switchRow(ctx, theme.fieldLabel("Auto-Case Shift Variants", "auto_case"),
            "Automatically generate uppercase shift rules", autoCase, new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean chk) {
                    if (isBinding) return;
                    try {
                        ensureDynRulesObj().put("auto_case", chk);
                        listener.onSpecMutated("Toggle dynamic_rules.auto_case");
                    } catch (Throwable ignored) {}
                }
            }), swGap);

        boolean rstSpace = spec.dynamicRules == null || spec.dynamicRules.optBoolean("reset_on_space", true);
        cfgCard.addView(theme.switchRow(ctx, theme.fieldLabel("Reset Context on Space", "reset_on_space"),
            "Clear dynamic buffer when Space is tapped", rstSpace, new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean chk) {
                    if (isBinding) return;
                    try {
                        ensureDynRulesObj().put("reset_on_space", chk);
                        listener.onSpecMutated("Toggle reset_on_space");
                    } catch (Throwable ignored) {}
                }
            }), swGap);

        boolean rstEnter = spec.dynamicRules == null || spec.dynamicRules.optBoolean("reset_on_enter", true);
        cfgCard.addView(theme.switchRow(ctx, theme.fieldLabel("Reset Context on Enter", "reset_on_enter"),
            "Clear dynamic buffer when Enter/Action is tapped", rstEnter, new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean chk) {
                    if (isBinding) return;
                    try {
                        ensureDynRulesObj().put("reset_on_enter", chk);
                        listener.onSpecMutated("Toggle reset_on_enter");
                    } catch (Throwable ignored) {}
                }
            }), swGap);

        boolean clrMode = spec.dynamicRules == null || spec.dynamicRules.optBoolean("clear_mode_on_type", true);
        cfgCard.addView(theme.switchRow(ctx, theme.fieldLabel("Clear Mode After Typing Key", "clear_mode_on_type"),
            "Return to default layer after one dynamic commit", clrMode, new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean chk) {
                    if (isBinding) return;
                    try {
                        ensureDynRulesObj().put("clear_mode_on_type", chk);
                        listener.onSpecMutated("Toggle clear_mode_on_type");
                    } catch (Throwable ignored) {}
                }
            }), swGap);
        bodyContainer.addView(cfgCard);

        LayoutParams gap = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gap.topMargin = theme.dp(10);

        // 1b. Fast Layer & Mode Mapper Banner Card
        LinearLayout quickCard = theme.card(ctx, 12);
        quickCard.setBackground(theme.roundRect(theme.bgKeyDynamic, 12f, theme.border, 0.8f));
        quickCard.addView(theme.label(ctx, "Fast Dynamic Key & Layer Builders", 13f, true, theme.okText));
        quickCard.addView(theme.label(ctx,
            "Map an entire Mode (Accents, Greek, Math) or After-context rule onto keys in seconds using presets, bulk text, or tapping mini-keys.",
            11.5f, false, theme.textSecondary));
        LinearLayout qBtns = new LinearLayout(ctx);
        qBtns.setOrientation(HORIZONTAL);
        LayoutParams qblp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qblp.topMargin = theme.dp(8);
        TextView fastLayerBtn = theme.actionChip(ctx, "auto_awesome", "Fast Layer / Rule Builder", true, new OnClickListener() {
            @Override public void onClick(View v) {
                StudioDynamicBuilder.openBatchLayerBuilder(ctx, theme, spec, "", "", -1, new StudioDynamicBuilder.OnApplied() {
                    @Override public void onApplied(String reason) {
                        listener.onSpecMutated(reason);
                        render();
                    }
                });
            }
        });
        LayoutParams flp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        flp.rightMargin = theme.dp(6);
        qBtns.addView(fastLayerBtn, flp);
        TextView fastRuleAfterBtn = theme.actionChip(ctx, "add", "+ Context After", false, new OnClickListener() {
            @Override public void onClick(View v) { showEditMapBucketDialog("after", null); }
        });
        qBtns.addView(fastRuleAfterBtn, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f));
        quickCard.addView(qBtns, qblp);
        bodyContainer.addView(quickCard, gap);

        // 1c. Class & Pattern Rules (dynamic_rules.patterns)
        final JSONArray patternsArr = StudioDynamicBuilder.getPatterns(spec);
        int pCount = patternsArr.length();
        LinearLayout patCard = theme.card(ctx, 12);
        LinearLayout pHdr = new LinearLayout(ctx);
        pHdr.setOrientation(HORIZONTAL);
        pHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView pTitle = theme.sectionTitle(ctx, "Class & Pattern Rules (patterns: " + pCount + ")");
        pTitle.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pHdr.addView(pTitle);
        patCard.addView(pHdr);
        patCard.addView(theme.label(ctx,
            "Define reusable trigger-class or parallel character-map rules. Expanded cleanly into runtime rules.",
            11.5f, false, theme.textSecondary));

        LinearLayout pBtns = new LinearLayout(ctx);
        pBtns.setOrientation(HORIZONTAL);
        LayoutParams pblp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pblp.topMargin = theme.dp(6);
        TextView addAppBtn = theme.actionChip(ctx, "add", "+ Append / Combining", true, new OnClickListener() {
            @Override public void onClick(View v) {
                StudioDynamicBuilder.openPatternRuleBuilderDialog(ctx, theme, spec, "append", -1,
                    new StudioDynamicBuilder.OnApplied() {
                        @Override public void onApplied(String reason) {
                            listener.onSpecMutated(reason);
                            render();
                        }
                    });
            }
        });
        LayoutParams papLp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        papLp.rightMargin = theme.dp(6);
        pBtns.addView(addAppBtn, papLp);

        TextView addMapBtn = theme.actionChip(ctx, "add", "+ Character Map", false, new OnClickListener() {
            @Override public void onClick(View v) {
                StudioDynamicBuilder.openPatternRuleBuilderDialog(ctx, theme, spec, "charmap", -1,
                    new StudioDynamicBuilder.OnApplied() {
                        @Override public void onApplied(String reason) {
                            listener.onSpecMutated(reason);
                            render();
                        }
                    });
            }
        });
        pBtns.addView(addMapBtn, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        patCard.addView(pBtns, pblp);

        for (int i = 0; i < pCount; i++) {
            final int pIdx = i;
            final JSONObject po = patternsArr.optJSONObject(i);
            if (po == null) continue;
            final String pType = po.optString("type", "append");
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(VERTICAL);
            row.setBackground(theme.roundRect(theme.bgPage, 8f, theme.border, 0.7f));
            row.setPadding(theme.dp(9), theme.dp(7), theme.dp(9), theme.dp(7));

            TextView badge = theme.badge(ctx, StudioDynamicBuilder.describePattern(po),
                theme.bgKeyDynamic, theme.okText);
            badge.setTextSize(11f);
            row.addView(badge);

            LinearLayout acts = new LinearLayout(ctx);
            acts.setOrientation(HORIZONTAL);
            acts.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            LayoutParams alps = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alps.topMargin = theme.dp(5);

            TextView flatBtn = theme.pillButton(ctx, "Flatten", false);
            flatBtn.setTextSize(10.5f);
            flatBtn.setPadding(theme.dp(9), theme.dp(4), theme.dp(9), theme.dp(4));
            flatBtn.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    StudioDynamicBuilder.compilePatternToFlatRules(spec, pIdx);
                    listener.onSpecMutated("Flatten pattern rule to flat rules");
                    render();
                }
            });
            LayoutParams actGap = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            actGap.rightMargin = theme.dp(5);
            acts.addView(flatBtn, actGap);

            View editB = theme.iconButton(ctx, "edit", "E", 26, theme.bgSurfaceAlt, theme.textPrimary, theme.border, new OnClickListener() {
                @Override public void onClick(View v) {
                    StudioDynamicBuilder.openPatternRuleBuilderDialog(ctx, theme, spec, pType, pIdx,
                        new StudioDynamicBuilder.OnApplied() {
                            @Override public void onApplied(String reason) {
                                listener.onSpecMutated(reason);
                                render();
                            }
                        });
                }
            });
            acts.addView(editB, actGap);

            View dupB = theme.iconButton(ctx, "copy", "C", 26, theme.bgSurfaceAlt, theme.textPrimary, theme.border, new OnClickListener() {
                @Override public void onClick(View v) {
                    StudioDynamicBuilder.duplicatePattern(spec, pIdx);
                    listener.onSpecMutated("Duplicate pattern rule");
                    render();
                }
            });
            acts.addView(dupB, actGap);

            View delB = theme.iconButton(ctx, "delete", "X", 26, theme.errorBg, theme.errorText, 0, new OnClickListener() {
                @Override public void onClick(View v) {
                    StudioDynamicBuilder.deletePattern(spec, pIdx);
                    listener.onSpecMutated("Delete pattern rule");
                    render();
                }
            });
            acts.addView(delB);

            row.addView(acts, alps);
            LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = theme.dp(6);
            patCard.addView(row, rlp);
        }
        bodyContainer.addView(patCard, gap);

        // 2. Named Modes (dynamic_rules.modes)
        JSONObject modesObj = spec.dynamicRules != null ? spec.dynamicRules.optJSONObject("modes") : null;
        int mCount = modesObj != null ? modesObj.length() : 0;
        LinearLayout modesCard = theme.card(ctx, 12);
        LinearLayout mHdr = new LinearLayout(ctx);
        mHdr.setOrientation(HORIZONTAL);
        mHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView mTitle = theme.sectionTitle(ctx, "Toggleable Modes (modes: " + mCount + ")");
        mTitle.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mHdr.addView(mTitle);
        mHdr.addView(theme.actionChip(ctx, "add", "Add Mode", true, new OnClickListener() {
            @Override public void onClick(View v) { showEditMapBucketDialog("modes", null); }
        }));
        modesCard.addView(mHdr);
        modesCard.addView(theme.label(ctx, "Activated by a key with mode_toggle set to that mode name.", 11.5f, false, theme.textSecondary));

        if (modesObj != null && mCount > 0) {
            Iterator<String> keys = modesObj.keys();
            while (keys.hasNext()) {
                final String mName = keys.next();
                final JSONObject mVal = modesObj.optJSONObject(mName);
                int kCnt = StudioDynamicBuilder.countTargets(mVal);
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(theme.roundRect(theme.bgPage, 8f, theme.border, 0.7f));
                row.setPadding(theme.dp(10), theme.dp(7), theme.dp(8), theme.dp(7));
                TextView tv = theme.label(ctx, "mode='" + mName + "' \u2192 " + kCnt + " key(s)", 12.5f, true, theme.textPrimary);
                tv.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(tv);
                row.addView(theme.iconButton(ctx, "edit", "Edit", 26, theme.bgSurfaceAlt, theme.textPrimary, theme.border, new OnClickListener() {
                    @Override public void onClick(View v) { showEditMapBucketDialog("modes", mName); }
                }));
                View delB = theme.iconButton(ctx, "delete", "X", 26, theme.errorBg, theme.errorText, 0, new OnClickListener() {
                    @Override public void onClick(View v) {
                        JSONObject map = spec.dynamicRules != null ? spec.dynamicRules.optJSONObject("modes") : null;
                        if (map != null) map.remove(mName);
                        listener.onSpecMutated("Delete mode " + mName);
                        render();
                    }
                });
                LayoutParams dlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.leftMargin = theme.dp(4);
                row.addView(delB, dlp);
                row.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) { showEditMapBucketDialog("modes", mName); }
                });
                LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = theme.dp(6);
                modesCard.addView(row, rlp);
            }
        }
        bodyContainer.addView(modesCard, gap);

        // 3. Context Prefix Sequences (dynamic_rules.after)
        JSONObject afterObj = spec.dynamicRules != null ? spec.dynamicRules.optJSONObject("after") : null;
        int aCount = afterObj != null ? afterObj.length() : 0;
        LinearLayout afterCard = theme.card(ctx, 12);
        LinearLayout aHdr = new LinearLayout(ctx);
        aHdr.setOrientation(HORIZONTAL);
        aHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView aTitle = theme.sectionTitle(ctx, "Context After Sequences (after: " + aCount + ")");
        aTitle.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        aHdr.addView(aTitle);
        aHdr.addView(theme.actionChip(ctx, "add", "Add After", true, new OnClickListener() {
            @Override public void onClick(View v) { showEditMapBucketDialog("after", null); }
        }));
        afterCard.addView(aHdr);
        afterCard.addView(theme.label(ctx, "Triggered immediately after typing a matching suffix (e.g. 'k', 'n', '^th').", 11.5f, false, theme.textSecondary));

        if (afterObj != null && aCount > 0) {
            Iterator<String> keys = afterObj.keys();
            while (keys.hasNext()) {
                final String sfx = keys.next();
                final JSONObject aVal = afterObj.optJSONObject(sfx);
                int kCnt = StudioDynamicBuilder.countTargets(aVal);
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(theme.roundRect(theme.bgPage, 8f, theme.border, 0.7f));
                row.setPadding(theme.dp(10), theme.dp(7), theme.dp(8), theme.dp(7));
                TextView tv = theme.label(ctx, "after='" + sfx + "' \u2192 " + kCnt + " key(s)", 12.5f, true, theme.textPrimary);
                tv.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(tv);
                row.addView(theme.iconButton(ctx, "edit", "Edit", 26, theme.bgSurfaceAlt, theme.textPrimary, theme.border, new OnClickListener() {
                    @Override public void onClick(View v) { showEditMapBucketDialog("after", sfx); }
                }));
                View delB = theme.iconButton(ctx, "delete", "X", 26, theme.errorBg, theme.errorText, 0, new OnClickListener() {
                    @Override public void onClick(View v) {
                        JSONObject map = spec.dynamicRules != null ? spec.dynamicRules.optJSONObject("after") : null;
                        if (map != null) map.remove(sfx);
                        listener.onSpecMutated("Delete after " + sfx);
                        render();
                    }
                });
                LayoutParams dlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.leftMargin = theme.dp(4);
                row.addView(delB, dlp);
                row.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) { showEditMapBucketDialog("after", sfx); }
                });
                LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = theme.dp(6);
                afterCard.addView(row, rlp);
            }
        }
        bodyContainer.addView(afterCard, gap);

        // 4. Conditional Rules List (dynamic_rules.rules)
        JSONArray gRules = spec.dynamicRules != null ? spec.dynamicRules.optJSONArray("rules") : null;
        int rCount = gRules != null ? gRules.length() : 0;
        LinearLayout rulesCard = theme.card(ctx, 12);
        LinearLayout rHdr = new LinearLayout(ctx);
        rHdr.setOrientation(HORIZONTAL);
        rHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView rTitle = theme.sectionTitle(ctx, "Combined / Priority Rules (rules[]: " + rCount + ")");
        rTitle.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        rHdr.addView(rTitle);
        rHdr.addView(theme.actionChip(ctx, "add", "Add Rule", true, new OnClickListener() {
            @Override public void onClick(View v) { showEditGlobalRuleDialog(-1); }
        }));
        rulesCard.addView(rHdr);

        if (gRules != null && gRules.length() > 0) {
            List<StudioDynamicBuilder.RuleDisplayItem> items = new ArrayList<>();
            for (int i = 0; i < gRules.length(); i++) {
                final int rIdx = i;
                final JSONObject ro = gRules.optJSONObject(i);
                if (ro == null) continue;
                final String m = StudioDynamicBuilder.readRuleMode(ro);
                final List<String> sfxList = StudioDynamicBuilder.readRuleSuffixes(ro);
                final String sfxRegex = StudioDynamicBuilder.readRuleSuffixRegex(ro);
                final String sfxPrev = !sfxList.isEmpty()
                    ? StudioDynamicBuilder.formatSuffixPreview(sfxList, 3)
                    : (!sfxRegex.isEmpty() ? ("/" + sfxRegex + "/") : "");
                final int pri = ro.optInt("priority", 0);
                final boolean ac = ro.optBoolean("auto_case", false);
                final List<StudioDynamicBuilder.DynTarget> tgts = StudioDynamicBuilder.parseRuleTargets(ro);
                boolean grouped = sfxList.size() > 1 || tgts.size() > 1 || !sfxRegex.isEmpty();

                StudioDynamicBuilder.RuleDisplayItem it = new StudioDynamicBuilder.RuleDisplayItem();
                it.isGrouped = grouped;
                it.hasAa = ac;
                it.dragIndex = rIdx;
                if (grouped) {
                    String trigLbl = (!m.isEmpty() ? ("Mode: " + m + (!sfxPrev.isEmpty() ? " • " : "")) : "")
                        + (!sfxPrev.isEmpty() ? ("After " + sfxPrev) : (m.isEmpty() ? "Always" : ""));
                    String outLbl = tgts.size() > 1 ? (tgts.size() + " keys") : (tgts.isEmpty() ? "-" : tgts.get(0).displayEffect());
                    it.triggerBadge = trigLbl;
                    it.outputBadge = outLbl;
                    it.pillTitle = trigLbl + " \u2192 " + outLbl;
                    it.badgeText = (sfxList.size() > 1 ? sfxList.size() + " triggers" : "")
                        + (sfxList.size() > 1 && tgts.size() > 1 ? " \u2022 " : "")
                        + (pri != 0 ? ("Priority " + pri) : "Tap to inspect targets \u2022 Hold grip to reorder");
                    StringBuilder exp = new StringBuilder();
                    if (sfxList.size() > 1) exp.append("Triggers: ").append(TextUtils.join(", ", sfxList)).append("\n");
                    for (int k = 0; k < Math.min(8, tgts.size()); k++) {
                        if (k > 0) exp.append("  |  ");
                        exp.append(tgts.get(k).displayTarget(spec)).append("\u2192").append(tgts.get(k).displayEffect());
                    }
                    if (tgts.size() > 8) exp.append("  (+").append(tgts.size() - 8).append(" more)");
                    it.expandedDetail = exp.toString().trim();
                } else {
                    String lhs = !sfxPrev.isEmpty() ? sfxPrev : (!m.isEmpty() ? ("@" + m) : "def");
                    String rhs = tgts.isEmpty() ? "-" : tgts.get(0).displayEffect();
                    it.pillTitle = lhs + " \u2192 " + rhs;
                }
                it.onReorder = new StudioDynamicBuilder.DragReorderCallback() {
                    @Override public void onMove(int fromIndex, int toIndex) {
                        StudioDynamicBuilder.reorderGlobalRule(spec, fromIndex, toIndex);
                        listener.onSpecMutated("Reorder priority rules");
                        render();
                    }
                };
                it.onEdit = new Runnable() {
                    @Override public void run() { showEditGlobalRuleDialog(rIdx); }
                };
                if (!grouped && tgts.size() == 1 && sfxRegex.isEmpty()) {
                    it.onTap = new Runnable() {
                        @Override public void run() {
                            final StudioDynamicBuilder.DynTarget onlyT = tgts.get(0);
                            StudioDynamicBuilder.showQuickInlineRulePopover(
                                ctx, theme, m, sfxList,
                                nonEmpty(onlyT.press, onlyT.label), ac,
                                new StudioDynamicBuilder.QuickPopoverCallback() {
                                    @Override public void onSave(String nm, List<String> nt, String no, boolean na) {
                                        try {
                                            StudioDynamicBuilder.writeRuleMode(ro, nm);
                                            StudioDynamicBuilder.writeRuleSuffixes(ro, nt);
                                            if (na) ro.put("auto_case", true);
                                            else ro.remove("auto_case");
                                            onlyT.press = no;
                                            onlyT.label = no;
                                            if (na) {
                                                String up = StudioTextUtils.smartUpper(no);
                                                if (!up.equals(no)) {
                                                    onlyT.shiftPress = up;
                                                    onlyT.shiftLabel = up;
                                                }
                                            }
                                            StudioDynamicBuilder.writeRuleTargets(ro, java.util.Collections.singletonList(onlyT));
                                            listener.onSpecMutated("Quick edit global rule");
                                            render();
                                        } catch (Throwable ignored) {}
                                    }
                                    @Override public void onFullEditor() { showEditGlobalRuleDialog(rIdx); }
                                    @Override public void onDelete() {
                                        StudioDynamicBuilder.deleteGlobalRule(spec, rIdx);
                                        listener.onSpecMutated("Delete dynamic rule");
                                        render();
                                    }
                                });
                        }
                    };
                }
                it.onCopy = new Runnable() {
                    @Override public void run() {
                        StudioDynamicBuilder.duplicateGlobalRule(spec, rIdx);
                        listener.onSpecMutated("Duplicate dynamic rule");
                        render();
                    }
                };
                it.onDelete = new Runnable() {
                    @Override public void run() {
                        StudioDynamicBuilder.deleteGlobalRule(spec, rIdx);
                        listener.onSpecMutated("Delete dynamic rule");
                        render();
                    }
                };
                items.add(it);
            }
            LinearLayout rBox = new LinearLayout(ctx);
            rBox.setOrientation(VERTICAL);
            StudioDynamicBuilder.renderAdaptiveRuleGrid(ctx, theme, rBox, items);
            rulesCard.addView(rBox);
        }
        bodyContainer.addView(rulesCard, gap);
    }

    // --- Tab 3: Raw JSON & Validation ---

    private void renderRawJsonMode() {
        final Context ctx = getContext();

        StudioValidator.ValidationResult res = StudioValidator.validate(spec);
        StudioRuleEngine.ExtractedRules er = StudioRuleEngine.extractNormalizedRules(spec, null);
        LinearLayout valCard = theme.card(ctx, 12);
        valCard.setBackground(theme.roundRect(res.isValid() ? theme.okBg : theme.errorBg, 12f, theme.border, 0.8f));
        String statusHdr = res.isValid()
            ? ("Valid Layout Schema • " + er.rules.size() + " Dynamic Rule(s)")
            : (res.errors.size() + " Validation Error(s)");
        valCard.addView(theme.label(ctx, statusHdr, 13.5f, true, res.isValid() ? theme.okText : theme.errorText));
        for (String err : res.errors) {
            valCard.addView(theme.label(ctx, "• " + err, 12f, false, theme.errorText));
        }
        for (String w : res.warnings) {
            valCard.addView(theme.label(ctx, "! " + w, 12f, false, theme.warnText));
        }
        bodyContainer.addView(valCard);

        final String[] fmtLabels = {"Clean Schema", "Studio Meta", "Moshi Format"};
        String jsonText;
        try {
            if (jsonFormatMode == 2) jsonText = StudioXmlExporter.exportMoshiJsonString(spec);
            else jsonText = StudioJsonCodec.toJsonString(spec, jsonFormatMode == 1);
        } catch (Throwable t) {
            jsonText = "{}";
        }
        lastRenderedJson = jsonText;
        rawJsonDirty = false;
        final EditText jsonEt = theme.editText(ctx, "Layout JSON", jsonText, false);
        jsonEt.setTypeface(Typeface.MONOSPACE);
        jsonEt.setTextSize(11.5f);
        jsonEt.setIncludeFontPadding(false);
        jsonEt.setLineSpacing(0f, 1.15f);
        jsonEt.setGravity(Gravity.TOP | Gravity.START);
        jsonEt.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
        jsonEt.setMinLines(14);

        // JSON Tab Sub-Header Bar: Format Dropdown Pill + 1-Tap Copy JSON (Section 6)
        LinearLayout hdrBar = new LinearLayout(ctx);
        hdrBar.setOrientation(HORIZONTAL);
        hdrBar.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams hlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = theme.dp(8);
        hlp.bottomMargin = theme.dp(8);

        final TextView fmtDrop = theme.actionChip(ctx, "expand_more", "Format: " + fmtLabels[jsonFormatMode], false, null);
        fmtDrop.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                List<StudioUiTheme.MenuOption> opts = new ArrayList<>();
                for (int i = 0; i < fmtLabels.length; i++) {
                    final int idx = i;
                    opts.add(new StudioUiTheme.MenuOption("list", fmtLabels[i], jsonFormatMode == i, false, new Runnable() {
                        @Override public void run() {
                            if (jsonFormatMode == idx) return;
                            if (rawJsonDirty) {
                                theme.dialog(ctx, "Unapplied JSON Changes")
                                    .setMessage("Switch JSON format and discard your unapplied edits?")
                                    .setNeutralButton("Discard", new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface d, int w) {
                                            rawJsonDirty = false;
                                            jsonFormatMode = idx;
                                            render();
                                        }
                                    })
                                    .setNegativeButton("Stay", null)
                                    .show();
                                return;
                            }
                            jsonFormatMode = idx;
                            render();
                        }
                    }));
                }
                theme.showActionMenu(ctx, fmtDrop, opts);
            }
        });
        LayoutParams fdl = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        fdl.rightMargin = theme.dp(6);
        hdrBar.addView(fmtDrop, fdl);

        TextView topCopyBtn = theme.actionChip(ctx, "copy", "Copy JSON", false, new OnClickListener() {
            @Override public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("layout_json", jsonEt.getText().toString()));
                    com.custom.gboard.ui.StudioUiTheme.showSnackbar(LayoutSettingsView.this, "Copied JSON");
                }
            }
        });
        hdrBar.addView(topCopyBtn);
        bodyContainer.addView(hdrBar, hlp);

        // Synchronized Line Numbers Gutter + Monospace Editor (Section 6)
        LinearLayout editorFrame = new LinearLayout(ctx);
        editorFrame.setOrientation(HORIZONTAL);
        editorFrame.setBackground(theme.roundRect(theme.bgSurface, 12f, theme.border, 0.8f));

        final TextView lineNumTv = theme.label(ctx, "1", 11.5f, false, theme.textSecondary);
        lineNumTv.setTypeface(Typeface.MONOSPACE);
        lineNumTv.setIncludeFontPadding(false);
        lineNumTv.setLineSpacing(0f, 1.15f);
        lineNumTv.setGravity(Gravity.TOP | Gravity.END);
        lineNumTv.setBackground(theme.roundRect(theme.bgSurfaceAlt, 10f, 0, 0f));
        lineNumTv.setPadding(theme.dp(8), theme.dp(8), theme.dp(8), theme.dp(8));
        jsonEt.setBackground(null);

        final Runnable updateLineNumbers = new Runnable() {
            @Override public void run() {
                String txt = jsonEt.getText() != null ? jsonEt.getText().toString() : "";
                int lines = 1;
                for (int i = 0; i < txt.length(); i++) {
                    if (txt.charAt(i) == '\n') lines++;
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i <= lines; i++) {
                    if (i > 1) sb.append('\n');
                    sb.append(i);
                }
                lineNumTv.setText(sb.toString());
            }
        };
        updateLineNumbers.run();
        jsonEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                updateLineNumbers.run();
                if (!isBinding && jsonFormatMode != 2) {
                    String cur = s != null ? s.toString() : "";
                    rawJsonDirty = !cur.equals(lastRenderedJson);
                }
            }
        });

        editorFrame.addView(lineNumTv, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        editorFrame.addView(jsonEt, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bodyContainer.addView(editorFrame);

        if (jsonFormatMode != 2) {
            TextView applyBtn = theme.actionChip(ctx, "check", "Apply JSON Changes", true, new OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        LayoutSpec parsed = StudioJsonCodec.fromJsonString(jsonEt.getText().toString());
                        parsed.studioId = spec.studioId;
                        rawJsonDirty = false;
                        LayoutSettingsView.this.spec = parsed;
                        listener.onSpecReplaced(parsed, "Apply raw JSON edit");
                        render();
                        com.custom.gboard.ui.StudioUiTheme.showSnackbar(LayoutSettingsView.this, "Applied JSON to editor!");
                    } catch (Throwable t) {
                        theme.dialog(ctx, "Invalid JSON").setMessage(t.getMessage()).setPositiveButton("OK", null).show();
                    }
                }
            });
            LayoutParams arlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            arlp.topMargin = theme.dp(8);
            bodyContainer.addView(applyBtn, arlp);
        }
    }

    // --- Visual Editors & Pickers ---

    private void showKeyboardClassPicker() {
        final Context ctx = getContext();
        final List<String> opts = new ArrayList<>();
        for (String c : KEYBOARD_CLASS_PRESETS) opts.add(c);
        opts.add("Custom Class Name...");
        theme.dialog(ctx, "Select keyboard_class")
            .setItems(opts.toArray(new String[0]), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (w == opts.size() - 1) {
                        final EditText et = theme.editText(ctx, "Full Java class name", spec.keyboardClass, true);
                        theme.dialog(ctx, "Custom keyboard_class")
                            .setView(et)
                            .setPositiveButton("Set", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface dd, int ww) {
                                    String v = et.getText().toString().trim();
                                    if (!v.isEmpty()) {
                                        spec.keyboardClass = v;
                                        engExpanded = true;
                                        listener.onSpecMutated("Edit keyboard_class");
                                        render();
                                    }
                                }
                            }).setNegativeButton("Cancel", null).show();
                    } else {
                        spec.keyboardClass = opts.get(w);
                        engExpanded = true;
                        listener.onSpecMutated("Set keyboard_class");
                        render();
                    }
                }
            }).setNegativeButton("Cancel", null).show();
    }

    private void showDynamicLayoutPicker() {
        Context ctx = getContext();
        final List<String> avail = theme.tokens != null ? theme.tokens.dynamicLayouts : new ArrayList<String>();
        if (avail.isEmpty()) {
            com.custom.gboard.ui.StudioUiTheme.showSnackbar(this, "No built-in dynamic_layout registry loaded");
            return;
        }
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));
        final EditText filter = theme.editText(ctx, "Filter (e.g. vai, bengali, laz)...", "", true);
        box.addView(filter);
        final LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(VERTICAL);
        box.addView(theme.wrapScroll(ctx, list), new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(280)));

        final StudioUiTheme.StudioDialog dlg = theme.dialog(ctx, "Pick Built-in Gboard dynamic_layout")
            .setView(box)
            .setNeutralButton("Clear", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    spec.dynamicLayout = null;
                    engExpanded = true;
                    listener.onSpecMutated("Clear dynamic_layout");
                    render();
                }
            })
            .setNegativeButton("Cancel", null)
            .create();

        final Runnable populate = new Runnable() {
            @Override public void run() {
                list.removeAllViews();
                String q = filter.getText().toString().trim().toLowerCase(Locale.ROOT);
                int shown = 0;
                for (final String name : avail) {
                    if (!q.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(q)) continue;
                    TextView item = theme.label(ctx, name, 13.5f, name.equals(spec.dynamicLayout),
                        name.equals(spec.dynamicLayout) ? theme.accent : theme.textPrimary);
                    item.setPadding(theme.dp(8), theme.dp(9), theme.dp(8), theme.dp(9));
                    item.setOnClickListener(new OnClickListener() {
                        @Override public void onClick(View v) {
                            spec.dynamicLayout = name;
                            engExpanded = true;
                            listener.onSpecMutated("Set dynamic_layout " + name);
                            dlg.dismiss();
                            render();
                        }
                    });
                    list.addView(item);
                    shown++;
                    if (shown >= 60) break;
                }
            }
        };
        filter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { populate.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        populate.run();
        dlg.show();
    }

    private void addStateMaskRow(LinearLayout parent, String title, final String currentVal, final Setter setter) {
        Context ctx = getContext();
        final EditText et = addStrInput(parent, title, currentVal, setter);
        HorizontalScrollView hs = new HorizontalScrollView(ctx);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(ctx);
        strip.setOrientation(HORIZONTAL);
        strip.setPadding(0, theme.dp(3), 0, theme.dp(4));

        Set<String> active = new LinkedHashSet<>();
        if (currentVal != null && !currentVal.trim().isEmpty()) {
            for (String p : currentVal.trim().split("[,+|]")) {
                String t = p.trim();
                if (!t.isEmpty()) active.add(t);
            }
        }
        for (final String tok : STATE_MASK_TOKENS) {
            boolean on = active.contains(tok);
            TextView pill = theme.pillButton(ctx, tok, on);
            pill.setTextSize(10.5f);
            pill.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    String next;
                    if ("NONE".equals(tok)) {
                        next = "NONE";
                    } else {
                        Set<String> s = new LinkedHashSet<>();
                        String cur = et.getText().toString().trim();
                        if (!cur.isEmpty()) {
                            for (String p : cur.split("[,+|]")) {
                                String t = p.trim();
                                if (!t.isEmpty() && !"NONE".equals(t)) s.add(t);
                            }
                        }
                        if (s.contains(tok)) s.remove(tok);
                        else s.add(tok);
                        if (s.isEmpty()) next = "";
                        else {
                            StringBuilder sb = new StringBuilder();
                            for (String k : s) {
                                if (sb.length() > 0) sb.append("+");
                                sb.append(k);
                            }
                            next = sb.toString();
                        }
                    }
                    et.setText(next);
                    engExpanded = true;
                    render();
                }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            strip.addView(pill, lp);
        }
        hs.addView(strip);
        parent.addView(hs);
    }

    private void showEditMapBucketDialog(final String bucketKey, final String origName) {
        final Context ctx = getContext();
        final boolean isMode = "modes".equals(bucketKey);
        JSONObject bucketObj = spec.dynamicRules != null ? spec.dynamicRules.optJSONObject(bucketKey) : null;
        JSONObject curObj = (bucketObj != null && origName != null) ? bucketObj.optJSONObject(origName) : null;
        final String baseEntryJson = curObj != null ? curObj.toString() : "{}";
        if (curObj == null) curObj = new JSONObject();

        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(8), theme.dp(14), theme.dp(8));
        final EditText etKey = addLabeledEdit(box, isMode ? "Mode Name (e.g. alt)" : "Context Suffix (e.g. k or ^th)", nonEmpty(origName, ""));
        final EditText etPri = addLabeledEdit(box, "Priority", String.valueOf(curObj.optInt("priority", 0)));
        final CheckBox cbAc = new CheckBox(ctx);
        cbAc.setText("auto_case");
        cbAc.setTextColor(theme.textPrimary);
        cbAc.setChecked(curObj.optBoolean("auto_case", false));
        box.addView(cbAc);

        final List<StudioDynamicBuilder.DynTarget> workingTargets = StudioDynamicBuilder.parseRuleTargets(curObj);
        final LinearLayout keysList = new LinearLayout(ctx);
        keysList.setOrientation(VERTICAL);

        final Runnable[] renderKeys = new Runnable[1];
        renderKeys[0] = new Runnable() {
            @Override public void run() {
                keysList.removeAllViews();
                for (int i = 0; i < workingTargets.size(); i++) {
                    final int tIdx = i;
                    final StudioDynamicBuilder.DynTarget dt = workingTargets.get(i);
                    LinearLayout r = new LinearLayout(ctx);
                    r.setOrientation(HORIZONTAL);
                    r.setGravity(Gravity.CENTER_VERTICAL);
                    r.setPadding(0, theme.dp(4), 0, theme.dp(4));
                    TextView tv = theme.label(ctx, dt.displayTarget(spec) + " \u2192 " + dt.displayEffect(), 12f, false, theme.textPrimary);
                    tv.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    r.addView(tv);
                    r.addView(theme.iconButton(ctx, "edit", "E", 24, theme.bgSurfaceAlt, theme.textPrimary, theme.border, new OnClickListener() {
                        @Override public void onClick(View v) {
                            StudioDynamicBuilder.showEditTargetDialog(ctx, theme, spec, dt, workingTargets, renderKeys[0]);
                        }
                    }));
                    View delB = theme.iconButton(ctx, "delete", "X", 24, theme.errorBg, theme.errorText, 0, new OnClickListener() {
                        @Override public void onClick(View v) {
                            workingTargets.remove(tIdx);
                            renderKeys[0].run();
                        }
                    });
                    LayoutParams dlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    dlp.leftMargin = theme.dp(4);
                    r.addView(delB, dlp);
                    keysList.addView(r);
                }
            }
        };
        box.addView(theme.divider(ctx));
        LinearLayout kHdr = new LinearLayout(ctx);
        kHdr.setOrientation(HORIZONTAL);
        kHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView kl = theme.label(ctx, "Target Key Overrides:", 12f, true, theme.accent);
        kl.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        kHdr.addView(kl);
        kHdr.addView(theme.actionChip(ctx, "add", "Pick Key", false, new OnClickListener() {
            @Override public void onClick(View v) {
                StudioDynamicBuilder.showPickBoardTargetDialog(ctx, theme, spec, new StudioDynamicBuilder.OnTargetSelected() {
                    @Override public void onSelected(int r, int c, String ref) {
                        StudioDynamicBuilder.DynTarget nt = new StudioDynamicBuilder.DynTarget();
                        nt.row = r;
                        nt.col = c;
                        nt.targetRef = ref;
                        StudioDynamicBuilder.showEditTargetDialog(ctx, theme, spec, nt, workingTargets, renderKeys[0]);
                    }
                });
            }
        }));
        box.addView(kHdr);
        box.addView(keysList);
        renderKeys[0].run();

        StudioUiTheme.SheetBuilder b = theme.dialog(ctx, origName != null ? "Edit " + bucketKey + "." + origName : "Add " + bucketKey)
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String keyName = etKey.getText().toString();
                    if (isMode) keyName = keyName.trim();
                    if (keyName.isEmpty()) return;
                    try {
                        JSONObject dr = ensureDynRulesObj();
                        JSONObject map = dr.optJSONObject(bucketKey);
                        if (map == null) {
                            map = new JSONObject();
                            dr.put(bucketKey, map);
                        }
                        if ((origName == null || !origName.equals(keyName)) && map.has(keyName)) {
                            theme.dialog(ctx, "Entry Already Exists")
                                .setMessage("'" + keyName + "' already exists in " + bucketKey + ". Choose a different name.")
                                .setPositiveButton("OK", null)
                                .show();
                            return;
                        }
                        JSONObject entryObj = new JSONObject(baseEntryJson);
                        entryObj.remove("priority");
                        try {
                            int p = Integer.parseInt(etPri.getText().toString().trim());
                            if (p != 0) entryObj.put("priority", p);
                        } catch (NumberFormatException ignored) {}
                        if (cbAc.isChecked()) entryObj.put("auto_case", true);
                        else entryObj.remove("auto_case");
                        StudioDynamicBuilder.writeRuleTargets(entryObj, workingTargets);
                        if (origName != null && !origName.equals(keyName)) {
                            map.remove(origName);
                        }
                        map.put(keyName, entryObj);
                        listener.onSpecMutated("Save dynamic_rules." + bucketKey);
                        render();
                    } catch (Throwable ignored) {}
                }
            })
            .setNegativeButton("Cancel", null);
        if (origName != null) {
            b.setNeutralButton("Delete", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    JSONObject map = spec.dynamicRules != null ? spec.dynamicRules.optJSONObject(bucketKey) : null;
                    if (map != null) map.remove(origName);
                    listener.onSpecMutated("Delete dynamic_rules." + bucketKey);
                    render();
                }
            });
        }
        b.show();
    }

    private void showEditGlobalRuleDialog(final int ruleIdx) {
        StudioDynamicBuilder.openBatchLayerBuilder(getContext(), theme, spec, "", "", ruleIdx, new StudioDynamicBuilder.OnApplied() {
            @Override public void onApplied(String reason) {
                listener.onSpecMutated(reason);
                render();
            }
        });
    }

    private void showEditConditionDialog(final int condIdx) {
        final Context ctx = getContext();
        final ConditionSpec cur = (condIdx >= 0 && condIdx < spec.conditions.size())
            ? spec.conditions.get(condIdx).copy() : new ConditionSpec();

        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(8), theme.dp(14), theme.dp(8));
        final EditText etIf = addLabeledEdit(box, "if Condition (e.g. device=tablet orientation=landscape)", cur.ifExpr);

        HorizontalScrollView chs = new HorizontalScrollView(ctx);
        chs.setHorizontalScrollBarEnabled(false);
        LinearLayout cStrip = new LinearLayout(ctx);
        cStrip.setOrientation(HORIZONTAL);
        for (final String snip : new String[] {"device=tablet", "device_size=large", "orientation=landscape", "orientation=portrait", "keyboard_mode=split"}) {
            TextView p = theme.pillButton(ctx, snip, false);
            p.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    String s = etIf.getText().toString().trim();
                    etIf.setText(s.isEmpty() ? snip : (s + " " + snip));
                }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            cStrip.addView(p, lp);
        }
        chs.addView(cStrip);
        box.addView(chs);

        final EditText etScale = addLabeledEdit(box, "scaling (optional double, e.g. 0.85)", cur.scaling != null ? String.valueOf(cur.scaling) : "");
        final EditText etRows = addLabeledEdit(box, "Override rows JSON array (optional [[...]])", cur.rows != null ? cur.rows.toString() : "");
        etRows.setMinLines(3);

        LinearLayout rowAct = new LinearLayout(ctx);
        rowAct.setOrientation(HORIZONTAL);
        TextView cloneBtn = theme.pillButton(ctx, "Clone Current Primary Rows", false);
        cloneBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    etRows.setText(StudioJsonCodec.rowsToJsonArray(spec.rows).toString(2));
                } catch (Throwable ignored) {}
            }
        });
        rowAct.addView(cloneBtn);
        box.addView(rowAct);

        StudioUiTheme.SheetBuilder b = theme.dialog(ctx, condIdx >= 0 ? "Edit Condition" : "Add Condition")
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    ConditionSpec cs = new ConditionSpec();
                    cs.ifExpr = etIf.getText().toString().trim();
                    if (cs.ifExpr.isEmpty()) return;
                    try {
                        String sc = etScale.getText().toString().trim();
                        if (!sc.isEmpty()) {
                            double val = Double.parseDouble(sc);
                            if (Double.isFinite(val) && val > 0.0) cs.scaling = val;
                        }
                    } catch (NumberFormatException ignored) {}
                    String rTxt = etRows.getText().toString().trim();
                    if (!rTxt.isEmpty()) {
                        try {
                            cs.rows = new JSONArray(rTxt);
                        } catch (Throwable t) {
                            theme.dialog(ctx, "Invalid Condition Rows JSON").setMessage(t.getMessage()).setPositiveButton("OK", null).show();
                            return;
                        }
                    }
                    if (condIdx >= 0) spec.conditions.set(condIdx, cs);
                    else spec.conditions.add(cs);
                    listener.onSpecMutated("Save condition");
                    render();
                }
            })
            .setNegativeButton("Cancel", null);
        if (condIdx >= 0) {
            b.setNeutralButton("Delete", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    spec.conditions.remove(condIdx);
                    listener.onSpecMutated("Delete condition");
                    render();
                }
            });
        }
        b.show();
    }

    // --- Per-Keyboard Typography & Custom Font ---

    private static final float[] FONT_SCALE_PRESETS = {0.80f, 0.90f, 1.00f, 1.10f, 1.20f, 1.35f};

    private LinearLayout buildTypographyCard(final Context ctx) {
        LinearLayout fontBody = new LinearLayout(ctx);
        fontBody.setOrientation(VERTICAL);

        final Typeface activeTf = StudioFontManager.resolveTypeface(ctx, spec);
        final float activeScale = StudioFontManager.clampScale(spec.fontScale);
        final float activeOffset = StudioFontManager.clampBaselineOffset(spec.fontBaselineOffset);
        final String curRef = spec.fontFile != null ? spec.fontFile.trim() : "";

        // Live font preview surface card
        LinearLayout previewBox = new LinearLayout(ctx);
        previewBox.setOrientation(VERTICAL);
        previewBox.setBackground(theme.roundRect(theme.bgSurfaceAlt, 10f, theme.border, 0.7f));
        int pp = theme.dp(10);
        previewBox.setPadding(pp, pp, pp, pp);

        final TextView sampleTv = new TextView(ctx);
        sampleTv.setText("Aa Bb Cc  •  0123  •  Qwerty");
        sampleTv.setTextColor(theme.textPrimary);
        sampleTv.setTextSize(16f);
        sampleTv.setSingleLine(true);
        sampleTv.setEllipsize(TextUtils.TruncateAt.END);
        StudioFontManager.applyToTextView(sampleTv, activeTf, false, activeScale, activeOffset);
        previewBox.addView(sampleTv);

        String srcHint;
        if (curRef.isEmpty()) srcHint = "Using Gboard Default typeface";
        else if (StudioFontManager.isBuiltinFont(curRef)) srcHint = "Built-in Android preset (" + curRef + ") • Fallback: Gboard Default";
        else if (activeTf != null) srcHint = "Custom font file: " + curRef + " • Fallback: Gboard Default";
        else srcHint = "Missing font file: " + curRef + " • Fallback: Gboard Default";

        TextView metaTv = theme.label(ctx, srcHint, 11f, false, theme.textSecondary);
        metaTv.setPadding(0, theme.dp(3), 0, 0);
        previewBox.addView(metaTv);
        fontBody.addView(previewBox);

        // Action row: Choose Font | Import .ttf/.otf | Reset
        LinearLayout actRow = new LinearLayout(ctx);
        actRow.setOrientation(HORIZONTAL);
        LayoutParams arlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arlp.topMargin = theme.dp(8);

        TextView chooseBtn = theme.actionChip(ctx, "palette", "Choose Font", false, new OnClickListener() {
            @Override public void onClick(View v) { showFontPickerSheet(); }
        });
        LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = theme.dp(6);
        actRow.addView(chooseBtn, clp);

        TextView importBtn = theme.actionChip(ctx, "add", "Import .ttf / .otf", true, new OnClickListener() {
            @Override public void onClick(View v) { listener.onRequestImportFont(spec); }
        });
        actRow.addView(importBtn, clp);

        if (StudioFontManager.hasCustomFont(spec) || Math.abs(activeOffset) > 0.1f) {
            TextView resetBtn = theme.actionChip(ctx, "close", "Reset", false, new OnClickListener() {
                @Override public void onClick(View v) {
                    spec.fontFile = null;
                    spec.fontName = null;
                    spec.fontScale = 1.0f;
                    spec.fontBaselineOffset = 0.0f;
                    listener.onSpecMutated("Reset keyboard font");
                    StudioUiTheme.showSnackbar(LayoutSettingsView.this, "Reset font to Gboard Default");
                    render();
                }
            });
            actRow.addView(resetBtn);
        }
        fontBody.addView(actRow, arlp);

        // Font Scale quick pills
        TextView scHdr = theme.label(ctx, "Font Size Scale", 11.5f, true, theme.textSecondary);
        scHdr.setPadding(0, theme.dp(8), 0, theme.dp(4));
        fontBody.addView(scHdr);

        HorizontalScrollView shs = new HorizontalScrollView(ctx);
        shs.setHorizontalScrollBarEnabled(false);
        LinearLayout scStrip = new LinearLayout(ctx);
        scStrip.setOrientation(HORIZONTAL);
        for (final float preset : FONT_SCALE_PRESETS) {
            boolean sel = Math.abs(activeScale - preset) < 0.02f;
            String lbl = String.format(Locale.US, "%.2fx", preset);
            TextView pill = theme.pillButton(ctx, lbl, sel);
            pill.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    spec.fontScale = preset;
                    listener.onSpecMutated("Set font scale " + String.format(Locale.US, "%.2fx", preset));
                    render();
                }
            });
            LayoutParams plp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.rightMargin = theme.dp(5);
            scStrip.addView(pill, plp);
        }
        shs.addView(scStrip);
        fontBody.addView(shs);

        // Baseline Y-Offset Slider (-20% to +20%, progress 0..40, default 20 = 0%)
        LinearLayout offHdr = new LinearLayout(ctx);
        offHdr.setOrientation(HORIZONTAL);
        offHdr.setGravity(Gravity.CENTER_VERTICAL);
        offHdr.setPadding(0, theme.dp(10), 0, theme.dp(2));
        TextView offTitle = theme.label(ctx, theme.fieldLabel("Baseline Y-Offset", "font_baseline_offset"), 11.5f, true, theme.textSecondary);
        offTitle.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        offHdr.addView(offTitle);
        final TextView offReadout = theme.label(ctx, formatSignedPct(activeOffset), 12f, true, theme.accent);
        offHdr.addView(offReadout);

        TextView offReset = theme.pillButton(ctx, "0%", Math.abs(activeOffset) < 0.5f);
        offReset.setTextSize(10.5f);
        offReset.setPadding(theme.dp(8), theme.dp(3), theme.dp(8), theme.dp(3));
        LayoutParams orlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        orlp.leftMargin = theme.dp(6);
        offHdr.addView(offReset, orlp);
        fontBody.addView(offHdr);

        final SeekBar offBar = new SeekBar(ctx);
        theme.styleSeekBar(offBar);
        offBar.setMax(40);
        offBar.setProgress(Math.round(activeOffset) + 20);
        offBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                float pct = StudioFontManager.clampBaselineOffset(progress - 20f);
                offReadout.setText(formatSignedPct(pct));
                StudioFontManager.applyToTextView(sampleTv, activeTf, false, activeScale, pct);
                if (!isBinding && fromUser) {
                    spec.fontBaselineOffset = pct;
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {
                if (isBinding) return;
                float pct = StudioFontManager.clampBaselineOffset(sb.getProgress() - 20f);
                spec.fontBaselineOffset = pct;
                listener.onSpecMutated("Set baseline offset " + formatSignedPct(pct));
                render();
            }
        });
        offReset.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                spec.fontBaselineOffset = 0.0f;
                listener.onSpecMutated("Reset baseline offset 0%");
                render();
            }
        });
        fontBody.addView(offBar);

        return theme.collapsibleCard(
            ctx,
            "Typography & Custom Font",
            StudioFontManager.describeFont(ctx, spec),
            true,
            fontBody
        );
    }

    private void showFontPickerSheet() {
        final Context ctx = getContext();
        final List<FontEntry> builtins = StudioFontManager.getBuiltinPresets();
        final List<FontEntry> imported = StudioFontManager.listImportedFonts(ctx);
        final String activeRef = spec.fontFile != null ? spec.fontFile.trim() : "";

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(VERTICAL);

        final StudioUiTheme.StudioDialog[] dlgHolder = new StudioUiTheme.StudioDialog[1];

        root.addView(theme.label(ctx, "Built-in Typography", 12f, true, theme.textSecondary));
        for (final FontEntry entry : builtins) {
            root.addView(buildFontOptionRow(ctx, entry, activeRef.equals(entry.fontRef), false, new OnClickListener() {
                @Override public void onClick(View v) {
                    spec.fontFile = entry.fontRef.isEmpty() ? null : entry.fontRef;
                    spec.fontName = entry.fontRef.isEmpty() ? null : entry.displayName;
                    listener.onSpecMutated("Set font " + entry.displayName);
                    if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                    render();
                }
            }, null));
        }

        TextView impHdr = theme.label(ctx, "Imported Fonts (" + imported.size() + ")", 12f, true, theme.textSecondary);
        impHdr.setPadding(0, theme.dp(10), 0, theme.dp(4));
        root.addView(impHdr);

        if (imported.isEmpty()) {
            TextView empty = theme.label(
                ctx,
                "No custom .ttf or .otf fonts imported yet. Tap \"Import .ttf / .otf...\" below to choose one from your device.",
                11.5f, false, theme.textSecondary
            );
            empty.setPadding(theme.dp(4), theme.dp(4), theme.dp(4), theme.dp(6));
            root.addView(empty);
        } else {
            for (final FontEntry entry : imported) {
                boolean isSelected = activeRef.equals(entry.fontRef);
                root.addView(buildFontOptionRow(ctx, entry, isSelected, true, new OnClickListener() {
                    @Override public void onClick(View v) {
                        spec.fontFile = entry.fontRef;
                        spec.fontName = entry.displayName;
                        listener.onSpecMutated("Set custom font " + entry.displayName);
                        if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                        render();
                    }
                }, new OnClickListener() {
                    @Override public void onClick(View v) {
                        confirmDeleteFont(entry, dlgHolder[0]);
                    }
                }));
            }
        }

        ScrollView sc = new ScrollView(ctx);
        sc.addView(root);
        dlgHolder[0] = theme.dialog(ctx, "Keyboard Font")
            .setIcon("palette")
            .setView(sc)
            .setPositiveButton("Import .ttf / .otf...", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    listener.onRequestImportFont(spec);
                }
            })
            .setNegativeButton("Close", null)
            .create();
        dlgHolder[0].show();
    }

    private LinearLayout buildFontOptionRow(
        Context ctx, FontEntry entry, boolean active, boolean deletable,
        OnClickListener onSelect, OnClickListener onDelete
    ) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(theme.roundRect(
            active ? theme.accentTonalBg : theme.bgSurfaceAlt,
            10f,
            active ? theme.accent : theme.border,
            active ? 1.2f : 0.7f
        ));
        int p = theme.dp(8);
        row.setPadding(p, p, p, p);
        LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = theme.dp(5);
        row.setLayoutParams(rlp);

        TextView badge = new TextView(ctx);
        badge.setText("Aa");
        badge.setGravity(Gravity.CENTER);
        badge.setTextSize(15f);
        badge.setTextColor(active ? theme.accentTonalText : theme.textPrimary);
        badge.setBackground(theme.roundRect(theme.bgSurface, 8f, theme.border, 0.7f));
        if (entry.typeface != null) {
            StudioFontManager.applyToTextView(badge, entry.typeface, false, 1.0f);
        }
        LayoutParams blp = new LayoutParams(theme.dp(40), theme.dp(34));
        blp.rightMargin = theme.dp(10);
        row.addView(badge, blp);

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(VERTICAL);
        TextView title = theme.label(
            ctx,
            entry.displayName + (active ? "  ✓" : ""),
            13f,
            active,
            active ? theme.accentTonalText : theme.textPrimary
        );
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title);

        String subTxt = entry.builtin
            ? (!entry.subtitle.isEmpty()
                ? entry.subtitle
                : (entry.fontRef.isEmpty() ? "Fallback: Gboard's default typeface" : "Built-in preset"))
            : (entry.fontRef + " • " + Math.max(1L, entry.sizeBytes / 1024L) + " KB");
        TextView sub = theme.label(ctx, subTxt, 10.5f, false, theme.textSecondary);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(sub);
        row.addView(col, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (deletable && onDelete != null) {
            View delBtn = theme.iconButton(ctx, "delete", "X", 28, theme.errorBg, theme.errorText, 0, onDelete);
            LayoutParams dlp = new LayoutParams(theme.dp(28), theme.dp(28));
            dlp.leftMargin = theme.dp(6);
            row.addView(delBtn, dlp);
        }

        row.setOnClickListener(onSelect);
        return row;
    }

    private void confirmDeleteFont(final FontEntry entry, final StudioUiTheme.StudioDialog parentDlg) {
        final Context ctx = getContext();
        theme.dialog(ctx, "Remove Imported Font?")
            .setIcon("delete")
            .setDestructive(true)
            .setMessage("Remove \"" + entry.fontRef + "\" from Studio's font library? Keyboards using this font will fall back to Gboard Default.")
            .setPositiveButton("Remove", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    boolean deleted = StudioFontManager.deleteImportedFont(ctx, entry.fontRef);
                    if (deleted && entry.fontRef.equals(spec.fontFile)) {
                        spec.fontFile = null;
                        spec.fontName = null;
                        listener.onSpecMutated("Removed active font");
                    }
                    if (parentDlg != null) parentDlg.dismiss();
                    render();
                    StudioUiTheme.showSnackbar(LayoutSettingsView.this,
                        deleted ? ("Removed " + entry.displayName) : "Font file already removed");
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    // --- Helpers ---

    private JSONObject ensureDynRulesObj() {
        return StudioDynamicBuilder.ensureDynRulesObj(spec);
    }

    private interface Setter {
        void set(String v);
    }

    private static String formatSignedPct(float pct) {
        int r = Math.round(pct);
        return (r > 0 ? "+" : "") + r + "%";
    }

    private LinearLayout buildAutoRulesCard(final Context ctx) {
        StudioStore.StudioIndex idx = StudioStore.loadIndex(ctx);
        final List<Map.Entry<String, String>> mine = new ArrayList<>();
        int total = idx.autoRules != null ? idx.autoRules.size() : 0;
        if (idx.autoRules != null && spec.studioId != null) {
            for (Map.Entry<String, String> en : idx.autoRules.entrySet()) {
                if (spec.studioId.equals(en.getValue())) mine.add(en);
            }
        }

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView hint = theme.label(ctx,
            mine.size() + " rule(s) for this layout • " + total + " total across all layouts",
            11.5f, false, theme.textSecondary);
        hint.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(hint);
        hdr.addView(theme.actionChip(ctx, "add", "+ Add Rule", true, new OnClickListener() {
            @Override public void onClick(View v) { showAutoRuleDialog(null); }
        }));
        body.addView(hdr);

        if (mine.isEmpty()) {
            TextView empty = theme.label(ctx,
                "Automatically activate this layout for specific apps (pkg:...) or input types (type:email, type:number, ...).",
                11.5f, false, theme.textSecondary);
            empty.setPadding(0, theme.dp(6), 0, 0);
            body.addView(empty);
        } else {
            for (final Map.Entry<String, String> en : mine) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(theme.roundRect(theme.bgSurfaceAlt, 8f, theme.border, 0.7f));
                row.setPadding(theme.dp(10), theme.dp(7), theme.dp(8), theme.dp(7));
                TextView tv = theme.label(ctx, en.getKey(), 12.5f, true, theme.textPrimary);
                tv.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(tv);
                row.addView(theme.iconButton(ctx, "edit", "E", 26, theme.bgSurface, theme.textPrimary, theme.border, new OnClickListener() {
                    @Override public void onClick(View v) { showAutoRuleDialog(en.getKey()); }
                }));
                View delB = theme.iconButton(ctx, "delete", "X", 26, theme.errorBg, theme.errorText, 0, new OnClickListener() {
                    @Override public void onClick(View v) {
                        StudioStore.setAutoRule(ctx, en.getKey(), null);
                        StudioUiTheme.showSnackbar(LayoutSettingsView.this, "Removed auto-rule: " + en.getKey());
                        render();
                    }
                });
                LayoutParams dlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.leftMargin = theme.dp(4);
                row.addView(delB, dlp);
                LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = theme.dp(6);
                body.addView(row, rlp);
            }
        }
        return theme.collapsibleCard(
            ctx,
            "App & Input Auto-Rules",
            mine.isEmpty() ? ("None for this layout (" + total + " total)") : (mine.size() + " rule(s) active • " + total + " total"),
            !mine.isEmpty(),
            body
        );
    }

    private void showAutoRuleDialog(final String origKey) {
        final Context ctx = getContext();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(8), theme.dp(14), theme.dp(8));
        final EditText etKey = addLabeledEdit(box, "Rule Key (pkg:com.example.app or type:email)", nonEmpty(origKey, ""));

        HorizontalScrollView hs = new HorizontalScrollView(ctx);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(ctx);
        strip.setOrientation(HORIZONTAL);
        strip.setPadding(0, theme.dp(4), 0, theme.dp(4));
        String[] presets = {"type:email", "type:uri", "type:number", "type:phone", "type:password", "type:multiline", "pkg:"};
        for (final String pr : presets) {
            TextView pill = theme.pillButton(ctx, pr, pr.equals(origKey));
            pill.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { etKey.setText(pr); etKey.setSelection(pr.length()); }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(5);
            strip.addView(pill, lp);
        }
        hs.addView(strip);
        box.addView(hs);

        StudioUiTheme.SheetBuilder b = theme.dialog(ctx, origKey != null ? "Edit Auto-Rule" : "Add App / Input Auto-Rule")
            .setView(box)
            .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String newKey = etKey.getText() != null ? etKey.getText().toString().trim() : "";
                    if (newKey.isEmpty() || "pkg:".equals(newKey)) return;
                    if (origKey != null && !origKey.equals(newKey)) {
                        StudioStore.setAutoRule(ctx, origKey, null);
                    }
                    StudioStore.setAutoRule(ctx, newKey, spec.studioId);
                    StudioUiTheme.showSnackbar(LayoutSettingsView.this, "Saved auto-rule: " + newKey);
                    render();
                }
            })
            .setNegativeButton("Cancel", null);
        if (origKey != null) {
            b.setNeutralButton("Delete", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    StudioStore.setAutoRule(ctx, origKey, null);
                    StudioUiTheme.showSnackbar(LayoutSettingsView.this, "Removed auto-rule: " + origKey);
                    render();
                }
            });
        }
        b.show();
    }

    private EditText addSlugInput(LinearLayout parent, String title, String value, final Setter setter) {
        Context ctx = getContext();
        TextView tv = theme.label(ctx, title, 11.5f, true, theme.textSecondary);
        tv.setPadding(0, theme.dp(6), 0, theme.dp(2));
        parent.addView(tv);
        final EditText et = theme.editText(ctx, "a-z, 0-9, _", value, true);
        final LinearLayout warnRow = new LinearLayout(ctx);
        warnRow.setOrientation(HORIZONTAL);
        warnRow.setGravity(Gravity.CENTER_VERTICAL);
        warnRow.setPadding(0, theme.dp(3), 0, 0);
        final TextView warnTv = theme.label(ctx, "", 10.5f, false, theme.warnText);
        warnTv.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        warnRow.addView(warnTv);
        final TextView fixChip = theme.pillButton(ctx, "Sanitize", false);
        fixChip.setTextSize(10f);
        fixChip.setPadding(theme.dp(7), theme.dp(2), theme.dp(7), theme.dp(2));
        warnRow.addView(fixChip);

        final Runnable refreshWarn = new Runnable() {
            @Override public void run() {
                String cur = et.getText() != null ? et.getText().toString().trim() : "";
                if (StudioTextUtils.isValidAsciiSlug(cur)) {
                    warnRow.setVisibility(GONE);
                } else {
                    String clean = StudioTextUtils.sanitizeAsciiSlug(cur);
                    warnTv.setText("ASCII only: [a-z0-9_] -> " + clean);
                    warnRow.setVisibility(VISIBLE);
                }
            }
        };

        fixChip.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                String cur = et.getText() != null ? et.getText().toString() : "";
                String clean = StudioTextUtils.sanitizeAsciiSlug(cur);
                et.setText(clean);
                et.setSelection(clean.length());
                refreshWarn.run();
            }
        });
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                refreshWarn.run();
                if (isBinding) return;
                setter.set(s != null ? s.toString() : "");
            }
        });
        et.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus && !isBinding) {
                    String cur = et.getText() != null ? et.getText().toString().trim() : "";
                    if (!StudioTextUtils.isValidAsciiSlug(cur)) {
                        String clean = StudioTextUtils.sanitizeAsciiSlug(cur);
                        et.setText(clean);
                        refreshWarn.run();
                    }
                }
            }
        });
        parent.addView(et);
        parent.addView(warnRow);
        refreshWarn.run();
        return et;
    }

    private EditText addStrInput(LinearLayout parent, String title, String value, final Setter setter) {
        Context ctx = getContext();
        TextView tv = theme.label(ctx, title, 11.5f, true, theme.textSecondary);
        tv.setPadding(0, theme.dp(6), 0, theme.dp(2));
        parent.addView(tv);
        final EditText et = theme.editText(ctx, "", value, true);
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (isBinding) return;
                setter.set(s != null ? s.toString() : "");
            }
        });
        parent.addView(et);
        return et;
    }

    private EditText addLabeledEdit(LinearLayout parent, String title, String value) {
        TextView tv = theme.label(parent.getContext(), title, 11.5f, true, theme.textSecondary);
        tv.setPadding(0, theme.dp(6), 0, theme.dp(2));
        parent.addView(tv);
        EditText et = theme.editText(parent.getContext(), "", value, true);
        parent.addView(et);
        return et;
    }

    private static String getSpacebarLabel(LayoutSpec spec) {
        if (spec == null || spec.rows == null) return "";
        for (List<KeySpec> row : spec.rows) {
            if (row == null) continue;
            for (KeySpec k : row) {
                if (k != null && "SPACE".equals(k.special) && k.label != null && !k.label.trim().isEmpty()) {
                    return k.label.trim();
                }
            }
        }
        return "";
    }

    private static void setSpacebarLabel(LayoutSpec spec, String raw) {
        if (spec == null) return;
        String val = (raw == null || raw.trim().isEmpty()) ? null : raw.trim();
        if (spec.rows != null) {
            for (List<KeySpec> row : spec.rows) {
                if (row == null) continue;
                for (KeySpec k : row) {
                    if (k != null && "SPACE".equals(k.special)) {
                        k.label = val;
                    }
                }
            }
        }
        if (spec.altPages != null) {
            for (List<List<KeySpec>> pRows : spec.altPages.values()) {
                if (pRows == null) continue;
                for (List<KeySpec> row : pRows) {
                    if (row == null) continue;
                    for (KeySpec k : row) {
                        if (k != null && "SPACE".equals(k.special)) {
                            k.label = val;
                        }
                    }
                }
            }
        }
    }

    private static String shortClass(String cls) {
        if (cls == null || cls.isEmpty()) return "CustomStudioPrimeKeyboard";
        int idx = cls.lastIndexOf('.');
        return idx >= 0 ? cls.substring(idx + 1) : cls;
    }

    private static String nonEmpty(String s, String def) {
        return (s != null && !s.isEmpty()) ? s : def;
    }
}
