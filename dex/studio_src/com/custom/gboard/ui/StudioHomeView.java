package com.custom.gboard.ui;

import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.custom.gboard.StudioKeyboardController;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioStore;
import com.custom.gboard.StudioSubtypeMux;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class StudioHomeView extends LinearLayout {

    public interface Listener {
        void onEditLayout(LayoutSpec spec);
        void onPickFont(LayoutSpec spec);
        void onActivateLayout(LayoutSpec spec);
        void onToggleActivated(LayoutSpec spec);
        void onTogglePin(LayoutSpec spec);
        void onSetQuickBarMode(String mode);
        void onReorderEnabled(List<String> newOrder);
        void onTestLayout(LayoutSpec spec);
        void onBindAutoRule(LayoutSpec spec);
        void onEditAutoRule(String ruleKey, String studioId);
        void onRemoveAutoRule(String ruleKey);
        void onCreateNewLayout(String templateKind);
        void onOpenStockImporter();
        void onImportFromFile();
        void onImportFromPaste();
        void onExportJson(LayoutSpec spec);
        void onExportMoshiJson(LayoutSpec spec);
        void onExportXmlZip(LayoutSpec spec);
        void onShareJson(LayoutSpec spec);
        void onDuplicateLayout(LayoutSpec spec);
        void onDuplicateAsVariant(LayoutSpec spec);
        void onDeleteLayout(LayoutSpec spec);
        void onOpenImeSettings();
        void onOpenImePicker();
    }

    private static final int FILTER_ALL = 0;
    private static final int FILTER_ACTIVE = 1;
    private static final int FILTER_PINNED = 2;

    private final StudioUiTheme theme;
    private final Listener listener;
    private final LinearLayout statusBannerSlot;
    private final LinearLayout homeTabBar;
    private final LinearLayout layoutsSection;
    private final LinearLayout rulesSection;
    private final LinearLayout toolRow;
    private final LinearLayout searchWrap;
    private final TextView compactHdrLabel;
    private final LinearLayout filterBar;
    private final LinearLayout filterChipsRow;
    private final LinearLayout listContainer;
    private final EditText searchBox;
    private final View clearSearchBtn;

    private List<LayoutSpec> allLayouts = new ArrayList<>();
    private StudioStore.StudioIndex currentIndex;
    private int homeTab = 0; // 0=Layouts, 1=Quick Bar & Rules
    private int filterMode = FILTER_ALL;
    private boolean groupVariants = true;
    private final Set<String> expandedGroups = new HashSet<>();

    public StudioHomeView(Context ctx, StudioUiTheme theme, Listener listener) {
        super(ctx);
        this.theme = theme;
        this.listener = listener;
        setOrientation(VERTICAL);
        setBackgroundColor(theme.bgPage);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setLayoutParams(new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        int p = theme.dp(14);
        body.setPadding(p, theme.dp(10), p, p);
        scroll.addView(body);
        addView(scroll);

        // Top compact header + segmented switch
        statusBannerSlot = new LinearLayout(ctx);
        statusBannerSlot.setOrientation(VERTICAL);
        body.addView(statusBannerSlot);

        homeTabBar = new LinearLayout(ctx);
        homeTabBar.setOrientation(HORIZONTAL);
        LayoutParams htlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        htlp.topMargin = theme.dp(8);
        htlp.bottomMargin = theme.dp(10);
        body.addView(homeTabBar, htlp);

        // Tab 0: Layouts Browser
        layoutsSection = new LinearLayout(ctx);
        layoutsSection.setOrientation(VERTICAL);

        toolRow = new LinearLayout(ctx);
        toolRow.setOrientation(HORIZONTAL);
        toolRow.setGravity(Gravity.CENTER_VERTICAL);

        compactHdrLabel = theme.label(ctx, "Saved Keyboards", 13.5f, true, theme.textSecondary);
        compactHdrLabel.setVisibility(GONE);
        toolRow.addView(compactHdrLabel, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        searchWrap = new LinearLayout(ctx);
        searchWrap.setOrientation(HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setBackground(theme.surfaceDrawable(theme.bgSurfaceAlt, 28f, 0, 0f));
        searchWrap.setMinimumHeight(theme.dp(48));
        searchWrap.setPadding(theme.dp(16), theme.dp(4), theme.dp(8), theme.dp(4));

        ImageView searchIv = theme.makeIcon(ctx, "search", 19, theme.textSecondary, "S");
        LayoutParams sivLp = new LayoutParams(theme.dp(19), theme.dp(19));
        sivLp.rightMargin = theme.dp(8);
        searchWrap.addView(searchIv, sivLp);

        searchBox = new EditText(ctx);
        searchBox.setHint("Search layouts...");
        searchBox.setSingleLine(true);
        searchBox.setTextSize(14f);
        searchBox.setTypeface(StudioUiTheme.expressiveTypeface(400));
        searchBox.setTextColor(theme.textPrimary);
        searchBox.setHintTextColor(theme.textSecondary);
        searchBox.setBackground(null);
        searchBox.setPadding(0, theme.dp(8), 0, theme.dp(8));
        searchWrap.addView(searchBox, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clearSearchBtn = theme.iconButton(ctx, "close", "X", 28, 0, theme.textSecondary, 0, new OnClickListener() {
            @Override public void onClick(View v) { searchBox.setText(""); }
        });
        clearSearchBtn.setVisibility(GONE);
        searchWrap.addView(clearSearchBtn);

        LayoutParams swLp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        swLp.rightMargin = theme.dp(10);
        toolRow.addView(searchWrap, swLp);

        TextView newBtn = theme.actionChip(ctx, "add", "New", true, new OnClickListener() {
            @Override public void onClick(View v) { showCreateOrImportMenu(); }
        });
        newBtn.setBackground(theme.pillSurface(theme.accent, theme.bgKeySelected, 0, 0f));
        newBtn.setTextColor(theme.onAccent);
        newBtn.setElevation(theme.dp(3));
        newBtn.setMinimumHeight(theme.dp(48));
        newBtn.setPadding(theme.dp(18), theme.dp(10), theme.dp(20), theme.dp(10));
        StudioUiTheme.applyLabel(newBtn, 13.5f, true);
        StudioUiTheme.applyExpressivePress(newBtn);
        toolRow.addView(newBtn);
        LayoutParams trlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.bottomMargin = theme.dp(10);
        layoutsSection.addView(toolRow, trlp);

        filterBar = new LinearLayout(ctx);
        filterBar.setOrientation(HORIZONTAL);
        HorizontalScrollView filterScroll = new HorizontalScrollView(ctx);
        filterScroll.setHorizontalScrollBarEnabled(false);
        filterChipsRow = new LinearLayout(ctx);
        filterChipsRow.setOrientation(HORIZONTAL);
        filterScroll.addView(filterChipsRow, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        filterBar.addView(filterScroll, new LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LayoutParams fblp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fblp.topMargin = theme.dp(2);
        fblp.bottomMargin = theme.dp(8);
        layoutsSection.addView(filterBar, fblp);

        listContainer = new LinearLayout(ctx);
        listContainer.setOrientation(VERTICAL);
        layoutsSection.addView(listContainer);
        body.addView(layoutsSection);

        // Tab 1: Quick Bar & Auto-Rules
        rulesSection = new LinearLayout(ctx);
        rulesSection.setOrientation(VERTICAL);
        body.addView(rulesSection);

        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                clearSearchBtn.setVisibility(s != null && s.length() > 0 ? VISIBLE : GONE);
                renderLayouts();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    public void refresh(List<LayoutSpec> layouts, StudioStore.StudioIndex idx) {
        this.allLayouts = layouts != null ? layouts : new ArrayList<LayoutSpec>();
        this.currentIndex = idx;
        renderStatusBanner();
        renderHomeTabBar();
        layoutsSection.setVisibility(homeTab == 0 ? VISIBLE : GONE);
        rulesSection.setVisibility(homeTab == 1 ? VISIBLE : GONE);
        if (homeTab == 0) {
            renderFilterBar();
            renderLayouts();
        } else {
            renderSwitcherAndRules();
        }
    }

    private void renderStatusBanner() {
        Context ctx = getContext();
        statusBannerSlot.removeAllViews();

        String kbErr = StudioKeyboardController.getRecentErrors();
        String muxErr = StudioSubtypeMux.getRecentErrors();
        boolean hasErrors = (kbErr != null && !kbErr.isEmpty()) || (muxErr != null && !muxErr.isEmpty());

        String pkg = ctx.getPackageName();
        String enabledImes = "";
        String defaultIme = "";
        try {
            enabledImes = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ENABLED_INPUT_METHODS);
            defaultIme = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        } catch (Throwable ignored) {}
        boolean isEnabled = enabledImes != null && enabledImes.contains(pkg + "/");
        boolean isSelected = defaultIme != null && defaultIme.startsWith(pkg + "/");

        if (isEnabled && isSelected && !hasErrors) {
            statusBannerSlot.setVisibility(GONE);
            return;
        }
        statusBannerSlot.setVisibility(VISIBLE);

        if (hasErrors) {
            final StringBuilder diag = new StringBuilder();
            if (muxErr != null && !muxErr.isEmpty()) {
                diag.append("Subtype Mux:\n").append(muxErr).append("\n\n");
            }
            if (kbErr != null && !kbErr.isEmpty()) {
                diag.append("Keyboard Runtime:\n").append(kbErr);
            }
            String preview = !StudioKeyboardController.getLastError().isEmpty()
                ? StudioKeyboardController.getLastError()
                : StudioSubtypeMux.getLastError();
            LinearLayout errCard = theme.card(ctx, 16);
            errCard.setBackground(theme.roundRect(theme.warnBg, 24f, 0, 0f));
            errCard.setElevation(theme.dp(1.5f));
            errCard.addView(theme.label(ctx, "Recent runtime error: " + preview, 12.5f, true, theme.warnText));
            Button detailsBtn = theme.button(ctx, "View Diagnostics", false);
            detailsBtn.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    new android.app.AlertDialog.Builder(getContext())
                        .setTitle("Studio Diagnostics")
                        .setMessage(diag.toString().trim())
                        .setPositiveButton("Close", null)
                        .show();
                }
            });
            LayoutParams dlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = theme.dp(6);
            errCard.addView(detailsBtn, dlp);
            LayoutParams elp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (!isEnabled || !isSelected) elp.bottomMargin = theme.dp(8);
            statusBannerSlot.addView(errCard, elp);
        }

        if (isEnabled && isSelected) {
            return;
        }

        LinearLayout card = theme.card(ctx, 16);
        card.setBackground(theme.roundRect(theme.warnBg, 24f, 0, 0f));
        card.setElevation(theme.dp(1.5f));
        card.addView(theme.label(
            ctx,
            !isEnabled ? "Enable this Gboard APK in System Settings to use custom layouts." : "Select this Gboard APK as your active keyboard.",
            12.5f,
            true,
            theme.warnText
        ));
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = theme.dp(8);
        Button enableBtn = theme.button(ctx, "Enable Keyboard", !isEnabled);
        enableBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { listener.onOpenImeSettings(); }
        });
        Button pickBtn = theme.button(ctx, "Select Input Method", isEnabled);
        pickBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { listener.onOpenImePicker(); }
        });
        LayoutParams b1 = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b1.rightMargin = theme.dp(6);
        row.addView(enableBtn, b1);
        row.addView(pickBtn, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row, rlp);
        statusBannerSlot.addView(card);
    }

    private void renderHomeTabBar() {
        Context ctx = getContext();
        homeTabBar.removeAllViews();
        int ruleCount = currentIndex != null ? currentIndex.autoRules.size() : 0;
        LinearLayout track = new LinearLayout(ctx);
        track.setOrientation(HORIZONTAL);
        track.setGravity(Gravity.CENTER_VERTICAL);
        String[] labels = {
            "Layouts (" + allLayouts.size() + ")",
            "Auto-Rules" + (ruleCount > 0 ? " (" + ruleCount + ")" : "")
        };
        String[] icons = {"keyboard", "tune"};
        for (int i = 0; i < labels.length; i++) {
            final int ti = i;
            boolean active = homeTab == i;
            TextView tab = new TextView(ctx);
            tab.setText(labels[i]);
            tab.setSingleLine(true);
            tab.setEllipsize(TextUtils.TruncateAt.END);
            StudioUiTheme.applyLabel(tab, 13f, active);
            int fg = active ? theme.accentTonalText : theme.textSecondary;
            tab.setTextColor(fg);
            tab.setGravity(Gravity.CENTER);
            tab.setBackground(theme.connectedShape(
                active ? theme.accentTonalBg : theme.bgSurfaceAlt,
                theme.bgKeySelected,
                i == 0,
                i == labels.length - 1,
                0,
                0f
            ));
            Drawable d = theme.nativeIcon(ctx, icons[i], fg);
            if (d != null) {
                int s = theme.dp(16);
                d.setBounds(0, 0, s, s);
                tab.setCompoundDrawablesRelative(d, null, null, null);
                tab.setCompoundDrawablePadding(theme.dp(6));
            }
            tab.setPadding(theme.dp(14), theme.dp(11), theme.dp(14), theme.dp(11));
            tab.setMinimumHeight(theme.dp(44));
            StudioUiTheme.applyExpressivePress(tab);
            tab.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (homeTab != ti) {
                        homeTab = ti;
                        refresh(allLayouts, currentIndex);
                    }
                }
            });
            LayoutParams lp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i == 0) lp.rightMargin = theme.dp(3);
            track.addView(tab, lp);
        }
        homeTabBar.addView(track, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void renderFilterBar() {
        Context ctx = getContext();
        filterChipsRow.removeAllViews();
        searchWrap.setVisibility(VISIBLE);
        compactHdrLabel.setVisibility(GONE);
        filterBar.setVisibility(VISIBLE);

        int enabledCnt = 0;
        int pinnedCnt = currentIndex != null ? currentIndex.pinnedIds.size() : 0;
        if (currentIndex != null) enabledCnt = StudioStore.resolveEnabledLayouts(ctx, currentIndex).size();
        String[] names = {
            "All (" + allLayouts.size() + ")",
            "In Bar (" + enabledCnt + ")",
            "Pinned (" + pinnedCnt + ")"
        };
        for (int i = 0; i < names.length; i++) {
            final int fi = i;
            TextView pill = theme.pillButton(ctx, names[i], filterMode == i);
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(6);
            pill.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    filterMode = fi;
                    renderFilterBar();
                    renderLayouts();
                }
            });
            filterChipsRow.addView(pill, lp);
        }

        TextView groupChip = theme.pillButton(ctx, "Group Variants", groupVariants);
        groupChip.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                groupVariants = !groupVariants;
                renderFilterBar();
                renderLayouts();
            }
        });
        filterChipsRow.addView(groupChip, new LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void showCreateOrImportMenu() {
        Context ctx = getContext();
        List<StudioUiTheme.ActionOption> opts = new ArrayList<>();
        opts.add(new StudioUiTheme.ActionOption(
            "keyboard", "New QWERTY Full Feature", "Complete 4-row layout with popups and symbols", true,
            new Runnable() { @Override public void run() { listener.onCreateNewLayout("qwerty"); } }
        ));
        opts.add(new StudioUiTheme.ActionOption(
            "auto_awesome", "New Programmer Colemak", "Coding symbols, brackets, and developer row", false,
            new Runnable() { @Override public void run() { listener.onCreateNewLayout("programmer_colemak"); } }
        ));
        opts.add(new StudioUiTheme.ActionOption(
            "tune", "New Compact Numpad", "Focused numeric & mathematical layout", false,
            new Runnable() { @Override public void run() { listener.onCreateNewLayout("numpad"); } }
        ));
        opts.add(new StudioUiTheme.ActionOption(
            "add", "New Blank 4-Row Layout", "Empty grid ready for custom keys", false,
            new Runnable() { @Override public void run() { listener.onCreateNewLayout("blank"); } }
        ));
        opts.add(new StudioUiTheme.ActionOption(
            "palette", "Clone Stock Gboard Layout", "Pick any built-in Gboard language/symbol layout", false,
            new Runnable() { @Override public void run() { listener.onOpenStockImporter(); } }
        ));
        opts.add(new StudioUiTheme.ActionOption(
            "export", "Import JSON File", "Load a .json keyboard file from device storage", false,
            new Runnable() { @Override public void run() { listener.onImportFromFile(); } }
        ));
        opts.add(new StudioUiTheme.ActionOption(
            "copy", "Paste JSON Text", "Paste layout JSON directly from clipboard", false,
            new Runnable() { @Override public void run() { listener.onImportFromPaste(); } }
        ));
        theme.showActionSheet(ctx, "Create or Import Layout", "Choose a starting template or import a file.", opts);
    }

    private void renderLayouts() {
        Context ctx = getContext();
        listContainer.removeAllViews();

        String q = searchBox.getText() != null ? searchBox.getText().toString().trim().toLowerCase(Locale.ROOT) : "";
        String activeId = currentIndex != null ? currentIndex.activeLayoutId : "";

        List<LayoutSpec> filtered = new ArrayList<>();
        for (LayoutSpec s : allLayouts) {
            boolean isActive = s.studioId != null && s.studioId.equals(activeId);
            boolean isEnabled = currentIndex != null && currentIndex.enabledIds.contains(s.studioId);
            boolean isPinned = currentIndex != null && currentIndex.pinnedIds.contains(s.studioId);
            if (filterMode == FILTER_ACTIVE && !(isActive || isEnabled)) continue;
            if (filterMode == FILTER_PINNED && !isPinned) continue;
            if (!q.isEmpty()) {
                String hay = (safeStr(s.displayName) + " " + safeStr(s.variant) + " "
                    + safeStr(s.language) + " " + safeStr(s.studioId) + " "
                    + safeStr(s.groupTag)).toLowerCase(Locale.ROOT);
                if (!hay.contains(q)) continue;
            }
            filtered.add(s);
        }

        if (filtered.isEmpty()) {
            LinearLayout empty = theme.card(ctx, 26);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            View badgeIcon = theme.iconButton(ctx, "keyboard", "KB", 40, theme.accentTonalBg, theme.accentTonalText, 0, null);
            LayoutParams eIlp = new LayoutParams(theme.dp(40), theme.dp(40));
            eIlp.bottomMargin = theme.dp(12);
            empty.addView(badgeIcon, eIlp);
            TextView eTitle = new TextView(ctx);
            eTitle.setText("No matching layouts");
            eTitle.setTextColor(theme.textPrimary);
            StudioUiTheme.applyHeadline(eTitle, 16.5f);
            eTitle.setGravity(Gravity.CENTER);
            empty.addView(eTitle);
            TextView eSub = theme.label(ctx, "Create from templates or clone any stock Gboard keyboard.", 12.5f, false, theme.textSecondary);
            eSub.setGravity(Gravity.CENTER);
            LayoutParams sLp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = theme.dp(5);
            sLp.bottomMargin = theme.dp(16);
            empty.addView(eSub, sLp);
            TextView cta = theme.actionChip(ctx, "add", "Create or Import", true, new OnClickListener() {
                @Override public void onClick(View v) { showCreateOrImportMenu(); }
            });
            cta.setElevation(theme.dp(2.5f));
            cta.setPadding(theme.dp(18), theme.dp(11), theme.dp(20), theme.dp(11));
            empty.addView(cta);
            listContainer.addView(empty);
            return;
        }

        if (!groupVariants) {
            for (LayoutSpec spec : filtered) {
                listContainer.addView(buildLayoutCard(spec, activeId, 10));
            }
            return;
        }

        LinkedHashMap<String, List<LayoutSpec>> groups = new LinkedHashMap<>();
        for (LayoutSpec spec : filtered) {
            String rawKey = StudioStore.deriveGroupKey(spec);
            String key = (rawKey != null && !rawKey.trim().isEmpty())
                ? rawKey.trim()
                : ("__solo__" + (spec.studioId != null ? spec.studioId : String.valueOf(System.identityHashCode(spec))));
            List<LayoutSpec> bucket = groups.get(key);
            if (bucket == null) {
                bucket = new ArrayList<>();
                groups.put(key, bucket);
            }
            bucket.add(spec);
        }

        boolean searching = !q.isEmpty();
        for (Map.Entry<String, List<LayoutSpec>> en : groups.entrySet()) {
            final String groupKey = en.getKey();
            List<LayoutSpec> members = en.getValue();
            if (members.size() < 2) {
                listContainer.addView(buildLayoutCard(members.get(0), activeId, 10));
                continue;
            }
            boolean isExpanded = searching || expandedGroups.contains(groupKey);
            listContainer.addView(buildGroupHeaderCard(groupKey, members, activeId, isExpanded, searching));
            if (isExpanded) {
                LinearLayout groupBody = new LinearLayout(ctx);
                groupBody.setOrientation(HORIZONTAL);
                LayoutParams gblp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                gblp.bottomMargin = theme.dp(10);

                boolean hasActive = false;
                for (LayoutSpec m : members) {
                    if (m.studioId != null && m.studioId.equals(activeId)) {
                        hasActive = true;
                        break;
                    }
                }
                View rail = new View(ctx);
                rail.setBackground(theme.roundRect(hasActive ? theme.accent : theme.border, 2f, 0, 0f));
                LayoutParams rlp = new LayoutParams(theme.dp(3), ViewGroup.LayoutParams.MATCH_PARENT);
                rlp.leftMargin = theme.dp(6);
                rlp.rightMargin = theme.dp(8);
                rlp.topMargin = theme.dp(2);
                rlp.bottomMargin = theme.dp(8);
                groupBody.addView(rail, rlp);

                LinearLayout memberCol = new LinearLayout(ctx);
                memberCol.setOrientation(VERTICAL);
                for (int i = 0; i < members.size(); i++) {
                    int bm = (i < members.size() - 1) ? 8 : 0;
                    memberCol.addView(buildLayoutCard(members.get(i), activeId, bm));
                }
                groupBody.addView(memberCol, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                listContainer.addView(groupBody, gblp);
            }
        }
    }

    private View buildGroupHeaderCard(
        final String groupKey,
        List<LayoutSpec> members,
        String activeId,
        boolean isExpanded,
        final boolean searching
    ) {
        Context ctx = getContext();
        Set<String> langs = new LinkedHashSet<>();
        int enabledCnt = 0;
        int pinnedCnt = 0;
        String activeMemberName = null;
        for (LayoutSpec m : members) {
            if (m.language != null && !m.language.trim().isEmpty()) {
                langs.add(m.language.trim());
            }
            boolean isActive = m.studioId != null && m.studioId.equals(activeId);
            if (isActive) {
                activeMemberName = (m.displayName != null && !m.displayName.isEmpty()) ? m.displayName : safeStr(m.variant);
            }
            if (currentIndex != null && currentIndex.enabledIds.contains(m.studioId)) enabledCnt++;
            if (currentIndex != null && currentIndex.pinnedIds.contains(m.studioId)) pinnedCnt++;
        }

        boolean hasActive = activeMemberName != null;
        LinearLayout header = theme.card(ctx, 15);
        header.setBackground(theme.pressableRect(
            theme.bgSurfaceAlt,
            theme.bgKeySelected,
            24f,
            (hasActive && !isExpanded) ? theme.accent : 0,
            (hasActive && !isExpanded) ? 2f : 0f
        ));
        header.setElevation(theme.dp((hasActive && !isExpanded) ? 2.5f : 1.5f));
        LayoutParams hlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = theme.dp(isExpanded ? 8 : 12);
        header.setLayoutParams(hlp);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        View groupBadge = theme.iconButton(
            ctx,
            "keyboard",
            "G",
            40,
            hasActive ? theme.accentTonalBg : theme.bgSurface,
            hasActive ? theme.accentTonalText : theme.textSecondary,
            0,
            null
        );
        LayoutParams gblp = new LayoutParams(theme.dp(40), theme.dp(40));
        gblp.rightMargin = theme.dp(12);
        row.addView(groupBadge, gblp);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(VERTICAL);

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleTv = new TextView(ctx);
        titleTv.setText(formatGroupTitle(groupKey, members));
        titleTv.setTextColor(theme.textPrimary);
        StudioUiTheme.applyTitle(titleTv, 15.5f);
        titleTv.setMaxLines(1);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(titleTv, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView countBadge = theme.badge(ctx, members.size() + " variants", theme.accentTonalBg, theme.accentTonalText);
        LayoutParams cblp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cblp.leftMargin = theme.dp(6);
        titleRow.addView(countBadge, cblp);

        if (hasActive) {
            TextView actBadge = theme.badge(ctx, "ACTIVE", theme.okBg, theme.okText);
            LayoutParams ablp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ablp.leftMargin = theme.dp(5);
            titleRow.addView(actBadge, ablp);
        }
        textCol.addView(titleRow);

        StringBuilder sub = new StringBuilder();
        if (!langs.isEmpty()) {
            int idx = 0;
            for (String l : langs) {
                if (idx > 0) sub.append(", ");
                sub.append(l);
                idx++;
                if (idx >= 3 && langs.size() > 3) {
                    sub.append(" +").append(langs.size() - 3);
                    break;
                }
            }
        }
        if (enabledCnt > 0) {
            if (sub.length() > 0) sub.append(" \u2022 ");
            sub.append(enabledCnt).append(" in bar");
        }
        if (pinnedCnt > 0) {
            if (sub.length() > 0) sub.append(" \u2022 ");
            sub.append(pinnedCnt).append(" pinned");
        }
        if (hasActive && !isExpanded) {
            if (sub.length() > 0) sub.append(" \u2022 ");
            sub.append("Active: ").append(activeMemberName);
        }
        if (sub.length() > 0) {
            TextView subTv = theme.label(ctx, sub.toString(), 11.5f, false, theme.textSecondary);
            subTv.setMaxLines(1);
            subTv.setEllipsize(TextUtils.TruncateAt.END);
            LayoutParams slp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = theme.dp(2);
            textCol.addView(subTv, slp);
        }
        row.addView(textCol, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chevron = theme.makeIcon(
            ctx,
            "expand_more",
            22,
            theme.textSecondary,
            "v"
        );
        chevron.setRotation(isExpanded ? 180f : 0f);
        LayoutParams chlp = new LayoutParams(theme.dp(24), theme.dp(24));
        chlp.leftMargin = theme.dp(8);
        row.addView(chevron, chlp);
        header.addView(row);

        header.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (searching) return;
                if (expandedGroups.contains(groupKey)) expandedGroups.remove(groupKey);
                else expandedGroups.add(groupKey);
                renderLayouts();
            }
        });
        return header;
    }

    private LinearLayout buildLayoutCard(final LayoutSpec spec, String activeId, int bottomMarginDp) {
        Context ctx = getContext();
        final boolean isActive = spec.studioId != null && spec.studioId.equals(activeId);
        final boolean isEnabled = currentIndex != null && currentIndex.enabledIds.contains(spec.studioId);
        final boolean isPinned = currentIndex != null && currentIndex.pinnedIds.contains(spec.studioId);

        LinearLayout card = theme.card(ctx, 15);
        card.setBackground(theme.pressableRect(
            theme.bgSurface,
            theme.bgKeySelected,
            24f,
            isActive ? theme.accent : 0,
            isActive ? 2f : 0f
        ));
        card.setElevation(theme.dp(isActive ? 2.5f : 1.5f));
        card.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { listener.onEditLayout(spec); }
        });
        LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = theme.dp(bottomMarginDp + (bottomMarginDp > 0 ? 2 : 0));
        card.setLayoutParams(clp);

        // Top Row: Name + Status Pill + Pin + More
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout nameCol = new LinearLayout(ctx);
        nameCol.setOrientation(VERTICAL);
        String title = (spec.displayName != null && !spec.displayName.isEmpty()) ? spec.displayName : safeStr(spec.variant);
        TextView titleTv = new TextView(ctx);
        titleTv.setText(title);
        titleTv.setTextColor(theme.textPrimary);
        StudioUiTheme.applyTitle(titleTv, 16f);
        titleTv.setMaxLines(1);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        nameCol.addView(titleTv);

        int keyTotal = 0;
        for (List<?> r : spec.rows) keyTotal += r.size();
        StringBuilder meta = new StringBuilder();
        meta.append(safeStr(spec.language)).append(" \u2022 ").append(spec.rows.size()).append("r/").append(keyTotal).append("k");
        if (spec.altPages != null && !spec.altPages.isEmpty()) {
            meta.append(" \u2022 +").append(spec.altPages.size()).append("p");
        }
        if (spec.dynamicLayout != null && !spec.dynamicLayout.isEmpty()) {
            meta.append(" \u2022 dyn:").append(spec.dynamicLayout);
        } else if (spec.dynamicRules != null && spec.dynamicRules.length() > 0) {
            meta.append(" \u2022 dynamic");
        }
        if (spec.groupTag != null && !spec.groupTag.trim().isEmpty()) {
            meta.append(" \u2022 #").append(spec.groupTag.trim());
        }
        TextView subTv = theme.label(ctx, meta.toString(), 11.5f, false, theme.textSecondary);
        subTv.setMaxLines(1);
        subTv.setEllipsize(TextUtils.TruncateAt.END);
        nameCol.addView(subTv);
        top.addView(nameCol, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (isActive) {
            TextView activePill = theme.badge(ctx, "ACTIVE", theme.okBg, theme.okText);
            LayoutParams aplp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            aplp.leftMargin = theme.dp(6);
            top.addView(activePill, aplp);
        } else {
            TextView barPill = theme.badge(
                ctx,
                isEnabled ? "In Bar \u2713" : "+ Bar",
                isEnabled ? theme.accentTonalBg : theme.bgSurfaceAlt,
                isEnabled ? theme.accentTonalText : theme.textSecondary
            );
            barPill.setBackground(theme.pillSurface(
                isEnabled ? theme.accentTonalBg : theme.bgSurfaceAlt,
                theme.bgKeySelected,
                0,
                0f
            ));
            barPill.setPadding(theme.dp(10), theme.dp(5), theme.dp(10), theme.dp(5));
            StudioUiTheme.applyExpressivePress(barPill);
            barPill.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { listener.onToggleActivated(spec); }
            });
            LayoutParams oplp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            oplp.leftMargin = theme.dp(6);
            top.addView(barPill, oplp);
        }

        View pinBtn = theme.iconButton(
            ctx,
            isPinned ? "unpin" : "pin",
            isPinned ? "*" : "o",
            32,
            isPinned ? theme.warnBg : theme.bgSurfaceAlt,
            isPinned ? theme.warnText : theme.textSecondary,
            0,
            new OnClickListener() {
                @Override public void onClick(View v) { listener.onTogglePin(spec); }
            }
        );
        LayoutParams ilp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.leftMargin = theme.dp(2);
        top.addView(pinBtn, ilp);

        final View moreBtn = theme.iconButton(ctx, "more", "...", 32, theme.bgSurfaceAlt, theme.textPrimary, 0, new OnClickListener() {
            @Override public void onClick(View v) { showCardMenu(v, spec, isActive, isEnabled); }
        });
        top.addView(moreBtn, ilp);
        card.addView(top);

        // Compact legible keyboard silhouette preview inside card
        LinearLayout miniPrev = theme.buildMiniKeyboardPreview(ctx, spec);
        LayoutParams mplp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mplp.topMargin = theme.dp(10);
        card.addView(miniPrev, mplp);

        // Bottom Uniform 2-Button Full-Pill Action Row: Filled Edit + Tonal Test / Use Now
        LinearLayout btns = new LinearLayout(ctx);
        btns.setOrientation(HORIZONTAL);
        LayoutParams blp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = theme.dp(11);

        TextView editBtn = theme.actionChip(ctx, "edit", "Edit", true, new OnClickListener() {
            @Override public void onClick(View v) { listener.onEditLayout(spec); }
        });
        editBtn.setBackground(theme.pillSurface(theme.accent, theme.bgKeySelected, 0, 0f));
        editBtn.setTextColor(theme.onAccent);
        editBtn.setMinimumHeight(theme.dp(42));
        editBtn.setPadding(theme.dp(14), theme.dp(9), theme.dp(14), theme.dp(9));
        StudioUiTheme.applyLabel(editBtn, 13f, true);
        LayoutParams ebLp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ebLp.rightMargin = theme.dp(8);
        btns.addView(editBtn, ebLp);

        TextView secBtn = theme.actionChip(
            ctx,
            isActive ? "keyboard" : "check",
            isActive ? "Test" : "Use Now",
            false,
            new OnClickListener() {
                @Override public void onClick(View v) {
                    if (isActive) listener.onTestLayout(spec);
                    else listener.onActivateLayout(spec);
                }
            }
        );
        Drawable secIcon = theme.nativeIcon(ctx, isActive ? "keyboard" : "check", theme.accentTonalText);
        if (secIcon != null) {
            int s = theme.dp(16);
            secIcon.setBounds(0, 0, s, s);
            secBtn.setCompoundDrawablesRelative(secIcon, null, null, null);
            secBtn.setCompoundDrawablePadding(theme.dp(5));
        }
        secBtn.setBackground(theme.pillSurface(theme.accentTonalBg, theme.bgKeySelected, 0, 0f));
        secBtn.setTextColor(theme.accentTonalText);
        secBtn.setMinimumHeight(theme.dp(42));
        secBtn.setPadding(theme.dp(14), theme.dp(9), theme.dp(14), theme.dp(9));
        StudioUiTheme.applyLabel(secBtn, 13f, true);
        btns.addView(secBtn, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.95f));

        card.addView(btns, blp);
        return card;
    }

    private static String formatGroupTitle(String rawKey, List<LayoutSpec> members) {
        for (LayoutSpec m : members) {
            if (m.groupTag != null && !m.groupTag.trim().isEmpty()) {
                return m.groupTag.trim();
            }
        }
        String commonBase = null;
        boolean allMatch = true;
        for (LayoutSpec m : members) {
            String name = (m.displayName != null && !m.displayName.trim().isEmpty())
                ? m.displayName.trim() : safeStr(m.variant).trim();
            int paren = name.lastIndexOf(" (");
            String base = (paren > 0) ? name.substring(0, paren).trim() : name;
            if (base.isEmpty()) {
                allMatch = false;
                break;
            }
            if (commonBase == null) {
                commonBase = base;
            } else if (!commonBase.equalsIgnoreCase(base)) {
                allMatch = false;
                break;
            }
        }
        if (allMatch && commonBase != null && !commonBase.isEmpty()) {
            return commonBase;
        }
        if (rawKey != null && !rawKey.trim().isEmpty() && !rawKey.startsWith("__solo__")) {
            return rawKey.trim();
        }
        return "Layout Group";
    }

    private static String safeStr(String s) {
        return s != null ? s : "";
    }

    private void renderSwitcherAndRules() {
        Context ctx = getContext();
        rulesSection.removeAllViews();
        if (currentIndex == null) return;

        // App / Field Auto-Switch Rules Card
        LinearLayout ruleCard = theme.card(ctx, 16);
        LayoutParams rclp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        View ruleBadge = theme.iconButton(ctx, "tune", "R", 40, theme.accentTonalBg, theme.accentTonalText, 0, null);
        LayoutParams rblp = new LayoutParams(theme.dp(40), theme.dp(40));
        rblp.rightMargin = theme.dp(10);
        hdr.addView(ruleBadge, rblp);
        TextView rt = theme.sectionTitle(ctx, "App & Input Auto-Switch Rules");
        rt.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(rt);
        TextView addRuleBtn = theme.actionChip(ctx, "add", "Add Rule", true, new OnClickListener() {
            @Override public void onClick(View v) { showPickLayoutForRuleDialog(); }
        });
        hdr.addView(addRuleBtn);
        ruleCard.addView(hdr);

        TextView rdesc = theme.label(ctx, "Automatically switches layout for matching apps (pkg:) or input types (password, email, uri, number, phone, multiline).", 12f, false, theme.textSecondary);
        LayoutParams rdlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rdlp.topMargin = theme.dp(6);
        ruleCard.addView(rdesc, rdlp);

        if (currentIndex.autoRules.isEmpty()) {
            TextView none = theme.label(ctx, "No auto-switch rules configured yet.", 12.5f, false, theme.textSecondary);
            none.setPadding(0, theme.dp(12), 0, theme.dp(4));
            ruleCard.addView(none);
        } else {
            for (final Map.Entry<String, String> en : currentIndex.autoRules.entrySet()) {
                LayoutSpec target = findById(en.getValue());
                String tname = target != null ? target.displayName : en.getValue();
                LinearLayout rrow = new LinearLayout(ctx);
                rrow.setOrientation(HORIZONTAL);
                rrow.setGravity(Gravity.CENTER_VERTICAL);
                rrow.setBackground(theme.roundRect(theme.bgSurfaceAlt, 18f, 0, 0f));
                rrow.setPadding(theme.dp(14), theme.dp(10), theme.dp(10), theme.dp(10));
                LayoutParams rrp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rrp.topMargin = theme.dp(8);

                LinearLayout col = new LinearLayout(ctx);
                col.setOrientation(VERTICAL);
                col.addView(theme.label(ctx, en.getKey(), 12.5f, true, theme.accent));
                col.addView(theme.label(ctx, "-> " + tname, 12f, false, theme.textPrimary));
                rrow.addView(col, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                View editRuleBtn = theme.iconButton(ctx, "edit", "E", 28, theme.accentTonalBg, theme.accentTonalText, 0, new OnClickListener() {
                    @Override public void onClick(View v) { listener.onEditAutoRule(en.getKey(), en.getValue()); }
                });
                LayoutParams erlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                erlp.rightMargin = theme.dp(4);
                rrow.addView(editRuleBtn, erlp);

                rrow.addView(theme.iconButton(ctx, "delete", "X", 28, theme.errorBg, theme.errorText, 0, new OnClickListener() {
                    @Override public void onClick(View v) { listener.onRemoveAutoRule(en.getKey()); }
                }));
                ruleCard.addView(rrow, rrp);
            }
        }
        rulesSection.addView(ruleCard, rclp);
    }

    private void showPickLayoutForRuleDialog() {
        Context ctx = getContext();
        if (allLayouts.isEmpty()) return;
        List<StudioUiTheme.ActionOption> opts = new ArrayList<>();
        String activeId = currentIndex != null ? currentIndex.activeLayoutId : "";
        for (int i = 0; i < allLayouts.size(); i++) {
            final LayoutSpec s = allLayouts.get(i);
            String title = s.displayName != null && !s.displayName.isEmpty() ? s.displayName : s.variant;
            opts.add(new StudioUiTheme.ActionOption(
                "keyboard", title, s.language + " \u2022 " + s.variant, s.studioId.equals(activeId),
                new Runnable() { @Override public void run() { listener.onBindAutoRule(s); } }
            ));
        }
        theme.showActionSheet(ctx, "Select Target Layout for Rule", "Choose which keyboard activates for the auto-rule.", opts);
    }

    private void showCardMenu(View anchor, final LayoutSpec spec, boolean isActive, boolean isEnabled) {
        List<StudioUiTheme.MenuOption> opts = new ArrayList<>();
        opts.add(new StudioUiTheme.MenuOption("edit", "Edit Layout", false, false, new Runnable() {
            @Override public void run() { listener.onEditLayout(spec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("palette", "Keyboard Font...", false, false, new Runnable() {
            @Override public void run() { listener.onPickFont(spec); }
        }));
        if (!isActive) {
            opts.add(new StudioUiTheme.MenuOption("check", "Set as Primary", false, false, new Runnable() {
                @Override public void run() { listener.onActivateLayout(spec); }
            }));
        }
        opts.add(new StudioUiTheme.MenuOption(
            isEnabled ? "close" : "add",
            isEnabled ? "Remove from Switcher Bar" : "Add to Switcher Bar",
            isEnabled, false, new Runnable() {
                @Override public void run() { listener.onToggleActivated(spec); }
            }
        ));
        opts.add(new StudioUiTheme.MenuOption("copy", "Duplicate", false, false, new Runnable() {
            @Override public void run() { listener.onDuplicateLayout(spec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("add", "Duplicate as Variant", false, false, new Runnable() {
            @Override public void run() { listener.onDuplicateAsVariant(spec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("tune", "Set App / Type Auto-Rule", false, false, new Runnable() {
            @Override public void run() { listener.onBindAutoRule(spec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("export", "Export Clean JSON", false, false, new Runnable() {
            @Override public void run() { listener.onExportJson(spec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("export", "Export Moshi JSON", false, false, new Runnable() {
            @Override public void run() { listener.onExportMoshiJson(spec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("export", "Export Gboard XML ZIP", false, false, new Runnable() {
            @Override public void run() { listener.onExportXmlZip(spec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("share", "Share JSON", false, false, new Runnable() {
            @Override public void run() { listener.onShareJson(spec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("delete", "Delete Layout", false, true, new Runnable() {
            @Override public void run() { listener.onDeleteLayout(spec); }
        }));
        theme.showActionMenu(getContext(), anchor, opts);
    }

    private LayoutSpec findById(String studioId) {
        if (studioId == null) return null;
        for (LayoutSpec s : allLayouts) {
            if (studioId.equals(s.studioId)) return s;
        }
        return null;
    }
}
