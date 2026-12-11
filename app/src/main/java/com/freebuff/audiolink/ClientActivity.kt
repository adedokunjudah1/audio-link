package com.freebuff.audiolink

import android.Manifest
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pDevice
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.SeekBar
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.freebuff.audiolink.databinding.ActivityClientBinding
import com.freebuff.audiolink.net.ClientLink
import com.freebuff.audiolink.net.Protocol
import com.freebuff.audiolink.net.WifiDirectHelper

/**
 * Phone B: it joins the host and plays the sound.
 * The buffer sets the delay that keeps the sound smooth.
 * The sync offset moves the sound earlier or later, to line it up with the
 * picture on phone A.
 */
class ClientActivity : AppCompatActivity() {

    private lateinit var binding: ActivityClientBinding
    private val link = ClientLink { message -> runOnUiThread { status(message) } }
    private val handler = Handler(Looper.getMainLooper())

    private var wifi: WifiDirectHelper? = null
    private var peers: List<WifiP2pDevice> = emptyList()

    private val wifiPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ -> startWifiSearch() }

    private val pollPeers = object : Runnable {
        private var left = 8
        override fun run() {
            refreshPeers()
            if (left-- > 0) handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityClientBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        binding.sbBuffer.max = 580
        binding.sbBuffer.progress = 130
        binding.sbOffset.max = 1000
        binding.sbOffset.progress = 500

        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                applySettings()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
        binding.sbBuffer.setOnSeekBarChangeListener(listener)
        binding.sbOffset.setOnSeekBarChangeListener(listener)

        binding.btnJoin.setOnClickListener { join() }
        binding.btnStop.setOnClickListener { stopLink() }
        binding.btnDiscover.setOnClickListener { requestWifiSearch() }
        binding.btnConnectPeer.setOnClickListener { connectPeer() }

        applySettings()
    }

    private fun applySettings() {
        val buffer = 20 + binding.sbBuffer.progress
        val offset = binding.sbOffset.progress - 500
        val target = (buffer + offset).coerceAtLeast(30)
        link.setTargetMs(target)
        binding.tvBuffer.text = "Buffer: $buffer ms"
        val sign = if (offset >= 0) "+" else ""
        binding.tvOffset.text = "Sync offset: $sign$offset ms (phone B delay: $target ms)"
    }

    private fun status(text: String) {
        binding.tvStatus.text = text
    }

    private fun join() {
        val ip = binding.etIp.text.toString().trim()
        val code = binding.etCode.text.toString().trim()
        if (ip.isEmpty()) {
            status("Enter the host IP. It is shown on phone A.")
            return
        }
        if (code.length != 4) {
            status("Enter the 4-digit code.")
            return
        }
        status("Connecting...")
        Thread {
            val ok = link.join(ip, Protocol.PORT, code)
            runOnUiThread {
                if (ok) {
                    status("Connected. Song starts on phone A.")
                    binding.btnJoin.isEnabled = false
                } else {
                    status("No answer. Check the IP, the code and the Wi-Fi.")
                }
            }
        }.start()
    }

    private fun stopLink() {
        link.stop()
        binding.btnJoin.isEnabled = true
        status("Stopped.")
    }

    private fun requestWifiSearch() {
        val permissions = if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            wifiPermissions.launch(missing.toTypedArray())
        } else {
            startWifiSearch()
        }
    }

    private fun startWifiSearch() {
        val helper = wifi ?: WifiDirectHelper(this) { message -> runOnUiThread { status(message) } }
            .also { created ->
                created.onConnected = { address ->
                    runOnUiThread {
                        if (address != null) {
                            binding.etIp.setText(address.hostAddress)
                            status("Host IP set to ${address.hostAddress}. Enter the code.")
                        }
                    }
                }
                wifi = created
            }
        helper.start()
        helper.discover()
        handler.removeCallbacks(pollPeers)
        handler.postDelayed(pollPeers, 2000)
    }

    private fun refreshPeers() {
        val helper = wifi ?: return
        peers = helper.peers
        val names = peers.map { "${it.deviceName} (${it.deviceAddress})" }
        binding.spPeers.adapter =
            ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        if (peers.isNotEmpty()) {
            status("${peers.size} phone(s) found. Choose the host and press Connect.")
        }
    }

    private fun connectPeer() {
        val helper = wifi ?: return
        val index = binding.spPeers.selectedItemPosition
        if (index < 0 || index >= peers.size) {
            status("Press Find first, then choose the host phone.")
            return
        }
        helper.connect(peers[index])
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        link.stop()
        wifi?.stop()
    }
}
