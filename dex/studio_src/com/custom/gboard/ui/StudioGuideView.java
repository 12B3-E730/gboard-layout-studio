package com.custom.gboard.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * In-app interactive Tutorial and searchable Reference guide for Gboard Studio.
 * Reuses StudioUiTheme native Material 3 DayNight components (zero custom assets).
 */
public final class StudioGuideView extends LinearLayout {

    public interface Listener {
        void onCloseGuide();
        void onOpenImeSettings();
        void onOpenImePicker();
    }

    private static final String PREFS_NAME = "gl_studio_prefs";
    private static final String KEY_TUTORIAL_STEP = "guide_tutorial_step";
    private static final String KEY_TUTORIAL_DONE = "guide_tutorial_done_mask";

    private static final class TutorialStep {
        final String title;
        final String subtitle;
        final String[] bullets;
        final String tip;
        final String actionLabel;
        final int actionId; // 0=none, 1=ime settings, 2=ime picker, 3=close

        TutorialStep(String title, String subtitle, String[] bullets, String tip, String actionLabel, int actionId) {
            this.title = title;
            this.subtitle = subtitle;
            this.bullets = bullets;
            this.tip = tip;
            this.actionLabel = actionLabel;
            this.actionId = actionId;
        }
    }

    private static final class RefSection {
        final String category;
        final String title;
        final String summary;
        final String[] entries; // "KEY -> description"

        RefSection(String category, String title, String summary, String[] entries) {
            this.category = category;
            this.title = title;
            this.summary = summary;
            this.entries = entries;
        }
    }

    private static final TutorialStep[] TUTORIAL_STEPS = new TutorialStep[] {
        new TutorialStep(
            "Enable & Select Patched Gboard",
            "Make sure Android routes typing through this patched Gboard APK.",
            new String[] {
                "Open System Input Settings and toggle this Gboard APK on.",
                "Use Select Input Method to switch to it as your active keyboard.",
                "Any custom layout you activate in Studio appears as its own subtype under Language Settings or the Globe switcher."
            },
            "If you see a yellow banner at the top of Studio Home, it will jump you directly to the missing step.",
            "Open Input Settings",
            1
        ),
        new TutorialStep(
            "Create or Clone a Layout",
            "Start from a built-in preset, blank grid, or any of the 11,450+ indexed stock layouts.",
            new String[] {
                "Tap + New on the Layouts tab to pick a preset (QWERTY, Colemak, Compact Numpad, Dynamic Showcase) or Clone from Stock.",
                "Cloning preserves base layers, key weights, special keys, gesture popups, and motion handlers where supported.",
                "Give each layout a clear Display Name and Language tag so StudioSubtypeMux routes it to the right IME."
            },
            "After upgrading Gboard Studio, re-clone any previously saved Japanese 12-key layout so its saved JSON gets the fixed column weights.",
            "Switch Keyboard",
            2
        ),
        new TutorialStep(
            "Design Keys, Rows & Weights",
            "Customize every cell directly in the interactive canvas.",
            new String[] {
                "Tap any key in Design to open the Key Inspector: edit label, output character, keycode, weight, or popup gestures.",
                "Use spacer=true to leave blank alignment gaps without breaking row weight sums.",
                "12-key, 9-key, 10-key, godan, 50keys, wubi, zhuyin, and uniform narrow grids automatically skip QWERTY bottom-row styling."
            },
            "Keep rows within the 200-slot gl_studio_key_0..199 ID pool for best resource compatibility.",
            null,
            0
        ),
        new TutorialStep(
            "Add 5-Way Flick & Special Keys",
            "Configure Japanese-style cross flick popups on any custom keyboard.",
            new String[] {
                "In Key Inspector, tap 5-Way Flick Quick Fill to set center, left, up, right, and down labels in one step.",
                "Quick Fill automatically enables flickPopup=true, popupTiming=ON_TOUCH, and multiTouch=false.",
                "Special keys like ENTER, SHIFT, DELETE, GLOBE_SWITCH, VOICE, and EMOJI reuse native Gboard icons and stateful templates."
            },
            "Spaces inside flick slot labels are escaped as non-breaking spaces (\\u00A0) so MultiLabelPopupView keeps all 5 slots aligned.",
            null,
            0
        ),
        new TutorialStep(
            "Dynamic Keys & Auto-Switch Rules",
            "Adapt labels and outputs dynamically as you type, or switch layouts per app.",
            new String[] {
                "Open the Dynamic tab to add rules matching target_coords, when_mode, and context_regex.",
                "Bind mode triggers with @gl_mode:<name> or direct substitutions with @gl_replace:<text>.",
                "On the Auto-Rules tab on Home, bind apps (pkg:com.example) or input types (password, email, uri, number, phone, multiline)."
            },
            "On composing CJK IMEs (ja, zh, ko), SPACE and ENTER do not wipe rolling context; committed text comes from InputConnection.",
            null,
            0
        ),
        new TutorialStep(
            "Custom Fonts, Testing & Diagnostics",
            "Personalize typography per keyboard and verify everything safely.",
            new String[] {
                "In Settings, import a .ttf, .otf, or .ttc font (up to 30 MB) or pick @sans, @serif, @mono, and adjust scale (0.5x–2.0x).",
                "Per-view font tracking automatically resets recycled Gboard views back to default when switching to a default-font layout.",
                "If a runtime or subtype error ever occurs, a View Diagnostics card appears on Home showing the first root cause and recent errors."
            },
            "Export Clean JSON or Gboard XML Bundle (.zip) from the editor menu to back up your layouts.",
            "Back to Studio Home",
            3
        )
    };

