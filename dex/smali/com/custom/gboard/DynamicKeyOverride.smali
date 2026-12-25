.class public final Lcom/custom/gboard/DynamicKeyOverride;
.super Ljava/lang/Object;
.source "DynamicKeyOverride.java"

# instance fields
.field public viewName:Ljava/lang/String;
.field public viewId:I
.field public press:Ljava/lang/String;
.field public label:Ljava/lang/String;
.field public shiftPress:Ljava/lang/String;
.field public shiftLabel:Ljava/lang/String;
.field public popups:[Ljava/lang/String;
.field public shiftPopups:[Ljava/lang/String;
.field public popupLabels:[Ljava/lang/String;
.field public shiftPopupLabels:[Ljava/lang/String;

# direct methods
.method public constructor <init>()V
    .locals 1

    invoke-direct {p0}, Ljava/lang/Object;-><init>()V
    const-string v0, ""
    iput-object v0, p0, Lcom/custom/gboard/DynamicKeyOverride;->viewName:Ljava/lang/String;
    iput-object v0, p0, Lcom/custom/gboard/DynamicKeyOverride;->press:Ljava/lang/String;
    iput-object v0, p0, Lcom/custom/gboard/DynamicKeyOverride;->label:Ljava/lang/String;
    iput-object v0, p0, Lcom/custom/gboard/DynamicKeyOverride;->shiftPress:Ljava/lang/String;
    iput-object v0, p0, Lcom/custom/gboard/DynamicKeyOverride;->shiftLabel:Ljava/lang/String;
    const/4 v0, 0x0
    iput v0, p0, Lcom/custom/gboard/DynamicKeyOverride;->viewId:I
    const/4 v0, 0x0
    iput-object v0, p0, Lcom/custom/gboard/DynamicKeyOverride;->popups:[Ljava/lang/String;
    iput-object v0, p0, Lcom/custom/gboard/DynamicKeyOverride;->shiftPopups:[Ljava/lang/String;
    iput-object v0, p0, Lcom/custom/gboard/DynamicKeyOverride;->popupLabels:[Ljava/lang/String;
    iput-object v0, p0, Lcom/custom/gboard/DynamicKeyOverride;->shiftPopupLabels:[Ljava/lang/String;
    return-void
.end method
