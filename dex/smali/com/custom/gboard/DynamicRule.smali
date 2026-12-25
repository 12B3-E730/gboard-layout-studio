.class public final Lcom/custom/gboard/DynamicRule;
.super Ljava/lang/Object;
.source "DynamicRule.java"

# instance fields
.field public whenMode:Ljava/lang/String;
.field public suffix:Ljava/lang/String;
.field public overrides:[Lcom/custom/gboard/DynamicKeyOverride;

# direct methods
.method public constructor <init>()V
    .locals 1

    invoke-direct {p0}, Ljava/lang/Object;-><init>()V
    const-string v0, ""
    iput-object v0, p0, Lcom/custom/gboard/DynamicRule;->whenMode:Ljava/lang/String;
    iput-object v0, p0, Lcom/custom/gboard/DynamicRule;->suffix:Ljava/lang/String;
    const/4 v0, 0x0
    new-array v0, v0, [Lcom/custom/gboard/DynamicKeyOverride;
    iput-object v0, p0, Lcom/custom/gboard/DynamicRule;->overrides:[Lcom/custom/gboard/DynamicKeyOverride;
    return-void
.end method
