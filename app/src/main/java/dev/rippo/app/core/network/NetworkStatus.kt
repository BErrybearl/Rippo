package dev.rippo.app.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * Safe network connectivity checks for media autoplay and data-saving gates.
 * Falls back to `true` when [ConnectivityManager] is unavailable (e.g. JVM unit tests).
 */
fun isWifiConnected(context: Context): Boolean = runCatching {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return@runCatching true
    val network = manager.activeNetwork ?: return@runCatching false
    val capabilities = manager.getNetworkCapabilities(network) ?: return@runCatching false
    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}.getOrDefault(true)

/**
 * Evaluates whether media (video / GIF / Live Photo) should autoplay for the stored [mode].
 * Supports `"NEVER"`, `"ALWAYS"`, `"WIFI"`, and `"WIFI_ONLY"` (case-insensitive).
 */
fun shouldAutoPlayMedia(mode: String, isWifi: Boolean): Boolean =
    when (mode.trim().uppercase()) {
        "NEVER" -> false
        "ALWAYS" -> true
        "WIFI", "WIFI_ONLY" -> isWifi
        else -> isWifi
    }
