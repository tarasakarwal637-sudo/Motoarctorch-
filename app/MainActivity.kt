package com.example.motoarctorch

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var toggleBtn: Button
    private lateinit var stopBtn: Button
    private var torchState = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            startTorchService(TorchGestureService.ACTION_TOGGLE_MANUAL)
        }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == TorchGestureService.BROADCAST_STATE) {
                torchState = intent.getBooleanExtra(TorchGestureService.EXTRA_TORCH_STATE, false)
                updateUi()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        toggleBtn = findViewById(R.id.toggleBtn)
        stopBtn = findViewById(R.id.stopBtn)

        updateUi()

        toggleBtn.setOnClickListener {
            if (hasRequiredPermissions()) {
                startTorchService(TorchGestureService.ACTION_TOGGLE_MANUAL)
            } else {
                requestNeededPermissions()
            }
        }

        stopBtn.setOnClickListener {
            val intent = Intent(this, TorchGestureService::class.java).apply {
                action = TorchGestureService.ACTION_STOP_SERVICE
            }
            startService(intent)
            torchState = false
            updateUi()
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(TorchGestureService.BROADCAST_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(stateReceiver, filter)
        }
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(stateReceiver)
        } catch (_: Exception) {
        }
    }

    private fun hasRequiredPermissions(): Boolean {
        val cameraGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return cameraGranted && notifGranted
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun startTorchService(serviceAction: String) {
        val intent = Intent(this, TorchGestureService::class.java).apply {
            action = serviceAction
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun updateUi() {
        statusText.text = if (torchState) "Torch: ON" else "Torch: OFF"
    }
}
