package io.github.mosyokuzgun.corvid

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import io.github.mosyokuzgun.corvid.data.Tls
import okhttp3.OkHttpClient
import io.github.mosyokuzgun.corvid.data.SessionStore
import io.github.mosyokuzgun.corvid.stream.Publisher

class CorvidApp : Application(), SingletonImageLoader.Factory {
    /** the HTTP client of the signed-in server (pinned to its certificate) */
    @Volatile var http: OkHttpClient = Tls.client("")

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { okhttp3.Call.Factory { request -> http.newCall(request) } })) }
        .build()

    lateinit var session: SessionStore
        private set
    lateinit var publisher: Publisher
        private set

    override fun onCreate() {
        super.onCreate()
        session = SessionStore(this)
        publisher = Publisher(this)
    }
}
