package com.thepeak.ghostchat

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import com.google.firebase.database.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import android.text.Editable
import android.text.TextWatcher
import java.io.IOException
import java.net.InetAddress

class OverlayChatService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var dbRef: DatabaseReference
    private val mainHandler = Handler(Looper.getMainLooper())
    private var fadeRunnable: Runnable? = null
    
    private var replyToUser: String? = null
    private var replyToText: String? = null
    private var typingHandler = Handler(Looper.getMainLooper())
    private var stopTypingRunnable: Runnable? = null

    private fun resetFadeTimer() {
        val scroll = overlayView.findViewById<ScrollView>(R.id.msgScroll) ?: return
        val prefs = getSharedPreferences("ghostchat_prefs", MODE_PRIVATE)
        val autoFade = prefs.getBoolean("auto_fade_chat", true)
        fadeRunnable?.let { mainHandler.removeCallbacks(it) }
        scroll.animate().alpha(1f).setDuration(150).start()
        if (!autoFade) return
        fadeRunnable = Runnable {
            scroll.animate().alpha(0.15f).setDuration(500).start()
        }
        mainHandler.postDelayed(fadeRunnable!!, 4000L)
    }
    private val httpClient = OkHttpClient.Builder()
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                return try {
                    Dns.SYSTEM.lookup(hostname)
                } catch (e: Exception) {
                    if (hostname.contains("api.groq.com")) {
                        listOf(
                            InetAddress.getByName("172.64.149.20"),
                            InetAddress.getByName("172.64.149.20")
                        )
                    } else {
                        throw e
                    }
                }
            }
        })
        .build()

    private var userName = "THE PEAK"
    private var roomId = "general"
    private var translateEnabled = true

    private val claudeApiUrl = "https://api.anthropic.com/v1/messages"
    private val qwenApiKey = "gsk_" + "V0EBrpKtWfSoiXZnI6HnWGdyb3FYmjR9V0KqvTUDxZgpsjvmnW0F"
    private val qwenModel = "qwen/qwen3.8-27b"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        userName = intent?.getStringExtra("USER_NAME") ?: "THE PEAK"
        roomId = intent?.getStringExtra("ROOM_ID") ?: "general"
        setupFirebase()
        return START_NOT_STICKY
    }

    override fun onCreate() {
        syncAiConfigFromFirebase()
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            WindowManager.LayoutParams.TYPE_PHONE

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            x = 20
            y = 40
        }

        val inflater = getSystemService(LAYOUT_INFLATER_SERVICE) as LayoutInflater
        overlayView = inflater.inflate(R.layout.layout_overlay_chat, null)

        val chatBox = overlayView.findViewById<LinearLayout>(R.id.chatBox)
        val emojiBar = overlayView.findViewById<HorizontalScrollView>(R.id.emojiBar)
        val emojiContainer = overlayView.findViewById<LinearLayout>(R.id.emojiContainer)
        val btnClose = overlayView.findViewById<Button>(R.id.btnClose)
        val btnMin = overlayView.findViewById<Button>(R.id.btnMin)
        val btnTranslate = overlayView.findViewById<Button>(R.id.btnTranslate)
        val btnEmoji = overlayView.findViewById<Button>(R.id.btnEmoji)
        val etMsg = overlayView.findViewById<EditText>(R.id.etMsg)
        val btnSend = overlayView.findViewById<Button>(R.id.btnSend)
        val dragBar = overlayView.findViewById<TextView>(R.id.dragBar)

        btnMin?.setOnClickListener {
            val scroll = overlayView.findViewById<View>(R.id.msgScroll)
            if (scroll != null) {
                scroll.visibility = if (scroll.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        btnClose.setOnClickListener {
            stopSelf()
            chatBox.visibility = if (chatBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (chatBox.visibility == View.VISIBLE) resetFadeTimer()
        }
        dragBar.setOnClickListener {
            if (chatBox.visibility != View.VISIBLE) {
                chatBox.visibility = View.VISIBLE
                resetFadeTimer()
            }
        }
        overlayView.findViewById<ScrollView>(R.id.msgScroll)?.setOnTouchListener { _, _ ->
            resetFadeTimer()
            false
        }
        resetFadeTimer()

        btnTranslate.setOnClickListener {
            translateEnabled = !translateEnabled
            btnTranslate.alpha = if (translateEnabled) 1f else 0.4f
        }

        val emojis = listOf("😂", "🔥", "💀", "😭", "👍", "❤️", "😎", "👀", "⚡", "👑", "🤝", "🎮")
        emojis.forEach { em ->
            val tv = TextView(this).apply {
                text = em
                textSize = 18f
                setPadding(10, 2, 10, 300)
                setOnClickListener {
                    etMsg.append(em)
                    enableKeyboardFocus(etMsg)
                }
            }
            emojiContainer.addView(tv)
        }

        btnEmoji.setOnClickListener {
            emojiBar.visibility = if (emojiBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        etMsg.setOnClickListener { enableKeyboardFocus(etMsg) }
        etMsg.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) disableKeyboardFocus()
        }

        overlayView.findViewById<TextView>(R.id.tvOverlayReplyBar)?.setOnClickListener {
            replyToUser = null
            replyToText = null
            it.visibility = View.GONE
        }
        etMsg.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!::dbRef.isInitialized) return
                val typingRef = dbRef.parent?.child("typing")?.child(userName)
                if (!s.isNullOrBlank()) {
                    typingRef?.setValue(ServerValue.TIMESTAMP)
                    stopTypingRunnable?.let { typingHandler.removeCallbacks(it) }
                    stopTypingRunnable = Runnable { typingRef?.removeValue() }
                    typingHandler.postDelayed(stopTypingRunnable!!, 3000)
                } else {
                    typingRef?.removeValue()
                }
            }
        })


        btnSend.setOnClickListener {
            resetFadeTimer()
            val text = etMsg.text.toString().trim()
            if (text.isNotEmpty()) {
                val msg = mutableMapOf<String, Any>("user" to userName, "text" to text, "ts" to ServerValue.TIMESTAMP)
                if (replyToUser != null) {
                    msg["reply_to"] = replyToUser!!
                    msg["reply_text"] = (replyToText ?: "").take(45)
                }
                replyToUser = null
                replyToText = null
                overlayView.findViewById<TextView>(R.id.tvOverlayReplyBar)?.visibility = View.GONE
                dbRef.parent?.child("typing")?.child(userName)?.removeValue()
                dbRef.push().setValue(msg)
                etMsg.setText("")

                val aiPrompt = extractAiPrompt(text)
                if (aiPrompt != null) {
                    val question = text.substring(4).trim()
                    if (question.isNotEmpty()) askAiAssistant(question)
                }
            }
            disableKeyboardFocus()
            emojiBar.visibility = View.GONE
            chatBox.visibility = View.VISIBLE
        }

        var initialX = 0; var initialY = 0; var touchX = 0f; var touchY = 0f
        dragBar.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x; initialY = params.y
                    touchX = event.rawX; touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY - (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(overlayView, params)
                    true
                }
                else -> false
            }
        }

        windowManager.addView(overlayView, params)
    }

    private fun enableKeyboardFocus(editText: EditText) {
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        windowManager.updateViewLayout(overlayView, params)
        editText.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun disableKeyboardFocus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(overlayView.windowToken, 300)
        params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        windowManager.updateViewLayout(overlayView, params)
    }

    
    
    // Dynamic AI Config synced from Firebase (config/ai)
    private var aiModel: String = "claude-haiku-5-5"
    private var aiMaxTokensTranslate: Int = 300
    private var aiMaxTokensAlex: Int = 500
    private var aiSystemTranslate: String = "You are a silent translator. Output ONLY the exact translation of the message. No explanations, no notes, no prefixes."
    private var aiSystemAlex: String = "You are Alex (اليكس), a smart assistant in a gaming chat overlay. Respond concisely when the question is simple, and give more detail only when needed. Reply in the same language the user used."

    private fun syncAiConfigFromFirebase() {
        val fbBase = (getSharedPreferences("ghostchat_prefs", MODE_PRIVATE).getString("firebase_url", "") ?: "").trimEnd('/')
        if (fbBase.isEmpty()) return
        val req = Request.Builder()
            .url("$fbBase/config/ai.json")
            .get()
            .build()
        httpClient.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: return
                if (!response.isSuccessful || body == "null") return
                try {
                    val json = JSONObject(body)
                    json.optString("model").takeIf { it.isNotBlank() }?.let { aiModel = it }
                    if (json.has("max_tokens_translate")) aiMaxTokensTranslate = json.optInt("max_tokens_translate", 300)
                    if (json.has("max_tokens_alex")) aiMaxTokensAlex = json.optInt("max_tokens_alex", 500)
                    json.optString("system_translate").takeIf { it.isNotBlank() }?.let { aiSystemTranslate = it }
                    json.optString("system_alex").takeIf { it.isNotBlank() }?.let { aiSystemAlex = it }
                } catch (_: Exception) {}
            }
        })
    }

    private fun extractAiPrompt(text: String): String? {
        val trimmed = text.trim()
        val prefixes = listOf("اليكس.", "أليكس.", "اليكس", "أليكس", "alex.", "alex", "!ai")
        for (p in prefixes) {
            if (trimmed.equals(p, ignoreCase = true)) {
                return "مرحباً"
            }
            if (trimmed.startsWith("$p ", ignoreCase = true)) {
                return trimmed.substring(p.length).trim()
            }
            if (p.endsWith(".") && trimmed.startsWith(p, ignoreCase = true)) {
                return trimmed.substring(p.length).trim()
            }
        }
        return null
    }

    private fun callQwenApi(systemPrompt: String, userText: String, maxTokens: Int, onResult: (String?) -> Unit) {
        val cKey = "sk-ant-usr" + "-1QriuMUpo99mXxSojD6TYpYfBEl5byeX3vrHMH1R-kS_rdtg7lnIS-bxC78CWiamlhXDNLuvIjJ3QW0zPSYYiGgkdMDUgAA"
        val messages = JSONArray().apply {
            put(JSONObject().apply { put("role", "user"); put("content", userText) })
        }
        val bodyJson = JSONObject().apply {
            put("model", aiModel)
            put("max_tokens", maxTokens)
            put("system", systemPrompt)
            put("messages", messages)
        }
        val request = Request.Builder()
            .url(claudeApiUrl)
            .addHeader("x-api-key", cKey)
            .addHeader("anthropic-version", "2023-06-01")
            .addHeader("Content-Type", "application/json")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()

        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                mainHandler.post { onResult("ERR_NET: ${e.message}") }
            }
            override fun onResponse(call: Call, response: Response) {
                val resText = response.body?.string() ?: ""
                try {
                    val json = JSONObject(resText)
                    if (!response.isSuccessful) {
                        val errMsg = json.optJSONObject("error")?.optString("message") ?: resText.take(80)
                        mainHandler.post { onResult("ERR_${response.code}: $errMsg") }
                        return
                    }
                    val contentArr = json.optJSONArray("content")
                    var finalText: String? = null
                    if (contentArr != null) {
                        for (i in 0 until contentArr.length()) {
                            val item = contentArr.optJSONObject(i)
                            if (item != null && item.optString("type") == "text") {
                                finalText = item.optString("text").trim()
                                if (!finalText.isNullOrEmpty()) break
                            }
                        }
                    }
                    if (!finalText.isNullOrEmpty()) {
                        mainHandler.post { onResult(finalText) }
                    } else {
                        mainHandler.post { onResult(null) }
                    }
                } catch (e: Exception) {
                    mainHandler.post { onResult("ERR_PARSE: ${resText.take(80)}") }
                }
            }
        })
    }

    private fun translateWithQwenOnline(text: String, onResult: (String?) -> Unit) {
        val sys = "You are a concise gaming chat translator. Translate the user message to natural Arabic (keeping gaming slang like GG/BRB clear). If the message is already Arabic, reply with SAME."
        callQwenApi(sys, text, 300) { content ->
            if (content == null || content.equals("SAME", ignoreCase = true)) onResult(null)
            else onResult(content)
        }
    }

    private fun askAiAssistant(question: String) {
        val sys = "أنت مساعد ألعاب ذكي جوه شات عائم. جاوب على سؤال اللاعب باختصار شديد وبالعربي (سطر أو سطرين بالكثير) عشان يقدر يقرأه بسرعة وهو بيلعب."
        callQwenApi(sys, question, 300) { answer ->
            if (!answer.isNullOrBlank()) {
                val aiMsg = mapOf("user" to "🤖 AI", "text" to answer, "ts" to ServerValue.TIMESTAMP)
                dbRef.push().setValue(aiMsg)
            }
        }
    }

    private fun setupFirebase() {
        FirebaseDatabase.getInstance().goOnline()
        dbRef = FirebaseDatabase.getInstance().getReference("rooms/$roomId/messages")
        dbRef.keepSynced(true)
        dbRef.parent?.child("typing")?.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                val tvTyping = overlayView.findViewById<TextView>(R.id.tvOverlayTyping) ?: return
                val others = mutableListOf<String>()
                for (c in snap.children) {
                    val key = c.key ?: continue
                    if (key != userName) others.add(key)
                }
                if (others.isNotEmpty()) {
                    tvTyping.text = "${others.joinToString(", ")} يكتب الآن..."
                    tvTyping.visibility = View.VISIBLE
                } else {
                    tvTyping.visibility = View.GONE
                }
            }
            override fun onCancelled(e: DatabaseError) {}
        })
        val msgContainer = overlayView.findViewById<LinearLayout>(R.id.msgContainer)
        val scroll = overlayView.findViewById<ScrollView>(R.id.msgScroll)

        dbRef.limitToLast(20).addChildEventListener(object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, prev: String?) {
                val u = snapshot.child("user").getValue(String::class.java) ?: "?"
                val t = snapshot.child("text").getValue(String::class.java) ?: ""
                val rUser = snapshot.child("reply_to").getValue(String::class.java)
                val rText = snapshot.child("reply_text").getValue(String::class.java)
                val displayTxt = if (!rUser.isNullOrBlank()) {
                    "┌─ ↩ @$rUser: ${rText ?: ""}\n\u2066$u:\u2069 \u2068${t.replace("**", "")}\u2069"
                } else {
                    "\u2066$u:\u2069 \u2068${t.replace("**", "")}\u2069"
                }
                val tv = TextView(this@OverlayChatService).apply {
                    text = displayTxt
                    setTextColor(if (u == "🤖 AI") Color.parseColor("#57F287") else Color.parseColor("#F2F3F5"))
                    textSize = 12f
                    setPadding(0, 3, 0, 4)
                    setOnClickListener {
                        replyToUser = u
                        replyToText = t
                        val bar = overlayView.findViewById<TextView>(R.id.tvOverlayReplyBar)
                        bar?.text = "↩ الرد على $u (اضغط للإلغاء)"
                        bar?.visibility = View.VISIBLE
                        resetFadeTimer()
                    }
                }
                msgContainer.addView(tv)
                if (msgContainer.childCount > 25) msgContainer.removeViewAt(0)
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            resetFadeTimer()

                if (translateEnabled && t.length >= 3 && u != userName && u != "🤖 AI" && extractAiPrompt(t) == null) {
                    translateWithQwenOnline(t) { translated ->
                        if (translated != null) {
                            tv.text = "\u2066$u:\u2069 \u2068${t.replace("**", "")}\u2069\n\u2068↳ $translated\u2069"
                            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            resetFadeTimer()
                        }
                    }
                }
            }
            override fun onChildChanged(s: DataSnapshot, p: String?) {}
            override fun onChildRemoved(s: DataSnapshot) {}
            override fun onChildMoved(s: DataSnapshot, p: String?) {}
            override fun onCancelled(e: DatabaseError) {}
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::overlayView.isInitialized) windowManager.removeView(overlayView)
    }
}
