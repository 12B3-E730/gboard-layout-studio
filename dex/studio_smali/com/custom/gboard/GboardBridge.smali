.class public final Lcom/custom/gboard/GboardBridge;
.super Ljava/lang/Object;
.source "GboardBridge.smali"

# static fields
.field private static volatile sLastStockError:Ljava/lang/String;

# direct methods
.method private constructor <init>()V
    .locals 0

    invoke-direct {p0}, Ljava/lang/Object;-><init>()V
    return-void
.end method

.method public static resolveKeyCode(Ljava/lang/String;)I
    .locals 1

    if-nez p0, :try_lookup
    const/4 v0, 0x0
    return v0

    :try_lookup
    :try_start
    invoke-static {p0}, Lafrv;->f(Ljava/lang/String;)I
    move-result v0
    return v0
    :try_end
    .catchall {:try_start .. :try_end} :err

    :err
    const/4 v0, 0x0
    return v0
.end method

.method public static keyCodeName(I)Ljava/lang/String;
    .locals 1

    :try_start
    const/4 v0, 0x0
    invoke-static {p0, v0}, Lafrv;->g(ILjava/lang/String;)Ljava/lang/String;
    move-result-object v0
    return-object v0
    :try_end
    .catchall {:try_start .. :try_end} :err

    :err
    const/4 v0, 0x0
    return-object v0
.end method

.method public static parseKeyboardState(Ljava/lang/String;)J
    .locals 2

    if-nez p0, :try_parse
    const-wide/16 v0, 0x0
    return-wide v0

    :try_parse
    :try_start
    invoke-static {p0}, Lafuf;->b(Ljava/lang/String;)J
    move-result-wide v0
    return-wide v0
    :try_end
    .catchall {:try_start .. :try_end} :err

    :err
    const-wide/16 v0, 0x0
    return-wide v0
.end method

.method public static formatKeyboardState(J)Ljava/lang/String;
    .locals 1

    :try_start
    const/4 v0, 0x0
    invoke-static {p0, p1, v0}, Lafuf;->c(JLjava/lang/String;)Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :empty
    return-object v0
    :try_end
    .catchall {:try_start .. :try_end} :empty

    :empty
    const-string v0, ""
    return-object v0
.end method

.method private static parseActionType(Ljava/lang/String;)Lafqb;
    .locals 1

    if-nez p0, :try_enum
    sget-object v0, Lafqb;->a:Lafqb;
    return-object v0

    :try_enum
    :try_start
    invoke-static {p0}, Lafqb;->a(Ljava/lang/String;)Lafqb;
    move-result-object v0
    if-eqz v0, :fallback
    return-object v0
    :try_end
    .catchall {:try_start .. :try_end} :fallback

    :fallback
    sget-object v0, Lafqb;->a:Lafqb;
    return-object v0
.end method

