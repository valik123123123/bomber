package com.obdbridge

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private val btPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    } else {
        emptyArray()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        val status = TextView(this).apply { text = "Bluetooth device MAC:" }
        val macInput = EditText(this).apply { hint = "Example: AA:BB:CC:DD:EE:FF" }
        val startButton = Button(this).apply { text = "Start OBD Bridge" }
        val stopButton = Button(this).apply { text = "Stop" }
        val info = TextView(this).apply {
            text = "TCP server port: 8765\nPC connect: tcp://PHONE_IP:8765"
            setPadding(0, 32, 0, 0)
        }

        layout.addView(status)
        layout.addView(macInput)
        layout.addView(startButton)
        layout.addView(stopButton)
        layout.addView(info)
        setContentView(layout)

        val bluetoothEnabled = (getSystemService(BluetoothManager::class.java)?.adapter != null)
        if (!bluetoothEnabled) status.text = "Bluetooth is unavailable"

        startButton.setOnClickListener {
            requestPermissionsAndStart(macInput.text.toString().trim())
        }
        stopButton.setOnClickListener {
            stopService(Intent(this, ObdBridgeService::class.java))
        }
    }

    private fun requestPermissionsAndStart(mac: String) {
        val missing = btPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing, 100)
            return
        }
        val intent = Intent(this, ObdBridgeService::class.java).apply {
            putExtra(ObdBridgeService.EXTRA_MAC, mac)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }
}
