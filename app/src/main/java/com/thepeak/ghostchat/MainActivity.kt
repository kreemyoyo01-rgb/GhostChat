package com.thepeak.ghostchat

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.database.FirebaseDatabase

class MainActivity : AppCompatActivity() {

    private var selectedColor = "#5865F2"
    private var selectedColor2 = "#9B59B6"
    private val MAX_EMOJIS = 30

    private val pickAvatarLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            getSharedPreferences("GhostChatPrefs", Context.MODE_PRIVATE)
                .edit().putString("USER_AVATAR", uri.toString()).apply()
            Toast.makeText(this, "تم حفظ صورة/GIF البروفايل!", Toast.LENGTH_SHORT).show()
        }
    }

    private val pickEmojiLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val prefs = getSharedPreferences("GhostChatPrefs", Context.MODE_PRIVATE)
            val saved = prefs.getStringSet("CUSTOM_EMOJIS", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
            if (saved.size >= MAX_EMOJIS) {
                Toast.makeText(this, "وصلت للحد الأقصى ($MAX_EMOJIS إيموجي)!", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            saved.add(uri.toString())
            prefs.edit().putStringSet("CUSTOM_EMOJIS", saved).apply()
            findViewById<Button>(R.id.btnPickEmoji).text = "+ إضافة إيموجي (${saved.size}/$MAX_EMOJIS)"
            Toast.makeText(this, "تمت إضافة الإيموجي المخصص للشات العائم!", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences("GhostChatPrefs", Context.MODE_PRIVATE)
        val etHandle = findViewById<EditText>(R.id.etHandle)
        val etUserName = findViewById<EditText>(R.id.etUserName)
        val etRoomId = findViewById<EditText>(R.id.etRoomId)
        val tvPreview = findViewById<TextView>(R.id.tvPreviewName)
        val paletteLayout = findViewById<LinearLayout>(R.id.colorPaletteLayout)
        val btnPickAvatar = findViewById<Button>(R.id.btnPickAvatar)
        val btnPickEmoji = findViewById<Button>(R.id.btnPickEmoji)
        val spTargetLang = findViewById<Spinner>(R.id.spTargetLang)
        val btnStart = findViewById<Button>(R.id.btnStart)

        val langs = listOf("Arabic", "English", "French", "Spanish")
        spTargetLang.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, langs)

        etHandle.setText(prefs.getString("USER_HANDLE", "thepeak"))
        etUserName.setText(prefs.getString("USER_NAME", "THE PEAK"))
        etRoomId.setText(prefs.getString("ROOM_ID", "goats"))
        selectedColor = prefs.getString("USER_COLOR", "#5865F2") ?: "#5865F2"
        selectedColor2 = prefs.getString("USER_COLOR_2", "#9B59B6") ?: "#9B59B6"
        val currentEmojis = prefs.getStringSet("CUSTOM_EMOJIS", emptySet())?.size ?: 0
        btnPickEmoji.text = "+ إضافة إيموجي ($currentEmojis/$MAX_EMOJIS)"

        val savedLang = prefs.getString("TARGET_LANG", "Arabic")
        spTargetLang.setSelection(langs.indexOf(savedLang).takeIf { it >= 0 } ?: 0)

        fun updatePreview() {
            val name = etUserName.text.toString().ifBlank { "THE PEAK" }
            tvPreview.text = "معاينة: $name"
            tvPreview.setTextColor(Color.parseColor(selectedColor))
            val gd = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor(selectedColor), Color.parseColor(selectedColor2))
            ).apply { cornerRadius = 16f }
            tvPreview.background = gd
        }
        updatePreview()

        val presets = listOf(
            Pair("#5865F2", "#9B59B6"), // Discord Indigo-Purple
            Pair("#E74C3C", "#8E44AD"), // Crimson-Violet
            Pair("#1ABC9C", "#3498DB"), // Teal-Blue
            Pair("#F1C40F", "#E67E22"), // Gold-Orange
            Pair("#FF4757", "#2F3542"), // Red-Dark
            Pair("#2ECC71", "#16A085"), // Emerald
            Pair("#FFFFFF", "#B5BAC1")  // Clean Silver
        )

        presets.forEach { (c1, c2) ->
            val circle = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(90, 90).apply { setMargins(8, 0, 8, 0) }
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.parseColor(c1), Color.parseColor(c2))
                ).apply { shape = GradientDrawable.OVAL }
                setOnClickListener {
                    selectedColor = c1
                    selectedColor2 = c2
                    updatePreview()
                }
            }
            paletteLayout.addView(circle)
        }

        btnPickAvatar.setOnClickListener { pickAvatarLauncher.launch("image/*") }
        btnPickEmoji.setOnClickListener { pickEmojiLauncher.launch("image/*") }

        btnStart.setOnClickListener {
            val handle = etHandle.text.toString().trim().lowercase().ifEmpty { "thepeak" }
            val uName = etUserName.text.toString().trim().ifEmpty { "THE PEAK" }
            val rId = etRoomId.text.toString().trim().ifEmpty { "goats" }
            val tLang = langs[spTargetLang.selectedItemPosition]

            prefs.edit()
                .putString("USER_HANDLE", handle)
                .putString("USER_NAME", uName)
                .putString("ROOM_ID", rId)
                .putString("USER_COLOR", selectedColor)
                .putString("USER_COLOR_2", selectedColor2)
                .putString("TARGET_LANG", tLang)
                .apply()

            // تسجيل اليوزر الثابت في Firebase لنظام الأصدقاء
            FirebaseDatabase.getInstance().getReference("users/$handle").setValue(
                mapOf("name" to uName, "color" to selectedColor, "color2" to selectedColor2)
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                startActivity(intent)
                Toast.makeText(this, "اسمح بالظهور فوق التطبيقات ثم اضغط تاني", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            val serviceIntent = Intent(this, OverlayChatService::class.java).apply {
                putExtra("USER_NAME", uName)
                putExtra("ROOM_ID", rId)
            }
            startService(serviceIntent)
            moveTaskToBack(true)
        }
    }
}
