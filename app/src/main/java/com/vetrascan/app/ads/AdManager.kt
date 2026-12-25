package com.vetrascan.app.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.vetrascan.app.BuildConfig
import com.vetrascan.app.theme.LocalVetraColors
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean

object AdManager {
    private const val TAG = "VetraAdMob"

    // ID Uji Coba resmi Google (dipakai otomatis saat Run/Debug agar aman 100% dari pelanggaran klik sendiri)
    private const val TEST_BANNER_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"
    private const val TEST_INTERSTITIAL_UNIT_ID = "ca-app-pub-3940256099942544/1033173712"

    // ID Unit Iklan asli VetraScan (dipakai otomatis saat Build Release APK/AAB)
    private const val PROD_BANNER_UNIT_ID = "ca-app-pub-7241254960207086/4347129335"
    private const val PROD_INTERSTITIAL_UNIT_ID = "ca-app-pub-7241254960207086/4152880189"

    private val mainHandler = Handler(Looper.getMainLooper())

    val bannerUnitId: String
        get() = if (BuildConfig.DEBUG) TEST_BANNER_UNIT_ID else PROD_BANNER_UNIT_ID

    val interstitialUnitId: String
        get() = if (BuildConfig.DEBUG) TEST_INTERSTITIAL_UNIT_ID else PROD_INTERSTITIAL_UNIT_ID

    // Jeda anti-spam Interstitial: 15 detik di Debug (mudah dites), 90 detik di Release (nyaman untuk pengguna)
    private val interstitialCooldownMs: Long
        get() = if (BuildConfig.DEBUG) 15_000L else 90_000L

    private val initialized = AtomicBoolean(false)
    private val sdkReadyState = mutableStateOf(false)
    val isSdkReady: State<Boolean> get() = sdkReadyState

    private val interstitialStatusState = mutableStateOf("Memuat...")
    val interstitialDebugStatus: State<String> get() = interstitialStatusState

    private var cachedInterstitial: InterstitialAd? = null
    private var isLoadingInterstitial = false
    private var lastInterstitialShownAtMs = 0L

    fun explainErrorCode(code: Int, rawMsg: String): String {
        val cleanMsg = rawMsg.trim().ifBlank { "Internal error" }
        val hint = when {
            cleanMsg.contains("JavascriptEngine", ignoreCase = true) ->
                "WebView/DNS terblokir — matikan Private DNS / AdGuard / VPN di HP"
            code == 2 ->
                "Koneksi terblokir — cek Internet / matikan Private DNS AdGuard"
            code == 3 ->
                "No Fill — belum ada stok iklan"
            else -> cleanMsg
        }
        return "code=$code ($hint)"
    }

    fun initialize(context: Context) {
        val appCtx = context.applicationContext
        if (initialized.compareAndSet(false, true)) {
            try {
                MobileAds.initialize(appCtx) {
                    // Wajib kembali ke Main Thread agar Compose state & InterstitialAd.load() aman 100%
                    mainHandler.post {
                        Log.d(TAG, "MobileAds initialized (debug=${BuildConfig.DEBUG})")
                        sdkReadyState.value = true
                        preloadInterstitial(appCtx)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Gagal init MobileAds: ${e.message}")
                initialized.set(false)
            }
        } else if (cachedInterstitial == null && !isLoadingInterstitial) {
            preloadInterstitial(appCtx)
        }
    }

    fun preloadInterstitial(context: Context) {
        val appCtx = context.applicationContext
        mainHandler.post {
            if (cachedInterstitial != null || isLoadingInterstitial) return@post
            isLoadingInterstitial = true
            interstitialStatusState.value = "Memuat..."
            try {
                InterstitialAd.load(
                    appCtx,
                    interstitialUnitId,
                    AdRequest.Builder().build(),
                    object : InterstitialAdLoadCallback() {
                        override fun onAdLoaded(ad: InterstitialAd) {
                            Log.d(TAG, "Interstitial siap tayang ($interstitialUnitId)")
                            isLoadingInterstitial = false
                            cachedInterstitial = ad
                            interstitialStatusState.value = "Siap"
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            val detail = explainErrorCode(error.code, error.message)
                            Log.w(TAG, "Interstitial gagal muat: $detail")
                            isLoadingInterstitial = false
                            cachedInterstitial = null
                            interstitialStatusState.value = "Gagal $detail"
                        }
                    }
                )
            } catch (e: Exception) {
                Log.w(TAG, "Error preload Interstitial: ${e.message}")
                isLoadingInterstitial = false
                interstitialStatusState.value = "Err: ${e.message}"
            }
        }
    }

    fun showInterstitialIfReady(
        activity: Activity,
        onBeforeShow: () -> Unit = {},
        onFinished: () -> Unit = {}
    ) {
        mainHandler.post {
            if (activity.isFinishing || activity.isDestroyed) {
                onFinished()
                return@post
            }

            val now = SystemClock.elapsedRealtime()
            if (lastInterstitialShownAtMs != 0L && (now - lastInterstitialShownAtMs) < interstitialCooldownMs) {
                onFinished()
                return@post
            }

            val ad = cachedInterstitial
            if (ad == null) {
                preloadInterstitial(activity.applicationContext)
                onFinished()
                return@post
            }

            cachedInterstitial = null
            lastInterstitialShownAtMs = now
            interstitialStatusState.value = "Tayang"

            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    Log.d(TAG, "Interstitial ditutup pengguna")
                    preloadInterstitial(activity.applicationContext)
                    onFinished()
                }

                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    Log.w(TAG, "Interstitial gagal tampil: ${adError.message}")
                    preloadInterstitial(activity.applicationContext)
                    onFinished()
                }
            }

            try {
                onBeforeShow()
                ad.show(activity)
            } catch (e: Exception) {
                Log.w(TAG, "Error show Interstitial: ${e.message}")
                preloadInterstitial(activity.applicationContext)
                onFinished()
            }
        }
    }
}

