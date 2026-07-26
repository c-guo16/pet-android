package com.example.pet_android.data.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Location data containing latitude, longitude, and optional city name.
 */
data class LocationData(
    val latitude: Double,
    val longitude: Double,
    val city: String? = null
)

/**
 * Service for obtaining the device's current location using Android native LocationManager.
 * Uses GPS and Network providers — no Google Play Services dependency, works on all Chinese phones.
 * Provides both coordinates and reverse-geocoded city name.
 */
class LocationService(private val context: Context) {

    companion object {
        private const val TAG = "LocationService"
        /** Timeout for requesting a fresh location fix (milliseconds). */
        private const val LOCATION_TIMEOUT_MS = 10_000L
    }

    private val locationManager: LocationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    /**
     * Check if location permissions are granted.
     */
    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Get the current location. Returns null if permissions are not granted
     * or location cannot be determined.
     *
     * Strategy:
     * 1. Try to get a fresh fix from GPS or Network provider (with timeout).
     * 2. Fall back to the best last-known location from any provider.
     */
    suspend fun getCurrentLocation(): LocationData? {
        if (!hasLocationPermission()) {
            Log.w(TAG, "Location permission not granted")
            return null
        }

        return try {
            // Try fresh location first, fall back to last known
            val location = getFreshLocation() ?: getBestLastKnownLocation()
            if (location == null) {
                Log.w(TAG, "Unable to determine location")
                return null
            }

            val city = reverseGeocode(location.latitude, location.longitude)
            val result = LocationData(
                latitude = location.latitude,
                longitude = location.longitude,
                city = city
            )
            Log.d(TAG, "Location obtained: lat=${result.latitude}, lng=${result.longitude}, city=${result.city}")
            result
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get location", e)
            null
        }
    }

    /**
     * Request a fresh location fix from the best available provider.
     * Tries GPS first, then Network. Returns the first successful fix within the timeout.
     */
    @Suppress("MissingPermission")
    private suspend fun getFreshLocation(): Location? {
        // Determine which providers are available
        val hasGps = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        val hasNetwork = locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)

        if (!hasGps && !hasNetwork) {
            Log.w(TAG, "No location providers enabled")
            return null
        }

        // Prefer network provider for speed (good enough for weather), fall back to GPS
        val provider = when {
            hasNetwork -> LocationManager.NETWORK_PROVIDER
            hasGps -> LocationManager.GPS_PROVIDER
            else -> return null
        }

        return withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
            requestSingleUpdate(provider)
        }
    }

    /**
     * Request a single location update from the specified provider.
     * Suspends until a fix is received or the coroutine is cancelled.
     */
    @Suppress("MissingPermission")
    private suspend fun requestSingleUpdate(provider: String): Location? {
        return suspendCancellableCoroutine { cont ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    locationManager.removeUpdates(this)
                    cont.resume(location)
                }

                @Deprecated("Deprecated in API level 29, but must override for older devices")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {
                    // No-op, required for older API compatibility
                }

                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {
                    locationManager.removeUpdates(this)
                    cont.resume(null)
                }
            }

            cont.invokeOnCancellation {
                locationManager.removeUpdates(listener)
            }

            try {
                locationManager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                Log.d(TAG, "Requested single update from $provider")
            } catch (e: Exception) {
                Log.w(TAG, "requestSingleUpdate failed for $provider: ${e.message}")
                cont.resume(null)
            }
        }
    }

    /**
     * Get the best last-known location from all available providers.
     * Picks the most recent one.
     */
    @Suppress("MissingPermission")
    private fun getBestLastKnownLocation(): Location? {
        val providers = locationManager.getProviders(true)
        var bestLocation: Location? = null

        for (provider in providers) {
            try {
                val location = locationManager.getLastKnownLocation(provider)
                if (location != null) {
                    if (bestLocation == null || location.time > bestLocation.time) {
                        bestLocation = location
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "getLastKnownLocation failed for $provider: ${e.message}")
            }
        }

        if (bestLocation != null) {
            Log.d(TAG, "Best last known location from providers: lat=${bestLocation.latitude}, lng=${bestLocation.longitude}")
        }
        return bestLocation
    }

    /**
     * Reverse geocode coordinates to a city name.
     * Returns null if geocoding fails.
     */
    private fun reverseGeocode(latitude: Double, longitude: Double): String? {
        return try {
            @Suppress("DEPRECATION")
            val addresses = Geocoder(context, Locale.CHINA)
                .getFromLocation(latitude, longitude, 1)
            if (!addresses.isNullOrEmpty()) {
                val address = addresses[0]
                // Prefer locality (city), fall back to subAdminArea or adminArea (province)
                address.locality ?: address.subAdminArea ?: address.adminArea
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Reverse geocoding failed: ${e.message}")
            null
        }
    }
}
