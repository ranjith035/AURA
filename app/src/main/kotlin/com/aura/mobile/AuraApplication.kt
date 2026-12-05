package com.aura.mobile

import android.app.Application
import com.aura.mobile.di.AppContainer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class AuraApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        container = AppContainer(this)
    }
}