@Composable
fun AdMobBannerSlot(
    modifier: Modifier = Modifier
) {
    if (LocalInspectionMode.current) return

    val context = LocalContext.current
    val colors = LocalVetraColors.current
    val configuration = LocalConfiguration.current
    val sdkReady by AdManager.isSdkReady
    val fullStatus by AdManager.interstitialDebugStatus
    val adWidthDp = (configuration.screenWidthDp - 32).coerceAtLeast(300)

    val adaptiveSize = remember(context, adWidthDp) {
        try {
            AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, adWidthDp)
        } catch (_: Exception) {
            AdSize.BANNER
        }
    }
    val bannerHeightDp = adaptiveSize.height.coerceAtLeast(50)

    var isLoaded by remember(adWidthDp) { mutableStateOf(false) }
    var failedErrorText by remember(adWidthDp) { mutableStateOf<String?>(null) }

    val adView = remember(context, adWidthDp) {
        AdView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            adUnitId = AdManager.bannerUnitId
            setAdSize(adaptiveSize)
            visibility = View.VISIBLE
            adListener = object : AdListener() {
                override fun onAdLoaded() {
                    Log.d("VetraAdMob", "Banner berhasil dimuat (${AdManager.bannerUnitId})")
                    failedErrorText = null
                    isLoaded = true
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    val detail = AdManager.explainErrorCode(error.code, error.message)
                    Log.w("VetraAdMob", "Banner gagal muat: $detail")
                    isLoaded = false
                    failedErrorText = detail
                }
            }
        }
    }

    LaunchedEffect(adView, sdkReady) {
        if (!isLoaded) {
            failedErrorText = null
            delay(150)
            try {
                adView.loadAd(AdRequest.Builder().build())
            } catch (e: Exception) {
                Log.w("VetraAdMob", "Error loadAd banner: ${e.message}")
                failedErrorText = e.message ?: "Error loadAd"
            }
        }
    }

    DisposableEffect(adView) {
        onDispose {
            try {
                adView.destroy()
            } catch (_: Exception) {
                // Abaikan saat membersihkan view iklan
            }
        }
    }

    // Di Release: sembunyikan bersih jika sedang offline / gagal muat.
    // Di Debug: tampilkan info kode error agar langsung tahu penyebabnya tanpa buka Logcat.
    val err = failedErrorText
    if (err != null) {
        if (!BuildConfig.DEBUG) return
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x22F59E0B))
                .border(1.dp, Color(0x88F59E0B), RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "AdMob Debug — Banner gagal: $err",
                color = colors.textPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Iklan Full: $fullStatus",
                color = colors.textSecondary,
                fontSize = 10.sp,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    val containerModifier = if (isLoaded) {
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceCard.copy(alpha = 0.72f))
            .border(1.dp, colors.borderBottom, RoundedCornerShape(14.dp))
            .padding(vertical = 4.dp)
    } else {
        modifier.fillMaxWidth()
    }

    Box(
        modifier = containerModifier,
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { adView },
            modifier = Modifier
                .fillMaxWidth()
                .height(bannerHeightDp.dp)
        )
    }
}
