package jp.midnight.player;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;
import com.google.android.gms.ads.*;
import com.google.android.ump.*;

/** Owns the banner and consent lifecycle independently of playback. */
final class AdController {
    private final Activity activity;
    private final FrameLayout slot;
    private final Runnable updateOptions;
    private final ConsentInformation consent;
    private AdView banner;
    private boolean initializing, destroyed;
    private int width;

    AdController(Activity activity, FrameLayout slot, Runnable updateOptions) {
        this.activity=activity; this.slot=slot; this.updateOptions=updateOptions;
        consent=UserMessagingPlatform.getConsentInformation(activity);
    }
    void start() {
        ConsentRequestParameters params=new ConsentRequestParameters.Builder().build();
        consent.requestConsentInfoUpdate(activity,params,()->{
            if(destroyed) return;
            updateOptions.run();
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity,error->{
                if(!destroyed) { updateOptions.run(); maybeLoad(); }
            });
        },error->{ if(!destroyed) { updateOptions.run(); maybeLoad(); } });
        maybeLoad();
    }
    boolean privacyOptionsRequired() {
        return consent.getPrivacyOptionsRequirementStatus()==ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED;
    }
    void privacyOptions() {
        UserMessagingPlatform.showPrivacyOptionsForm(activity,error->{ if(!destroyed) { updateOptions.run(); maybeLoad(); } });
    }
    private void maybeLoad() {
        if(destroyed || !consent.canRequestAds() || initializing) return;
        initializing=true;
        MobileAds.initialize(activity, status->activity.runOnUiThread(()->{
            if(destroyed || !consent.canRequestAds()) return;
            slot.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,orr,ob)->{
                if(r-l!=orr-ol && r>l) loadForWidth(r-l);
            });
            int px=slot.getWidth();
            if(px<=0) px=activity.getResources().getDisplayMetrics().widthPixels;
            loadForWidth(px);
        }));
    }
    private void loadForWidth(int pixels) {
        if(destroyed || !consent.canRequestAds()) return;
        int dp=(int)(pixels/activity.getResources().getDisplayMetrics().density);
        if(dp<=0 || dp==width) return;
        width=dp;
        if(banner!=null) { slot.removeView(banner); banner.destroy(); }
        banner=new AdView(activity);
        banner.setAdUnitId(BuildConfig.BANNER_ID);
        banner.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity,dp));
        banner.setAdListener(new AdListener() {
            @Override public void onAdLoaded() { if(!destroyed) slot.setVisibility(View.VISIBLE); }
            @Override public void onAdFailedToLoad(LoadAdError error) { if(!destroyed) slot.setVisibility(View.GONE); }
        });
        slot.addView(banner,new FrameLayout.LayoutParams(-2,-2,android.view.Gravity.CENTER));
        banner.loadAd(new AdRequest.Builder().build());
    }
    void resume() { if(banner!=null) banner.resume(); }
    void pause() { if(banner!=null) banner.pause(); }
    void destroy() { destroyed=true; if(banner!=null) { slot.removeView(banner); banner.destroy(); banner=null; } }
}