    private static final String[] REF_CATEGORIES = new String[] {
        "All", "Layout", "Keys", "Special", "Dynamic", "Flick", "Fonts", "CJK", "Diagnostics"
    };

    private static final RefSection[] REF_SECTIONS = new RefSection[] {
        new RefSection(
            "Layout",
            "Layout & Keyboard Schema",
            "Top-level JSON properties stored per layout under files/gl_studio/layouts/.",
            new String[] {
                "studio_id -> Unique identifier used to build subtype variant glstudio_<id>.",
                "display_name -> Human-readable name shown in Studio, Language Settings, and Globe switcher.",
                "language -> BCP-47 tag (e.g. en-US, ja-JP, ko, zh-CN, zh-XD, chr, chr-XG).",
                "variant / source_variant -> Layout variant key used for split-exclusive routing and grid detection.",
                "keyboard_class -> Target host class (CustomStudioPrimeKeyboard or CustomStudioJapanesePrimeKeyboard).",
                "key_width_scaling -> Horizontal weight multiplier applied to upper-row keys (default 1.0).",
                "gesture_typing -> Enables/disables gesture typing motion handlers on supported prime layouts.",
                "motion_event_handlers -> Optional explicit handler list overriding template body handlers.",
                "conditions -> Configuration filters (device, device_size, orientation, keyboard_mode).",
                "alt_pages -> Secondary state layers such as SUB_CATEGORY_2."
            }
        ),
        new RefSection(
            "Keys",
            "Key & Layer Properties",
            "Per-cell fields compiled by StudioRuntimeCompiler into Gboard SoftKeyDef entries.",
            new String[] {
                "char / label -> Output text and displayed keycap label on the base layer.",
                "keycode -> Explicit Android/Gboard keycode name or numeric integer (numeric Mozc codes like \"1\" are preserved).",
                "intention -> Action intention override: DECODE (D) or COMMIT (C).",
                "weight -> Relative column width weight within a row; rowView.setWeightSum() is set explicitly when > 0.",
                "spacer -> Marks an invisible alignment cell sharing the spacer SoftKeyDef.",
                "shift_* / caps_* -> Explicit shifted and caps-lock label, keycode, intention, and popup overrides.",
                "states -> Arbitrary additional keyboard state layers keyed by state mask name.",
                "slide_sensitivity -> ABSOLUTE, HIGH, NORMAL, LESS, or NO_SLIDE.",
                "popup_timing -> ON_GESTURE (default), ON_TOUCH (used by 5-way flick), or NONE.",
                "multi_touch -> Whether multi-touch is allowed on this key (false for flick keys)."
            }
        ),
        new RefSection(
            "Special",
            "Special Keys & Studio Commands",
            "Built-in key roles and @gl_* action strings intercepted by StudioKeyboardController.",
            new String[] {
                "ENTER / SHIFT / DELETE / SPACE -> Core IME keys reusing Gboard stateful templates when uncustomized.",
                "SWITCH_SYMBOLS / SWITCH_ALPHA / SWITCH_DIGITS -> Switch keyboard sub-categories.",
                "GLOBE_SWITCH / VOICE / EMOJI / CLIPBOARD / SETTINGS / ONE_HANDED -> Utility bar & bottom-row keys.",
                "@gl_studio:open -> Launch LayoutStudioActivity directly from a key.",
                "@gl_studio:next -> Cycle to the next enabled Studio layout.",
                "@gl_mode:<name> -> Toggle dynamic rule engine activeMode (re-tapping clears it).",
                "@gl_replace:<text> -> Perform dynamic text replacement on PRESS."
            }
        ),
        new RefSection(
            "Dynamic",
            "Dynamic Rules Engine",
            "Rule evaluation in StudioRuleEngine against activeMode and rolling 64-char context.",
            new String[] {
                "target_coords -> Set of \"row,col\" coordinates updated by the rule.",
                "when_mode -> Optional mode name required for the rule to fire.",
                "context_regex -> Regex matched against up to 64 chars before cursor.",
                "replace_len / new_char / new_label / new_popup -> Dynamic output, keycap label, and popup updates.",
                "reset_on_space / reset_on_enter -> Clears rolling buffer on SPACE (62) or ENTER (66) for non-CJK layouts.",
                "clear_mode_on_type -> Automatically resets activeMode after typing a character.",
                "CJK Guard -> On ja/zh/ko layouts, SPACE/ENTER do not wipe rolling context; live InputConnection text drives updates."
            }
        ),
        new RefSection(
            "Flick",
            "5-Way Cross Flick Popups",
            "Uses native Gboard Japanese popup layouts for directional flick input.",
            new String[] {
                "popup_bubble_ja_support -> Cross MultiLabelPopupView shown on PRESS.",
                "popup_bubble_ja_label_large_slideup -> Large popup shown on SLIDE_UP.",
                "popup_bubble_ja_label_large -> Large popup shown on SLIDE_LEFT, SLIDE_RIGHT, and SLIDE_DOWN.",
                "Label Format -> \"<center> <left> <up> <right> <down>\" with inner spaces converted to \\u00A0.",
                "Recommended Defaults -> flick_popup=true, popup_timing=ON_TOUCH, multi_touch=false."
            }
        ),
        new RefSection(
            "Fonts",
            "Per-Keyboard Fonts & Live Theme",
            "Managed by StudioFontManager and StudioUiTheme.",
            new String[] {
                "Supported Files -> .ttf, .otf, .ttc up to 30 MB (validated by magic bytes + Typeface.createFromFile).",
                "Built-in Refs -> \"\" (Gboard Default), @sans, @serif, @mono.",
                "font_scale -> Clamped to 0.5x–2.0x relative to each TextView's baseline pixel size.",
                "Recycled Views -> StudioFontManager.hasAppliedFont(view) ensures custom fonts reset cleanly on default-font layouts.",
                "Hierarchy Watcher -> Attached only when a custom font/scale is active; no-ops once reset to default.",
                "Theme Sampling -> Keyed by night mode, densityDpi, and resolved kb_bg attribute signature; saves off-thread."
            }
        ),
        new RefSection(
            "CJK",
            "Languages, CJK & Subtype Routing",
            "How StudioSubtypeMux maps saved layouts into Gboard's ImeDefCache.",
            new String[] {
                "en-* / custom -> Host LatinPrimeKeyboard via gl_studio_prime (res/vrM.xml etc.).",
                "ja-JP (Mozc) -> Case-insensitive match selects keyboard_studio_ja_base & CustomStudioJapanesePrimeKeyboard.",
                "ko -> Uses native LatinPrimeKeyboard with KoreanKeyboardLayoutHandler & KoreanGestureMotionEventHandler.",
                "zh-CN / zh-XD -> Matches 9key, wubi, zhuyin, and Pinyin handlers via split-exclusive variant checks.",
                "Base Prime XML -> Clones matched baseIme's own first prime XML ID before falling back to runtime_tokens.json base_prime_xml_ref (e.g. 0x7f170493).",
                "Grid Detection -> 12key, 9key, 10key, 50keys, godan, single_vowel, wubi, zhuyin & narrow equal grids skip QWERTY bottom row."
            }
        ),
        new RefSection(
            "Diagnostics",
            "Troubleshooting & Known Notes",
            "Built-in diagnostics and platform behaviors to keep in mind.",
            new String[] {
                "View Diagnostics -> Appears on Studio Home when StudioKeyboardController or StudioSubtypeMux records an error.",
                "Error History -> Bounded 16-entry ring buffer preserving [first] root cause plus recent errors.",
                "Password Fields -> Gboard appends res/b_o.xml (LatinPasswordKeyboard) on password inputs, which can override prime class.",
                "Japanese 12-Key Sizing -> Re-clone older saved copies from stock to apply resolved style layout_weight values.",
                "200-Key Pool -> Layouts exceeding gl_studio_key_0..199 log a warning and fall back to View.generateViewId().",
                "Play Services Warnings -> Re-signing an APK causes expected Play Services signature SecurityExceptions in logcat."
            }
        )
    };