.method private static parseIntention(Ljava/lang/String;)Lafrt;
    .locals 1

    if-eqz p0, :def_null
    const-string v0, "DECODE"
    invoke-virtual {v0, p0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z
    move-result v0
    if-nez v0, :ret_decode
    const-string v0, "D"
    invoke-virtual {v0, p0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z
    move-result v0
    if-nez v0, :ret_decode

    const-string v0, "COMMIT"
    invoke-virtual {v0, p0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z
    move-result v0
    if-nez v0, :ret_commit
    const-string v0, "C"
    invoke-virtual {v0, p0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z
    move-result v0
    if-eqz v0, :def_null

    :ret_commit
    sget-object v0, Lafrt;->d:Lafrt;
    return-object v0

    :ret_decode
    sget-object v0, Lafrt;->c:Lafrt;
    return-object v0

    :def_null
    const/4 v0, 0x0
    return-object v0
.end method

.method private static parsePopupTiming(Ljava/lang/String;)Lafvt;
    .locals 1

    if-eqz p0, :def_gest
    const-string v0, "ON_TOUCH"
    invoke-virtual {v0, p0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z
    move-result v0
    if-eqz v0, :chk_none
    sget-object v0, Lafvt;->b:Lafvt;
    return-object v0

    :chk_none
    const-string v0, "NONE"
    invoke-virtual {v0, p0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z
    move-result v0
    if-eqz v0, :def_gest
    sget-object v0, Lafvt;->a:Lafvt;
    return-object v0

    :def_gest
    sget-object v0, Lafvt;->c:Lafvt;
    return-object v0
.end method

.method private static parseSlideSensitivity(Ljava/lang/String;)Lafvu;
    .locals 1

    if-eqz p0, :def_normal
    const-string v0, "ABSOLUTE"
    invoke-virtual {v0, p0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z
    move-result v0
    if-eqz v0, :chk_hi
    sget-object v0, Lafvu;->a:Lafvu;
    return-object v0

    :chk_hi
    const-string v0, "HIGH"
    invoke-virtual {v0, p0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z
    move-result v0
    if-eqz v0, :chk_less
    sget-object v0, Lafvu;->b:Lafvu;
    return-object v0

    :chk_less
    const-string v0, "LESS"
    invoke-virtual {v0, p0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z
    move-result v0
    if-eqz v0, :chk_no
    sget-object v0, Lafvu;->d:Lafvu;
    return-object v0

    :chk_no
    const-string v0, "NO_SLIDE"
    invoke-virtual {v0, p0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z
    move-result v0
    if-eqz v0, :def_normal
    sget-object v0, Lafvu;->e:Lafvu;
    return-object v0

    :def_normal
    sget-object v0, Lafvu;->c:Lafvu;
    return-object v0
.end method

.method public static buildActionDef(Ljava/lang/String;[I[Ljava/lang/String;[Ljava/lang/Object;[Ljava/lang/String;[IIZZZ)Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    .locals 4

    new-instance v0, Lafqf;
    invoke-direct {v0}, Lafqf;-><init>()V
    invoke-virtual {v0}, Lafqf;->k()V

    invoke-static {p0}, Lcom/custom/gboard/GboardBridge;->parseActionType(Ljava/lang/String;)Lafqb;
    move-result-object v1
    iput-object v1, v0, Lafqf;->b:Lafqb;

    const/4 v1, 0x0
    if-eqz p2, :no_intents
    array-length v2, p2
    new-array v1, v2, [Lafrt;
    const/4 v3, 0x0
    :int_loop
    if-ge v3, v2, :no_intents
    aget-object p0, p2, v3
    invoke-static {p0}, Lcom/custom/gboard/GboardBridge;->parseIntention(Ljava/lang/String;)Lafrt;
    move-result-object p0
    aput-object p0, v1, v3
    add-int/lit8 v3, v3, 0x1
    goto :int_loop

    :no_intents
    invoke-virtual {v0, p1, v1, p3}, Lafqf;->m([I[Lafrt;[Ljava/lang/Object;)V

    if-eqz p4, :no_plbls
    invoke-static {p4}, Ljava/util/Arrays;->asList([Ljava/lang/Object;)Ljava/util/List;
    move-result-object v1
    invoke-virtual {v0, v1}, Lafqf;->p(Ljava/util/List;)V

    :no_plbls
    if-eqz p5, :no_picons
    invoke-virtual {v0, p5}, Lafqf;->o([I)V

    :no_picons
    iput p6, v0, Lafqf;->h:I
    iput-boolean p7, v0, Lafqf;->f:Z
    iput-boolean p8, v0, Lafqf;->g:Z
    iput-boolean p9, v0, Lafqf;->p:Z

    invoke-virtual {v0}, Lafqf;->c()Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    move-result-object v1
    return-object v1
.end method

.method public static buildSoftKeyDef(II[Lcom/google/android/libraries/inputmethod/metadata/ActionDef;[I[Ljava/lang/String;[I[ILjava/lang/String;Ljava/lang/String;ZZFILjava/lang/String;)Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    .locals 4

    new-instance v0, Lafvo;
    invoke-direct {v0}, Lafvo;-><init>()V
    invoke-virtual {v0}, Lafvo;->t()V

    iput p0, v0, Lafvo;->a:I
    iput p1, v0, Lafvo;->h:I

    if-eqz p2, :no_acts
    array-length v1, p2
    const/4 v2, 0x0
    :act_loop
    if-ge v2, v1, :no_acts
    aget-object v3, p2, v2
    if-eqz v3, :act_next
    invoke-virtual {v0, v3}, Lafvo;->p(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)V
    :act_next
    add-int/lit8 v2, v2, 0x1
    goto :act_loop

    :no_acts
    if-eqz p3, :no_lbls
    if-eqz p4, :no_lbls
    array-length v1, p3
    array-length v2, p4
    if-ge v2, v1, :lbl_cnt_ok
    move v1, v2
    :lbl_cnt_ok
    const/4 v2, 0x0
    :lbl_loop
    if-ge v2, v1, :no_lbls
    aget v3, p3, v2
    aget-object p0, p4, v2
    invoke-virtual {v0, v3, p0}, Lafvo;->i(ILjava/lang/CharSequence;)V
    add-int/lit8 v2, v2, 0x1
    goto :lbl_loop

    :no_lbls
    if-eqz p5, :no_icos
    if-eqz p6, :no_icos
    array-length v1, p5
    array-length v2, p6
    if-ge v2, v1, :ico_cnt_ok
    move v1, v2
    :ico_cnt_ok
    const/4 v2, 0x0
    :ico_loop
    if-ge v2, v1, :no_icos
    aget v3, p5, v2
    aget p0, p6, v2
    if-eqz p0, :ico_next
    invoke-virtual {v0, v3, p0}, Lafvo;->y(II)V
    :ico_next
    add-int/lit8 v2, v2, 0x1
    goto :ico_loop

    :no_icos
    invoke-static {p7}, Lcom/custom/gboard/GboardBridge;->parsePopupTiming(Ljava/lang/String;)Lafvt;
    move-result-object v1
    iput-object v1, v0, Lafvo;->k:Lafvt;

    invoke-static {p8}, Lcom/custom/gboard/GboardBridge;->parseSlideSensitivity(Ljava/lang/String;)Lafvu;
    move-result-object v1
    iput-object v1, v0, Lafvo;->l:Lafvu;

    iput-boolean p9, v0, Lafvo;->j:Z
    iput-boolean p10, v0, Lafvo;->r:Z
    iput p11, v0, Lafvo;->m:F
    move/from16 v1, p12
    iput v1, v0, Lafvo;->p:I
    move-object/from16 v1, p13
    iput-object v1, v0, Lafvo;->u:Ljava/lang/String;

    invoke-virtual {v0}, Lafvo;->b()Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    move-result-object v1
    return-object v1
.end method

.method public static createKeyMappingBuilder()Ljava/lang/Object;
    .locals 1

    new-instance v0, Lafse;
    invoke-direct {v0}, Lafse;-><init>()V
    invoke-virtual {v0}, Lafse;->g()V
    return-object v0
.end method

.method public static addKeyMapping(Ljava/lang/Object;ILcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;[J)V
    .locals 0

    if-eqz p0, :done
    if-eqz p2, :done
    if-eqz p3, :done
    check-cast p0, Lafse;
    invoke-virtual {p0, p1, p2, p3}, Lafse;->e(ILcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;[J)V

    :done
    return-void
.end method

.method public static finishKeyMapping(Ljava/lang/Object;)Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;
    .locals 0

    check-cast p0, Lafse;
    invoke-virtual {p0}, Lafse;->a()Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;
    move-result-object p0
    return-object p0
.end method

.method public static cloneBodyViewDef(Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;IILcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;[Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef$MotionEventHandlerInfo;)Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;
    .locals 10

    const/4 v3, 0x1
    const/4 v5, 0x1
    const/4 v6, 0x1
    sget-object v7, Lafuo;->d:Lafuo;

    if-eqz p0, :mk_def
    iget-boolean v3, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->d:Z
    iget-boolean v5, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->f:Z
    iget-boolean v6, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->g:Z
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->h:Lafuo;
    if-eqz v0, :mk_def
    move-object v7, v0

    :mk_def
    new-instance v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;
    sget-object v2, Lafuu;->b:Lafuu;
    move v1, p1
    move v4, p2
    move-object v8, p3
    move-object v9, p4
    invoke-direct/range {v0 .. v9}, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;-><init>(ILafuu;ZIZZLafuo;Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;[Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef$MotionEventHandlerInfo;)V
    return-object v0
.end method

.method public static buildKeyboardDef(Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;Ljava/lang/String;JFJLjava/lang/String;J[Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;)Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;
    .locals 25

    move-object/from16 v0, p0
    if-nez v0, :has_base
    const/4 v0, 0x0
    return-object v0

    :has_base
    new-instance v1, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;
    iget-object v2, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->e:Ljava/util/List;
    iget v4, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->g:I
    iget-object v13, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->m:Laftc;
    iget-object v14, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->n:Lafuk;
    iget v15, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->o:I
    iget v3, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->p:I
    iget-object v5, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->r:[I
    iget-wide v6, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->s:J
    iget-wide v8, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->t:J
    iget-object v10, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->u:Lasru;
    iget-object v11, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->v:Lasru;

    move/from16 v16, v3
    move-object/from16 v17, p10
    move-object/from16 v18, v5
    move-wide/from16 v19, v6
    move-wide/from16 v21, v8
    move-object/from16 v23, v10
    move-object/from16 v24, v11

    move-object/from16 v3, p1
    move-wide/from16 v5, p2
    move/from16 v7, p4
    move-wide/from16 v8, p5
    move-object/from16 v10, p7
    if-eqz v10, :zero_persist
    invoke-virtual {v10}, Ljava/lang/String;->isEmpty()Z
    move-result v11
    if-eqz v11, :keep_persist

    :zero_persist
    const-wide/16 v8, 0x0

    :keep_persist
    move-wide/from16 v11, p8

    invoke-direct/range {v1 .. v24}, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;-><init>(Ljava/util/List;Ljava/lang/String;IJFJLjava/lang/String;JLaftc;Lafuk;II[Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;[IJJLasru;Lasru;)V
    return-object v1
.end method

.method public static findBodyViewDef(Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;)Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;
    .locals 8

    if-eqz p0, :ret_null
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->q:[Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;
    if-eqz v0, :ret_null
    array-length v1, v0
    sget-object v2, Lafuu;->b:Lafuu;
    const/4 v3, 0x0
    const/4 v5, 0x0
    const/4 v6, 0x0
    :loop
    if-ge v3, v1, :after_loop
    aget-object v4, v0, v3
    if-eqz v4, :next
    iget-object v7, v4, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->c:Lafuu;
    if-ne v7, v2, :next
    if-nez v5, :chk_layout
    move-object v5, v4
    :chk_layout
    iget v7, v4, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->e:I
    if-eqz v7, :next
    if-nez v6, :chk_map
    move-object v6, v4
    :chk_map
    iget-object v7, v4, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->i:Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;
    if-eqz v7, :next
    return-object v4
    :next
    add-int/lit8 v3, v3, 0x1
    goto :loop

    :after_loop
    if-eqz v6, :chk_fb
    return-object v6
    :chk_fb
    return-object v5

    :ret_null
    const/4 v0, 0x0
    return-object v0
.end method

.method public static isBodyViewDef(Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;)Z
    .locals 2

    if-eqz p0, :ret_false
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->c:Lafuu;
    sget-object v1, Lafuu;->b:Lafuu;
    if-ne v0, v1, :ret_false
    const/4 v0, 0x1
    return v0

    :ret_false
    const/4 v0, 0x0
    return v0
.end method

.method public static findBodyViewDefIndex(Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;)I
    .locals 8

    if-eqz p0, :ret_neg
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;->q:[Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;
    if-eqz v0, :ret_neg
    array-length v1, v0
    sget-object v2, Lafuu;->b:Lafuu;
    const/4 v3, 0x0
    const/4 v5, -0x1
    const/4 v6, -0x1
    :loop
    if-ge v3, v1, :after_loop
    aget-object v4, v0, v3
    if-eqz v4, :next
    iget-object v7, v4, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->c:Lafuu;
    if-ne v7, v2, :next
    if-gez v5, :chk_layout
    move v5, v3
    :chk_layout
    iget v7, v4, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->e:I
    if-eqz v7, :next
    if-gez v6, :chk_map
    move v6, v3
    :chk_map
    iget-object v7, v4, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->i:Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;
    if-eqz v7, :next
    return v3
    :next
    add-int/lit8 v3, v3, 0x1
    goto :loop

    :after_loop
    if-ltz v6, :chk_fb
    return v6
    :chk_fb
    return v5

    :ret_neg
    const/4 v0, -0x1
    return v0
.end method

.method public static attachSoftKeyView(Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;I)V
    .locals 1

    if-eqz p0, :done
    if-nez p1, :bind
    :done
    return-void

    :bind
    invoke-virtual {p1, p0}, Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;->n(Lamrv;)V
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;->H:Lasjx;
    iput-object v0, p1, Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;->c:Lasjx;
    iget-boolean v0, p0, Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;->M:Z
    invoke-virtual {p1, v0}, Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;->m(Z)V
    const/4 v0, -0x1
    if-eq p2, v0, :no_put
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;->F:Landroid/util/SparseArray;
    invoke-virtual {v0, p2, p1}, Landroid/util/SparseArray;->put(ILjava/lang/Object;)V

    :no_put
    return-void
.end method

.method public static syncSoftKeyboardRatio(Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;)V
    .locals 0

    if-eqz p0, :done
    invoke-virtual {p0}, Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;->F()V

    :done
    return-void
.end method

.method public static getLastStockError()Ljava/lang/String;
    .locals 1

    sget-object v0, Lcom/custom/gboard/GboardBridge;->sLastStockError:Ljava/lang/String;
    if-nez v0, :ret
    const-string v0, ""

    :ret
    return-object v0
.end method

.method private static buildDefaultStockConditionMatcher(Landroid/content/Context;Ljava/lang/String;Ljava/lang/String;)Lamzl;
    .locals 4

    if-nez p0, :build
    const/4 v0, 0x0
    return-object v0

    :build
    new-instance v0, Lamzj;
    invoke-direct {v0, p0}, Lamzj;-><init>(Landroid/content/Context;)V

    if-eqz p1, :lang_fb
    invoke-virtual {p1}, Ljava/lang/String;->isEmpty()Z
    move-result v1
    if-eqz v1, :try_lang

    :lang_fb
    const-string p1, "en-US"

    :try_lang
    :try_lang_start
    invoke-static {p1}, Lajru;->g(Ljava/lang/String;)Lajru;
    move-result-object v1
    if-nez v1, :have_lang
    const-string v2, "en-US"
    invoke-static {v2}, Lajru;->g(Ljava/lang/String;)Lajru;
    move-result-object v1

    :have_lang
    if-eqz v1, :after_lang
    new-instance v2, Lamzc;
    invoke-direct {v2, v1}, Lamzc;-><init>(Lajru;)V
    invoke-virtual {v0, v2}, Lamzj;->c(Lamyn;)V
    invoke-virtual {v1}, Lajru;->G()Z
    move-result v2
    const-string v3, "rtl_layout"
    invoke-virtual {v0, v3, v2}, Lamzj;->d(Ljava/lang/String;Z)V
    :try_lang_end
    .catchall {:try_lang_start .. :try_lang_end} :catch_lang
    goto :after_lang

    :catch_lang
    move-exception v1

    :after_lang
    if-eqz p2, :var_fb
    invoke-virtual {p2}, Ljava/lang/String;->isEmpty()Z
    move-result v1
    if-eqz v1, :set_var

    :var_fb
    const-string p2, "qwerty"

    :set_var
    invoke-virtual {v0, p2}, Lamzj;->f(Ljava/lang/String;)V

    const/4 v1, 0x1
    invoke-virtual {v0, v1}, Lamzj;->e(I)V

    new-instance v2, Lamzm;
    const-string v1, "device"
    const-string v3, "phone"
    invoke-direct {v2, v1, v3}, Lamzm;-><init>(Ljava/lang/String;Ljava/lang/String;)V
    invoke-virtual {v0, v2}, Lamzj;->c(Lamyn;)V

    new-instance v2, Lamzm;
    const-string v1, "device_size"
    const-string v3, "normal"
    invoke-direct {v2, v1, v3}, Lamzm;-><init>(Ljava/lang/String;Ljava/lang/String;)V
    invoke-virtual {v0, v2}, Lamzj;->c(Lamyn;)V

    const/4 v1, 0x1
    const-string v2, "enable_secondary_symbols"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "show_secondary_digits"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "enable_popup_on_keypress"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "japanese_use_tri_state_mode"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V

    const/4 v1, 0x0
    const-string v2, "enable_korean_composition_mode"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "japanese_12keys_toggle_only"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "japanese_12keys_flick_only"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "japanese_12keys_use_qwerty_layout_for_alphabet"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "japanese_landscape_qwerty"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "zhuyin_use_staggered_layout"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "enable_number_row"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "split_with_duplicate_keys"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "enable_pk_simulator"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "enable_pk_simulator_setting"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "physical_keyboard"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V
    const-string v2, "free_cursor"
    invoke-virtual {v0, v2, v1}, Lamzj;->d(Ljava/lang/String;Z)V

    invoke-virtual {v0}, Lamzj;->a()Lamzl;
    move-result-object v0
    return-object v0
.end method

.method public static loadStockKeyboardDef(Landroid/content/Context;I)Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;
    .locals 3

    if-eqz p0, :ret_null
    if-nez p1, :run
    :ret_null
    const/4 v0, 0x0
    return-object v0

    :run
    const/4 v0, 0x1
    new-array v0, v0, [I
    const/4 v1, 0x0
    aput p1, v0, v1
    const-string v1, "en-US"
    const-string v2, "qwerty"
    invoke-static {p0, v0, v1, v2}, Lcom/custom/gboard/GboardBridge;->loadStockKeyboardDefChain(Landroid/content/Context;[ILjava/lang/String;Ljava/lang/String;)Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;
    move-result-object v0
    return-object v0
.end method

.method public static loadStockKeyboardDefChain(Landroid/content/Context;[I)Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;
    .locals 2

    const-string v0, "en-US"
    const-string v1, "qwerty"
    invoke-static {p0, p1, v0, v1}, Lcom/custom/gboard/GboardBridge;->loadStockKeyboardDefChain(Landroid/content/Context;[ILjava/lang/String;Ljava/lang/String;)Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;
    move-result-object v0
    return-object v0
.end method

.method public static loadStockKeyboardDefChain(Landroid/content/Context;[ILjava/lang/String;Ljava/lang/String;)Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;
    .locals 5

    const/4 v0, 0x0
    sput-object v0, Lcom/custom/gboard/GboardBridge;->sLastStockError:Ljava/lang/String;

    if-eqz p0, :ret_null
    if-eqz p1, :ret_null
    array-length v0, p1
    if-nez v0, :run
    :ret_null
    const/4 v0, 0x0
    return-object v0

    :run
    :try_start
    new-instance v1, Lafsw;
    invoke-direct {v1}, Lafsw;-><init>()V

    invoke-static {p0, p2, p3}, Lcom/custom/gboard/GboardBridge;->buildDefaultStockConditionMatcher(Landroid/content/Context;Ljava/lang/String;Ljava/lang/String;)Lamzl;
    move-result-object v4
    iput-object v4, v1, Lafsw;->v:Lamzl;

    const/4 v2, 0x0
    :loop
    if-ge v2, v0, :done
    aget v3, p1, v2
    if-eqz v3, :next
    invoke-virtual {v1, p0, v3}, Lafsw;->f(Landroid/content/Context;I)V
    :next
    add-int/lit8 v2, v2, 0x1
    goto :loop
    :done
    invoke-virtual {v1}, Lafsw;->b()Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;
    move-result-object v0
    return-object v0
    :try_end
    .catchall {:try_start .. :try_end} :err

    :err
    move-exception v0
    new-instance v1, Ljava/lang/StringBuilder;
    invoke-direct {v1}, Ljava/lang/StringBuilder;-><init>()V
    invoke-virtual {v0}, Ljava/lang/Object;->getClass()Ljava/lang/Class;
    move-result-object v2
    invoke-virtual {v2}, Ljava/lang/Class;->getSimpleName()Ljava/lang/String;
    move-result-object v2
    invoke-virtual {v1, v2}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    const-string v2, ": "
    invoke-virtual {v1, v2}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    invoke-virtual {v0}, Ljava/lang/Throwable;->getMessage()Ljava/lang/String;
    move-result-object v2
    invoke-virtual {v1, v2}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    invoke-virtual {v1}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;
    move-result-object v1
    sput-object v1, Lcom/custom/gboard/GboardBridge;->sLastStockError:Ljava/lang/String;
    const-string v2, "GboardStudio"
    invoke-static {v2, v1, v0}, Landroid/util/Log;->e(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I
    const/4 v0, 0x0
    return-object v0
.end method

.method public static getMappingEntryStates(Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;I)[J
    .locals 1

    if-eqz p0, :ret_null
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;->c:Landroid/util/SparseArray;
    if-eqz v0, :ret_null
    invoke-virtual {v0, p1}, Landroid/util/SparseArray;->get(I)Ljava/lang/Object;
    move-result-object v0
    check-cast v0, Lafwj;
    if-eqz v0, :ret_null
    iget-object v0, v0, Lafwj;->c:[J
    return-object v0

    :ret_null
    const/4 v0, 0x0
    return-object v0
.end method

.method public static getMappingSoftKey(Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;IJ)Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    .locals 1

    if-eqz p0, :ret_null
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;->c:Landroid/util/SparseArray;
    if-eqz v0, :ret_null
    invoke-virtual {v0, p1}, Landroid/util/SparseArray;->get(I)Ljava/lang/Object;
    move-result-object v0
    check-cast v0, Lafwj;
    if-eqz v0, :ret_null
    invoke-virtual {v0, p2, p3}, Lafwj;->b(J)Ljava/lang/Object;
    move-result-object v0
    check-cast v0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;
    return-object v0

    :ret_null
    const/4 v0, 0x0
    return-object v0
.end method

.method public static getSoftKeyActions(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;)[Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    .locals 1

    if-eqz p0, :empty
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->i:Lasrk;
    if-eqz v0, :empty
    const/4 p0, 0x0
    new-array p0, p0, [Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    invoke-virtual {v0, p0}, Lasrk;->toArray([Ljava/lang/Object;)[Ljava/lang/Object;
    move-result-object v0
    check-cast v0, [Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    return-object v0

    :empty
    const/4 v0, 0x0
    new-array v0, v0, [Lcom/google/android/libraries/inputmethod/metadata/ActionDef;
    return-object v0
.end method

.method public static getSoftKeyLabels(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;)[Ljava/lang/String;
    .locals 4

    const/4 v0, 0x0
    if-eqz p0, :empty
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->j:Lasrk;
    if-eqz v1, :empty
    invoke-virtual {v1}, Lasrk;->size()I
    move-result v2
    new-array v0, v2, [Ljava/lang/String;
    const/4 v3, 0x0
    :loop
    if-ge v3, v2, :ret
    invoke-virtual {v1, v3}, Lasrk;->get(I)Ljava/lang/Object;
    move-result-object p0
    if-eqz p0, :null_item
    invoke-virtual {p0}, Ljava/lang/Object;->toString()Ljava/lang/String;
    move-result-object p0
    aput-object p0, v0, v3
    goto :next
    :null_item
    const-string p0, ""
    aput-object p0, v0, v3
    :next
    add-int/lit8 v3, v3, 0x1
    goto :loop
    :ret
    return-object v0

    :empty
    new-array v0, v0, [Ljava/lang/String;
    return-object v0
.end method


.method public static getSoftKeyLabelLocs(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;)[I
    .locals 1

    if-eqz p0, :empty
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->k:[I
    if-eqz v0, :empty
    return-object v0

    :empty
    const/4 v0, 0x0
    new-array v0, v0, [I
    return-object v0
.end method

.method public static getSoftKeyIconIds(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;)[I
    .locals 4

    const/4 v0, 0x0
    if-eqz p0, :empty
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->l:Lasrk;
    if-eqz v1, :empty
    invoke-virtual {v1}, Lasrk;->size()I
    move-result v2
    new-array v0, v2, [I
    const/4 v3, 0x0
    :loop
    if-ge v3, v2, :ret
    invoke-virtual {v1, v3}, Lasrk;->get(I)Ljava/lang/Object;
    move-result-object p0
    instance-of p0, p0, Ljava/lang/Integer;
    if-eqz p0, :next
    invoke-virtual {v1, v3}, Lasrk;->get(I)Ljava/lang/Object;
    move-result-object p0
    check-cast p0, Ljava/lang/Integer;
    invoke-virtual {p0}, Ljava/lang/Integer;->intValue()I
    move-result p0
    aput p0, v0, v3
    :next
    add-int/lit8 v3, v3, 0x1
    goto :loop
    :ret
    return-object v0

    :empty
    new-array v0, v0, [I
    return-object v0
.end method

.method public static getSoftKeyIconLocs(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;)[I
    .locals 1

    if-eqz p0, :empty
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->m:[I
    if-eqz v0, :empty
    return-object v0

    :empty
    const/4 v0, 0x0
    new-array v0, v0, [I
    return-object v0
.end method

.method public static getSoftKeySpan(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;)F
    .locals 1

    if-eqz p0, :def
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->f:Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef$Compose;
    if-eqz v0, :def
    iget v0, v0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef$Compose;->j:F
    return v0

    :def
    const/high16 v0, 0x3f800000    # 1.0f
    return v0
.end method

.method public static getSoftKeyPopupTiming(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;)Ljava/lang/String;
    .locals 1

    if-eqz p0, :def
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->f:Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef$Compose;
    if-eqz v0, :def
    iget-object v0, v0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef$Compose;->c:Lafvt;
    if-eqz v0, :def
    invoke-virtual {v0}, Lafvt;->name()Ljava/lang/String;
    move-result-object v0
    return-object v0

    :def
    const-string v0, "ON_GESTURE"
    return-object v0
.end method

.method public static getSoftKeySlideSensitivity(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;)Ljava/lang/String;
    .locals 1

    if-eqz p0, :def
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->f:Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef$Compose;
    if-eqz v0, :def
    iget-object v0, v0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef$Compose;->b:Lafvu;
    if-eqz v0, :def
    invoke-virtual {v0}, Lafvu;->name()Ljava/lang/String;
    move-result-object v0
    return-object v0

    :def
    const-string v0, "NO_SLIDE"
    return-object v0
.end method

.method public static getSoftKeyDisableLiftToTap(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;)Z
    .locals 1

    if-eqz p0, :def
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->f:Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef$Compose;
    if-eqz v0, :def
    iget-boolean v0, v0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef$Compose;->g:Z
    return v0

    :def
    const/4 v0, 0x0
    return v0
.end method

.method public static getSoftKeyMultiTouch(Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;)Z
    .locals 1

    if-eqz p0, :def
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;->f:Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef$Compose;
    if-eqz v0, :def
    iget-boolean v0, v0, Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef$Compose;->i:Z
    return v0

    :def
    const/4 v0, 0x0
    return v0
.end method

.method public static getActionTypeName(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)Ljava/lang/String;
    .locals 1

    if-eqz p0, :def
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->f:Lafqb;
    if-eqz v0, :def
    invoke-virtual {v0}, Lafqb;->name()Ljava/lang/String;
    move-result-object v0
    return-object v0

    :def
    const-string v0, "PRESS"
    return-object v0
.end method

.method public static getActionPopupLayoutId(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)I
    .locals 1

    if-eqz p0, :def
    iget v0, p0, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->j:I
    return v0

    :def
    const/4 v0, 0x0
    return v0
.end method

.method public static isActionOnDown(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)Z
    .locals 1

    if-eqz p0, :def
    iget-boolean v0, p0, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->h:Z
    return v0

    :def
    const/4 v0, 0x0
    return v0
.end method

.method public static isActionRepeatable(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)Z
    .locals 1

    if-eqz p0, :def
    iget-boolean v0, p0, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->i:Z
    return v0

    :def
    const/4 v0, 0x0
    return v0
.end method

.method public static getActionKeyCodes(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)[I
    .locals 4

    const/4 v0, 0x0
    if-eqz p0, :empty
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->g:Lasrk;
    if-eqz v1, :empty
    invoke-virtual {v1}, Lasrk;->size()I
    move-result v2
    new-array v0, v2, [I
    const/4 v3, 0x0
    :loop
    if-ge v3, v2, :ret
    invoke-virtual {v1, v3}, Lasrk;->get(I)Ljava/lang/Object;
    move-result-object p0
    check-cast p0, Lafru;
    if-eqz p0, :next
    iget p0, p0, Lafru;->d:I
    aput p0, v0, v3
    :next
    add-int/lit8 v3, v3, 0x1
    goto :loop
    :ret
    return-object v0

    :empty
    new-array v0, v0, [I
    return-object v0
.end method

.method public static getActionIntentions(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)[Ljava/lang/String;
    .locals 4

    const/4 v0, 0x0
    if-eqz p0, :empty
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->g:Lasrk;
    if-eqz v1, :empty
    invoke-virtual {v1}, Lasrk;->size()I
    move-result v2
    new-array v0, v2, [Ljava/lang/String;
    const/4 v3, 0x0
    :loop
    if-ge v3, v2, :ret
    invoke-virtual {v1, v3}, Lasrk;->get(I)Ljava/lang/Object;
    move-result-object p0
    check-cast p0, Lafru;
    if-eqz p0, :empty_str
    iget-object p0, p0, Lafru;->e:Lafrt;
    if-eqz p0, :empty_str
    invoke-virtual {p0}, Lafrt;->name()Ljava/lang/String;
    move-result-object p0
    aput-object p0, v0, v3
    goto :next
    :empty_str
    const-string p0, ""
    aput-object p0, v0, v3
    :next
    add-int/lit8 v3, v3, 0x1
    goto :loop
    :ret
    return-object v0

    :empty
    new-array v0, v0, [Ljava/lang/String;
    return-object v0
.end method


.method public static getActionDataStrings(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)[Ljava/lang/String;
    .locals 4

    const/4 v0, 0x0
    if-eqz p0, :empty
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->g:Lasrk;
    if-eqz v1, :empty
    invoke-virtual {v1}, Lasrk;->size()I
    move-result v2
    new-array v0, v2, [Ljava/lang/String;
    const/4 v3, 0x0
    :loop
    if-ge v3, v2, :ret
    invoke-virtual {v1, v3}, Lasrk;->get(I)Ljava/lang/Object;
    move-result-object p0
    check-cast p0, Lafru;
    if-eqz p0, :empty_str
    iget-object p0, p0, Lafru;->f:Ljava/lang/Object;
    if-eqz p0, :empty_str
    invoke-virtual {p0}, Ljava/lang/Object;->toString()Ljava/lang/String;
    move-result-object p0
    aput-object p0, v0, v3
    goto :next
    :empty_str
    const-string p0, ""
    aput-object p0, v0, v3
    :next
    add-int/lit8 v3, v3, 0x1
    goto :loop
    :ret
    return-object v0

    :empty
    new-array v0, v0, [Ljava/lang/String;
    return-object v0
.end method


.method public static getActionPopupLabels(Lcom/google/android/libraries/inputmethod/metadata/ActionDef;)[Ljava/lang/String;
    .locals 4

    const/4 v0, 0x0
    if-eqz p0, :empty
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->q:Lasrk;
    if-eqz v1, :empty
    invoke-virtual {v1}, Lasrk;->size()I
    move-result v2
    new-array v0, v2, [Ljava/lang/String;
    const/4 v3, 0x0
    :loop
    if-ge v3, v2, :ret
    invoke-virtual {p0, v3}, Lcom/google/android/libraries/inputmethod/metadata/ActionDef;->c(I)Ljava/lang/String;
    move-result-object v1
    if-nez v1, :set_lbl
    const-string v1, ""
    :set_lbl
    aput-object v1, v0, v3
    add-int/lit8 v3, v3, 0x1
    goto :loop
    :ret
    return-object v0

    :empty
    new-array v0, v0, [Ljava/lang/String;
    return-object v0
.end method


.method public static cloneImeDefVariant(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Ljava/lang/String;)Lcom/google/android/libraries/inputmethod/metadata/ImeDef;
    .locals 14

    if-eqz p0, :ret_null
    if-eqz p1, :ret_null
    iget-object v13, p0, Lcom/google/android/libraries/inputmethod/metadata/ImeDef;->i:Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;
    if-nez v13, :has_kgd

    :ret_null
    const/4 v0, 0x0
    return-object v0

    :has_kgd
    new-instance v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;
    const/4 v2, 0x0
    iget-object v3, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->f:Ljava/lang/String;
    iget-object v4, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->g:Ljava/lang/String;
    iget-object v5, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->h:Ljava/lang/String;
    iget-object v6, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->i:[I
    iget v7, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->j:I
    iget v8, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->k:I
    iget-boolean v9, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->l:Z
    iget-boolean v10, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->m:Z
    iget-boolean v11, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->n:Z
    iget-object v12, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->o:Lasru;
    iget-object v13, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->p:Lcom/google/android/libraries/inputmethod/metadata/OverrideKeyboardXmlConditionsDef;
    move-object v1, p1
    invoke-direct/range {v0 .. v13}, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;-><init>(Ljava/lang/String;ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;[IIIZZZLasru;Lcom/google/android/libraries/inputmethod/metadata/OverrideKeyboardXmlConditionsDef;)V

    invoke-static {p0}, Lafrh;->a(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;)Lafrf;
    move-result-object v1
    invoke-virtual {v1, v0}, Lafrf;->j(Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;)V
    invoke-virtual {v1, p1}, Lafrf;->b(Ljava/lang/String;)Lcom/google/android/libraries/inputmethod/metadata/ImeDef;
    move-result-object v0
    return-object v0
.end method

.method public static toImmutableMap(Ljava/util/Map;)Ljava/lang/Object;
    .locals 1

    if-nez p0, :conv
    const/4 v0, 0x0
    return-object v0

    :conv
    invoke-static {p0}, Lasru;->i(Ljava/util/Map;)Lasru;
    move-result-object v0
    return-object v0
.end method

.method public static getExistingEntryManager(Landroid/content/Context;)Ljava/lang/Object;
    .locals 1

    if-nez p0, :lookup
    const/4 v0, 0x0
    return-object v0

    :lookup
    invoke-static {p0}, Laefh;->G(Landroid/content/Context;)Laefh;
    move-result-object v0
    return-object v0
.end method

.method public static isEntryManagerReady(Ljava/lang/Object;)Z
    .locals 1

    instance-of v0, p0, Laefh;
    if-eqz v0, :ret_false
    check-cast p0, Laefh;
    iget-boolean v0, p0, Laefh;->t:Z
    return v0

    :ret_false
    const/4 v0, 0x0
    return v0
.end method

.method public static clearImeDefCache(Ljava/lang/Object;)V
    .locals 2

    instance-of v0, p0, Laefh;
    if-eqz v0, :done
    check-cast p0, Laefh;
    iget-object v0, p0, Laefh;->u:Laecp;
    if-eqz v0, :done
    iget-object v1, v0, Laecp;->d:Ljava/util/Map;
    if-eqz v1, :chk_pend
    invoke-interface {v1}, Ljava/util/Map;->clear()V
    :chk_pend
    iget-object v1, v0, Laecp;->e:Ljava/util/Map;
    if-eqz v1, :done
    invoke-interface {v1}, Ljava/util/Map;->clear()V

    :done
    return-void
.end method

.method public static getEnabledImeEntries()Ljava/util/List;
    .locals 1

    invoke-static {}, Laebw;->a()Lasrk;
    move-result-object v0
    return-object v0
.end method

.method public static getEntryVariant(Ljava/lang/Object;)Ljava/lang/String;
    .locals 1

    instance-of v0, p0, Laeby;
    if-eqz v0, :ret_null
    check-cast p0, Laeby;
    invoke-interface {p0}, Laeby;->q()Ljava/lang/String;
    move-result-object v0
    return-object v0

    :ret_null
    const/4 v0, 0x0
    return-object v0
.end method

.method public static getEntryLangTag(Ljava/lang/Object;)Ljava/lang/String;
    .locals 2

    instance-of v0, p0, Laeby;
    if-eqz v0, :ret_null
    check-cast p0, Laeby;
    invoke-interface {p0}, Laeby;->i()Lajru;
    move-result-object p0
    if-eqz p0, :ret_null
    iget-object v0, p0, Lajru;->n:Ljava/lang/String;
    if-eqz v0, :fallback_g
    invoke-virtual {v0}, Ljava/lang/String;->isEmpty()Z
    move-result v1
    if-nez v1, :fallback_g
    return-object v0

    :fallback_g
    iget-object v0, p0, Lajru;->g:Ljava/lang/String;
    return-object v0

    :ret_null
    const/4 v0, 0x0
    return-object v0
.end method

.method public static commitStudioEntries(Ljava/lang/Object;Ljava/util/List;Ljava/util/List;Ljava/util/List;)V
    .locals 11

    instance-of v0, p0, Laefh;
    if-eqz v0, :done
    check-cast p0, Laefh;
    iget-boolean v0, p0, Laefh;->t:Z
    if-eqz v0, :done
    iget-object v0, p0, Laefh;->u:Laecp;
    if-eqz v0, :done
    iget-object v1, p0, Laefh;->v:Lcom/google/android/libraries/inputmethod/metadata/ImeListDef;
    if-eqz v1, :done
    iget-object v2, p0, Laefh;->j:Landroid/content/Context;
    if-eqz v2, :done

    iget-object v3, v0, Laecp;->d:Ljava/util/Map;
    if-eqz v3, :cleared
    invoke-interface {v3}, Ljava/util/Map;->clear()V
    :cleared
    iget-object v3, v0, Laecp;->e:Ljava/util/Map;
    if-eqz v3, :cleared_pend
    invoke-interface {v3}, Ljava/util/Map;->clear()V
    :cleared_pend

    new-instance v3, Ljava/util/ArrayList;
    invoke-direct {v3}, Ljava/util/ArrayList;-><init>()V
    if-eqz p1, :add_new
    invoke-virtual {v3, p1}, Ljava/util/ArrayList;->addAll(Ljava/util/Collection;)Z

    :add_new
    if-eqz p2, :commit
    if-eqz p3, :commit
    invoke-interface {p2}, Ljava/util/List;->size()I
    move-result v4
    invoke-interface {p3}, Ljava/util/List;->size()I
    move-result v5
    invoke-static {v4, v5}, Ljava/lang/Math;->min(II)I
    move-result v4
    const/4 v5, 0x0

    :loop
    if-ge v5, v4, :commit
    invoke-interface {p2, v5}, Ljava/util/List;->get(I)Ljava/lang/Object;
    move-result-object v6
    check-cast v6, Ljava/lang/String;
    invoke-interface {p3, v5}, Ljava/util/List;->get(I)Ljava/lang/Object;
    move-result-object v7
    check-cast v7, Ljava/lang/String;
    if-eqz v6, :next
    if-eqz v7, :next

    invoke-static {v6}, Lajru;->g(Ljava/lang/String;)Lajru;
    move-result-object v6
    if-eqz v6, :next

    invoke-virtual {v1, v6}, Lcom/google/android/libraries/inputmethod/metadata/ImeListDef;->c(Lajru;)Lcom/google/android/libraries/inputmethod/metadata/ImeListItem;
    move-result-object v8
    if-nez v8, :has_item
    const-string v6, "en-US"
    invoke-static {v6}, Lajru;->g(Ljava/lang/String;)Lajru;
    move-result-object v6
    if-eqz v6, :next
    invoke-virtual {v1, v6}, Lcom/google/android/libraries/inputmethod/metadata/ImeListDef;->c(Lajru;)Lcom/google/android/libraries/inputmethod/metadata/ImeListItem;
    move-result-object v8
    if-eqz v8, :next

    :has_item
    invoke-virtual {p0, v6, v7}, Laefh;->H(Lajru;Ljava/lang/String;)Lamzj;
    move-result-object v9
    invoke-virtual {v9}, Lamzj;->a()Lamzl;
    move-result-object v10
    invoke-virtual {v0, v2, v8, v10}, Laecp;->a(Landroid/content/Context;Lcom/google/android/libraries/inputmethod/metadata/ImeListItem;Lamzl;)Lasru;
    move-result-object v8
    if-eqz v8, :next
    invoke-virtual {v8, v7}, Lasru;->get(Ljava/lang/Object;)Ljava/lang/Object;
    move-result-object v7
    check-cast v7, Lcom/google/android/libraries/inputmethod/metadata/ImeDef;
    if-eqz v7, :next
    invoke-virtual {p0, v7, v6, v9}, Laefh;->E(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Lajru;Lamzj;)Laecr;
    move-result-object v6
    if-eqz v6, :next
    invoke-virtual {v3, v6}, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z

    :next
    add-int/lit8 v5, v5, 0x1
    goto :loop

    :commit
    invoke-virtual {p0}, Laefh;->ai()V
    invoke-static {v3}, Lasrk;->o(Ljava/util/Collection;)Lasrk;
    move-result-object v0
    const/4 v1, 0x1
    invoke-virtual {p0, v0, v1}, Laefh;->T(Lasrk;Z)V

    :done
    return-void
.end method

.method public static getImeDefLanguageTag(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;)Ljava/lang/String;
    .locals 3

    if-eqz p0, :ret_null
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/ImeDef;->g:Lajru;
    if-eqz v0, :fallback_f
    iget-object v1, v0, Lajru;->n:Ljava/lang/String;
    if-eqz v1, :try_g
    invoke-virtual {v1}, Ljava/lang/String;->isEmpty()Z
    move-result v2
    if-nez v2, :try_g
    return-object v1

    :try_g
    iget-object v1, v0, Lajru;->g:Ljava/lang/String;
    if-eqz v1, :fallback_f
    invoke-virtual {v1}, Ljava/lang/String;->isEmpty()Z
    move-result v2
    if-nez v2, :fallback_f
    return-object v1

    :fallback_f
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/ImeDef;->f:Ljava/lang/String;
    return-object v0

    :ret_null
    const/4 v0, 0x0
    return-object v0
.end method

.method public static getImeExtraString(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;I)Ljava/lang/String;
    .locals 2

    const/4 v0, 0x0
    if-eqz p0, :done
    if-eqz p1, :done
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/metadata/ImeDef;->r:Lafqy;
    if-eqz v1, :done
    invoke-virtual {v1, p1, v0}, Lafqy;->c(ILjava/lang/String;)Ljava/lang/CharSequence;
    move-result-object v1
    if-eqz v1, :done
    invoke-interface {v1}, Ljava/lang/CharSequence;->toString()Ljava/lang/String;
    move-result-object v0

    :done
    return-object v0
.end method

.method public static getImeDefClassName(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;)Ljava/lang/String;
    .locals 2

    if-nez p0, :get_cls
    const/4 v0, 0x0
    return-object v0

    :get_cls
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/ImeDef;->e:Ljava/lang/String;
    if-eqz v0, :chk_wrap
    const-string v1, "EditTrackingImeWrapper"
    invoke-virtual {v0, v1}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
    move-result v1
    if-nez v1, :chk_wrap
    return-object v0

    :chk_wrap
    const v1, 0x7f0b02e7
    invoke-static {p0, v1}, Lcom/custom/gboard/GboardBridge;->getImeExtraString(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;I)Ljava/lang/String;
    move-result-object v1
    if-eqz v1, :ret_orig
    invoke-virtual {v1}, Ljava/lang/String;->isEmpty()Z
    move-result p0
    if-nez p0, :ret_orig
    return-object v1

    :ret_orig
    return-object v0
.end method

.method public static isHandwritingIme(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;)Z
    .locals 3

    const/4 v0, 0x1
    if-nez p0, :chk_cls
    return v0

    :chk_cls
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/metadata/ImeDef;->e:Ljava/lang/String;
    if-eqz v1, :chk_kgd
    const-string v2, "Handwriting"
    invoke-virtual {v1, v2}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
    move-result v2
    if-nez v2, :ret_true

    :chk_kgd
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/metadata/ImeDef;->i:Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;
    if-eqz v1, :ret_true
    iget-object v1, v1, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->o:Lasru;
    if-eqz v1, :ret_true
    sget-object v2, Lafuk;->c:Lafuk;
    invoke-interface {v1, v2}, Ljava/util/Map;->containsKey(Ljava/lang/Object;)Z
    move-result v1
    if-nez v1, :ret_false

    :ret_true
    return v0

    :ret_false
    const/4 v0, 0x0
    return v0
.end method

.method public static getPrimeFirstXmlId(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;)I
    .locals 3

    const/4 v0, 0x0
    if-eqz p0, :done
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/metadata/ImeDef;->i:Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;
    if-eqz v1, :done
    iget-object v1, v1, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->o:Lasru;
    if-eqz v1, :done
    sget-object v2, Lafuk;->c:Lafuk;
    invoke-interface {v1, v2}, Ljava/util/Map;->get(Ljava/lang/Object;)Ljava/lang/Object;
    move-result-object v1
    check-cast v1, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;
    if-eqz v1, :done
    iget-object v1, v1, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;->d:Ljava/util/List;
    if-eqz v1, :done
    invoke-interface {v1}, Ljava/util/List;->isEmpty()Z
    move-result v2
    if-nez v2, :done
    invoke-interface {v1, v0}, Ljava/util/List;->get(I)Ljava/lang/Object;
    move-result-object v1
    instance-of v2, v1, Lcom/google/android/libraries/inputmethod/metadata/KeyboardSource$Xml;
    if-eqz v2, :chk_int
    check-cast v1, Lcom/google/android/libraries/inputmethod/metadata/KeyboardSource$Xml;
    iget v0, v1, Lcom/google/android/libraries/inputmethod/metadata/KeyboardSource$Xml;->a:I
    return v0

    :chk_int
    instance-of v2, v1, Ljava/lang/Integer;
    if-eqz v2, :done
    check-cast v1, Ljava/lang/Integer;
    invoke-virtual {v1}, Ljava/lang/Integer;->intValue()I
    move-result v0

    :done
    return v0
.end method

.method public static lookupImeListCanonicalTag(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;
    .locals 5

    const/4 v0, 0x0
    if-eqz p0, :done
    if-eqz p1, :done
    instance-of v1, p0, Laefh;
    if-eqz v1, :done
    check-cast p0, Laefh;
    iget-object v1, p0, Laefh;->v:Lcom/google/android/libraries/inputmethod/metadata/ImeListDef;
    if-eqz v1, :done
    invoke-static {p1}, Lajru;->g(Ljava/lang/String;)Lajru;
    move-result-object v2
    if-eqz v2, :try_alias
    iget-object v3, v2, Lajru;->n:Ljava/lang/String;
    invoke-virtual {v1, v2}, Lcom/google/android/libraries/inputmethod/metadata/ImeListDef;->c(Lajru;)Lcom/google/android/libraries/inputmethod/metadata/ImeListItem;
    move-result-object v4
    if-eqz v4, :try_alias
    return-object v3

    :try_alias
    iget-object v3, v1, Lcom/google/android/libraries/inputmethod/metadata/ImeListDef;->c:Ljava/util/Map;
    if-eqz v3, :done
    invoke-interface {v3, p1}, Ljava/util/Map;->get(Ljava/lang/Object;)Ljava/lang/Object;
    move-result-object v4
    check-cast v4, Ljava/lang/String;
    if-nez v4, :chk_alias_target
    if-eqz v2, :done
    iget-object v2, v2, Lajru;->n:Ljava/lang/String;
    if-eqz v2, :done
    invoke-interface {v3, v2}, Ljava/util/Map;->get(Ljava/lang/Object;)Ljava/lang/Object;
    move-result-object v4
    check-cast v4, Ljava/lang/String;

    :chk_alias_target
    if-eqz v4, :done
    invoke-static {v4}, Lajru;->g(Ljava/lang/String;)Lajru;
    move-result-object v2
    if-eqz v2, :done
    invoke-virtual {v1, v2}, Lcom/google/android/libraries/inputmethod/metadata/ImeListDef;->c(Lajru;)Lcom/google/android/libraries/inputmethod/metadata/ImeListItem;
    move-result-object v1
    if-eqz v1, :done
    iget-object v0, v2, Lajru;->n:Ljava/lang/String;

    :done
    return-object v0
.end method

.method private static clonePrimeKeyboardDefInfo(Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;IIZ)Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;
    .locals 7

    if-eqz p0, :ret_orig
    if-eqz p2, :ret_orig

    new-instance v4, Ljava/util/ArrayList;
    invoke-direct {v4}, Ljava/util/ArrayList;-><init>()V

    if-eqz p3, :copy_orig_list
    if-eqz p1, :add_studio
    new-instance v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardSource$Xml;
    invoke-direct {v0, p1}, Lcom/google/android/libraries/inputmethod/metadata/KeyboardSource$Xml;-><init>(I)V
    invoke-virtual {v4, v0}, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z
    goto :add_studio

    :copy_orig_list
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;->d:Ljava/util/List;
    if-eqz v0, :chk_base_fallback
    invoke-interface {v0}, Ljava/util/List;->isEmpty()Z
    move-result v1
    if-nez v1, :chk_base_fallback
    invoke-virtual {v4, v0}, Ljava/util/ArrayList;->addAll(Ljava/util/Collection;)Z
    goto :add_studio

    :chk_base_fallback
    if-eqz p1, :add_studio
    new-instance v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardSource$Xml;
    invoke-direct {v0, p1}, Lcom/google/android/libraries/inputmethod/metadata/KeyboardSource$Xml;-><init>(I)V
    invoke-virtual {v4, v0}, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z

    :add_studio
    new-instance v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardSource$Xml;
    invoke-direct {v0, p2}, Lcom/google/android/libraries/inputmethod/metadata/KeyboardSource$Xml;-><init>(I)V
    invoke-virtual {v4, v0}, Ljava/util/ArrayList;->contains(Ljava/lang/Object;)Z
    move-result v1
    if-nez v1, :build_kdi
    invoke-virtual {v4, v0}, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z

    :build_kdi
    sget-object v1, Lafuk;->c:Lafuk;
    iget-wide v2, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;->c:J
    iget-object v5, p0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;->e:Lafqy;
    new-instance v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;
    invoke-direct/range {v0 .. v5}, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;-><init>(Lafuk;JLjava/util/List;Lafqy;)V
    return-object v0

    :ret_orig
    return-object p0
.end method

.method public static cloneImeDefVariantWithPrime(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Ljava/lang/String;IIZ)Lcom/google/android/libraries/inputmethod/metadata/ImeDef;
    .locals 7

    move-object v0, p0
    move-object v1, p1
    move v2, p2
    move v3, p3
    move v4, p4
    const/4 v5, 0x0
    const/4 v6, 0x0
    invoke-static/range {v0 .. v6}, Lcom/custom/gboard/GboardBridge;->cloneImeDefVariantWithPrimeAndFlags(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Ljava/lang/String;IIZZZ)Lcom/google/android/libraries/inputmethod/metadata/ImeDef;
    move-result-object v0
    return-object v0
.end method

.method public static cloneImeDefVariantWithPrimeAndFlags(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Ljava/lang/String;IIZZZ)Lcom/google/android/libraries/inputmethod/metadata/ImeDef;
    .locals 14

    if-eqz p0, :ret_null
    if-eqz p1, :ret_null
    iget-object v13, p0, Lcom/google/android/libraries/inputmethod/metadata/ImeDef;->i:Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;
    if-nez v13, :has_kgd

    :ret_null
    const/4 v0, 0x0
    return-object v0

    :has_kgd
    iget-object v0, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->o:Lasru;
    move/from16 v3, p3
    if-eqz v3, :keep_map
    if-eqz v0, :keep_map
    sget-object v1, Lafuk;->c:Lafuk;
    invoke-interface {v0, v1}, Ljava/util/Map;->get(Ljava/lang/Object;)Ljava/lang/Object;
    move-result-object v1
    check-cast v1, Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;
    if-eqz v1, :keep_map
    move/from16 v2, p2
    move/from16 v4, p4
    invoke-static {v1, v2, v3, v4}, Lcom/custom/gboard/GboardBridge;->clonePrimeKeyboardDefInfo(Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;IIZ)Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;
    move-result-object v1
    new-instance v2, Ljava/util/LinkedHashMap;
    invoke-direct {v2, v0}, Ljava/util/LinkedHashMap;-><init>(Ljava/util/Map;)V
    sget-object v3, Lafuk;->c:Lafuk;
    invoke-interface {v2, v3, v1}, Ljava/util/Map;->put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;
    invoke-static {v2}, Lasru;->i(Ljava/util/Map;)Lasru;
    move-result-object v12
    goto :build_kgd

    :keep_map
    move-object v12, v0

    :build_kgd
    new-instance v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;
    const/4 v2, 0x0
    iget-object v3, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->f:Ljava/lang/String;
    iget-object v4, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->g:Ljava/lang/String;
    iget-object v5, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->h:Ljava/lang/String;
    iget-object v6, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->i:[I
    iget v7, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->j:I
    iget v8, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->k:I
    iget-boolean v9, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->l:Z
    iget-boolean v10, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->m:Z
    iget-boolean v11, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->n:Z
    iget-object v13, v13, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->p:Lcom/google/android/libraries/inputmethod/metadata/OverrideKeyboardXmlConditionsDef;
    move-object v1, p1
    invoke-direct/range {v0 .. v13}, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;-><init>(Ljava/lang/String;ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;[IIIZZZLasru;Lcom/google/android/libraries/inputmethod/metadata/OverrideKeyboardXmlConditionsDef;)V

    invoke-static {p0}, Lafrh;->a(Lcom/google/android/libraries/inputmethod/metadata/ImeDef;)Lafrf;
    move-result-object v1

    move/from16 v2, p5
    move/from16 v3, p6
    if-eqz v2, :chk_suppress_sug
    const/4 v4, 0x0
    iput-boolean v4, v1, Lafrf;->h:Z
    iput-boolean v4, v1, Lafrf;->j:Z

    :chk_suppress_sug
    if-eqz v3, :apply_kgd
    const/4 v4, 0x0
    iput-boolean v4, v1, Lafrf;->r:Z
    iput-boolean v4, v1, Lafrf;->h:Z
    iput-boolean v4, v1, Lafrf;->j:Z
    iput-boolean v4, v1, Lafrf;->y:Z

    :apply_kgd
    invoke-virtual {v1, v0}, Lafrf;->j(Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;)V
    invoke-virtual {v1, p1}, Lafrf;->b(Ljava/lang/String;)Lcom/google/android/libraries/inputmethod/metadata/ImeDef;
    move-result-object v0
    return-object v0
.end method
