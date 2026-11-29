package com.ab25cq.douga;

import android.app.*;
import android.os.*;
import android.widget.Toast;
import com.android.billingclient.api.*;
import java.util.*;
import java.util.function.Consumer;

/** A non-consumable one-time product. Never grants editing features or starts a subscription. */
public final class DonationBilling implements PurchasesUpdatedListener {
    private final Activity activity;
    private final BillingClient client;
    private final Consumer<String> label;
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean connecting,owned,pending,busy,closed,launchWhenReady;
    private final Set<String> acknowledging=new HashSet<>();
    DonationBilling(Activity a,Consumer<String> label){activity=a;this.label=label;
        client=BillingClient.newBuilder(a).setListener(this).enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()).enableAutoServiceReconnection().build();connect();}
    private void ui(Runnable r){main.post(()->{if(!closed&&!activity.isDestroyed())r.run();});}
    private void say(String text){ui(()->Toast.makeText(activity,text,Toast.LENGTH_LONG).show());}
    private void connect(){if(connecting||closed)return;connecting=true;client.startConnection(new BillingClientStateListener(){
        public void onBillingSetupFinished(BillingResult result){connecting=false;if(result.getResponseCode()==BillingClient.BillingResponseCode.OK){refreshPurchases();if(launchWhenReady){launchWhenReady=false;ui(()->donate());}}else if(launchWhenReady){launchWhenReady=false;say("Google Playに接続できません。Playストアからインストールしたアプリでお試しください。");}}
        public void onBillingServiceDisconnected(){connecting=false;}
    });}
    public void donate(){if(closed||busy)return;if(owned){say("寄付は購入済みです。ありがとうございます。");return;}if(pending){say("お支払いは保留中です。Google Playで完了すると反映されます。");return;}
        if(!client.isReady()){launchWhenReady=true;connect();return;}busy=true;ui(()->label.accept("寄付を確認中…"));
        QueryProductDetailsParams.Product product=QueryProductDetailsParams.Product.newBuilder().setProductId("donate").setProductType(BillingClient.ProductType.INAPP).build();
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(Collections.singletonList(product)).build(),(result,details)->ui(()->{
            busy=false;updateLabel();if(result.getResponseCode()!=BillingClient.BillingResponseCode.OK||details.getProductDetailsList().isEmpty()){new AlertDialog.Builder(activity).setTitle("寄付").setMessage("現在、寄付商品を取得できません。\n\nGoogle Play Consoleで商品ID「donate」の一回払い商品を有効にし、Playストアのテスト配信または本番配信からインストールしてください。").setPositiveButton("閉じる",null).show();return;}
            ProductDetails p=details.getProductDetailsList().get(0);List<ProductDetails.OneTimePurchaseOfferDetails> offers=p.getOneTimePurchaseOfferDetailsList();ProductDetails.OneTimePurchaseOfferDetails offer=offers!=null&&!offers.isEmpty()?offers.get(0):p.getOneTimePurchaseOfferDetails();
            if(offer==null){say("購入可能な寄付商品がありません。");return;}
            new AlertDialog.Builder(activity).setTitle("寄付  "+offer.getFormattedPrice()).setMessage("開発を応援する一回きりのお支払いです。自動更新はありません。編集機能は寄付なしでもすべて使えます。\n\n購入内容は次のGoogle Play画面で確認できます。").setNegativeButton("閉じる",null).setPositiveButton("Google Playで購入",(d,w)->{
                BillingFlowParams.ProductDetailsParams item=BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(p).setOfferToken(offer.getOfferToken()).build();
                BillingResult r=client.launchBillingFlow(activity,BillingFlowParams.newBuilder().setProductDetailsParamsList(Collections.singletonList(item)).build());if(r.getResponseCode()!=BillingClient.BillingResponseCode.OK)handleError(r);
            }).show();
        }));
    }
    public void refreshPurchases(){if(closed||!client.isReady())return;client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),(result,purchases)->{if(result.getResponseCode()==BillingClient.BillingResponseCode.OK)ui(()->{owned=false;pending=false;for(Purchase p:purchases)process(p);updateLabel();});});}
    @Override public void onPurchasesUpdated(BillingResult result,List<Purchase> purchases){if(result.getResponseCode()==BillingClient.BillingResponseCode.OK&&purchases!=null)ui(()->{for(Purchase p:purchases)process(p);});else if(result.getResponseCode()!=BillingClient.BillingResponseCode.USER_CANCELED)handleError(result);}
    private void process(Purchase p){if(!p.getProducts().contains("donate")||!activity.getPackageName().equals(p.getPackageName())||p.getPurchaseToken().isEmpty())return;
        if(p.getPurchaseState()==Purchase.PurchaseState.PENDING){pending=true;updateLabel();say("お支払いは保留中です。完了後に自動で反映します。");return;}
        if(p.getPurchaseState()!=Purchase.PurchaseState.PURCHASED)return;
        if(p.isAcknowledged()){owned=true;pending=false;updateLabel();return;}
        if(!acknowledging.add(p.getPurchaseToken()))return;
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.getPurchaseToken()).build(),result->ui(()->{acknowledging.remove(p.getPurchaseToken());if(result.getResponseCode()==BillingClient.BillingResponseCode.OK){owned=true;pending=false;updateLabel();say("寄付ありがとうございます。");}else{say("購入の確定処理を再試行します。後でもう一度アプリを開いてください。");}}));
    }
    private void handleError(BillingResult r){if(r.getResponseCode()==BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED){refreshPurchases();say("購入状況を確認しています。");}else say("購入を完了できませんでした（"+r.getResponseCode()+"）。Google Playの接続を確認してください。");}
    private void updateLabel(){ui(()->label.accept(owned?"♡ 寄付済み":pending?"寄付・保留中":"♡ 寄付"));}
    public void close(){closed=true;main.removeCallbacksAndMessages(null);client.endConnection();}
}
