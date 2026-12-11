package com.freebuff.audiolink.net

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import androidx.core.content.ContextCompat
import java.net.InetAddress

/**
 * Small Wi-Fi Direct helper. Wi-Fi Direct makes its own Wi-Fi group, so the
 * host phone acts like a small hotspot without the normal hotspot setting.
 * Some phones do not support it. The normal hotspot and a manual IP also work.
 */
class WifiDirectHelper(context: Context, private val onMessage: (String) -> Unit) {

    private val appContext = context.applicationContext
    private val manager: WifiP2pManager? =
        appContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager

    private var channel: WifiP2pManager.Channel? = null
    private var receiver: BroadcastReceiver? = null

    var peers: List<WifiP2pDevice> = emptyList()
        private set

    var groupOwnerAddress: InetAddress? = null
        private set

    var groupSsid: String? = null
        private set

    var groupPassphrase: String? = null
        private set

    /** Called when this phone joins, or forms, a Wi-Fi Direct group. */
    var onConnected: ((InetAddress?) -> Unit)? = null

    fun start() {
        val m = manager
        if (m == null) {
            onMessage("This phone has no Wi-Fi Direct.")
            return
        }
        try {
            if (channel == null) {
                channel = m.initialize(appContext, appContext.mainLooper) {
                    onMessage("Wi-Fi Direct stopped.")
                }
            }
            if (receiver == null) {
                val r = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        when (intent.action) {
                            WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> requestPeers()
                            WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> requestConnectionInfo()
                        }
                    }
                }
                receiver = r
                val filter = IntentFilter().apply {
                    addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
                    addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
                }
                ContextCompat.registerReceiver(appContext, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            }
        } catch (e: Exception) {
            onMessage("Wi-Fi Direct error: ${e.message}")
        }
    }

    fun stop() {
        val r = receiver ?: return
        try {
            appContext.unregisterReceiver(r)
        } catch (_: Exception) {
        }
        receiver = null
        channel = null
    }

    fun createGroup() {
        val m = manager ?: return
        val ch = channel ?: return
        m.createGroup(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onMessage("Wi-Fi Direct group created.")
                requestGroupInfo()
            }

            override fun onFailure(reason: Int) {
                onMessage("Group failed (code $reason). Turn off the normal hotspot first.")
            }
        })
    }

    fun discover() {
        val m = manager ?: return
        val ch = channel ?: return
        m.discoverPeers(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onMessage("Searching for nearby phones...")
            }

            override fun onFailure(reason: Int) {
                onMessage("Search failed (code $reason). Check Wi-Fi and the location setting.")
            }
        })
    }

    fun connect(device: WifiP2pDevice) {
        val m = manager ?: return
        val ch = channel ?: return
        val config = WifiP2pConfig().apply {
            deviceAddress = device.deviceAddress
            wps.setup = WpsInfo.PBC
            groupOwnerIntent = 0
        }
        m.connect(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onMessage("Connecting to ${device.deviceName}...")
            }

            override fun onFailure(reason: Int) {
                onMessage("Connect failed (code $reason).")
            }
        })
    }

    private fun requestPeers() {
        val m = manager ?: return
        val ch = channel ?: return
        m.requestPeers(ch) { list ->
            peers = list.deviceList.toList()
            onMessage("${peers.size} phone(s) found.")
        }
    }

    private fun requestGroupInfo() {
        val m = manager ?: return
        val ch = channel ?: return
        m.requestGroupInfo(ch) { group ->
            if (group != null) {
                groupSsid = group.networkName
                groupPassphrase = group.passphrase
                onMessage("Group ready: ${group.networkName}")
            }
        }
    }

    private fun requestConnectionInfo() {
        val m = manager ?: return
        val ch = channel ?: return
        m.requestConnectionInfo(ch) { info ->
            if (info.groupFormed) {
                groupOwnerAddress = info.groupOwnerAddress
                if (info.isGroupOwner) {
                    onMessage("This phone is the group owner.")
                } else {
                    onMessage("Joined the host group.")
                }
                onConnected?.invoke(info.groupOwnerAddress)
            }
        }
    }
}
