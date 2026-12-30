package com.mangaverse.mobile.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** Sem nenhuma rede com acesso à internet (não faz pedido nenhum para descobrir). */
fun isOffline(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val network = manager.activeNetwork ?: return true
    return manager.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true
}
