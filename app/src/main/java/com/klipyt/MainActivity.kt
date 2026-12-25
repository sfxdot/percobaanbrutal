package com.klipyt

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.*
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }
        fun field(h: String) = EditText(this).apply { hint = h; isSingleLine = true; box.addView(this) }
        val link = field("Link YouTube")
        val start = field("Mulai (contoh 1:30)")
        val end = field("Selesai (contoh 2:00)")
        val choices = listOf("Terbaik" to 4320, "1080p" to 1080, "720p" to 720, "480p" to 480, "360p" to 360)
        box.addView(TextView(this).apply { text = "Kualitas" })
        val quality = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, choices.map { it.first })
            setSelection(2)
            box.addView(this)
        }
        val precise = CheckBox(this).apply { text = "Potong presisi (lebih lambat)"; isChecked = true }
        val button = Button(this).apply { text = "Ambil klip" }
        status = TextView(this)
        listOf(precise, button, status).forEach { box.addView(it) }
        setContentView(ScrollView(this).apply { addView(box) })
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { link.setText(it) }

        button.setOnClickListener {
            val url = Regex("https?://\\S+").find(link.text.toString())?.value ?: ""
            val a = seconds(start.text.toString())
            val b = seconds(end.text.toString())
            if (url.isEmpty() || a == null || b == null || b <= a) {
                show("Cek lagi link dan waktunya.")
                return@setOnClickListener
            }
            button.isEnabled = false
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val exact = precise.isChecked
            val res = choices[quality.selectedItemPosition].second
            thread {
                try {
                    clip(url, a, b, res, exact)
                    show("Selesai. Tersimpan di Download/KlipYT")
                } catch (e: Throwable) {
                    show("Gagal: ${e.message}")
                }
                runOnUiThread {
                    button.isEnabled = true
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }

    private fun show(msg: String) = runOnUiThread { status.text = msg }

    // Terima "90", "1:30", atau "1:02:03"
    private fun seconds(s: String): Int? {
        val p = s.trim().split(":").map { it.toIntOrNull() ?: return null }
        if (p.size > 3 || p.any { it < 0 }) return null
        return p.fold(0) { total, x -> total * 60 + x }
    }

    private fun clip(url: String, a: Int, b: Int, res: Int, exact: Boolean) {
        show("Menyiapkan...")
        YoutubeDL.getInstance().init(applicationContext)
        FFmpeg.getInstance().init(applicationContext)
        try {
            YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE)
        } catch (e: Exception) { /* pakai versi bawaan */ }

        val dir = File(cacheDir, "klip").apply { deleteRecursively(); mkdirs() }
        val req = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--js-runtimes", "quickjs:${applicationInfo.nativeLibraryDir}/libqjs.so")
            addOption("--download-sections", "*$a-$b")
            addOption("-f", "bv*+ba/b")
            addOption("-S", "res:$res,vcodec:h264,acodec:m4a")
            addOption("--merge-output-format", "mp4")
            if (exact) addOption("--force-keyframes-at-cuts")
            addOption("-o", "${dir.absolutePath}/%(title).60s_${a}-${b}_%(epoch)s.%(ext)s")
        }
        YoutubeDL.getInstance().execute(req, "klip") { progress, _, line ->
            show(if (progress > 0) "Mengunduh ${progress.toInt()}%" else line)
        }

        val file = dir.listFiles()?.maxByOrNull { it.length() } ?: error("File tidak terbentuk")
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/KlipYT")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Tidak bisa menyimpan")
        contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        file.delete()
    }
}
