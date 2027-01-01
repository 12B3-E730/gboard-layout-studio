package com.custom.gboard;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.TypedValue;
import android.view.View;
import com.custom.gboard.StudioLayoutModel.GestureMeta;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioLayoutModel.MotionHandlerSpec;
import com.custom.gboard.StudioLayoutModel.StateLayerSpec;
import com.google.android.libraries.inputmethod.metadata.ActionDef;
import com.google.android.libraries.inputmethod.metadata.KeyMappingDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardViewDef;
import com.google.android.libraries.inputmethod.metadata.SoftKeyDef;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

public final class StockLayoutImporter {
    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static volatile List<StockEntry> sCachedEntries;
    private static final Map<String, DynLayoutMeta> sDynCache = new HashMap<>();
    private static volatile String sLastError = "";

    public static final class DynPuaRule {
        public String puaTok = "";
        public String prefix = "";
        public String label = "";
        public String commit = "";
    }

    public static final class DynRegexRule {
        public String pattern = "";
        public String labelTemplate = "";
        public String commitTemplate = "";
        public int priority = 0;
    }

    public static final class DynLayoutMeta {
        public String id = "";
        public List<String> keys = new ArrayList<>();
        public Map<String, String> puaDefaults = new LinkedHashMap<>();
        public Map<String, String> puaLabels = new LinkedHashMap<>();
        public Map<String, Map<String, String>> puaSamples = new LinkedHashMap<>();
        public Map<String, Map<String, String>> keySamples = new LinkedHashMap<>();
        public List<DynPuaRule> puaRules = new ArrayList<>();
        public List<DynRegexRule> regexRules = new ArrayList<>();
    }

    public static final class StockEntry {
        public String label = "";
        public String variant = "";
        public String language = "";
        public String displayLang = "";
        public String kbType = "prime";
        public String kbXml = "";
        public int kbXmlId = 0;
        public int[] xmlIds = new int[0];
        public String dynamicLayout = "";
        public String keyeventInterpreter = "";
        public String pkLanguageTag = "";
        public String pkLayoutType = "";

        @Override
        public String toString() {
            return label + " [" + variant + "]";
        }
    }

    public static final class ParsedSlot {
        public int viewId;
        public float weight = 1.0f;
        public boolean spacer = false;
        public boolean gone = false;
    }

    private StockLayoutImporter() {}

    public static String getLastError() {
        return sLastError != null ? sLastError : "";
    }

    public static List<StockEntry> listStockEntries(Context ctx) {
        List<StockEntry> cached = sCachedEntries;
        if (cached != null && !cached.isEmpty()) return cached;
        if (ctx == null) return Collections.emptyList();
        try (InputStream is = ctx.getAssets().open("gl_studio/stock_index.json")) {
            List<StockEntry> out = parseStockIndexStream(is);
            if (!out.isEmpty()) sCachedEntries = out;
            return out;
        } catch (Throwable t) {
            sLastError = "Index load error: " + t.getMessage();
            return Collections.emptyList();
        }
    }

