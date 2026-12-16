package dev.duma.android.hal.client.example

import android.app.Application

class ExampleApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Must run here: HAL starts this app's provider process without any UI, and Application.onCreate is the only
        // code guaranteed to have run by then (docs/spec/embedded-plugins.md). A no-op in the `client` role.
        FlavorProfile.install(this)
    }
}
