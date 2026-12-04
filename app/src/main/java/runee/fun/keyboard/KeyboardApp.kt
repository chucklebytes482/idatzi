package runee.`fun`.keyboard

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes

/**
 * Titik masuk proses. Menyimpan konteks aplikasi agar kode di luar Compose (data, IME, ViewModel)
 * bisa mengambil teks dari resource. Teks mengikuti bahasa perangkat (values-id untuk Indonesia, values untuk selain itu).
 */
class KeyboardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        appContext = this
    }

    companion object {
        @Volatile
        private var appContext: Context? = null

        fun getString(@StringRes id: Int, vararg formatArgs: Any): String =
            checkNotNull(appContext) { "KeyboardApp is not initialized" }.getString(id, *formatArgs)
    }
}
