package com.thepeak.ghostchat

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val btnStart = findViewById<Button>(R.id.btnStart)
        val etName = findViewById<EditText>(R.id.etName)
        val etRoom = findViewById<EditText>(R.id.etRoom)

        btnStart.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                val serviceIntent = Intent(this, OverlayChatService::class.java).apply {
                    putExtra("USER_NAME", etName.text.toString().ifBlank { "THE PEAK" })
                    putExtra("ROOM_ID", etRoom.text.toString().ifBlank { "goats" })
                }
                startService(serviceIntent)
                finish()
            }
        }
    }
}
