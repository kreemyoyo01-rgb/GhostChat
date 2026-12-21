package com.thepeak.ghostchat
import kotlin.concurrent.thread
import java.net.URL
import org.json.JSONObject
import android.app.AlertDialog
import android.os.Looper
import android.os.Handler
import android.text.Editable
import android.text.TextWatcher

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Switch
import android.provider.Settings
import android.util.Base64
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.database.*
import java.io.ByteArrayOutputStream

class MainActivity : AppCompatActivity() {

    private var selectedColor = "#5865F2"
    private var selectedColor2 = "#9B59B6"
    private val MAX_EMOJIS = 30
    private var currentUiLang = "ar"
    
    private var maReplyUser: String? = null
    private var maReplyText: String? = null
    private val maTypingHandler = Handler(Looper.getMainLooper())
    private var maStopTyping: Runnable? = null

    private var activeRoom = "goats"
    private var chatListener: ChildEventListener? = null
    private var chatRef: DatabaseReference? = null

    // تحويل الصورة/الـ GIF إلى نص Base64 خفيف ليُحفظ في Firebase ويظهر لجميع الأصدقاء
    private fun uriToBase64(uri: Uri, maxSizePx: Int): String? {
        return try {
            val mime = contentResolver.getType(uri) ?: ""
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            // إذا كان الملف GIF وحجمه خفيف أقل من 350KB نرفعه كما هو للحفاظ على الحركة
            if (mime.contains("gif") && bytes.size <= 350_000) {
                return "data:image/gif;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
            // ضغط الصور الثابتة لتكون خفيفة وسريعة جداً في الألعاب
            val original = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val ratio = minOf(maxSizePx.toFloat() / original.width, maxSizePx.toFloat() / original.height, 1f)
            val w = (original.width * ratio).toInt().coerceAtLeast(1)
            val h = (original.height * ratio).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(original, w, h, true)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.WEBP, 80, out)
            "data:image/webp;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    private val pickAvatarLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val b64 = uriToBase64(uri, 128)
            if (b64 == null) {
                Toast.makeText(this, "فشل قراءة الصورة أو حجمها كبير جداً", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            val prefs = getSharedPreferences("GhostChatPrefs", Context.MODE_PRIVATE)
            val handle = prefs.getString("USER_HANDLE", "thepeak") ?: "thepeak"
            prefs.edit().putString("USER_AVATAR", b64).apply()
            FirebaseDatabase.getInstance().getReference("users/$handle/avatar").setValue(b64)
            val msg = when (currentUiLang) {
                "en" -> "Avatar/GIF uploaded for all friends!"
                "es" -> "¡Avatar/GIF subido para todos!"
                else -> "تم رفع صورة/GIF البروفايل لكل الأصدقاء!"
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private val pickEmojiLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val prefs = getSharedPreferences("GhostChatPrefs", Context.MODE_PRIVATE)
            val saved = prefs.getStringSet("CUSTOM_EMOJIS", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
            if (saved.size >= MAX_EMOJIS) {
                Toast.makeText(this, "وصلت للحد الأقصى ($MAX_EMOJIS)!", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            val b64 = uriToBase64(uri, 64)
            if (b64 == null) {
                Toast.makeText(this, "فشل ضغط الإيموجي", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            saved.add(b64)
            prefs.edit().putStringSet("CUSTOM_EMOJIS", saved).apply()
            // مزامنة الإيموجي مع الجروب على Firebase ليظهر للجميع تلقائياً
            FirebaseDatabase.getInstance().getReference("rooms/$activeRoom/emojis").push().setValue(b64)
            applyUiLanguage(currentUiLang, saved.size)
            val okMsg = when (currentUiLang) {
                "en" -> "Emoji synced to group!"
                "es" -> "¡Emoji sincronizado con el grupo!"
                else -> "تم رفع الإيموجي للجروب ومزامنته للجميع!"
            }
            Toast.makeText(this, okMsg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyUiLanguage(lang: String, emojiCount: Int) {
        currentUiLang = lang
        val tabProfile = findViewById<Button>(R.id.tabProfile)
        val tabFriends = findViewById<Button>(R.id.tabFriends)
        val tabChat = findViewById<Button>(R.id.tabChat)
        val lblAppLang = findViewById<TextView>(R.id.lblAppLang)
        val lblHandle = findViewById<TextView>(R.id.lblHandle)
        val lblDisplayName = findViewById<TextView>(R.id.lblDisplayName)
        val lblRoomId = findViewById<TextView>(R.id.lblRoomId)
        val lblColor = findViewById<TextView>(R.id.lblColor)
        val lblTargetLang = findViewById<TextView>(R.id.lblTargetLang)
        val btnPickAvatar = findViewById<Button>(R.id.btnPickAvatar)
        val btnPickEmoji = findViewById<Button>(R.id.btnPickEmoji)
        val btnStart = findViewById<Button>(R.id.btnStart)
        val tvPreview = findViewById<TextView>(R.id.tvPreviewName)
        val btnAddFriend = findViewById<Button>(R.id.btnAddFriend)
        val btnJoinGroup = findViewById<Button>(R.id.btnJoinGroup)
        val btnLaunchOverlay = findViewById<Button>(R.id.btnLaunchOverlayFromChat)
        val uName = findViewById<EditText>(R.id.etUserName).text.toString().ifBlank { "THE PEAK" }

        when (lang) {
            "en" -> {
                tabProfile.text = "Profile"; tabFriends.text = "Friends"; tabChat.text = "Chat"
                lblAppLang.text = "App Language"; lblHandle.text = "Fixed Username (@username)"
                lblDisplayName.text = "Display Name"; lblRoomId.text = "Current Room / Group"
                lblColor.text = "Choose Name / Profile Color (Gradient)"
                lblTargetLang.text = "Overlay Translation Language"
                btnPickAvatar.text = "Upload Avatar/GIF"; btnPickEmoji.text = "+ Emoji ($emojiCount/$MAX_EMOJIS)"
                btnStart.text = "Save & Launch Floating Chat"; tvPreview.text = "Preview: $uName"
                btnAddFriend.text = "Add"; btnJoinGroup.text = "Join"; btnLaunchOverlay.text = "Float"
            }
            "es" -> {
                tabProfile.text = "Perfil"; tabFriends.text = "Amigos"; tabChat.text = "Chat"
                lblAppLang.text = "Idioma de la app"; lblHandle.text = "Usuario fijo (@username)"
                lblDisplayName.text = "Nombre visible"; lblRoomId.text = "Sala / Grupo actual"
                lblColor.text = "Color del nombre / perfil (Gradiente)"
                lblTargetLang.text = "Idioma de traducción"
                btnPickAvatar.text = "Subir Avatar/GIF"; btnPickEmoji.text = "+ Emoji ($emojiCount/$MAX_EMOJIS)"
                btnStart.text = "Guardar y abrir chat flotante"; tvPreview.text = "Vista previa: $uName"
                btnAddFriend.text = "Añadir"; btnJoinGroup.text = "Entrar"; btnLaunchOverlay.text = "Flotar"
            }
            else -> {
                tabProfile.text = "البروفايل"; tabFriends.text = "الأصدقاء"; tabChat.text = "الشات"
                lblAppLang.text = "لغة التطبيق / App Language"; lblHandle.text = "اليوزر الثابت (@username)"
                lblDisplayName.text = "اسم العرض (Display Name)"; lblRoomId.text = "الغرفة / الجروب الحالي"
                lblColor.text = "اختر لون الاسم / البروفايل (Gradient)"
                lblTargetLang.text = "لغة الترجمة في الشات العائم"
                btnPickAvatar.text = "رفع صورة/GIF"; btnPickEmoji.text = "+ إضافة إيموجي ($emojiCount/$MAX_EMOJIS)"
                btnStart.text = "حفظ وتشغيل الشات العائم"; tvPreview.text = "معاينة: $uName"
                btnAddFriend.text = "إضافة"; btnJoinGroup.text = "دخول"; btnLaunchOverlay.text = "فتح عائم"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkAppAccessControl()
        

        checkForAppUpdate()
        setContentView(R.layout.activity_main)
        val swAutoFade = findViewById<Switch>(R.id.swAutoFade)
        val fadePrefs = getSharedPreferences("ghostchat_prefs", MODE_PRIVATE)
        swAutoFade.isChecked = fadePrefs.getBoolean("auto_fade_chat", true)
        swAutoFade.setOnCheckedChangeListener { _, isChecked ->
            fadePrefs.edit().putBoolean("auto_fade_chat", isChecked).apply()
        }

        val prefs = getSharedPreferences("GhostChatPrefs", Context.MODE_PRIVATE)
        val sectionProfile = findViewById<View>(R.id.sectionProfile)
        val sectionFriends = findViewById<View>(R.id.sectionFriends)
        val sectionChat = findViewById<View>(R.id.sectionChat)
        val tabProfile = findViewById<Button>(R.id.tabProfile)
        val tabFriends = findViewById<Button>(R.id.tabFriends)
        val tabChat = findViewById<Button>(R.id.tabChat)

        fun switchTab(idx: Int) {
            sectionProfile.visibility = if (idx == 0) View.VISIBLE else View.GONE
            sectionFriends.visibility = if (idx == 1) View.VISIBLE else View.GONE
            sectionChat.visibility = if (idx == 2) View.VISIBLE else View.GONE
            tabProfile.setBackgroundColor(Color.parseColor(if (idx == 0) "#5865F2" else "#2B2D31"))
            tabFriends.setBackgroundColor(Color.parseColor(if (idx == 1) "#5865F2" else "#2B2D31"))
            tabChat.setBackgroundColor(Color.parseColor(if (idx == 2) "#5865F2" else "#2B2D31"))
            tabProfile.setTextColor(Color.parseColor(if (idx == 0) "#FFFFFF" else "#B5BAC1"))
            tabFriends.setTextColor(Color.parseColor(if (idx == 1) "#FFFFFF" else "#B5BAC1"))
            tabChat.setTextColor(Color.parseColor(if (idx == 2) "#FFFFFF" else "#B5BAC1"))
        }

        tabProfile.setOnClickListener { switchTab(0) }
        tabFriends.setOnClickListener { switchTab(1) }
        tabChat.setOnClickListener { switchTab(2) }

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
        activeRoom = prefs.getString("ROOM_ID", "goats") ?: "goats"
        etRoomId.setText(activeRoom)
        selectedColor = prefs.getString("USER_COLOR", "#5865F2") ?: "#5865F2"
        selectedColor2 = prefs.getString("USER_COLOR_2", "#9B59B6") ?: "#9B59B6"
        val currentEmojis = prefs.getStringSet("CUSTOM_EMOJIS", emptySet())?.size ?: 0
        spTargetLang.setSelection(langs.indexOf(prefs.getString("TARGET_LANG", "Arabic")).takeIf { it >= 0 } ?: 0)

        fun updatePreview() {
            val name = etUserName.text.toString().ifBlank { "THE PEAK" }
            tvPreview.text = when (currentUiLang) {
                "en" -> "Preview: $name"
                "es" -> "Vista previa: $name"
                else -> "معاينة: $name"
            }
            tvPreview.setTextColor(Color.WHITE)
            tvPreview.setShadowLayer(4f, 0f, 1f, Color.BLACK)
            tvPreview.background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor(selectedColor), Color.parseColor(selectedColor2))
            ).apply { cornerRadius = 16f }
        }

        spAppLang.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val code = appLangCodes[position]
                prefs.edit().putString("APP_UI_LANG", code).apply()
                applyUiLanguage(code, prefs.getStringSet("CUSTOM_EMOJIS", emptySet())?.size ?: 0)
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
            Pair("#4F545C", "#2B2D31")
        )
        presets.forEach { (c1, c2) ->
            val circle = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(90, 90).apply { setMargins(8, 0, 8, 0) }
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.parseColor(c1), Color.parseColor(c2))
                ).apply { shape = GradientDrawable.OVAL }
                setOnClickListener { selectedColor = c1; selectedColor2 = c2; updatePreview() }
            }
            paletteLayout.addView(circle)
        }

        btnPickAvatar.setOnClickListener { pickAvatarLauncher.launch("image/*") }
        btnPickEmoji.setOnClickListener { pickEmojiLauncher.launch("image/*") }

        fun launchOverlay(room: String) {
            val uName = etUserName.text.toString().trim().ifEmpty { "THE PEAK" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                return
            }
            startService(Intent(this, OverlayChatService::class.java).apply {
                putExtra("USER_NAME", uName)
                putExtra("ROOM_ID", room)
            })
            moveTaskToBack(true)
        }

        btnStart.setOnClickListener {
            val handle = etHandle.text.toString().trim().lowercase().ifEmpty { "thepeak" }
            val uName = etUserName.text.toString().trim().ifEmpty { "THE PEAK" }
            activeRoom = etRoomId.text.toString().trim().ifEmpty { "goats" }
            val avatarB64 = prefs.getString("USER_AVATAR", "") ?: ""
            prefs.edit()
                .putString("USER_HANDLE", handle)
                .putString("USER_NAME", uName)
                .putString("ROOM_ID", activeRoom)
                .putString("USER_COLOR", selectedColor)
                .putString("USER_COLOR_2", selectedColor2)
                .putString("TARGET_LANG", langs[spTargetLang.selectedItemPosition])
                .apply()
            FirebaseDatabase.getInstance().getReference("users/$handle").setValue(
                mapOf("name" to uName, "color" to selectedColor, "color2" to selectedColor2, "avatar" to avatarB64)
            )
            launchOverlay(activeRoom)
        }

        // --- إعداد الشات الداخلي ---
        val tvActiveRoom = findViewById<TextView>(R.id.tvActiveRoom)
        val msgContainer = findViewById<LinearLayout>(R.id.inAppMsgContainer)
        val msgScroll = findViewById<ScrollView>(R.id.inAppMsgScroll)
        val etInAppMsg = findViewById<EditText>(R.id.etInAppMsg)
        val btnInAppSend = findViewById<Button>(R.id.btnInAppSend)
        findViewById<Button>(R.id.btnLaunchOverlayFromChat).setOnClickListener { launchOverlay(activeRoom) }

        fun openRoom(room: String) {
            activeRoom = room
            prefs.edit().putString("ROOM_ID", room).apply()
            etRoomId.setText(room)
            tvActiveRoom.text = "# $room"
            msgContainer.removeAllViews()
            chatListener?.let { chatRef?.removeEventListener(it) }
            FirebaseDatabase.getInstance().goOnline()
            chatRef = FirebaseDatabase.getInstance().getReference("rooms/$room/messages")
            chatRef?.keepSynced(true)
            chatListener = object : ChildEventListener {
                override fun onChildAdded(s: DataSnapshot, p: String?) {
                    val u = s.child("user").getValue(String::class.java) ?: "?"
                    val t = s.child("text").getValue(String::class.java) ?: ""
                    val c = s.child("color").getValue(String::class.java) ?: "#5865F2"
                    val rUser = s.child("reply_to").getValue(String::class.java)
                    val rText = s.child("reply_text").getValue(String::class.java)
                    val dText = if (!rUser.isNullOrBlank()) {
                        "┌─ ↩ @$rUser: ${rText ?: ""}\n\u2066$u:\u2069 \u2068${t.replace("**", "")}\u2069"
                    } else {
                        "\u2066$u:\u2069 \u2068${t.replace("**", "")}\u2069"
                    }
                    val tv = TextView(this@MainActivity).apply {
                        text = dText
                        textSize = 14f
                        setPadding(8, 6, 8, 6)
                        setTextColor(try { Color.parseColor(c) } catch (_: Exception) { Color.WHITE })
                        setOnClickListener {
                            maReplyUser = u
                            maReplyText = t
                            val bar = findViewById<TextView>(R.id.tvInAppReplyBar)
                            bar?.text = "↩ الرد على $u (اضغط للإلغاء)"
                            bar?.visibility = View.VISIBLE
                        }
                    }
                    msgContainer.addView(tv)
                    msgScroll.post { msgScroll.fullScroll(View.FOCUS_DOWN) }
                }
                override fun onChildChanged(s: DataSnapshot, p: String?) {}
                override fun onChildRemoved(s: DataSnapshot) {}
                override fun onChildMoved(s: DataSnapshot, p: String?) {}
                override fun onCancelled(e: DatabaseError) {}
            }
            chatRef?.limitToLast(40)?.addChildEventListener(chatListener!!)
            switchTab(2)
        }

        btnInAppSend.setOnClickListener {
            val text = etInAppMsg.text.toString().trim()
            if (text.isNotEmpty()) {
                val uName = etUserName.text.toString().trim().ifEmpty { "THE PEAK" }
                FirebaseDatabase.getInstance().getReference("rooms/$activeRoom/messages").push().setValue(
                    mutableMapOf<String, Any>("user" to uName, "text" to text, "color" to selectedColor, "ts" to ServerValue.TIMESTAMP).also { m ->
                        if (maReplyUser != null) {
                            m["reply_to"] = maReplyUser!!
                            m["reply_text"] = (maReplyText ?: "").take(45)
                        }
                        maReplyUser = null
                        maReplyText = null
                        findViewById<TextView>(R.id.tvInAppReplyBar)?.visibility = View.GONE
                        FirebaseDatabase.getInstance().getReference("rooms/$activeRoom/typing/$uName").removeValue()
                    }
                )
                etInAppMsg.setText("")
            }
        }

        // --- إعداد الأصدقاء والجروبات ---
        val friendsContainer = findViewById<LinearLayout>(R.id.friendsListContainer)
        val groupsContainer = findViewById<LinearLayout>(R.id.groupsListContainer)
        val etAddFriend = findViewById<EditText>(R.id.etAddFriend)
        val etNewGroup = findViewById<EditText>(R.id.etNewGroup)

        fun refreshLists() {
            friendsContainer.removeAllViews()
            val myHandle = etHandle.text.toString().trim().lowercase().ifEmpty { "thepeak" }
            val friends = prefs.getStringSet("FRIENDS_LIST", emptySet()) ?: emptySet()
            friends.forEach { f ->
                val btn = Button(this).apply {
                    text = "👤 @$f"
                    setTextColor(Color.WHITE)
                    setBackgroundColor(Color.parseColor("#2B2D31"))
                    setOnClickListener {
                        val dmRoom = listOf(myHandle, f).sorted().joinToString("_")
                        openRoom("dm_$dmRoom")
                    }
                }
                friendsContainer.addView(btn)
            }
            groupsContainer.removeAllViews()
            val groups = prefs.getStringSet("GROUPS_LIST", setOf("goats")) ?: setOf("goats")
            groups.forEach { g ->
                val btn = Button(this).apply {
                    text = "# $g"
                    setTextColor(Color.parseColor("#57F287"))
                    setBackgroundColor(Color.parseColor("#2B2D31"))
                    setOnClickListener { openRoom(g) }
                }
                groupsContainer.addView(btn)
            }
        }

        findViewById<Button>(R.id.btnAddFriend).setOnClickListener {
            val f = etAddFriend.text.toString().trim().lowercase()
            if (f.isNotEmpty()) {
                val set = prefs.getStringSet("FRIENDS_LIST", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
                set.add(f)
                prefs.edit().putStringSet("FRIENDS_LIST", set).apply()
                etAddFriend.setText("")
                refreshLists()
                Toast.makeText(this, "تمت إضافة @$f", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnJoinGroup).setOnClickListener {
            val g = etNewGroup.text.toString().trim().lowercase()
            if (g.isNotEmpty()) {
                val set = prefs.getStringSet("GROUPS_LIST", mutableSetOf("goats"))?.toMutableSet() ?: mutableSetOf("goats")
                set.add(g)
                prefs.edit().putStringSet("GROUPS_LIST", set).apply()
                etNewGroup.setText("")
                refreshLists()
                openRoom(g)
            }
        }

        refreshLists()
        openRoom(activeRoom)
        switchTab(0)
    }

    private val currentAppVersion = 3.4

    private fun checkForAppUpdate() {
        val prefs = getSharedPreferences("ghostchat_prefs", MODE_PRIVATE)
        val fbBase = (prefs.getString("firebase_url", "") ?: "").trimEnd('/')
        val fbUrl = if (fbBase.isEmpty()) "https://ghost-chat-3830e-default-rtdb.firebaseio.com" else fbBase

        thread {
            try {
                val res = URL("$fbUrl/config/app_update.json").readText()
                if (res.isBlank() || res == "null") return@thread
                val json = JSONObject(res)
                val latest = json.optDouble("latest_version", currentAppVersion)
                val apkUrl = json.optString("apk_url", "")
                val notes = json.optString("notes", "يوجد تحديث جديد للتطبيق.")

                if (latest > currentAppVersion && apkUrl.isNotBlank()) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            AlertDialog.Builder(this)
                                .setTitle("تحديث جديد متاح ($latest)")
                                .setMessage(notes)
                                .setPositiveButton("تحديث الآن") { _, _ ->
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))
                                    startActivity(intent)
                                }
                                .setNegativeButton("لاحقاً", null)
                                .show()
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }


    private fun checkAppAccessControl() {
        val prefs = getSharedPreferences("ghostchat_prefs", MODE_PRIVATE)
        val fbBase = (prefs.getString("firebase_url", "") ?: "").trimEnd('/')
        val currentUser = (prefs.getString("username", "") ?: "").trim().lowercase()
        if (fbBase.isEmpty()) return

        thread {
            try {
                // 1. Check Maintenance Mode
                val statusRes = URL("$fbBase/config/status.json").readText()
                if (statusRes.isNotBlank() && statusRes != "null") {
                    val sJson = JSONObject(statusRes)
                    if (sJson.optBoolean("maintenance", false)) {
                        val msg = sJson.optString("message", "App is currently under maintenance.")
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                AlertDialog.Builder(this)
                                    .setTitle("Maintenance")
                                    .setMessage(msg)
                                    .setCancelable(false)
                                    .setPositiveButton("Exit") { _, _ -> finishAffinity() }
                                    .show()
                            }
                        }
                        return@thread
                    }
                }

                // 2. Check Banned Users
                if (currentUser.isNotEmpty()) {
                    val banRes = URL("$fbBase/config/banned_users.json").readText()
                    if (banRes.isNotBlank() && banRes != "null") {
                        val bJson = JSONObject(banRes)
                        if (bJson.optBoolean(currentUser, false)) {
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    AlertDialog.Builder(this)
                                        .setTitle("Access Denied")
                                        .setMessage("Your account has been banned from GhostChat.")
                                        .setCancelable(false)
                                        .setPositiveButton("Exit") { _, _ -> finishAffinity() }
                                        .show()
                                }
                            }
                            return@thread
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

}
