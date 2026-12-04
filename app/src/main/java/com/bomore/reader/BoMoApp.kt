package com.bomore.reader

import android.app.Application
import coil.Coil
import coil.ImageLoaderFactory
import com.bomore.reader.network.BypassNetworkClient

class BoMoApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Coil.setImageLoader(newImageLoader())
    }

    override fun newImageLoader() = BypassNetworkClient.createImageLoader(this)
}
