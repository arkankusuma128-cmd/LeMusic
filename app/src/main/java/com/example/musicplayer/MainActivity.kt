package com.example.musicplayer

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.InputStream
import java.util.concurrent.Executors

class Track(
    val uri: Uri,
    var title: String,
    var artist: String,
    var album: String,
    val ext: String,
    var rate: Int,
    var bits: Int,
    var thumb: Bitmap?
)

class LrcLine(val timeMs: Long, val text: String)

class MainActivity : Activity() {

    private val BG = Color.parseColor("#0E0E10")
    private val CARD = Color.parseColor("#1B1B1F")
    private val ACCENT = Color.parseColor("#3B82F6")
    private val MUTED = Color.parseColor("#8E8E93")
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var player: ExoPlayer
    private val tracks = ArrayList<Track>()
    private val trackAdapter = TrackAdapter()
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("lemusic", MODE_PRIVATE) }

    private lateinit var libraryView: LinearLayout
    private lateinit var nowScroll: ScrollView
    private lateinit var tabLib: TextView
    private lateinit var tabNow: TextView
    private lateinit var cover: ImageView
    private lateinit var titleView: TextView
    private lateinit var artistView: TextView
    private lateinit var badge: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var curTime: TextView
    private lateinit var totTime: TextView
    private lateinit var playButton: TextView
    private lateinit var shuffleBtn: TextView
    private lateinit var repeatBtn: TextView
    private lateinit var lyricsBtn: TextView
    private lateinit var lyricsBox: LinearLayout
    private lateinit var lyricText: TextView

    private var lrc: List<LrcLine>? = null
    private var lastLyricIdx = -2
    private var dragging = false

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = ExoPlayer.Builder(this).build()
        player.setAudioAttributes(AudioAttributes.DEFAULT, true)
        player.setHandleAudioBecomingNoisy(true)
        buildUi()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playButton.text = if (isPlaying) "❚❚" else "▶"
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                onTrackChanged()
            }

            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(this@MainActivity, "Gagal memutar file ini", Toast.LENGTH_SHORT).show()
                player.prepare()
                if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.play()
                }
            }
        })

        val saved = prefs.getString("tracks", "") ?: ""
        val uris = saved.split("\n").filter { it.isNotBlank() }.map { Uri.parse(it) }
        if (uris.isNotEmpty()) addUris(uris, false)

        onTrackChanged()
        tick()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        player.release()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- helpers

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun tv(text: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun rounded(color: Int, radiusDp: Int, strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }

    private fun fmt(ms: Long): String {
        if (ms < 0) return "0:00"
        val s = ms / 1000
        return (s / 60).toString() + ":" + (s % 60).toString().padStart(2, '0')
    }

    private fun fmtKhz(rate: Int): String =
        if (rate % 1000 == 0) (rate / 1000).toString() else String.format("%.1f", rate / 1000.0)

    private fun qualityText(t: Track): String {
        val b = if (t.bits > 0) "${t.bits}-bit" else ""
        val r = if (t.rate > 0) "${fmtKhz(t.rate)} kHz" else ""
        val spec = listOf(b, r).filter { it.isNotEmpty() }.joinToString(" / ")
        return (t.ext + " " + spec).trim()
    }

    private fun isHiRes(t: Track): Boolean = t.bits > 16 || t.rate > 44100

    // ---------------------------------------------------------------- UI

    private fun buildUi() {
        window.statusBarColor = BG
        window.navigationBarColor = BG

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        val content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // ----- Koleksi
        libraryView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), 0)
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(tv("LeMusic", 28f, Color.WHITE, true), LinearLayout.LayoutParams(0, WRAP, 1f))
        val addBtn = tv("+ Tambah", 15f, Color.WHITE, true).apply {
            background = rounded(ACCENT, 20)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { pickAudio() }
        }
        head.addView(addBtn)
        libraryView.addView(head)
        libraryView.addView(tv("Koleksi FLAC dan WAV Anda", 12f, MUTED).apply {
            setPadding(0, dp(2), 0, dp(8))
        })
        val listView = ListView(this).apply {
            divider = null
            adapter = trackAdapter
            setOnItemClickListener { _, _, position, _ ->
                player.seekTo(position, 0L)
                player.play()
                showTab(1)
            }
            setOnItemLongClickListener { _, _, position, _ ->
                removeTrack(position)
                true
            }
        }
        libraryView.addView(listView, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // ----- Sedang diputar
        val size = minOf(resources.displayMetrics.widthPixels - dp(56), dp(340))
        val nowView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(20), dp(28), dp(16))
        }
        nowScroll = ScrollView(this).apply {
            visibility = View.GONE
            isFillViewport = true
            addView(nowView)
        }

        val coverFrame = FrameLayout(this)
        cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(CARD, 8)
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        coverFrame.addView(cover, FrameLayout.LayoutParams(size, size))

        lyricsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.parseColor("#F2161618"), 8)
            visibility = View.GONE
        }
        val lyricScroll = ScrollView(this).apply { isFillViewport = true }
        lyricText = tv("", 18f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setLineSpacing(0f, 1.15f)
        }
        lyricScroll.addView(lyricText)
        lyricScroll.setOnTouchListener { v, _ ->
            v.parent.requestDisallowInterceptTouchEvent(true)
            false
        }
        lyricsBox.addView(lyricScroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val pickLyr = tv("Pilih file lirik (.lrc / .txt)", 13f, ACCENT, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(12), dp(8), dp(12))
            setOnClickListener { pickLyrics() }
        }
        lyricsBox.addView(pickLyr, LinearLayout.LayoutParams(MATCH, WRAP))
        coverFrame.addView(lyricsBox, FrameLayout.LayoutParams(size, size))
        nowView.addView(coverFrame, LinearLayout.LayoutParams(size, size))

        titleView = tv("Belum ada lagu", 22f, Color.WHITE, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(20), 0, 0)
        }
        nowView.addView(titleView, LinearLayout.LayoutParams(size, WRAP))

        artistView = tv("", 15f, MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        nowView.addView(artistView, LinearLayout.LayoutParams(size, WRAP))

        badge = tv("", 12f, ACCENT, true).apply {
            setPadding(dp(10), dp(4), dp(10), dp(4))
            visibility = View.GONE
        }
        val badgeRow = LinearLayout(this)
        badgeRow.addView(badge)
        nowView.addView(badgeRow, LinearLayout.LayoutParams(size, WRAP).apply { topMargin = dp(12) })

        seekBar = SeekBar(this).apply {
            progressTintList = ColorStateList.valueOf(ACCENT)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#3A3A3F"))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) curTime.text = fmt(p.toLong())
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
        nowView.addView(seekBar, LinearLayout.LayoutParams(size, WRAP).apply { topMargin = dp(12) })

        val times = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        curTime = tv("0:00", 12f, MUTED)
        totTime = tv("0:00", 12f, MUTED).apply { gravity = Gravity.END }
        times.addView(curTime, LinearLayout.LayoutParams(0, WRAP, 1f))
        times.addView(totTime, LinearLayout.LayoutParams(0, WRAP, 1f))
        nowView.addView(times, LinearLayout.LayoutParams(size, WRAP))

        shuffleBtn = tv("Acak", 13f, MUTED, true).apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                player.shuffleModeEnabled = !player.shuffleModeEnabled
                setTextColor(if (player.shuffleModeEnabled) ACCENT else MUTED)
            }
        }
        val prevBtn = tv("|◀", 26f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            setOnClickListener { player.seekToPreviousMediaItem() }
        }
        playButton = tv("▶", 26f, Color.BLACK, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
            }
            setOnClickListener {
                if (player.isPlaying) player.pause() else player.play()
            }
        }
        val nextBtn = tv("▶|", 26f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            setOnClickListener { player.seekToNextMediaItem() }
        }
        repeatBtn = tv("Ulang", 13f, MUTED, true).apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                player.repeatMode = when (player.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                text = if (player.repeatMode == Player.REPEAT_MODE_ONE) "Ulang 1" else "Ulang"
                setTextColor(if (player.repeatMode == Player.REPEAT_MODE_OFF) MUTED else ACCENT)
            }
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        controls.addView(shuffleBtn, LinearLayout.LayoutParams(0, dp(56), 1f))
        controls.addView(prevBtn, LinearLayout.LayoutParams(0, dp(56), 1f))
        controls.addView(playButton, LinearLayout.LayoutParams(dp(68), dp(68)))
        controls.addView(nextBtn, LinearLayout.LayoutParams(0, dp(56), 1f))
        controls.addView(repeatBtn, LinearLayout.LayoutParams(0, dp(56), 1f))
        nowView.addView(controls, LinearLayout.LayoutParams(size, dp(76)).apply { topMargin = dp(8) })

        lyricsBtn = tv("Lirik", 14f, MUTED, true).apply {
            gravity = Gravity.CENTER
            background = rounded(CARD, 20)
            setPadding(dp(28), dp(10), dp(28), dp(10))
            setOnClickListener {
                val show = lyricsBox.visibility != View.VISIBLE
                lyricsBox.visibility = if (show) View.VISIBLE else View.GONE
                setTextColor(if (show) ACCENT else MUTED)
                if (show) {
                    lastLyricIdx = -2
                    renderLyrics(player.currentPosition)
                }
            }
        }
        nowView.addView(lyricsBtn, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(12) })

        content.addView(libraryView, FrameLayout.LayoutParams(MATCH, MATCH))
        content.addView(nowScroll, FrameLayout.LayoutParams(MATCH, MATCH))

        // ----- Navigasi bawah
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(CARD)
        }
        tabLib = tv("Koleksi", 14f, ACCENT, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(14))
            setOnClickListener { showTab(0) }
        }
        tabNow = tv("Sedang diputar", 14f, MUTED, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(14))
            setOnClickListener { showTab(1) }
        }
        nav.addView(tabLib, LinearLayout.LayoutParams(0, WRAP, 1f))
        nav.addView(tabNow, LinearLayout.LayoutParams(0, WRAP, 1f))
        root.addView(nav, LinearLayout.LayoutParams(MATCH, WRAP))

        setContentView(root)
        showTab(0)
    }

    private fun showTab(i: Int) {
        libraryView.visibility = if (i == 0) View.VISIBLE else View.GONE
        nowScroll.visibility = if (i == 1) View.VISIBLE else View.GONE
        tabLib.setTextColor(if (i == 0) ACCENT else MUTED)
        tabNow.setTextColor(if (i == 1) ACCENT else MUTED)
    }

    private inner class TrackAdapter : BaseAdapter() {
        override fun getCount(): Int = tracks.size
        override fun getItem(position: Int): Any = tracks[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val t = tracks[position]
            val playing = player.mediaItemCount > 0 && position == player.currentMediaItemIndex

            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val img = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = rounded(CARD, 6)
                outlineProvider = ViewOutlineProvider.BACKGROUND
                clipToOutline = true
                setImageBitmap(t.thumb)
            }
            row.addView(img, LinearLayout.LayoutParams(dp(56), dp(56)))

            val col = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            col.addView(tv(t.title, 16f, if (playing) ACCENT else Color.WHITE, true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            val sub = listOf(t.artist.ifBlank { "Artis tidak diketahui" }, qualityText(t))
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            col.addView(tv(sub, 13f, MUTED).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            return row
        }
    }

    // ---------------------------------------------------------------- koleksi

    private fun pickAudio() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("audio/*", "application/octet-stream", "audio/flac", "audio/x-flac", "audio/wav", "audio/x-wav")
            )
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, 1)
    }

    private fun pickLyrics() {
        if (tracks.isEmpty()) {
            toast("Tambahkan lagu dulu")
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, 2)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return

        if (requestCode == 1) {
            val uris = ArrayList<Uri>()
            val clip = data.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
            } else {
                data.data?.let { uris.add(it) }
            }
            for (u in uris) {
                try {
                    contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (e: Exception) {
                }
            }
            addUris(uris, true)
        } else if (requestCode == 2) {
            val uri = data.data ?: return
            val t = tracks.getOrNull(player.currentMediaItemIndex) ?: return
            val text = try {
                contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            } catch (e: Exception) {
                ""
            }
            val clean = text.removePrefix("\uFEFF")
            if (clean.isBlank()) {
                toast("File lirik kosong atau tidak terbaca")
                return
            }
            prefs.edit().putString("lyr_" + t.uri.toString(), clean).apply()
            setLyrics(clean)
        }
    }

    private fun addUris(uris: List<Uri>, autoplay: Boolean) {
        val fresh = uris.filter { u -> tracks.none { it.uri == u } }
        if (fresh.isEmpty()) return

        executor.execute {
            val loaded = ArrayList<Track>()
            var skipped = 0
            for (u in fresh) {
                val n = nameOf(u)
                val low = n.lowercase()
                if (!(low.endsWith(".flac") || low.endsWith(".wav"))) {
                    skipped++
                    continue
                }
                loaded.add(readMeta(u, n))
            }
            handler.post {
                val wasEmpty = player.mediaItemCount == 0
                for (t in loaded) {
                    tracks.add(t)
                    player.addMediaItem(MediaItem.fromUri(t.uri))
                }
                trackAdapter.notifyDataSetChanged()
                saveList()
                if (loaded.isNotEmpty() && wasEmpty) {
                    player.prepare()
                    if (autoplay) player.play()
                    onTrackChanged()
                }
                if (skipped > 0 && autoplay) {
                    toast("$skipped file dilewati (hanya FLAC dan WAV)")
                }
            }
        }
    }

    private fun removeTrack(i: Int) {
        if (i !in tracks.indices) return
        player.removeMediaItem(i)
        tracks.removeAt(i)
        trackAdapter.notifyDataSetChanged()
        saveList()
        onTrackChanged()
        toast("Lagu dihapus dari koleksi")
    }

    private fun saveList() {
        prefs.edit().putString("tracks", tracks.joinToString("\n") { it.uri.toString() }).apply()
    }

    private fun nameOf(uri: Uri): String {
        try {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) return c.getString(i)
            }
        } catch (e: Exception) {
        }
        return uri.lastPathSegment ?: "Lagu"
    }

    // ---------------------------------------------------------------- metadata

    private fun readMeta(uri: Uri, name: String): Track {
        val ext = name.substringAfterLast('.', "").uppercase()
        val t = Track(uri, name.substringBeforeLast('.'), "", "", ext, 0, 0, null)
        val hdr = readHeader(uri, ext)
        t.rate = hdr[0]
        t.bits = hdr[1]

        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(this, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }?.let { t.title = it }
            val artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            if (!artist.isNullOrBlank()) t.artist = artist
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }?.let { t.album = it }
            val pic = r.embeddedPicture
            if (pic != null) t.thumb = decode(pic, 160)
        } catch (e: Exception) {
        } finally {
            try {
                r.release()
            } catch (e: Exception) {
            }
        }
        return t
    }

    private fun decode(bytes: ByteArray, target: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1
        while (o.outWidth / (s * 2) >= target && o.outHeight / (s * 2) >= target) s *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = s }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2)
    }

    private fun readHeader(uri: Uri, ext: String): IntArray {
        try {
            val s = contentResolver.openInputStream(uri) ?: return intArrayOf(0, 0)
            s.use { return parseHeader(it, ext) }
        } catch (e: Exception) {
        }
        return intArrayOf(0, 0)
    }

    private fun readN(s: InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var off = 0
        while (off < n) {
            val k = s.read(buf, off, n - off)
            if (k <= 0) break
            off += k
        }
        return buf.copyOf(off)
    }

    private fun le16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun le32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    // Baca sample rate dan bit depth langsung dari header file (FLAC / WAV).
    private fun parseHeader(s: InputStream, ext: String): IntArray {
        val out = intArrayOf(0, 0)
        if (ext == "FLAC") {
            val head = readN(s, 10)
            val buf: ByteArray
            if (head.size >= 10 && head[0] == 0x49.toByte() && head[1] == 0x44.toByte() && head[2] == 0x33.toByte()) {
                val size = ((head[6].toInt() and 0x7F) shl 21) or
                    ((head[7].toInt() and 0x7F) shl 14) or
                    ((head[8].toInt() and 0x7F) shl 7) or
                    (head[9].toInt() and 0x7F)
                var left = size.toLong()
                while (left > 0) {
                    val k = s.skip(left)
                    if (k <= 0) break
                    left -= k
                }
                buf = readN(s, 42)
            } else {
                buf = head + readN(s, 32)
            }
            if (buf.size >= 22 &&
                buf[0] == 0x66.toByte() && buf[1] == 0x4C.toByte() &&
                buf[2] == 0x61.toByte() && buf[3] == 0x43.toByte()
            ) {
                val b18 = buf[18].toInt() and 0xFF
                val b19 = buf[19].toInt() and 0xFF
                val b20 = buf[20].toInt() and 0xFF
                val b21 = buf[21].toInt() and 0xFF
                out[0] = (b18 shl 12) or (b19 shl 4) or (b20 shr 4)
                out[1] = (((b20 and 1) shl 4) or (b21 shr 4)) + 1
            }
        } else if (ext == "WAV") {
            val buf = readN(s, 4096)
            if (buf.size >= 36 && String(buf, 0, 4, Charsets.US_ASCII) == "RIFF") {
                var p = 12
                while (p + 8 <= buf.size) {
                    val id = String(buf, p, 4, Charsets.US_ASCII)
                    val sz = le32(buf, p + 4)
                    if (id == "fmt " && p + 24 <= buf.size) {
                        out[0] = le32(buf, p + 12)
                        out[1] = le16(buf, p + 22)
                        break
                    }
                    if (sz < 0) break
                    p += 8 + sz + (sz and 1)
                }
            }
        }
        return out
    }

    // ---------------------------------------------------------------- lagu aktif

    private fun onTrackChanged() {
        val t = tracks.getOrNull(player.currentMediaItemIndex)
        trackAdapter.notifyDataSetChanged()
        if (t == null) {
            titleView.text = "Belum ada lagu"
            artistView.text = ""
            badge.visibility = View.GONE
            cover.setImageDrawable(null)
            setLyrics(null)
            return
        }
        titleView.text = t.title
        artistView.text = listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" · ")

        val q = qualityText(t)
        if (q.isNotBlank()) {
            val hi = isHiRes(t)
            badge.text = if (hi) "Hi-Res · $q" else q
            badge.setTextColor(if (hi) ACCENT else MUTED)
            badge.background = rounded(Color.TRANSPARENT, 12, if (hi) ACCENT else MUTED, 1)
            badge.visibility = View.VISIBLE
        } else {
            badge.visibility = View.GONE
        }

        loadCover(t)
        setLyrics(prefs.getString("lyr_" + t.uri.toString(), null))
    }

    private fun loadCover(t: Track) {
        executor.execute {
            var bmp: Bitmap? = null
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(this, t.uri)
                val pic = r.embeddedPicture
                if (pic != null) bmp = decode(pic, 1000)
            } catch (e: Exception) {
            } finally {
                try {
                    r.release()
                } catch (e: Exception) {
                }
            }
            handler.post {
                if (tracks.getOrNull(player.currentMediaItemIndex) === t) {
                    cover.setImageBitmap(bmp)
                }
            }
        }
    }

    // ---------------------------------------------------------------- lirik

    private val lrcRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]""")

    private fun parseLrc(text: String): List<LrcLine> {
        val out = ArrayList<LrcLine>()
        for (raw in text.lines()) {
            val matches = lrcRegex.findAll(raw).toList()
            if (matches.isEmpty()) continue
            val content = raw.substring(matches.last().range.last + 1).trim()
            for (m in matches) {
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val fracStr = m.groupValues[3]
                val frac = if (fracStr.isEmpty()) 0L else fracStr.padEnd(3, '0').take(3).toLong()
                out.add(LrcLine(min * 60000 + sec * 1000 + frac, content))
            }
        }
        out.sortBy { it.timeMs }
        return out
    }

    private fun setLyrics(text: String?) {
        lrc = null
        lastLyricIdx = -2
        if (text.isNullOrBlank()) {
            lyricText.text = "Belum ada lirik untuk lagu ini.\n\nPilih file .lrc (berwaktu) atau .txt di bawah."
            lyricText.setTextColor(MUTED)
            return
        }
        val parsed = parseLrc(text)
        if (parsed.isNotEmpty()) {
            lrc = parsed
            renderLyrics(player.currentPosition)
        } else {
            lyricText.setTextColor(Color.WHITE)
            lyricText.text = text
        }
    }

    private fun renderLyrics(pos: Long) {
        val lines = lrc ?: return
        if (lines.isEmpty()) return
        var idx = -1
        for (i in lines.indices) {
            if (lines[i].timeMs <= pos) idx = i else break
        }
        if (idx == lastLyricIdx) return
        lastLyricIdx = idx

        val sb = SpannableStringBuilder()
        val from = maxOf(0, idx - 2)
        val to = minOf(lines.size - 1, maxOf(idx, 0) + 4)
        for (i in from..to) {
            val start = sb.length
            sb.append(lines[i].text.ifEmpty { "♪" }).append("\n\n")
            val cur = i == idx
            sb.setSpan(
                ForegroundColorSpan(if (cur) Color.WHITE else MUTED),
                start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            if (cur) {
                sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(RelativeSizeSpan(1.25f), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        lyricText.text = sb
    }

    // ---------------------------------------------------------------- loop UI

    private fun tick() {
        val dur = player.duration
        val pos = player.currentPosition
        if (dur > 0 && !dragging) {
            seekBar.max = dur.toInt()
            seekBar.progress = pos.toInt()
            curTime.text = fmt(pos)
            totTime.text = fmt(dur)
        }
        if (lrc != null && lyricsBox.visibility == View.VISIBLE) renderLyrics(pos)
        handler.postDelayed({ tick() }, 300)
    }
}
