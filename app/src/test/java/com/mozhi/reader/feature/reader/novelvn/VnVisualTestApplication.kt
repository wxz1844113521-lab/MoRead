package com.mozhi.reader.feature.reader.novelvn

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.imageDecoderEnabled

class VnVisualTestApplication : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: Context): ImageLoader = ImageLoader.Builder(context).imageDecoderEnabled(false).build()
}