    private final StudioUiTheme theme;
    private final Listener listener;
    private final SharedPreferences prefs;

    private int activeTab = 0; // 0=Tutorial, 1=Reference
    private int tutorialStep = 0;
    private int doneMask = 0;
    private String refCategory = "All";
    private String refQuery = "";

    private final LinearLayout tabBar;
    private final LinearLayout bodyContainer;

    private TextView tutStepTitle;
    private TextView tutDoneBadge;
    private TextView[] tutStepPills;
    private LinearLayout tutDetailCard;
    private Button tutPrevBtn;
    private Button tutMarkBtn;
    private Button tutNextBtn;

    private TextView[] refCatPills;
    private LinearLayout refListSlot;

    public StudioGuideView(Context ctx, StudioUiTheme theme, Listener listener, int initialTab) {
        super(ctx);
        this.theme = theme;
        this.listener = listener;
        this.prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.activeTab = (initialTab == 1) ? 1 : 0;
        this.tutorialStep = clampStep(prefs.getInt(KEY_TUTORIAL_STEP, 0));
        this.doneMask = prefs.getInt(KEY_TUTORIAL_DONE, 0);

        setOrientation(VERTICAL);
        setBackgroundColor(theme.bgPage);

        LinearLayout headerPad = new LinearLayout(ctx);
        headerPad.setOrientation(VERTICAL);
        int p = theme.dp(14);
        headerPad.setPadding(p, theme.dp(10), p, theme.dp(6));

        tabBar = new LinearLayout(ctx);
        tabBar.setOrientation(HORIZONTAL);
        headerPad.addView(tabBar, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(headerPad);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setLayoutParams(new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        bodyContainer = new LinearLayout(ctx);
        bodyContainer.setOrientation(VERTICAL);
        bodyContainer.setPadding(p, theme.dp(4), p, p);
        scroll.addView(bodyContainer);
        addView(scroll);

        render();
    }

    private static int clampStep(int idx) {
        if (idx < 0) return 0;
        if (idx >= TUTORIAL_STEPS.length) return TUTORIAL_STEPS.length - 1;
        return idx;
    }

    private void render() {
        renderTabs();
        bodyContainer.removeAllViews();
        if (activeTab == 0) {
            renderTutorial();
        } else {
            renderReference();
        }
    }

    private void renderTabs() {
        Context ctx = getContext();
        tabBar.removeAllViews();
        LinearLayout track = theme.segmentedTrack(ctx);
        String[] labels = {"Tutorial", "Reference"};
        String[] icons = {"info", "search"};
        for (int i = 0; i < labels.length; i++) {
            final int ti = i;
            TextView tab = theme.segmentedTab(ctx, icons[i], labels[i], activeTab == i, new OnClickListener() {
                @Override public void onClick(View v) {
                    activeTab = ti;
                    render();
                }
            });
            LayoutParams lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i == 0) lp.rightMargin = theme.dp(3);
            track.addView(tab, lp);
        }
        tabBar.addView(track, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void stylePillInPlace(TextView tv, String text, boolean active) {
        if (tv == null) return;
        tv.setText(text);
        tv.setTypeface(active ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
        tv.setTextColor(active ? theme.onAccent : theme.textPrimary);
        tv.setBackground(theme.interactiveSurface(
            active ? theme.accent : theme.bgSurfaceAlt,
            theme.bgKeySelected,
            20f,
            active ? 0 : theme.border,
            active ? 0f : 0.7f
        ));
    }

    private void renderTutorial() {
        Context ctx = getContext();

        // Progress card (built once per tab visit so HorizontalScrollView keeps its scroll position)
        LinearLayout progCard = theme.card(ctx, 12);
        LinearLayout progHdr = new LinearLayout(ctx);
        progHdr.setOrientation(HORIZONTAL);
        progHdr.setGravity(Gravity.CENTER_VERTICAL);
        tutStepTitle = theme.sectionTitle(ctx, "");
        tutStepTitle.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        progHdr.addView(tutStepTitle);
        tutDoneBadge = theme.badge(ctx, "", theme.bgSurfaceAlt, theme.textSecondary);
        progHdr.addView(tutDoneBadge);
        progCard.addView(progHdr);

        HorizontalScrollView hs = new HorizontalScrollView(ctx);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout pillRow = new LinearLayout(ctx);
        pillRow.setOrientation(HORIZONTAL);
        pillRow.setPadding(0, theme.dp(8), 0, theme.dp(2));
        tutStepPills = new TextView[TUTORIAL_STEPS.length];
        for (int i = 0; i < TUTORIAL_STEPS.length; i++) {
            final int idx = i;
            TextView p = theme.pillButton(ctx, String.valueOf(idx + 1), idx == tutorialStep);
            p.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    tutorialStep = idx;
                    prefs.edit().putInt(KEY_TUTORIAL_STEP, tutorialStep).apply();
                    updateTutorialStepInPlace();
                }
            });
            tutStepPills[i] = p;
            LayoutParams plp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.rightMargin = theme.dp(6);
            pillRow.addView(p, plp);
        }
        hs.addView(pillRow);
        progCard.addView(hs);
        bodyContainer.addView(progCard);

        // Active step detail card (contents updated in place)
        tutDetailCard = theme.card(ctx, 16);
        LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = theme.dp(10);
        bodyContainer.addView(tutDetailCard, clp);

        // Navigation row (reused in place)
        LinearLayout nav = new LinearLayout(ctx);
        nav.setOrientation(HORIZONTAL);
        LayoutParams nlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = theme.dp(12);

        tutPrevBtn = theme.button(ctx, "Previous", false);
        tutPrevBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (tutorialStep > 0) {
                    tutorialStep--;
                    prefs.edit().putInt(KEY_TUTORIAL_STEP, tutorialStep).apply();
                    updateTutorialStepInPlace();
                }
            }
        });
        LayoutParams p1 = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p1.rightMargin = theme.dp(6);
        nav.addView(tutPrevBtn, p1);

        tutMarkBtn = theme.button(ctx, "Mark Done", false);
        tutMarkBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                doneMask ^= (1 << tutorialStep);
                prefs.edit().putInt(KEY_TUTORIAL_DONE, doneMask).apply();
                updateTutorialStepInPlace();
            }
        });
        LayoutParams p2 = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p2.rightMargin = theme.dp(6);
        nav.addView(tutMarkBtn, p2);

        tutNextBtn = theme.button(ctx, "Next", true);
        tutNextBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                doneMask |= (1 << tutorialStep);
                if (tutorialStep < TUTORIAL_STEPS.length - 1) {
                    tutorialStep++;
                    prefs.edit().putInt(KEY_TUTORIAL_STEP, tutorialStep).putInt(KEY_TUTORIAL_DONE, doneMask).apply();
                    updateTutorialStepInPlace();
                } else {
                    activeTab = 1;
                    prefs.edit().putInt(KEY_TUTORIAL_DONE, doneMask).apply();
                    render();
                }
            }
        });
        nav.addView(tutNextBtn, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bodyContainer.addView(nav, nlp);

        updateTutorialStepInPlace();
    }

    private void updateTutorialStepInPlace() {
        Context ctx = getContext();
        TutorialStep step = TUTORIAL_STEPS[tutorialStep];
        int doneCount = Integer.bitCount(doneMask & ((1 << TUTORIAL_STEPS.length) - 1));
        if (tutStepTitle != null) {
            tutStepTitle.setText("Step " + (tutorialStep + 1) + " of " + TUTORIAL_STEPS.length);
        }
        if (tutDoneBadge != null) {
            tutDoneBadge.setText(doneCount + "/" + TUTORIAL_STEPS.length + " done");
        }
        if (tutStepPills != null) {
            for (int i = 0; i < tutStepPills.length; i++) {
                boolean cur = (i == tutorialStep);
                boolean done = (doneMask & (1 << i)) != 0;
                stylePillInPlace(tutStepPills[i], (done ? "* " : "") + (i + 1), cur);
            }
        }
        if (tutDetailCard != null) {
            tutDetailCard.removeAllViews();
            tutDetailCard.addView(theme.label(ctx, step.title, 17f, true, theme.textPrimary));
            TextView sub = theme.label(ctx, step.subtitle, 13f, false, theme.textSecondary);
            LayoutParams slp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = theme.dp(4);
            slp.bottomMargin = theme.dp(10);
            tutDetailCard.addView(sub, slp);

            for (String b : step.bullets) {
                LinearLayout bRow = new LinearLayout(ctx);
                bRow.setOrientation(HORIZONTAL);
                TextView dot = theme.label(ctx, "•", 14f, true, theme.accent);
                dot.setPadding(0, 0, theme.dp(8), 0);
                bRow.addView(dot);
                TextView bt = theme.label(ctx, b, 13.5f, false, theme.textPrimary);
                bt.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                bRow.addView(bt);
                LayoutParams brlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                brlp.bottomMargin = theme.dp(8);
                tutDetailCard.addView(bRow, brlp);
            }

            if (step.tip != null && !step.tip.isEmpty()) {
                LinearLayout tipBox = new LinearLayout(ctx);
                tipBox.setOrientation(VERTICAL);
                tipBox.setBackground(theme.roundRect(theme.warnBg, 10f, theme.border, 0.6f));
                int tp = theme.dp(10);
                tipBox.setPadding(tp, tp, tp, tp);
                tipBox.addView(theme.label(ctx, "Tip: " + step.tip, 12.2f, false, theme.warnText));
                LayoutParams tlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.topMargin = theme.dp(4);
                tutDetailCard.addView(tipBox, tlp);
            }

            if (step.actionLabel != null && step.actionId != 0) {
                final int act = step.actionId;
                Button actBtn = theme.button(ctx, step.actionLabel, true);
                actBtn.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) {
                        if (act == 1 && listener != null) listener.onOpenImeSettings();
                        else if (act == 2 && listener != null) listener.onOpenImePicker();
                        else if (act == 3 && listener != null) listener.onCloseGuide();
                    }
                });
                LayoutParams alp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                alp.topMargin = theme.dp(12);
                tutDetailCard.addView(actBtn, alp);
            }
        }
        if (tutPrevBtn != null) {
            tutPrevBtn.setEnabled(tutorialStep > 0);
            tutPrevBtn.setAlpha(tutorialStep > 0 ? 1f : 0.45f);
        }
        if (tutMarkBtn != null) {
            boolean curDone = (doneMask & (1 << tutorialStep)) != 0;
            tutMarkBtn.setText(curDone ? "Done ✓" : "Mark Done");
        }
        if (tutNextBtn != null) {
            boolean last = (tutorialStep >= TUTORIAL_STEPS.length - 1);
            tutNextBtn.setText(last ? "Open Reference" : "Next");
        }
    }

    private void renderReference() {
        Context ctx = getContext();

        // Search input (preserved across category/query changes so focus and cursor stay intact)
        EditText search = theme.editText(ctx, "Search schema, keys, commands, CJK...", refQuery, true);
        refListSlot = new LinearLayout(ctx);
        refListSlot.setOrientation(VERTICAL);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                refQuery = s != null ? s.toString().trim() : "";
                populateRefList(refListSlot);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        bodyContainer.addView(search, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Category pills (restyled in place so HorizontalScrollView keeps its scroll position)
        HorizontalScrollView hs = new HorizontalScrollView(ctx);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout cats = new LinearLayout(ctx);
        cats.setOrientation(HORIZONTAL);
        cats.setPadding(0, theme.dp(8), 0, theme.dp(8));
        refCatPills = new TextView[REF_CATEGORIES.length];
        for (int i = 0; i < REF_CATEGORIES.length; i++) {
            final String cat = REF_CATEGORIES[i];
            TextView pill = theme.pillButton(ctx, cat, cat.equals(refCategory));
            pill.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    refCategory = cat;
                    updateRefCategoryPillsInPlace();
                    populateRefList(refListSlot);
                }
            });
            refCatPills[i] = pill;
            LayoutParams plp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.rightMargin = theme.dp(6);
            cats.addView(pill, plp);
        }
        hs.addView(cats);
        bodyContainer.addView(hs);

        bodyContainer.addView(refListSlot, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        populateRefList(refListSlot);
    }

    private void updateRefCategoryPillsInPlace() {
        if (refCatPills == null) return;
        for (int i = 0; i < REF_CATEGORIES.length && i < refCatPills.length; i++) {
            stylePillInPlace(refCatPills[i], REF_CATEGORIES[i], REF_CATEGORIES[i].equals(refCategory));
        }
    }

    private void populateRefList(LinearLayout slot) {
        Context ctx = getContext();
        slot.removeAllViews();
        String q = refQuery != null ? refQuery.toLowerCase(Locale.ROOT) : "";
        boolean expandAll = !q.isEmpty() || !"All".equals(refCategory);
        int shown = 0;

        for (RefSection sec : REF_SECTIONS) {
            if (!"All".equals(refCategory) && !sec.category.equals(refCategory)) continue;
            List<String> matchingEntries = new ArrayList<>();
            boolean headerMatch = q.isEmpty()
                || sec.title.toLowerCase(Locale.ROOT).contains(q)
                || sec.summary.toLowerCase(Locale.ROOT).contains(q)
                || sec.category.toLowerCase(Locale.ROOT).contains(q);
            for (String e : sec.entries) {
                if (headerMatch || e.toLowerCase(Locale.ROOT).contains(q)) {
                    matchingEntries.add(e);
                }
            }
            if (matchingEntries.isEmpty()) continue;

            LinearLayout inner = new LinearLayout(ctx);
            inner.setOrientation(VERTICAL);
            for (int i = 0; i < matchingEntries.size(); i++) {
                String entry = matchingEntries.get(i);
                int arrow = entry.indexOf(" -> ");
                if (arrow > 0) {
                    String k = entry.substring(0, arrow);
                    String v = entry.substring(arrow + 4);
                    inner.addView(theme.label(ctx, k, 12.5f, true, theme.accent));
                    TextView vt = theme.label(ctx, v, 12.5f, false, theme.textPrimary);
                    LayoutParams vlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    vlp.topMargin = theme.dp(1);
                    vlp.bottomMargin = theme.dp(6);
                    inner.addView(vt, vlp);
                } else {
                    inner.addView(theme.label(ctx, entry, 12.5f, false, theme.textPrimary));
                }
                if (i < matchingEntries.size() - 1) {
                    inner.addView(theme.divider(ctx));
                }
            }

            LinearLayout card = theme.collapsibleCard(ctx, sec.title, sec.summary, expandAll || shown == 0, inner);
            LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = theme.dp(8);
            slot.addView(card, clp);
            shown++;
        }

        if (shown == 0) {
            LinearLayout empty = theme.card(ctx, 16);
            empty.addView(theme.label(ctx, "No reference entries match \"" + refQuery + "\".", 13f, false, theme.textSecondary));
            slot.addView(empty);
        }
    }
}
