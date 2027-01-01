package io.github.est716.authenticator

import android.app.Application
import io.github.est716.authenticator.security.SecurityController

class AuthenticatorApplication : Application() {
    internal lateinit var security: SecurityController
        private set

    override fun onCreate() {
        super.onCreate()
        security = SecurityController(this)
    }
}
