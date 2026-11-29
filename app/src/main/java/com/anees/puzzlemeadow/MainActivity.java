package com.anees.puzzlemeadow;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.Calendar;
import java.util.concurrent.TimeUnit;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;

public class MainActivity extends Activity {

    // ===== TEST AD UNIT IDs (Google official). REPLACE with your real IDs before release =====
    private static final String BANNER_ID       = "ca-app-pub-3940256099942544/9214589741";
    private static final String INTERSTITIAL_ID = "ca-app-pub-3940256099942544/1033173712";
    private static final String REWARDED_ID     = "ca-app-pub-3940256099942544/5224354917";

    private WebView webView;
    private AdView adView;
    private InterstitialAd interstitialAd;
    private boolean pendingShowInterstitial = false;
    private RewardedAd rewardedAd;
    private boolean pendingShowRewarded = false;
    private boolean rewardEarned = false;
    private long lastBackPress = 0;
    // Banner retry: the banner used to load exactly once in onCreate, so one failed
    // load left it empty forever. Retry 30s after a failure; reload on resume if empty.
    private Handler bannerHandler = new Handler(Looper.getMainLooper());
    private boolean bannerLoaded = false;
    private final Runnable bannerRetry = new Runnable() {
        @Override public void run() { loadBanner(); }
    };

    private void loadBanner() {
        if (adView != null) adView.loadAd(new AdRequest.Builder().build());
    }

