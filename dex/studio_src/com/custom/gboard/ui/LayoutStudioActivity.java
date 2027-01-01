package com.custom.gboard.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.custom.gboard.StockLayoutImporter;
import com.custom.gboard.StockLayoutImporter.StockEntry;
import com.custom.gboard.StudioBackupManager;
import com.custom.gboard.StudioBackupManager.BackupSummary;
import com.custom.gboard.StudioBackupManager.RestoreResult;
import com.custom.gboard.StudioFileProvider;
import com.custom.gboard.StudioFontManager;
import com.custom.gboard.StudioFontManager.FontEntry;
import com.custom.gboard.StudioHistoryStack;
import com.custom.gboard.StudioJsonCodec;
import com.custom.gboard.StudioKeyboardController;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioStore;
import com.custom.gboard.StudioSubtypeMux;
import com.custom.gboard.StudioTextUtils;
import com.custom.gboard.StudioThemeTokens;
import com.custom.gboard.StudioValidator;
import com.custom.gboard.StudioXmlExporter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class LayoutStudioActivity extends Activity implements StudioKeyboardController.LiveEventObserver {

    private static final int REQ_IMPORT_JSON = 2001;
    private static final int REQ_EXPORT_JSON = 2002;
    private static final int REQ_EXPORT_ZIP = 2003;
    private static final int REQ_EXPORT_MOSHI_JSON = 2004;
    private static final int REQ_IMPORT_FONT = 2005;
    private static final int REQ_BACKUP_ZIP = 2006;
    private static final int REQ_RESTORE_ZIP = 2007;
    private static final float[] FONT_SCALE_PRESETS = {0.80f, 0.90f, 1.00f, 1.10f, 1.20f, 1.35f};

    private static final String STATE_EDITING_DRAFT = "state_editing_draft";
    private static final String STATE_EDITOR_TAB = "state_editor_tab";
    private static final String STATE_DIRTY = "state_dirty";
    private static final String STATE_GUIDE_VISIBLE = "state_guide_visible";
    private static final String STATE_PENDING_EXPORT_DRAFT = "state_pending_export_draft";
    private static final String STATE_PENDING_EXPORT_IS_EDITING = "state_pending_export_is_editing";
    private static final String STATE_PENDING_FONT_DRAFT = "state_pending_font_draft";
    private static final String STATE_PENDING_FONT_IS_EDITING = "state_pending_font_is_editing";

    private StudioUiTheme theme;
    private FrameLayout windowOverlayRoot;
    private FrameLayout snackbarHost;
    private LinearLayout rootLayout;
    private LinearLayout topBar;
    private LinearLayout editorSubTabs;
    private FrameLayout contentFrame;
    private LinearLayout sandboxPanel;
    private EditText sandboxEdit;
    private TextView sandboxTelemetry;

    private StudioHomeView homeView;
    private boolean guideVisible = false;
    private boolean fatalError = false;
    private LinearLayout editorSplitLayout;
    private KeyboardCanvasView canvasView;
    private KeyInspectorSheet inspectorSheet;
    private LayoutSettingsView settingsView;

    private LayoutSpec editingSpec;
    private LayoutSpec pendingExportSpec;
    private LayoutSpec pendingFontSpec;
    private int editorTab = 0; // 0=Canvas+Inspector, 1=Settings, 2=Raw JSON
    private boolean dirty = false;
    private boolean sandboxVisible = false;

    private final StudioHistoryStack history = new StudioHistoryStack(StudioHistoryStack.DEFAULT_MAX_ENTRIES);

    private void applySafeTheme() {
        try {
            int dnTheme = StudioThemeTokens.get(this).daynightThemeId;
            if (dnTheme != 0) {
                setTheme(dnTheme);
                return;
            }
        } catch (Throwable ignored) {}
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                setTheme(android.R.style.Theme_DeviceDefault_DayNight);
            } else {
                int night = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
                setTheme(night == Configuration.UI_MODE_NIGHT_YES
                    ? android.R.style.Theme_DeviceDefault_NoActionBar
                    : android.R.style.Theme_DeviceDefault_Light_NoActionBar);
            }
        } catch (Throwable ignored) {
            try { setTheme(android.R.style.Theme_DeviceDefault_NoActionBar); } catch (Throwable ignored2) {}
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        applySafeTheme();
        super.onCreate(savedInstanceState);
        try {
            if (getActionBar() != null) getActionBar().hide();
        } catch (Throwable ignored) {}
        try {
            fatalError = false;
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            StudioStore.ensureInitialized(this);
            StudioSubtypeMux.syncOnStudioUiOpen(this);
            theme = StudioUiTheme.of(this);
            buildUi();
            setContentView(windowOverlayRoot);
            if (savedInstanceState != null) {
                restoreInstanceState(savedInstanceState);
            } else {
                handleLaunchIntent(getIntent());
            }
        } catch (Throwable t) {
            showFatalErrorView(t);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (fatalError) return;
        outState.putInt(STATE_EDITOR_TAB, editorTab);
        outState.putBoolean(STATE_DIRTY, dirty);
        outState.putBoolean(STATE_GUIDE_VISIBLE, guideVisible);
        if (editingSpec != null) {
            String path = writeStateDraft("editing", editingSpec);
            if (path != null) outState.putString(STATE_EDITING_DRAFT, path);
        }
        if (pendingExportSpec != null) {
            if (pendingExportSpec == editingSpec) {
                outState.putBoolean(STATE_PENDING_EXPORT_IS_EDITING, true);
            } else {
                String path = writeStateDraft("pending_export", pendingExportSpec);
                if (path != null) outState.putString(STATE_PENDING_EXPORT_DRAFT, path);
            }
        }
        if (pendingFontSpec != null) {
            if (pendingFontSpec == editingSpec) {
                outState.putBoolean(STATE_PENDING_FONT_IS_EDITING, true);
            } else {
                String path = writeStateDraft("pending_font", pendingFontSpec);
                if (path != null) outState.putString(STATE_PENDING_FONT_DRAFT, path);
            }
        }
    }

    private void restoreInstanceState(Bundle savedInstanceState) {
        int savedTab = savedInstanceState.getInt(STATE_EDITOR_TAB, 0);
        boolean savedDirty = savedInstanceState.getBoolean(STATE_DIRTY, false);
        boolean savedGuide = savedInstanceState.getBoolean(STATE_GUIDE_VISIBLE, false);
        LayoutSpec restored = readStateDraft(savedInstanceState.getString(STATE_EDITING_DRAFT), true);
        if (restored != null) {
            this.editingSpec = restored;
            this.dirty = savedDirty;
            this.editorTab = savedTab;
            try {
                this.history.reset(StudioJsonCodec.toJsonString(editingSpec, true));
            } catch (Throwable ignored) {
                this.history.clear();
            }
            canvasView.setSpec(editingSpec);
            bindInspectorToSelection();
            renderTopBar();
            renderEditorSubTabs();
            if (savedGuide) {
                openGuideInternal(0);
            } else {
                applyEditorTab(savedTab);
            }
        } else if (savedGuide) {
            openGuideInternal(0);
        }
        if (savedInstanceState.getBoolean(STATE_PENDING_EXPORT_IS_EDITING, false)) {
            pendingExportSpec = editingSpec;
        } else {
            pendingExportSpec = readStateDraft(savedInstanceState.getString(STATE_PENDING_EXPORT_DRAFT), true);
        }
        if (savedInstanceState.getBoolean(STATE_PENDING_FONT_IS_EDITING, false)) {
            pendingFontSpec = editingSpec;
        } else {
            pendingFontSpec = readStateDraft(savedInstanceState.getString(STATE_PENDING_FONT_DRAFT), true);
        }
    }

    private String writeStateDraft(String tag, LayoutSpec spec) {
        if (spec == null) return null;
        try {
            File f = new File(getCacheDir(), "studio_state_" + tag + ".json");
            String json = StudioJsonCodec.toJsonString(spec, true);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(json.getBytes(StandardCharsets.UTF_8));
            }
            return f.getAbsolutePath();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private LayoutSpec readStateDraft(String path, boolean deleteAfter) {
        if (path == null || path.isEmpty()) return null;
        File f = new File(path);
        if (!f.exists()) return null;
        try (InputStream is = new java.io.FileInputStream(f)) {
            return StudioJsonCodec.fromJsonString(StudioStore.readStream(is));
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (deleteAfter) {
                try { f.delete(); } catch (Throwable ignored) {}
            }
        }
    }

    private void showFatalErrorView(Throwable t) {
        fatalError = true;
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF141820);
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(36, 48, 36, 48);
        TextView hdr = new TextView(this);
        hdr.setText("Gboard Studio recovered from a startup error");
        hdr.setTextColor(0xFFFFB4AB);
        hdr.setTextSize(17f);
        hdr.setTypeface(Typeface.DEFAULT_BOLD);
        ll.addView(hdr);
        TextView msg = new TextView(this);
        msg.setText(sw.toString());
        msg.setTextColor(0xFFE6EDF3);
        msg.setTextSize(11.5f);
        msg.setTypeface(Typeface.MONOSPACE);
        msg.setPadding(0, 20, 0, 20);
        ll.addView(msg);
        sv.addView(ll);
        setContentView(sv);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (fatalError || homeView == null || theme == null || windowOverlayRoot == null) return;
        handleLaunchIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (fatalError) return;
        StudioKeyboardController.setLiveObserver(this);
        if (editingSpec == null && homeView != null) {
            refreshHome();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        StudioKeyboardController.setLiveObserver(null);
    }

    @Override
    public void onBackPressed() {
        if (fatalError || theme == null || windowOverlayRoot == null) {
            super.onBackPressed();
            return;
        }
        if (guideVisible) {
            closeGuide();
        } else if (editingSpec != null) {
            confirmLeaveEditor();
        } else {
            super.onBackPressed();
        }
    }

    private void buildUi() {
        windowOverlayRoot = new FrameLayout(this);
        windowOverlayRoot.setBackgroundColor(theme.bgPage);
        windowOverlayRoot.setFitsSystemWindows(true);

        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(theme.bgPage);
        windowOverlayRoot.addView(rootLayout, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        snackbarHost = new FrameLayout(this);
        snackbarHost.setTag(StudioUiTheme.TAG_SNACKBAR_HOST);
        snackbarHost.setClickable(false);
        snackbarHost.setFocusable(false);
        windowOverlayRoot.addView(snackbarHost, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(theme.bgPage);
        topBar.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));
        rootLayout.addView(topBar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        editorSubTabs = new LinearLayout(this);
        editorSubTabs.setOrientation(LinearLayout.HORIZONTAL);
        editorSubTabs.setBackgroundColor(theme.bgSurface);
        editorSubTabs.setPadding(theme.dp(12), theme.dp(2), theme.dp(12), theme.dp(10));
        editorSubTabs.setVisibility(View.GONE);
        rootLayout.addView(editorSubTabs, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentFrame = new FrameLayout(this);
        rootLayout.addView(contentFrame, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        buildSandboxPanel();
        buildHomeView();
        buildEditorViews();
        showHome();
        applySystemBarsColor();
    }

    private void buildSandboxPanel() {
        sandboxPanel = theme.card(this, 14);
        sandboxPanel.setVisibility(View.GONE);
        sandboxPanel.setBackground(theme.roundRect(theme.bgSurface, 24f, StudioUiTheme.withAlpha(theme.accent, 0x44), 0.75f));
        sandboxPanel.setElevation(theme.dp(6));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        View kbBadge = theme.iconButton(this, "keyboard", "KB", 30, theme.accentTonalBg, theme.accentTonalText, 0, null);
        LinearLayout.LayoutParams kblp = new LinearLayout.LayoutParams(theme.dp(30), theme.dp(30));
        kblp.rightMargin = theme.dp(8);
        hdr.addView(kbBadge, kblp);

        TextView title = new TextView(this);
        title.setText("Live Test Sandbox");
        title.setTextColor(theme.textPrimary);
        StudioUiTheme.applyTitle(title, 14f);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(title);

        TextView imeBtn = theme.actionChip(this, "globe", "IME", false, new View.OnClickListener() {
            @Override public void onClick(View v) { openImePicker(); }
        });
        applyTonalPillChip(imeBtn, "globe");
        imeBtn.setPadding(theme.dp(11), theme.dp(6), theme.dp(12), theme.dp(6));
        imeBtn.setMinimumHeight(theme.dp(34));
        hdr.addView(imeBtn);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = theme.dp(4);
        hdr.addView(theme.iconButton(this, "delete", "Clr", 30, theme.bgSurfaceAlt, theme.textSecondary, 0, new View.OnClickListener() {
            @Override public void onClick(View v) { sandboxEdit.setText(""); }
        }), lp);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        closeLp.leftMargin = theme.dp(2);
        hdr.addView(theme.iconButton(this, "close", "X", 30, theme.bgSurfaceAlt, theme.textSecondary, 0, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleSandbox(false); }
        }), closeLp);
        sandboxPanel.addView(hdr);

        sandboxEdit = theme.editText(this, "Type here to test your live keyboard (Save pushes updates immediately)...", "", false);
        sandboxEdit.setMinLines(2);
        sandboxEdit.setMaxLines(3);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = theme.dp(8);
        sandboxPanel.addView(sandboxEdit, elp);

        sandboxTelemetry = theme.label(this, "Event monitor ready (type with Gboard Studio active).", 11f, false, theme.textSecondary);
        sandboxTelemetry.setTypeface(Typeface.MONOSPACE);
        sandboxTelemetry.setBackground(theme.roundRect(theme.bgSurfaceAlt, 14f, 0, 0f));
        sandboxTelemetry.setPadding(theme.dp(12), theme.dp(7), theme.dp(12), theme.dp(7));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = theme.dp(7);
        sandboxPanel.addView(sandboxTelemetry, tLp);

        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.setMargins(theme.dp(12), theme.dp(4), theme.dp(12), theme.dp(10));
        rootLayout.addView(sandboxPanel, sblp);
    }

    private void applyTonalPillChip(TextView tv, String iconKey) {
        if (tv == null) return;
        tv.setBackground(theme.pillSurface(theme.accentTonalBg, theme.bgKeySelected, 0, 0f));
        tv.setTextColor(theme.accentTonalText);
        if (iconKey != null && !iconKey.isEmpty()) {
            Drawable d = theme.nativeIcon(this, iconKey, theme.accentTonalText);
            if (d != null) {
                int s = theme.dp(15);
                d.setBounds(0, 0, s, s);
                tv.setCompoundDrawablesRelative(d, null, null, null);
                tv.setCompoundDrawablePadding(theme.dp(5));
            }
        }
    }

    private void buildHomeView() {
        homeView = new StudioHomeView(this, theme, new StudioHomeView.Listener() {
            @Override public void onEditLayout(LayoutSpec spec) {
                openEditor(spec);
            }
            @Override public void onPickFont(final LayoutSpec spec) {
                showHomeFontPickerDialog(spec);
            }
            @Override public void onActivateLayout(LayoutSpec spec) {
                StudioStore.setActiveLayout(LayoutStudioActivity.this, spec.studioId);
                StudioKeyboardControllerLiveRestart();
                refreshHome();
                toast("Switched primary to '" + spec.displayName + "'");
            }
            @Override public void onToggleActivated(LayoutSpec spec) {
                boolean nowOn = StudioStore.toggleEnabled(LayoutStudioActivity.this, spec.studioId);
                StudioKeyboardControllerLiveRestart();
                refreshHome();
                int cnt = StudioStore.resolveEnabledLayouts(LayoutStudioActivity.this, StudioStore.loadIndex(LayoutStudioActivity.this)).size();
                toast(nowOn
                    ? ("Activated '" + spec.displayName + "' (" + cnt + " active together)")
                    : ("Deactivated '" + spec.displayName + "'"));
            }
            @Override public void onTogglePin(LayoutSpec spec) {
                boolean pinned = StudioStore.togglePin(LayoutStudioActivity.this, spec.studioId);
                refreshHome();
                toast(pinned ? ("Pinned '" + spec.displayName + "' to Quick Bar") : ("Unpinned '" + spec.displayName + "'"));
            }
            @Override public void onSetQuickBarMode(String mode) {
                StudioStore.setQuickBarMode(LayoutStudioActivity.this, mode);
                StudioKeyboardControllerLiveRestart();
                refreshHome();
            }
            @Override public void onReorderEnabled(List<String> newOrder) {
                StudioStore.reorderEnabledIds(LayoutStudioActivity.this, newOrder);
                StudioKeyboardControllerLiveRestart();
                refreshHome();
                toast("Updated Switcher Bar order");
            }
            @Override public void onTestLayout(LayoutSpec spec) {
                StudioStore.setActiveLayout(LayoutStudioActivity.this, spec.studioId);
                StudioKeyboardControllerLiveRestart();
                refreshHome();
                toggleSandbox(true);
                toast("Testing '" + spec.displayName + "' live");
            }
            @Override public void onBindAutoRule(LayoutSpec spec) {
                showAutoRuleDialog(spec);
            }
            @Override public void onEditAutoRule(String ruleKey, String studioId) {
                showEditAutoRuleDialog(ruleKey, studioId);
            }
            @Override public void onRemoveAutoRule(String ruleKey) {
                StudioStore.setAutoRule(LayoutStudioActivity.this, ruleKey, null);
                refreshHome();
                toast("Removed auto-switch rule: " + ruleKey);
            }
            @Override public void onCreateNewLayout(String templateKind) {
                createAndOpenTemplate(templateKind);
            }
            @Override public void onOpenStockImporter() {
                showStockImporterDialog();
            }
            @Override public void onImportFromFile() {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                safeStartActivityForResult(i, REQ_IMPORT_JSON, "No document picker app found", false, false);
            }
            @Override public void onImportFromPaste() {
                showPasteJsonDialog();
            }
            @Override public void onExportJson(LayoutSpec spec) {
                launchSaveJsonSaf(spec);
            }
            @Override public void onExportMoshiJson(LayoutSpec spec) {
                launchSaveMoshiJsonSaf(spec);
            }
            @Override public void onExportXmlZip(LayoutSpec spec) {
                launchSaveZipSaf(spec);
            }
            @Override public void onShareJson(LayoutSpec spec) {
                shareLayoutJson(spec);
            }
            @Override public void onDuplicateLayout(LayoutSpec spec) {
                LayoutSpec copy = spec.copy();
                copy.studioId = StudioStore.generateId(spec.variant + "_copy");
                copy.variant = copy.variant + "_copy";
                copy.name = copy.variant;
                copy.displayName = spec.displayName + " (Copy)";
                StudioStore.saveLayout(LayoutStudioActivity.this, copy);
                refreshHome();
                toast("Duplicated as " + copy.displayName);
            }
            @Override public void onDuplicateAsVariant(LayoutSpec spec) {
                LayoutSpec copy = StudioStore.duplicateAsVariant(spec, StudioStore.listLayouts(LayoutStudioActivity.this));
                if (copy == null) {
                    toast("Could not create variant copy");
                    return;
                }
                StudioStore.saveLayout(LayoutStudioActivity.this, copy);
                refreshHome();
                toast("Created variant '" + copy.displayName + "'");
            }
            @Override public void onDeleteLayout(final LayoutSpec spec) {
                theme.dialog(LayoutStudioActivity.this, "Delete Layout?")
                    .setIcon("delete")
                    .setDestructive(true)
                    .setMessage("Delete '" + spec.displayName + "' (" + spec.variant + ") permanently? This cannot be undone.")
                    .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            StudioStore.deleteLayout(LayoutStudioActivity.this, spec.studioId);
                            refreshHome();
                            toast("Deleted " + spec.displayName);
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            }
            @Override public void onOpenImeSettings() {
                safeOpenImeSettings();
            }
            @Override public void onOpenImePicker() {
                openImePicker();
            }
        });
    }

    private void buildEditorViews() {
        editorSplitLayout = new LinearLayout(this);
        editorSplitLayout.setOrientation(LinearLayout.VERTICAL);
        editorSplitLayout.setBackgroundColor(theme.bgPage);

        canvasView = new KeyboardCanvasView(this, theme, new KeyboardCanvasView.Listener() {
            @Override public void onSpecMutated(String reason) {
                recordMutation(reason);
                bindInspectorToSelection();
            }
            @Override public void onKeySelected(int row, int col, String activeLayer) {
                bindInspectorToSelection();
            }
        });
        editorSplitLayout.addView(canvasView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        inspectorSheet = new KeyInspectorSheet(this, theme, new KeyInspectorSheet.Listener() {
            @Override public void onKeyMutated(String reason) {
                recordMutation(reason);
                canvasView.refreshBoardOnly();
            }
            @Override public void onNavigateKey(int deltaCol) {
                List<List<KeySpec>> rows = canvasView.getActivePageRows();
                int r = canvasView.getSelectedRow();
                int c = canvasView.getSelectedCol() + deltaCol;
                if (r >= 0 && r < rows.size()) {
                    List<KeySpec> row = rows.get(r);
                    if (c < 0 && r > 0) {
                        r--;
                        c = rows.get(r).size() - 1;
                    } else if (c >= row.size() && r < rows.size() - 1) {
                        r++;
                        c = 0;
                    }
                    canvasView.selectKey(r, c);
                }
            }
            @Override public void onMoveKeyOrder(int deltaCol) {
                List<List<KeySpec>> rows = canvasView.getActivePageRows();
                int r = canvasView.getSelectedRow();
                int c = canvasView.getSelectedCol();
                int nc = c + deltaCol;
                if (r >= 0 && r < rows.size()) {
                    List<KeySpec> row = rows.get(r);
                    if (c >= 0 && c < row.size() && nc >= 0 && nc < row.size()) {
                        KeySpec tmp = row.get(c);
                        row.set(c, row.get(nc));
                        row.set(nc, tmp);
                        recordMutation("Reorder key");
                        canvasView.selectKey(r, nc);
                    }
                }
            }
            @Override public void onDuplicateCurrentKey() {
                List<List<KeySpec>> rows = canvasView.getActivePageRows();
                int r = canvasView.getSelectedRow();
                int c = canvasView.getSelectedCol();
                if (r >= 0 && r < rows.size() && c >= 0 && c < rows.get(r).size()) {
                    rows.get(r).add(c + 1, rows.get(r).get(c).copy());
                    recordMutation("Duplicate key");
                    canvasView.selectKey(r, c + 1);
                }
            }
            @Override public void onDeleteCurrentKey() {
                List<List<KeySpec>> rows = canvasView.getActivePageRows();
                int r = canvasView.getSelectedRow();
                int c = canvasView.getSelectedCol();
                if (r >= 0 && r < rows.size() && rows.get(r).size() > 1 && c >= 0 && c < rows.get(r).size()) {
                    rows.get(r).remove(c);
                    recordMutation("Delete key");
                    canvasView.selectKey(r, Math.max(0, c - 1));
                } else {
                    toast("A row must keep at least one key.");
                }
            }
            @Override public void onToggleExpandInspector() {
                boolean nextCollapse = !canvasView.isCollapsed();
                canvasView.setCollapsed(nextCollapse);
                inspectorSheet.setExpandedState(nextCollapse);
            }
        });
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        int ip = theme.dp(8);
        ilp.setMargins(ip, 0, ip, ip);
        editorSplitLayout.addView(inspectorSheet, ilp);

        settingsView = new LayoutSettingsView(this, theme, new LayoutSettingsView.Listener() {
            @Override public void onSpecMutated(String reason) {
                recordMutation(reason);
            }
            @Override public void onSpecReplaced(LayoutSpec newSpec, String reason) {
                editingSpec = newSpec;
                recordMutation(reason);
                canvasView.setSpec(editingSpec);
                bindInspectorToSelection();
            }
            @Override public void onRequestImportFont(LayoutSpec spec) {
                launchImportFontSaf(spec);
            }
        });
    }

    private void showGuide(final int initialTab) {
        if (settingsView != null && settingsView.isRawJsonDirty()) {
            theme.dialog(this, "Unapplied JSON Changes")
                .setMessage("Discard unapplied Raw JSON edits and open Guide?")
                .setNeutralButton("Discard", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        settingsView.clearRawJsonDirty();
                        openGuideInternal(initialTab);
                    }
                })
                .setNegativeButton("Stay", null)
                .show();
            return;
        }
        openGuideInternal(initialTab);
    }

    private void openGuideInternal(int initialTab) {
        guideVisible = true;
        editorSubTabs.setVisibility(View.GONE);
        contentFrame.removeAllViews();
        StudioGuideView guide = new StudioGuideView(this, theme, new StudioGuideView.Listener() {
            @Override public void onCloseGuide() { closeGuide(); }
            @Override public void onOpenImeSettings() { safeOpenImeSettings(); }
            @Override public void onOpenImePicker() { openImePicker(); }
        }, initialTab);
        contentFrame.addView(guide, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        renderTopBar();
    }

    private void closeGuide() {
        guideVisible = false;
        if (editingSpec != null) {
            applyEditorTab(editorTab);
            renderTopBar();
        } else {
            showHome();
        }
    }

    private void showHome() {
        guideVisible = false;
        editingSpec = null;
        dirty = false;
        if (settingsView != null) settingsView.clearRawJsonDirty();
        if (canvasView != null) canvasView.setSpec(null);
        history.clear();
        editorSubTabs.setVisibility(View.GONE);
        contentFrame.removeAllViews();
        contentFrame.addView(homeView);
        refreshHome();
        renderTopBar();
    }

    private void refreshHome() {
        if (homeView == null) return;
        homeView.refresh(StudioStore.listLayouts(this), StudioStore.loadIndex(this));
    }

    private void openEditor(LayoutSpec spec) {
        this.editingSpec = spec.copy();
        this.dirty = false;
        this.editorTab = 0;
        if (settingsView != null) settingsView.clearRawJsonDirty();
        try {
            this.history.reset(StudioJsonCodec.toJsonString(editingSpec, true));
        } catch (Throwable ignored) {
            this.history.clear();
        }
        canvasView.setSpec(editingSpec);
        bindInspectorToSelection();
        renderTopBar();
        renderEditorSubTabs();
        applyEditorTab(0);
    }

    private void showEditorTab(final int idx) {
        if (settingsView != null && settingsView.isRawJsonDirty() && idx != editorTab) {
            theme.dialog(this, "Unapplied JSON Changes")
                .setMessage("Discard unapplied Raw JSON edits and switch tab?")
                .setNeutralButton("Discard", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        settingsView.clearRawJsonDirty();
                        applyEditorTab(idx);
                    }
                })
                .setNegativeButton("Stay", null)
                .show();
            return;
        }
        applyEditorTab(idx);
    }

    private void applyEditorTab(int idx) {
        this.editorTab = idx;
        renderEditorSubTabs();
        contentFrame.removeAllViews();
        if (idx == 0) {
            canvasView.setSpec(editingSpec);
            canvasView.setCollapsed(false);
            inspectorSheet.setExpandedState(false);
            bindInspectorToSelection();
            contentFrame.addView(editorSplitLayout, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else if (idx == 1) {
            settingsView.bindMode(editingSpec, LayoutSettingsView.MODE_DYNAMIC);
            contentFrame.addView(settingsView);
        } else if (idx == 2) {
            settingsView.bindMode(editingSpec, LayoutSettingsView.MODE_SETTINGS);
            contentFrame.addView(settingsView);
        } else {
            settingsView.bindMode(editingSpec, LayoutSettingsView.MODE_JSON);
            contentFrame.addView(settingsView);
        }
    }

    private void applySystemBarsColor() {
        if (theme == null || getWindow() == null) return;
        try {
            int statusColor = (guideVisible || editingSpec != null) ? theme.bgSurface : theme.bgPage;
            int navColor = theme.bgPage;
            Window w = getWindow();
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(statusColor);
            w.setNavigationBarColor(navColor);
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController ic = w.getInsetsController();
                if (ic != null) {
                    int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ic.setSystemBarsAppearance(theme.dark ? 0 : mask, mask);
                }
            } else {
                View decor = w.getDecorView();
                if (decor != null) {
                    int flags = decor.getSystemUiVisibility();
                    int lightMask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    flags = theme.dark ? (flags & ~lightMask) : (flags | lightMask);
                    decor.setSystemUiVisibility(flags);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void renderTopBar() {
        applySystemBarsColor();
        topBar.removeAllViews();
        if (guideVisible) {
            topBar.setBackgroundColor(theme.bgSurface);
            View backBtn = theme.iconButton(this, "arrow_left", "<", 34, theme.bgSurfaceAlt, theme.textPrimary, 0, new View.OnClickListener() {
                @Override public void onClick(View v) { closeGuide(); }
            });
            topBar.addView(backBtn);
            TextView title = new TextView(this);
            title.setText("Tutorial & Reference");
            title.setTextColor(theme.textPrimary);
            StudioUiTheme.applyHeadline(title, 18f);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = theme.dp(10);
            topBar.addView(title, tlp);
            return;
        }
        if (editingSpec == null) {
            topBar.setBackgroundColor(theme.bgPage);
            View logo = theme.iconButton(this, "keyboard", "GS", 38, theme.accentTonalBg, theme.accentTonalText, 0, null);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(theme.dp(38), theme.dp(38));
            llp.rightMargin = theme.dp(10);
            topBar.addView(logo, llp);

            TextView title = new TextView(this);
            title.setText("Gboard Studio");
            title.setTextColor(theme.textPrimary);
            StudioUiTheme.applyHeadline(title, 20f);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            topBar.addView(title);

            View guideBtn = theme.iconButton(this, "info", "?", 34, theme.bgSurfaceAlt, theme.textSecondary, 0, new View.OnClickListener() {
                @Override public void onClick(View v) { showGuide(0); }
            });
            topBar.addView(guideBtn);

            View imeBtn = theme.iconButton(this, "globe", "IME", 34, theme.bgSurfaceAlt, theme.textSecondary, 0, new View.OnClickListener() {
                @Override public void onClick(View v) { openImePicker(); }
            });
            topBar.addView(imeBtn);

            TextView sbBtn = theme.actionChip(this, "keyboard", sandboxVisible ? "Hide Test" : "Test", sandboxVisible, new View.OnClickListener() {
                @Override public void onClick(View v) { toggleSandbox(!sandboxVisible); }
            });
            if (!sandboxVisible) {
                applyTonalPillChip(sbBtn, "keyboard");
            }
            sbBtn.setPadding(theme.dp(12), theme.dp(7), theme.dp(13), theme.dp(7));
            LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tblp.leftMargin = theme.dp(4);
            tblp.rightMargin = theme.dp(2);
            topBar.addView(sbBtn, tblp);

            final View homeMore = theme.iconButton(this, "more", "...", 34, theme.bgSurfaceAlt, theme.textPrimary, 0, new View.OnClickListener() {
                @Override public void onClick(View v) { showHomeMenu(v); }
            });
            topBar.addView(homeMore);
            return;
        }

        topBar.setBackgroundColor(theme.bgSurface);
        View backBtn = theme.iconButton(this, "arrow_left", "<", 34, theme.bgSurfaceAlt, theme.textPrimary, 0, new View.OnClickListener() {
            @Override public void onClick(View v) { confirmLeaveEditor(); }
        });
        topBar.addView(backBtn);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        String disp = editingSpec.displayName != null && !editingSpec.displayName.isEmpty() ? editingSpec.displayName : editingSpec.variant;
        TextView title = new TextView(this);
        title.setText(disp + (dirty ? " \u2022" : ""));
        title.setTextColor(theme.textPrimary);
        StudioUiTheme.applyHeadline(title, 16f);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(title);
        TextView sub = theme.label(this, editingSpec.language + " \u2022 " + editingSpec.variant, 11f, false, theme.textSecondary);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(sub);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = theme.dp(6);
        tlp.rightMargin = theme.dp(4);
        topBar.addView(titleCol, tlp);

        boolean canUndo = history.canUndo();
        boolean canRedo = history.canRedo();
        View undoBtn = theme.iconButton(
            this, "undo", "Undo", 30,
            canUndo ? theme.accentTonalBg : theme.bgSurfaceAlt,
            canUndo ? theme.accentTonalText : theme.textSecondary,
            0,
            new View.OnClickListener() {
                @Override public void onClick(View v) { performUndo(); }
            }
        );
        View redoBtn = theme.iconButton(
            this, "redo", "Redo", 30,
            canRedo ? theme.accentTonalBg : theme.bgSurfaceAlt,
            canRedo ? theme.accentTonalText : theme.textSecondary,
            0,
            new View.OnClickListener() {
                @Override public void onClick(View v) { performRedo(); }
            }
        );
        topBar.addView(undoBtn);
        topBar.addView(redoBtn);

        TextView testBtn = theme.actionChip(this, "keyboard", sandboxVisible ? "Hide" : "Test", sandboxVisible, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleSandbox(!sandboxVisible); }
        });
        if (!sandboxVisible) {
            applyTonalPillChip(testBtn, "keyboard");
        }
        testBtn.setPadding(theme.dp(10), theme.dp(7), theme.dp(11), theme.dp(7));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.rightMargin = theme.dp(5);
        topBar.addView(testBtn, ulp);

        TextView saveBtn = theme.actionChip(this, "check", dirty ? "Save" : "Saved", dirty, new View.OnClickListener() {
            @Override public void onClick(View v) { saveAndApplyLive(); }
        });
        if (!dirty) {
            applyTonalPillChip(saveBtn, "check");
        }
        saveBtn.setPadding(theme.dp(11), theme.dp(7), theme.dp(12), theme.dp(7));
        topBar.addView(saveBtn);

        final View moreBtn = theme.iconButton(this, "more", "...", 32, theme.bgSurfaceAlt, theme.textPrimary, 0, new View.OnClickListener() {
            @Override public void onClick(View v) { showEditorMenu(v); }
        });
        topBar.addView(moreBtn);
    }

    private void showHomeMenu(View anchor) {
        List<StudioUiTheme.MenuOption> opts = new ArrayList<>();
        opts.add(new StudioUiTheme.MenuOption("export", "Backup All (.zip)", false, false, new Runnable() {
            @Override public void run() { launchBackupAllSaf(); }
        }));
        opts.add(new StudioUiTheme.MenuOption("undo", "Restore All (.zip)", false, false, new Runnable() {
            @Override public void run() { launchRestoreAllSaf(); }
        }));
        opts.add(new StudioUiTheme.MenuOption("info", "Tutorial", false, false, new Runnable() {
            @Override public void run() { showGuide(0); }
        }));
        opts.add(new StudioUiTheme.MenuOption("search", "Complete Reference", false, false, new Runnable() {
            @Override public void run() { showGuide(1); }
        }));
        opts.add(new StudioUiTheme.MenuOption("tune", "Developer Schema Labels", theme.devLabels, false, new Runnable() {
            @Override public void run() { toggleDevLabels(); }
        }));
        opts.add(new StudioUiTheme.MenuOption("globe", "Switch Active Keyboard", false, false, new Runnable() {
            @Override public void run() { openImePicker(); }
        }));
        opts.add(new StudioUiTheme.MenuOption("settings", "System Input Settings", false, false, new Runnable() {
            @Override public void run() { safeOpenImeSettings(); }
        }));
        theme.showActionMenu(this, anchor, opts);
    }

    private void toggleDevLabels() {
        theme.devLabels = !theme.devLabels;
        StudioStore.setDevLabels(this, theme.devLabels);
        if (editingSpec != null) {
            showEditorTab(editorTab);
        }
        toast(theme.devLabels ? "Developer schema labels enabled" : "Plain-language labels enabled");
    }

    private void renderEditorSubTabs() {
        if (editingSpec == null) {
            editorSubTabs.setVisibility(View.GONE);
            return;
        }
        editorSubTabs.setVisibility(View.VISIBLE);
        editorSubTabs.removeAllViews();
        LinearLayout track = theme.segmentedTrack(this);
        String[] labels = {"Design", "Dynamic", "Settings", "JSON"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView tab = theme.segmentedTab(this, null, labels[i], editorTab == i, new View.OnClickListener() {
                @Override public void onClick(View v) { showEditorTab(idx); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < labels.length - 1) lp.rightMargin = theme.dp(2);
            track.addView(tab, lp);
        }
        editorSubTabs.addView(track, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void showEditorMenu(View anchor) {
        List<StudioUiTheme.MenuOption> opts = new ArrayList<>();
        opts.add(new StudioUiTheme.MenuOption("keyboard", sandboxVisible ? "Hide Test Sandbox" : "Test Keyboard Sandbox", sandboxVisible, false, new Runnable() {
            @Override public void run() { toggleSandbox(!sandboxVisible); }
        }));
        opts.add(new StudioUiTheme.MenuOption("info", "Validate Schema & Rules", false, false, new Runnable() {
            @Override public void run() { showValidationDialog(); }
        }));
        opts.add(new StudioUiTheme.MenuOption("tune", "Set App / Type Auto-Rule", false, false, new Runnable() {
            @Override public void run() { showAutoRuleDialog(editingSpec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("export", "Export Clean JSON (.json)", false, false, new Runnable() {
            @Override public void run() { launchSaveJsonSaf(editingSpec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("export", "Export Moshi JSON (_moshi.json)", false, false, new Runnable() {
            @Override public void run() { launchSaveMoshiJsonSaf(editingSpec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("export", "Export Gboard XML Bundle (.zip)", false, false, new Runnable() {
            @Override public void run() { launchSaveZipSaf(editingSpec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("share", "Share JSON", false, false, new Runnable() {
            @Override public void run() { shareLayoutJson(editingSpec); }
        }));
        opts.add(new StudioUiTheme.MenuOption("info", "Tutorial & Reference", false, false, new Runnable() {
            @Override public void run() { showGuide(1); }
        }));
        opts.add(new StudioUiTheme.MenuOption("tune", "Developer Schema Labels", theme.devLabels, false, new Runnable() {
            @Override public void run() { toggleDevLabels(); }
        }));
        theme.showActionMenu(this, anchor, opts);
    }

    private void saveAndApplyLive() {
        if (editingSpec == null) return;
        if (settingsView != null && settingsView.isRawJsonDirty()) {
            theme.dialog(this, "Unapplied JSON Changes")
                .setMessage("You have unapplied Raw JSON edits. Saving now will NOT include them unless you tap 'Apply JSON Changes' first.")
                .setPositiveButton("Save Anyway", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        saveAndApplyLiveInternal();
                    }
                })
                .setNegativeButton("Stay", null)
                .show();
            return;
        }
        saveAndApplyLiveInternal();
    }

    private void saveAndApplyLiveInternal() {
        if (editingSpec == null) return;
        StudioValidator.ValidationResult vr = StudioValidator.validate(editingSpec);
        StudioStore.saveLayout(this, editingSpec);
        StudioStore.setActiveLayout(this, editingSpec.studioId);
        dirty = false;
        renderTopBar();
        StudioKeyboardControllerLiveRestart();
        toast(vr.isValid()
            ? "Saved & pushed live! (" + editingSpec.displayName + ")"
            : "Saved with " + vr.errors.size() + " warning/error(s) — check Validator");
    }

    private void showAutoRuleDialog(final LayoutSpec spec) {
        final String[] presets = {
            "type:number (Number fields)",
            "type:phone (Phone dialer fields)",
            "type:email (Email fields)",
            "type:uri (URL / address bars)",
            "type:password (Password inputs)",
            "type:multiline (Multi-line notes / chat)",
            "Custom App Package (pkg:...)"
        };
        final String[] keys = {"type:number", "type:phone", "type:email", "type:uri", "type:password", "type:multiline", "__pkg__"};
        theme.dialog(this, "Auto-Switch to '" + spec.displayName + "' when:")
            .setItems(presets, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (!"__pkg__".equals(keys[which])) {
                        StudioStore.setAutoRule(LayoutStudioActivity.this, keys[which], spec.studioId);
                        refreshHome();
                        toast("Auto-rule saved: " + keys[which] + " -> " + spec.displayName);
                        return;
                    }
                    final EditText pkEt = theme.editText(LayoutStudioActivity.this, "App package name (e.g. com.termux)", "", true);
                    theme.dialog(LayoutStudioActivity.this, "Auto-Switch for App Package")
                        .setView(pkEt)
                        .setPositiveButton("Bind App", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dd, int ww) {
                                String pk = pkEt.getText() != null ? pkEt.getText().toString().trim() : "";
                                if (!pk.isEmpty()) {
                                    String rk = pk.startsWith("pkg:") ? pk : ("pkg:" + pk);
                                    StudioStore.setAutoRule(LayoutStudioActivity.this, rk, spec.studioId);
                                    refreshHome();
                                    toast("Auto-rule saved: " + rk);
                                }
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void showEditAutoRuleDialog(final String oldRuleKey, final String currentStudioId) {
        final List<LayoutSpec> layouts = StudioStore.listLayouts(this);
        if (layouts.isEmpty()) {
            toast("No layouts available");
            return;
        }
        final String[] selectedId = new String[] { currentStudioId != null ? currentStudioId : "" };
        boolean foundTarget = false;
        for (LayoutSpec s : layouts) {
            if (selectedId[0].equals(s.studioId)) {
                foundTarget = true;
                break;
            }
        }
        if (!foundTarget) {
            selectedId[0] = layouts.get(0).studioId;
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        box.addView(theme.label(this, "Rule Key (type:... or pkg:...)", 12f, true, theme.textSecondary));
        final EditText keyEt = theme.editText(this, "e.g. type:email or pkg:com.termux", oldRuleKey != null ? oldRuleKey : "", true);
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        klp.topMargin = theme.dp(4);
        box.addView(keyEt, klp);

        HorizontalScrollView presetScroll = new HorizontalScrollView(this);
        presetScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        final String[] presetKeys = {
            "type:number", "type:phone", "type:email", "type:uri", "type:password", "type:multiline"
        };
        for (final String pk : presetKeys) {
            TextView chip = theme.pillButton(this, pk.substring("type:".length()), pk.equals(oldRuleKey));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    keyEt.setText(pk);
                    keyEt.setSelection(pk.length());
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = theme.dp(5);
            presetRow.addView(chip, clp);
        }
        presetScroll.addView(presetRow);
        LinearLayout.LayoutParams pslp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pslp.topMargin = theme.dp(8);
        pslp.bottomMargin = theme.dp(10);
        box.addView(presetScroll, pslp);

        box.addView(theme.label(this, "Target Layout", 12f, true, theme.textSecondary));
        final LinearLayout targetList = new LinearLayout(this);
        targetList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tllp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tllp.topMargin = theme.dp(4);
        box.addView(targetList, tllp);

        final Runnable[] renderTargets = new Runnable[1];
        renderTargets[0] = new Runnable() {
            @Override public void run() {
                targetList.removeAllViews();
                for (final LayoutSpec s : layouts) {
                    boolean sel = s.studioId != null && s.studioId.equals(selectedId[0]);
                    LinearLayout row = new LinearLayout(LayoutStudioActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setBackground(theme.roundRect(
                        sel ? theme.accentTonalBg : theme.bgSurface,
                        10f,
                        sel ? theme.accent : theme.border,
                        sel ? 1.3f : 0.7f
                    ));
                    row.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = theme.dp(5);

                    LinearLayout col = new LinearLayout(LayoutStudioActivity.this);
                    col.setOrientation(LinearLayout.VERTICAL);
                    String t = (s.displayName != null && !s.displayName.isEmpty()) ? s.displayName : s.variant;
                    col.addView(theme.label(LayoutStudioActivity.this, t + (sel ? "  \u2713" : ""), 13f, sel,
                        sel ? theme.accentTonalText : theme.textPrimary));
                    col.addView(theme.label(LayoutStudioActivity.this, s.language + " \u2022 " + s.variant, 11f, false, theme.textSecondary));
                    row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    row.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            selectedId[0] = s.studioId;
                            renderTargets[0].run();
                        }
                    });
                    targetList.addView(row, rlp);
                }
            }
        };
        renderTargets[0].run();

        theme.dialog(this, "Edit Auto-Switch Rule")
            .setIcon("tune")
            .setView(box)
            .setPositiveButton("Save Rule", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String newKey = keyEt.getText() != null ? keyEt.getText().toString().trim() : "";
                    if (newKey.isEmpty()) {
                        toast("Rule key cannot be empty");
                        return;
                    }
                    if (!newKey.equals(oldRuleKey) && !newKey.startsWith("type:") && !newKey.startsWith("pkg:")) {
                        newKey = "pkg:" + newKey;
                    }
                    if (selectedId[0] == null || selectedId[0].isEmpty()) {
                        toast("Select a target layout");
                        return;
                    }
                    if (oldRuleKey != null && !oldRuleKey.equals(newKey)) {
                        StudioStore.setAutoRule(LayoutStudioActivity.this, oldRuleKey, null);
                    }
                    StudioStore.setAutoRule(LayoutStudioActivity.this, newKey, selectedId[0]);
                    refreshHome();
                    String targetName = selectedId[0];
                    for (LayoutSpec s : layouts) {
                        if (selectedId[0].equals(s.studioId)) {
                            targetName = (s.displayName != null && !s.displayName.isEmpty()) ? s.displayName : s.variant;
                            break;
                        }
                    }
                    toast("Auto-rule updated: " + newKey + " -> " + targetName);
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void StudioKeyboardControllerLiveRestart() {
        if (sandboxVisible && sandboxEdit != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.restartInput(sandboxEdit);
            }
        }
    }

    private void recordMutation(String reason) {
        if (editingSpec != null) {
            try {
                history.record(StudioJsonCodec.toJsonString(editingSpec, true), reason);
            } catch (Throwable ignored) {}
        }
        dirty = true;
        renderTopBar();
    }

    private void performUndo() {
        if (!history.canUndo() || editingSpec == null) return;
        try {
            String prev = history.undo();
            if (prev == null || prev.isEmpty()) return;
            editingSpec = StudioJsonCodec.fromJsonString(prev);
            if (settingsView != null) settingsView.clearRawJsonDirty();
            dirty = true;
            renderTopBar();
            applyEditorTab(editorTab);
        } catch (Throwable ignored) {}
    }

    private void performRedo() {
        if (!history.canRedo() || editingSpec == null) return;
        try {
            String next = history.redo();
            if (next == null || next.isEmpty()) return;
            editingSpec = StudioJsonCodec.fromJsonString(next);
            if (settingsView != null) settingsView.clearRawJsonDirty();
            dirty = true;
            renderTopBar();
            applyEditorTab(editorTab);
        } catch (Throwable ignored) {}
    }

    private void bindInspectorToSelection() {
        if (editingSpec == null) return;
        List<List<KeySpec>> rows = canvasView.getActivePageRows();
        int r = canvasView.getSelectedRow();
        int c = canvasView.getSelectedCol();
        KeySpec selected = (r >= 0 && r < rows.size() && c >= 0 && c < rows.get(r).size())
            ? rows.get(r).get(c) : null;
        inspectorSheet.bindKey(editingSpec, selected, r, c, canvasView.getActiveLayer());
    }

    private boolean hasUnsavedChanges() {
        return editingSpec != null && (dirty || (settingsView != null && settingsView.isRawJsonDirty()));
    }

    private void runWithDirtyCheck(final Runnable proceed) {
        if (!hasUnsavedChanges()) {
            proceed.run();
            return;
        }
        if (settingsView != null && settingsView.isRawJsonDirty()) {
            theme.dialog(this, "Unapplied JSON Changes")
                .setMessage("You have unapplied Raw JSON edits in '" + editingSpec.displayName + "'. Discard them and continue?")
                .setNeutralButton("Discard", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        settingsView.clearRawJsonDirty();
                        proceed.run();
                    }
                })
                .setNegativeButton("Stay", null)
                .show();
            return;
        }
        theme.dialog(this, "Unsaved Changes")
            .setMessage("Save changes to '" + editingSpec.displayName + "' before leaving?")
            .setPositiveButton("Save & Apply", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    saveAndApplyLiveInternal();
                    proceed.run();
                }
            })
            .setNeutralButton("Discard", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { proceed.run(); }
            })
            .setNegativeButton("Stay", null)
            .show();
    }

    private void confirmLeaveEditor() {
        runWithDirtyCheck(new Runnable() {
            @Override public void run() { showHome(); }
        });
    }

    private void createAndOpenTemplate(String templateKind) {
        LayoutSpec spec;
        if ("numpad".equals(templateKind)) {
            spec = StudioStore.buildStarterNumpad();
            spec.studioId = StudioStore.generateId("custom_numpad");
        } else if ("programmer_colemak".equals(templateKind)) {
            spec = StudioStore.buildStarterProgrammerColemak();
            spec.studioId = StudioStore.generateId("programmer_colemak");
        } else if ("blank".equals(templateKind)) {
            spec = StudioStore.buildStarterBlank();
            spec.studioId = StudioStore.generateId("blank_custom");
        } else {
            spec = StudioStore.buildStarterQwerty();
            spec.studioId = StudioStore.generateId("custom_qwerty");
        }
        StudioStore.saveLayout(this, spec);
        openEditor(spec);
    }

    private static KeySpec makeSimple(String ch) {
        KeySpec k = new KeySpec();
        k.charVal = ch;
        return k;
    }

    private void showStockImporterDialog() {
        final List<StockEntry> all = new ArrayList<>();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(12), theme.dp(12), theme.dp(12), theme.dp(12));

        final EditText filterEt = theme.editText(this, "Filter stock layouts (e.g. english, french, qwerty, azerty, vai...)", "", true);
        box.addView(filterEt);

        final String[] typeFilter = new String[] {"all"};
        final LinearLayout typeStrip = new LinearLayout(this);
        typeStrip.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tslp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tslp.topMargin = theme.dp(8);
        box.addView(typeStrip, tslp);

        final TextView countTv = theme.label(this, "Loading stock index...", 11.5f, false, theme.textSecondary);
        countTv.setPadding(theme.dp(2), theme.dp(6), 0, theme.dp(2));
        box.addView(countTv);

        ScrollView sv = new ScrollView(this) {
            @Override public boolean onInterceptTouchEvent(android.view.MotionEvent ev) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return super.onInterceptTouchEvent(ev);
            }
            @Override public boolean onTouchEvent(android.view.MotionEvent ev) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return super.onTouchEvent(ev);
            }
        };
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(320));
        slp.topMargin = theme.dp(4);
        box.addView(sv, slp);

        final StudioUiTheme.StudioDialog dlg = theme.dialog(this, "Clone Built-In Stock APK Layout")
            .setIcon("palette")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .create();

        final boolean[] loadedFlag = new boolean[] {false};
        final Runnable[] renderHolder = new Runnable[1];
        renderHolder[0] = new Runnable() {
            @Override public void run() {
                typeStrip.removeAllViews();
                for (final String tf : new String[] {"all", "prime", "symbol", "digit"}) {
                    TextView p = theme.pillButton(LayoutStudioActivity.this,
                        "all".equals(tf) ? "All" : tf.toUpperCase(Locale.ROOT),
                        tf.equals(typeFilter[0]));
                    p.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            typeFilter[0] = tf;
                            renderHolder[0].run();
                        }
                    });
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    plp.rightMargin = theme.dp(5);
                    typeStrip.addView(p, plp);
                }

                list.removeAllViews();
                if (!loadedFlag[0]) {
                    countTv.setText("Loading built-in stock layouts...");
                    return;
                }
                if (all.isEmpty()) {
                    countTv.setText("No stock layouts indexed in this APK.");
                    String err = StockLayoutImporter.getLastError();
                    if (!err.isEmpty()) {
                        list.addView(theme.label(LayoutStudioActivity.this, err, 12f, false, theme.errorText));
                    }
                    return;
                }

                String q = filterEt.getText().toString().trim().toLowerCase(Locale.ROOT);
                int shown = 0;
                int matched = 0;
                for (final StockEntry e : all) {
                    if (!"all".equals(typeFilter[0]) && !typeFilter[0].equalsIgnoreCase(e.kbType)) continue;
                    String hay = (e.label + " " + e.displayLang + " " + e.variant + " " + e.language + " " + e.kbXml + " " + e.dynamicLayout).toLowerCase(Locale.ROOT);
                    if (!q.isEmpty() && !hay.contains(q)) continue;
                    matched++;
                    if (shown >= 80) continue;
                    LinearLayout row = theme.card(LayoutStudioActivity.this, 8);
                    row.setBackground(theme.roundRect(theme.bgSurfaceAlt, 8f, theme.border, 0.8f));
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = theme.dp(5);
                    row.addView(theme.label(LayoutStudioActivity.this, e.label, 13.5f, true, theme.textPrimary));
                    StringBuilder meta = new StringBuilder();
                    if (e.displayLang != null && !e.displayLang.isEmpty()) meta.append(e.displayLang).append("  \u2022  ");
                    meta.append(e.language).append("  \u2022  variant=").append(e.variant);
                    if (e.dynamicLayout != null && !e.dynamicLayout.isEmpty()) meta.append("  \u2022  dyn=").append(e.dynamicLayout);
                    row.addView(theme.label(LayoutStudioActivity.this, meta.toString(), 11.5f, false, theme.textSecondary));
                    row.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            dlg.dismiss();
                            LayoutSpec imported = StockLayoutImporter.importStockLayout(LayoutStudioActivity.this, e);
                            if (imported == null) {
                                String err = StockLayoutImporter.getLastError();
                                toast(!err.isEmpty() ? ("Clone failed: " + err) : ("Could not decompile stock XML: " + e.kbXml));
                                return;
                            }
                            StudioStore.saveLayout(LayoutStudioActivity.this, imported);
                            openEditor(imported);
                            toast("Imported '" + imported.displayName + "'!");
                        }
                    });
                    list.addView(row, rlp);
                    shown++;
                }
                countTv.setText(matched > 80
                    ? ("Showing 80 of " + matched + " matching stock layouts (type to narrow)")
                    : (matched + " matching stock layout(s)"));
            }
        };
        filterEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderHolder[0].run(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        renderHolder[0].run();
        dlg.show();

        new Thread(new Runnable() {
            @Override public void run() {
                final List<StockEntry> loaded = StockLayoutImporter.listStockEntries(LayoutStudioActivity.this);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed() || !dlg.isShowing()) return;
                        all.clear();
                        all.addAll(loaded);
                        loadedFlag[0] = true;
                        renderHolder[0].run();
                    }
                });
            }
        }).start();
    }

    private void showPasteJsonDialog() {
        final EditText et = theme.editText(this, "Paste .json or .glt.json layout specification here", "", false);
        et.setMinLines(8);
        et.setGravity(Gravity.TOP | Gravity.START);
        theme.dialog(this, "Import Layout JSON")
            .setView(et)
            .setPositiveButton("Import", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    importJsonText(et.getText().toString(), true);
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void importJsonText(String rawJson, boolean openInEditor) {
        try {
            LayoutSpec spec = StudioJsonCodec.fromJsonString(rawJson);
            spec.studioId = StudioStore.generateId(spec.variant != null ? spec.variant : spec.name);
            StudioStore.saveLayout(this, spec);
            if (openInEditor) openEditor(spec);
            else refreshHome();
            StudioValidator.ValidationResult vr = StudioValidator.validate(spec);
            toast(vr.isValid()
                ? "Imported '" + spec.displayName + "'"
                : "Imported with " + vr.errors.size() + " warning/error(s)");
        } catch (Throwable t) {
            toast("Import Failed: " + t.getMessage());
        }
    }

    private void safeOpenImeSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
        } catch (ActivityNotFoundException e) {
            toast("System input settings unavailable");
        }
    }

    private void safeStartActivityForResult(Intent i, int requestCode, String errMsg, boolean clearExport, boolean clearFont) {
        try {
            startActivityForResult(i, requestCode);
        } catch (ActivityNotFoundException e) {
            if (clearExport) pendingExportSpec = null;
            if (clearFont) pendingFontSpec = null;
            toast(errMsg);
        }
    }

    private void launchSaveJsonSaf(LayoutSpec spec) {
        pendingExportSpec = spec;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, safeSlug(spec) + ".json");
        safeStartActivityForResult(i, REQ_EXPORT_JSON, "No document picker app found", true, false);
    }

    private void launchSaveMoshiJsonSaf(LayoutSpec spec) {
        pendingExportSpec = spec;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, safeSlug(spec) + "_moshi.json");
        safeStartActivityForResult(i, REQ_EXPORT_MOSHI_JSON, "No document picker app found", true, false);
    }

    private void launchSaveZipSaf(LayoutSpec spec) {
        pendingExportSpec = spec;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, safeSlug(spec) + "_glt_bundle.zip");
        safeStartActivityForResult(i, REQ_EXPORT_ZIP, "No document picker app found", true, false);
    }

    private void launchBackupAllSaf() {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, "gboard_studio_backup_" + stamp + ".zip");
        safeStartActivityForResult(i, REQ_BACKUP_ZIP, "No document picker app found", false, false);
    }

    private void launchRestoreAllSaf() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {
            "application/zip",
            "application/x-zip-compressed",
            "application/octet-stream"
        });
        safeStartActivityForResult(i, REQ_RESTORE_ZIP, "No document picker app found", false, false);
    }

    private void startBackupExport(final Uri uri) {
        final Context appCtx = getApplicationContext();
        toast("Exporting backup...");
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os == null) throw new java.io.IOException("Unable to open destination file");
                    StudioBackupManager.exportBackup(appCtx, os);
                    msg = "Backup exported (.zip)";
                } catch (Throwable t) {
                    msg = "Backup failed: " + t.getMessage();
                }
                final String finalMsg = msg;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!isFinishing() && !isDestroyed()) {
                            toast(finalMsg);
                        }
                    }
                });
            }
        }).start();
    }

    private void startRestoreInspect(final Uri uri) {
        final Context appCtx = getApplicationContext();
        toast("Inspecting backup...");
        new Thread(new Runnable() {
            @Override public void run() {
                File tmp = null;
                try {
                    tmp = File.createTempFile("studio_restore_", ".zip", getCacheDir());
                    byte[] buf = new byte[8192];
                    try (InputStream is = getContentResolver().openInputStream(uri);
                         OutputStream os = new FileOutputStream(tmp)) {
                        if (is == null) throw new java.io.IOException("Unable to open selected file");
                        int n;
                        while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
                    }
                    final BackupSummary summary = StudioBackupManager.inspectBackup(appCtx, tmp);
                    final File inspectedTmp = tmp;
                    tmp = null;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (isFinishing() || isDestroyed()) {
                                deleteQuietly(inspectedTmp);
                                return;
                            }
                            showRestoreInspectResult(inspectedTmp, summary);
                        }
                    });
                } catch (final Throwable t) {
                    deleteQuietly(tmp);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!isFinishing() && !isDestroyed()) {
                                theme.dialog(LayoutStudioActivity.this, "Invalid Backup File")
                                    .setIcon("info")
                                    .setDestructive(true)
                                    .setMessage("Could not inspect backup: " + t.getMessage())
                                    .setPositiveButton("Close", null)
                                    .show();
                            }
                        }
                    });
                }
            }
        }).start();
    }

    private void showRestoreInspectResult(final File tmp, final BackupSummary summary) {
        if (summary == null || !summary.isValid()) {
            deleteQuietly(tmp);
            StringBuilder sb = new StringBuilder();
            if (summary != null && summary.errors != null) {
                for (String err : summary.errors) {
                    if (err == null || err.isEmpty()) continue;
                    if (sb.length() > 0) sb.append("\n");
                    sb.append("\u2022 ").append(err);
                }
            }
            if (sb.length() == 0) {
                sb.append("The selected archive is not a valid Gboard Studio backup.");
            }
            theme.dialog(this, "Invalid Backup Archive")
                .setIcon("info")
                .setDestructive(true)
                .setMessage(sb.toString())
                .setPositiveButton("Close", null)
                .show();
            return;
        }

        StringBuilder msg = new StringBuilder();
        msg.append("Schema v").append(summary.schemaVersion).append("\n\n");
        msg.append("\u2022 Layouts: ").append(summary.layoutCount).append("\n");
        msg.append("\u2022 Fonts: ").append(summary.fontCount).append("\n");
        msg.append("\u2022 Auto-rules: ").append(summary.autoRuleCount).append("\n");
        msg.append("\u2022 Preferences: ").append(summary.hasPrefs ? "included" : "none").append("\n\n");
        msg.append("Merge keeps existing items not overwritten by the backup. Overwrite All replaces your entire Studio library.");

        try {
            theme.dialog(this, "Restore Studio Backup?")
                .setIcon("undo")
                .setCancelable(false)
                .setMessage(msg.toString())
                .setPositiveButton("Merge", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        performRestore(tmp, false);
                    }
                })
                .setNeutralButton("Overwrite All", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        confirmOverwriteRestore(tmp, summary);
                    }
                })
                .setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        deleteQuietly(tmp);
                    }
                })
                .show();
        } catch (Throwable t) {
            deleteQuietly(tmp);
            toast("Restore dialog failed: " + t.getMessage());
        }
    }

    private void confirmOverwriteRestore(final File tmp, BackupSummary summary) {
        try {
            theme.dialog(this, "Overwrite Entire Library?")
                .setIcon("delete")
                .setDestructive(true)
                .setCancelable(false)
                .setMessage("This will permanently replace your current layouts, fonts, auto-rules, and Studio preferences with this backup ("
                    + summary.layoutCount + " layouts, " + summary.fontCount + " fonts, "
                    + summary.autoRuleCount + " auto-rules). This cannot be undone.")
                .setPositiveButton("Overwrite All", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        performRestore(tmp, true);
                    }
                })
                .setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        deleteQuietly(tmp);
                    }
                })
                .show();
        } catch (Throwable t) {
            deleteQuietly(tmp);
            toast("Restore dialog failed: " + t.getMessage());
        }
    }

    private void performRestore(final File tmp, final boolean overwrite) {
        final Context appCtx = getApplicationContext();
        toast(overwrite ? "Overwriting Studio library..." : "Merging backup...");
        new Thread(new Runnable() {
            @Override public void run() {
                RestoreResult res = null;
                Throwable err = null;
                try {
                    res = StudioBackupManager.restoreBackup(appCtx, tmp, overwrite);
                } catch (Throwable t) {
                    err = t;
                } finally {
                    deleteQuietly(tmp);
                }
                final RestoreResult finalRes = res;
                final Throwable finalErr = err;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        if (finalErr != null || finalRes == null) {
                            toast("Restore failed: " + (finalErr != null ? finalErr.getMessage() : "unknown error"));
                            return;
                        }
                        refreshHome();
                        StudioKeyboardControllerLiveRestart();
                        String summaryMsg = "Restored " + finalRes.layoutsRestored + " layouts, "
                            + finalRes.fontsRestored + " fonts, "
                            + finalRes.autoRulesRestored + " rules (prefs: "
                            + String.valueOf(finalRes.prefsRestored) + ")";
                        toast(summaryMsg);

                        StringBuilder warns = new StringBuilder();
                        if (finalRes.warnings != null) {
                            for (String w : finalRes.warnings) {
                                if (w == null || w.isEmpty()) continue;
                                if (warns.length() > 0) warns.append("\n");
                                warns.append("\u2022 ").append(w);
                            }
                        }
                        if (warns.length() > 0) {
                            theme.dialog(LayoutStudioActivity.this, "Restore Completed with Warnings")
                                .setIcon("info")
                                .setMessage(summaryMsg + "\n\n" + warns.toString())
                                .setPositiveButton("OK", null)
                                .show();
                        }
                    }
                });
            }
        }).start();
    }

    private static void deleteQuietly(File f) {
        if (f != null) {
            try { f.delete(); } catch (Throwable ignored) {}
        }
    }

    private void showHomeFontPickerDialog(final LayoutSpec spec) {
        if (spec == null) return;
        final String titleName = (spec.displayName != null && !spec.displayName.trim().isEmpty())
            ? spec.displayName
            : spec.variant;
        final List<FontEntry> builtins = StudioFontManager.getBuiltinPresets();
        final List<FontEntry> imported = StudioFontManager.listImportedFonts(this);
        final String activeRef = spec.fontFile != null ? spec.fontFile.trim() : "";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        final TextView currentTv = theme.label(
            this,
            "Current: " + StudioFontManager.describeFont(this, spec),
            12f, true, theme.textPrimary
        );
        root.addView(currentTv);

        TextView fallbackHint = theme.label(
            this,
            "Fallback: Gboard Default if a font file is missing or invalid.",
            11f, false, theme.textSecondary
        );
        fallbackHint.setPadding(0, theme.dp(2), 0, theme.dp(6));
        root.addView(fallbackHint);

        // Quick font scale pills
        TextView scHdr = theme.label(this, "Font Size Scale", 12f, true, theme.textSecondary);
        scHdr.setPadding(0, theme.dp(2), 0, theme.dp(4));
        root.addView(scHdr);

        HorizontalScrollView shs = new HorizontalScrollView(this);
        shs.setHorizontalScrollBarEnabled(false);
        final LinearLayout scStrip = new LinearLayout(this);
        scStrip.setOrientation(LinearLayout.HORIZONTAL);
        shs.addView(scStrip);
        root.addView(shs);

        final Runnable[] renderScalePills = new Runnable[1];
        renderScalePills[0] = new Runnable() {
            @Override public void run() {
                scStrip.removeAllViews();
                float curScale = StudioFontManager.clampScale(spec.fontScale);
                for (final float preset : FONT_SCALE_PRESETS) {
                    boolean sel = Math.abs(curScale - preset) < 0.02f;
                    final String lbl = String.format(Locale.US, "%.2fx", preset);
                    TextView pill = theme.pillButton(LayoutStudioActivity.this, lbl, sel);
                    pill.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            spec.fontScale = preset;
                            StudioStore.saveLayout(LayoutStudioActivity.this, spec);
                            StudioKeyboardControllerLiveRestart();
                            refreshHome();
                            currentTv.setText("Current: " + StudioFontManager.describeFont(LayoutStudioActivity.this, spec));
                            renderScalePills[0].run();
                            toast("Font scale set to " + lbl);
                        }
                    });
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    plp.rightMargin = theme.dp(5);
                    scStrip.addView(pill, plp);
                }
            }
        };
        renderScalePills[0].run();

        final StudioUiTheme.StudioDialog[] dlgHolder = new StudioUiTheme.StudioDialog[1];

        TextView biHdr = theme.label(this, "Built-in Typography", 12f, true, theme.textSecondary);
        biHdr.setPadding(0, theme.dp(10), 0, theme.dp(2));
        root.addView(biHdr);
        for (final FontEntry entry : builtins) {
            root.addView(buildHomeFontRow(entry, activeRef.equals(entry.fontRef), new View.OnClickListener() {
                @Override public void onClick(View v) {
                    spec.fontFile = entry.fontRef.isEmpty() ? null : entry.fontRef;
                    spec.fontName = entry.fontRef.isEmpty() ? null : entry.displayName;
                    StudioStore.saveLayout(LayoutStudioActivity.this, spec);
                    StudioKeyboardControllerLiveRestart();
                    refreshHome();
                    if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                    toast("Font set to " + entry.displayName);
                }
            }));
        }

        TextView impHdr = theme.label(this, "Imported Fonts (" + imported.size() + ")", 12f, true, theme.textSecondary);
        impHdr.setPadding(0, theme.dp(10), 0, theme.dp(2));
        root.addView(impHdr);
        if (imported.isEmpty()) {
            TextView empty = theme.label(
                this,
                "No custom .ttf, .otf, or .ttc fonts imported yet.",
                11.5f, false, theme.textSecondary
            );
            empty.setPadding(theme.dp(4), theme.dp(4), theme.dp(4), theme.dp(6));
            root.addView(empty);
        } else {
            for (final FontEntry entry : imported) {
                root.addView(buildHomeFontRow(entry, activeRef.equals(entry.fontRef), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        spec.fontFile = entry.fontRef;
                        spec.fontName = entry.displayName;
                        StudioStore.saveLayout(LayoutStudioActivity.this, spec);
                        StudioKeyboardControllerLiveRestart();
                        refreshHome();
                        if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                        toast("Font set to " + entry.displayName);
                    }
                }));
            }
        }

        ScrollView sc = new ScrollView(this);
        sc.addView(root);
        dlgHolder[0] = theme.dialog(this, "Keyboard Font: " + titleName)
            .setIcon("palette")
            .setView(sc)
            .setPositiveButton("Import .ttf / .otf...", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    pendingFontSpec = spec;
                    launchImportFontSaf(spec);
                }
            })
            .setNegativeButton("Close", null)
            .create();
        dlgHolder[0].show();
    }

    private LinearLayout buildHomeFontRow(FontEntry entry, boolean active, View.OnClickListener onSelect) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(theme.roundRect(
            active ? theme.accentTonalBg : theme.bgSurfaceAlt,
            10f,
            active ? theme.accent : theme.border,
            active ? 1.2f : 0.7f
        ));
        int p = theme.dp(8);
        row.setPadding(p, p, p, p);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = theme.dp(5);
        row.setLayoutParams(rlp);

        TextView badge = new TextView(this);
        badge.setText("Aa");
        badge.setGravity(Gravity.CENTER);
        badge.setTextSize(15f);
        badge.setTextColor(active ? theme.accentTonalText : theme.textPrimary);
        badge.setBackground(theme.roundRect(theme.bgSurface, 8f, theme.border, 0.7f));
        if (entry.typeface != null) {
            StudioFontManager.applyToTextView(badge, entry.typeface, false, 1.0f);
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(theme.dp(40), theme.dp(34));
        blp.rightMargin = theme.dp(10);
        row.addView(badge, blp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = theme.label(
            this,
            entry.displayName + (active ? "  \u2713" : ""),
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
            : (entry.fontRef + " \u2022 " + Math.max(1L, entry.sizeBytes / 1024L) + " KB");
        TextView sub = theme.label(this, subTxt, 10.5f, false, theme.textSecondary);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(sub);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setOnClickListener(onSelect);
        return row;
    }

    private void launchImportFontSaf(LayoutSpec spec) {
        pendingFontSpec = spec != null ? spec : editingSpec;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        safeStartActivityForResult(i, REQ_IMPORT_FONT, "No file picker app found", false, true);
    }

    private void shareLayoutJson(LayoutSpec spec) {
        try {
            File f = new File(StudioFileProvider.getExportsDir(this), safeSlug(spec) + ".json");
            String json = StudioJsonCodec.toJsonString(spec, false);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(json.getBytes(StandardCharsets.UTF_8));
            }
            Uri uri = StudioFileProvider.getUriForExportFile(this, f);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/json");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Share Layout JSON"));
        } catch (Throwable t) {
            toast("Share failed: " + t.getMessage());
        }
    }

    private void showValidationDialog() {
        if (editingSpec == null) return;
        StudioValidator.ValidationResult vr = StudioValidator.validate(editingSpec);
        StringBuilder sb = new StringBuilder();
        sb.append(vr.isValid() ? "VALID\n\n" : "HAS ERRORS\n\n");
        for (String e : vr.errors) sb.append("ERROR: ").append(e).append("\n");
        for (String w : vr.warnings) sb.append("WARN: ").append(w).append("\n");
        if (!vr.summary.isEmpty()) {
            sb.append("\nRows:\n");
            for (String s : vr.summary) sb.append("  ").append(s).append("\n");
        }
        theme.dialog(this, "Validation Report")
            .setMessage(sb.toString().trim())
            .setPositiveButton("OK", null)
            .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (fatalError || theme == null || windowOverlayRoot == null) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            if (requestCode == REQ_EXPORT_JSON || requestCode == REQ_EXPORT_MOSHI_JSON || requestCode == REQ_EXPORT_ZIP) {
                pendingExportSpec = null;
            } else if (requestCode == REQ_IMPORT_FONT) {
                pendingFontSpec = null;
            }
            return;
        }
        Uri uri = data.getData();
        if (requestCode == REQ_IMPORT_JSON) {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) throw new java.io.IOException("Unable to open selected file");
                final String raw = StudioStore.readStream(is);
                runWithDirtyCheck(new Runnable() {
                    @Override public void run() { importJsonText(raw, true); }
                });
            } catch (Throwable t) {
                toast("Read failed: " + t.getMessage());
            }
        } else if (requestCode == REQ_EXPORT_JSON && pendingExportSpec != null) {
            LayoutSpec exp = pendingExportSpec;
            pendingExportSpec = null;
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new java.io.IOException("Unable to open destination file");
                os.write(StudioJsonCodec.toJsonString(exp, false).getBytes(StandardCharsets.UTF_8));
                toast("Exported JSON");
            } catch (Throwable t) {
                toast("Export failed: " + t.getMessage());
            }
        } else if (requestCode == REQ_EXPORT_MOSHI_JSON && pendingExportSpec != null) {
            LayoutSpec exp = pendingExportSpec;
            pendingExportSpec = null;
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new java.io.IOException("Unable to open destination file");
                os.write(StudioXmlExporter.exportMoshiJsonString(exp).getBytes(StandardCharsets.UTF_8));
                toast("Exported Moshi JSON");
            } catch (Throwable t) {
                toast("Moshi export failed: " + t.getMessage());
            }
        } else if (requestCode == REQ_EXPORT_ZIP && pendingExportSpec != null) {
            LayoutSpec exp = pendingExportSpec;
            pendingExportSpec = null;
            File tmp = null;
            try {
                tmp = File.createTempFile("exp_", ".zip", getCacheDir());
                StudioXmlExporter.exportZipBundle(exp, tmp, theme != null ? theme.tokens : null);
                byte[] buf = new byte[8192];
                try (InputStream is = new java.io.FileInputStream(tmp);
                     OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os == null) throw new java.io.IOException("Unable to open destination file");
                    int n;
                    while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
                }
                toast("Exported Android XML + Assets ZIP");
            } catch (Throwable t) {
                toast("ZIP export failed: " + t.getMessage());
            } finally {
                if (tmp != null) {
                    try { tmp.delete(); } catch (Throwable ignored) {}
                }
            }
        } else if (requestCode == REQ_IMPORT_FONT) {
            LayoutSpec target = pendingFontSpec != null ? pendingFontSpec : editingSpec;
            pendingFontSpec = null;
            try {
                FontEntry entry = StudioFontManager.importFontFromUri(this, uri);
                if (target != null) {
                    boolean matchesEditing = (target == editingSpec)
                        || (editingSpec != null && !TextUtils.isEmpty(target.studioId) && target.studioId.equals(editingSpec.studioId));
                    if (matchesEditing) {
                        editingSpec.fontFile = entry.fontRef;
                        editingSpec.fontName = entry.displayName;
                        recordMutation("Import font " + entry.displayName);
                        canvasView.setSpec(editingSpec);
                        bindInspectorToSelection();
                        if (editorTab == 2) {
                            settingsView.bindMode(editingSpec, LayoutSettingsView.MODE_SETTINGS);
                        } else if (editorTab == 1) {
                            settingsView.bindMode(editingSpec, LayoutSettingsView.MODE_DYNAMIC);
                        }
                    } else {
                        target.fontFile = entry.fontRef;
                        target.fontName = entry.displayName;
                        StudioStore.saveLayout(this, target);
                        StudioKeyboardControllerLiveRestart();
                        refreshHome();
                    }
                    toast("Applied font '" + entry.displayName + "'");
                }
            } catch (Throwable t) {
                toast("Font import failed: " + t.getMessage());
            }
        } else if (requestCode == REQ_BACKUP_ZIP) {
            startBackupExport(uri);
        } else if (requestCode == REQ_RESTORE_ZIP) {
            startRestoreInspect(uri);
        }
    }

    private void handleLaunchIntent(Intent intent) {
        if (intent == null || fatalError || homeView == null || theme == null || windowOverlayRoot == null) return;
        String swId = intent.getStringExtra("switch_layout_id");
        if (swId != null && !swId.isEmpty()) {
            final LayoutSpec target = StudioStore.loadLayout(this, swId);
            if (target != null) {
                runWithDirtyCheck(new Runnable() {
                    @Override public void run() {
                        StudioStore.setActiveLayout(LayoutStudioActivity.this, target.studioId);
                        refreshHome();
                        openEditor(target);
                        toast("Activated '" + target.displayName + "'");
                    }
                });
                return;
            }
        }
        String lid = intent.getStringExtra("layout_id");
        if (lid != null && !lid.isEmpty()) {
            final LayoutSpec target = StudioStore.loadLayout(this, lid);
            if (target != null) {
                runWithDirtyCheck(new Runnable() {
                    @Override public void run() {
                        openEditor(target);
                    }
                });
                return;
            }
        }
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            final Uri dataUri = intent.getData();
            try (InputStream is = getContentResolver().openInputStream(dataUri)) {
                if (is == null) throw new java.io.IOException("Unable to open layout file");
                final String raw = StudioStore.readStream(is);
                final LayoutSpec preview = StudioJsonCodec.fromJsonString(raw);
                theme.dialog(this, "Import Layout File?")
                    .setMessage("Import '" + preview.displayName + "' (" + preview.variant + ") into Gboard Studio?")
                    .setPositiveButton("Import & Edit", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            runWithDirtyCheck(new Runnable() {
                                @Override public void run() { importJsonText(raw, true); }
                            });
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            } catch (Throwable t) {
                toast("Could not open JSON: " + t.getMessage());
            }
        }
    }

    private void toggleSandbox(boolean show) {
        sandboxVisible = show;
        sandboxPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        renderTopBar();
        if (show) {
            sandboxEdit.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(sandboxEdit, InputMethodManager.SHOW_IMPLICIT);
        } else {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(sandboxEdit.getWindowToken(), 0);
        }
    }

    private void openImePicker() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showInputMethodPicker();
    }

    @Override
    public void onKeyboardEvent(
        final String slotVariant, final String layoutName, final String action,
        final int keyCode, final String data, final String activeMode, final String contextText
    ) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (sandboxTelemetry != null) {
                    sandboxTelemetry.setText(String.format(Locale.US,
                        "[%s] %s kc=%d data='%s'  |  mode='%s'  |  beforeCursor='%s'",
                        layoutName, action, keyCode, data != null ? data : "", activeMode, contextText));
                }
            }
        });
    }

    private void toast(String msg) {
        if (windowOverlayRoot != null) {
            StudioUiTheme.showSnackbar(windowOverlayRoot, msg);
        }
    }

    private static String safeSlug(LayoutSpec s) {
        String raw = (s != null && s.variant != null && !s.variant.isEmpty()) ? s.variant : (s != null ? s.name : null);
        String slug = StudioTextUtils.sanitizeAsciiSlug(raw);
        return (slug == null || slug.isEmpty()) ? "custom_layout" : slug;
    }
}
