package com.thepeak.ghostchat

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.database.FirebaseDatabase

class MainActivity : AppCompatActivity() {

    private var selectedColor = "#5865F2"
    private var selectedColor2 = "#9B59B6"
    private val MAX_EMOJIS = 30
    private var currentUiLang = "ar"

    private val pickAvatarLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            getSharedPreferences("GhostChatPrefs", Context.MODE_PRIVATE)
                .edit().putString("USER_AVATAR", uri.toString()).apply()
            val msg = when (currentUiLang) {
                "en" -> "Avatar/GIF saved!"
                "es" -> "¡Avatar/GIF guardado!"
                else -> "تم حفظ صورة/GIF البروفايل!"
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private val pickEmojiLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val prefs = getSharedPreferences("GhostChatPrefs", Context.MODE_PRIVATE)
            val saved = prefs.getStringSet("CUSTOM_EMOJIS", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
            if (saved.size >= MAX_EMOJIS) {
                val fullMsg = when (currentUiLang) {
                    "en" -> "Max limit reached ($MAX_EMOJIS emojis)!"
                    "es" -> "¡Límite máximo alcanzado ($MAX_EMOJIS emojis)!"
                    else -> "وصلت للحد الأقصى ($MAX_EMOJIS إيموجي)!"
                }
                Toast.makeText(this, fullMsg, Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            saved.add(uri.toString())
            prefs.edit().putStringSet("CUSTOM_EMOJIS", saved).apply()
            applyUiLanguage(currentUiLang, saved.size)
            val okMsg = when (currentUiLang) {
                "en" -> "Custom emoji added to overlay!"
                "es" -> "¡Emoji añadido al chat flotante!"
                else -> "تمت إضافة الإيموجي المخصص للشات العائم!"
            }
            Toast.makeText(this, okMsg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyUiLanguage(lang: String, emojiCount: Int) {
        currentUiLang = lang
        val lblAppLang = findViewById<TextView>(R.id.lblAppLang)
        val lblHandle = findViewById<TextView>(R.id.lblHandle)
        val lblDisplayName = findViewById<TextView>(R.id.lblDisplayName)
        val lblRoomId = findViewById<TextView>(R.id.lblRoomId)
        val lblColor = findViewById<TextView>(R.id.lblColor)
        val lblTargetLang = findViewById<TextView>(R.id.lblTargetLang)
        val btnPickAvatar = findViewById<Button>(R.id.btnPickAvatar)
        val btnPickEmoji = findViewById<Button>(R.id.btnPickEmoji)
        val btnStart = findViewById<Button>(R.id.btnStart)
        val etUserName = findViewById<EditText>(R.id.etUserName)
        val tvPreview = findViewById<TextView>(R.id.tvPreviewName)
        val uName = etUserName.text.toString().ifBlank { "THE PEAK" }

        when (lang) {
            "en" -> {
                lblAppLang.text = "App Language"
                lblHandle.text = "Fixed Username (@username)"
                lblDisplayName.text = "Display Name"
                lblRoomId.text = "Room / Group ID"
                lblColor.text = "Choose Name / Profile Color (Gradient)"
                lblTargetLang.text = "Overlay Chat Translation Language"
                btnPickAvatar.text = "Pick Avatar/GIF"
                btnPickEmoji.text = "+ Add Emoji ($emojiCount/$MAX_EMOJIS)"
                btnStart.text = "Save & Launch Floating Chat"
                tvPreview.text = "Preview: $uName"
            }
            "es" -> {
                lblAppLang.text = "Idioma de la app"
                lblHandle.text = "Usuario fijo (@username)"
                lblDisplayName.text = "Nombre visible"
                lblRoomId.text = "Sala / Grupo (Room ID)"
                lblColor.text = "Color del nombre / perfil (Gradiente)"
                lblTargetLang.text = "Idioma de traducción del chat"
                btnPickAvatar.text = "Elegir Avatar/GIF"
                btnPickEmoji.text = "+ Añadir Emoji ($emojiCount/$MAX_EMOJIS)"
                btnStart.text = "Guardar y abrir chat flotante"
                tvPreview.text = "Vista previa: $uName"
            }
            else -> {
                lblAppLang.text = "لغة التطبيق / App Language"
                lblHandle.text = "اليوزر الثابت (@username)"
                lblDisplayName.text = "اسم العرض (Display Name)"
                lblRoomId.text = "الغرفة / الجروب (Room ID)"
                lblColor.text = "اختر لون الاسم / البروفايل (Gradient)"
                lblTargetLang.text = "لغة الترجمة في الشات العائم"
                btnPickAvatar.text = "اختيار صورة/GIF"
                btnPickEmoji.text = "+ إضافة إيموجي ($emojiCount/$MAX_EMOJIS)"
                btnStart.text = "حفظ وتشغيل الشات العائم"
                tvPreview.text = "معاينة: $uName"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences("GhostChatPrefs", Context.MODE_PRIVATE)
        val spAppLang = findViewById<Spinner>(R.id.spAppLang)
        val etHandle = findViewById<EditText>(R.id.etHandle)
        val etUserName = findViewById<EditText>(R.id.etUserName)
        val etRoomId = findViewById<EditText>(R.id.etRoomId)
        val tvPreview = findViewById<TextView>(R.id.tvPreviewName)
        val paletteLayout = findViewById<LinearLayout>(R.id.colorPaletteLayout)
        val btnPickAvatar = findViewById<Button>(R.id.btnPickAvatar)
        val btnPickEmoji = findViewById<Button>(R.id.btnPickEmoji)
        val spTargetLang = findViewById<Spinner>(R.id.spTargetLang)
        val btnStart = findViewById<Button>(R.id.btnStart)

        val appLangLabels = listOf("العربية (Arabic)", "English", "Español (Spanish)")
        val appLangCodes = listOf("ar", "en", "es")
        spAppLang.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, appLangLabels)

        val savedUiLang = prefs.getString("APP_UI_LANG", "ar") ?: "ar"
        spAppLang.setSelection(appLangCodes.indexOf(savedUiLang).takeIf { it >= 0 } ?: 0)

        val langs = listOf("Arabic", "English", "French", "Spanish")
        spTargetLang.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, langs)

        etHandle.setText(prefs.getString("USER_HANDLE", "thepeak"))
        etUserName.setText(prefs.getString("USER_NAME", "THE PEAK"))
        etRoomId.setText(prefs.getString("ROOM_ID", "goats"))
        selectedColor = prefs.getString("USER_COLOR", "#5865F2") ?: "#5865F2"
        selectedColor2 = prefs.getString("USER_COLOR_2", "#9B59B6") ?: "#9B59B6"
        val currentEmojis = prefs.getStringSet("CUSTOM_EMOJIS", emptySet())?.size ?: 0

        val savedLang = prefs.getString("TARGET_LANG", "Arabic")
        spTargetLang.setSelection(langs.indexOf(savedLang).takeIf { it >= 0 } ?: 0)

        fun updatePreview() {
            val name = etUserName.text.toString().ifBlank { "THE PEAK" }
            tvPreview.text = when (currentUiLang) {
                "en" -> "Preview: $name"
                "es" -> "Vista previa: $name"
                else -> "معاينة: $name"
            }
            tvPreview.setTextColor(Color.parseColor(selectedColor))
            val gd = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor(selectedColor), Color.parseColor(selectedColor2))
            ).apply { cornerRadius = 16f }
            tvPreview.background = gd
        }

        spAppLang.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val code = appLangCodes[position]
                prefs.edit().putString("APP_UI_LANG", code).apply()
                val count = prefs.getStringSet("CUSTOM_EMOJIS", emptySet())?.size ?: 0
                applyUiLanguage(code, count)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        applyUiLanguage(savedUiLang, currentEmojis)
        updatePreview()

        val presets = listOf(
            Pair("#5865F2", "#9B59B6"),
            Pair("#E74C3C", "#8E44AD"),
            Pair("#1ABC9C", "#3498DB"),
            Pair("#F1C40F", "#E67E22"),
            Pair("#FF4757", "#2F3542"),
            Pair("#2ECC71", "#16A085"),
            Pair("#FFFFFF", "#B5BAC1")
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

            FirebaseDatabase.getInstance().getReference("users/$handle").setValue(
                mapOf("name" to uName, "color" to selectedColor, "color2" to selectedColor2)
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                startActivity(intent)
                val permMsg = when (currentUiLang) {
                    "en" -> "Allow overlay permission then press again"
                    "es" -> "Permite superposición y pulsa de nuevo"
                    else -> "اسمح بالظهور فوق التطبيقات ثم اضغط تاني"
                }
                Toast.makeText(this, permMsg, Toast.LENGTH_LONG).show()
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
