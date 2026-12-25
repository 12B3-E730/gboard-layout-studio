.class public Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;
.super Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;
.implements Lcom/custom/gboard/StudioHostedKeyboard;
.source "CustomStudioJapanesePrimeKeyboard.smali"

# instance fields
.field private final controller:Lcom/custom/gboard/StudioKeyboardController;

# direct methods
.method public constructor <init>(Landroid/content/Context;Laemr;Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Lafuk;)V
    .locals 6

    const/4 v0, 0x0
    if-eqz p5, :no_ktype
    iget-object v0, p5, Lafuk;->n:Ljava/lang/String;

    :no_ktype
    invoke-static {p1, p3, p4, v0}, Lcom/custom/gboard/StudioKeyboardController;->prepareInitialKeyboardDef(Landroid/content/Context;Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Ljava/lang/String;)Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;
    move-result-object v3

    move-object v0, p0
    move-object v1, p1
    move-object v2, p2
    move-object v4, p4
    move-object v5, p5
    invoke-direct/range {v0 .. v5}, Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;-><init>(Landroid/content/Context;Laemr;Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Lafuk;)V

    new-instance v0, Lcom/custom/gboard/StudioKeyboardController;
    invoke-direct {v0, p1, p0, p4, v3}, Lcom/custom/gboard/StudioKeyboardController;-><init>(Landroid/content/Context;Lcom/custom/gboard/StudioHostedKeyboard;Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;)V
    iput-object v0, p0, Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;->controller:Lcom/custom/gboard/StudioKeyboardController;
    return-void
.end method

.method public getCurrentStates()J
    .locals 2

    iget-wide v0, p0, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->F:J
    return-wide v0
.end method

.method public setKeyboardStates(J)V
    .locals 0

    invoke-virtual {p0, p1, p2}, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->an(J)V
    return-void
.end method

.method public toggleKeyboardState(JZ)V
    .locals 0

    invoke-virtual {p0, p1, p2, p3}, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->cC(JZ)V
    return-void
.end method

.method public getLiveContextText()Ljava/lang/String;
    .locals 2

    iget-object v0, p0, Lcom/google/android/libraries/inputmethod/keyboard/impl/AbstractKeyboard;->z:Landroid/content/Context;
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/keyboard/impl/AbstractKeyboard;->A:Laemr;
    invoke-static {v0, v1}, Lcom/custom/gboard/StudioKeyboardController;->readLiveTextBeforeCursor(Landroid/content/Context;Ljava/lang/Object;)Ljava/lang/String;
    move-result-object v0
    return-object v0
.end method

.method public reloadBodyViewDef(I)V
    .locals 1

    sget-object v0, Lafuu;->b:Lafuu;
    invoke-virtual {p0, v0, p1}, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->am(Lafuu;I)V
    return-void
.end method

