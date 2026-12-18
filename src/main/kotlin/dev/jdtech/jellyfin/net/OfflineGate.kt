package dev.jdtech.jellyfin.net

import java.io.IOException
import okhttp3.Interceptor

/**
 * Thrown in place of any request while the app is in offline mode. It's an [IOException], so it's
 * met where a server that can't be reached already is.
 */
class OfflineModeException : IOException("Offline mode is on: no server is asked")

/**
 * Refuses every request, before it's sent, while [online] says no, so nothing reaches a server in
 * offline mode, whichever part of the app asks.
 */
internal fun offlineGate(online: () -> Boolean): Interceptor = Interceptor { chain ->
    if (!online()) throw OfflineModeException()
    chain.proceed(chain.request())
}
