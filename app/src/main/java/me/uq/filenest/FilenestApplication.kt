package me.uq.filenest

import android.app.Application
import com.google.android.gms.ads.MobileAds

class FilenestApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        MobileAds.initialize(this)
    }
}
