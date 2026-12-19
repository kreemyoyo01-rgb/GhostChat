package com.thepeak.ghostchat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences("GhostChatPrefs", Context.MODE_PRIVATE)

        val etUserName = findViewById<EditText>(R.id.etUserName)
        val etRoomId = findViewById<EditText>(R.id.etRoomId)
        val etUserColor = findViewById<EditText>(R.id.etUserColor)
        val etAvatarUrl = findViewById<EditText>(R.id.etAvatarUrl)
        val etBannerUrl = findViewById<EditText>(R.id.etBannerUrl)
        val spTargetLang = findViewById<Spinner>(R.id.spTargetLang)
        val btnStart = findViewById<Button>(R.id.btnStart)

        val langs = listOf("Arabic", "English", "French", "Spanish")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, langs)
        spTargetLang.adapter = adapter

        etUserName.setText(prefs.getString("USER_NAME", "THE PEAK"))
        etRoomId.setText(prefs.getString("ROOM_ID", "goats"))
        etUserColor.setText(prefs.getString("USER_COLOR", "#5865F2"))
        etAvatarUrl.setText(prefs.getString("USER_AVATAR", ""))
        etBannerUrl.setText(prefs.getString("USER_BANNER", ""))
        val savedLang = prefs.getString("TARGET_LANG", "Arabic")
        val langIdx = langs.indexOf(savedLang).takeIf { it >= 0 } ?: 0
        spTargetLang.setSelection(langIdx)

        btnStart.setOnClickListener {
            val uName = etUserName.text.toString().trim().ifEmpty { "THE PEAK" }
            val rId = etRoomId.text.toString().trim().ifEmpty { "goats" }
            val uColor = etUserColor.text.toString().trim().ifEmpty { "#5865F2" }
            val uAvatar = etAvatarUrl.text.toString().trim()
            val uBanner = etBannerUrl.text.toString().trim()
            val tLang = langs[spTargetLang.selectedItemPosition]

            prefs.edit()
                .putString("USER_NAME", uName)
                .putString("ROOM_ID", rId)
                .putString("USER_COLOR", uColor)
                .putString("USER_AVATAR", uAvatar)
                .putString("USER_BANNER", uBanner)
                .putString("TARGET_LANG", tLang)
                .apply()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
                Toast.makeText(this, "اسمح بالظهور فوق التطبيقات ثم اضغط تاني", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            val serviceIntent = Intent(this, OverlayChatService::class.java).apply {
                putExtra("USER_NAME", uName)
                putExtra("ROOM_ID", rId)
            }
            startService(serviceIntent)
            Toast.makeText(this, "تم تشغيل GhostChat v3.0!", Toast.LENGTH_SHORT).show()
            moveTaskToBack(true)
        }
    }
}
