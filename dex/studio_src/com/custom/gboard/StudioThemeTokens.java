package com.custom.gboard;

import android.content.Context;
import android.content.res.Resources;
import android.util.TypedValue;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public final class StudioThemeTokens {
    private static volatile StudioThemeTokens sInstance;

    public final int[] keyIds;
    public final int defaultBodyViewId;
    public final int viewAId;
    public final int viewBId;
    public final int bodyLayoutId;
    public final int rowUpperLayoutId;
    public final int rowBottomLayoutId;
    public final Map<String, Integer> roleKeyLayoutIds = new HashMap<>();
    public final int inputAreaId;
    public final int qwertyLabelLayoutId;
    public final int dynamicLabelLayoutId;
    public final int funcLabelLayoutId;
    public final int funcIconLayoutId;
    public final int spaceLayoutId;
    public final int labelViewId;
    public final int funcLabelId;
    public final int funcIconId;
    public final int spaceLabelId;
    public final int tplEnterId;
    public final int tplShiftId;
    public final int tplGlobeId;
    public final int tplRectLpId;
    public final int tplIconAlphaId;
    public final int delIconId;
    public final int rectPopupLayoutId;
    public final Map<String, Integer> namedIds = new HashMap<>();
    public final Map<String, String> specialIcons = new LinkedHashMap<>();
    public final Map<String, String> uiIcons = new LinkedHashMap<>();
    public final Map<String, String> actionIcons = new LinkedHashMap<>();
    public final Map<String, Integer> uiAttrs = new LinkedHashMap<>();
    public final Map<String, Integer> kbAttrs = new LinkedHashMap<>();
    public final Map<String, String> uiLayouts = new LinkedHashMap<>();
    public final Map<String, String> uiDrawables = new LinkedHashMap<>();
    public final List<String> dynamicLayouts = new ArrayList<>();
    public final int iconAlphaValue;
    public final int daynightThemeId;
    public final String daynightThemeRef;
    public final String basePrimeXml;
    public final int basePrimeXmlId;
    public final String jaBaseXml;
    public final int jaBaseXmlId;
    public final int jaBodyLayoutId;
    public final int flickPopupCrossLayoutId;
    public final int flickPopupLabelLayoutId;
    public final int flickPopupSlideUpLayoutId;
    public final JSONObject rawJson;
    public String basePrimeXmlRef = "";
    public int softkeyLabelViewId = 0;
    public int popupRectAttrId = 0;
    public int popupBubbleAttrId = 0;
    public int defaultKeytopLayoutId = 0;
    public int jaAlphabetIconId = 0;
    private WeakReference<Context> cachedThemedCtx;

    private StudioThemeTokens(Context ctx, JSONObject json, JSONObject runtimeJson) {
        this.rawJson = json;
        JSONObject runtime = runtimeJson != null ? runtimeJson : new JSONObject();
        this.basePrimeXmlRef = runtime.optString("base_prime_xml_ref", "").trim();
        this.softkeyLabelViewId = runtime.optInt("softkey_label_id", 0);
        this.popupRectAttrId = runtime.optInt("popup_rect_attr_id", 0);
        this.popupBubbleAttrId = runtime.optInt("popup_bubble_attr_id", 0);
        this.defaultKeytopLayoutId = runtime.optInt("default_keytop_layout_id", 0);
        this.jaAlphabetIconId = runtime.optInt("ja_alphabet_icon_id", 0);
        JSONArray kids = json.optJSONArray("key_id_names");
        if (kids != null && kids.length() > 0) {
            this.keyIds = new int[kids.length()];
            for (int i = 0; i < kids.length(); i++) {
                this.keyIds[i] = resolveRes(ctx, "id", kids.optString(i));
            }
        } else {
            this.keyIds = new int[200];
            for (int i = 0; i < 200; i++) {
                this.keyIds[i] = resolveRes(ctx, "id", "gl_studio_key_" + i);
            }
        }
        int rtDefaultBodyId = runtime.optInt("default_body_view_id", 0);
        int jsonDefaultBodyId = json.optInt("default_body_view_id", 0);
        this.defaultBodyViewId = rtDefaultBodyId != 0
            ? rtDefaultBodyId
            : (jsonDefaultBodyId != 0 ? jsonDefaultBodyId : 0x7f0b0213);
        this.viewAId = resolveRes(ctx, "id", json.optString("view_a_id", "@id/gl_studio_view_a"));
        this.viewBId = resolveRes(ctx, "id", json.optString("view_b_id", "@id/gl_studio_view_b"));
        this.bodyLayoutId = resolveRes(ctx, "layout", json.optString("body_layout", "@layout/gl_studio_body"));
        this.rowUpperLayoutId = resolveRes(ctx, "layout", json.optString("row_upper_layout", "@layout/gl_studio_row_upper"));
        this.rowBottomLayoutId = resolveRes(ctx, "layout", json.optString("row_bottom_layout", "@layout/gl_studio_row_bottom"));

        JSONObject roles = json.optJSONObject("role_key_layouts");
        if (roles != null) {
            Iterator<String> it = roles.keys();
            while (it.hasNext()) {
                String r = it.next();
                int rid = resolveRes(ctx, "layout", roles.optString(r));
                if (rid != 0) roleKeyLayoutIds.put(r, rid);
            }
        }
        int rtInputAreaId = runtime.optInt("input_area_id", 0);
        this.inputAreaId = rtInputAreaId != 0
            ? rtInputAreaId
            : resolveRes(ctx, "id", json.optString("input_area_id", "@id/input_area"));
        this.qwertyLabelLayoutId = resolveRes(ctx, "layout", json.optString("qwerty_label_layout", "@layout/gl_softkey_standard"));
        this.dynamicLabelLayoutId = resolveRes(ctx, "layout", json.optString("dynamic_label_layout", ""));
        this.funcLabelLayoutId = resolveRes(ctx, "layout", json.optString("func_label_layout", "@layout/gl_softkey_standard"));
        this.funcIconLayoutId = resolveRes(ctx, "layout", json.optString("func_icon_layout", "@layout/gl_softkey_standard"));
        this.spaceLayoutId = resolveRes(ctx, "layout", json.optString("space_layout", "@layout/gl_softkey_standard"));
        this.labelViewId = resolveRes(ctx, "id", json.optString("qwerty_label_id", "@id/gl_softkey_label"));
        this.funcLabelId = resolveRes(ctx, "id", json.optString("func_label_id", "@id/gl_softkey_label"));
        this.funcIconId = resolveRes(ctx, "id", json.optString("func_icon_id", "@id/gl_softkey_icon"));
        this.spaceLabelId = resolveRes(ctx, "id", json.optString("space_label_id", "@id/gl_softkey_label"));
        this.tplEnterId = resolveRes(ctx, "id", json.optString("tpl_enter_id", "@id/gl_studio_tpl_enter"));
        this.tplShiftId = resolveRes(ctx, "id", json.optString("tpl_shift_id", "@id/gl_studio_tpl_shift"));
        this.tplGlobeId = resolveRes(ctx, "id", json.optString("tpl_globe_id", "@id/gl_studio_tpl_globe"));
        this.tplRectLpId = resolveRes(ctx, "id", json.optString("tpl_rect_lp_id", "@id/gl_studio_tpl_rect_lp"));
        this.tplIconAlphaId = resolveRes(ctx, "id", json.optString("tpl_icon_alpha_id", "@id/gl_studio_tpl_alpha"));
        this.iconAlphaValue = clampAlpha(json.optInt("icon_alpha_value", 179));
        this.daynightThemeId = json.optInt("daynight_theme_id", 0);
        this.daynightThemeRef = json.optString("daynight_theme", "");
        this.basePrimeXml = json.optString("base_prime_xml", "");
        String rtBasePrimeRef = this.basePrimeXmlRef;
        if (this.basePrimeXmlRef.isEmpty()) {
            this.basePrimeXmlRef = this.basePrimeXml;
        }
        int resolvedBasePrimeId = runtime.optInt("base_prime_xml_id", 0);
        if (resolvedBasePrimeId == 0 && !rtBasePrimeRef.isEmpty()) {
            resolvedBasePrimeId = resolveRes(ctx, "xml", rtBasePrimeRef);
        }
        if (resolvedBasePrimeId == 0 && !this.basePrimeXml.isEmpty()) {
            resolvedBasePrimeId = resolveRes(ctx, "xml", this.basePrimeXml);
        }
        this.basePrimeXmlId = resolvedBasePrimeId;
        String jb = json.optString("ja_base_xml", "@xml/keyboard_studio_ja_base");
        this.jaBaseXml = jb;
        this.jaBaseXmlId = resolveRes(ctx, "xml", jb);
        int jaBody = resolveRes(ctx, "layout", json.optString("ja_body_layout", "@layout/gl_studio_ja_body"));
        this.jaBodyLayoutId = jaBody != 0 ? jaBody : this.bodyLayoutId;
        int fCross = resolveRes(ctx, "layout", json.optString("flick_popup_cross_layout", "@layout/popup_bubble_ja_support"));
        this.flickPopupCrossLayoutId = fCross != 0 ? fCross : 0x7f0e0614;
        int fLabel = resolveRes(ctx, "layout", json.optString("flick_popup_label_layout", "@layout/popup_bubble_ja_label_large"));
        this.flickPopupLabelLayoutId = fLabel != 0 ? fLabel : 0x7f0e0611;
        int fUp = resolveRes(ctx, "layout", json.optString("flick_popup_slideup_layout", "@layout/popup_bubble_ja_label_large_slideup"));
        this.flickPopupSlideUpLayoutId = fUp != 0 ? fUp : 0x7f0e0612;
        readStringMap(json.optJSONObject("special_icons"), this.specialIcons);
        readStringMap(json.optJSONObject("ui_icons"), this.uiIcons);
        readStringMap(json.optJSONObject("action_icons"), this.actionIcons);
        readIntMap(json.optJSONObject("ui_attrs"), this.uiAttrs);
        readIntMap(json.optJSONObject("kb_attrs"), this.kbAttrs);
        readStringMap(json.optJSONObject("ui_layouts"), this.uiLayouts);
        readStringMap(json.optJSONObject("ui_drawables"), this.uiDrawables);
        org.json.JSONArray dynArr = json.optJSONArray("dynamic_layouts");
        if (dynArr != null) {
            for (int i = 0; i < dynArr.length(); i++) {
                String s = dynArr.optString(i, "");
                if (!s.isEmpty()) this.dynamicLayouts.add(s);
            }
        }
        String delRef = json.optString("del_icon_ref", "");
        if (delRef.isEmpty()) delRef = this.specialIcons.get("DELETE");
        if (delRef == null || delRef.isEmpty()) delRef = "@drawable/gl_ic_backspace";
        int dId = resolveDrawable(ctx, delRef);
        this.delIconId = dId != 0 ? dId : resolveRes(ctx, "drawable", "@drawable/gl_ic_backspace");
        this.rectPopupLayoutId = resolveLayoutOrAttr(
            ctx,
            json.optString("rect_popup_layout", ""),
            this.popupRectAttrId,
            this.popupBubbleAttrId
        );
    }

    private static int clampAlpha(int v) {
        if (v < 0) return 0;
        if (v > 255) return 255;
        return v;
    }

    private static void readStringMap(JSONObject obj, Map<String, String> out) {
        if (obj == null) return;
        java.util.Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            String v = obj.optString(k, "");
            if (!v.isEmpty()) out.put(k, v);
        }
    }

    private static void readIntMap(JSONObject obj, Map<String, Integer> out) {
        if (obj == null) return;
        java.util.Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            int v = obj.optInt(k, 0);
            if (v != 0) out.put(k, v);
        }
    }

    public int getUiAttr(String key) {
        Integer v = key != null ? uiAttrs.get(key) : null;
        return v != null ? v : 0;
    }

    public int getKbAttr(String key) {
        Integer v = key != null ? kbAttrs.get(key) : null;
        return v != null ? v : 0;
    }

    public int getUiLayoutId(Context ctx, String key) {
        String ref = key != null ? uiLayouts.get(key) : null;
        return (ctx != null && ref != null && !ref.isEmpty()) ? resolveRes(ctx, "layout", ref) : 0;
    }

    public int getUiDrawableId(Context ctx, String key) {
        String ref = key != null ? uiDrawables.get(key) : null;
        return (ctx != null && ref != null && !ref.isEmpty()) ? resolveDrawable(ctx, ref) : 0;
    }

    public Context themedContext(Context ctx) {
        if (ctx == null || daynightThemeId == 0) return ctx;
        Context cached = cachedThemedCtx != null ? cachedThemedCtx.get() : null;
        if (cached != null && ((cached instanceof android.view.ContextThemeWrapper)
                && ((android.view.ContextThemeWrapper) cached).getBaseContext() == ctx)) {
            return cached;
        }
        android.view.ContextThemeWrapper wrapped = new android.view.ContextThemeWrapper(ctx, daynightThemeId);
        cachedThemedCtx = new WeakReference<>(wrapped);
        return wrapped;
    }

    public String getSpecialIconRef(String specialName) {
        if (specialName == null) return "";
        String r = specialIcons.get(specialName);
        if (r != null && !r.isEmpty()) return r;
        if ("SHIFT_LEFT".equals(specialName)) return specialIcons.getOrDefault("SHIFT", "");
        return "";
    }

    public String getUiIconRef(String key) {
        if (key == null) return "";
        String r = uiIcons.get(key);
        if (r != null && !r.isEmpty()) return r;
        return specialIcons.getOrDefault(key.toUpperCase(java.util.Locale.ROOT), "");
    }

    public String mapLegacyGlIcRef(String ref) {
        if (ref == null || ref.isEmpty()) return "";
        String spKey = null;
        if ("@drawable/gl_ic_shift".equals(ref)) spKey = "SHIFT";
        else if ("@drawable/gl_ic_backspace".equals(ref)) spKey = "DELETE";
        else if ("@drawable/gl_ic_return".equals(ref)) spKey = "ENTER";
        else if ("@drawable/gl_ic_emoji".equals(ref)) spKey = "EMOJI";
        else if ("@drawable/gl_ic_globe".equals(ref)) spKey = "GLOBE_SWITCH";
        else if ("@drawable/gl_ic_mic".equals(ref)) spKey = "VOICE";
        else if ("@drawable/gl_ic_clipboard".equals(ref)) spKey = "CLIPBOARD";
        else if ("@drawable/gl_ic_settings".equals(ref)) spKey = "SETTINGS";
        else if ("@drawable/gl_ic_one_handed".equals(ref)) spKey = "ONE_HANDED";
        else if ("@drawable/gl_ic_float_keyboard".equals(ref)) spKey = "FLOAT_KEYBOARD";
        if (spKey != null) {
            String mapped = getSpecialIconRef(spKey);
            if (!mapped.isEmpty()) return mapped;
        }
        return ref;
    }

    public int resolveSpecialIconId(Context ctx, String specialName, String customIconRef) {
        String candidate = customIconRef;
        if (candidate != null && !candidate.isEmpty()) {
            candidate = mapLegacyGlIcRef(candidate);
        } else {
            candidate = getSpecialIconRef(specialName);
        }
        int id = resolveDrawable(ctx, candidate);
        if (id == 0 && specialName != null && !specialName.isEmpty()) {
            String fallback = getSpecialIconRef(specialName);
            if (!fallback.isEmpty()) id = resolveDrawable(ctx, fallback);
            if (id == 0) {
                String uiFallback = uiIcons.get(specialName.toLowerCase(Locale.ROOT));
                if (uiFallback != null && !uiFallback.isEmpty()) id = resolveDrawable(ctx, uiFallback);
            }
        }
        return id;
    }

    public android.graphics.drawable.Drawable loadUiDrawable(Context ctx, String keyOrRef, int tintColor) {
        if (ctx == null || keyOrRef == null || keyOrRef.isEmpty()) return null;
        String ref = uiIcons.get(keyOrRef);
        if (ref == null || ref.isEmpty()) ref = specialIcons.get(keyOrRef);
        if (ref == null || ref.isEmpty()) ref = specialIcons.get(keyOrRef.toUpperCase(Locale.ROOT));
        if (ref == null || ref.isEmpty()) {
            String alias = null;
            if ("drag".equals(keyOrRef)) alias = "more";
            else if ("expand_less".equals(keyOrRef)) alias = "arrow_up";
            else if ("expand_more".equals(keyOrRef)) alias = "arrow_down";
            else if ("swap".equals(keyOrRef)) alias = "arrow_right";
            else if ("warning".equals(keyOrRef)) alias = "info";
            else if ("auto_awesome".equals(keyOrRef)) alias = "palette";
            if (alias != null) ref = uiIcons.get(alias);
        }
        if (ref == null || ref.isEmpty()) ref = mapLegacyGlIcRef(keyOrRef);
        Context tctx = themedContext(ctx);
        int id = resolveDrawable(tctx, ref);
        if (id == 0 && !"shift".equals(keyOrRef)) {
            id = resolveDrawable(ctx, ref);
        }
        if (id == 0) return null;
        try {
            android.graphics.drawable.Drawable d = tctx.getResources().getDrawable(id, tctx.getTheme());
            if (d == null) return null;
            android.graphics.drawable.Drawable mut = d.mutate();
            if (tintColor != 0) mut.setTint(tintColor);
            return mut;
        } catch (Throwable t) {
            try {
                android.graphics.drawable.Drawable d = ctx.getDrawable(id);
                if (d == null) return null;
                android.graphics.drawable.Drawable mut = d.mutate();
                if (tintColor != 0) mut.setTint(tintColor);
                return mut;
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    public static StudioThemeTokens get(Context ctx) {
        if (sInstance == null) {
            synchronized (StudioThemeTokens.class) {
                if (sInstance == null) {
                    if (ctx == null) return null;
                    Context appCtx = ctx.getApplicationContext();
                    Context useCtx = appCtx != null ? appCtx : ctx;
                    JSONObject obj = loadAssetJson(useCtx, "gl_studio/theme_tokens.json");
                    JSONObject runtimeObj = null;
                    try {
                        runtimeObj = loadAssetJson(useCtx, "gl_studio/runtime_tokens.json");
                    } catch (Throwable ignored) {}
                    if (runtimeObj == null) {
                        runtimeObj = new JSONObject();
                    }
                    sInstance = new StudioThemeTokens(useCtx, obj, runtimeObj);
                }
            }
        }
        return sInstance;
    }

    public int getKeyId(int index) {
        if (index >= 0 && index < keyIds.length && keyIds[index] != 0) {
            return keyIds[index];
        }
        return android.view.View.generateViewId();
    }

    public int getRoleKeyLayoutId(String role) {
        Integer rid = roleKeyLayoutIds.get(role);
        if (rid != null && rid != 0) return rid;
        Integer charRid = roleKeyLayoutIds.get("char");
        if (charRid != null && charRid != 0) return charRid;
        return 0;
    }

    public int resolveDrawable(Context ctx, String ref) {
        if (ctx == null || ref == null || ref.trim().isEmpty()) return 0;
        String mapped = mapLegacyGlIcRef(ref.trim());
        int id = resolveRes(ctx, "drawable", mapped);
        if (id != 0) {
            int pkgType = (id >>> 16) & 0xFFFF;
            String tname = "";
            try {
                tname = ctx.getResources().getResourceTypeName(id);
            } catch (Throwable ignored) {}
            if ("attr".equals(tname) || mapped.startsWith("@attr/") || mapped.startsWith("?")) {
                try {
                    Context tctx = themedContext(ctx);
                    TypedValue tv = new TypedValue();
                    if (tctx != null && tctx.getTheme() != null && tctx.getTheme().resolveAttribute(id, tv, true) && tv.resourceId != 0) {
                        return tv.resourceId;
                    }
                } catch (Throwable ignored) {}
                for (Map.Entry<String, String> e : specialIcons.entrySet()) {
                    if (mapped.equals(e.getValue())) {
                        String conc = uiIcons.get(e.getKey().toLowerCase(Locale.ROOT));
                        if (conc != null && !conc.isEmpty() && !conc.equals(mapped)) {
                            int cid = resolveRes(ctx, "drawable", conc);
                            if (cid != 0 && (cid >>> 16) != pkgType) return cid;
                        }
                    }
                }
                return 0;
            }
        }
        return id;
    }

    public static int resolveLayoutOrAttr(Context ctx, String ref) {
        StudioThemeTokens inst = sInstance;
        return resolveLayoutOrAttr(
            ctx,
            ref,
            inst != null ? inst.popupRectAttrId : 0,
            inst != null ? inst.popupBubbleAttrId : 0
        );
    }

    private static int resolveLayoutOrAttr(Context ctx, String ref, int preferredRectAttrId, int preferredBubbleAttrId) {
        if (ctx == null) return 0;
        Resources res = ctx.getResources();
        int[] preferred = new int[] { preferredRectAttrId, preferredBubbleAttrId };
        for (int cand : preferred) {
            if (cand == 0) continue;
            try {
                if ("attr".equals(res.getResourceTypeName(cand))) {
                    return cand;
                }
            } catch (Throwable ignored) {}
        }
        if (ref != null && !ref.trim().isEmpty()) {
            String trimmed = ref.trim();
            String defType = trimmed.startsWith("@attr/") ? "attr" : "layout";
            int id = resolveRes(ctx, defType, trimmed);
            if (id != 0) return id;
            if (!"attr".equals(defType)) {
                id = resolveRes(ctx, "attr", trimmed);
                if (id != 0) return id;
            }
        }
        int[] candidates = new int[] { 0x7f04027c, 0x7f04027e };
        for (int cand : candidates) {
            try {
                if ("attr".equals(res.getResourceTypeName(cand))) {
                    return cand;
                }
            } catch (Throwable ignored) {}
        }
        return 0;
    }

    public static int resolveRes(Context ctx, String defType, String ref) {
        if (ctx == null || ref == null || ref.isEmpty()) return 0;
        String clean = ref.trim();
        String type = defType;
        if (clean.startsWith("?")) {
            type = "attr";
            clean = clean.substring(1);
            if (clean.startsWith("attr/")) clean = clean.substring(5);
        } else if (clean.startsWith("@") && clean.contains("/")) {
            int slash = clean.indexOf('/');
            type = clean.substring(1, slash);
            if (type.startsWith("+")) type = type.substring(1);
            clean = clean.substring(slash + 1);
        } else if (clean.startsWith("@")) {
            clean = clean.substring(1);
        }
        if (clean.startsWith("APKTOOL_DUMMYVAL_0x") || clean.startsWith("0x")) {
            String hex = clean.startsWith("APKTOOL_DUMMYVAL_0x") ? clean.substring("APKTOOL_DUMMYVAL_0x".length()) : clean.substring(2);
            try {
                return (int) Long.parseLong(hex, 16);
            } catch (NumberFormatException ignored) {}
        }
        Resources res = ctx.getResources();
        int id = res.getIdentifier(clean, type, ctx.getPackageName());
        if (id == 0) {
            id = res.getIdentifier(clean, type, "com.google.android.inputmethod.latin");
        }
        return id;
    }

    public static JSONObject loadAssetJson(Context ctx, String assetPath) {
        try (InputStream is = ctx.getAssets().open(assetPath)) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
            return new JSONObject(new String(baos.toByteArray(), StandardCharsets.UTF_8));
        } catch (Throwable t) {
            return new JSONObject();
        }
    }
}
