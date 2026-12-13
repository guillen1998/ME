.class public Ldev/apkforge/feature/PlayerActivity;
.super Landroid/app/Activity;
.source "PlayerActivity.java"


# static fields
.field public static final STREAM_URL:Ljava/lang/String; = "__URL__"


# direct methods
.method public constructor <init>()V
    .registers 1

    .line 10
    invoke-direct {p0}, Landroid/app/Activity;-><init>()V

    return-void
.end method


# virtual methods
.method protected onCreate(Landroid/os/Bundle;)V
    .registers 4

    .line 13
    invoke-super {p0, p1}, Landroid/app/Activity;->onCreate(Landroid/os/Bundle;)V

    .line 14
    new-instance p1, Landroid/widget/VideoView;

    invoke-direct {p1, p0}, Landroid/widget/VideoView;-><init>(Landroid/content/Context;)V

    .line 15
    new-instance v0, Landroid/widget/MediaController;

    invoke-direct {v0, p0}, Landroid/widget/MediaController;-><init>(Landroid/content/Context;)V

    .line 16
    invoke-virtual {v0, p1}, Landroid/widget/MediaController;->setAnchorView(Landroid/view/View;)V

    .line 17
    invoke-virtual {p1, v0}, Landroid/widget/VideoView;->setMediaController(Landroid/widget/MediaController;)V

    .line 18
    const-string v0, "__URL__"

    invoke-static {v0}, Landroid/net/Uri;->parse(Ljava/lang/String;)Landroid/net/Uri;

    move-result-object v0

    invoke-virtual {p1, v0}, Landroid/widget/VideoView;->setVideoURI(Landroid/net/Uri;)V

    .line 19
    invoke-virtual {p1}, Landroid/widget/VideoView;->requestFocus()Z

    .line 20
    invoke-virtual {p1}, Landroid/widget/VideoView;->start()V

    .line 21
    new-instance v0, Landroid/widget/FrameLayout$LayoutParams;

    const/4 v1, -0x1

    invoke-direct {v0, v1, v1}, Landroid/widget/FrameLayout$LayoutParams;-><init>(II)V

    invoke-virtual {p0, p1, v0}, Ldev/apkforge/feature/PlayerActivity;->setContentView(Landroid/view/View;Landroid/view/ViewGroup$LayoutParams;)V

    .line 22
    return-void
.end method