    public static List<StockEntry> parseStockIndexStream(InputStream is) throws Exception {
        List<StockEntry> out = new ArrayList<>(12000);
        Map<String, String> langDisplayCache = new HashMap<>(1024);
        JsonReader jr = new JsonReader(new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8), 32768));
        try {
            jr.beginObject();
            while (jr.hasNext()) {
                String topName = jr.nextName();
                if ("layouts".equals(topName) && jr.peek() == JsonToken.BEGIN_ARRAY) {
                    jr.beginArray();
                    while (jr.hasNext()) {
                        StockEntry e = readStockEntry(jr, langDisplayCache);
                        if (e != null) out.add(e);
                    }
                    jr.endArray();
                } else {
                    jr.skipValue();
                }
            }
            jr.endObject();
        } finally {
            try { jr.close(); } catch (Throwable ignored) {}
        }
        return out;
    }

    private static StockEntry readStockEntry(JsonReader jr, Map<String, String> langCache) throws Exception {
        StockEntry e = new StockEntry();
        List<Integer> xmlIdList = null;
        jr.beginObject();
        while (jr.hasNext()) {
            String key = jr.nextName();
            if (jr.peek() == JsonToken.NULL) {
                jr.nextNull();
                continue;
            }
            switch (key) {
                case "label": e.label = jr.nextString(); break;
                case "variant": e.variant = jr.nextString(); break;
                case "language": e.language = jr.nextString(); break;
                case "kb_type": e.kbType = jr.nextString(); break;
                case "kb_xml": e.kbXml = jr.nextString(); break;
                case "kb_xml_id": e.kbXmlId = jr.nextInt(); break;
                case "dynamic_layout": e.dynamicLayout = jr.nextString(); break;
                case "keyevent_interpreter": e.keyeventInterpreter = jr.nextString(); break;
                case "pk_language_tag": e.pkLanguageTag = jr.nextString(); break;
                case "pk_layout_type": e.pkLayoutType = jr.nextString(); break;
                case "xml_ids":
                    if (jr.peek() == JsonToken.BEGIN_ARRAY) {
                        xmlIdList = new ArrayList<>(4);
                        jr.beginArray();
                        while (jr.hasNext()) {
                            if (jr.peek() == JsonToken.NUMBER) xmlIdList.add(jr.nextInt());
                            else jr.skipValue();
                        }
                        jr.endArray();
                    } else {
                        jr.skipValue();
                    }
                    break;
                default:
                    jr.skipValue();
                    break;
            }
        }
        jr.endObject();

        if (e.label == null || e.label.isEmpty()) {
            e.label = (e.variant != null && !e.variant.isEmpty()) ? e.variant : "Stock";
        }
        if (e.variant == null || e.variant.isEmpty()) e.variant = "qwerty";
        if (e.language == null || e.language.isEmpty()) e.language = "en-US";
        if (xmlIdList != null && !xmlIdList.isEmpty()) {
            e.xmlIds = new int[xmlIdList.size()];
            for (int i = 0; i < xmlIdList.size(); i++) e.xmlIds[i] = xmlIdList.get(i);
        } else if (e.kbXmlId != 0) {
            e.xmlIds = new int[] {e.kbXmlId};
        }
        if (!e.language.startsWith("@")) {
            String dl = langCache.get(e.language);
            if (dl == null) {
                try {
                    Locale loc = Locale.forLanguageTag(e.language);
                    String n = loc.getDisplayName(Locale.US);
                    dl = (n != null && !n.equalsIgnoreCase(e.language)) ? n : "";
                } catch (Throwable ignored) {
                    dl = "";
                }
                langCache.put(e.language, dl);
            }
            e.displayLang = dl;
        }
        return e;
    }

    public static LayoutSpec importStockLayout(Context ctx, StockEntry entry) {
        sLastError = "";
        if (ctx == null || entry == null) {
            sLastError = "Missing context or entry.";
            return null;
        }
        KeyboardDef stockDef = null;
        if (entry.xmlIds != null && entry.xmlIds.length > 0) {
            stockDef = GboardBridge.loadStockKeyboardDefChain(ctx, entry.xmlIds, entry.language, entry.variant);
            if (stockDef == null) {
                stockDef = GboardBridge.loadStockKeyboardDefChain(ctx, entry.xmlIds);
            }
        }
        if (stockDef == null) {
            int xmlId = entry.kbXmlId;
            if (xmlId == 0 && entry.kbXml != null && !entry.kbXml.isEmpty()) {
                xmlId = StudioThemeTokens.resolveRes(ctx, "xml", entry.kbXml);
            }
            if (xmlId == 0) {
                sLastError = "Missing stock XML resource ID.";
                return null;
            }
            stockDef = GboardBridge.loadStockKeyboardDef(ctx, xmlId);
        }
        if (stockDef == null) {
            String brErr = GboardBridge.getLastStockError();
            sLastError = !brErr.isEmpty() ? brErr : ("Failed to parse KeyboardDef XML " + entry.kbXml);
            return null;
        }

        KeyboardViewDef bodyDef = GboardBridge.findBodyViewDef(stockDef);
        if (bodyDef == null || bodyDef.e == 0 || bodyDef.i == null) {
            sLastError = "Stock keyboard has no body ViewDef (type=body).";
            return null;
        }

        List<List<ParsedSlot>> viewRows = extractRowsFromBodyLayout(ctx, bodyDef.e, bodyDef.i);
        if (viewRows.isEmpty()) {
            sLastError = "No key rows found in layout 0x" + Integer.toHexString(bodyDef.e);
            return null;
        }

        float weightUnit = computeWeightUnit(viewRows);
        long shiftBit = GboardBridge.parseKeyboardState("SHIFT");
        long capsBit = GboardBridge.parseKeyboardState("CAPS");
        long capsLockBit = GboardBridge.parseKeyboardState("CAPS_LOCK");
        long altBit = GboardBridge.parseKeyboardState("ALT");

        Map<Integer, String> codeToSpecial = buildReverseKeycodeMap();
        DynLayoutMeta dynMeta = loadDynamicLayoutMeta(ctx, entry.dynamicLayout);

        LayoutSpec spec = new LayoutSpec();
        String baseVar = entry.variant != null && !entry.variant.isEmpty() ? entry.variant : "imported";
        spec.studioId = StudioStore.generateId(baseVar + "_copy");
        spec.name = baseVar + "_custom";
        spec.variant = spec.name;
        spec.sourceVariant = entry.variant;
        spec.displayName = entry.label + " (Copy)";
        spec.language = (entry.language != null && !entry.language.isEmpty() && !entry.language.startsWith("@"))
            ? entry.language : "en-US";
        String rawStockCls = stockDef.f != null ? stockDef.f : "";
        if ("digit".equals(entry.kbType)) {
            spec.keyboardClass = "com.google.android.apps.inputmethod.latin.keyboard.LatinNumberKeyboard";
        } else if (rawStockCls.contains("Japanese")) {
            spec.keyboardClass = "com.custom.gboard.CustomStudioJapanesePrimeKeyboard";
        } else if (rawStockCls.contains("NumberMode")) {
            spec.keyboardClass = "com.custom.gboard.CustomStudioNumberModePrimeKeyboard";
        } else if (rawStockCls.isEmpty() || rawStockCls.contains("LatinPrimeKeyboard") || rawStockCls.contains("CustomStudio")) {
            spec.keyboardClass = "com.custom.gboard.CustomStudioPrimeKeyboard";
        } else {
            spec.keyboardClass = rawStockCls;
        }
        if (entry.dynamicLayout != null && !entry.dynamicLayout.isEmpty()) spec.dynamicLayout = entry.dynamicLayout;
        if (entry.keyeventInterpreter != null && !entry.keyeventInterpreter.isEmpty()) spec.keyeventInterpreter = entry.keyeventInterpreter;
        if (entry.pkLanguageTag != null && !entry.pkLanguageTag.isEmpty()) spec.pkLanguageTag = entry.pkLanguageTag;
        if (entry.pkLayoutType != null && !entry.pkLayoutType.isEmpty()) spec.pkLayoutType = entry.pkLayoutType;
        spec.candidateTextSizeRatio = stockDef.i > 0.0f ? stockDef.i : 1.0f;
        spec.initialStates = formatStateOrDefault(stockDef.h, "LOCK_KEYBOARD");
        spec.sessionStates = formatStateOrDefault(stockDef.l, "CAPS_LOCK");
        if (stockDef.j != 0L && stockDef.k != null && !stockDef.k.isEmpty()) {
            spec.persistentStates = GboardBridge.formatKeyboardState(stockDef.j);
            spec.persistentStatesPrefKey = stockDef.k;
        }
        if (bodyDef.j != null && bodyDef.j.length > 0) {
            for (KeyboardViewDef.MotionEventHandlerInfo mh : bodyDef.j) {
                if (mh == null || mh.b == null || mh.b.isEmpty()) continue;
                if (mh.b.contains("StudioDynamicEngine")) continue;
                spec.motionEventHandlers.add(new MotionHandlerSpec(mh.b, mh.c, mh.d));
            }
            spec.overrideMotionHandlers = Boolean.TRUE;
        }
        spec.gestureTyping = hasNonBasicMotionHandler(bodyDef.j);
        StudioThemeTokens tokens = StudioThemeTokens.get(ctx);

        KeyMappingDef km = bodyDef.i;
        for (List<ParsedSlot> pRow : viewRows) {
            List<KeySpec> kRow = new ArrayList<>();
            for (ParsedSlot slot : pRow) {
                KeySpec ks = convertSlotToKeySpec(
                    km, slot, weightUnit, shiftBit, capsBit, capsLockBit, altBit, codeToSpecial, dynMeta, tokens
                );
                if (ks != null) kRow.add(ks);
            }
            if (!kRow.isEmpty()) {
                spec.rows.add(kRow);
            }
        }
        if (spec.rows.isEmpty()) {
            sLastError = "No mapped key slots decoded from body layout.";
            return null;
        }
        promoteSubCategoryStatesToAltPages(spec);
        if (dynMeta != null) {
            populateDynamicRulesFromMeta(spec, dynMeta);
        }
        return spec;
    }

    public static float computeWeightUnit(List<List<ParsedSlot>> viewRows) {
        if (viewRows == null) return 1.0f;
        int over20 = 0;
        int total = 0;
        for (List<ParsedSlot> row : viewRows) {
            for (ParsedSlot s : row) {
                if (s == null || s.gone) continue;
                total++;
                if (s.weight >= 20.0f) over20++;
            }
        }
        return (total > 0 && over20 * 2 >= total) ? 100.0f : 1.0f;
    }

    private static final class StyleMeta {
        int visibility = -1;
        int orientation = -1;
        float weight = -1.0f;
    }

    private static final class LayoutNode {
        String tag;
        boolean gone;
        int orientation = -1; // 0=HORIZ, 1=VERT, -1=UNSET
        int viewId;
        float weight = 1.0f;
        final List<LayoutNode> children = new ArrayList<>();
    }

    private static final class WeightedColRow {
        final double midFrac;
        final List<ParsedSlot> slots;
        WeightedColRow(double midFrac, List<ParsedSlot> slots) {
            this.midFrac = midFrac;
            this.slots = slots;
        }
    }

    private static final class ColEntry {
        final float weight;
        final List<WeightedColRow> rows;
        ColEntry(float weight, List<WeightedColRow> rows) {
            this.weight = weight;
            this.rows = rows;
        }
    }

    private static List<List<ParsedSlot>> extractRowsFromBodyLayout(Context ctx, int layoutResId, KeyMappingDef km) {
        List<List<ParsedSlot>> rows = new ArrayList<>();
        if (ctx == null || layoutResId == 0) return rows;
        Resources res = ctx.getResources();
        LayoutNode root = parseLayoutNodeRecursive(ctx, res, layoutResId, new HashSet<Integer>(), new HashMap<Integer, StyleMeta>());
        if (root != null) {
            collectContainerRows(root, rows, km);
        }
        return filterNonEmptyRows(rows);
    }

    public static List<List<ParsedSlot>> filterNonEmptyRows(List<List<ParsedSlot>> rows) {
        List<List<ParsedSlot>> filtered = new ArrayList<>();
        if (rows == null) return filtered;
        for (List<ParsedSlot> r : rows) {
            if (r != null && !r.isEmpty()) filtered.add(r);
        }
        return filtered;
    }

    private static StyleMeta resolveStyleMeta(Context ctx, int styleResId, Map<Integer, StyleMeta> cache) {
        if (styleResId == 0 || ctx == null) return null;
        StyleMeta cached = cache != null ? cache.get(styleResId) : null;
        if (cached != null) return cached;
        StyleMeta meta = new StyleMeta();
        try {
            // Strictly sorted ascending attr IDs for AssetManager:
            // [0] orientation (0x010100c4), [1] visibility (0x010100dc), [2] layout_weight (0x01010181)
            final int IDX_ORIENTATION = 0;
            final int IDX_VISIBILITY = 1;
            final int IDX_LAYOUT_WEIGHT = 2;
            TypedArray ta = ctx.obtainStyledAttributes(styleResId, new int[] {
                android.R.attr.orientation,
                android.R.attr.visibility,
                android.R.attr.layout_weight
            });
            try {
                meta.orientation = ta.getInt(IDX_ORIENTATION, -1);
                meta.visibility = ta.getInt(IDX_VISIBILITY, -1);
                TypedValue tv = ta.peekValue(IDX_LAYOUT_WEIGHT);
                if (tv != null) {
                    if (tv.type == TypedValue.TYPE_FLOAT) {
                        meta.weight = tv.getFloat();
                    } else if (tv.type >= TypedValue.TYPE_FIRST_INT && tv.type <= TypedValue.TYPE_LAST_INT) {
                        meta.weight = (float) tv.data;
                    } else if (tv.type == TypedValue.TYPE_REFERENCE && tv.resourceId != 0) {
                        Resources res = ctx.getResources();
                        String tname = res.getResourceTypeName(tv.resourceId);
                        if ("integer".equals(tname)) {
                            meta.weight = (float) res.getInteger(tv.resourceId);
                        } else {
                            TypedValue rtv = new TypedValue();
                            res.getValue(tv.resourceId, rtv, true);
                            if (rtv.type == TypedValue.TYPE_FLOAT) meta.weight = rtv.getFloat();
                            else if (rtv.type >= TypedValue.TYPE_FIRST_INT && rtv.type <= TypedValue.TYPE_LAST_INT) meta.weight = (float) rtv.data;
                        }
                    }
                }
                if (meta.weight <= 0f) {
                    meta.weight = ta.getFloat(2, -1.0f);
                }
            } finally {
                ta.recycle();
            }
        } catch (Throwable ignored) {}
        if (cache != null) cache.put(styleResId, meta);
        return meta;
    }

    private static LayoutNode parseLayoutNodeRecursive(
        Context ctx,
        Resources res,
        int layoutId,
        Set<Integer> visited,
        Map<Integer, StyleMeta> styleCache
    ) {
        if (res == null || layoutId == 0 || !visited.add(layoutId)) return null;
        LayoutNode holder = new LayoutNode();
        holder.tag = "merge";
        try {
            XmlResourceParser xrp = res.getLayout(layoutId);
            try {
                parseXmlToNodeTree(ctx, res, xrp, visited, styleCache, holder);
            } finally {
                try { xrp.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        visited.remove(layoutId);
        if (holder.children.size() == 1) return holder.children.get(0);
        return holder;
    }

    public static void parseLayoutPullParser(
        Resources res,
        XmlPullParser xrp,
        List<List<ParsedSlot>> rowsOut,
        Set<Integer> visited,
        List<ParsedSlot> inheritedRow
    ) throws Exception {
        LayoutNode holder = new LayoutNode();
        holder.tag = "merge";
        parseXmlToNodeTree(null, res, xrp, visited != null ? visited : new HashSet<Integer>(), new HashMap<Integer, StyleMeta>(), holder);
        collectContainerRows(holder, rowsOut, null);
    }

    private static void parseXmlToNodeTree(
        Context ctx,
        Resources res,
        XmlPullParser xrp,
        Set<Integer> visited,
        Map<Integer, StyleMeta> styleCache,
        LayoutNode rootHolder
    ) throws Exception {
        List<LayoutNode> nodeStack = new ArrayList<>();
        nodeStack.add(rootHolder);

        int ev = xrp.getEventType();
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                String tag = xrp.getName();
                int styleResId = getAttrResId(xrp, null, "style", 0);
                StyleMeta st = resolveStyleMeta(ctx, styleResId, styleCache);
                boolean gone = isVisibilityGone(xrp, st);
                LayoutNode parent = nodeStack.get(nodeStack.size() - 1);

                if ("include".equals(tag)) {
                    int incId = getAttrResId(xrp, null, "layout", 0);
                    if (incId == 0) incId = getAttrResId(xrp, ANDROID_NS, "layout", 0);
                    int incViewId = getAttrResId(xrp, ANDROID_NS, "id", 0);
                    float incWeight = resolveAttrWeight(res, xrp, st, -1.0f);
                    if (!gone && incId != 0 && res != null) {
                        LayoutNode sub = parseLayoutNodeRecursive(ctx, res, incId, visited, styleCache);
                        if (sub != null) {
                            if ("merge".equals(sub.tag)) {
                                for (LayoutNode ch : sub.children) {
                                    parent.children.add(ch);
                                }
                            } else {
                                if (incViewId != 0 && sub.viewId == 0) sub.viewId = incViewId;
                                if (incWeight > 0f) sub.weight = incWeight;
                                parent.children.add(sub);
                            }
                        }
                    }
                    LayoutNode dummy = new LayoutNode();
                    dummy.tag = tag;
                    nodeStack.add(dummy);
                } else {
                    LayoutNode node = new LayoutNode();
                    node.tag = tag;
                    node.gone = gone;
                    node.orientation = resolveOrientation(xrp, st, tag);
                    node.viewId = getAttrResId(xrp, ANDROID_NS, "id", 0);
                    node.weight = resolveAttrWeight(res, xrp, st, 1.0f);
                    parent.children.add(node);
                    nodeStack.add(node);
                }
            } else if (ev == XmlPullParser.END_TAG) {
                if (nodeStack.size() > 1) {
                    nodeStack.remove(nodeStack.size() - 1);
                }
            }
            ev = xrp.next();
        }
    }

    private static int resolveOrientation(XmlPullParser xrp, StyleMeta st, String tag) {
        String ori = xrp.getAttributeValue(ANDROID_NS, "orientation");
        if (ori == null) ori = xrp.getAttributeValue(null, "orientation");
        if (ori != null) {
            String t = ori.trim().toLowerCase(Locale.ROOT);
            if ("vertical".equals(t) || "1".equals(t)) return 1;
            if ("horizontal".equals(t) || "0".equals(t)) return 0;
        }
        if (st != null && (st.orientation == 0 || st.orientation == 1)) {
            return st.orientation;
        }
        if (isLinearRowContainer(tag)) return 0;
        return -1;
    }

    private static float resolveAttrWeight(Resources res, XmlPullParser xrp, StyleMeta st, float defVal) {
        int wtResId = getAttrResId(xrp, ANDROID_NS, "layout_weight", 0);
        if (wtResId != 0 && res != null) {
            try {
                String tname = res.getResourceTypeName(wtResId);
                if ("integer".equals(tname)) {
                    float iv = (float) res.getInteger(wtResId);
                    if (iv > 0f) return iv;
                } else {
                    TypedValue tv = new TypedValue();
                    res.getValue(wtResId, tv, true);
                    if (tv.type == TypedValue.TYPE_FLOAT) {
                        float fv = tv.getFloat();
                        if (fv > 0f) return fv;
                    } else if (tv.type >= TypedValue.TYPE_FIRST_INT && tv.type <= TypedValue.TYPE_LAST_INT) {
                        if (tv.data > 0) return (float) tv.data;
                    }
                }
            } catch (Throwable ignored) {}
        }
        float raw = getAttrFloat(xrp, ANDROID_NS, "layout_weight", -1.0f);
        if (raw > 0f) return raw;
        if (st != null && st.weight > 0f) return st.weight;
        return defVal;
    }

    private static boolean hasNonEmptySoftKeyActions(SoftKeyDef sk) {
        if (sk == null) return false;
        ActionDef[] acts = GboardBridge.getSoftKeyActions(sk);
        return acts != null && acts.length > 0;
    }

    private static SoftKeyDef findPromotedStateSoftKey(KeyMappingDef km, int viewId) {
        if (km == null || viewId == 0) return null;
        long[] states = GboardBridge.getMappingEntryStates(km, viewId);
        if (states == null || states.length == 0) return null;
        SoftKeyDef subFallback = null;
        for (long st : states) {
            if (st == 0L) continue;
            SoftKeyDef stSk = GboardBridge.getMappingSoftKey(km, viewId, st);
            if (!hasNonEmptySoftKeyActions(stSk)) continue;
            String stName = GboardBridge.formatKeyboardState(st);
            if ("SHOW_LANGUAGE_SWITCH_KEY".equals(stName)) {
                return stSk;
            }
            if (subFallback == null && stName != null && stName.contains("SUB_CATEGORY_")) {
                subFallback = stSk;
            }
        }
        return subFallback;
    }

    private static boolean isSlotActive(KeyMappingDef km, int viewId) {
        if (km == null) return viewId != 0;
        if (viewId == 0) return false;
        SoftKeyDef baseSk = GboardBridge.getMappingSoftKey(km, viewId, 0L);
        if (hasNonEmptySoftKeyActions(baseSk)) return true;
        return findPromotedStateSoftKey(km, viewId) != null;
    }

    private static void collectContainerRows(LayoutNode container, List<List<ParsedSlot>> outRows, KeyMappingDef km) {
        if (container == null || container.gone) return;
        String tag = container.tag != null ? container.tag : "";
        if (tag.endsWith("SoftKeyView")) {
            if (isSlotActive(km, container.viewId)) {
                ParsedSlot ps = new ParsedSlot();
                ps.viewId = container.viewId;
                ps.weight = container.weight > 0f ? container.weight : 1.0f;
                outRows.add(Collections.singletonList(ps));
            }
            return;
        }
        if ("Space".equals(tag) || "android.widget.Space".equals(tag)) {
            if (container.weight > 0f) {
                ParsedSlot ps = new ParsedSlot();
                ps.spacer = true;
                ps.weight = container.weight;
                outRows.add(Collections.singletonList(ps));
            }
            return;
        }

        if (container.orientation == 1) {
            for (LayoutNode ch : container.children) {
                if (!ch.gone) collectContainerRows(ch, outRows, km);
            }
            return;
        }

        boolean hasDirectSoftKey = false;
        for (LayoutNode ch : container.children) {
            if (!ch.gone && ch.tag != null && ch.tag.endsWith("SoftKeyView")) {
                hasDirectSoftKey = true;
                break;
            }
        }
        boolean isExpanded = tag.contains("ExpandedChild");
        if (hasDirectSoftKey || container.orientation == 0 || isExpanded) {
            if (container.orientation == 0 && !hasDirectSoftKey && !isExpanded && container.children.size() >= 2) {
                List<ColEntry> colEntries = new ArrayList<>();
                int multiRowCols = 0;
                for (LayoutNode ch : container.children) {
                    if (ch.gone) continue;
                    List<List<ParsedSlot>> cRows = new ArrayList<>();
                    collectContainerRows(ch, cRows, km);
                    if (!cRows.isEmpty()) {
                        float cw = ch.weight > 0f ? ch.weight : 1.0f;
                        List<WeightedColRow> wRows = buildWeightedColRows(ch, cRows, km);
                        if (wRows == null) {
                            wRows = new ArrayList<>(cRows.size());
                            for (int ri = 0; ri < cRows.size(); ri++) {
                                wRows.add(new WeightedColRow((ri + 0.5) / (double) cRows.size(), cRows.get(ri)));
                            }
                        }
                        colEntries.add(new ColEntry(cw, wRows));
                        if (cRows.size() >= 2) multiRowCols++;
                    } else if (isStructuralSpacerColumn(ch)) {
                        float cw = ch.weight > 0f ? ch.weight : 1.0f;
                        colEntries.add(new ColEntry(cw, Collections.<WeightedColRow>emptyList()));
                    }
                }
                if (multiRowCols >= 2) {
                    // Guard against mixed weight scales when a sibling column's layout_weight came from an unresolved style.
                    boolean hasLargeCol = false;
                    boolean hasUnresolvedSmallCol = false;
                    for (ColEntry ce : colEntries) {
                        if (ce.weight >= 20.0f) hasLargeCol = true;
                        else if (ce.weight <= 2.0f) hasUnresolvedSmallCol = true;
                    }
                    if (hasLargeCol && hasUnresolvedSmallCol) {
                        float knownLargeSum = 0f;
                        int largeCnt = 0;
                        int smallCnt = 0;
                        for (ColEntry ce : colEntries) {
                            if (ce.weight >= 20.0f) {
                                knownLargeSum += ce.weight;
                                largeCnt++;
                            } else {
                                smallCnt++;
                            }
                        }
                        largeCnt = Math.max(1, largeCnt);
                        float avgLarge = knownLargeSum / largeCnt;
                        float inferredTotal = (knownLargeSum < 1000.0f) ? 1000.0f : (knownLargeSum + smallCnt * avgLarge);
                        float fallbackColW = (inferredTotal > knownLargeSum)
                            ? Math.max(avgLarge * 0.25f, (inferredTotal - knownLargeSum) / Math.max(1, smallCnt))
                            : avgLarge;
                        for (int ci = 0; ci < colEntries.size(); ci++) {
                            ColEntry ce = colEntries.get(ci);
                            if (ce.weight <= 2.0f) {
                                colEntries.set(ci, new ColEntry(fallbackColW, ce.rows));
                            }
                        }
                    }
                    int maxR = 0;
                    for (ColEntry ce : colEntries) {
                        if (ce.rows.size() > maxR) maxR = ce.rows.size();
                    }
                    List<List<ParsedSlot>> merged = new ArrayList<>(maxR);
                    for (int ri = 0; ri < maxR; ri++) merged.add(new ArrayList<ParsedSlot>());
                    for (ColEntry ce : colEntries) {
                        int k = ce.rows.size();
                        boolean[] placed = new boolean[maxR];
                        for (int ri = 0; ri < k; ri++) {
                            WeightedColRow wr = ce.rows.get(ri);
                            int targetR = (k == maxR)
                                ? ri
                                : Math.min(maxR - 1, Math.max(0, (int) Math.round(wr.midFrac * maxR - 0.5)));
                            placed[targetR] = true;
                            float rowSum = 0f;
                            for (ParsedSlot s : wr.slots) rowSum += (s.weight > 0f ? s.weight : 1.0f);
                            if (rowSum <= 0f) rowSum = Math.max(1, wr.slots.size());
                            for (ParsedSlot s : wr.slots) {
                                ParsedSlot ns = new ParsedSlot();
                                ns.viewId = s.viewId;
                                ns.spacer = s.spacer;
                                ns.gone = s.gone;
                                float baseW = s.weight > 0f ? s.weight : 1.0f;
                                ns.weight = (baseW / rowSum) * ce.weight;
                                merged.get(targetR).add(ns);
                            }
                        }
                        // Preserve horizontal column alignment with a spacer slot for every row where this column has no key
                        for (int ri = 0; ri < maxR; ri++) {
                            if (!placed[ri]) {
                                ParsedSlot sp = new ParsedSlot();
                                sp.spacer = true;
                                sp.weight = ce.weight;
                                merged.get(ri).add(sp);
                            }
                        }
                    }
                    for (List<ParsedSlot> mr : merged) {
                        if (!mr.isEmpty()) outRows.add(mr);
                    }
                    return;
                }
            }
            List<ParsedSlot> flatRow = new ArrayList<>();
            collectFlatHorizontalItems(container.children, outRows, flatRow, km);
            if (!flatRow.isEmpty()) {
                outRows.add(flatRow);
            } else if (!container.gone && container.orientation == 0 && !container.children.isEmpty()) {
                ParsedSlot recovered = pickActiveGoneSlot(container.children, km, container.weight);
                if (recovered != null) {
                    outRows.add(Collections.singletonList(recovered));
                }
            }
            return;
        }

        for (LayoutNode ch : container.children) {
            if (!ch.gone) collectContainerRows(ch, outRows, km);
        }
    }

    private static ParsedSlot pickActiveGoneSlot(List<LayoutNode> children, KeyMappingDef km, float containerWeight) {
        int bestViewId = 0;
        int bestScore = -1;
        for (LayoutNode ch : children) {
            if (!ch.gone || ch.tag == null || !ch.tag.endsWith("SoftKeyView")) continue;
            if (!isSlotActive(km, ch.viewId)) continue;
            int score = 1;
            SoftKeyDef sk = GboardBridge.getMappingSoftKey(km, ch.viewId, 0L);
            if (hasNonEmptySoftKeyActions(sk)) {
                score += 4;
                int[] ico = GboardBridge.getSoftKeyIconIds(sk);
                if (ico != null && ico.length > 0 && ico[0] != 0) score += 2;
            }
            if (score > bestScore) {
                bestScore = score;
                bestViewId = ch.viewId;
            }
        }
        if (bestViewId == 0) return null;
        ParsedSlot ps = new ParsedSlot();
        ps.viewId = bestViewId;
        ps.weight = containerWeight > 0f ? containerWeight : 1.0f;
        return ps;
    }

    private static boolean isNonGenericSpaceLabel(String lbl) {
        if (lbl == null) return false;
        String t = lbl.trim();
        if (t.isEmpty()) return false;
        if ("space".equalsIgnoreCase(t) || "english".equalsIgnoreCase(t)) return false;
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) > 0x7F) return true;
        }
        return false;
    }

    private static List<WeightedColRow> buildWeightedColRows(
        LayoutNode node,
        List<List<ParsedSlot>> cRows,
        KeyMappingDef km
    ) {
        LayoutNode colV = node;
        while (colV != null && ("FrameLayout".equals(colV.tag) || "merge".equals(colV.tag))) {
            LayoutNode single = null;
            int count = 0;
            for (LayoutNode sc : colV.children) {
                if (sc.gone || "ImageView".equals(sc.tag)) continue;
                single = sc;
                count++;
            }
            colV = (count == 1) ? single : null;
        }
        if (colV == null || colV.orientation != 1) return null;
        float totH = 0f;
        for (LayoutNode sc : colV.children) {
            if (sc.gone) continue;
            totH += (sc.weight > 0f ? sc.weight : 1.0f);
        }
        if (totH <= 0f) return null;
        List<WeightedColRow> wRows = new ArrayList<>(cRows.size());
        float acc = 0f;
        int matched = 0;
        for (LayoutNode sc : colV.children) {
            if (sc.gone) continue;
            float vw = sc.weight > 0f ? sc.weight : 1.0f;
            List<List<ParsedSlot>> childRows = new ArrayList<>();
            collectContainerRows(sc, childRows, km);
            if (!childRows.isEmpty()) {
                float subH = vw / childRows.size();
                for (int si = 0; si < childRows.size(); si++) {
                    wRows.add(new WeightedColRow((acc + subH * (si + 0.5)) / totH, childRows.get(si)));
                    matched++;
                }
            }
            acc += vw;
        }
        return (matched == cRows.size()) ? wRows : null;
    }

    private static boolean isStructuralSpacerColumn(LayoutNode node) {
        if (node == null || node.gone) return false;
        if (node.weight >= 20.0f) return true;
        if (node.children == null || node.children.isEmpty()) return false;
        for (LayoutNode ch : node.children) {
            if (ch.gone) continue;
            if (!"ImageView".equals(ch.tag)) {
                return true;
            }
        }
        return false;
    }

    private static void collectFlatHorizontalItems(
        List<LayoutNode> nodes,
        List<List<ParsedSlot>> outRows,
        List<ParsedSlot> flatRow,
        KeyMappingDef km
    ) {
        boolean hasLargeSibling = false;
        for (LayoutNode n : nodes) {
            if (!n.gone && n.weight >= 20.0f) {
                hasLargeSibling = true;
                break;
            }
        }
        for (LayoutNode ch : nodes) {
            if (ch.gone) continue;
            String ctag = ch.tag != null ? ch.tag : "";
            if (ctag.endsWith("SoftKeyView")) {
                if (isSlotActive(km, ch.viewId)) {
                    ParsedSlot ps = new ParsedSlot();
                    ps.viewId = ch.viewId;
                    ps.weight = ch.weight > 0f ? ch.weight : 1.0f;
                    flatRow.add(ps);
                }
            } else if ("Space".equals(ctag) || "android.widget.Space".equals(ctag)) {
                if (ch.weight > 0f) {
                    ParsedSlot ps = new ParsedSlot();
                    ps.spacer = true;
                    ps.weight = ch.weight;
                    flatRow.add(ps);
                }
            } else if (ch.orientation == 1) {
                collectContainerRows(ch, outRows, km);
            } else if (!ch.children.isEmpty()) {
                List<ParsedSlot> subRow = new ArrayList<>();
                collectFlatHorizontalItems(ch.children, outRows, subRow, km);
                if (!subRow.isEmpty()) {
                    if (ch.weight > 0f && (ch.weight >= 20.0f || Math.abs(ch.weight - 1.0f) > 0.01f || hasLargeSibling)) {
                        float subSum = 0f;
                        for (ParsedSlot s : subRow) subSum += (s.weight > 0f ? s.weight : 1.0f);
                        if (subSum > 0f) {
                            for (ParsedSlot s : subRow) {
                                float bw = s.weight > 0f ? s.weight : 1.0f;
                                s.weight = (bw / subSum) * ch.weight;
                            }
                        }
                    }
                    flatRow.addAll(subRow);
                }
            }
        }
    }

    private static boolean isLinearRowContainer(String tag) {
        if (tag == null) return false;
        return "LinearLayout".equals(tag) || tag.endsWith("LinearLayout") || tag.contains("ExpandedChild");
    }

    private static boolean isVisibilityGone(XmlPullParser xrp, StyleMeta st) {
        String vis = xrp.getAttributeValue(ANDROID_NS, "visibility");
        if (vis == null) vis = xrp.getAttributeValue(null, "visibility");
        if (vis != null) {
            return "gone".equalsIgnoreCase(vis) || "2".equals(vis) || "8".equals(vis);
        }
        return st != null && st.visibility == View.GONE;
    }

    private static int getAttrResId(XmlPullParser xrp, String ns, String name, int defVal) {
        if (xrp instanceof XmlResourceParser) {
            return ((XmlResourceParser) xrp).getAttributeResourceValue(ns, name, defVal);
        }
        return defVal;
    }

    private static float getAttrFloat(XmlPullParser xrp, String ns, String name, float defVal) {
        if (xrp instanceof XmlResourceParser) {
            return ((XmlResourceParser) xrp).getAttributeFloatValue(ns, name, defVal);
        }
        String s = xrp.getAttributeValue(ns, name);
        if (s == null && ns != null) s = xrp.getAttributeValue(null, name);
        if (s != null) {
            try { return Float.parseFloat(s.trim()); } catch (Throwable ignored) {}
        }
        return defVal;
    }

    private static KeySpec convertSlotToKeySpec(
        KeyMappingDef km,
        ParsedSlot slot,
        float weightUnit,
        long shiftBit,
        long capsBit,
        long capsLockBit,
        long altBit,
        Map<Integer, String> codeToSpecial,
        DynLayoutMeta dynMeta,
        StudioThemeTokens tokens
    ) {
        double normalizedW = slot.weight / (weightUnit > 0f ? weightUnit : 1.0f);
        double roundedW = Math.round(normalizedW * 100.0) / 100.0;

        if (slot.spacer) {
            if (slot.gone) return null;
            KeySpec sp = new KeySpec();
            sp.spacer = true;
            if (Math.abs(roundedW - 1.0) > 0.01) sp.weight = roundedW;
            return sp;
        }

        SoftKeyDef baseSk = GboardBridge.getMappingSoftKey(km, slot.viewId, 0L);
        ActionDef[] acts = baseSk != null ? GboardBridge.getSoftKeyActions(baseSk) : null;
        if (baseSk == null || acts == null || acts.length == 0) {
            baseSk = findPromotedStateSoftKey(km, slot.viewId);
            acts = baseSk != null ? GboardBridge.getSoftKeyActions(baseSk) : null;
        }
        if (baseSk == null || acts == null || acts.length == 0) {
            return null;
        }

        KeySpec key = new KeySpec();
        if (Math.abs(roundedW - 1.0) > 0.01) key.weight = roundedW;

        ActionDef pressAct = findAction(acts, "PRESS");
        ActionDef lpAct = findAction(acts, "LONG_PRESS");

        int pressKc = 0;
        String pressData = null;
        if (pressAct != null) {
            int[] kcs = GboardBridge.getActionKeyCodes(pressAct);
            String[] datas = GboardBridge.getActionDataStrings(pressAct);
            if (kcs != null && kcs.length > 0) pressKc = kcs[0];
            if (datas != null && datas.length > 0) pressData = datas[0];
        }

        // Detect special key
        String detectedSpecial = detectSpecial(pressKc, pressData, codeToSpecial);
        if (detectedSpecial != null) {
            key.special = detectedSpecial;
            StudioLayoutModel.SpecialConfig sc = StudioLayoutModel.SPECIAL_CONFIGS.get(detectedSpecial);
            if (sc != null && key.weight != null && Math.abs(key.weight - sc.defaultWeight) < 0.05) {
                key.weight = null;
            }
            if (pressData != null && !pressData.isEmpty() && (sc == null || !pressData.equals(sc.data))) {
                key.data = pressData;
            }
            String[] lbls = GboardBridge.getSoftKeyLabels(baseSk);
            if (lbls != null && lbls.length > 0 && lbls[0] != null && !lbls[0].isEmpty()
                && (sc == null || !lbls[0].equals(sc.label))
                && (!"SPACE".equals(detectedSpecial) || isNonGenericSpaceLabel(lbls[0]))) {
                key.label = lbls[0];
            }
            if (("EMOJI".equals(detectedSpecial) || "SPACE".equals(detectedSpecial))
                && (key.label == null || key.label.isEmpty())) {
                int[] spIcons = GboardBridge.getSoftKeyIconIds(baseSk);
                if (spIcons != null && spIcons.length > 0 && spIcons[0] != 0) {
                    key.icon = "@0x" + Integer.toHexString(spIcons[0]);
                }
            }
            extractGesturesInto(key, acts, sc != null, tokens);
            if (!GboardBridge.getSoftKeyMultiTouch(baseSk)) {
                key.multiTouch = Boolean.FALSE;
            }
            return key;
        }

        // Regular char/symbol/action key
        String[] visLbls = GboardBridge.getSoftKeyLabels(baseSk);
        String visLbl = (visLbls != null && visLbls.length > 0 && visLbls[0] != null) ? visLbls[0] : "";
        String rawChVal = (pressData != null && !pressData.isEmpty()) ? pressData : visLbl;

        // Icon-only command keys (e.g. Japanese 12-key SWITCH_KEYBOARD data="alphabet" icon from SoftKeyDef or runtime tokens)
        // must preserve their icon and action data instead of rendering raw action data as overflowing label text.
        boolean isCommandKc = pressKc != 0 && pressKc != -10009 && pressKc != -10043;
        if (visLbl.isEmpty() && (isCommandKc || rawChVal.isEmpty() || rawChVal.length() > 3)) {
            int[] cmdIcons = GboardBridge.getSoftKeyIconIds(baseSk);
            int cmdIconId = (cmdIcons != null && cmdIcons.length > 0) ? cmdIcons[0] : 0;
            if (cmdIconId == 0 && isCommandKc && "alphabet".equals(pressData)
                && tokens != null && tokens.jaAlphabetIconId != 0) {
                cmdIconId = tokens.jaAlphabetIconId;
            }
            if (cmdIconId != 0) {
                key.charVal = "";
                key.label = null;
                key.icon = "@0x" + Integer.toHexString(cmdIconId);
                if (pressData != null && !pressData.isEmpty()) {
                    key.data = pressData;
                }
                if (pressKc != 0) {
                    String kcName = GboardBridge.keyCodeName(pressKc);
                    if (kcName != null && !kcName.isEmpty() && !"KEYCODE_UNKNOWN".equals(kcName)) {
                        key.keycode = kcName;
                    }
                }
                extractGesturesInto(key, acts, false, tokens);
                String ssCmd = GboardBridge.getSoftKeySlideSensitivity(baseSk);
                if (ssCmd != null && !ssCmd.isEmpty() && !"NO_SLIDE".equals(ssCmd) && !"NORMAL".equals(ssCmd) && !"SLIDE_NORMAL".equals(ssCmd)) {
                    key.slideSensitivity = ssCmd;
                }
                if (!GboardBridge.getSoftKeyMultiTouch(baseSk)) {
                    key.multiTouch = Boolean.FALSE;
                }
                return key;
            }
        }

        String[] resolved = resolveDynamicToken(rawChVal, visLbl, dynMeta);
        String chVal = resolved[0];
        String puaTrig = resolved[1];

        key.charVal = formatImportedChar(chVal, visLbl);
        if (puaTrig != null && !puaTrig.isEmpty()) {
            key.dynamicTrigger = puaTrig;
            key.dynamicHighlight = Boolean.TRUE;
            String puaLbl = (dynMeta != null) ? dynMeta.puaLabels.get(puaTrig) : null;
            if (!visLbl.isEmpty() && !hasPua(visLbl) && !visLbl.equals(key.charVal)) {
                key.label = visLbl;
            } else if (puaLbl != null && !puaLbl.isEmpty() && !puaLbl.equals(key.charVal)) {
                key.label = puaLbl;
            }
            if (dynMeta != null) {
                Map<String, String> smp = dynMeta.puaSamples.get(puaTrig);
                if (smp != null && !smp.isEmpty()) {
                    key.dynamicSamples.putAll(smp);
                }
            }
        } else if (!visLbl.isEmpty() && !visLbl.equals(chVal) && !hasPua(chVal)) {
            if (!StudioTextUtils.isPureCombiningDiacritic(chVal)) {
                key.label = visLbl;
            }
        }
        if (key.dynamicSamples.isEmpty() && dynMeta != null && !key.charVal.isEmpty()) {
            Map<String, String> kSmp = dynMeta.keySamples.get(key.charVal);
            if (kSmp != null && !kSmp.isEmpty()) {
                key.dynamicSamples.putAll(kSmp);
                key.dynamicHighlight = Boolean.TRUE;
            }
        }
        String[] defAct = StudioTextUtils.resolveCharAction(chVal);
        if (pressKc != 0) {
            if (pressKc == -10043) {
                if (!"ALPHABET".equals(defAct[0])) {
                    key.keycode = "ALPHABET";
                }
            } else if (pressKc == -10009) {
                if (!"PLAIN_TEXT".equals(defAct[0])) {
                    key.keycode = "PLAIN_TEXT";
                }
            } else {
                String kcName = GboardBridge.keyCodeName(pressKc);
                if (kcName != null && !kcName.isEmpty() && !"KEYCODE_UNKNOWN".equals(kcName)) {
                    key.keycode = kcName;
                }
            }
        }
        if (pressAct != null) {
            String[] intents = GboardBridge.getActionIntentions(pressAct);
            if (intents != null && intents.length > 0 && intents[0] != null && !intents[0].isEmpty()) {
                String effKc = key.keycode != null ? key.keycode : defAct[0];
                String natIntent = ("ALPHABET".equalsIgnoreCase(effKc) || "DEAD_KEY".equalsIgnoreCase(effKc))
                    ? "DECODE"
                    : (key.keycode != null && !key.keycode.isEmpty() ? "COMMIT" : defAct[1]);
                boolean keepPlainCommit = "PLAIN_TEXT".equalsIgnoreCase(key.keycode) && "COMMIT".equalsIgnoreCase(intents[0]);
                if (!intents[0].equals(natIntent) || keepPlainCommit) {
                    key.intention = intents[0];
                }
            }
        }
        if (key.charVal.isEmpty() && (key.label == null || key.label.isEmpty())) {
            int[] iconIds = GboardBridge.getSoftKeyIconIds(baseSk);
            if (iconIds != null && iconIds.length > 0 && iconIds[0] != 0) {
                key.icon = "@0x" + Integer.toHexString(iconIds[0]);
            }
        }

        if (lpAct != null) {
            String[] lpData = GboardBridge.getActionDataStrings(lpAct);
            String[] lpLbls = GboardBridge.getActionPopupLabels(lpAct);
            int[] lpKcs = GboardBridge.getActionKeyCodes(lpAct);
            String[] lpIntents = GboardBridge.getActionIntentions(lpAct);
            if (hasNonEmptyString(lpData)) {
                boolean hasCustomLbl = false;
                List<String> cleanPopLbls = new ArrayList<>();
                for (int i = 0; i < lpData.length; i++) {
                    String d = lpData[i] != null ? lpData[i] : "";
                    String l = (lpLbls != null && i < lpLbls.length && lpLbls[i] != null) ? lpLbls[i] : d;
                    String[] popRes = resolveDynamicToken(d, l, dynMeta);
                    String formatted = formatImportedChar(popRes[0], l);
                    key.popup.add(formatted);
                    if (!l.isEmpty() && !hasPua(l) && !l.equals(popRes[0]) && !StudioTextUtils.isPureCombiningDiacritic(popRes[0])) {
                        hasCustomLbl = true;
                    }
                    cleanPopLbls.add(!hasPua(l) ? l : formatted);
                }
                if (hasCustomLbl) key.popupLabels = cleanPopLbls;
                if (lpKcs != null && lpKcs.length > 0 && lpKcs[0] != -10009 && lpKcs[0] != 0) {
                    String pkName = GboardBridge.keyCodeName(lpKcs[0]);
                    if (pkName != null && !pkName.isEmpty()) key.popupKeycode = pkName;
                }
                if (lpIntents != null && lpIntents.length > 0) {
                    String effPopKc = (key.popupKeycode != null && !key.popupKeycode.isEmpty()) ? key.popupKeycode : "PLAIN_TEXT";
                    String defPopIntent = ("ALPHABET".equalsIgnoreCase(effPopKc)
                        || "DEAD_KEY".equalsIgnoreCase(effPopKc)
                        || "ALPHABET_LONG_PRESS".equalsIgnoreCase(effPopKc)) ? "DECODE" : "COMMIT";
                    List<String> cleanIntents = new ArrayList<>();
                    boolean hasNonDef = false;
                    boolean allSame = true;
                    String firstInt = null;
                    for (int i = 0; i < lpIntents.length; i++) {
                        String it = (lpIntents[i] != null && !lpIntents[i].isEmpty())
                            ? StudioTextUtils.normalizeIntentionToken(lpIntents[i]) : defPopIntent;
                        cleanIntents.add(it);
                        if (firstInt == null) firstInt = it;
                        else if (!firstInt.equals(it)) allSame = false;
                        if (!it.equals(defPopIntent)) hasNonDef = true;
                    }
                    if (hasNonDef && firstInt != null) {
                        key.popupIntention = allSame ? (Object) firstInt : cleanIntents;
                    }
                }
            } else if (lpKcs != null && lpKcs.length > 0 && lpKcs[0] != 0) {
                String gKc = GboardBridge.keyCodeName(lpKcs[0]);
                if (gKc != null && !gKc.isEmpty()) {
                    key.gestures.put("long_press", gKc);
                    String lpInt0 = (lpIntents != null && lpIntents.length > 0 && lpIntents[0] != null) ? lpIntents[0] : "";
                    String lpLbl0 = (lpLbls != null && lpLbls.length > 0 && lpLbls[0] != null) ? lpLbls[0] : "";
                    int lpPopLay = GboardBridge.getActionPopupLayoutId(lpAct);
                    String popLayRef = (lpPopLay != 0 && tokens != null
                        && lpPopLay != tokens.flickPopupLabelLayoutId
                        && lpPopLay != tokens.flickPopupSlideUpLayoutId
                        && lpPopLay != tokens.rectPopupLayoutId) ? ("@0x" + Integer.toHexString(lpPopLay)) : null;
                    boolean preservePlain = "PLAIN_TEXT".equalsIgnoreCase(gKc) && "COMMIT".equalsIgnoreCase(lpInt0);
                    boolean keepInt = !lpInt0.isEmpty() && (!"COMMIT".equalsIgnoreCase(lpInt0) || preservePlain);
                    if (keepInt || !lpLbl0.isEmpty() || popLayRef != null) {
                        key.gestureMeta.put("long_press", new GestureMeta(
                            gKc,
                            keepInt ? lpInt0 : null,
                            !lpLbl0.isEmpty() ? lpLbl0 : null,
                            popLayRef
                        ));
                    }
                }
            }
        }
        extractGesturesInto(key, acts, false, tokens);

        String ss = GboardBridge.getSoftKeySlideSensitivity(baseSk);
        if (ss != null && !ss.isEmpty() && !"NO_SLIDE".equals(ss) && !"NORMAL".equals(ss) && !"SLIDE_NORMAL".equals(ss)) {
            key.slideSensitivity = ss;
        }
        String pt = GboardBridge.getSoftKeyPopupTiming(baseSk);
        if ("ON_TOUCH".equals(pt) && lpAct == null) {
            key.popupTiming = "ON_TOUCH";
        }
        if (!GboardBridge.getSoftKeyMultiTouch(baseSk)) {
            key.multiTouch = Boolean.FALSE;
        }
        if (pressAct != null && tokens != null && GboardBridge.getActionPopupLayoutId(pressAct) == tokens.flickPopupCrossLayoutId) {
            key.flickPopup = true;
            String[] pressLbls = GboardBridge.getActionPopupLabels(pressAct);
            if (pressLbls != null && pressLbls.length > 0 && pressLbls[0] != null && !pressLbls[0].isEmpty()) {
                String[] parts = pressLbls[0].split(" ", -1);
                String defCenter = key.label != null ? key.label : key.charVal;
                if (parts.length > 0 && !parts[0].isEmpty() && !parts[0].equals(defCenter)) {
                    key.flickCenterLabel = parts[0];
                }
                String[] dirProps = {null, "slide_left", "slide_up", "slide_right", "slide_down"};
                for (int di = 1; di <= 4 && di < parts.length; di++) {
                    String dp = dirProps[di];
                    if (dp != null && !parts[di].isEmpty() && key.gestures.containsKey(dp)) {
                        GestureMeta gm = key.gestureMeta.get(dp);
                        if (gm == null) {
                            gm = new GestureMeta();
                            key.gestureMeta.put(dp, gm);
                        }
                        if (gm.label == null || gm.label.isEmpty()) {
                            gm.label = parts[di];
                        }
                    }
                }
            }
        }

        // SHIFT layer
        SoftKeyDef shiftSk = shiftBit != 0L ? GboardBridge.getMappingSoftKey(km, slot.viewId, shiftBit) : null;
        if (shiftSk == null && capsBit != 0L) {
            shiftSk = GboardBridge.getMappingSoftKey(km, slot.viewId, capsBit);
        }
        if (shiftSk != null && shiftSk != baseSk) {
            applyShiftedImport(key, shiftSk, baseSk, false, dynMeta);
        }

        // CAPS layer if distinct from SHIFT
        SoftKeyDef capsSk = (capsBit != 0L) ? GboardBridge.getMappingSoftKey(km, slot.viewId, capsBit) : null;
        if (capsSk == null && capsLockBit != 0L) {
            capsSk = GboardBridge.getMappingSoftKey(km, slot.viewId, capsLockBit);
        }
        if (capsSk != null && capsSk != shiftSk && capsSk != baseSk) {
            applyShiftedImport(key, capsSk, shiftSk != null ? shiftSk : baseSk, true, dynMeta);
        }

        // ALT layer
        SoftKeyDef altSk = altBit != 0L ? GboardBridge.getMappingSoftKey(km, slot.viewId, altBit) : null;
        if (altSk != null && altSk != baseSk) {
            ActionDef altPress = findAction(GboardBridge.getSoftKeyActions(altSk), "PRESS");
            if (altPress != null) {
                String[] ad = GboardBridge.getActionDataStrings(altPress);
                if (ad != null && ad.length > 0 && ad[0] != null && !ad[0].isEmpty()) {
                    String[] altLbls = GboardBridge.getSoftKeyLabels(altSk);
                    String aVis = (altLbls != null && altLbls.length > 0 && altLbls[0] != null) ? altLbls[0] : "";
                    key.altChar = resolveDynamicToken(ad[0], aVis, dynMeta)[0];
                }
            }
        }

        // Preserve any extra custom mapping states (e.g. SUB_CATEGORY_2, LOCK_KEYBOARD, SHIFT+ALT)
        long[] allStates = GboardBridge.getMappingEntryStates(km, slot.viewId);
        if (allStates != null) {
            for (long st : allStates) {
                if (st == 0L || st == shiftBit || st == capsBit || st == capsLockBit || st == altBit) continue;
                SoftKeyDef stSk = GboardBridge.getMappingSoftKey(km, slot.viewId, st);
                if (stSk == null || stSk == baseSk) continue;
                String stName = GboardBridge.formatKeyboardState(st);
                if (stName == null || stName.trim().isEmpty()) continue;
                StateLayerSpec stLayer = convertExtraStateLayer(stSk, dynMeta);
                if (stLayer != null) {
                    key.states.put(stName.trim(), stLayer);
                }
            }
        }

        return key;
    }

    private static StateLayerSpec convertExtraStateLayer(SoftKeyDef sk, DynLayoutMeta dynMeta) {
        ActionDef[] acts = GboardBridge.getSoftKeyActions(sk);
        ActionDef pressAct = findAction(acts, "PRESS");
        ActionDef lpAct = findAction(acts, "LONG_PRESS");
        String[] visLbls = GboardBridge.getSoftKeyLabels(sk);
        String visLbl = (visLbls != null && visLbls.length > 0 && visLbls[0] != null) ? visLbls[0] : "";

        StateLayerSpec st = new StateLayerSpec();
        if (pressAct != null) {
            String[] datas = GboardBridge.getActionDataStrings(pressAct);
            int[] kcs = GboardBridge.getActionKeyCodes(pressAct);
            String[] intents = GboardBridge.getActionIntentions(pressAct);
            if (datas != null && datas.length > 0 && datas[0] != null && !datas[0].isEmpty()) {
                String[] res = resolveDynamicToken(datas[0], visLbl, dynMeta);
                st.charVal = formatImportedChar(res[0], visLbl);
            }
            if (kcs != null && kcs.length > 0 && kcs[0] != 0 && kcs[0] != -10043 && kcs[0] != -10009) {
                String kc = GboardBridge.keyCodeName(kcs[0]);
                if (kc != null && !kc.isEmpty()) st.keycode = kc;
            }
            if (intents != null && intents.length > 0 && intents[0] != null && !intents[0].isEmpty()) {
                st.intention = intents[0];
            }
        }
        if (!visLbl.isEmpty() && !hasPua(visLbl) && !visLbl.equals(st.charVal)) {
            st.label = visLbl;
        }
        if (lpAct != null) {
            String[] lpData = GboardBridge.getActionDataStrings(lpAct);
            String[] lpLbls = GboardBridge.getActionPopupLabels(lpAct);
            if (lpData != null && lpData.length > 0) {
                List<String> pops = new ArrayList<>();
                List<String> pLbls = new ArrayList<>();
                boolean hasLbl = false;
                for (int i = 0; i < lpData.length; i++) {
                    String d = lpData[i] != null ? lpData[i] : "";
                    String l = (lpLbls != null && i < lpLbls.length && lpLbls[i] != null) ? lpLbls[i] : d;
                    String[] pr = resolveDynamicToken(d, l, dynMeta);
                    pops.add(formatImportedChar(pr[0], l));
                    String cl = !hasPua(l) ? l : pr[0];
                    if (!cl.isEmpty() && !cl.equals(pr[0])) hasLbl = true;
                    pLbls.add(cl);
                }
                st.popup = pops;
                if (hasLbl) st.popupLabels = pLbls;
            }
        }
        if (st.charVal == null && st.label == null && st.keycode == null && st.popup == null) {
            return null;
        }
        return st;
    }

    private static void promoteSubCategoryStatesToAltPages(LayoutSpec spec) {
        if (spec == null || spec.rows == null || spec.rows.isEmpty()) return;
        Set<String> subPages = new LinkedHashSet<>();
        for (List<KeySpec> row : spec.rows) {
            for (KeySpec k : row) {
                if (k.states == null) continue;
                for (String stName : k.states.keySet()) {
                    if (stName.startsWith("SUB_CATEGORY_")) {
                        subPages.add(stName);
                    }
                }
            }
        }
        if (subPages.isEmpty()) return;
        for (String pageName : subPages) {
            List<List<KeySpec>> pageRows = new ArrayList<>();
            for (List<KeySpec> row : spec.rows) {
                List<KeySpec> pRow = new ArrayList<>();
                for (KeySpec k : row) {
                    KeySpec pk = k.copy();
                    StateLayerSpec st = pk.states != null ? pk.states.get(pageName) : null;
                    if (st != null) {
                        if (st.charVal != null) {
                            pk.charVal = st.charVal;
                            pk.special = null;
                            pk.icon = null;
                            pk.data = null;
                            pk.shiftChar = null;
                            pk.shiftLabel = null;
                            pk.shiftKeycode = null;
                            pk.shiftIntention = null;
                            pk.shiftPopup = null;
                            pk.shiftPopupLabels = null;
                            pk.capsChar = null;
                            pk.capsLabel = null;
                            pk.capsKeycode = null;
                            pk.capsIntention = null;
                            pk.capsPopup = null;
                            pk.capsPopupLabels = null;
                            pk.label = st.label;
                            pk.popup = st.popup != null ? new ArrayList<>(st.popup) : new ArrayList<String>();
                            pk.popupLabels = st.popupLabels != null ? new ArrayList<>(st.popupLabels) : null;
                            pk.popupKeycode = st.popupKeycode;
                            pk.popupIntention = st.popupIntention;
                        } else {
                            if (st.label != null) pk.label = st.label;
                            if (st.popup != null) {
                                pk.popup = new ArrayList<>(st.popup);
                                pk.popupLabels = st.popupLabels != null ? new ArrayList<>(st.popupLabels) : null;
                                pk.popupKeycode = st.popupKeycode;
                                pk.popupIntention = st.popupIntention;
                            }
                        }
                        if (st.keycode != null) pk.keycode = st.keycode;
                        if (st.intention != null) pk.intention = st.intention;
                    }
                    if (pk.states != null) {
                        for (String sp : subPages) pk.states.remove(sp);
                    }
                    pRow.add(pk);
                }
                pageRows.add(pRow);
            }
            spec.altPages.put(pageName, pageRows);
        }
        for (List<KeySpec> row : spec.rows) {
            for (KeySpec k : row) {
                if (k.states != null) {
                    for (String sp : subPages) k.states.remove(sp);
                }
            }
        }
    }

    private static void applyShiftedImport(KeySpec key, SoftKeyDef layerSk, SoftKeyDef compareSk, boolean isCaps, DynLayoutMeta dynMeta) {
        ActionDef[] acts = GboardBridge.getSoftKeyActions(layerSk);
        ActionDef pressAct = findAction(acts, "PRESS");
        ActionDef lpAct = findAction(acts, "LONG_PRESS");
        String[] visLbls = GboardBridge.getSoftKeyLabels(layerSk);
        String visLbl = (visLbls != null && visLbls.length > 0 && visLbls[0] != null) ? visLbls[0] : "";
        String pressCh = null;
        if (pressAct != null) {
            String[] datas = GboardBridge.getActionDataStrings(pressAct);
            if (datas != null && datas.length > 0) pressCh = datas[0];
        }
        String rawLayer = pressCh != null ? pressCh : visLbl;
        String[] lRes = resolveDynamicToken(rawLayer, visLbl, dynMeta);
        String layerChar = formatImportedChar(lRes[0], visLbl);
        String autoUpper = StudioTextUtils.isAllLetters(key.charVal) ? StudioTextUtils.smartUpper(key.charVal) : null;

        if (!layerChar.isEmpty()) {
            if (!isCaps && !layerChar.equals(key.charVal) && (autoUpper == null || !autoUpper.equals(layerChar))) {
                key.shiftChar = layerChar;
            } else if (isCaps && !layerChar.equals(key.shiftChar != null ? key.shiftChar : (autoUpper != null ? autoUpper : key.charVal))) {
                key.capsChar = layerChar;
            }
        }
        if (!isCaps) {
            String compareLbl = (key.shiftChar != null && !key.shiftChar.isEmpty()) ? key.shiftChar
                : (autoUpper != null ? autoUpper : key.charVal);
            if (!visLbl.isEmpty() && !hasPua(visLbl) && !visLbl.equals(compareLbl) && !StudioTextUtils.isPureCombiningDiacritic(layerChar)) {
                key.shiftLabel = visLbl;
            }
            if (pressAct != null) {
                int[] kcs = GboardBridge.getActionKeyCodes(pressAct);
                String[] intents = GboardBridge.getActionIntentions(pressAct);
                int skc = (kcs != null && kcs.length > 0) ? kcs[0] : 0;
                String sInt = (intents != null && intents.length > 0 && intents[0] != null) ? intents[0] : "";
                String sKcName = skc == -10043 ? "ALPHABET" : (skc == -10009 ? "PLAIN_TEXT" : (skc != 0 ? GboardBridge.keyCodeName(skc) : ""));
                String targetChar = !layerChar.isEmpty() ? layerChar : key.charVal;
                String[] nat = StudioTextUtils.resolveCharAction(targetChar);
                String baseEffKc = (key.keycode != null && !key.keycode.isEmpty()) ? key.keycode : StudioTextUtils.resolveCharAction(key.charVal)[0];
                if (sKcName != null && !sKcName.isEmpty() && !"KEYCODE_UNKNOWN".equals(sKcName)
                    && !sKcName.equals(baseEffKc) && !sKcName.equals(nat[0])) {
                    key.shiftKeycode = sKcName;
                }
                String effShiftKc = key.shiftKeycode != null ? key.shiftKeycode : baseEffKc;
                String natShiftInt = ("ALPHABET".equalsIgnoreCase(effShiftKc) || "DEAD_KEY".equalsIgnoreCase(effShiftKc)) ? "DECODE" : "COMMIT";
                boolean keepShiftPlainCommit = "PLAIN_TEXT".equalsIgnoreCase(effShiftKc) && "COMMIT".equalsIgnoreCase(sInt)
                    && (key.shiftKeycode != null || !"PLAIN_TEXT".equals(nat[0]));
                if (!sInt.isEmpty() && (!sInt.equals(natShiftInt) || keepShiftPlainCommit)) {
                    if (key.shiftKeycode == null && "PLAIN_TEXT".equals(sKcName)) {
                        key.shiftKeycode = "PLAIN_TEXT";
                    }
                    key.shiftIntention = sInt;
                }
            }
        } else {
            String compareLbl = !layerChar.isEmpty() ? layerChar : (key.shiftChar != null ? key.shiftChar : key.charVal);
            if (!visLbl.isEmpty() && !hasPua(visLbl) && !visLbl.equals(compareLbl) && !StudioTextUtils.isPureCombiningDiacritic(layerChar)) {
                key.capsLabel = visLbl;
            }
            if (pressAct != null) {
                int[] kcs = GboardBridge.getActionKeyCodes(pressAct);
                String[] intents = GboardBridge.getActionIntentions(pressAct);
                int ckc = (kcs != null && kcs.length > 0) ? kcs[0] : 0;
                String cInt = (intents != null && intents.length > 0 && intents[0] != null) ? intents[0] : "";
                String cKcName = ckc == -10043 ? "ALPHABET" : (ckc == -10009 ? "PLAIN_TEXT" : (ckc != 0 ? GboardBridge.keyCodeName(ckc) : ""));
                String refKc = key.shiftKeycode != null ? key.shiftKeycode : (key.keycode != null ? key.keycode : StudioTextUtils.resolveCharAction(key.charVal)[0]);
                if (cKcName != null && !cKcName.isEmpty() && !"KEYCODE_UNKNOWN".equals(cKcName) && !cKcName.equals(refKc)) {
                    key.capsKeycode = cKcName;
                }
                String effCapsKc = key.capsKeycode != null ? key.capsKeycode : refKc;
                String natCapsInt = ("ALPHABET".equalsIgnoreCase(effCapsKc) || "DEAD_KEY".equalsIgnoreCase(effCapsKc)) ? "DECODE" : "COMMIT";
                String capsTargetChar = !layerChar.isEmpty() ? layerChar : key.charVal;
                String capsNatKc = StudioTextUtils.resolveCharAction(capsTargetChar)[0];
                boolean keepCapsPlainCommit = "PLAIN_TEXT".equalsIgnoreCase(effCapsKc) && "COMMIT".equalsIgnoreCase(cInt)
                    && (key.capsKeycode != null || !"PLAIN_TEXT".equals(capsNatKc));
                if (!cInt.isEmpty() && (!cInt.equals(natCapsInt) || keepCapsPlainCommit)) {
                    if (key.capsKeycode == null && "PLAIN_TEXT".equals(cKcName)) {
                        key.capsKeycode = "PLAIN_TEXT";
                    }
                    key.capsIntention = cInt;
                }
            }
        }
        if (lpAct != null) {
            String[] lpData = GboardBridge.getActionDataStrings(lpAct);
            String[] lpLbls = GboardBridge.getActionPopupLabels(lpAct);
            if (lpData != null && lpData.length > 0) {
                List<String> list = new ArrayList<>();
                List<String> lblList = new ArrayList<>();
                boolean hasCustLbl = false;
                for (int i = 0; i < lpData.length; i++) {
                    String s = lpData[i] != null ? lpData[i] : "";
                    String l = (lpLbls != null && i < lpLbls.length && lpLbls[i] != null) ? lpLbls[i] : s;
                    String[] pr = resolveDynamicToken(s, l, dynMeta);
                    String fmt = formatImportedChar(pr[0], l);
                    list.add(fmt);
                    String cl = !hasPua(l) ? l : fmt;
                    if (!cl.isEmpty() && !cl.equals(fmt)) hasCustLbl = true;
                    lblList.add(cl);
                }
                List<String> expectedUpper = StudioTextUtils.uppercasePopupItems(key.popup);
                if (!isCaps && !list.equals(key.popup) && !list.equals(expectedUpper)) {
                    key.shiftPopup = list;
                    if (hasCustLbl) key.shiftPopupLabels = lblList;
                } else if (isCaps && !list.equals(key.shiftPopup != null ? key.shiftPopup : expectedUpper)) {
                    key.capsPopup = list;
                    if (hasCustLbl) key.capsPopupLabels = lblList;
                }
            }
        }
    }

    private static void extractGesturesInto(KeySpec key, ActionDef[] acts, boolean isSpecial, StudioThemeTokens tokens) {
        if (acts == null) return;
        for (ActionDef a : acts) {
            String at = GboardBridge.getActionTypeName(a);
            if ("PRESS".equals(at) || "LONG_PRESS".equals(at)) continue;
            if (isSpecial && ("DOWN".equals(at) || "UP".equals(at))) continue;
            String prop = at.toLowerCase(Locale.ROOT);
            String[] datas = GboardBridge.getActionDataStrings(a);
            String[] lbls = GboardBridge.getActionPopupLabels(a);
            String[] intents = GboardBridge.getActionIntentions(a);
            int[] kcs = GboardBridge.getActionKeyCodes(a);
            int popLayId = GboardBridge.getActionPopupLayoutId(a);

            String data0 = (datas != null && datas.length > 0 && datas[0] != null) ? datas[0] : "";
            String lbl0 = (lbls != null && lbls.length > 0 && lbls[0] != null) ? lbls[0] : "";
            String intent0 = (intents != null && intents.length > 0 && intents[0] != null) ? intents[0] : "";
            int kc0 = (kcs != null && kcs.length > 0) ? kcs[0] : 0;

            if (!data0.isEmpty()) {
                key.gestures.put(prop, data0);
            } else if (kc0 != 0) {
                String kcName = GboardBridge.keyCodeName(kc0);
                if (kcName != null && !kcName.isEmpty()) key.gestures.put(prop, kcName);
            }

            String gKcName = null;
            if (kc0 == -10043) {
                if (!data0.isEmpty() && !"ALPHABET".equals(StudioTextUtils.resolveCharAction(data0)[0])) {
                    gKcName = "ALPHABET";
                }
            } else if (kc0 == -10009) {
                if (!data0.isEmpty() && !"PLAIN_TEXT".equals(StudioTextUtils.resolveCharAction(data0)[0])) {
                    gKcName = "PLAIN_TEXT";
                } else if (data0.isEmpty() && !lbl0.isEmpty()) {
                    gKcName = "PLAIN_TEXT";
                }
            } else if (kc0 != 0) {
                gKcName = GboardBridge.keyCodeName(kc0);
            }
            String popLayRef = null;
            if (popLayId != 0 && tokens != null
                && popLayId != tokens.flickPopupLabelLayoutId
                && popLayId != tokens.flickPopupSlideUpLayoutId
                && popLayId != tokens.rectPopupLayoutId) {
                popLayRef = "@0x" + Integer.toHexString(popLayId);
            }
            boolean preservePlainCommit = "PLAIN_TEXT".equalsIgnoreCase(gKcName) && "COMMIT".equalsIgnoreCase(intent0);
            boolean hasNonDefaultIntent = !intent0.isEmpty() && (!"COMMIT".equalsIgnoreCase(intent0) || preservePlainCommit);
            boolean hasDistinctLabel = !lbl0.isEmpty() && !lbl0.equals(data0);
            if ((gKcName != null && !gKcName.isEmpty()) || hasNonDefaultIntent || hasDistinctLabel || popLayRef != null) {
                GestureMeta gm = new GestureMeta(
                    gKcName,
                    hasNonDefaultIntent ? intent0 : null,
                    !lbl0.isEmpty() ? lbl0 : null,
                    popLayRef
                );
                if (!gm.isEmpty()) {
                    key.gestureMeta.put(prop, gm);
                    if (!key.gestures.containsKey(prop)) {
                        if (!lbl0.isEmpty()) key.gestures.put(prop, lbl0);
                        else if (gKcName != null && !gKcName.isEmpty()) key.gestures.put(prop, gKcName);
                    }
                }
            }
        }
    }

    private static boolean hasNonEmptyString(String[] arr) {
        if (arr == null) return false;
        for (String s : arr) {
            if (s != null && !s.isEmpty()) return true;
        }
        return false;
    }

    private static ActionDef findAction(ActionDef[] acts, String typeName) {
        if (acts == null) return null;
        for (ActionDef a : acts) {
            if (typeName.equals(GboardBridge.getActionTypeName(a))) return a;
        }
        return null;
    }

    private static String detectSpecial(int kc, String data, Map<Integer, String> codeToSpecial) {
        if (kc == 67) return "DELETE";
        if (kc == 62) return "SPACE";
        if (kc == 66) return "ENTER";
        if (kc == -10030) return "SWITCH_SYMBOLS";
        int swKc = GboardBridge.resolveKeyCode("SWITCH_KEYBOARD");
        if (swKc != 0 && kc == swKc && data != null) {
            switch (data) {
                case "prime": return "SWITCH_ALPHA";
                case "digit": return "SWITCH_DIGITS";
                case "symbol": return "SWITCH_MORE_SYMBOLS";
                case "smiley": return "EMOJI";
                case "clipboard": return "CLIPBOARD";
                case "floating_keyboard": return "FLOAT_KEYBOARD";
            }
        }
        int openExtKc = GboardBridge.resolveKeyCode("OPEN_EXTENSION");
        if (openExtKc != 0 && kc == openExtKc && data != null && data.contains("Emoji")) {
            return "EMOJI";
        }
        if (codeToSpecial.containsKey(kc)) return codeToSpecial.get(kc);
        return null;
    }

    private static Map<Integer, String> buildReverseKeycodeMap() {
        Map<Integer, String> m = new HashMap<>();
        String[][] pairs = {
            {"SHIFT_LEFT", "SHIFT"},
            {"CAPS_LOCK", "CAPS_LOCK"},
            {"HIDE_KEYBOARD", "HIDE_KEYBOARD"},
            {"UNDO", "UNDO"},
            {"REDO", "REDO"},
            {"TAB", "TAB"},
            {"ESCAPE", "ESCAPE"},
            {"DPAD_LEFT", "ARROW_LEFT"},
            {"DPAD_RIGHT", "ARROW_RIGHT"},
            {"DPAD_UP", "ARROW_UP"},
            {"DPAD_DOWN", "ARROW_DOWN"},
            {"LAUNCH_VOICE_IME", "VOICE"},
            {"LAUNCH_PREFERENCE_ACTIVITY", "SETTINGS"},
            {"SWITCH_TO_ONE_HANDED_MODE", "ONE_HANDED"},
            {"SWITCH_TO_NEXT_LANGUAGE", "GLOBE_SWITCH"},
            {"SWITCH_SUB_CATEGORY", "SWITCH_SUB_CATEGORY"},
        };
        for (String[] p : pairs) {
            int code = GboardBridge.resolveKeyCode(p[0]);
            if (code != 0) m.put(code, p[1]);
        }
        return m;
    }

    private static String formatImportedChar(String data, String label) {
        if (data == null || data.isEmpty()) return label != null ? label : "";
        if (StudioTextUtils.isPureCombiningDiacritic(data)) {
            return "\u25cc" + data;
        }
        return data;
    }

    private static boolean isPuaChar(String s) {
        return hasPua(s);
    }

    public static boolean hasPua(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0xE000 && c <= 0xF8FF) return true;
        }
        return false;
    }

    public static String[] resolveDynamicToken(String rawVal, String visLbl, DynLayoutMeta dynMeta) {
        if (rawVal == null || rawVal.isEmpty() || !hasPua(rawVal)) {
            return new String[] {rawVal != null ? rawVal : "", null};
        }
        if (visLbl != null && !visLbl.trim().isEmpty() && !hasPua(visLbl)) {
            return new String[] {visLbl, rawVal};
        }
        if (dynMeta != null && !dynMeta.puaDefaults.isEmpty()) {
            String exact = dynMeta.puaDefaults.get(rawVal);
            if (exact != null && !exact.isEmpty()) {
                return new String[] {exact, rawVal};
            }
            StringBuilder sb = new StringBuilder(rawVal.length());
            for (int i = 0; i < rawVal.length(); i++) {
                String chS = String.valueOf(rawVal.charAt(i));
                String rep = dynMeta.puaDefaults.get(chS);
                sb.append(rep != null ? rep : chS);
            }
            String replaced = sb.toString();
            if (!hasPua(replaced)) {
                return new String[] {replaced, rawVal};
            }
        }
        return new String[] {rawVal, rawVal};
    }

    public static DynLayoutMeta loadDynamicLayoutMeta(Context ctx, String dynId) {
        if (ctx == null || dynId == null || dynId.trim().isEmpty()) return null;
        String cleanId = dynId.trim();
        synchronized (sDynCache) {
            if (sDynCache.containsKey(cleanId)) {
                return sDynCache.get(cleanId);
            }
        }
        try (InputStream is = ctx.getAssets().open("gl_studio/dynamic_layouts_data.json")) {
            DynLayoutMeta meta = parseDynamicLayoutMeta(is, cleanId);
            synchronized (sDynCache) {
                sDynCache.put(cleanId, meta);
            }
            return meta;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static DynLayoutMeta parseDynamicLayoutMeta(InputStream is, String targetId) throws Exception {
        if (is == null || targetId == null || targetId.isEmpty()) return null;
        JsonReader jr = new JsonReader(new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8), 16384));
        try {
            jr.beginObject();
            while (jr.hasNext()) {
                String name = jr.nextName();
                if (targetId.equals(name) && jr.peek() == JsonToken.BEGIN_OBJECT) {
                    return readDynLayoutMetaObject(jr, targetId);
                }
                jr.skipValue();
            }
            jr.endObject();
        } finally {
            try { jr.close(); } catch (Throwable ignored) {}
        }
        return null;
    }

    private static DynLayoutMeta readDynLayoutMetaObject(JsonReader jr, String id) throws Exception {
        DynLayoutMeta m = new DynLayoutMeta();
        m.id = id;
        jr.beginObject();
        while (jr.hasNext()) {
            String key = jr.nextName();
            if (jr.peek() == JsonToken.NULL) {
                jr.nextNull();
                continue;
            }
            switch (key) {
                case "keys":
                    jr.beginArray();
                    while (jr.hasNext()) m.keys.add(jr.nextString());
                    jr.endArray();
                    break;
                case "pua_defaults":
                    readStrMap(jr, m.puaDefaults);
                    break;
                case "pua_labels":
                    readStrMap(jr, m.puaLabels);
                    break;
                case "pua_samples":
                    readNestedStrMap(jr, m.puaSamples);
                    break;
                case "key_samples":
                    readNestedStrMap(jr, m.keySamples);
                    break;
                case "pua_rules":
                    jr.beginObject();
                    while (jr.hasNext()) {
                        String puaTok = jr.nextName();
                        jr.beginArray();
                        while (jr.hasNext()) {
                            jr.beginArray();
                            String pref = jr.hasNext() ? jr.nextString() : "";
                            String lbl = jr.hasNext() ? jr.nextString() : "";
                            String com = jr.hasNext() ? jr.nextString() : lbl;
                            while (jr.hasNext()) jr.skipValue();
                            jr.endArray();
                            if (!puaTok.isEmpty() && !pref.isEmpty() && !lbl.isEmpty()) {
                                DynPuaRule pr = new DynPuaRule();
                                pr.puaTok = puaTok;
                                pr.prefix = pref;
                                pr.label = lbl;
                                pr.commit = com;
                                m.puaRules.add(pr);
                            }
                        }
                        jr.endArray();
                    }
                    jr.endObject();
                    break;
                case "regex_rules":
                    jr.beginArray();
                    while (jr.hasNext()) {
                        DynRegexRule rr = new DynRegexRule();
                        jr.beginObject();
                        while (jr.hasNext()) {
                            String rk = jr.nextName();
                            if (jr.peek() == JsonToken.NULL) { jr.nextNull(); continue; }
                            switch (rk) {
                                case "pattern": rr.pattern = jr.nextString(); break;
                                case "label_template": rr.labelTemplate = jr.nextString(); break;
                                case "commit_template": rr.commitTemplate = jr.nextString(); break;
                                case "priority": rr.priority = jr.nextInt(); break;
                                default: jr.skipValue(); break;
                            }
                        }
                        jr.endObject();
                        if (!rr.pattern.isEmpty() && !rr.labelTemplate.isEmpty()) m.regexRules.add(rr);
                    }
                    jr.endArray();
                    break;
                default:
                    jr.skipValue();
                    break;
            }
        }
        jr.endObject();
        return m;
    }

    private static void readStrMap(JsonReader jr, Map<String, String> out) throws Exception {
        jr.beginObject();
        while (jr.hasNext()) {
            String k = jr.nextName();
            if (jr.peek() == JsonToken.STRING) out.put(k, jr.nextString());
            else jr.skipValue();
        }
        jr.endObject();
    }

    private static void readNestedStrMap(JsonReader jr, Map<String, Map<String, String>> out) throws Exception {
        jr.beginObject();
        while (jr.hasNext()) {
            String k = jr.nextName();
            if (jr.peek() == JsonToken.BEGIN_OBJECT) {
                Map<String, String> inner = new LinkedHashMap<>();
                readStrMap(jr, inner);
                out.put(k, inner);
            } else {
                jr.skipValue();
            }
        }
        jr.endObject();
    }

    private static final class KeyTarget {
        final int row;
        final int col;
        final boolean shifted;
        KeyTarget(int row, int col, boolean shifted) {
            this.row = row;
            this.col = col;
            this.shifted = shifted;
        }
    }

    private static final class RuleSplit {
        final String prefix;
        final String trigKey;
        final boolean isLiteral;
        RuleSplit(String prefix, String trigKey, boolean isLiteral) {
            this.prefix = prefix;
            this.trigKey = trigKey;
            this.isLiteral = isLiteral;
        }
    }

    public static void populateDynamicRulesFromMeta(LayoutSpec spec, DynLayoutMeta meta) {
        if (spec == null || meta == null || spec.rows == null || spec.rows.isEmpty()) return;
        Map<String, List<int[]>> trigToCoords = new LinkedHashMap<>();
        Map<String, List<KeyTarget>> charToTargets = new LinkedHashMap<>();
        Set<String> knownTriggers = new LinkedHashSet<>(meta.keys);

        for (int r = 0; r < spec.rows.size(); r++) {
            List<KeySpec> row = spec.rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                KeySpec k = row.get(c);
                if (k.spacer || k.special != null) continue;
                int[] rc = new int[] {r, c};
                if (k.dynamicTrigger != null && !k.dynamicTrigger.isEmpty()) {
                    addCoord(trigToCoords, k.dynamicTrigger, rc);
                }
                if (k.charVal != null && !k.charVal.isEmpty()) {
                    addTarget(charToTargets, k.charVal, new KeyTarget(r, c, false));
                    knownTriggers.add(k.charVal);
                }
                String shCh = k.shiftChar;
                if ((shCh == null || shCh.isEmpty()) && k.states != null) {
                    StateLayerSpec shLayer = k.states.get("SHIFT");
                    if (shLayer != null) shCh = shLayer.charVal;
                }
                if (shCh != null && !shCh.isEmpty() && !shCh.equals(k.charVal)) {
                    addTarget(charToTargets, shCh, new KeyTarget(r, c, true));
                    knownTriggers.add(shCh);
                }
            }
        }

        JSONArray rulesArr = new JSONArray();
        try {
            // 1. Exact PUA rules grouped by prefix (e.g. Vai, Akoose, Basaa, Ge'ez)
            if (!meta.puaRules.isEmpty()) {
                Map<String, List<DynPuaRule>> byPref = new LinkedHashMap<>();
                for (DynPuaRule pr : meta.puaRules) {
                    if (!trigToCoords.containsKey(pr.puaTok)) continue;
                    List<DynPuaRule> list = byPref.get(pr.prefix);
                    if (list == null) {
                        list = new ArrayList<>();
                        byPref.put(pr.prefix, list);
                    }
                    list.add(pr);
                }
                for (Map.Entry<String, List<DynPuaRule>> en : byPref.entrySet()) {
                    JSONArray keysArr = new JSONArray();
                    for (DynPuaRule pr : en.getValue()) {
                        List<int[]> coords = trigToCoords.get(pr.puaTok);
                        if (coords == null) continue;
                        for (int[] rc : coords) {
                            JSONObject ko = new JSONObject();
                            ko.put("row", rc[0]);
                            ko.put("col", rc[1]);
                            ko.put("label", pr.label);
                            ko.put("press", pr.commit);
                            if (!pr.commit.startsWith(pr.prefix)) {
                                ko.put("replace_prefix", true);
                            }
                            keysArr.put(ko);
                        }
                    }
                    if (keysArr.length() > 0) {
                        JSONObject ro = new JSONObject();
                        ro.put("mode", "");
                        ro.put("suffix", en.getKey());
                        ro.put("keys", keysArr);
                        rulesArr.put(ro);
                    }
                }
            }

            // 2. Regex & literal context rules (e.g. Hindi, Bengali, Cherokee, Cherokee Dual)
            if (!meta.regexRules.isEmpty()) {
                Map<String, JSONObject> groupedRules = new LinkedHashMap<>();
                Map<String, Map<String, JSONObject>> groupedCoords = new LinkedHashMap<>();
                for (DynRegexRule rr : meta.regexRules) {
                    RuleSplit split = splitRegexPrefixAndKeyObj(rr.pattern, knownTriggers);
                    if (split == null) continue;
                    List<KeyTarget> targets = charToTargets.get(split.trigKey);
                    if (targets == null || targets.isEmpty()) continue;

                    String gKey = (split.isLiteral ? "L:" : "R:") + rr.priority + ":" + split.prefix;
                    JSONObject ro = groupedRules.get(gKey);
                    Map<String, JSONObject> coordMap = groupedCoords.get(gKey);
                    if (ro == null) {
                        ro = new JSONObject();
                        ro.put("mode", "");
                        ro.put(split.isLiteral ? "suffix" : "suffix_regex", split.prefix);
                        if (rr.priority != 0) ro.put("priority", rr.priority);
                        ro.put("keys", new JSONArray());
                        groupedRules.put(gKey, ro);
                        coordMap = new LinkedHashMap<>();
                        groupedCoords.put(gKey, coordMap);
                    }
                    JSONArray keysArr = ro.getJSONArray("keys");
                    for (KeyTarget t : targets) {
                        String rcKey = t.row + ":" + t.col;
                        JSONObject ko = coordMap.get(rcKey);
                        if (ko == null) {
                            ko = new JSONObject();
                            ko.put("row", t.row);
                            ko.put("col", t.col);
                            ko.put("replace_prefix", true);
                            coordMap.put(rcKey, ko);
                            keysArr.put(ko);
                        }
                        if (t.shifted) {
                            ko.put("shift_label", rr.labelTemplate);
                            ko.put("shift_press", rr.commitTemplate);
                        } else {
                            ko.put("label", rr.labelTemplate);
                            ko.put("press", rr.commitTemplate);
                        }
                        KeySpec targetKey = spec.rows.get(t.row).get(t.col);
                        if (targetKey.dynamicHighlight == null) {
                            targetKey.dynamicHighlight = Boolean.TRUE;
                        }
                    }
                }
                for (JSONObject ro : groupedRules.values()) {
                    if (ro.getJSONArray("keys").length() > 0) {
                        rulesArr.put(ro);
                    }
                }
            }

            if (rulesArr.length() > 0) {
                if (spec.dynamicRules == null) spec.dynamicRules = new JSONObject();
                spec.dynamicRules.put("reset_on_space", true);
                spec.dynamicRules.put("reset_on_enter", true);
                spec.dynamicRules.put("clear_mode_on_type", true);
                spec.dynamicRules.put("rules", rulesArr);
            }
        } catch (Throwable ignored) {}
    }

    private static void addCoord(Map<String, List<int[]>> map, String key, int[] rc) {
        List<int[]> list = map.get(key);
        if (list == null) {
            list = new ArrayList<>(1);
            map.put(key, list);
        }
        list.add(rc);
    }

    private static void addTarget(Map<String, List<KeyTarget>> map, String key, KeyTarget t) {
        List<KeyTarget> list = map.get(key);
        if (list == null) {
            list = new ArrayList<>(1);
            map.put(key, list);
        }
        list.add(t);
    }

    private static RuleSplit splitRegexPrefixAndKeyObj(String pattern, Set<String> knownTriggers) {
        if (pattern == null || pattern.isEmpty()) return null;
        int lastMeta = -1;
        for (int i = pattern.length() - 1; i >= 0; i--) {
            char c = pattern.charAt(i);
            if (c == ')' || c == ']' || c == '*' || c == '+' || c == '?') {
                lastMeta = i;
                break;
            }
        }
        if (lastMeta < 0) {
            String bestKey = "";
            if (knownTriggers != null) {
                for (String kt : knownTriggers) {
                    if (kt != null && !kt.isEmpty() && pattern.endsWith(kt) && pattern.length() > kt.length() && kt.length() > bestKey.length()) {
                        bestKey = kt;
                    }
                }
            }
            if (bestKey.isEmpty()) {
                int splitIdx = pattern.offsetByCodePoints(pattern.length(), -1);
                if (splitIdx <= 0) return null;
                return new RuleSplit(pattern.substring(0, splitIdx), pattern.substring(splitIdx), true);
            }
            return new RuleSplit(pattern.substring(0, pattern.length() - bestKey.length()), bestKey, true);
        }
        if (lastMeta + 1 >= pattern.length()) return null;
        String prefixPart = pattern.substring(0, lastMeta + 1);
        String trailing = pattern.substring(lastMeta + 1);
        String bestKey = "";
        if (knownTriggers != null) {
            for (String kt : knownTriggers) {
                if (kt != null && !kt.isEmpty() && trailing.endsWith(kt) && kt.length() > bestKey.length()) {
                    bestKey = kt;
                }
            }
        }
        if (bestKey.isEmpty()) bestKey = trailing;
        if (bestKey.equals(trailing)) {
            return new RuleSplit(prefixPart, bestKey, false);
        }
        String extraLit = trailing.substring(0, trailing.length() - bestKey.length());
        return new RuleSplit(prefixPart + java.util.regex.Pattern.quote(extraLit), bestKey, false);
    }

    private static String formatStateOrDefault(long state, String def) {
        if (state == 0L) return def;
        String s = GboardBridge.formatKeyboardState(state);
        return (s != null && !s.isEmpty()) ? s : def;
    }

    private static boolean hasNonBasicMotionHandler(KeyboardViewDef.MotionEventHandlerInfo[] handlers) {
        if (handlers == null || handlers.length == 0) return true;
        if (handlers.length == 1 && handlers[0] != null && handlers[0].b != null
            && handlers[0].b.contains("BasicMotionEventHandler")) {
            return false;
        }
        return true;
    }
}
