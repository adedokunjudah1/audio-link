package com.freebuff.audiolink

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.freebuff.audiolink.audio.MediaAudioReader
import com.freebuff.audiolink.audio.OpusCodec
import com.freebuff.audiolink.databinding.ActivityHostBinding
import com.freebuff.audiolink.net.HostServer
import com.freebuff.audiolink.net.NetUtils
import com.freebuff.audiolink.net.Protocol
import com.freebuff.audiolink.net.WifiDirectHelper
import com.freebuff.audiolink.ui.QrCode
import io.github.jaredmdobson.concentus.OpusEncoder

/**
 * Phone A: the host. It reads the audio of a local MP3 or MP4 file, encodes
 * it with Opus, and sends it over UDP. Its own speaker stays quiet. For a
 * video file the picture shows here on the muted video view.
 */
class HostActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHostBinding
    private val server = HostServer()
    private val reader = MediaAudioReader()

    private var encoder: OpusEncoder? = null
    private var uri: Uri? = null
    private var isVideo = false
    private val pairingCode = (1000..9999).random().toString()
    private var wifi: WifiDirectHelper? = null

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { selected ->
        if (selected != null) {
            try {
                contentResolver.takePersistableUriPermission(selected, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            uri = selected
            isVideo = contentResolver.getType(selected)?.startsWith("video") == true
            binding.tvFile.text = selected.lastPathSegment ?: selected.toString()
            binding.vidPreview.visibility = if (isVideo) View.VISIBLE else View.GONE
            status("File ready. Press Start.")
        }
    }

    private val wifiPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ -> startWifiDirect() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHostBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        server.onEvent = { message -> runOnUiThread { status(message) } }

        binding.tvCode.text = pairingCode
        binding.btnStop.isEnabled = false

        binding.btnPick.setOnClickListener { pickFile.launch(arrayOf("audio/*", "video/*")) }
        binding.btnStart.setOnClickListener { startSending() }
        binding.btnStop.setOnClickListener { stopSending() }
        binding.btnWifiDirect.setOnClickListener { requestWifiDirect() }

        if (!server.start(Protocol.PORT, pairingCode)) {
            status("Cannot open port ${Protocol.PORT}.")
        }
        showAddress()
    }

    override fun onResume() {
        super.onResume()
        showAddress()
    }

    private fun showAddress() {
        val ip = NetUtils.localIpv4() ?: "0.0.0.0"
        binding.tvAddress.text = "Host IP: $ip\nUDP port: ${Protocol.PORT}"
        binding.ivQr.setImageBitmap(QrCode.create("ALINK1:$ip:${Protocol.PORT}:$pairingCode", 512))
    }

    private fun status(text: String) {
        binding.tvStatus.text = text
    }

    private fun startSending() {
        val file = uri
        if (file == null) {
            status("Choose an MP3 or MP4 file first.")
            return
        }
        if (!server.isRunning) {
            if (!server.start(Protocol.PORT, pairingCode)) return
        }
        stopSending()

        val enc = OpusCodec.newEncoder()
        encoder = enc
        val sink = object : MediaAudioReader.Sink {
            override fun onFrame(pcm: ShortArray, length: Int, mediaPosMs: Long) {
                val out = ByteArray(4000)
                val n = try {
                    enc.encode(pcm, 0, Protocol.FRAME_SAMPLES, out, 0, out.size)
                } catch (e: Exception) {
                    0
                }
                if (n > 0) server.sendAudio(out, n, mediaPosMs)
            }

            override fun onFinished() {
                runOnUiThread { status("The file is finished.") }
            }

            override fun onError(message: String) {
                runOnUiThread { status(message) }
            }
        }
        reader.start(this, file, sink)

        if (isVideo) {
            binding.vidPreview.setOnPreparedListener { player ->
                player.setVolume(0f, 0f)   // Mute phone A.
                player.start()
            }
            binding.vidPreview.setVideoURI(file)
            binding.vidPreview.visibility = View.VISIBLE
            binding.vidPreview.start()
        }

        binding.btnStart.isEnabled = false
        binding.btnStop.isEnabled = true
        status(
            if (server.hasClient) "Sending to phone B."
            else "Waiting. Let phone B join with the code."
        )
    }

    private fun stopSending() {
        reader.stop()
        encoder = null
        binding.vidPreview.stopPlayback()
        binding.btnStart.isEnabled = true
        binding.btnStop.isEnabled = false
    }

    private fun requestWifiDirect() {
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
            startWifiDirect()
        }
    }

    private fun startWifiDirect() {
        val helper = wifi ?: WifiDirectHelper(this) { message -> runOnUiThread { status(message) } }
            .also { wifi = it }
        helper.start()
        helper.createGroup()
    }

    override fun onDestroy() {
        super.onDestroy()
        reader.stop()
        server.stop()
        wifi?.stop()
    }
}
