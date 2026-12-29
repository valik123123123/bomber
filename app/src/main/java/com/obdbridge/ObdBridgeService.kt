package com.obdbridge

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

class ObdBridgeService : Service() {
    companion object {
        const val EXTRA_MAC = "extra_mac"
        private const val CHANNEL_ID = "obd_bridge_channel"
        private const val NOTIFICATION_ID = 1001
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val clients = CopyOnWriteArrayList<Socket>()
    @Volatile private var btSocket: BluetoothSocket? = null
    @Volatile private var tcpServer: ServerSocket? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val mac = intent?.getStringExtra(EXTRA_MAC)?.trim().orEmpty()
        scope.launch { startTcpServer() }
        if (mac.isNotEmpty()) {
            scope.launch { connectBluetooth(mac) }
        }
        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "OBD Bridge",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("OBD Bridge")
            .setContentText("TCP bridge running on port 8765")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun connectBluetooth(mac: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) return

        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        try {
            val device = adapter.getRemoteDevice(mac)
            val socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
            socket.connect()
            btSocket = socket
            socket.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    broadcast("$line\r\n")
                }
            }
        } catch (_: IOException) {
            btSocket = null
        } catch (_: IllegalArgumentException) {
            btSocket = null
        }
    }

    private fun startTcpServer() {
        try {
            val server = ServerSocket(8765)
            tcpServer = server
            while (!server.isClosed) {
                val client = server.accept()
                clients.add(client)
                scope.launch { relayClient(client) }
            }
        } catch (_: IOException) {
            tcpServer = null
        }
    }

    private fun relayClient(client: Socket) {
        try {
            val input = client.getInputStream()
            val buffer = ByteArray(1024)
            while (client.isConnected && !client.isClosed) {
                val count = input.read(buffer)
                if (count == -1) break
                btSocket?.outputStream?.write(buffer, 0, count)
                btSocket?.outputStream?.flush()
            }
        } catch (_: IOException) {
        } finally {
            clients.remove(client)
            try {
                client.close()
            } catch (_: IOException) {
            }
        }
    }

    private fun broadcast(message: String) {
        val bytes = message.toByteArray(Charsets.US_ASCII)
        val iterator = clients.iterator()
        while (iterator.hasNext()) {
            val client = iterator.next()
            try {
                client.getOutputStream().write(bytes)
                client.getOutputStream().flush()
            } catch (_: IOException) {
                clients.remove(client)
                try {
                    client.close()
                } catch (_: IOException) {
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        try {
            tcpServer?.close()
        } catch (_: IOException) {
        }
        try {
            btSocket?.close()
        } catch (_: IOException) {
        }
        clients.forEach {
            try {
                it.close()
            } catch (_: IOException) {
            }
        }
        super.onDestroy()
    }
}
