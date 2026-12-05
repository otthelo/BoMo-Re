package com.bomore.reader

import android.app.Application
import android.content.Context
import coil.Coil
import coil.ImageLoaderFactory
import com.bomore.reader.network.BypassNetworkClient

class BoMoApp : Application(), ImageLoaderFactory {

    companion object {
        lateinit var appContext: Context
            private set
    }

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
        Coil.setImageLoader(newImageLoader())
    }

    override fun newImageLoader() = BypassNetworkClient.createImageLoader(this)
}
