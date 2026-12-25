.class public Lcom/custom/gboard/CustomDynamicPrimeKeyboard;
.super Lcom/google/android/apps/inputmethod/latin/keyboard/LatinPrimeKeyboard;
.source "CustomDynamicPrimeKeyboard.java"

# instance fields
.field private activeMode:Ljava/lang/String;
.field private contextText:Ljava/lang/String;
.field private final ruleEngine:Lcom/custom/gboard/DynamicRuleEngine;
.field private updatingDynamic:Z

# direct methods
.method public constructor <init>(Landroid/content/Context;Laemr;Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Lafuk;)V
    .locals 2

    invoke-direct/range {p0 .. p5}, Lcom/google/android/apps/inputmethod/latin/keyboard/LatinPrimeKeyboard;-><init>(Landroid/content/Context;Laemr;Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Lafuk;)V

    const-string v0, ""
    iput-object v0, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->contextText:Ljava/lang/String;
    iput-object v0, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->activeMode:Ljava/lang/String;
    const/4 v1, 0x0
    iput-boolean v1, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->updatingDynamic:Z

    if-eqz p4, :no_variant
    iget-object v1, p4, Lcom/google/android/libraries/inputmethod/metadata/ImeDef;->i:Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;
    if-eqz v1, :no_variant
    iget-object v1, v1, Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;->d:Ljava/lang/String;
    if-eqz v1, :no_variant
    move-object v0, v1

    :no_variant
    new-instance v1, Lcom/custom/gboard/DynamicRuleEngine;
    invoke-direct {v1, p1, v0}, Lcom/custom/gboard/DynamicRuleEngine;-><init>(Landroid/content/Context;Ljava/lang/String;)V
    iput-object v1, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->ruleEngine:Lcom/custom/gboard/DynamicRuleEngine;
    return-void
.end method

.method private refreshDynamicKeys()V
    .locals 5

    sget-object v0, Lafuu;->b:Lafuu;
    const/4 v1, 0x1
    invoke-virtual {p0, v0, v1}, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->ak(Lafuu;Z)Laeok;
    move-result-object v0
    if-nez v0, :has_helper
    return-void

    :has_helper
    iput-boolean v1, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->updatingDynamic:Z
    const/4 v1, 0x0

    :try_start
    iget-object v2, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->ruleEngine:Lcom/custom/gboard/DynamicRuleEngine;
    iget-object v3, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->activeMode:Ljava/lang/String;
    iget-object v4, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->contextText:Ljava/lang/String;
    invoke-virtual {v2, v0, v3, v4}, Lcom/custom/gboard/DynamicRuleEngine;->apply(Laeok;Ljava/lang/String;Ljava/lang/String;)V
    :try_end
    .catchall {:try_start .. :try_end} :catch_all

    iput-boolean v1, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->updatingDynamic:Z
    return-void

    :catch_all
    move-exception v0
    iput-boolean v1, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->updatingDynamic:Z
    throw v0
.end method

