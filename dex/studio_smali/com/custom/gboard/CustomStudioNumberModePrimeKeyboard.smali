.class public Lcom/custom/gboard/CustomStudioNumberModePrimeKeyboard;
.super Lcom/custom/gboard/CustomStudioPrimeKeyboard;
.source "CustomStudioNumberModePrimeKeyboard.smali"

.method public constructor <init>(Landroid/content/Context;Laemr;Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Lafuk;)V
    .locals 0

    invoke-direct/range {p0 .. p5}, Lcom/custom/gboard/CustomStudioPrimeKeyboard;-><init>(Landroid/content/Context;Laemr;Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;Lcom/google/android/libraries/inputmethod/metadata/ImeDef;Lafuk;)V
    return-void
.end method

.method protected cQ(JJ)I
    .locals 4

    xor-long v0, p3, p1
    const-wide/16 v2, 0x2
    and-long/2addr v0, v2
    cmp-long p0, v0, v2
    if-nez p0, :fallback

    invoke-static {p3, p4}, Lafui;->h(J)Z
    move-result p0
    if-eqz p0, :off
    const p0, 0x7f1402a2
    return p0

    :off
    const p0, 0x7f1402a1
    return p0

    :fallback
    invoke-static {p1, p2, p3, p4}, Lafui;->b(JJ)I
    move-result p0
    return p0
.end method
