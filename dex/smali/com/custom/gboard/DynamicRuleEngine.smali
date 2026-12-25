.class public final Lcom/custom/gboard/DynamicRuleEngine;
.super Ljava/lang/Object;
.source "DynamicRuleEngine.java"

# static fields
.field private static volatile sIgnoredCommandKeyCodes:[I

# instance fields
.field public clearModeOnType:Z
.field private final context:Landroid/content/Context;
.field private defaultLabelId:I
.field private hasActiveOverride:Z
.field private final jlu:Ljlu;
.field private mappingScanned:Z
.field private rectPopupLayoutId:I
.field public resetOnEnter:Z
.field public resetOnSpace:Z
.field private final rules:[Lcom/custom/gboard/DynamicRule;

# direct methods
.method public constructor <init>(Landroid/content/Context;Ljava/lang/String;)V
    .locals 1

    invoke-direct {p0}, Ljava/lang/Object;-><init>()V
    iput-object p1, p0, Lcom/custom/gboard/DynamicRuleEngine;->context:Landroid/content/Context;

    new-instance v0, Ljlu;
    invoke-direct {v0}, Ljlu;-><init>()V
    iput-object v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->jlu:Ljlu;

    const/4 v0, 0x0
    iput-boolean v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->hasActiveOverride:Z
    iput-boolean v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->mappingScanned:Z
    iput v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->defaultLabelId:I
    iput v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->rectPopupLayoutId:I

    const/4 v0, 0x1
    iput-boolean v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->resetOnSpace:Z
    iput-boolean v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->resetOnEnter:Z
    iput-boolean v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->clearModeOnType:Z

    invoke-direct {p0, p1}, Lcom/custom/gboard/DynamicRuleEngine;->initDefaultsFromContext(Landroid/content/Context;)V
    invoke-direct {p0, p1, p2}, Lcom/custom/gboard/DynamicRuleEngine;->loadRules(Landroid/content/Context;Ljava/lang/String;)[Lcom/custom/gboard/DynamicRule;
    move-result-object v0
    iput-object v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->rules:[Lcom/custom/gboard/DynamicRule;
    return-void
.end method

.method private initDefaultsFromContext(Landroid/content/Context;)V
    .locals 5

    if-nez p1, :ctx_ok
    return-void

    :ctx_ok
    const/4 v0, 0x0
    const/4 v1, 0x0
    :try_start_res
    invoke-virtual {p1}, Landroid/content/Context;->getResources()Landroid/content/res/Resources;
    move-result-object v0
    invoke-virtual {p1}, Landroid/content/Context;->getPackageName()Ljava/lang/String;
    move-result-object v1
    :try_end_res
    .catchall {:try_start_res .. :try_end_res} :done

    if-nez v0, :res_ok
    return-void

    :res_ok
    const/4 v2, 0x0
    :try_start_id
    if-eqz v1, :chk_latin_lbl
    const-string v3, "label"
    const-string v4, "id"
    invoke-virtual {v0, v3, v4, v1}, Landroid/content/res/Resources;->getIdentifier(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I
    move-result v2

    :chk_latin_lbl
    if-nez v2, :store_lbl
    const-string v3, "label"
    const-string v4, "id"
    const-string v1, "com.google.android.inputmethod.latin"
    invoke-virtual {v0, v3, v4, v1}, Landroid/content/res/Resources;->getIdentifier(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I
    move-result v2
    :try_end_id
    .catchall {:try_start_id .. :try_end_id} :chk_dflt_lbl

    :chk_dflt_lbl
    if-nez v2, :store_lbl
    :try_start_lbl
    const v3, 0x7f0b05e2
    invoke-virtual {v0, v3}, Landroid/content/res/Resources;->getResourceTypeName(I)Ljava/lang/String;
    move-result-object v4
    const-string v1, "id"
    invoke-virtual {v1, v4}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v1
    if-eqz v1, :chk_gl_lbl
    move v2, v3
    :try_end_lbl
    .catchall {:try_start_lbl .. :try_end_lbl} :chk_gl_lbl

    :chk_gl_lbl
    if-nez v2, :store_lbl
    :try_start_gllbl
    invoke-virtual {p1}, Landroid/content/Context;->getPackageName()Ljava/lang/String;
    move-result-object v1
    if-eqz v1, :store_lbl
    const-string v3, "gl_softkey_label"
    const-string v4, "id"
    invoke-virtual {v0, v3, v4, v1}, Landroid/content/res/Resources;->getIdentifier(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I
    move-result v2
    :try_end_gllbl
    .catchall {:try_start_gllbl .. :try_end_gllbl} :store_lbl

    :store_lbl
    iput v2, p0, Lcom/custom/gboard/DynamicRuleEngine;->defaultLabelId:I

    :try_start_pop1
    const v3, 0x7f04027c
    invoke-virtual {v0, v3}, Landroid/content/res/Resources;->getResourceTypeName(I)Ljava/lang/String;
    move-result-object v4
    const-string v1, "attr"
    invoke-virtual {v1, v4}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v1
    if-eqz v1, :try_pop2
    iput v3, p0, Lcom/custom/gboard/DynamicRuleEngine;->rectPopupLayoutId:I
    return-void
    :try_end_pop1
    .catchall {:try_start_pop1 .. :try_end_pop1} :try_pop2

    :try_pop2
    :try_start_pop2
    const v3, 0x7f04027e
    invoke-virtual {v0, v3}, Landroid/content/res/Resources;->getResourceTypeName(I)Ljava/lang/String;
    move-result-object v4
    const-string v1, "attr"
    invoke-virtual {v1, v4}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v1
    if-eqz v1, :done
    iput v3, p0, Lcom/custom/gboard/DynamicRuleEngine;->rectPopupLayoutId:I
    :try_end_pop2
    .catchall {:try_start_pop2 .. :try_end_pop2} :done

    :done
    return-void
.end method

.method private scanSoftKeyDefaults(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;[Z)V
    .locals 5

    if-nez p1, :chk_lbl
    return-void

    :chk_lbl
    const/4 v0, 0x0
    aget-boolean v1, p2, v0
    if-nez v1, :chk_pop
    iget-object v0, p1, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->k:[I
    iget-object v1, p1, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->j:Lasrk;
    if-eqz v0, :chk_pop
    if-eqz v1, :chk_pop
    array-length v2, v0
    const/4 v3, 0x1
    if-ne v2, v3, :chk_pop
    invoke-virtual {v1}, Lasrk;->isEmpty()Z
    move-result v2
    if-nez v2, :chk_pop
    const/4 v2, 0x0
    aget v4, v0, v2
    if-eqz v4, :chk_pop
    iput v4, p0, Lcom/custom/gboard/DynamicRuleEngine;->defaultLabelId:I
    aput-boolean v3, p2, v2

    :chk_pop
    const/4 v0, 0x1
    aget-boolean v1, p2, v0
    if-nez v1, :done
    iget-object v0, p1, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->i:Lasrk;
    if-eqz v0, :done
    invoke-virtual {v0}, Lasrk;->size()I
    move-result v1
    const/4 v2, 0x0

    :act_loop
    if-ge v2, v1, :done
    invoke-virtual {v0, v2}, Lasrk;->get(I)Ljava/lang/Object;
    move-result-object v3
    check-cast v3, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    if-eqz v3, :next_act
    iget-object v4, v3, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->f:Lafqb;
    sget-object v3, Lafqb;->b:Lafqb;
    if-ne v4, v3, :next_act
    invoke-virtual {v0, v2}, Lasrk;->get(I)Ljava/lang/Object;
    move-result-object v3
    check-cast v3, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    iget v4, v3, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->j:I
    if-eqz v4, :next_act
    iput v4, p0, Lcom/custom/gboard/DynamicRuleEngine;->rectPopupLayoutId:I
    const/4 v0, 0x1
    aput-boolean v0, p2, v0
    return-void

    :next_act
    add-int/lit8 v2, v2, 0x1
    goto :act_loop

    :done
    return-void
.end method

.method private ensureDefaultsFromMapping(Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;)V
    .locals 11

    iget-boolean v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->mappingScanned:Z
    if-eqz v0, :chk_map
    return-void

    :chk_map
    if-nez p1, :get_arr
    return-void

    :get_arr
    const/4 v0, 0x1
    iput-boolean v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->mappingScanned:Z
    iget-object v0, p1, Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;->c:Landroid/util/SparseArray;
    if-nez v0, :loop_init
    return-void

    :loop_init
    const/4 v1, 0x2
    new-array v10, v1, [Z
    invoke-virtual {v0}, Landroid/util/SparseArray;->size()I
    move-result v1
    const/4 v2, 0x0

    :map_loop
    if-ge v2, v1, :done
    invoke-virtual {v0, v2}, Landroid/util/SparseArray;->valueAt(I)Ljava/lang/Object;
    move-result-object v3
    check-cast v3, Lafwj;
    if-eqz v3, :next_map
    iget-object v4, v3, Lafwj;->c:[J
    if-eqz v4, :next_map
    array-length v5, v4
    const/4 v6, 0x0

    :st_loop
    if-ge v6, v5, :next_map
    aget-wide v7, v4, v6
    invoke-virtual {v3, v7, v8}, Lafwj;->b(J)Ljava/lang/Object;
    move-result-object v9
    check-cast v9, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    invoke-direct {p0, v9, v10}, Lcom/custom/gboard/DynamicRuleEngine;->scanSoftKeyDefaults(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;[Z)V
    const/4 v7, 0x0
    aget-boolean v7, v10, v7
    if-eqz v7, :next_st
    const/4 v7, 0x1
    aget-boolean v7, v10, v7
    if-eqz v7, :next_st
    return-void

    :next_st
    add-int/lit8 v6, v6, 0x1
    goto :st_loop

    :next_map
    add-int/lit8 v2, v2, 0x1
    goto :map_loop

    :done
    return-void
.end method

.method private static readAssetString(Landroid/content/Context;Ljava/lang/String;)Ljava/lang/String;
    .locals 7

    const/4 v0, 0x0
    if-eqz p0, :ret_null
    if-eqz p1, :ret_null
    invoke-virtual {p1}, Ljava/lang/String;->isEmpty()Z
    move-result v1
    if-nez v1, :ret_null

    const/4 v1, 0x0
    :try_start
    invoke-virtual {p0}, Landroid/content/Context;->getAssets()Landroid/content/res/AssetManager;
    move-result-object v2
    new-instance v3, Ljava/lang/StringBuilder;
    const-string v4, "gl_dynamic/"
    invoke-direct {v3, v4}, Ljava/lang/StringBuilder;-><init>(Ljava/lang/String;)V
    invoke-virtual {v3, p1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    const-string v4, ".json"
    invoke-virtual {v3, v4}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    invoke-virtual {v3}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;
    move-result-object v3

    invoke-virtual {v2, v3}, Landroid/content/res/AssetManager;->open(Ljava/lang/String;)Ljava/io/InputStream;
    move-result-object v1

    new-instance v2, Ljava/io/ByteArrayOutputStream;
    invoke-direct {v2}, Ljava/io/ByteArrayOutputStream;-><init>()V
    const/16 v3, 0x1000
    new-array v3, v3, [B

    :loop
    invoke-virtual {v1, v3}, Ljava/io/InputStream;->read([B)I
    move-result v4
    const/4 v5, -0x1
    if-eq v4, v5, :done_read
    const/4 v5, 0x0
    invoke-virtual {v2, v3, v5, v4}, Ljava/io/ByteArrayOutputStream;->write([BII)V
    goto :loop

    :done_read
    invoke-virtual {v2}, Ljava/io/ByteArrayOutputStream;->toByteArray()[B
    move-result-object v4
    new-instance v5, Ljava/lang/String;
    const-string v6, "UTF-8"
    invoke-direct {v5, v4, v6}, Ljava/lang/String;-><init>([BLjava/lang/String;)V
    :try_end
    .catchall {:try_start .. :try_end} :catch_all

    :try_close1
    if-eqz v1, :ret_ok
    invoke-virtual {v1}, Ljava/io/InputStream;->close()V
    :try_close1_end
    .catchall {:try_close1 .. :try_close1_end} :catch_ignore1

    :catch_ignore1
    :ret_ok
    return-object v5

    :catch_all
    move-exception v2
    if-eqz v1, :ret_null
    :try_close2
    invoke-virtual {v1}, Ljava/io/InputStream;->close()V
    :try_close2_end
    .catchall {:try_close2 .. :try_close2_end} :catch_ignore2

    :catch_ignore2
    :ret_null
    return-object v0
.end method

.method private static parseStringArray(Lorg/json/JSONArray;)[Ljava/lang/String;
    .locals 4

    const/4 v0, 0x0
    if-nez p0, :has_arr
    return-object v0

    :has_arr
    invoke-virtual {p0}, Lorg/json/JSONArray;->length()I
    move-result v1
    if-nez v1, :non_empty
    return-object v0

    :non_empty
    new-array v0, v1, [Ljava/lang/String;
    const/4 v2, 0x0

    :loop
    if-ge v2, v1, :done
    const-string v3, ""
    invoke-virtual {p0, v2, v3}, Lorg/json/JSONArray;->optString(ILjava/lang/String;)Ljava/lang/String;
    move-result-object v3
    aput-object v3, v0, v2
    add-int/lit8 v2, v2, 0x1
    goto :loop

    :done
    return-object v0
.end method

.method private static smartUpper(Ljava/lang/String;)Ljava/lang/String;
    .locals 3

    if-eqz p0, :ret_p0
    invoke-virtual {p0}, Ljava/lang/String;->isEmpty()Z
    move-result v0
    if-nez v0, :ret_p0

    const-string v0, "@"
    invoke-virtual {p0, v0}, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z
    move-result v0
    if-nez v0, :ret_p0

    const-string v0, "?"
    invoke-virtual {p0, v0}, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z
    move-result v0
    if-nez v0, :ret_p0

    move-object v0, p0
    const/16 v1, 0xdf
    invoke-virtual {v0, v1}, Ljava/lang/String;->indexOf(I)I
    move-result v1
    if-ltz v1, :do_upper
    const-string v1, "\u00df"
    const-string v2, "\u1e9e"
    invoke-virtual {v0, v1, v2}, Ljava/lang/String;->replace(Ljava/lang/CharSequence;Ljava/lang/CharSequence;)Ljava/lang/String;
    move-result-object v0

    :do_upper
    sget-object v1, Ljava/util/Locale;->ROOT:Ljava/util/Locale;
    invoke-virtual {v0, v1}, Ljava/lang/String;->toUpperCase(Ljava/util/Locale;)Ljava/lang/String;
    move-result-object v0
    return-object v0

    :ret_p0
    return-object p0
.end method

.method private static smartUpperArray([Ljava/lang/String;)[Ljava/lang/String;
    .locals 4

    if-eqz p0, :ret_p0
    array-length v0, p0
    if-nez v0, :alloc
    return-object p0

    :alloc
    new-array v1, v0, [Ljava/lang/String;
    const/4 v2, 0x0

    :loop
    if-ge v2, v0, :done
    aget-object v3, p0, v2
    invoke-static {v3}, Lcom/custom/gboard/DynamicRuleEngine;->smartUpper(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v3
    aput-object v3, v1, v2
    add-int/lit8 v2, v2, 0x1
    goto :loop

    :done
    return-object v1

    :ret_p0
    return-object p0
.end method

.method private static parseOverride(Landroid/content/res/Resources;Ljava/lang/String;Lorg/json/JSONObject;)Lcom/custom/gboard/DynamicKeyOverride;
    .locals 12

    new-instance v0, Lcom/custom/gboard/DynamicKeyOverride;
    invoke-direct {v0}, Lcom/custom/gboard/DynamicKeyOverride;-><init>()V

    const-string v1, ""
    const-string v2, "view"
    invoke-virtual {p2, v2, v1}, Lorg/json/JSONObject;->optString(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v2
    iput-object v2, v0, Lcom/custom/gboard/DynamicKeyOverride;->viewName:Ljava/lang/String;

    const/4 v3, 0x0
    invoke-virtual {v2}, Ljava/lang/String;->isEmpty()Z
    move-result v4
    if-nez v4, :no_view_id
    if-eqz p0, :chk_view_id_int

    if-eqz p1, :try_gboard_pkg
    invoke-virtual {p1}, Ljava/lang/String;->isEmpty()Z
    move-result v4
    if-nez v4, :try_gboard_pkg
    const-string v4, "id"
    invoke-virtual {p0, v2, v4, p1}, Landroid/content/res/Resources;->getIdentifier(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I
    move-result v3

    :try_gboard_pkg
    if-nez v3, :chk_view_id_int
    const-string v4, "com.google.android.inputmethod.latin"
    invoke-virtual {v4, p1}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v5
    if-nez v5, :chk_view_id_int
    const-string v5, "id"
    invoke-virtual {p0, v2, v5, v4}, Landroid/content/res/Resources;->getIdentifier(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I
    move-result v3

    :chk_view_id_int
    if-nez v3, :store_view_id
    const-string v4, "view_id"
    invoke-virtual {p2, v4, v3}, Lorg/json/JSONObject;->optInt(Ljava/lang/String;I)I
    move-result v3

    :store_view_id
    iput v3, v0, Lcom/custom/gboard/DynamicKeyOverride;->viewId:I

    :no_view_id
    const-string v2, "press"
    invoke-virtual {p2, v2, v1}, Lorg/json/JSONObject;->optString(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v2
    invoke-virtual {v2}, Ljava/lang/String;->isEmpty()Z
    move-result v3
    if-eqz v3, :has_press
    const-string v2, "char"
    invoke-virtual {p2, v2, v1}, Lorg/json/JSONObject;->optString(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v2

    :has_press
    iput-object v2, v0, Lcom/custom/gboard/DynamicKeyOverride;->press:Ljava/lang/String;

    const-string v3, "label"
    invoke-virtual {p2, v3, v1}, Lorg/json/JSONObject;->optString(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v3
    invoke-virtual {v3}, Ljava/lang/String;->isEmpty()Z
    move-result v4
    if-eqz v4, :lbl_from_raw
    move-object v4, v2
    goto :store_lbl

    :lbl_from_raw
    move-object v4, v3

    :store_lbl
    iput-object v4, v0, Lcom/custom/gboard/DynamicKeyOverride;->label:Ljava/lang/String;

    const-string v5, "shift_press"
    invoke-virtual {p2, v5, v1}, Lorg/json/JSONObject;->optString(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v5
    invoke-virtual {v5}, Ljava/lang/String;->isEmpty()Z
    move-result v6
    if-eqz v6, :has_raw_spress
    const-string v5, "shift_char"
    invoke-virtual {p2, v5, v1}, Lorg/json/JSONObject;->optString(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v5

    :has_raw_spress
    invoke-virtual {v5}, Ljava/lang/String;->isEmpty()Z
    move-result v6
    if-nez v6, :auto_spress
    move-object v6, v5
    goto :store_spress

    :auto_spress
    invoke-static {v2}, Lcom/custom/gboard/DynamicRuleEngine;->smartUpper(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v6

    :store_spress
    iput-object v6, v0, Lcom/custom/gboard/DynamicKeyOverride;->shiftPress:Ljava/lang/String;

    const-string v7, "shift_label"
    invoke-virtual {p2, v7, v1}, Lorg/json/JSONObject;->optString(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v7
    invoke-virtual {v7}, Ljava/lang/String;->isEmpty()Z
    move-result v8
    if-nez v8, :chk_auto_slbl
    move-object v8, v7
    goto :store_slbl

    :chk_auto_slbl
    invoke-virtual {v5}, Ljava/lang/String;->isEmpty()Z
    move-result v8
    if-nez v8, :try_upper_lbl
    invoke-virtual {v3}, Ljava/lang/String;->isEmpty()Z
    move-result v8
    if-eqz v8, :try_upper_lbl
    move-object v8, v6
    goto :store_slbl

    :try_upper_lbl
    invoke-virtual {v4}, Ljava/lang/String;->isEmpty()Z
    move-result v8
    if-nez v8, :slbl_fallback
    invoke-static {v4}, Lcom/custom/gboard/DynamicRuleEngine;->smartUpper(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v8
    invoke-virtual {v8}, Ljava/lang/String;->isEmpty()Z
    move-result v9
    if-eqz v9, :store_slbl

    :slbl_fallback
    move-object v8, v6

    :store_slbl
    iput-object v8, v0, Lcom/custom/gboard/DynamicKeyOverride;->shiftLabel:Ljava/lang/String;

    const-string v11, "popups"
    invoke-virtual {p2, v11}, Lorg/json/JSONObject;->optJSONArray(Ljava/lang/String;)Lorg/json/JSONArray;
    move-result-object v11
    if-nez v11, :parse_pop
    const-string v11, "popup"
    invoke-virtual {p2, v11}, Lorg/json/JSONObject;->optJSONArray(Ljava/lang/String;)Lorg/json/JSONArray;
    move-result-object v11

    :parse_pop
    invoke-static {v11}, Lcom/custom/gboard/DynamicRuleEngine;->parseStringArray(Lorg/json/JSONArray;)[Ljava/lang/String;
    move-result-object v9
    iput-object v9, v0, Lcom/custom/gboard/DynamicKeyOverride;->popups:[Ljava/lang/String;

    const-string v11, "popup_labels"
    invoke-virtual {p2, v11}, Lorg/json/JSONObject;->optJSONArray(Ljava/lang/String;)Lorg/json/JSONArray;
    move-result-object v11
    invoke-static {v11}, Lcom/custom/gboard/DynamicRuleEngine;->parseStringArray(Lorg/json/JSONArray;)[Ljava/lang/String;
    move-result-object v8
    iput-object v8, v0, Lcom/custom/gboard/DynamicKeyOverride;->popupLabels:[Ljava/lang/String;

    const-string v11, "shift_popups"
    invoke-virtual {p2, v11}, Lorg/json/JSONObject;->optJSONArray(Ljava/lang/String;)Lorg/json/JSONArray;
    move-result-object v11
    if-nez v11, :parse_spop
    const-string v11, "shift_popup"
    invoke-virtual {p2, v11}, Lorg/json/JSONObject;->optJSONArray(Ljava/lang/String;)Lorg/json/JSONArray;
    move-result-object v11

    :parse_spop
    invoke-static {v11}, Lcom/custom/gboard/DynamicRuleEngine;->parseStringArray(Lorg/json/JSONArray;)[Ljava/lang/String;
    move-result-object v10
    const/4 v5, 0x0
    if-eqz v10, :chk_auto_spop
    const/4 v5, 0x1
    goto :store_spop

    :chk_auto_spop
    if-eqz v9, :store_spop
    invoke-static {v9}, Lcom/custom/gboard/DynamicRuleEngine;->smartUpperArray([Ljava/lang/String;)[Ljava/lang/String;
    move-result-object v10

    :store_spop
    iput-object v10, v0, Lcom/custom/gboard/DynamicKeyOverride;->shiftPopups:[Ljava/lang/String;

    const-string v11, "shift_popup_labels"
    invoke-virtual {p2, v11}, Lorg/json/JSONObject;->optJSONArray(Ljava/lang/String;)Lorg/json/JSONArray;
    move-result-object v11
    invoke-static {v11}, Lcom/custom/gboard/DynamicRuleEngine;->parseStringArray(Lorg/json/JSONArray;)[Ljava/lang/String;
    move-result-object v6
    if-nez v6, :store_spop_lbls
    if-eqz v8, :store_spop_lbls
    if-nez v5, :store_spop_lbls
    invoke-static {v8}, Lcom/custom/gboard/DynamicRuleEngine;->smartUpperArray([Ljava/lang/String;)[Ljava/lang/String;
    move-result-object v6

    :store_spop_lbls
    iput-object v6, v0, Lcom/custom/gboard/DynamicKeyOverride;->shiftPopupLabels:[Ljava/lang/String;

    return-object v0
.end method

.method private static parseRule(Landroid/content/res/Resources;Ljava/lang/String;Lorg/json/JSONObject;)Lcom/custom/gboard/DynamicRule;
    .locals 6

    new-instance v0, Lcom/custom/gboard/DynamicRule;
    invoke-direct {v0}, Lcom/custom/gboard/DynamicRule;-><init>()V
    if-nez p2, :has_obj
    return-object v0

    :has_obj
    const-string v1, ""
    const-string v2, "when_mode"
    invoke-virtual {p2, v2, v1}, Lorg/json/JSONObject;->optString(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v2
    iput-object v2, v0, Lcom/custom/gboard/DynamicRule;->whenMode:Ljava/lang/String;

    const-string v2, "suffix"
    invoke-virtual {p2, v2, v1}, Lorg/json/JSONObject;->optString(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1
    iput-object v1, v0, Lcom/custom/gboard/DynamicRule;->suffix:Ljava/lang/String;

    const-string v1, "keys"
    invoke-virtual {p2, v1}, Lorg/json/JSONObject;->optJSONArray(Ljava/lang/String;)Lorg/json/JSONArray;
    move-result-object v1
    if-nez v1, :has_keys
    return-object v0

    :has_keys
    invoke-virtual {v1}, Lorg/json/JSONArray;->length()I
    move-result v2
    new-array v3, v2, [Lcom/custom/gboard/DynamicKeyOverride;
    const/4 v4, 0x0

    :loop
    if-ge v4, v2, :done_keys
    invoke-virtual {v1, v4}, Lorg/json/JSONArray;->optJSONObject(I)Lorg/json/JSONObject;
    move-result-object v5
    if-eqz v5, :next
    invoke-static {p0, p1, v5}, Lcom/custom/gboard/DynamicRuleEngine;->parseOverride(Landroid/content/res/Resources;Ljava/lang/String;Lorg/json/JSONObject;)Lcom/custom/gboard/DynamicKeyOverride;
    move-result-object v5
    aput-object v5, v3, v4

    :next
    add-int/lit8 v4, v4, 0x1
    goto :loop

    :done_keys
    iput-object v3, v0, Lcom/custom/gboard/DynamicRule;->overrides:[Lcom/custom/gboard/DynamicKeyOverride;
    return-object v0
.end method

.method private loadRules(Landroid/content/Context;Ljava/lang/String;)[Lcom/custom/gboard/DynamicRule;
    .locals 9

    const/4 v8, 0x0
    new-array v8, v8, [Lcom/custom/gboard/DynamicRule;

    invoke-static {p1, p2}, Lcom/custom/gboard/DynamicRuleEngine;->readAssetString(Landroid/content/Context;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    if-nez v0, :has_json
    return-object v8

    :has_json
    :try_start
    new-instance v1, Lorg/json/JSONObject;
    invoke-direct {v1, v0}, Lorg/json/JSONObject;-><init>(Ljava/lang/String;)V

    const-string v2, "reset_on_space"
    const/4 v3, 0x1
    invoke-virtual {v1, v2, v3}, Lorg/json/JSONObject;->optBoolean(Ljava/lang/String;Z)Z
    move-result v2
    iput-boolean v2, p0, Lcom/custom/gboard/DynamicRuleEngine;->resetOnSpace:Z

    const-string v2, "reset_on_enter"
    invoke-virtual {v1, v2, v3}, Lorg/json/JSONObject;->optBoolean(Ljava/lang/String;Z)Z
    move-result v2
    iput-boolean v2, p0, Lcom/custom/gboard/DynamicRuleEngine;->resetOnEnter:Z

    const-string v2, "clear_mode_on_type"
    invoke-virtual {v1, v2, v3}, Lorg/json/JSONObject;->optBoolean(Ljava/lang/String;Z)Z
    move-result v2
    iput-boolean v2, p0, Lcom/custom/gboard/DynamicRuleEngine;->clearModeOnType:Z

    const-string v2, "rules"
    invoke-virtual {v1, v2}, Lorg/json/JSONObject;->optJSONArray(Ljava/lang/String;)Lorg/json/JSONArray;
    move-result-object v1
    if-nez v1, :has_rules_arr
    return-object v8

    :has_rules_arr
    invoke-virtual {p1}, Landroid/content/Context;->getResources()Landroid/content/res/Resources;
    move-result-object v2
    invoke-virtual {p1}, Landroid/content/Context;->getPackageName()Ljava/lang/String;
    move-result-object v3

    invoke-virtual {v1}, Lorg/json/JSONArray;->length()I
    move-result v4
    new-array v5, v4, [Lcom/custom/gboard/DynamicRule;
    const/4 v6, 0x0

    :rule_loop
    if-ge v6, v4, :done_rules
    invoke-virtual {v1, v6}, Lorg/json/JSONArray;->optJSONObject(I)Lorg/json/JSONObject;
    move-result-object v7
    invoke-static {v2, v3, v7}, Lcom/custom/gboard/DynamicRuleEngine;->parseRule(Landroid/content/res/Resources;Ljava/lang/String;Lorg/json/JSONObject;)Lcom/custom/gboard/DynamicRule;
    move-result-object v7
    aput-object v7, v5, v6
    add-int/lit8 v6, v6, 0x1
    goto :rule_loop

    :done_rules
    return-object v5
    :try_end
    .catchall {:try_start .. :try_end} :catch_parse

    :catch_parse
    move-exception v0
    return-object v8
.end method

.method public static isTriggerAction(Lafqb;)Z
    .locals 2

    const/4 v0, 0x0
    if-nez p0, :chk
    return v0

    :chk
    sget-object v1, Lafqb;->a:Lafqb;
    if-eq p0, v1, :yes
    sget-object v1, Lafqb;->b:Lafqb;
    if-eq p0, v1, :yes
    sget-object v1, Lafqb;->c:Lafqb;
    if-eq p0, v1, :yes
    sget-object v1, Lafqb;->d:Lafqb;
    if-eq p0, v1, :yes
    sget-object v1, Lafqb;->e:Lafqb;
    if-eq p0, v1, :yes
    sget-object v1, Lafqb;->f:Lafqb;
    if-eq p0, v1, :yes
    sget-object v1, Lafqb;->g:Lafqb;
    if-eq p0, v1, :yes
    return v0

    :yes
    const/4 v0, 0x1
    return v0
.end method

.method public static isModeToggleData(Ljava/lang/Object;)Z
    .locals 2

    instance-of v0, p0, Ljava/lang/String;
    if-eqz v0, :no
    check-cast p0, Ljava/lang/String;
    const-string v1, "@gl_mode:"
    invoke-virtual {p0, v1}, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z
    move-result v0
    return v0

    :no
    const/4 v0, 0x0
    return v0
.end method

.method public static extractModeName(Ljava/lang/String;)Ljava/lang/String;
    .locals 1

    const/16 v0, 0x9
    invoke-virtual {p0, v0}, Ljava/lang/String;->substring(I)Ljava/lang/String;
    move-result-object v0
    return-object v0
.end method

.method public static readTextBeforeCursorSafe(Landroid/content/Context;Ljava/lang/String;)Ljava/lang/String;
    .locals 5

    const/4 v0, 0x0
    move-object v1, p0

    :unwrap_loop
    if-eqz v1, :ret_fallback
    const/4 v2, 0x6
    if-ge v0, v2, :ret_fallback
    instance-of v2, v1, Landroid/inputmethodservice/InputMethodService;
    if-eqz v2, :try_unwrap

    move-object v2, p1
    :try_ic
    check-cast v1, Landroid/inputmethodservice/InputMethodService;
    invoke-virtual {v1}, Landroid/inputmethodservice/InputMethodService;->getCurrentInputConnection()Landroid/view/inputmethod/InputConnection;
    move-result-object v3
    if-eqz v3, :ret_val
    const/16 v4, 0x20
    const/4 v0, 0x0
    invoke-interface {v3, v4, v0}, Landroid/view/inputmethod/InputConnection;->getTextBeforeCursor(II)Ljava/lang/CharSequence;
    move-result-object v3
    if-eqz v3, :ret_val
    invoke-interface {v3}, Ljava/lang/CharSequence;->toString()Ljava/lang/String;
    move-result-object v2
    :try_ic_end
    .catchall {:try_ic .. :try_ic_end} :catch_ic

    :ret_val
    return-object v2

    :catch_ic
    move-exception v0
    return-object p1

    :try_unwrap
    instance-of v2, v1, Landroid/content/ContextWrapper;
    if-eqz v2, :ret_fallback
    check-cast v1, Landroid/content/ContextWrapper;
    invoke-virtual {v1}, Landroid/content/ContextWrapper;->getBaseContext()Landroid/content/Context;
    move-result-object v1
    add-int/lit8 v0, v0, 0x1
    goto :unwrap_loop

    :ret_fallback
    return-object p1
.end method

.method private static getIgnoredCommandKeyCodes()[I
    .locals 5

    sget-object v0, Lcom/custom/gboard/DynamicRuleEngine;->sIgnoredCommandKeyCodes:[I
    if-eqz v0, :build
    return-object v0

    :build
    const/16 v0, 0x8
    new-array v1, v0, [Ljava/lang/String;
    const/4 v2, 0x0
    const-string v3, "SWITCH_KEYBOARD"
    aput-object v3, v1, v2
    const/4 v2, 0x1
    const-string v3, "SWITCH_TO_NON_PRIME_KEYBOARD"
    aput-object v3, v1, v2
    const/4 v2, 0x2
    const-string v3, "SWITCH_TO_NEXT_LANGUAGE"
    aput-object v3, v1, v2
    const/4 v2, 0x3
    const-string v3, "SHOW_SYSTEM_IME_PICKER"
    aput-object v3, v1, v2
    const/4 v2, 0x4
    const-string v3, "LAUNCH_VOICE_IME"
    aput-object v3, v1, v2
    const/4 v2, 0x5
    const-string v3, "LAUNCH_PREFERENCE_ACTIVITY"
    aput-object v3, v1, v2
    const/4 v2, 0x6
    const-string v3, "SWITCH_TO_ONE_HANDED_MODE"
    aput-object v3, v1, v2
    const/4 v2, 0x7
    const-string v3, "SWITCH_SUB_CATEGORY"
    aput-object v3, v1, v2

    new-array v2, v0, [I
    const/4 v3, 0x0

    :loop
    if-ge v3, v0, :done
    :try_start
    aget-object v4, v1, v3
    invoke-static {v4}, Lafrv;->f(Ljava/lang/String;)I
    move-result v4
    :try_end
    .catchall {:try_start .. :try_end} :err
    goto :store

    :err
    const/4 v4, 0x0

    :store
    aput v4, v2, v3
    add-int/lit8 v3, v3, 0x1
    goto :loop

    :done
    sput-object v2, Lcom/custom/gboard/DynamicRuleEngine;->sIgnoredCommandKeyCodes:[I
    return-object v2
.end method

.method private static isIgnoredKeyCode(I)Z
    .locals 5

    const/16 v0, 0x3b
    const/4 v1, 0x1
    if-eq p0, v0, :yes
    const/16 v0, 0x3c
    if-eq p0, v0, :yes
    const/16 v0, -0x2753
    if-eq p0, v0, :yes
    const/16 v0, 0x71
    if-lt p0, v0, :chk_dpad
    const/16 v0, 0x76
    if-gt p0, v0, :chk_dpad
    return v1

    :chk_dpad
    const/16 v0, 0x13
    if-lt p0, v0, :chk_cmds
    const/16 v0, 0x16
    if-gt p0, v0, :chk_cmds
    return v1

    :chk_cmds
    invoke-static {}, Lcom/custom/gboard/DynamicRuleEngine;->getIgnoredCommandKeyCodes()[I
    move-result-object v0
    array-length v2, v0
    const/4 v3, 0x0

    :loop
    if-ge v3, v2, :no
    aget v4, v0, v3
    if-eqz v4, :next
    if-ne p0, v4, :next
    return v1

    :next
    add-int/lit8 v3, v3, 0x1
    goto :loop

    :no
    const/4 v0, 0x0
    return v0

    :yes
    return v1
.end method

.method public static isTextInputKey(ILjava/lang/Object;)Z
    .locals 3

    const/16 v0, 0x3e
    const/4 v1, 0x1
    if-eq p0, v0, :yes
    const/16 v0, 0x42
    if-ne p0, v0, :chk_del
    return v1

    :chk_del
    const/16 v0, 0x43
    const/4 v2, 0x0
    if-eq p0, v0, :no
    const/16 v0, -0x2795
    if-eq p0, v0, :no
    const/16 v0, -0x2724
    if-eq p0, v0, :no
    invoke-static {p0}, Lcom/custom/gboard/DynamicRuleEngine;->isIgnoredKeyCode(I)Z
    move-result v0
    if-eqz v0, :chk_data
    return v2

    :chk_data
    instance-of v0, p1, Ljava/lang/CharSequence;
    if-eqz v0, :chk_hw
    check-cast p1, Ljava/lang/CharSequence;
    invoke-interface {p1}, Ljava/lang/CharSequence;->toString()Ljava/lang/String;
    move-result-object v0
    invoke-static {v0}, Lcom/custom/gboard/DynamicRuleEngine;->isModeToggleData(Ljava/lang/Object;)Z
    move-result v1
    if-nez v1, :no
    const-string v1, "@gl_studio:"
    invoke-virtual {v0, v1}, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z
    move-result v1
    if-eqz v1, :chk_non_empty
    return v2

    :chk_non_empty
    invoke-virtual {v0}, Ljava/lang/String;->isEmpty()Z
    move-result v0
    xor-int/lit8 v0, v0, 0x1
    return v0

    :chk_hw
    const/4 v0, 0x7
    if-lt p0, v0, :chk_alpha
    const/16 v0, 0x10
    if-le p0, v0, :yes

    :chk_alpha
    const/16 v0, 0x1d
    if-lt p0, v0, :no
    const/16 v0, 0x36
    if-gt p0, v0, :no
    return v1

    :yes
    return v1

    :no
    return v2
.end method

.method public static advanceContext(Ljava/lang/String;Lafru;ZZ)Ljava/lang/String;
    .locals 5

    iget v0, p1, Lafru;->d:I
    iget-object v1, p1, Lafru;->f:Ljava/lang/Object;
    const-string v2, ""

    const/16 v3, 0x43
    if-ne v0, v3, :chk_clear
    invoke-virtual {p0}, Ljava/lang/String;->isEmpty()Z
    move-result v3
    if-eqz v3, :do_del
    return-object v2

    :do_del
    invoke-virtual {p0}, Ljava/lang/String;->length()I
    move-result v3
    const/4 v4, -0x1
    invoke-virtual {p0, v3, v4}, Ljava/lang/String;->offsetByCodePoints(II)I
    move-result v3
    const/4 v4, 0x0
    invoke-virtual {p0, v4, v3}, Ljava/lang/String;->substring(II)Ljava/lang/String;
    move-result-object v2
    return-object v2

    :chk_clear
    const/16 v3, -0x2795
    if-eq v0, v3, :ret_empty
    const/16 v3, -0x2724
    if-eq v0, v3, :ret_empty

    const/16 v3, 0x42
    if-ne v0, v3, :chk_space
    if-eqz p3, :ret_null
    return-object v2

    :chk_space
    const/16 v3, 0x3e
    if-ne v0, v3, :chk_ignored
    if-eqz p2, :append_space
    return-object v2

    :append_space
    const-string v3, " "
    goto :append_str

    :chk_ignored
    invoke-static {v0}, Lcom/custom/gboard/DynamicRuleEngine;->isIgnoredKeyCode(I)Z
    move-result v3
    if-eqz v3, :chk_data
    goto :ret_null

    :chk_data
    instance-of v3, v1, Ljava/lang/CharSequence;
    if-eqz v3, :chk_keycodes
    check-cast v1, Ljava/lang/CharSequence;
    invoke-interface {v1}, Ljava/lang/CharSequence;->toString()Ljava/lang/String;
    move-result-object v3
    invoke-virtual {v3}, Ljava/lang/String;->isEmpty()Z
    move-result v4
    if-nez v4, :chk_keycodes
    invoke-static {v3}, Lcom/custom/gboard/DynamicRuleEngine;->isModeToggleData(Ljava/lang/Object;)Z
    move-result v4
    if-nez v4, :ret_null
    const-string v4, "@gl_studio:"
    invoke-virtual {v3, v4}, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z
    move-result v4
    if-eqz v4, :chk_space_str
    goto :ret_null

    :chk_space_str
    if-eqz p2, :append_str
    const-string v4, " "
    invoke-virtual {v3, v4}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v4
    if-eqz v4, :append_str
    return-object v2

    :chk_keycodes
    const/4 v3, 0x7
    if-lt v0, v3, :chk_dpad
    const/16 v3, 0x10
    if-gt v0, v3, :chk_alpha_kc
    add-int/lit8 v3, v0, 0x29
    int-to-char v3, v3
    invoke-static {v3}, Ljava/lang/String;->valueOf(C)Ljava/lang/String;
    move-result-object v3
    goto :append_str

    :chk_alpha_kc
    const/16 v3, 0x1d
    if-lt v0, v3, :chk_dpad
    const/16 v3, 0x36
    if-gt v0, v3, :chk_dpad
    add-int/lit8 v3, v0, 0x44
    int-to-char v3, v3
    invoke-static {v3}, Ljava/lang/String;->valueOf(C)Ljava/lang/String;
    move-result-object v3
    goto :append_str

    :chk_dpad
    const/16 v3, 0x13
    if-lt v0, v3, :ret_null
    const/16 v3, 0x16
    if-gt v0, v3, :ret_null
    return-object v2

    :ret_empty
    return-object v2

    :ret_null
    const/4 v2, 0x0
    return-object v2

    :append_str
    invoke-virtual {p0, v3}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v2
    invoke-virtual {v2}, Ljava/lang/String;->length()I
    move-result v3
    const/16 v4, 0x20
    if-le v3, v4, :ret_concat
    add-int/lit8 v3, v3, -0x20
    invoke-virtual {v2, v3}, Ljava/lang/String;->substring(I)Ljava/lang/String;
    move-result-object v2

    :ret_concat
    return-object v2
.end method

.method private static isAllLetters(Ljava/lang/String;)Z
    .locals 5

    invoke-virtual {p0}, Ljava/lang/String;->length()I
    move-result v0
    const/4 v1, 0x0
    if-nez v0, :loop_init
    return v1

    :loop_init
    const/4 v2, 0x0

    :loop
    if-ge v2, v0, :ret_true
    invoke-virtual {p0, v2}, Ljava/lang/String;->codePointAt(I)I
    move-result v3
    invoke-static {v3}, Ljava/lang/Character;->isLetter(I)Z
    move-result v4
    if-nez v4, :step
    return v1

    :step
    invoke-static {v3}, Ljava/lang/Character;->charCount(I)I
    move-result v3
    add-int/2addr v2, v3
    goto :loop

    :ret_true
    const/4 v0, 0x1
    return v0
.end method

.method private static buildPressAction(Lafqf;Lcom/google/android/libraries/inputmethod/metadata/ActionDef;Ljava/lang/String;Ljava/lang/String;)Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    .locals 6

    invoke-virtual {p0}, Lafqf;->k()V
    if-eqz p1, :no_orig_press
    invoke-virtual {p0, p1}, Lafqf;->i(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)V
    goto :chk_press_kind

    :no_orig_press
    sget-object v0, Lafqb;->a:Lafqb;
    iput-object v0, p0, Lafqf;->b:Lafqb;

    :chk_press_kind
    invoke-static {p2}, Lcom/custom/gboard/DynamicRuleEngine;->isAllLetters(Ljava/lang/String;)Z
    move-result v0
    if-eqz v0, :use_plain
    const/16 v0, -0x273b
    sget-object v1, Lafrt;->c:Lafrt;
    goto :mk_lists

    :use_plain
    const/16 v0, -0x2719
    sget-object v1, Lafrt;->d:Lafrt;

    :mk_lists
    new-instance v2, Ljava/util/ArrayList;
    const/4 v3, 0x1
    invoke-direct {v2, v3}, Ljava/util/ArrayList;-><init>(I)V
    new-instance v4, Lafru;
    const v5, 0x7fffffff
    invoke-direct {v4, v0, v1, p2, v5}, Lafru;-><init>(ILafrt;Ljava/lang/Object;I)V
    invoke-interface {v2, v4}, Ljava/util/List;->add(Ljava/lang/Object;)Z
    invoke-virtual {p0, v2}, Lafqf;->l(Ljava/util/List;)V

    if-eqz p1, :add_press_lbl_chk
    iget-object v0, p1, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->q:Lasrk;
    invoke-virtual {v0}, Lasrk;->isEmpty()Z
    move-result v0
    if-nez v0, :set_icons

    :add_press_lbl_chk
    move-object v0, p3
    if-eqz v0, :use_data_lbl
    invoke-virtual {v0}, Ljava/lang/String;->isEmpty()Z
    move-result v1
    if-eqz v1, :add_press_lbl

    :use_data_lbl
    move-object v0, p2

    :add_press_lbl
    new-instance v1, Ljava/util/ArrayList;
    invoke-direct {v1, v3}, Ljava/util/ArrayList;-><init>(I)V
    invoke-interface {v1, v0}, Ljava/util/List;->add(Ljava/lang/Object;)Z
    invoke-virtual {p0, v1}, Lafqf;->p(Ljava/util/List;)V

    :set_icons
    new-array v0, v3, [I
    invoke-virtual {p0, v0}, Lafqf;->o([I)V
    invoke-virtual {p0}, Lafqf;->c()Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    move-result-object v0
    if-eqz v0, :fallback
    return-object v0

    :fallback
    return-object p1
.end method

.method private static buildPopupAction(Lafqf;Lcom/google/android/libraries/inputmethod/metadata/ActionDef;[Ljava/lang/String;[Ljava/lang/String;I)Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    .locals 11

    invoke-virtual {p0}, Lafqf;->k()V
    if-eqz p1, :no_orig_lp
    invoke-virtual {p0, p1}, Lafqf;->i(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)V
    iget v0, p0, Lafqf;->h:I
    if-nez v0, :lp_layout_done
    if-eqz p4, :lp_layout_done
    iput p4, p0, Lafqf;->h:I
    goto :lp_layout_done

    :no_orig_lp
    sget-object v0, Lafqb;->b:Lafqb;
    iput-object v0, p0, Lafqf;->b:Lafqb;
    if-eqz p4, :lp_layout_done
    iput p4, p0, Lafqf;->h:I

    :lp_layout_done

    array-length v0, p2
    new-instance v1, Ljava/util/ArrayList;
    invoke-direct {v1, v0}, Ljava/util/ArrayList;-><init>(I)V
    new-instance v2, Ljava/util/ArrayList;
    invoke-direct {v2, v0}, Ljava/util/ArrayList;-><init>(I)V
    new-array v3, v0, [I

    if-eqz p3, :no_plbls
    array-length v10, p3
    goto :init_consts

    :no_plbls
    const/4 v10, 0x0

    :init_consts
    sget-object v4, Lafrt;->d:Lafrt;
    const/4 v5, 0x0
    const v6, 0x7fffffff
    const/16 v7, -0x2719

    :loop
    if-ge v5, v0, :apply_lists
    aget-object v8, p2, v5
    if-nez v8, :non_null_str
    const-string v8, ""

    :non_null_str
    new-instance v9, Lafru;
    invoke-direct {v9, v7, v4, v8, v6}, Lafru;-><init>(ILafrt;Ljava/lang/Object;I)V
    invoke-interface {v1, v9}, Ljava/util/List;->add(Ljava/lang/Object;)Z

    if-ge v5, v10, :use_data_lbl
    aget-object v9, p3, v5
    if-eqz v9, :use_data_lbl
    invoke-virtual {v9}, Ljava/lang/String;->isEmpty()Z
    move-result v9
    if-nez v9, :use_data_lbl
    aget-object v8, p3, v5

    :use_data_lbl
    invoke-interface {v2, v8}, Ljava/util/List;->add(Ljava/lang/Object;)Z
    add-int/lit8 v5, v5, 0x1
    goto :loop

    :apply_lists
    invoke-virtual {p0, v1}, Lafqf;->l(Ljava/util/List;)V
    invoke-virtual {p0, v2}, Lafqf;->p(Ljava/util/List;)V
    invoke-virtual {p0, v3}, Lafqf;->o([I)V

    invoke-virtual {p0}, Lafqf;->c()Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    move-result-object v0
    if-eqz v0, :fallback
    return-object v0

    :fallback
    return-object p1
.end method

.method private transformKey(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;Lcom/custom/gboard/DynamicKeyOverride;Z)Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    .locals 12

    if-eqz p3, :use_base
    iget-object v0, p2, Lcom/custom/gboard/DynamicKeyOverride;->shiftPress:Ljava/lang/String;
    iget-object v1, p2, Lcom/custom/gboard/DynamicKeyOverride;->shiftLabel:Ljava/lang/String;
    iget-object v2, p2, Lcom/custom/gboard/DynamicKeyOverride;->shiftPopups:[Ljava/lang/String;
    if-nez v2, :pop_ready
    iget-object v2, p2, Lcom/custom/gboard/DynamicKeyOverride;->popups:[Ljava/lang/String;
    goto :pop_ready

    :use_base
    iget-object v0, p2, Lcom/custom/gboard/DynamicKeyOverride;->press:Ljava/lang/String;
    iget-object v1, p2, Lcom/custom/gboard/DynamicKeyOverride;->label:Ljava/lang/String;
    iget-object v2, p2, Lcom/custom/gboard/DynamicKeyOverride;->popups:[Ljava/lang/String;

    :pop_ready
    iget-object v3, p0, Lcom/custom/gboard/DynamicRuleEngine;->jlu:Ljlu;
    iget-object v4, v3, Ljlu;->b:Lafvo;
    iget-object v3, v3, Ljlu;->c:Lafqf;

    invoke-virtual {v4}, Lafvo;->r()V
    invoke-virtual {v4, p1}, Lafvo;->l(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;)V
    invoke-virtual {v4}, Lafvo;->j()V
    invoke-virtual {v4}, Lafvo;->k()V

    # Rebuild labels preserving k[] IDs cleanly (or adding id 0 if base had none)
    iget-object v5, p1, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->j:Lasrk;
    iget-object v6, p1, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->k:[I
    if-eqz v5, :try_empty_lbl
    if-eqz v6, :try_empty_lbl

    invoke-virtual {v5}, Lasrk;->size()I
    move-result v7
    array-length v8, v6
    if-ge v8, v7, :lbl_bound_ok
    move v7, v8

    :lbl_bound_ok
    if-lez v7, :try_empty_lbl
    const/4 v8, 0x0
    aget v9, v6, v8
    invoke-virtual {v1}, Ljava/lang/String;->isEmpty()Z
    move-result v10
    if-eqz v10, :set_lbl0_str
    invoke-virtual {v5, v8}, Lasrk;->get(I)Ljava/lang/Object;
    move-result-object v10
    check-cast v10, Ljava/lang/CharSequence;
    invoke-virtual {v4, v9, v10}, Lafvo;->i(ILjava/lang/CharSequence;)V
    goto :after_lbl0

    :set_lbl0_str
    invoke-virtual {v4, v9, v1}, Lafvo;->i(ILjava/lang/CharSequence;)V

    :after_lbl0
    const/4 v8, 0x1

    :lbl_loop
    if-ge v8, v7, :rebuild_actions
    aget v9, v6, v8
    invoke-virtual {v5, v8}, Lasrk;->get(I)Ljava/lang/Object;
    move-result-object v10
    check-cast v10, Ljava/lang/CharSequence;
    invoke-virtual {v4, v9, v10}, Lafvo;->i(ILjava/lang/CharSequence;)V
    add-int/lit8 v8, v8, 0x1
    goto :lbl_loop

    :try_empty_lbl
    invoke-virtual {v1}, Ljava/lang/String;->isEmpty()Z
    move-result v8
    if-nez v8, :rebuild_actions
    iget v8, p0, Lcom/custom/gboard/DynamicRuleEngine;->defaultLabelId:I
    if-eqz v8, :rebuild_actions
    invoke-virtual {v4, v8, v1}, Lafvo;->i(ILjava/lang/CharSequence;)V

    :rebuild_actions
    iget-object v5, p1, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->i:Lasrk;
    invoke-virtual {v5}, Lasrk;->size()I
    move-result v6
    const/4 v7, 0x0
    const/4 v11, 0x0

    :act_loop
    if-ge v7, v6, :after_acts
    invoke-virtual {v5, v7}, Lasrk;->get(I)Ljava/lang/Object;
    move-result-object v8
    check-cast v8, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    iget-object v9, v8, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->f:Lafqb;

    sget-object v10, Lafqb;->a:Lafqb;
    if-ne v9, v10, :chk_lp
    or-int/lit8 v11, v11, 0x1
    invoke-virtual {v0}, Ljava/lang/String;->isEmpty()Z
    move-result v10
    if-nez v10, :add_act
    invoke-static {v3, v8, v0, v1}, Lcom/custom/gboard/DynamicRuleEngine;->buildPressAction(Lafqf;Lcom/google/android/libraries/inputmethod/metadata/ActionDef;Ljava/lang/String;Ljava/lang/String;)Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    move-result-object v8
    goto :add_act

    :chk_lp
    sget-object v10, Lafqb;->b:Lafqb;
    if-ne v9, v10, :add_act
    or-int/lit8 v11, v11, 0x2
    if-eqz v2, :add_act
    array-length v10, v2
    if-lez v10, :add_act
    if-eqz p3, :use_base_plbls
    iget-object v10, p2, Lcom/custom/gboard/DynamicKeyOverride;->shiftPopupLabels:[Ljava/lang/String;
    goto :call_build_lp

    :use_base_plbls
    iget-object v10, p2, Lcom/custom/gboard/DynamicKeyOverride;->popupLabels:[Ljava/lang/String;

    :call_build_lp
    iget v9, p0, Lcom/custom/gboard/DynamicRuleEngine;->rectPopupLayoutId:I
    invoke-static {v3, v8, v2, v10, v9}, Lcom/custom/gboard/DynamicRuleEngine;->buildPopupAction(Lafqf;Lcom/google/android/libraries/inputmethod/metadata/ActionDef;[Ljava/lang/String;[Ljava/lang/String;I)Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    move-result-object v8

    :add_act
    invoke-virtual {v4, v8}, Lafvo;->p(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)V
    add-int/lit8 v7, v7, 0x1
    goto :act_loop

    :after_acts
    and-int/lit8 v7, v11, 0x1
    if-nez v7, :chk_missing_lp
    invoke-virtual {v0}, Ljava/lang/String;->isEmpty()Z
    move-result v7
    if-nez v7, :chk_missing_lp
    const/4 v7, 0x0
    invoke-static {v3, v7, v0, v1}, Lcom/custom/gboard/DynamicRuleEngine;->buildPressAction(Lafqf;Lcom/google/android/libraries/inputmethod/metadata/ActionDef;Ljava/lang/String;Ljava/lang/String;)Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    move-result-object v7
    if-eqz v7, :chk_missing_lp
    invoke-virtual {v4, v7}, Lafvo;->p(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)V

    :chk_missing_lp
    if-eqz v2, :build_sk
    array-length v7, v2
    if-lez v7, :build_sk
    and-int/lit8 v7, v11, 0x2
    if-nez v7, :chk_popup_timing
    if-eqz p3, :miss_base_plbls
    iget-object v10, p2, Lcom/custom/gboard/DynamicKeyOverride;->shiftPopupLabels:[Ljava/lang/String;
    goto :build_missing_lp

    :miss_base_plbls
    iget-object v10, p2, Lcom/custom/gboard/DynamicKeyOverride;->popupLabels:[Ljava/lang/String;

    :build_missing_lp
    const/4 v7, 0x0
    iget v9, p0, Lcom/custom/gboard/DynamicRuleEngine;->rectPopupLayoutId:I
    invoke-static {v3, v7, v2, v10, v9}, Lcom/custom/gboard/DynamicRuleEngine;->buildPopupAction(Lafqf;Lcom/google/android/libraries/inputmethod/metadata/ActionDef;[Ljava/lang/String;[Ljava/lang/String;I)Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    move-result-object v7
    if-eqz v7, :chk_popup_timing
    invoke-virtual {v4, v7}, Lafvo;->p(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)V

    :chk_popup_timing
    iget-object v7, v4, Lafvo;->k:Lafvt;
    sget-object v8, Lafvt;->a:Lafvt;
    if-ne v7, v8, :build_sk
    sget-object v8, Lafvt;->b:Lafvt;
    iput-object v8, v4, Lafvo;->k:Lafvt;

    :build_sk
    invoke-virtual {v4}, Lafvo;->b()Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    move-result-object v0
    return-object v0
.end method

.method private matchOverrides(Ljava/lang/String;Ljava/lang/String;)Landroid/util/SparseArray;
    .locals 9

    new-instance v0, Landroid/util/SparseArray;
    invoke-direct {v0}, Landroid/util/SparseArray;-><init>()V

    iget-object v1, p0, Lcom/custom/gboard/DynamicRuleEngine;->rules:[Lcom/custom/gboard/DynamicRule;
    array-length v2, v1
    const/4 v3, 0x0

    :rule_loop
    if-ge v3, v2, :done
    aget-object v4, v1, v3

    iget-object v5, v4, Lcom/custom/gboard/DynamicRule;->whenMode:Ljava/lang/String;
    invoke-virtual {v5}, Ljava/lang/String;->isEmpty()Z
    move-result v6
    if-nez v6, :chk_suffix
    invoke-virtual {v5, p1}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v5
    if-nez v5, :chk_suffix
    goto :next_rule

    :chk_suffix
    iget-object v5, v4, Lcom/custom/gboard/DynamicRule;->suffix:Ljava/lang/String;
    invoke-virtual {v5}, Ljava/lang/String;->isEmpty()Z
    move-result v6
    if-nez v6, :collect_keys
    invoke-virtual {p2, v5}, Ljava/lang/String;->endsWith(Ljava/lang/String;)Z
    move-result v5
    if-nez v5, :collect_keys
    goto :next_rule

    :collect_keys
    iget-object v4, v4, Lcom/custom/gboard/DynamicRule;->overrides:[Lcom/custom/gboard/DynamicKeyOverride;
    array-length v5, v4
    const/4 v6, 0x0

    :key_loop
    if-ge v6, v5, :next_rule
    aget-object v7, v4, v6
    if-eqz v7, :next_key
    iget v8, v7, Lcom/custom/gboard/DynamicKeyOverride;->viewId:I
    if-eqz v8, :next_key
    invoke-virtual {v0, v8}, Landroid/util/SparseArray;->indexOfKey(I)I
    move-result v8
    if-gez v8, :next_key
    iget v8, v7, Lcom/custom/gboard/DynamicKeyOverride;->viewId:I
    invoke-virtual {v0, v8, v7}, Landroid/util/SparseArray;->put(ILjava/lang/Object;)V

    :next_key
    add-int/lit8 v6, v6, 0x1
    goto :key_loop

    :next_rule
    add-int/lit8 v3, v3, 0x1
    goto :rule_loop

    :done
    return-object v0
.end method

.method private static isShiftedState(J)Z
    .locals 4

    const-wide/16 v0, 0x1
    and-long v2, p0, v0
    const-wide/16 v0, 0x0
    cmp-long v2, v2, v0
    if-nez v2, :yes

    const-wide v0, 0x20000000000L
    and-long v2, p0, v0
    const-wide/16 v0, 0x0
    cmp-long v2, v2, v0
    if-eqz v2, :no

    :yes
    const/4 v0, 0x1
    return v0

    :no
    const/4 v0, 0x0
    return v0
.end method

.method private applyForView(Lafse;Lafwj;ILcom/custom/gboard/DynamicKeyOverride;)V
    .locals 9

    iget-object v0, p2, Lafwj;->c:[J
    array-length v1, v0
    const/4 v2, 0x0
    const/4 v8, 0x0

    :state_loop
    if-ge v2, v1, :after_loop
    aget-wide v4, v0, v2
    invoke-virtual {p2, v4, v5}, Lafwj;->b(J)Ljava/lang/Object;
    move-result-object v6
    check-cast v6, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    if-eqz v6, :next_state

    const-wide/16 v6, 0x0
    cmp-long v3, v4, v6
    if-nez v3, :chk_shifted
    invoke-virtual {p2, v4, v5}, Lafwj;->b(J)Ljava/lang/Object;
    move-result-object v6
    check-cast v6, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    const/4 v3, 0x0
    invoke-direct {p0, v6, p4, v3}, Lcom/custom/gboard/DynamicRuleEngine;->transformKey(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;Lcom/custom/gboard/DynamicKeyOverride;Z)Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    move-result-object v6
    goto :put_state

    :chk_shifted
    invoke-virtual {p2, v4, v5}, Lafwj;->b(J)Ljava/lang/Object;
    move-result-object v6
    check-cast v6, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    invoke-static {v4, v5}, Lcom/custom/gboard/DynamicRuleEngine;->isShiftedState(J)Z
    move-result v3
    if-eqz v3, :put_state

    const/4 v8, 0x1
    const/4 v3, 0x1
    invoke-direct {p0, v6, p4, v3}, Lcom/custom/gboard/DynamicRuleEngine;->transformKey(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;Lcom/custom/gboard/DynamicKeyOverride;Z)Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    move-result-object v6

    :put_state
    const/4 v7, 0x1
    new-array v7, v7, [J
    const/4 v3, 0x0
    aput-wide v4, v7, v3
    invoke-virtual {p1, p3, v6, v7}, Lafse;->e(ILcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;[J)V

    :next_state
    add-int/lit8 v2, v2, 0x1
    goto :state_loop

    :after_loop
    if-nez v8, :done
    const-wide/16 v4, 0x0
    invoke-virtual {p2, v4, v5}, Lafwj;->b(J)Ljava/lang/Object;
    move-result-object v6
    check-cast v6, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    if-eqz v6, :done
    const/4 v3, 0x1
    invoke-direct {p0, v6, p4, v3}, Lcom/custom/gboard/DynamicRuleEngine;->transformKey(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;Lcom/custom/gboard/DynamicKeyOverride;Z)Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    move-result-object v6
    const/4 v3, 0x2
    new-array v7, v3, [J
    const/4 v3, 0x0
    const-wide/16 v4, 0x1
    aput-wide v4, v7, v3
    const/4 v3, 0x1
    const-wide v4, 0x20000000000L
    aput-wide v4, v7, v3
    invoke-virtual {p1, p3, v6, v7}, Lafse;->e(ILcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;[J)V

    :done
    return-void
.end method

.method public apply(Laeok;Ljava/lang/String;Ljava/lang/String;)V
    .locals 7

    if-nez p1, :chk_base_map
    return-void

    :chk_base_map
    iget-object v0, p0, Lcom/custom/gboard/DynamicRuleEngine;->jlu:Ljlu;
    iget-object v1, v0, Ljlu;->e:Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;
    if-nez v1, :has_base_map
    iget-object v1, p1, Laeok;->a:Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;
    if-eqz v1, :ret_void
    iget-object v1, v1, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->i:Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;
    iput-object v1, v0, Ljlu;->e:Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;

    :has_base_map
    if-nez v1, :run_match

    :ret_void
    return-void

    :run_match
    invoke-direct {p0, v1}, Lcom/custom/gboard/DynamicRuleEngine;->ensureDefaultsFromMapping(Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;)V
    invoke-direct {p0, p2, p3}, Lcom/custom/gboard/DynamicRuleEngine;->matchOverrides(Ljava/lang/String;Ljava/lang/String;)Landroid/util/SparseArray;
    move-result-object v2
    invoke-virtual {v2}, Landroid/util/SparseArray;->size()I
    move-result v3
    if-nez v3, :apply_diff
    iget-boolean v4, p0, Lcom/custom/gboard/DynamicRuleEngine;->hasActiveOverride:Z
    if-eqz v4, :skip_restore
    const/4 v4, 0x0
    iput-boolean v4, p0, Lcom/custom/gboard/DynamicRuleEngine;->hasActiveOverride:Z
    invoke-virtual {p1, v1}, Laeok;->i(Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;)V

    :skip_restore
    return-void

    :apply_diff
    iget-object v0, v0, Ljlu;->d:Lafse;
    invoke-virtual {v0}, Lafse;->g()V
    iget-object v1, v1, Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;->c:Landroid/util/SparseArray;
    const/4 v4, 0x0

    :ov_loop
    if-ge v4, v3, :commit_map
    invoke-virtual {v2, v4}, Landroid/util/SparseArray;->keyAt(I)I
    move-result v5
    invoke-virtual {v2, v4}, Landroid/util/SparseArray;->valueAt(I)Ljava/lang/Object;
    move-result-object v6
    check-cast v6, Lcom/custom/gboard/DynamicKeyOverride;

    invoke-virtual {v1, v5}, Landroid/util/SparseArray;->get(I)Ljava/lang/Object;
    move-result-object p2
    check-cast p2, Lafwj;
    if-eqz p2, :next_ov
    invoke-direct {p0, v0, p2, v5, v6}, Lcom/custom/gboard/DynamicRuleEngine;->applyForView(Lafse;Lafwj;ILcom/custom/gboard/DynamicKeyOverride;)V

    :next_ov
    add-int/lit8 v4, v4, 0x1
    goto :ov_loop

    :commit_map
    invoke-virtual {v0}, Lafse;->a()Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;
    move-result-object v0
    const/4 v4, 0x1
    iput-boolean v4, p0, Lcom/custom/gboard/DynamicRuleEngine;->hasActiveOverride:Z
    invoke-virtual {p1, v0}, Laeok;->i(Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;)V
    return-void
.end method