.method public refreshMapperOnAttachedView(Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;)V
    .locals 4

    sget-object v0, Lafuu;->b:Lafuu;
    const/4 v1, 0x0
    invoke-virtual {p0, v0, v1}, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->ak(Lafuu;Z)Laeok;
    move-result-object v0
    if-nez v0, :has_helper
    return-void

    :has_helper
    iget-object v0, v0, Laeok;->f:Laepz;
    if-nez v0, :has_mapper
    return-void

    :has_mapper
    iput-object p1, v0, Laepz;->c:Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;
    if-eqz p1, :set_maps
    const/4 v1, 0x0
    iput-object v1, p1, Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;->K:[Z

    :set_maps
    iput-object p2, v0, Laepz;->g:Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;
    iput-object p3, v0, Laepz;->d:Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;
    iget-wide v1, p0, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->F:J
    iput-wide v1, v0, Laepz;->f:J
    const-wide/16 v1, 0x0
    invoke-virtual {v0, v1, v2}, Laepz;->f(J)V
    invoke-virtual {v0, v1, v2}, Laepz;->e(J)V
    return-void
.end method

.method public applyDynamicOverlay(Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;)V
    .locals 2

    sget-object v0, Lafuu;->b:Lafuu;
    const/4 v1, 0x1
    invoke-virtual {p0, v0, v1}, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->ak(Lafuu;Z)Laeok;
    move-result-object v0
    if-eqz v0, :done
    invoke-virtual {v0, p1}, Laeok;->i(Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;)V

    :done
    return-void
.end method

.method public getActiveBaseMapping()Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;
    .locals 2

    sget-object v0, Lafuu;->b:Lafuu;
    const/4 v1, 0x0
    invoke-virtual {p0, v0, v1}, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->ak(Lafuu;Z)Laeok;
    move-result-object v0
    if-eqz v0, :ret_null
    iget-object v0, v0, Laeok;->a:Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;
    if-eqz v0, :ret_null
    iget-object v0, v0, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->i:Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;
    return-object v0

    :ret_null
    const/4 v0, 0x0
    return-object v0
.end method

.method public getActiveBodyViewDef()Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;
    .locals 2

    sget-object v0, Lafuu;->b:Lafuu;
    const/4 v1, 0x0
    invoke-virtual {p0, v0, v1}, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->ak(Lafuu;Z)Laeok;
    move-result-object v0
    if-eqz v0, :ret_null
    iget-object v0, v0, Laeok;->a:Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;
    return-object v0

    :ret_null
    const/4 v0, 0x0
    return-object v0
.end method

.method public getDefaultBodyViewId()I
    .locals 1

    sget-object v0, Lafuu;->b:Lafuu;
    invoke-virtual {p0, v0}, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->cs(Lafuu;)I
    move-result v0
    return v0
.end method

# virtual methods
.method public cz()Ljava/lang/String;
    .locals 3

    invoke-virtual {p0}, Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;->cS()Ljava/lang/String;
    move-result-object v0
    invoke-static {v0}, Landroid/text/TextUtils;->isEmpty(Ljava/lang/CharSequence;)Z
    move-result v1
    if-nez v1, :fallback_lbl

    invoke-virtual {p0}, Lcom/google/android/libraries/inputmethod/keyboard/impl/AbstractKeyboard;->cL()Lzgk;
    move-result-object v1
    invoke-interface {v1}, Lzgk;->u()Z
    move-result v1
    if-eqz v1, :ret_str

    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/keyboard/impl/AbstractKeyboard;->z:Landroid/content/Context;
    const/4 v2, 0x1
    new-array v2, v2, [Ljava/lang/Object;
    const/4 p0, 0x0
    aput-object v0, v2, p0
    const v0, 0x7f1405ae
    invoke-virtual {v1, v0, v2}, Landroid/content/Context;->getString(I[Ljava/lang/Object;)Ljava/lang/String;
    move-result-object v0
    return-object v0

    :fallback_lbl
    iget-object v1, p0, Lcom/google/android/libraries/inputmethod/keyboard/impl/AbstractKeyboard;->z:Landroid/content/Context;
    const v0, 0x7f141115
    invoke-virtual {v1, v0}, Landroid/content/Context;->getString(I)Ljava/lang/String;
    move-result-object v0

    :ret_str
    return-object v0
.end method

.method public e(Landroid/view/inputmethod/EditorInfo;Ljava/lang/Object;)V
    .locals 1

    iget-object v0, p0, Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;->controller:Lcom/custom/gboard/StudioKeyboardController;
    invoke-virtual {v0, p1, p2}, Lcom/custom/gboard/StudioKeyboardController;->beforeActivate(Landroid/view/inputmethod/EditorInfo;Ljava/lang/Object;)V

    invoke-super {p0, p1, p2}, Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;->e(Landroid/view/inputmethod/EditorInfo;Ljava/lang/Object;)V

    iget-object v0, p0, Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;->controller:Lcom/custom/gboard/StudioKeyboardController;
    invoke-virtual {v0, p1}, Lcom/custom/gboard/StudioKeyboardController;->afterActivate(Landroid/view/inputmethod/EditorInfo;)V
    return-void
.end method

.method public eh(Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;)V
    .locals 2

    if-eqz p2, :call_super
    iget-object v0, p2, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->c:Lafuu;
    sget-object v1, Lafuu;->b:Lafuu;
    if-ne v0, v1, :call_super
    iget-object v0, p0, Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;->controller:Lcom/custom/gboard/StudioKeyboardController;
    invoke-virtual {v0, p1, p2}, Lcom/custom/gboard/StudioKeyboardController;->onBeforeBodyViewAttach(Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;)V

    :call_super
    invoke-super {p0, p1, p2}, Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;->eh(Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;)V

    if-eqz p2, :done
    iget-object v0, p2, Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;->c:Lafuu;
    sget-object v1, Lafuu;->b:Lafuu;
    if-ne v0, v1, :done
    iget-object v0, p0, Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;->controller:Lcom/custom/gboard/StudioKeyboardController;
    invoke-virtual {v0, p1, p2}, Lcom/custom/gboard/StudioKeyboardController;->onAfterBodyViewAttach(Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;)V

    :done
    return-void
.end method

.method public ei(IIII)V
    .locals 1

    invoke-super {p0, p1, p2, p3, p4}, Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;->ei(IIII)V
    iget-object v0, p0, Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;->controller:Lcom/custom/gboard/StudioKeyboardController;
    invoke-virtual {v0, p3, p4}, Lcom/custom/gboard/StudioKeyboardController;->onContextSelectionChanged(II)V
    return-void
.end method

.method public cF(JJ)V
    .locals 1

    invoke-super {p0, p1, p2, p3, p4}, Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;->cF(JJ)V
    iget-object v0, p0, Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;->controller:Lcom/custom/gboard/StudioKeyboardController;
    invoke-virtual {v0, p1, p2, p3, p4}, Lcom/custom/gboard/StudioKeyboardController;->onStateChanged(JJ)V
    return-void
.end method

.method public f()V
    .locals 1

    iget-object v0, p0, Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;->controller:Lcom/custom/gboard/StudioKeyboardController;
    invoke-virtual {v0}, Lcom/custom/gboard/StudioKeyboardController;->onDeactivate()V
    invoke-super {p0}, Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;->f()V
    return-void
.end method

.method public m(Lacjd;)Z
    .locals 5

    const/4 v0, 0x0
    const/4 v1, 0x0
    const/4 v2, 0x0
    if-eqz p1, :chk_pre
    iget-object v3, p1, Lacjd;->a:Lafqb;
    if-eqz v3, :chk_kd
    invoke-virtual {v3}, Lafqb;->name()Ljava/lang/String;
    move-result-object v0

    :chk_kd
    invoke-virtual {p1}, Lacjd;->g()Lafru;
    move-result-object v3
    if-eqz v3, :chk_pre
    iget v1, v3, Lafru;->d:I
    iget-object v2, v3, Lafru;->f:Ljava/lang/Object;

    :chk_pre
    iget-object v3, p0, Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;->controller:Lcom/custom/gboard/StudioKeyboardController;
    invoke-virtual {v3, v0, v1, v2}, Lcom/custom/gboard/StudioKeyboardController;->preHandleEvent(Ljava/lang/String;ILjava/lang/Object;)Z
    move-result v4
    if-eqz v4, :call_super
    const/4 v3, 0x1
    return v3

    :call_super
    invoke-super {p0, p1}, Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;->m(Lacjd;)Z
    move-result v4

    iget-object v3, p0, Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;->controller:Lcom/custom/gboard/StudioKeyboardController;
    invoke-virtual {v3, v4, v0, v1, v2}, Lcom/custom/gboard/StudioKeyboardController;->postHandleEvent(ZLjava/lang/String;ILjava/lang/Object;)V
    return v4
.end method
