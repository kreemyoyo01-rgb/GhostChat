package com.thepeak.ghostchat

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.*
import android.widget.*
import com.google.firebase.database.*

class OverlayChatService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var dbRef: DatabaseReference
    private val hideHandler = Handler(Looper.getMainLooper())
    private var forceHidden = false
    private var userName = "THE PEAK"
    private var roomId = "goats"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        userName = intent?.getStringExtra("USER_NAME") ?: "THE PEAK"
        roomId = intent?.getStringExtra("ROOM_ID") ?: "goats"
        setupFirebase()
        return START_STICKY
    }

    override fun onCreate() {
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
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            x = 20
            y = 40
        }

        val inflater = getSystemService(LAYOUT_INFLATER_SERVICE) as LayoutInflater
        overlayView = inflater.inflate(R.layout.layout_overlay_chat, null)

        val chatBox = overlayView.findViewById<LinearLayout>(R.id.chatBox)
        val btnToggle = overlayView.findViewById<Button>(R.id.btnToggle)
        val etMsg = overlayView.findViewById<EditText>(R.id.etMsg)
        val btnSend = overlayView.findViewById<Button>(R.id.btnSend)
        val dragBar = overlayView.findViewById<TextView>(R.id.dragBar)

        val autoHideRunnable = Runnable {
            if (!forceHidden && !etMsg.hasFocus()) {
                chatBox.animate().alpha(0f).setDuration(300).withEndAction {
                    chatBox.visibility = View.GONE
                }.start()
            }
        }

        fun wakeChat() {
            if (forceHidden) return
            hideHandler.removeCallbacks(autoHideRunnable)
            chatBox.visibility = View.VISIBLE
            chatBox.alpha = 1f
            hideHandler.postDelayed(autoHideRunnable, 2500)
        }

        btnToggle.setOnClickListener {
            forceHidden = !forceHidden
            if (forceHidden) {
                hideHandler.removeCallbacks(autoHideRunnable)
                chatBox.visibility = View.GONE
                btnToggle.text = "💬"
            } else {
                btnToggle.text = "👁"
                wakeChat()
            }
        }

        etMsg.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) wakeChat()
            else hideHandler.postDelayed(autoHideRunnable, 2500)
        }

        btnSend.setOnClickListener {
            val text = etMsg.text.toString().trim()
            if (text.isNotEmpty()) {
                val msg = mapOf("user" to userName, "text" to text, "ts" to ServerValue.TIMESTAMP)
                dbRef.push().setValue(msg)
                etMsg.setText("")
            }
            if (forceHidden) {
                forceHidden = false
                btnToggle.text = "👁"
            }
            wakeChat()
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
        wakeChat()
    }

    private fun setupFirebase() {
        dbRef = FirebaseDatabase.getInstance().getReference("rooms/$roomId/messages")
        val msgContainer = overlayView.findViewById<LinearLayout>(R.id.msgContainer)
        val scroll = overlayView.findViewById<ScrollView>(R.id.msgScroll)
        val chatBox = overlayView.findViewById<LinearLayout>(R.id.chatBox)

        dbRef.limitToLast(15).addChildEventListener(object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, prev: String?) {
                val u = snapshot.child("user").getValue(String::class.java) ?: "?"
                val t = snapshot.child("text").getValue(String::class.java) ?: ""
                val tv = TextView(this@OverlayChatService).apply {
                    text = "$u: $t"
                    setTextColor(Color.WHITE)
                    textSize = 12f
                    setShadowLayer(4f, 1f, 1f, Color.BLACK)
                }
                msgContainer.addView(tv)
                if (msgContainer.childCount > 20) msgContainer.removeViewAt(0)
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                if (!forceHidden) {
                    chatBox.visibility = View.VISIBLE
                    chatBox.alpha = 1f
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
        hideHandler.removeCallbacksAndMessages(null)
        if (::overlayView.isInitialized) windowManager.removeView(overlayView)
    }
}
