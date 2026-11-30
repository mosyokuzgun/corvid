package io.github.mosyokuzgun.corvid

import android.app.Application
import io.github.mosyokuzgun.corvid.data.SessionStore
import io.github.mosyokuzgun.corvid.stream.Publisher

class CorvidApp : Application() {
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
