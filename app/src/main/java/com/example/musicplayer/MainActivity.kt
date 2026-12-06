package com.example.musicplayer

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

class MainActivity : Activity() {

    private lateinit var player: ExoPlayer
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var titleView: TextView
    private lateinit var timeView: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var playButton: Button

    private val names = ArrayList<String>()
    private val handler = Handler(Looper.getMainLooper())
    private var dragging = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = ExoPlayer.Builder(this).build()
        buildUi()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playButton.text = if (isPlaying) "II" else "▶"
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                updateTitle()
            }
        })

        tick()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#14110f"))
            setPadding(dp(16), dp(32), dp(16), dp(16))
        }

        val header = TextView(this).apply {
            text = "PEMUTAR MUSIK"
            setTextColor(Color.parseColor("#ff9f1c"))
            textSize = 20f
            gravity = Gravity.CENTER
        }
        root.addView(header)

        val addButton = Button(this).apply {
            text = "+ Tambah lagu"
            setOnClickListener { pickFiles() }
        }
        root.addView(addButton)

        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, names)
        val list = ListView(this).apply {
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                player.seekTo(position, 0L)
                player.play()
            }
        }
        root.addView(
            list,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        titleView = TextView(this).apply {
            text = "Belum ada lagu"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(4))
        }
        root.addView(titleView)

        seekBar = SeekBar(this).apply {
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        timeView.text = fmt(p.toLong()) + " / " + fmt(player.duration)
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {
                    dragging = true
                }

                override fun onStopTrackingTouch(sb: SeekBar?) {
                    dragging = false
                    player.seekTo((sb?.progress ?: 0).toLong())
                }
            })
        }
        root.addView(seekBar)

        timeView = TextView(this).apply {
            text = "0:00 / 0:00"
            setTextColor(Color.parseColor("#8c8278"))
            gravity = Gravity.CENTER
        }
        root.addView(timeView)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val prev = Button(this).apply {
            text = "|<"
            setOnClickListener { player.seekToPreviousMediaItem() }
        }
        playButton = Button(this).apply {
            text = "▶"
            setOnClickListener {
                if (player.isPlaying) player.pause() else player.play()
            }
        }
        val next = Button(this).apply {
            text = ">|"
            setOnClickListener { player.seekToNextMediaItem() }
        }
        row.addView(prev)
        row.addView(playButton)
        row.addView(next)
        root.addView(row)

        setContentView(root)
    }

    private fun pickFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1 || resultCode != RESULT_OK || data == null) return

        val uris = ArrayList<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
        } else {
            data.data?.let { uris.add(it) }
        }

        val wasEmpty = player.mediaItemCount == 0
        for (u in uris) {
            player.addMediaItem(MediaItem.fromUri(u))
            names.add(nameOf(u))
        }
        adapter.notifyDataSetChanged()

        if (wasEmpty && uris.isNotEmpty()) {
            player.prepare()
            player.play()
        }
        updateTitle()
    }

    private fun nameOf(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) return c.getString(i)
        }
        return uri.lastPathSegment ?: "Lagu"
    }

    private fun updateTitle() {
        titleView.text = names.getOrNull(player.currentMediaItemIndex) ?: "Belum ada lagu"
    }

    private fun fmt(ms: Long): String {
        if (ms < 0) return "0:00"
        val s = ms / 1000
        return (s / 60).toString() + ":" + (s % 60).toString().padStart(2, '0')
    }

    private fun tick() {
        val dur = player.duration
        if (dur > 0 && !dragging) {
            seekBar.max = dur.toInt()
            seekBar.progress = player.currentPosition.toInt()
            timeView.text = fmt(player.currentPosition) + " / " + fmt(dur)
        }
        handler.postDelayed({ tick() }, 500)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player.release()
        super.onDestroy()
    }
}
