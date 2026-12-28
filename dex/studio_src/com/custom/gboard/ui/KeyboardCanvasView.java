package com.custom.gboard.ui;

import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.custom.gboard.StudioFontManager;
import com.custom.gboard.StudioJsonCodec;
import com.custom.gboard.StudioLayoutModel;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioLayoutModel.SpecialConfig;
import com.custom.gboard.StudioLayoutModel.StateLayerSpec;
import com.custom.gboard.StudioRuleEngine;
import com.custom.gboard.StudioRuleEngine.CompiledRule;
import com.custom.gboard.StudioRuleEngine.ExtractedRules;
import com.custom.gboard.StudioRuleEngine.RuleKeyOverride;
import com.custom.gboard.StudioTextUtils;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class KeyboardCanvasView extends LinearLayout {

    public interface Listener {
        void onSpecMutated(String reason);
        void onKeySelected(int row, int col, String activeLayer);
    }

    public static final String LAYER_BASE = "BASE";
    public static final String LAYER_SHIFT = "SHIFT";
    public static final String LAYER_CAPS = "CAPS";
    public static final String LAYER_ALT = "ALT";

    private final StudioUiTheme theme;
    private final Listener listener;

    private LayoutSpec spec;
    private String activeLayer = LAYER_BASE; // or "SUB_CATEGORY_2" ...
    private int selRow = 0;
    private int selCol = 0;
    private boolean swapMode = false;
    private int swapSrcRow = -1;
    private int swapSrcCol = -1;
    private boolean batchMode = false;
    private final Set<String> batchCoords = new LinkedHashSet<>();
    private boolean dragDroppedOnOther = false;

    // Dynamic rule simulator state
    private String simMode = "";
    private String simContext = "";
    private boolean simShift = false;
    private boolean simBarExpanded = false;
    private boolean resettingSimInput = false;
    private boolean debugOverlay = false;
    private boolean collapsed = false;

    private final HorizontalScrollView layerScroll;
    private final LinearLayout layerTabsRow;
    private final HorizontalScrollView toolScroll;
    private final LinearLayout toolsRow;
    private final LinearLayout simPanel;
    private final LinearLayout simModeRow;
    private final EditText simCtxInput;
    private final LinearLayout batchBar;
    private final LinearLayout boardContainer;
    private final LinearLayout collapsedStrip;
    private final TextView collapsedLabel;
    private final TextView statusLine;

    public KeyboardCanvasView(Context ctx, StudioUiTheme theme, Listener listener) {
        super(ctx);
        this.theme = theme;
        this.listener = listener;
        setOrientation(VERTICAL);
        setBackgroundColor(theme.bgPage);
        int p = theme.dp(8);
        setPadding(p, theme.dp(6), p, theme.dp(6));

        // 0. Collapsed mini-strip (visible only when collapsed == true)
        collapsedStrip = new LinearLayout(ctx);
        collapsedStrip.setOrientation(HORIZONTAL);
        collapsedStrip.setGravity(Gravity.CENTER_VERTICAL);
        collapsedStrip.setBackground(theme.pressableRect(theme.bgSurface, theme.bgKeySelected, 12f, theme.border, 0.8f));
        collapsedStrip.setPadding(theme.dp(12), theme.dp(8), theme.dp(10), theme.dp(8));
        collapsedStrip.setVisibility(GONE);
        collapsedLabel = theme.label(ctx, "Keyboard Preview (Collapsed)", 12.5f, true, theme.textPrimary);
        collapsedLabel.setSingleLine(true);
        collapsedLabel.setEllipsize(TextUtils.TruncateAt.END);
        collapsedLabel.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        collapsedStrip.addView(collapsedLabel);
        TextView expPill = theme.actionChip(ctx, "arrow_down", "Expand Canvas", false, null);
        collapsedStrip.addView(expPill);
        collapsedStrip.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { setCollapsed(false); }
        });
        LayoutParams cslp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cslp.bottomMargin = theme.dp(4);
        addView(collapsedStrip, cslp);

        // 1. Layer tabs bar (BASE, SHIFT, CAPS, ALT, SUB_CATEGORY_*, + Page) with edge fades
        layerScroll = new HorizontalScrollView(ctx);
        layerScroll.setHorizontalScrollBarEnabled(false);
        layerScroll.setHorizontalFadingEdgeEnabled(true);
        layerScroll.setFadingEdgeLength(theme.dp(24));
        layerTabsRow = new LinearLayout(ctx);
        layerTabsRow.setOrientation(HORIZONTAL);
        layerScroll.addView(layerTabsRow);
        LayoutParams lslp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lslp.bottomMargin = theme.dp(6);
        addView(layerScroll, lslp);

        // 2. Canvas tools strip with edge fades
        toolScroll = new HorizontalScrollView(ctx);
        toolScroll.setHorizontalScrollBarEnabled(false);
        toolScroll.setHorizontalFadingEdgeEnabled(true);
        toolScroll.setFadingEdgeLength(theme.dp(20));
        toolsRow = new LinearLayout(ctx);
        toolsRow.setOrientation(HORIZONTAL);
        toolsRow.setGravity(Gravity.CENTER_VERTICAL);
        toolScroll.addView(toolsRow);
        LayoutParams tslp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tslp.bottomMargin = theme.dp(6);
        addView(toolScroll, tslp);

        // 3. Dynamic Preview Simulator Drawer
        simPanel = theme.card(ctx, 8);
        simPanel.setVisibility(GONE);
        LayoutParams splp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        splp.bottomMargin = theme.dp(6);
        addView(simPanel, splp);

        TextView simTitle = theme.label(ctx, "Dynamic Rule & Mode Preview Simulator", 12.5f, true, theme.accent);
        simPanel.addView(simTitle);

        simCtxInput = theme.editText(ctx, "Simulated context suffix before cursor (e.g. 'n' or 'th')", "", true);
        LayoutParams sclp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sclp.topMargin = theme.dp(4);
        sclp.bottomMargin = theme.dp(4);
        simCtxInput.setLayoutParams(sclp);
        simCtxInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (resettingSimInput) return;
                simContext = s != null ? s.toString() : "";
                renderBoard();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        simPanel.addView(simCtxInput);

        HorizontalScrollView simModeScroll = new HorizontalScrollView(ctx);
        simModeScroll.setHorizontalScrollBarEnabled(false);
        simModeRow = new LinearLayout(ctx);
        simModeRow.setOrientation(HORIZONTAL);
        simModeScroll.addView(simModeRow);
        simPanel.addView(simModeScroll);

        // 4. Batch selection bar
        batchBar = theme.card(ctx, 8);
        batchBar.setVisibility(GONE);
        LayoutParams bblp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bblp.bottomMargin = theme.dp(6);
        addView(batchBar, bblp);

        // 5. Visual WYSIWYG Board Container
        boardContainer = new LinearLayout(ctx);
        boardContainer.setOrientation(VERTICAL);
        theme.styleBoardBackground(boardContainer, 14f);
        int bp = theme.dp(6);
        boardContainer.setPadding(bp, bp, bp, bp);
        LayoutParams brdlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addView(boardContainer, brdlp);

        statusLine = theme.label(ctx, "", 11.5f, false, theme.textSecondary);
        statusLine.setPadding(theme.dp(4), theme.dp(4), theme.dp(4), 0);
        addView(statusLine);
    }

    public void setCollapsed(boolean collapse) {
        this.collapsed = collapse;
        collapsedStrip.setVisibility(collapse ? VISIBLE : GONE);
        layerScroll.setVisibility(collapse ? GONE : VISIBLE);
        toolScroll.setVisibility(collapse ? GONE : VISIBLE);
        simPanel.setVisibility(!collapse && simBarExpanded ? VISIBLE : GONE);
        batchBar.setVisibility(!collapse && batchMode ? VISIBLE : GONE);
        boardContainer.setVisibility(collapse ? GONE : VISIBLE);
        statusLine.setVisibility(collapse ? GONE : VISIBLE);
        if (collapse) {
            updateCollapsedSummary();
        }
    }

    public boolean isCollapsed() {
        return collapsed;
    }

    private void updateCollapsedSummary() {
        List<List<KeySpec>> rows = getActivePageRows();
        String keyDesc = "(none)";
        if (rows != null && selRow >= 0 && selRow < rows.size() && selCol >= 0 && selCol < rows.get(selRow).size()) {
            KeySpec k = rows.get(selRow).get(selCol);
            keyDesc = k.spacer ? "Spacer" : (k.special != null ? k.special : "'" + k.previewLabel(false) + "'");
        }
        collapsedLabel.setText("Canvas Collapsed • Selected " + keyDesc + " (" + activeLayer + ")");
    }

    private void resetInteractionModes() {
        swapMode = false;
        swapSrcRow = -1;
        swapSrcCol = -1;
        batchMode = false;
        batchCoords.clear();
    }

    private void resetAllStateForSpec() {
        activeLayer = LAYER_BASE;
        selRow = 0;
        selCol = 0;
        resetInteractionModes();
        simMode = "";
        simContext = "";
        simShift = false;
        simBarExpanded = false;
        simPanel.setVisibility(GONE);
        if (simCtxInput != null && simCtxInput.getText() != null && simCtxInput.getText().length() > 0) {
            resettingSimInput = true;
            try {
                simCtxInput.setText("");
            } finally {
                resettingSimInput = false;
            }
        }
    }

    private boolean isActiveAltPage() {
        return spec != null && spec.altPages != null && spec.altPages.containsKey(activeLayer);
    }

    public void setSpec(LayoutSpec spec) {
        boolean specChanged = (this.spec != spec);
        this.spec = spec;
        if (specChanged) {
            resetAllStateForSpec();
        } else if (!LAYER_BASE.equals(activeLayer) && !LAYER_SHIFT.equals(activeLayer)
                && !LAYER_CAPS.equals(activeLayer) && !LAYER_ALT.equals(activeLayer)
                && !isActiveAltPage()) {
            activeLayer = LAYER_BASE;
            resetInteractionModes();
        }
        clampSelection();
        renderAll();
    }

    public String getActiveLayer() {
        return activeLayer;
    }

    public int getSelectedRow() {
        return selRow;
    }

    public int getSelectedCol() {
        return selCol;
    }

    public void selectKey(int r, int c) {
        this.selRow = r;
        this.selCol = c;
        clampSelection();
        if (collapsed) updateCollapsedSummary();
        renderBoard();
        listener.onKeySelected(selRow, selCol, activeLayer);
    }

    public void refreshBoardOnly() {
        clampSelection();
        if (collapsed) updateCollapsedSummary();
        renderSimModeChips();
        renderBoard();
    }

    private void clampSelection() {
        List<List<KeySpec>> rows = getActivePageRows();
        if (rows == null || rows.isEmpty()) {
            selRow = 0;
            selCol = 0;
            return;
        }
        if (selRow < 0) selRow = 0;
        if (selRow >= rows.size()) selRow = rows.size() - 1;
        List<KeySpec> r = rows.get(selRow);
        if (r.isEmpty()) {
            selCol = 0;
        } else {
            if (selCol < 0) selCol = 0;
            if (selCol >= r.size()) selCol = r.size() - 1;
        }
    }

    public List<List<KeySpec>> getActivePageRows() {
        if (spec == null) return new ArrayList<>();
        if (isActiveAltPage()) {
            return spec.altPages.get(activeLayer);
        }
        return spec.rows;
    }

    private void renderAll() {
        renderLayerTabs();
        renderToolsRow();
        renderSimModeChips();
        renderBatchBar();
        renderBoard();
    }

    private void renderLayerTabs() {
        layerTabsRow.removeAllViews();
        Context ctx = getContext();
        LinearLayout track = theme.segmentedTrack(ctx);
        String[] core = new String[] {LAYER_BASE, LAYER_SHIFT, LAYER_CAPS, LAYER_ALT};
        for (final String layer : core) {
            TextView pill = theme.segmentedTab(ctx, null, layer, layer.equals(activeLayer), new OnClickListener() {
                @Override public void onClick(View v) {
                    activeLayer = layer;
                    simShift = LAYER_SHIFT.equals(layer) || LAYER_CAPS.equals(layer);
                    resetInteractionModes();
                    clampSelection();
                    renderAll();
                    listener.onKeySelected(selRow, selCol, activeLayer);
                }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(2);
            track.addView(pill, lp);
        }
        if (spec != null && spec.altPages != null) {
            for (final String pageName : spec.altPages.keySet()) {
                TextView pill = theme.segmentedTab(ctx, null, pageName.replace("SUB_CATEGORY_", "Page "), pageName.equals(activeLayer), new OnClickListener() {
                    @Override public void onClick(View v) {
                        activeLayer = pageName;
                        resetInteractionModes();
                        clampSelection();
                        renderAll();
                        listener.onKeySelected(selRow, selCol, activeLayer);
                    }
                });
                LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = theme.dp(2);
                track.addView(pill, lp);
            }
        }
        TextView addPage = theme.segmentedTab(ctx, "add", "Page", false, new OnClickListener() {
            @Override public void onClick(View v) { showAddAltPageDialog(); }
        });
        track.addView(addPage);
        layerTabsRow.addView(track);
    }

    private void renderToolsRow() {
        toolsRow.removeAllViews();
        Context ctx = getContext();
        // Additive actions cleanly grouped on left
        addToolChip(toolsRow, "add", "Key", false, new OnClickListener() {
            @Override public void onClick(View v) { addKeyToSelectedRow(); }
        });
        addToolChip(toolsRow, "add", "Row", false, new OnClickListener() {
            @Override public void onClick(View v) { addNewRow(); }
        });
        addToolChip(toolsRow, "more", "Rows", false, new OnClickListener() {
            @Override public void onClick(View v) { showRowToolsMenu(v); }
        });

        // Visual divider separating additive controls from preview & multi-key modes
        View div1 = new View(ctx);
        div1.setBackgroundColor(theme.border);
        LayoutParams dlp = new LayoutParams(Math.max(1, theme.dp(1)), theme.dp(20));
        dlp.leftMargin = theme.dp(2);
        dlp.rightMargin = theme.dp(7);
        toolsRow.addView(div1, dlp);

        addToolChip(toolsRow, "tune", simBarExpanded ? "Hide Sim" : "Rule Sim", simBarExpanded, new OnClickListener() {
            @Override public void onClick(View v) {
                simBarExpanded = !simBarExpanded;
                simPanel.setVisibility(simBarExpanded ? VISIBLE : GONE);
                renderToolsRow();
                renderSimModeChips();
                renderBoard();
            }
        });
        addToolChip(toolsRow, "search", debugOverlay ? "Overlay On" : "Overlay", debugOverlay, new OnClickListener() {
            @Override public void onClick(View v) {
                debugOverlay = !debugOverlay;
                renderToolsRow();
                renderBoard();
            }
        });

        addToolChip(toolsRow, "list", batchMode ? "Multi (" + batchCoords.size() + ")" : "Multi", batchMode, new OnClickListener() {
            @Override public void onClick(View v) {
                batchMode = !batchMode;
                swapMode = false;
                swapSrcRow = -1;
                swapSrcCol = -1;
                if (!batchMode) batchCoords.clear();
                renderToolsRow();
                renderBatchBar();
                renderBoard();
            }
        });

        if (swapMode) {
            addToolChip(toolsRow, "close", "Exit Swap", true, new OnClickListener() {
                @Override public void onClick(View v) {
                    swapMode = false;
                    swapSrcRow = -1;
                    swapSrcCol = -1;
                    renderToolsRow();
                    renderBoard();
                }
            });
        }

        // Batch / Swap destructive modes placed in explicit Tools overflow to prevent accidental taps
        addToolChip(toolsRow, "more", "Tools", false, new OnClickListener() {
            @Override public void onClick(View v) { showBoardToolsMenu(v); }
        });
    }

    private void showBoardToolsMenu(View anchor) {
        List<StudioUiTheme.MenuOption> opts = new ArrayList<>();
        opts.add(new StudioUiTheme.MenuOption("swap", swapMode ? "Exit Swap Mode" : "Swap Two Keys Mode", swapMode, false, new Runnable() {
            @Override public void run() {
                swapMode = !swapMode;
                batchMode = false;
                swapSrcRow = -1;
                swapSrcCol = -1;
                renderToolsRow();
                renderBatchBar();
                renderBoard();
            }
        }));
        opts.add(new StudioUiTheme.MenuOption("list", batchMode ? "Exit Batch Multi-Select" : "Batch Multi-Select Keys", batchMode, false, new Runnable() {
            @Override public void run() {
                batchMode = !batchMode;
                swapMode = false;
                if (!batchMode) batchCoords.clear();
                renderToolsRow();
                renderBatchBar();
                renderBoard();
            }
        }));
        opts.add(new StudioUiTheme.MenuOption("info", "Show Grid Coordinates & Counts", debugOverlay, false, new Runnable() {
            @Override public void run() {
                debugOverlay = !debugOverlay;
                renderToolsRow();
                renderBoard();
            }
        }));
        theme.showActionMenu(getContext(), anchor, opts);
    }

    private void addToolChip(LinearLayout parent, String text, boolean active, OnClickListener clk) {
        addToolChip(parent, null, text, active, clk);
    }

    private void addToolChip(LinearLayout parent, String iconKey, String text, boolean active, OnClickListener clk) {
        TextView pill = theme.actionChip(getContext(), iconKey, text, active, clk);
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = theme.dp(5);
        parent.addView(pill, lp);
    }

    private void renderSimModeChips() {
        simModeRow.removeAllViews();
        if (!simBarExpanded || spec == null) return;
        Context ctx = getContext();

        Set<String> discoveredModes = new LinkedHashSet<>();
        discoveredModes.add("");
        ExtractedRules er = StudioRuleEngine.extractNormalizedRules(spec, null);
        for (CompiledRule cr : er.rules) {
            if (!cr.whenMode.isEmpty()) discoveredModes.add(cr.whenMode);
        }
        for (List<KeySpec> r : spec.rows) {
            for (KeySpec k : r) {
                if (k.modeToggle != null && !k.modeToggle.isEmpty()) discoveredModes.add(k.modeToggle);
                if (k.dynamicTrigger != null && k.dynamicTrigger.startsWith("@gl_mode:")) {
                    discoveredModes.add(k.dynamicTrigger.substring(9));
                }
            }
        }
        for (final String m : discoveredModes) {
            TextView pill = theme.pillButton(ctx, m.isEmpty() ? "Mode: Off" : ("Mode: " + m), m.equals(simMode));
            pill.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    simMode = m;
                    renderSimModeChips();
                    renderBoard();
                }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(6);
            simModeRow.addView(pill, lp);
        }
        TextView shToggle = theme.pillButton(ctx, simShift ? "Shift: ON" : "Shift: OFF", simShift);
        shToggle.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                simShift = !simShift;
                renderSimModeChips();
                renderBoard();
            }
        });
        simModeRow.addView(shToggle);
    }

    private void renderBatchBar() {
        batchBar.removeAllViews();
        if (!batchMode) {
            batchBar.setVisibility(GONE);
            return;
        }
        batchBar.setVisibility(VISIBLE);
        Context ctx = getContext();
        TextView hdr = theme.label(ctx, "Batch Edit (" + batchCoords.size() + " key(s) selected — tap keys on canvas):", 12.5f, true, theme.accent);
        batchBar.addView(hdr);

        HorizontalScrollView hs = new HorizontalScrollView(ctx);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = theme.dp(6);

        addToolChip(row, "Select Row", false, new OnClickListener() {
            @Override public void onClick(View v) {
                List<List<KeySpec>> rows = getActivePageRows();
                if (selRow >= 0 && selRow < rows.size()) {
                    for (int c = 0; c < rows.get(selRow).size(); c++) {
                        batchCoords.add(selRow + "," + c);
                    }
                    renderToolsRow();
                    renderBatchBar();
                    renderBoard();
                }
            }
        });
        addToolChip(row, "Weight...", false, new OnClickListener() {
            @Override public void onClick(View v) { batchSetWeight(); }
        });
        addToolChip(row, "Highlight...", false, new OnClickListener() {
            @Override public void onClick(View v) { batchSetHighlight(); }
        });
        addToolChip(row, "Layer...", false, new OnClickListener() {
            @Override public void onClick(View v) { batchEditLayerProps(); }
        });
        addToolChip(row, "Clear Popups", false, new OnClickListener() {
            @Override public void onClick(View v) { batchClearPopups(); }
        });
        addToolChip(row, "Delete", false, new OnClickListener() {
            @Override public void onClick(View v) { batchDeleteKeys(); }
        });
        hs.addView(row);
        batchBar.addView(hs, rlp);
    }

    private void renderBoard() {
        boardContainer.removeAllViews();
        if (spec == null) return;
        Context ctx = getContext();
        List<List<KeySpec>> rows = getActivePageRows();
        ExtractedRules extracted = StudioRuleEngine.extractNormalizedRules(spec, null);
        Map<String, RuleKeyOverride> activeSimOverrides = computeSimOverrides(extracted);

        if (rows.isEmpty()) {
            TextView empty = theme.label(ctx, "No rows in this page yet. Tap '+ Row' above.", 13f, false, theme.textSecondary);
            empty.setPadding(theme.dp(12), theme.dp(18), theme.dp(12), theme.dp(18));
            empty.setGravity(Gravity.CENTER);
            boardContainer.addView(empty);
            return;
        }

        final boolean showShifted = LAYER_SHIFT.equals(activeLayer) || LAYER_CAPS.equals(activeLayer) || simShift;
        final Typeface specTf = StudioFontManager.resolveTypeface(ctx, spec);
        final float specFontScale = spec != null ? StudioFontManager.clampScale(spec.fontScale) : 1.0f;
        final float specBaselineOffset = spec != null ? StudioFontManager.clampBaselineOffset(spec.fontBaselineOffset) : 0.0f;
        for (int r = 0; r < rows.size(); r++) {
            final int rIdx = r;
            List<KeySpec> row = rows.get(r);
            LinearLayout rowLl = new LinearLayout(ctx);
            rowLl.setOrientation(HORIZONTAL);
            rowLl.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(50));
            if (r < rows.size() - 1) rlp.bottomMargin = theme.dp(4);
            rowLl.setLayoutParams(rlp);

            // Row number grip tab shown only in Debug Overlay mode
            if (debugOverlay) {
                TextView rNum = theme.label(ctx, String.valueOf(r + 1), 10f, true, (r == selRow) ? theme.accent : theme.textSecondary);
                rNum.setGravity(Gravity.CENTER);
                LayoutParams nLp = new LayoutParams(theme.dp(16), ViewGroup.LayoutParams.MATCH_PARENT);
                nLp.rightMargin = theme.dp(2);
                rNum.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) {
                        selRow = rIdx;
                        clampSelection();
                        renderBoard();
                        listener.onKeySelected(selRow, selCol, activeLayer);
                    }
                });
                rowLl.addView(rNum, nLp);
            }

            for (int c = 0; c < row.size(); c++) {
                final int cIdx = c;
                final KeySpec key = row.get(c);
                String coord = r + "," + c;
                RuleKeyOverride simOv = activeSimOverrides.get(coord);
                boolean isSelected = (!batchMode && r == selRow && c == selCol) || (batchMode && batchCoords.contains(coord));
                boolean isSwapSrc = swapMode && swapSrcRow == r && swapSrcCol == c;
                boolean isDynTarget = extracted.targetCoords.contains(coord) || !key.dynamicSamples.isEmpty() || key.dynamicTrigger != null;

                FrameLayout cell = new FrameLayout(ctx);

                if (key.spacer) {
                    cell.setBackground(theme.roundRect(Color.TRANSPARENT, 8f, isSelected ? theme.accent : theme.border, isSelected ? 2.2f : 0.7f));
                } else {
                    String role = "ENTER".equals(key.special) ? "action"
                        : ("SPACE".equals(key.special) ? "space"
                        : ((key.studioAction != null && !key.studioAction.isEmpty()) || (key.modeToggle != null && !key.modeToggle.isEmpty()) ? "pill"
                        : (key.special != null ? "dark" : "char")));
                    theme.styleKeycap(cell, role, isSelected || isSwapSrc, simOv != null, 8.5f);
                    cell.setElevation(isSelected ? theme.dp(4.5f) : theme.dp(1.0f));
                }

                if (debugOverlay && (isSelected || isDynTarget)) {
                    TextView coordTag = new TextView(ctx);
                    coordTag.setText((r + 1) + ":" + (c + 1));
                    coordTag.setTextSize(6.5f);
                    coordTag.setTextColor(isSelected ? theme.accent : theme.okText);
                    FrameLayout.LayoutParams ctlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    ctlp.gravity = Gravity.TOP | Gravity.START;
                    ctlp.leftMargin = theme.dp(2.5f);
                    ctlp.topMargin = theme.dp(1.5f);
                    cell.addView(coordTag, ctlp);
                }

                // Main visual: native Gboard vector icon or crisp character/space label centered
                Drawable keyIcon = (simOv == null) ? resolveCanvasKeyDrawable(ctx, key) : null;
                if (keyIcon != null && !"SPACE".equals(key.special)) {
                    ImageView iv = new ImageView(ctx);
                    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    iv.setImageDrawable(keyIcon);
                    FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(theme.dp(17), theme.dp(17));
                    ivLp.gravity = Gravity.CENTER;
                    cell.addView(iv, ivLp);
                } else {
                    String mainTxt = resolveCanvasMainText(key, simOv, showShifted);
                    TextView mainTv = new TextView(ctx);
                    mainTv.setText(mainTxt);
                    mainTv.setSingleLine(true);
                    mainTv.setEllipsize(TextUtils.TruncateAt.END);
                    mainTv.setGravity(Gravity.CENTER);
                    mainTv.setTextColor(key.spacer ? theme.textSecondary : (simOv != null ? theme.okText : (key.special != null ? theme.kbFuncText : theme.kbCharText)));
                    mainTv.setTypeface(key.special != null || simOv != null ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                    mainTv.setTextSize(mainTxt.length() > 3 ? 9.5f : 14f);
                    if (specTf != null || Math.abs(specFontScale - 1.0f) > 0.005f || Math.abs(specBaselineOffset) > 0.1f) {
                        StudioFontManager.applyToTextView(mainTv, specTf, true, specFontScale, specBaselineOffset);
                    }
                    mainTv.setPadding(theme.dp(2), 0, theme.dp(2), 0);
                    FrameLayout.LayoutParams tvLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    tvLp.gravity = Gravity.CENTER;
                    cell.addView(mainTv, tvLp);
                }

                // Gboard-style top-right corner popup hint
                String cornerHint = resolvePopupCornerHint(key, simOv, showShifted);
                if (!cornerHint.isEmpty()) {
                    TextView popTv = new TextView(ctx);
                    popTv.setText(cornerHint);
                    popTv.setSingleLine(true);
                    popTv.setTextColor(simOv != null ? theme.okText : theme.textSecondary);
                    popTv.setTextSize(7.5f);
                    if (specTf != null) {
                        StudioFontManager.applyToTextView(popTv, specTf, false, 1.0f);
                    }
                    FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    plp.gravity = Gravity.TOP | Gravity.END;
                    plp.topMargin = theme.dp(2);
                    plp.rightMargin = theme.dp(3);
                    cell.addView(popTv, plp);
                }

                // Micro bottom indicator bar for dynamic target / swipe gestures / mode toggle
                if (isDynTarget || simOv != null || !key.gestures.isEmpty() || (key.modeToggle != null && !key.modeToggle.isEmpty())) {
                    View dot = new View(ctx);
                    int barCol = (isDynTarget || simOv != null) ? theme.okText
                        : ((key.modeToggle != null && !key.modeToggle.isEmpty()) ? theme.accent : theme.textSecondary);
                    dot.setBackground(theme.roundRect(barCol, 2f, 0, 0f));
                    FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(theme.dp(10), theme.dp(2));
                    dlp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                    dlp.bottomMargin = theme.dp(2.5f);
                    cell.addView(dot, dlp);
                }

                cell.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) { onCellTapped(rIdx, cIdx); }
                });
                final Drawable origForeground = android.os.Build.VERSION.SDK_INT >= 23 ? cell.getForeground() : null;
                final Drawable dropHighlight = theme.roundRect(
                    (0x33000000) | (theme.accent & 0x00FFFFFF), 8.5f, theme.accent, 2.5f);
                cell.setOnLongClickListener(new OnLongClickListener() {
                    @Override public boolean onLongClick(View v) {
                        if (batchMode || swapMode) {
                            selRow = rIdx;
                            selCol = cIdx;
                            renderBoard();
                            listener.onKeySelected(selRow, selCol, activeLayer);
                            showKeyContextMenu(findCellAnchor(rIdx, cIdx), rIdx, cIdx);
                            return true;
                        }
                        dragDroppedOnOther = false;
                        boolean started = false;
                        try {
                            ClipData cd = ClipData.newPlainText("gl_key", rIdx + "," + cIdx);
                            started = v.startDragAndDrop(cd, new View.DragShadowBuilder(v), new int[] {rIdx, cIdx}, 0);
                        } catch (Throwable ignored) {
                            started = false;
                        }
                        if (!started) {
                            selRow = rIdx;
                            selCol = cIdx;
                            renderBoard();
                            listener.onKeySelected(selRow, selCol, activeLayer);
                            showKeyContextMenu(findCellAnchor(rIdx, cIdx), rIdx, cIdx);
                        }
                        return true;
                    }
                });
                if (!batchMode && !swapMode) {
                    cell.setOnDragListener(new OnDragListener() {
                        @Override public boolean onDrag(View v, DragEvent event) {
                            Object local = event.getLocalState();
                            int[] src = (local instanceof int[] && ((int[]) local).length == 2) ? (int[]) local : null;
                            if (src == null) return false;
                            boolean isSelf = (src[0] == rIdx && src[1] == cIdx);
                            switch (event.getAction()) {
                                case DragEvent.ACTION_DRAG_STARTED:
                                    if (event.getClipDescription() == null
                                            || !event.getClipDescription().hasMimeType("text/plain")) {
                                        return false;
                                    }
                                    if (isSelf) v.setAlpha(0.45f);
                                    return true;
                                case DragEvent.ACTION_DRAG_ENTERED:
                                    if (!isSelf && android.os.Build.VERSION.SDK_INT >= 23) {
                                        v.setForeground(dropHighlight);
                                    }
                                    return true;
                                case DragEvent.ACTION_DRAG_EXITED:
                                    if (!isSelf && android.os.Build.VERSION.SDK_INT >= 23) {
                                        v.setForeground(origForeground);
                                    }
                                    return true;
                                case DragEvent.ACTION_DROP:
                                    if (android.os.Build.VERSION.SDK_INT >= 23) {
                                        v.setForeground(origForeground);
                                    }
                                    int srcR = src[0];
                                    int srcC = src[1];
                                    if (srcR == -1 && event.getClipData() != null && event.getClipData().getItemCount() > 0) {
                                        CharSequence txt = event.getClipData().getItemAt(0).getText();
                                        int[] parsed = txt != null ? parseCoord(txt.toString()) : null;
                                        if (parsed != null) {
                                            srcR = parsed[0];
                                            srcC = parsed[1];
                                        }
                                    }
                                    if (srcR == rIdx && srcC == cIdx) {
                                        dragDroppedOnOther = false;
                                        return true;
                                    }
                                    List<List<KeySpec>> curRows = getActivePageRows();
                                    if (srcR >= 0 && srcR < curRows.size() && srcC >= 0 && srcC < curRows.get(srcR).size()
                                            && rIdx >= 0 && rIdx < curRows.size() && cIdx >= 0 && cIdx < curRows.get(rIdx).size()) {
                                        KeySpec a = curRows.get(srcR).get(srcC);
                                        KeySpec b = curRows.get(rIdx).get(cIdx);
                                        curRows.get(srcR).set(srcC, b);
                                        curRows.get(rIdx).set(cIdx, a);
                                        dragDroppedOnOther = true;
                                        selRow = rIdx;
                                        selCol = cIdx;
                                        clampSelection();
                                        listener.onSpecMutated("Drag-swap keys");
                                        post(new Runnable() {
                                            @Override public void run() {
                                                renderBoard();
                                                listener.onKeySelected(selRow, selCol, activeLayer);
                                            }
                                        });
                                        return true;
                                    }
                                    return false;
                                case DragEvent.ACTION_DRAG_ENDED:
                                    v.setAlpha(1f);
                                    if (android.os.Build.VERSION.SDK_INT >= 23) {
                                        v.setForeground(origForeground);
                                    }
                                    if (isSelf) {
                                        final boolean droppedOther = dragDroppedOnOther;
                                        if (!droppedOther) {
                                            post(new Runnable() {
                                                @Override public void run() {
                                                    selRow = rIdx;
                                                    selCol = cIdx;
                                                    clampSelection();
                                                    renderBoard();
                                                    listener.onKeySelected(selRow, selCol, activeLayer);
                                                    showKeyContextMenu(findCellAnchor(rIdx, cIdx), rIdx, cIdx);
                                                }
                                            });
                                        }
                                    }
                                    return true;
                                default:
                                    return false;
                            }
                        }
                    });
                }

                LayoutParams klp = new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (float) key.effectiveWeight());
                klp.leftMargin = theme.dp(1.5f);
                klp.rightMargin = theme.dp(1.5f);
                rowLl.addView(cell, klp);
            }
            boardContainer.addView(rowLl);
        }

        if (swapMode) {
            statusLine.setText(swapSrcRow >= 0
                ? "Swap: R" + (swapSrcRow + 1) + ":C" + (swapSrcCol + 1) + " -> tap target key"
                : "Swap: tap 2 keys to swap positions");
        } else {
            double wSum = 0.0;
            int selCount = 0;
            if (selRow >= 0 && selRow < rows.size()) {
                selCount = rows.get(selRow).size();
                for (KeySpec rk : rows.get(selRow)) wSum += rk.effectiveWeight();
            }
            String simNote = (!simMode.isEmpty() || !simContext.isEmpty())
                ? String.format(Locale.US, " • Sim: %d hit(s)", activeSimOverrides.size())
                : "";
            if (debugOverlay) {
                statusLine.setText(String.format(Locale.US, "R%d/%d • K%d/%d (row w=%.2f)%s • Long-press key for options",
                    selRow + 1, rows.size(), selCol + 1, selCount, wSum, simNote));
            } else {
                String selName = "Key";
                if (selRow >= 0 && selRow < rows.size() && selCol >= 0 && selCol < rows.get(selRow).size()) {
                    KeySpec sk = rows.get(selRow).get(selCol);
                    selName = sk.spacer ? "Spacer" : (sk.special != null ? sk.special : ("'" + sk.previewLabel(showShifted) + "'"));
                }
                statusLine.setText("Selected: " + selName + simNote + " • Long-press key for options");
            }
        }
    }

    private Drawable resolveCanvasKeyDrawable(Context ctx, KeySpec k) {
        String iconKey = theme.resolveKeyIconKey(k);
        return iconKey != null ? theme.nativeIcon(ctx, iconKey, theme.textPrimary) : null;
    }

    private String resolveCanvasMainText(KeySpec k, RuleKeyOverride simOv, boolean shifted) {
        if (k.spacer) return "[space]";
        if (simOv != null) {
            if (shifted) {
                if (simOv.shiftLabel != null && !simOv.shiftLabel.isEmpty()) return simOv.shiftLabel;
                if (simOv.shiftPress != null && !simOv.shiftPress.isEmpty()) {
                    return StudioRuleEngine.readablePressPreview(simOv.shiftPress);
                }
            }
            if (simOv.label != null && !simOv.label.isEmpty()) return simOv.label;
            if (simOv.press != null && !simOv.press.isEmpty()) {
                return StudioRuleEngine.readablePressPreview(simOv.press);
            }
        }
        if (LAYER_CAPS.equals(activeLayer)) {
            if (k.capsChar != null && !k.capsChar.isEmpty()) return k.capsChar;
            StateLayerSpec cl = firstNonNull(k.states.get("CAPS_LOCK"), k.states.get("CAPS"));
            if (cl != null && cl.label != null && !cl.label.isEmpty()) return cl.label;
            if (cl != null && cl.charVal != null && !cl.charVal.isEmpty()) return cl.charVal;
        }
        if (LAYER_ALT.equals(activeLayer)) {
            if (k.altChar != null && !k.altChar.isEmpty()) return k.altChar;
            StateLayerSpec al = k.states.get("ALT");
            if (al != null && al.label != null && !al.label.isEmpty()) return al.label;
            if (al != null && al.charVal != null && !al.charVal.isEmpty()) return al.charVal;
        }
        if (k.studioAction != null && !k.studioAction.isEmpty()) {
            return (k.label != null && !k.label.isEmpty()) ? k.label : "Studio";
        }
        if ("SPACE".equals(k.special)) {
            if (k.label != null && !k.label.trim().isEmpty()) return k.label.trim();
            String lang = (spec != null && spec.language != null && !spec.language.isEmpty()) ? spec.language : "en";
            return lang + " • Space";
        }
        if ("SHIFT".equals(k.special)) return "Shift";
        if ("CAPS_LOCK".equals(k.special)) return "Caps";
        if ("DELETE".equals(k.special)) return "Del";
        if ("ENTER".equals(k.special)) return "Enter";
        if ("GLOBE_SWITCH".equals(k.special)) return "Globe";
        if ("VOICE".equals(k.special)) return "Mic";
        if ("EMOJI".equals(k.special)) return "Emoji";
        if ("SETTINGS".equals(k.special)) return "Gear";
        if ("CLIPBOARD".equals(k.special)) return "Clip";
        return k.previewLabel(shifted);
    }

    private String resolvePopupCornerHint(KeySpec k, RuleKeyOverride simOv, boolean shifted) {
        if (simOv != null) {
            String[] p = shifted && simOv.shiftPopups != null ? simOv.shiftPopups : simOv.popups;
            String[] pl = shifted && simOv.shiftPopupLabels != null ? simOv.shiftPopupLabels : simOv.popupLabels;
            if (pl != null && pl.length > 0 && pl[0] != null && !pl[0].isEmpty()) {
                return pl.length > 1 ? (pl[0] + "·") : pl[0];
            }
            if (p != null && p.length > 0 && p[0] != null && !p[0].isEmpty()) {
                return p.length > 1 ? (p[0] + "·") : p[0];
            }
            return "";
        }
        List<String> lbls = shifted && k.shiftPopupLabels != null ? k.shiftPopupLabels : k.popupLabels;
        List<String> pop = shifted && k.shiftPopup != null ? k.shiftPopup : k.popup;
        List<String> use = (lbls != null && !lbls.isEmpty()) ? lbls : pop;
        if (use == null || use.isEmpty()) return "";
        String first = use.get(0);
        if (first == null) first = "";
        if (first.length() > 2) {
            return debugOverlay ? ("+" + use.size()) : "\u00b7";
        }
        if (use.size() > 1 && first.length() == 1) {
            first = debugOverlay ? (first + "+" + (use.size() - 1)) : (first + "\u00b7");
        }
        return first;
    }

    private Map<String, RuleKeyOverride> computeSimOverrides(ExtractedRules er) {
        Map<String, RuleKeyOverride> out = new LinkedHashMap<>();
        if (er == null || (simMode.isEmpty() && simContext.isEmpty())) return out;
        boolean[] hitFlag = new boolean[1];
        for (CompiledRule cr : er.rules) {
            java.util.regex.Matcher pm = StudioRuleEngine.matchCompiledRule(cr, simMode, simContext, hitFlag);
            if (!hitFlag[0]) continue;
            for (RuleKeyOverride ov : cr.keys) {
                String coord = ov.row + "," + ov.col;
                if (!out.containsKey(coord)) {
                    out.put(coord, StudioRuleEngine.resolveOverrideForMatch(cr, ov, pm));
                }
            }
        }
        return out;
    }

    private void onCellTapped(int r, int c) {
        if (batchMode) {
            String coord = r + "," + c;
            if (batchCoords.contains(coord)) batchCoords.remove(coord);
            else batchCoords.add(coord);
            renderToolsRow();
            renderBatchBar();
            renderBoard();
            return;
        }
        if (swapMode) {
            if (swapSrcRow < 0) {
                swapSrcRow = r;
                swapSrcCol = c;
                renderBoard();
                return;
            }
            if (swapSrcRow == r && swapSrcCol == c) {
                swapSrcRow = -1;
                swapSrcCol = -1;
                swapMode = false;
                renderToolsRow();
                renderBoard();
                return;
            }
            List<List<KeySpec>> rows = getActivePageRows();
            if (swapSrcRow < rows.size() && swapSrcCol < rows.get(swapSrcRow).size() && r < rows.size() && c < rows.get(r).size()) {
                KeySpec a = rows.get(swapSrcRow).get(swapSrcCol);
                KeySpec b = rows.get(r).get(c);
                rows.get(swapSrcRow).set(swapSrcCol, b);
                rows.get(r).set(c, a);
                listener.onSpecMutated("Swap keys");
            }
            swapSrcRow = -1;
            swapSrcCol = -1;
            swapMode = false;
            selRow = r;
            selCol = c;
            clampSelection();
            renderToolsRow();
            renderBoard();
            listener.onKeySelected(selRow, selCol, activeLayer);
            return;
        }
        selRow = r;
        selCol = c;
        renderBoard();
        listener.onKeySelected(selRow, selCol, activeLayer);
    }

    private void showKeyContextMenu(View anchor, final int r, final int c) {
        final List<List<KeySpec>> rows = getActivePageRows();
        if (r < 0 || r >= rows.size()) return;
        final List<KeySpec> row = rows.get(r);
        if (c < 0 || c >= row.size()) return;

        List<StudioUiTheme.MenuOption> opts = new ArrayList<>();
        if (c > 0) {
            opts.add(new StudioUiTheme.MenuOption("arrow_left", "Move Left", false, false, new Runnable() {
                @Override public void run() {
                    KeySpec tmp = row.get(c);
                    row.set(c, row.get(c - 1));
                    row.set(c - 1, tmp);
                    selCol = c - 1;
                    listener.onSpecMutated("Move key left");
                    renderAll();
                    listener.onKeySelected(selRow, selCol, activeLayer);
                }
            }));
        }
        if (c < row.size() - 1) {
            opts.add(new StudioUiTheme.MenuOption("arrow_right", "Move Right", false, false, new Runnable() {
                @Override public void run() {
                    KeySpec tmp = row.get(c);
                    row.set(c, row.get(c + 1));
                    row.set(c + 1, tmp);
                    selCol = c + 1;
                    listener.onSpecMutated("Move key right");
                    renderAll();
                    listener.onKeySelected(selRow, selCol, activeLayer);
                }
            }));
        }
        opts.add(new StudioUiTheme.MenuOption("add", "Insert Key Left", false, false, new Runnable() {
            @Override public void run() {
                row.add(c, newKeySample(""));
                selCol = c;
                listener.onSpecMutated("Insert key");
                renderAll();
                listener.onKeySelected(selRow, selCol, activeLayer);
            }
        }));
        opts.add(new StudioUiTheme.MenuOption("add", "Insert Key Right", false, false, new Runnable() {
            @Override public void run() {
                row.add(c + 1, newKeySample(""));
                selCol = c + 1;
                listener.onSpecMutated("Insert key");
                renderAll();
                listener.onKeySelected(selRow, selCol, activeLayer);
            }
        }));
        opts.add(new StudioUiTheme.MenuOption("copy", "Duplicate Key Right", false, false, new Runnable() {
            @Override public void run() {
                row.add(c + 1, row.get(c).copy());
                selCol = c + 1;
                listener.onSpecMutated("Duplicate key");
                renderAll();
                listener.onKeySelected(selRow, selCol, activeLayer);
            }
        }));
        opts.add(new StudioUiTheme.MenuOption("swap", "Move Key to Row", false, false, new Runnable() {
            @Override public void run() { showMoveToRowDialog(r, c); }
        }));
        opts.add(new StudioUiTheme.MenuOption("auto_awesome", "Quick Dynamic Builder", false, false, new Runnable() {
            @Override public void run() {
                final KeySpec targetKey = row.get(c);
                boolean defGlob = spec != null && spec.dynamicRules != null
                    && spec.dynamicRules.optJSONArray("rules") != null
                    && spec.dynamicRules.optJSONArray("rules").length() > 0;
                StudioDynamicBuilder.openQuickKeyBuilder(
                    getContext(), theme, spec, targetKey, r, c,
                    defGlob || targetKey.dynamicSpec == null,
                    new StudioDynamicBuilder.OnApplied() {
                        @Override public void onApplied(String reason) {
                            listener.onSpecMutated(reason);
                            renderAll();
                            listener.onKeySelected(selRow, selCol, activeLayer);
                        }
                    });
            }
        }));
        if (row.size() > 1) {
            opts.add(new StudioUiTheme.MenuOption("delete", "Delete Key", false, true, new Runnable() {
                @Override public void run() {
                    row.remove(c);
                    clampSelection();
                    listener.onSpecMutated("Delete key");
                    renderAll();
                    listener.onKeySelected(selRow, selCol, activeLayer);
                }
            }));
        }
        theme.showActionMenu(getContext(), anchor, opts);
    }

    private void showMoveToRowDialog(final int srcR, final int srcC) {
        final List<List<KeySpec>> rows = getActivePageRows();
        String[] labels = new String[rows.size()];
        for (int i = 0; i < rows.size(); i++) labels[i] = "Row " + (i + 1) + " (" + rows.get(i).size() + " keys)";
        theme.dialog(getContext(), "Move Key to Row")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    if (which == srcR) return;
                    if (rows.get(srcR).size() <= 1) return;
                    KeySpec k = rows.get(srcR).remove(srcC);
                    rows.get(which).add(k);
                    selRow = which;
                    selCol = rows.get(which).size() - 1;
                    listener.onSpecMutated("Move key across row");
                    renderAll();
                    listener.onKeySelected(selRow, selCol, activeLayer);
                }
            }).show();
    }

    private void showRowToolsMenu(View anchor) {
        final List<List<KeySpec>> rows = getActivePageRows();
        List<StudioUiTheme.MenuOption> opts = new ArrayList<>();
        opts.add(new StudioUiTheme.MenuOption("edit", "Quick-Fill Selected Row", false, false, new Runnable() {
            @Override public void run() { showQuickFillRowDialog(); }
        }));
        if (selRow > 0 && selRow < rows.size()) {
            opts.add(new StudioUiTheme.MenuOption("arrow_up", "Move Selected Row Up", false, false, new Runnable() {
                @Override public void run() {
                    List<KeySpec> tmp = rows.get(selRow);
                    rows.set(selRow, rows.get(selRow - 1));
                    rows.set(selRow - 1, tmp);
                    selRow--;
                    listener.onSpecMutated("Move row up");
                    renderAll();
                    listener.onKeySelected(selRow, selCol, activeLayer);
                }
            }));
        }
        if (selRow >= 0 && selRow < rows.size() - 1) {
            opts.add(new StudioUiTheme.MenuOption("arrow_down", "Move Selected Row Down", false, false, new Runnable() {
                @Override public void run() {
                    List<KeySpec> tmp = rows.get(selRow);
                    rows.set(selRow, rows.get(selRow + 1));
                    rows.set(selRow + 1, tmp);
                    selRow++;
                    listener.onSpecMutated("Move row down");
                    renderAll();
                    listener.onKeySelected(selRow, selCol, activeLayer);
                }
            }));
        }
        if (selRow >= 0 && selRow < rows.size()) {
            opts.add(new StudioUiTheme.MenuOption("copy", "Duplicate Selected Row", false, false, new Runnable() {
                @Override public void run() {
                    List<KeySpec> copyRow = new ArrayList<>();
                    for (KeySpec k : rows.get(selRow)) copyRow.add(k.copy());
                    rows.add(selRow + 1, copyRow);
                    selRow++;
                    listener.onSpecMutated("Duplicate row");
                    renderAll();
                    listener.onKeySelected(selRow, selCol, activeLayer);
                }
            }));
            opts.add(new StudioUiTheme.MenuOption("tune", "Normalize Row Weights", false, false, new Runnable() {
                @Override public void run() {
                    for (KeySpec k : rows.get(selRow)) k.weight = null;
                    listener.onSpecMutated("Normalize row weights");
                    renderAll();
                    listener.onKeySelected(selRow, selCol, activeLayer);
                }
            }));
            if (rows.size() > 1) {
                opts.add(new StudioUiTheme.MenuOption("delete", "Delete Selected Row", false, true, new Runnable() {
                    @Override public void run() {
                        rows.remove(selRow);
                        clampSelection();
                        listener.onSpecMutated("Delete row");
                        renderAll();
                        listener.onKeySelected(selRow, selCol, activeLayer);
                    }
                }));
            }
        }
        if (isActiveAltPage()) {
            opts.add(new StudioUiTheme.MenuOption("copy", "Clone Base Rows into Page", false, false, new Runnable() {
                @Override public void run() {
                    if (isActiveAltPage()) {
                        spec.altPages.put(activeLayer, LayoutSpec.cloneRows(spec.rows));
                        clampSelection();
                        listener.onSpecMutated("Clone base into " + activeLayer);
                        renderAll();
                        listener.onKeySelected(selRow, selCol, activeLayer);
                    }
                }
            }));
            opts.add(new StudioUiTheme.MenuOption("delete", "Remove Current Sub-Page", false, true, new Runnable() {
                @Override public void run() {
                    if (isActiveAltPage()) {
                        spec.altPages.remove(activeLayer);
                        activeLayer = LAYER_BASE;
                        resetInteractionModes();
                        clampSelection();
                        listener.onSpecMutated("Remove sub-page");
                        renderAll();
                        listener.onKeySelected(selRow, selCol, activeLayer);
                    }
                }
            }));
        }
        theme.showActionMenu(getContext(), anchor, opts);
    }

    private void showQuickFillRowDialog() {
        final List<List<KeySpec>> rows = getActivePageRows();
        if (selRow < 0 || selRow >= rows.size()) return;
        StringBuilder cur = new StringBuilder();
        for (int c = 0; c < rows.get(selRow).size(); c++) {
            if (c > 0) cur.append(" ");
            KeySpec k = rows.get(selRow).get(c);
            if (k.spacer) cur.append("_");
            else if (k.special != null) cur.append(k.special);
            else cur.append(k.charVal != null && !k.charVal.isEmpty() ? k.charVal : "?");
        }
        Context ctx = getContext();
        final EditText et = theme.editText(ctx,
            "Space-separated keys (e.g. q w e r t y u i o p, SHIFT, DELETE, SPACE, ENTER, _ for spacer)",
            cur.toString(), false);
        theme.dialog(ctx, "Quick-Fill Row " + (selRow + 1))
            .setView(et)
            .setPositiveButton("Replace Row", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    String txt = et.getText() != null ? et.getText().toString().trim() : "";
                    if (txt.isEmpty()) return;
                    String[] toks = txt.split("\\s+");
                    int cpCount = txt.codePointCount(0, txt.length());
                    if (toks.length == 1 && cpCount > 3 && !StudioLayoutModel.SPECIAL_CONFIGS.containsKey(txt.toUpperCase(Locale.ROOT))) {
                        // Continuous characters (code-point safe) e.g. "qwertyuiop"
                        List<String> cps = new ArrayList<>(cpCount);
                        for (int off = 0; off < txt.length(); ) {
                            int cp = txt.codePointAt(off);
                            cps.add(new String(Character.toChars(cp)));
                            off += Character.charCount(cp);
                        }
                        toks = cps.toArray(new String[0]);
                    }
                    List<KeySpec> newRow = new ArrayList<>();
                    for (String t : toks) {
                        if ("_".equals(t) || "SPACER".equalsIgnoreCase(t)) {
                            KeySpec sp = new KeySpec();
                            sp.spacer = true;
                            newRow.add(sp);
                        } else if (StudioLayoutModel.SPECIAL_CONFIGS.containsKey(t.toUpperCase(Locale.ROOT))) {
                            KeySpec sk = new KeySpec();
                            sk.special = t.toUpperCase(Locale.ROOT);
                            newRow.add(sk);
                        } else {
                            newRow.add(newKeySample(t));
                        }
                    }
                    if (!newRow.isEmpty()) {
                        rows.set(selRow, newRow);
                        selCol = 0;
                        listener.onSpecMutated("Quick-fill row");
                        renderAll();
                        listener.onKeySelected(selRow, selCol, activeLayer);
                    }
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void addKeyToSelectedRow() {
        if (spec == null) return;
        List<List<KeySpec>> rows = getActivePageRows();
        if (rows.isEmpty()) addNewRow();
        clampSelection();
        List<KeySpec> row = rows.get(selRow);
        row.add(newKeySample("x"));
        selCol = row.size() - 1;
        listener.onSpecMutated("Add key");
        renderAll();
        listener.onKeySelected(selRow, selCol, activeLayer);
    }

    private void addNewRow() {
        if (spec == null) return;
        List<List<KeySpec>> rows = getActivePageRows();
        List<KeySpec> nr = new ArrayList<>();
        nr.add(newKeySample("a"));
        nr.add(newKeySample("b"));
        nr.add(newKeySample("c"));
        rows.add(Math.max(0, rows.size() - 1), nr);
        selRow = Math.max(0, rows.size() - 2);
        selCol = 0;
        listener.onSpecMutated("Add row");
        renderAll();
        listener.onKeySelected(selRow, selCol, activeLayer);
    }

    private void showAddAltPageDialog() {
        if (spec == null) return;
        final Context ctx = getContext();
        final String[] cands = {"SUB_CATEGORY_2", "SUB_CATEGORY_3", "SUB_CATEGORY_4", "Custom SUB_CATEGORY_*..."};
        theme.dialog(ctx, "Add Sub-Page (Alt Page)")
            .setItems(cands, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    if (which == 3) {
                        final EditText et = theme.editText(ctx, "e.g. SUB_CATEGORY_5", "SUB_CATEGORY_5", true);
                        theme.dialog(ctx, "Custom Sub-Page State")
                            .setView(et)
                            .setPositiveButton("Create", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    String custom = et.getText() != null ? et.getText().toString().trim().toUpperCase(Locale.ROOT) : "";
                                    if (!custom.isEmpty()) addAltPageNamed(custom);
                                }
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                        return;
                    }
                    addAltPageNamed(cands[which]);
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void addAltPageNamed(String name) {
        if (spec == null) return;
        if (spec.altPages == null) spec.altPages = new LinkedHashMap<>();
        if (!spec.altPages.containsKey(name)) {
            spec.altPages.put(name, LayoutSpec.cloneRows(spec.rows));
            listener.onSpecMutated("Add alt page " + name);
        }
        activeLayer = name;
        resetInteractionModes();
        clampSelection();
        renderAll();
        listener.onKeySelected(selRow, selCol, activeLayer);
    }

    private void batchSetWeight() {
        if (batchCoords.isEmpty()) return;
        Context ctx = getContext();
        final EditText et = theme.editText(ctx, "Weight (e.g. 1.0, 1.25, 1.5)", "1.0", true);
        theme.dialog(ctx, "Batch Set Weight (" + batchCoords.size() + " keys)")
            .setView(et)
            .setPositiveButton("Apply", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    try {
                        double w = Double.parseDouble(et.getText().toString().trim());
                        if (!Double.isFinite(w) || w <= 0.0) return;
                        List<List<KeySpec>> rows = getActivePageRows();
                        for (String coord : batchCoords) {
                            int[] rc = parseCoord(coord);
                            if (rc != null && rc[0] < rows.size() && rc[1] < rows.get(rc[0]).size()) {
                                rows.get(rc[0]).get(rc[1]).weight = w;
                            }
                        }
                        listener.onSpecMutated("Batch set weight");
                        renderAll();
                    } catch (Throwable ignored) {}
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private View findCellAnchor(int rIdx, int cIdx) {
        View anchor = boardContainer;
        if (rIdx >= 0 && rIdx < boardContainer.getChildCount()) {
            View rv = boardContainer.getChildAt(rIdx);
            if (rv instanceof ViewGroup) {
                int ci = cIdx + (debugOverlay ? 1 : 0);
                ViewGroup rg = (ViewGroup) rv;
                if (ci >= 0 && ci < rg.getChildCount()) {
                    anchor = rg.getChildAt(ci);
                }
            }
        }
        return anchor;
    }

    private void batchSetHighlight() {
        if (batchCoords.isEmpty()) return;
        final String[] labels = {"Auto / Inherit", "Highlight On", "Highlight Off"};
        final Boolean[] values = {null, Boolean.TRUE, Boolean.FALSE};
        theme.dialog(getContext(), "Batch Highlight (" + batchCoords.size() + " keys)")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    Boolean v = values[which];
                    List<List<KeySpec>> rows = getActivePageRows();
                    for (String coord : batchCoords) {
                        int[] rc = parseCoord(coord);
                        if (rc != null && rc[0] < rows.size() && rc[1] < rows.get(rc[0]).size()) {
                            rows.get(rc[0]).get(rc[1]).dynamicHighlight = v;
                        }
                    }
                    listener.onSpecMutated("Batch dynamic_highlight=" + (v == null ? "auto" : String.valueOf(v)));
                    renderAll();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void batchEditLayerProps() {
        if (batchCoords.isEmpty()) return;
        final String[] labels = {
            "Uppercase Popup: Inherit",
            "Uppercase Popup: On",
            "Uppercase Popup: Off",
            "Clear SHIFT Overrides",
            "Clear CAPS Overrides"
        };
        theme.dialog(getContext(), "Batch Layer Properties (" + batchCoords.size() + " keys)")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    List<List<KeySpec>> rows = getActivePageRows();
                    if (which == 0) batchSetUppercasePopup(null);
                    else if (which == 1) batchSetUppercasePopup(Boolean.TRUE);
                    else if (which == 2) batchSetUppercasePopup(Boolean.FALSE);
                    else if (which == 3) {
                        for (String coord : batchCoords) {
                            int[] rc = parseCoord(coord);
                            if (rc != null && rc[0] < rows.size() && rc[1] < rows.get(rc[0]).size()) {
                                KeySpec k = rows.get(rc[0]).get(rc[1]);
                                k.shiftChar = null;
                                k.shiftLabel = null;
                                k.shiftKeycode = null;
                                k.shiftIntention = null;
                                k.shiftPopup = null;
                                k.shiftPopupLabels = null;
                            }
                        }
                        listener.onSpecMutated("Batch clear SHIFT overrides");
                        renderAll();
                    } else if (which == 4) {
                        for (String coord : batchCoords) {
                            int[] rc = parseCoord(coord);
                            if (rc != null && rc[0] < rows.size() && rc[1] < rows.get(rc[0]).size()) {
                                KeySpec k = rows.get(rc[0]).get(rc[1]);
                                k.capsChar = null;
                                k.capsLabel = null;
                                k.capsKeycode = null;
                                k.capsIntention = null;
                                k.capsPopup = null;
                                k.capsPopupLabels = null;
                            }
                        }
                        listener.onSpecMutated("Batch clear CAPS overrides");
                        renderAll();
                    }
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void batchSetUppercasePopup(Boolean val) {
        if (batchCoords.isEmpty()) return;
        List<List<KeySpec>> rows = getActivePageRows();
        for (String coord : batchCoords) {
            int[] rc = parseCoord(coord);
            if (rc != null && rc[0] < rows.size() && rc[1] < rows.get(rc[0]).size()) {
                rows.get(rc[0]).get(rc[1]).uppercasePopup = val;
            }
        }
        listener.onSpecMutated("Batch uppercase_popup=" + (val == null ? "inherit" : String.valueOf(val)));
        renderAll();
    }

    private void batchClearPopups() {
        if (batchCoords.isEmpty()) return;
        List<List<KeySpec>> rows = getActivePageRows();
        for (String coord : batchCoords) {
            int[] rc = parseCoord(coord);
            if (rc != null && rc[0] < rows.size() && rc[1] < rows.get(rc[0]).size()) {
                KeySpec k = rows.get(rc[0]).get(rc[1]);
                k.popup.clear();
                k.popupLabels = null;
            }
        }
        listener.onSpecMutated("Batch clear popups");
        renderAll();
    }

    private void batchDeleteKeys() {
        if (batchCoords.isEmpty()) return;
        List<List<KeySpec>> rows = getActivePageRows();
        for (int r = rows.size() - 1; r >= 0; r--) {
            List<KeySpec> row = rows.get(r);
            for (int c = row.size() - 1; c >= 0; c--) {
                if (batchCoords.contains(r + "," + c) && row.size() > 1) {
                    row.remove(c);
                }
            }
        }
        batchCoords.clear();
        clampSelection();
        listener.onSpecMutated("Batch delete keys");
        renderAll();
        listener.onKeySelected(selRow, selCol, activeLayer);
    }

    private static int[] parseCoord(String s) {
        int comma = s.indexOf(',');
        if (comma <= 0) return null;
        try {
            return new int[] {
                Integer.parseInt(s.substring(0, comma)),
                Integer.parseInt(s.substring(comma + 1))
            };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static KeySpec newKeySample(String ch) {
        KeySpec k = new KeySpec();
        k.charVal = ch;
        return k;
    }

    private static StateLayerSpec firstNonNull(StateLayerSpec a, StateLayerSpec b) {
        return a != null ? a : b;
    }
}
