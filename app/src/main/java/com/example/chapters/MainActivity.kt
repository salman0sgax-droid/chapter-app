package com.example.chapters

import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SavedChapter(
    val id: String,
    val title: String,
    val url: String,
    val fileName: String,
    val savedAt: Long,
    val favorite: Boolean
)

class MainActivity : AppCompatActivity() {
    private val store by lazy { ChapterStore(filesDir, getSharedPreferences("chapters", MODE_PRIVATE)) }
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private lateinit var urlInput: EditText
    private lateinit var status: TextView
    private lateinit var reader: WebView
    private lateinit var libraryList: LinearLayout
    private lateinit var searchInput: EditText
    private var activeTitle = ""
    private var activeUrl = ""
    private var activeHtml = ""
    private var readerFontSize = 18
    private var darkReader = false
    private var exportHtml: String? = null

    private val exportDocument = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/html")
    ) { uri ->
        val html = exportHtml
        exportHtml = null
        if (uri == null || html == null) return@registerForActivityResult
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    contentResolver.openOutputStream(uri)?.use { it.write(html.toByteArray(Charsets.UTF_8)) }
                        ?: throw IOException("ফাইলটি লেখা যায়নি")
                }
            }.onSuccess {
                toast("ডিভাইসে ফাইলটি সংরক্ষিত হয়েছে")
            }.onFailure {
                toast("ফাইল সংরক্ষণ করা যায়নি: ${it.message ?: "অজানা সমস্যা"}")
            }
        }
    }

    private val openDocument = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) openLocalDocument(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        renderLibrary()
        showHtml(
            "আপনার অধ্যায় পড়া শুরু করুন",
            "",
            "<h1>Chapter Reader</h1><p>ওয়েব ঠিকানা লিখে অধ্যায় খুলুন। পরে অফলাইনে পড়তে সংরক্ষণ করুন, অথবা ডিভাইসে HTML ফাইল হিসেবে রপ্তানি করুন।</p>"
        )
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(0xFFF7F7FB.toInt())
        }
        setContentView(root)

        val title = TextView(this).apply {
            text = "Chapter Reader"
            textSize = 24f
            setTextColor(0xFF202033.toInt())
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(title)

        val urlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        urlInput = EditText(this).apply {
            hint = "অধ্যায়ের ওয়েব ঠিকানা"
            setSingleLine(true)
            textSize = 14f
            setPadding(dp(12), 0, dp(12), 0)
        }
        urlRow.addView(urlInput, LinearLayout.LayoutParams(0, dp(48), 1f))
        urlRow.addView(actionButton("খুলুন") { fetchFromUrl() }, LinearLayout.LayoutParams(dp(82), dp(48)).apply {
            marginStart = dp(8)
        })
        root.addView(urlRow)

        val fileButton = actionButton("ডিভাইসের ফাইল খুলুন") {
            openDocument.launch(arrayOf("text/html", "application/xhtml+xml", "text/plain"))
        }
        root.addView(fileButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(42)
        ).apply { topMargin = dp(6) })

        status = TextView(this).apply {
            text = "URL দিন অথবা ডিভাইস থেকে HTML ফাইল খুলুন"
            textSize = 12f
            setTextColor(0xFF66667A.toInt())
            setPadding(0, dp(6), 0, dp(6))
        }
        root.addView(status)

        reader = WebView(this).apply {
            minimumHeight = dp(220)
            setBackgroundColor(0xFFFFFFFF.toInt())
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = WebViewClient()
        }
        root.addView(reader, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        val fileActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fileActions.addView(actionButton("অফলাইনে রাখুন") { saveOffline() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        fileActions.addView(actionButton("ডিভাইসে রপ্তানি") { exportToDevice() }, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginStart = dp(8)
        })
        root.addView(fileActions, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(44)
        ).apply { topMargin = dp(8) })

        val readerTools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        readerTools.addView(TextView(this).apply {
            text = "পাঠের আকার"
            textSize = 13f
            setTextColor(0xFF55556A.toInt())
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        readerTools.addView(actionButton("A−") { changeFontSize(-1) }, LinearLayout.LayoutParams(dp(52), dp(38)))
        readerTools.addView(actionButton("A+") { changeFontSize(1) }, LinearLayout.LayoutParams(dp(52), dp(38)).apply {
            marginStart = dp(6)
        })
        readerTools.addView(actionButton("থিম") { toggleReaderTheme() }, LinearLayout.LayoutParams(dp(64), dp(38)).apply {
            marginStart = dp(6)
        })
        root.addView(readerTools)

        val libraryHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        libraryHeader.addView(TextView(this).apply {
            text = "অফলাইন লাইব্রেরি"
            textSize = 17f
            setTextColor(0xFF202033.toInt())
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        libraryHeader.addView(actionButton("রিফ্রেশ") { renderLibrary() }, LinearLayout.LayoutParams(dp(82), dp(36)))
        root.addView(libraryHeader)

        searchInput = EditText(this).apply {
            hint = "সংরক্ষিত অধ্যায় খুঁজুন"
            setSingleLine(true)
            textSize = 13f
            setPadding(dp(10), 0, dp(10), 0)
            addTextChangedListener(SimpleTextWatcher { renderLibrary() })
        }
        root.addView(searchInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(42)
        ).apply { bottomMargin = dp(4) })

        val libraryScroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(0xFFFFFFFF.toInt())
        }
        libraryList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        libraryScroll.addView(libraryList)
        root.addView(libraryScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(150)
        ))
    }

    private fun fetchFromUrl() {
        val rawUrl = urlInput.text.toString().trim()
        val normalized = when {
            rawUrl.startsWith("https://", true) || rawUrl.startsWith("http://", true) -> rawUrl
            rawUrl.isNotBlank() -> "https://$rawUrl"
            else -> ""
        }
        val uri = runCatching { Uri.parse(normalized) }.getOrNull()
        if (uri == null || uri.host.isNullOrBlank() || uri.scheme != "https") {
            status.text = "একটি সঠিক HTTPS ঠিকানা দিন"
            return
        }
        status.text = "অধ্যায় আনা হচ্ছে…"
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { downloadAndPrepare(normalized) }
            }.onSuccess { (chapterTitle, html) ->
                urlInput.setText(normalized)
                showHtml(chapterTitle, normalized, html)
                status.text = "অধ্যায় প্রস্তুত — অফলাইনে রাখতে সংরক্ষণ করুন"
            }.onFailure {
                status.text = "অধ্যায় আনা যায়নি: ${it.message ?: "নেটওয়ার্ক সমস্যা"}"
            }
        }
    }

    private fun downloadAndPrepare(url: String): Pair<String, String> {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "ChapterReader/1.0 (Android)")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("সার্ভার HTTP ${response.code} দিয়েছে")
            val source = response.body?.string() ?: throw IOException("পাতাটি খালি")
            val document = Jsoup.parse(source, response.request.url.toString())
            val title = document.title().trim().ifBlank {
                Uri.parse(url).lastPathSegment?.replace('-', ' ')?.takeIf { it.isNotBlank() } ?: "নামহীন অধ্যায়"
            }
            document.select("script,style,noscript,iframe,object,embed,form").remove()
            document.head().select("base").remove()
            document.head().prependElement("base").attr("href", response.request.url.toString())
            document.head().appendElement("meta")
                .attr("name", "viewport")
                .attr("content", "width=device-width, initial-scale=1")
            document.head().appendElement("style").appendText(readerCss())
            return title to document.outerHtml()
        }
    }

    private fun openLocalDocument(uri: Uri) {
        status.text = "ফাইল খোলা হচ্ছে…"
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val content = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IOException("ফাইলটি পড়া যায়নি")
                    val document = Jsoup.parse(content, uri.toString())
                    val title = document.title().trim().ifBlank { "ডিভাইসের অধ্যায়" }
                    document.select("script,style,noscript,iframe,object,embed,form").remove()
                    document.head().appendElement("style").appendText(readerCss())
                    title to document.outerHtml()
                }
            }.onSuccess { (title, html) ->
                showHtml(title, uri.toString(), html)
                status.text = "ডিভাইসের ফাইল — অফলাইনে পড়া যাবে"
            }.onFailure {
                status.text = "ফাইল খোলা যায়নি: ${it.message ?: "অজানা সমস্যা"}"
            }
        }
    }

    private fun saveOffline() {
        if (activeHtml.isBlank()) {
            toast("আগে একটি অধ্যায় খুলুন")
            return
        }
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { store.save(activeTitle, activeUrl, activeHtml) }
            }.onSuccess {
                status.text = "অফলাইনে সংরক্ষিত"
                renderLibrary()
                toast("অধ্যায়টি অফলাইন লাইব্রেরিতে রাখা হয়েছে")
            }.onFailure {
                status.text = "সংরক্ষণ করা যায়নি: ${it.message ?: "অজানা সমস্যা"}"
            }
        }
    }

    private fun exportToDevice() {
        if (activeHtml.isBlank()) {
            toast("রপ্তানি করার আগে একটি অধ্যায় খুলুন")
            return
        }
        exportHtml = activeHtml
        val safeName = activeTitle
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .trim()
            .take(70)
            .ifBlank { "chapter" }
        exportDocument.launch("$safeName.html")
    }

    private fun renderLibrary() {
        if (!::libraryList.isInitialized) return
        libraryList.removeAllViews()
        val query = if (::searchInput.isInitialized) searchInput.text.toString().trim() else ""
        val chapters = runCatching { store.list() }.getOrElse {
            status.text = "লাইব্রেরি পড়া যায়নি: ${it.message ?: "অজানা সমস্যা"}"
            emptyList()
        }.filter { it.title.contains(query, ignoreCase = true) || it.url.contains(query, ignoreCase = true) }
            .sortedWith(compareByDescending<SavedChapter> { it.favorite }.thenByDescending { it.savedAt })

        if (chapters.isEmpty()) {
            libraryList.addView(TextView(this).apply {
                text = if (query.isBlank()) "এখনও কোনো অধ্যায় সংরক্ষিত নেই" else "কোনো অধ্যায় পাওয়া যায়নি"
                textSize = 13f
                setTextColor(0xFF77778A.toInt())
                setPadding(dp(8), dp(12), dp(8), dp(12))
            })
            return
        }
        chapters.forEach { chapter ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(6), dp(8), dp(6), dp(8))
            }
            row.addView(TextView(this).apply {
                text = (if (chapter.favorite) "★ " else "") + chapter.title
                textSize = 15f
                setTextColor(0xFF25253A.toInt())
            })
            row.addView(TextView(this).apply {
                text = chapter.url.ifBlank { "ডিভাইস থেকে আমদানি করা ফাইল" }
                textSize = 11f
                setTextColor(0xFF77778A.toInt())
                maxLines = 1
            })
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(actionButton("পড়ুন") { openSavedChapter(chapter) }, LinearLayout.LayoutParams(0, dp(34), 1f))
            actions.addView(actionButton(if (chapter.favorite) "★" else "☆") {
                updateFavorite(chapter)
            }, LinearLayout.LayoutParams(dp(48), dp(34)).apply { marginStart = dp(5) })
            actions.addView(actionButton("মুছুন") {
                deleteChapter(chapter)
            }, LinearLayout.LayoutParams(dp(66), dp(34)).apply { marginStart = dp(5) })
            row.addView(actions, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(34)
            ).apply { topMargin = dp(6) })
            libraryList.addView(row)
            libraryList.addView(View(this).apply { setBackgroundColor(0xFFE9E9F0.toInt()) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)))
        }
    }

    private fun openSavedChapter(chapter: SavedChapter) {
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { store.read(chapter) }
            }.onSuccess { html ->
                showHtml(chapter.title, chapter.url, html)
                status.text = "অফলাইন অধ্যায়"
                if (chapter.url.startsWith("http")) urlInput.setText(chapter.url)
            }.onFailure {
                status.text = "অধ্যায় খোলা যায়নি: ${it.message ?: "ফাইলটি নেই"}"
                renderLibrary()
            }
        }
    }

    private fun updateFavorite(chapter: SavedChapter) {
        runCatching { store.setFavorite(chapter.id, !chapter.favorite) }
            .onSuccess { renderLibrary() }
            .onFailure { toast("ফেভারিট আপডেট হয়নি: ${it.message ?: "অজানা সমস্যা"}") }
    }

    private fun deleteChapter(chapter: SavedChapter) {
        runCatching { store.delete(chapter) }
            .onSuccess {
                renderLibrary()
                toast("অধ্যায়টি মুছে ফেলা হয়েছে")
            }.onFailure {
                toast("মুছতে সমস্যা হয়েছে: ${it.message ?: "অজানা সমস্যা"}")
            }
    }

    private fun showHtml(title: String, url: String, html: String) {
        activeTitle = title
        activeUrl = url
        activeHtml = html
        reader.loadDataWithBaseURL(
            url.takeIf { it.startsWith("http") },
            styledHtml(html),
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun styledHtml(html: String): String {
        val document = Jsoup.parse(html)
        document.head().select("style[data-reader-style]").remove()
        document.head().appendElement("style")
            .attr("data-reader-style", "true")
            .appendText(readerCss())
        return document.outerHtml()
    }

    private fun readerCss(): String {
        val background = if (darkReader) "#17171d" else "#ffffff"
        val foreground = if (darkReader) "#e9e9ef" else "#242430"
        val muted = if (darkReader) "#c4c4cf" else "#565665"
        return """
            html, body { background: $background !important; color: $foreground !important; }
            body { font-family: sans-serif; font-size: ${readerFontSize}px; line-height: 1.75; padding: 16px; overflow-wrap: anywhere; }
            img, video, table { max-width: 100%; height: auto; }
            pre { white-space: pre-wrap; overflow-wrap: anywhere; }
            a { color: #6262df; } blockquote { color: $muted; border-left: 3px solid #888; padding-left: 12px; }
        """.trimIndent()
    }

    private fun changeFontSize(delta: Int) {
        readerFontSize = (readerFontSize + delta).coerceIn(14, 30)
        if (activeHtml.isNotBlank()) reader.loadDataWithBaseURL(
            activeUrl.takeIf { it.startsWith("http") },
            styledHtml(activeHtml),
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun toggleReaderTheme() {
        darkReader = !darkReader
        if (activeHtml.isNotBlank()) reader.loadDataWithBaseURL(
            activeUrl.takeIf { it.startsWith("http") },
            styledHtml(activeHtml),
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun actionButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener { action() }
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        if (::reader.isInitialized) {
            reader.stopLoading()
            reader.destroy()
        }
        super.onDestroy()
    }
}

private class ChapterStore(
    private val filesDir: File,
    private val preferences: android.content.SharedPreferences
) {
    private val directory = File(filesDir, "chapters").apply { mkdirs() }

    fun list(): List<SavedChapter> {
        val data = preferences.getString("items", "[]") ?: "[]"
        val array = JSONArray(data)
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            SavedChapter(
                id = item.optString("id"),
                title = item.optString("title", "নামহীন অধ্যায়"),
                url = item.optString("url"),
                fileName = item.optString("fileName"),
                savedAt = item.optLong("savedAt"),
                favorite = item.optBoolean("favorite")
            )
        }
    }

    fun save(title: String, url: String, html: String) {
        val id = UUID.randomUUID().toString()
        val fileName = "$id.html"
        File(directory, fileName).writeText(html, Charsets.UTF_8)
        val entry = SavedChapter(id, title, url, fileName, System.currentTimeMillis(), false)
        write(list() + entry)
    }

    fun read(chapter: SavedChapter): String {
        val file = File(directory, chapter.fileName)
        if (!file.isFile) throw IOException("অফলাইন ফাইলটি খুঁজে পাওয়া যায়নি")
        return file.readText(Charsets.UTF_8)
    }

    fun setFavorite(id: String, favorite: Boolean) {
        write(list().map { if (it.id == id) it.copy(favorite = favorite) else it })
    }

    fun delete(chapter: SavedChapter) {
        val file = File(directory, chapter.fileName)
        if (file.exists() && !file.delete()) throw IOException("ফাইলটি মুছতে ব্যর্থ")
        write(list().filterNot { it.id == chapter.id })
    }

    private fun write(chapters: List<SavedChapter>) {
        val array = JSONArray()
        chapters.forEach { chapter ->
            array.put(JSONObject().apply {
                put("id", chapter.id)
                put("title", chapter.title)
                put("url", chapter.url)
                put("fileName", chapter.fileName)
                put("savedAt", chapter.savedAt)
                put("favorite", chapter.favorite)
            })
        }
        if (!preferences.edit().putString("items", array.toString()).commit()) {
            throw IOException("লাইব্রেরির তথ্য সংরক্ষণ করা যায়নি")
        }
    }
}

private class SimpleTextWatcher(private val changed: () -> Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = changed()
    override fun afterTextChanged(s: android.text.Editable?) = Unit
}