    // ---------- Back button: WebView history first, then page handler, then double-back to exit ----------
    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) { webView.goBack(); return; }
        if (webView == null) { super.onBackPressed(); return; }
        webView.evaluateJavascript("window.onAndroidBack&&window.onAndroidBack()", value -> runOnUiThread(() -> {
            if ("true".equals(value)) return; // page handled it (closed a popup / went home)
            long now = System.currentTimeMillis();
            if (now - lastBackPress < 2000) {
                finish();
            } else {
                lastBackPress = now;
                Toast.makeText(MainActivity.this, "Press back again to exit", Toast.LENGTH_SHORT).show();
            }
        }));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#FCB69F"));
        root.setFitsSystemWindows(true);

        webView = new WebView(this);
        webView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);           // localStorage = best score save
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        webView.setWebViewClient(new WebViewClient());
        webView.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        webView.addJavascriptInterface(new Bridge(), "Android");
        webView.loadUrl("file:///android_asset/index.html");
        root.addView(webView);

        adView = new AdView(this);
        adView.setAdUnitId(BANNER_ID);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int widthDp = (int) (dm.widthPixels / dm.density);
        adView.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(this, widthDp));
        root.addView(adView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);

        MobileAds.initialize(this, status -> {});
        adView.setAdListener(new AdListener() {
            @Override public void onAdLoaded() {
                bannerLoaded = true;
                bannerHandler.removeCallbacks(bannerRetry);
            }
            @Override public void onAdFailedToLoad(LoadAdError e) {
                bannerLoaded = false;
                bannerHandler.postDelayed(bannerRetry, 30000);
            }
        });
        loadBanner();
        loadInterstitial();
        loadRewarded();
        setupNotifications();
    }

    // ---------- JS bridge ----------
    private class Bridge {
        @JavascriptInterface
        public void showInterstitial() { runOnUiThread(MainActivity.this::showInterstitialAd); }

        @JavascriptInterface
        public void showRewardedAd() { runOnUiThread(MainActivity.this::showRewardedAd); }

        // Refill notice: the game calls these when the hints/peeks pool drops
        // below full (schedule) and when it is refilled early by an ad (cancel).
        @JavascriptInterface
        public void scheduleRefillNotice() { runOnUiThread(() -> MainActivity.this.scheduleRefillNotice()); }

        @JavascriptInterface
        public void cancelRefillNotice() { runOnUiThread(() -> MainActivity.this.cancelRefillNotice()); }
    }

    // ---------- Local notifications (no Firebase, no server) ----------
    private static final int NOTIFICATION_PERMISSION_REQUEST = 1001;
    private static final String DAILY_REMINDER_WORK = "daily_reminder";
    private static final String REFILL_NOTICE_WORK = "refill_notice";

    private void setupNotifications() {
        Notifications.createChannel(this);
        scheduleDailyReminder();
        // Android 13+ needs the notification permission at runtime. Ask once;
        // if the user denies, notifications simply do not show — nothing breaks.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    NOTIFICATION_PERMISSION_REQUEST);
        }
    }

    private void scheduleDailyReminder() {
        // First run at the next 10:00 AM local time, then every 24 hours.
        // WorkManager may deliver within an hour or so of that time.
        Calendar now = Calendar.getInstance();
        Calendar next = (Calendar) now.clone();
        next.set(Calendar.HOUR_OF_DAY, 10);
        next.set(Calendar.MINUTE, 0);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (!next.after(now)) next.add(Calendar.DAY_OF_YEAR, 1);
        long delayMs = next.getTimeInMillis() - now.getTimeInMillis();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                ReminderWorker.class, 24, TimeUnit.HOURS)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .build();
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                DAILY_REMINDER_WORK, ExistingPeriodicWorkPolicy.KEEP, request);
    }

    private void scheduleRefillNotice() {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(RefillWorker.class)
                .setInitialDelay(4, TimeUnit.HOURS)
                .addTag("refill_notice")
                .build();
        WorkManager.getInstance(this).enqueueUniqueWork(
                REFILL_NOTICE_WORK, ExistingWorkPolicy.REPLACE, request);
    }

    private void cancelRefillNotice() {
        WorkManager.getInstance(this).cancelUniqueWork(REFILL_NOTICE_WORK);
    }

    private void callJsReward(boolean ok, String reason) {
        // v1.7.2 diagnostic: the reason is embedded in a JS string literal, so strip
        // quotes, backslashes and newlines — a raw AdMob error message could break the call.
        String safe = reason == null ? "" : reason.replace("\\", "").replace("'", "").replace("\"", "").replace("\n", " ").replace("\r", " ");
        runOnUiThread(() -> webView.evaluateJavascript(
                "window.onRewardResult && window.onRewardResult(" + ok + ",'" + safe + "')", null));
    }

    // ---------- Interstitial ----------
    private void loadInterstitial() {
        InterstitialAd.load(this, INTERSTITIAL_ID, new AdRequest.Builder().build(),
                new InterstitialAdLoadCallback() {
                    @Override public void onAdLoaded(InterstitialAd ad) {
                        interstitialAd = ad;
                        // A show was requested while no ad was ready: show it now that one loaded.
                        if (pendingShowInterstitial) { pendingShowInterstitial = false; showInterstitialAd(); }
                    }
                    @Override public void onAdFailedToLoad(LoadAdError e) { interstitialAd = null; pendingShowInterstitial = false; }
                });
    }

    private void showInterstitialAd() {
        if (interstitialAd == null) { pendingShowInterstitial = true; loadInterstitial(); return; }
        pendingShowInterstitial = false;
        interstitialAd.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override public void onAdDismissedFullScreenContent() { interstitialAd = null; loadInterstitial(); }
            @Override public void onAdFailedToShowFullScreenContent(AdError e) { interstitialAd = null; loadInterstitial(); }
        });
        interstitialAd.show(this);
    }

    // ---------- Rewarded ----------
    private void loadRewarded() {
        RewardedAd.load(this, REWARDED_ID, new AdRequest.Builder().build(),
                new RewardedAdLoadCallback() {
                    @Override public void onAdLoaded(RewardedAd ad) {
                        rewardedAd = ad;
                        // A show was requested while no ad was ready: show it now that one loaded.
                        if (pendingShowRewarded) { pendingShowRewarded = false; showRewardedAd(); }
                    }
                    @Override public void onAdFailedToLoad(LoadAdError e) {
                        rewardedAd = null;
                        // Only a real load failure reports to the game — with the real
                        // AdMob error (code + message) so the reason is visible on the phone.
                        if (pendingShowRewarded) { pendingShowRewarded = false; callJsReward(false, "Ad failed to load (code " + e.getCode() + "): " + e.getMessage()); }
                    }
                });
    }

    private void showRewardedAd() {
        if (rewardedAd == null) {
            // Do NOT report failure here: the ad may load a second later.
            pendingShowRewarded = true;
            loadRewarded();
            return;
        }
        pendingShowRewarded = false;
        rewardEarned = false;
        rewardedAd.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override public void onAdDismissedFullScreenContent() {
                rewardedAd = null;
                loadRewarded();
                callJsReward(rewardEarned, rewardEarned ? "ok" : "skipped");
            }
            @Override public void onAdFailedToShowFullScreenContent(AdError e) {
                rewardedAd = null;
                loadRewarded();
                callJsReward(false, "Ad failed to show: " + e.getMessage());
            }
        });
        rewardedAd.show(this, item -> rewardEarned = true);
    }

    // ---------- Lifecycle ----------
    @Override protected void onPause()   { if (adView != null) adView.pause();  webView.onPause();  super.onPause(); }
    @Override protected void onResume()  { super.onResume(); webView.onResume(); if (adView != null) { adView.resume(); if (!bannerLoaded) loadBanner(); } }
    @Override protected void onDestroy() { bannerHandler.removeCallbacks(bannerRetry); if (adView != null) adView.destroy(); webView.destroy(); super.onDestroy(); }
}
