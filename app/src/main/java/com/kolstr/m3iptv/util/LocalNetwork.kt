package com.kolstr.m3iptv.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

const val ANDROID_17_SDK = 37

@SuppressLint("InlinedApi")
const val LOCAL_NETWORK_PERMISSION = Manifest.permission.ACCESS_LOCAL_NETWORK

/**
 * Android 17+ blocks connections to local network addresses unless the app holds the
 * ACCESS_LOCAL_NETWORK runtime permission. IPTV playlists and streams may live on a LAN
 * (e.g. a local proxy or provider), so the permission is requested before networking.
 */
@SuppressLint("InlinedApi")
fun needsLocalNetworkPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= ANDROID_17_SDK &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) !=
        PackageManager.PERMISSION_GRANTED

fun hasLocalNetworkPermission(context: Context): Boolean = !needsLocalNetworkPermission(context)
