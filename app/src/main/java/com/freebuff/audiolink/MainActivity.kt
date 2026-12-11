package com.freebuff.audiolink

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.freebuff.audiolink.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnHost.setOnClickListener {
            startActivity(Intent(this, HostActivity::class.java))
        }
        binding.btnJoin.setOnClickListener {
            startActivity(Intent(this, ClientActivity::class.java))
        }
    }
}
