package com.andrew.claudetodos

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * Claude To-dos: the Claude threads Andrew said "add to to-do list" in. Tap one to open that thread
 * in Claude; tap Done to take it off the list. The list lives on the Mac (PinShot); we keep a copy so
 * it still shows when the Mac is out of reach.
 */
class MainActivity : Activity() {
    private lateinit var link: MacLink
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("todos", MODE_PRIVATE) }
    private val accent = Color.parseColor("#D97757")
    private var dp = 1f
    private val autoRefresh = object : Runnable {
        override fun run() { refresh(quiet = true); main.postDelayed(this, 30_000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dp = resources.displayMetrics.density
        link = MacLink(this)
        link.onFound = { main.post { refresh(quiet = true) } }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#FAF9F5"))
            setPadding(px(24), px(24), px(24), 0)
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = "Claude To-dos"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#1F1E1D"))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(Button(this).apply {
            text = "Refresh"
            textSize = 16f
            setOnClickListener { refresh(quiet = false) }
        })
        root.addView(header)
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.GRAY)
            setPadding(0, px(4), 0, px(12))
        }
        root.addView(status)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, px(24)) }
        root.addView(ScrollView(this).apply { addView(list) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(8), 0, px(16))
        }
        updateNote = TextView(this).apply { textSize = 14f; setTextColor(Color.GRAY) }
        footer.addView(updateNote, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        updateButton = Button(this).apply {
            text = "Check for updates"
            textSize = 15f
            setOnClickListener { onUpdateTap() }
        }
        footer.addView(updateButton)
        root.addView(footer)
        setContentView(root)

        updateNote.text = "Version ${Updater.currentCode(this)}"
        show(cached(), "Looking for your Mac...")
    }

    override fun onResume() {
        super.onResume()
        link.start()
        main.post(autoRefresh)
        if (!checkedUpdates) { checkedUpdates = true; checkUpdates(quiet = true) }
    }

    // In-app updates: reads dist/update.json in the public claude-todos repo (no to-do data is ever sent there).
    private lateinit var updateNote: TextView
    private lateinit var updateButton: Button
    private var pendingRelease: Updater.Release? = null
    private var checkedUpdates = false

    private fun checkUpdates(quiet: Boolean) {
        if (!quiet) updateNote.text = "Checking..."
        Updater.check(this) { r, err ->
            pendingRelease = r
            val v = "Version ${Updater.currentCode(this)}"
            when {
                r != null -> { updateNote.text = "New version available (${r.name})"; updateButton.text = "Install update" }
                err != null -> updateNote.text = if (quiet) v else err
                else -> { updateNote.text = if (quiet) v else "Up to date ($v)"; updateButton.text = "Check for updates" }
            }
        }
    }

    private fun onUpdateTap() {
        val r = pendingRelease
        if (r == null) { checkUpdates(quiet = false); return }
        if (!Updater.ensureCanInstall(this)) return
        updateButton.isEnabled = false
        Updater.downloadAndInstall(this, r) { msg ->
            updateNote.text = msg
            if (msg.startsWith("Update failed")) updateButton.isEnabled = true
            else if (msg.startsWith("Opening")) updateButton.postDelayed({ updateButton.isEnabled = true }, 3000)
        }
    }

    override fun onPause() {
        super.onPause()
        main.removeCallbacks(autoRefresh)
        link.stop()
    }

    private fun refresh(quiet: Boolean) {
        thread {
            try {
                val items = link.request("list")
                prefs.edit().putString("items", items.toString()).apply()
                main.post { show(items, "Up to date") }
            } catch (e: Exception) {
                main.post {
                    status.text = "${e.message} Showing the last list."
                    if (!quiet) Toast.makeText(this, e.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun markDone(item: JSONObject) {
        thread {
            try {
                val items = link.request("done", item.getString("id"))
                prefs.edit().putString("items", items.toString()).apply()
                main.post { show(items, "Done: ${item.optString("title")}") }
            } catch (e: Exception) {
                main.post { Toast.makeText(this, e.message, Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun cached(): JSONArray =
        try { JSONArray(prefs.getString("items", "[]")) } catch (_: Exception) { JSONArray() }

    private fun show(items: JSONArray, msg: String) {
        status.text = msg
        list.removeAllViews()
        if (items.length() == 0) {
            list.addView(TextView(this).apply {
                text = "Nothing here yet.\n\nIn any Claude thread on your Mac, say \"add to to-do list\" and it will show up here."
                textSize = 18f
                setTextColor(Color.DKGRAY)
                setPadding(0, px(40), 0, 0)
                gravity = Gravity.CENTER
            })
            return
        }
        for (i in 0 until items.length()) list.addView(row(items.getJSONObject(i)))
    }

    private fun row(item: JSONObject): View {
        val url = item.optString("url").takeIf { it.startsWith("http") }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(18), px(16), px(12), px(16))
            background = GradientDrawable().apply {
                setColor(Color.WHITE); cornerRadius = px(14).toFloat(); setStroke(px(1), Color.parseColor("#E8E6DC"))
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = px(12) }
        }
        val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        text.addView(TextView(this).apply {
            this.text = item.optString("title", "Claude thread")
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#1F1E1D"))
        })
        item.optString("note").takeIf { it.isNotBlank() }?.let { note ->
            text.addView(TextView(this).apply {
                this.text = note; textSize = 17f; setTextColor(Color.parseColor("#3D3D3A")); setPadding(0, px(4), 0, 0)
            })
        }
        val added = item.optLong("addedAt", 0L)
        val meta = listOfNotNull(
            item.optString("folder").takeIf { it.isNotBlank() },
            if (added > 0) DateUtils.getRelativeTimeSpanString(added).toString() else null,
            if (url == null) "Mac only: Remote Control was off" else null
        ).joinToString("  ·  ")
        text.addView(TextView(this).apply {
            this.text = meta; textSize = 13f; setTextColor(if (url == null) accent else Color.GRAY); setPadding(0, px(6), 0, 0)
        })
        card.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(Button(this).apply {
            this.text = "Done"
            textSize = 15f
            setOnClickListener { markDone(item) }
        })
        card.setOnClickListener {
            if (url == null) {
                Toast.makeText(this, "This thread can only be opened on the Mac.", Toast.LENGTH_LONG).show()
            } else {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                catch (e: Exception) { Toast.makeText(this, "Couldn't open the link.", Toast.LENGTH_LONG).show() }
            }
        }
        return card
    }

    private fun px(v: Int) = (v * dp).toInt()
}