.method private readLiveContext(Ljava/lang/String;)Ljava/lang/String;
    .locals 3

    :try_start
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/keyboard/impl/AbstractKeyboard;->A:Laemr;
    if-eqz v0, :fallback
    invoke-interface {v0}, Laemr;->B()Laeby;
    move-result-object v0
    if-eqz v0, :fallback
    const/4 v1, 0x0
    invoke-interface {v0, v1}, Laeby;->n(I)Ljava/lang/CharSequence;
    move-result-object v0
    if-eqz v0, :fallback
    invoke-interface {v0}, Ljava/lang/CharSequence;->toString()Ljava/lang/String;
    move-result-object v0
    invoke-virtual {v0}, Ljava/lang/String;->length()I
    move-result v1
    const/16 v2, 0x40
    if-le v1, v2, :ret_delegate
    add-int/lit8 v1, v1, -0x40
    invoke-virtual {v0, v1}, Ljava/lang/String;->substring(I)Ljava/lang/String;
    move-result-object v0

    :ret_delegate
    return-object v0
    :try_end
    .catchall {:try_start .. :try_end} :fallback

    :fallback
    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/keyboard/impl/AbstractKeyboard;->z:Landroid/content/Context;
    invoke-static {v0, p1}, Lcom/custom/gboard/DynamicRuleEngine;->readTextBeforeCursorSafe(Landroid/content/Context;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    return-object v0
.end method

# virtual methods
.method public e(Landroid/view/inputmethod/EditorInfo;Ljava/lang/Object;)V
    .locals 1

    invoke-super {p0, p1, p2}, Lcom/google/android/apps/inputmethod/latin/keyboard/LatinPrimeKeyboard;->e(Landroid/view/inputmethod/EditorInfo;Ljava/lang/Object;)V

    const-string v0, ""
    iput-object v0, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->activeMode:Ljava/lang/String;
    invoke-direct {p0, v0}, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->readLiveContext(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    iput-object v0, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->contextText:Ljava/lang/String;

    invoke-direct {p0}, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->refreshDynamicKeys()V
    return-void
.end method

.method public eh(Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;)V
    .locals 2

    invoke-super {p0, p1, p2}, Lcom/google/android/apps/inputmethod/latin/keyboard/LatinPrimeKeyboard;->eh(Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;)V

    if-eqz p2, :done
    iget-object v0, p2, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->c:Lafuu;
    sget-object v1, Lafuu;->b:Lafuu;
    if-ne v0, v1, :done
    invoke-direct {p0}, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->refreshDynamicKeys()V

    :done
    return-void
.end method

.method public ei(IIII)V
    .locals 2

    invoke-super {p0, p1, p2, p3, p4}, Lcom/google/android/apps/inputmethod/latin/keyboard/LatinPrimeKeyboard;->ei(IIII)V

    if-nez p3, :read_ic
    if-nez p4, :read_ic
    const-string v0, ""
    iput-object v0, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->contextText:Ljava/lang/String;
    goto :apply_keys

    :read_ic
    const/4 v0, 0x0
    invoke-direct {p0, v0}, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->readLiveContext(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :apply_keys
    invoke-virtual {v0}, Ljava/lang/String;->isEmpty()Z
    move-result v1
    if-eqz v1, :set_live_ctx
    if-nez p4, :apply_keys

    :set_live_ctx
    iput-object v0, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->contextText:Ljava/lang/String;

    :apply_keys
    invoke-direct {p0}, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->refreshDynamicKeys()V
    return-void
.end method

.method public f()V
    .locals 1

    const-string v0, ""
    iput-object v0, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->contextText:Ljava/lang/String;
    iput-object v0, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->activeMode:Ljava/lang/String;
    invoke-super {p0}, Lcom/google/android/apps/inputmethod/latin/keyboard/LatinPrimeKeyboard;->f()V
    return-void
.end method

.method public m(Lacjd;)Z
    .locals 6

    iget-boolean v0, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->updatingDynamic:Z
    const/4 v1, 0x1
    if-nez v0, :call_super
    if-eqz p1, :call_super

    invoke-virtual {p1}, Lacjd;->g()Lafru;
    move-result-object v0
    if-eqz v0, :call_super
    iget v2, v0, Lafru;->d:I
    const/16 v3, -0x2753
    if-ne v2, v3, :chk_pre_mode
    return v1

    :chk_pre_mode
    iget-object v2, p1, Lacjd;->a:Lafqb;
    invoke-static {v2}, Lcom/custom/gboard/DynamicRuleEngine;->isTriggerAction(Lafqb;)Z
    move-result v2
    if-eqz v2, :call_super
    iget-object v2, v0, Lafru;->f:Ljava/lang/Object;
    invoke-static {v2}, Lcom/custom/gboard/DynamicRuleEngine;->isModeToggleData(Ljava/lang/Object;)Z
    move-result v3
    if-eqz v3, :call_super

    check-cast v2, Ljava/lang/String;
    invoke-static {v2}, Lcom/custom/gboard/DynamicRuleEngine;->extractModeName(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v2
    iget-object v3, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->activeMode:Ljava/lang/String;
    invoke-virtual {v2, v3}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v3
    if-eqz v3, :set_new_mode
    const-string v2, ""

    :set_new_mode
    iput-object v2, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->activeMode:Ljava/lang/String;
    invoke-direct {p0}, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->refreshDynamicKeys()V
    return v1

    :call_super
    invoke-super {p0, p1}, Lcom/google/android/apps/inputmethod/latin/keyboard/LatinPrimeKeyboard;->m(Lacjd;)Z
    move-result v0

    iget-boolean v2, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->updatingDynamic:Z
    if-nez v2, :ret_consumed
    if-eqz p1, :ret_consumed
    goto :chk_event

    :ret_consumed
    return v0

    :chk_event
    invoke-virtual {p1}, Lacjd;->g()Lafru;
    move-result-object v2
    if-eqz v2, :ret_out

    iget-object v4, p1, Lacjd;->a:Lafqb;
    invoke-static {v4}, Lcom/custom/gboard/DynamicRuleEngine;->isTriggerAction(Lafqb;)Z
    move-result v4
    if-nez v4, :chk_text_key

    :ret_out
    return v0

    :chk_text_key
    iget-object v1, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->contextText:Ljava/lang/String;
    iget-object v4, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->ruleEngine:Lcom/custom/gboard/DynamicRuleEngine;
    iget-boolean v5, v4, Lcom/custom/gboard/DynamicRuleEngine;->resetOnSpace:Z
    iget-boolean v4, v4, Lcom/custom/gboard/DynamicRuleEngine;->resetOnEnter:Z
    invoke-static {v1, v2, v5, v4}, Lcom/custom/gboard/DynamicRuleEngine;->advanceContext(Ljava/lang/String;Lafru;ZZ)Ljava/lang/String;
    move-result-object v1
    if-eqz v1, :ret_out

    iput-object v1, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->contextText:Ljava/lang/String;
    iget-object v1, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->ruleEngine:Lcom/custom/gboard/DynamicRuleEngine;
    iget-boolean v1, v1, Lcom/custom/gboard/DynamicRuleEngine;->clearModeOnType:Z
    if-eqz v1, :do_refresh
    iget-object v1, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->activeMode:Ljava/lang/String;
    invoke-virtual {v1}, Ljava/lang/String;->isEmpty()Z
    move-result v1
    if-nez v1, :do_refresh
    iget v1, v2, Lafru;->d:I
    iget-object v4, v2, Lafru;->f:Ljava/lang/Object;
    invoke-static {v1, v4}, Lcom/custom/gboard/DynamicRuleEngine;->isTextInputKey(ILjava/lang/Object;)Z
    move-result v1
    if-eqz v1, :do_refresh
    const-string v1, ""
    iput-object v1, p0, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->activeMode:Ljava/lang/String;

    :do_refresh
    invoke-direct {p0}, Lcom/custom/gboard/CustomDynamicPrimeKeyboard;->refreshDynamicKeys()V
    return v0
.end method
