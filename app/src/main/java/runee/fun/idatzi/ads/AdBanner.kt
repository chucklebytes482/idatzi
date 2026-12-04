package runee.fun.idatzi.ads

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.ump.UserMessagingPlatform

/** ID unit banner AdMob dari akun pemilik. */
object AdsConfig {
    const val BANNER_AD_UNIT_ID = "ca-app-pub-3625755605602275/3225799563"
}

/** Banner AdMob standar di bagian bawah layar. */
@Composable
fun AdBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val adView = remember {
        AdView(context).apply {
            setAdSize(AdSize.BANNER)
            adUnitId = AdsConfig.BANNER_AD_UNIT_ID
        }
    }
    DisposableEffect(adView) {
        // Iklan hanya dimuat jika consent mengizinkan (UMP).
        if (UserMessagingPlatform.getConsentInformation(context).canRequestAds()) {
            adView.loadAd(AdRequest.Builder().build())
        }
        onDispose { adView.destroy() }
    }
    AndroidView(
        factory = { adView },
        modifier = modifier.fillMaxWidth().navigationBarsPadding()
    )
}
