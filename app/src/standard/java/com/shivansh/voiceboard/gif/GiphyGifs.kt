// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.gif

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import com.shivansh.voiceboard.net.Http
import com.shivansh.voiceboard.security.SecretStore
import com.shivansh.voiceboard.settings.errorText
import helium314.keyboard.event.Event
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.settings.SettingsActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference

class NoGiphyKeyException : Exception("no GIPHY key")

/**
 * The GIF tab (standard flavor). Network calls happen only when the user opens the tab, scrolls,
 * searches or picks a GIF. GIF searches go to GIPHY with the user's own key.
 */
class GiphyGifs : GifFeature {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val api = GiphyApi(Http.client)
    private var imeRef: WeakReference<LatinIME>? = null
    private var palettesRef: WeakReference<ViewGroup>? = null
    private var stripRef: WeakReference<SuggestionStripView>? = null
    private var panel: GifPanel? = null
    private var tab: GifTab? = null
    private var searchBar: GifSearchBar? = null
    private var loader: ImageLoader? = null
    private var insertJob: Job? = null

    private var searching = false
    private val query = StringBuilder()
    /** What the panel shows: null = trending. */
    private var shownQuery: String? = null

    private val ime get() = imeRef?.get()

    // ---------------------------------------------------------------- emoji palette

    override fun addTab(tabStrip: LinearLayout, palettes: ViewGroup) {
        palettesRef = WeakReference(palettes)
        if (tabStrip.findViewWithTag<View>(TAB_TAG) != null) return
        tab = GifTab(tabStrip.context) { showPanel(shownQuery) }.also {
            it.tag = TAB_TAG
            tabStrip.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
    }

    override fun openGifs() {
        if (searching) return
        KeyboardSwitcher.getInstance().setEmojiKeyboard()
        // the emoji palette (and with it the GIF tab) is set up while the emoji keyboard is shown, so wait a frame
        android.os.Handler(android.os.Looper.getMainLooper()).post { showPanel(shownQuery) }
    }

    private fun showPanel(newQuery: String?) {
        val palettes = palettesRef?.get() ?: return
        val pager = palettes.findViewById<View>(R.id.emoji_pager) ?: return
        val indicator = palettes.findViewById<View>(R.id.emoji_category_page_id_view)
        val height = pager.height + (indicator?.height ?: 0)
        val p = panel ?: GifPanel(palettes.context, this, imageLoader(palettes.context)).also { panel = it }
        if (p.parent !== palettes) {
            p.removeFromParent()
            palettes.addView(p, palettes.indexOfChild(pager), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
        } else if (height > 0 && pager.visibility == View.VISIBLE) {
            p.layoutParams = p.layoutParams.apply { this.height = height }
        }
        pager.visibility = View.GONE
        indicator?.visibility = View.GONE
        p.visibility = View.VISIBLE
        tab?.setSelectedTab(true)
        shownQuery = newQuery
        p.show(newQuery)
    }

    override fun hidePanel(palettes: ViewGroup) {
        val p = panel ?: return
        if (p.visibility != View.VISIBLE) return
        p.visibility = View.GONE
        palettes.findViewById<View>(R.id.emoji_pager)?.visibility = View.VISIBLE
        palettes.findViewById<View>(R.id.emoji_category_page_id_view)?.visibility = View.VISIBLE
        tab?.setSelectedTab(false)
    }

    // ---------------------------------------------------------------- search (keys go to the query)

    override fun attachStrip(ime: LatinIME, strip: SuggestionStripView?) {
        imeRef = WeakReference(ime)
        stripRef = strip?.let { WeakReference(it) }
        if (strip == null) { searchBar = null; return }
        searchBar = (strip.findViewWithTag<View>(SEARCH_TAG) as? GifSearchBar) ?: GifSearchBar(strip.context, this).also {
            it.tag = SEARCH_TAG
            strip.addView(it, RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        if (searching) showSearchBar(true)
    }

    fun beginSearch() {
        val ime = ime ?: return
        query.clear()
        query.append(shownQuery.orEmpty())
        // switch to the letters; typed keys are captured in captureKey() until the search ends
        ime.onEvent(Event.createSoftwareKeypressEvent(KeyCode.ALPHA, 0, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false))
        searching = true
        showSearchBar(true)
    }

    fun endSearch(submit: Boolean) {
        if (!searching) return
        searching = false
        showSearchBar(false)
        val q = query.toString().trim()
        KeyboardSwitcher.getInstance().setEmojiKeyboard()
        showPanel(if (submit) q.ifEmpty { null } else shownQuery)
    }

    fun clearQuery() {
        query.clear()
        searchBar?.setQuery("")
    }

    override fun captureKey(ime: LatinIME, codePoint: Int, keyCode: Int): Boolean {
        if (!searching) return false
        when {
            keyCode == KeyCode.DELETE -> if (query.isNotEmpty()) query.setLength(query.offsetByCodePoints(query.length, -1))
            codePoint == Constants.CODE_ENTER -> { endSearch(submit = true); return true }
            keyCode == KeyCode.EMOJI -> { endSearch(submit = false); return true }
            codePoint > 0 -> if (query.length < MAX_QUERY) query.appendCodePoint(codePoint)
            else -> return false // shift, symbols, language switch… work as usual
        }
        searchBar?.setQuery(query.toString())
        return true
    }

    override fun captureText(ime: LatinIME, text: String): Boolean {
        if (!searching) return false
        if (query.length + text.length <= MAX_QUERY) query.append(text)
        searchBar?.setQuery(query.toString())
        return true
    }

    private fun showSearchBar(show: Boolean) {
        val bar = searchBar ?: return
        bar.setQuery(query.toString())
        bar.visibility = if (show) View.VISIBLE else View.GONE
        stripRef?.get()?.findViewById<View>(R.id.suggestions_strip_wrapper)?.visibility = if (show) View.INVISIBLE else View.VISIBLE
    }

    override fun onStartInputView(editorInfo: EditorInfo?) {
        if (searching) { searching = false; showSearchBar(false) }
    }

    override fun onFinishInputView() {
        if (searching) { searching = false; showSearchBar(false) }
        insertJob?.cancel()
    }

    // ---------------------------------------------------------------- loading

    fun loadPage(query: String?, offset: Int, onResult: (Result<GifPage>) -> Unit) {
        val context = ime ?: return onResult(Result.failure(NoGiphyKeyException()))
        scope.launch {
            val result = try {
                val key = SecretStore.get(context).takeUnless { it.isLocked() }?.get(KEY_ID) ?: throw NoGiphyKeyException()
                val rating = VoiceBoardSettings.get(context).gifRating.first()
                Result.success(if (query == null) api.trending(key, offset, rating) else api.search(key, query, offset, rating))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            onResult(result)
        }
    }

    fun errorText(e: Throwable): String {
        val context = ime ?: return ""
        if (e is ProviderException && e.kind == ProviderErrorKind.INVALID_KEY) return context.getString(R.string.vb_gif_bad_key)
        return errorText(context, e).lines().first()
    }

    fun openSettings() {
        val context = ime ?: return
        runCatching { context.startActivity(Intent(context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override suspend fun testKey(key: String): Result<Unit> = try {
        api.trending(key, 0, VoiceBoardSettings.DEFAULT_GIF_RATING)
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    // ---------------------------------------------------------------- inserting

    /** Sends the GIF as rich content where the app accepts it; otherwise copies the GIPHY link. */
    fun insert(gif: Gif) {
        val ime = ime ?: return
        val editorInfo = ime.currentInputEditorInfo ?: return
        if (!acceptsGif(editorInfo)) {
            val cm = ime.getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("GIF", gif.pageUrl))
            Toast.makeText(ime, R.string.vb_gif_link_copied, Toast.LENGTH_SHORT).show()
            return
        }
        insertJob?.cancel()
        insertJob = scope.launch {
            val file = try {
                download(ime, gif)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(ime, R.string.vb_gif_send_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val current = ime.currentInputEditorInfo ?: return@launch
            if (current.packageName != editorInfo.packageName || current.fieldId != editorInfo.fieldId) return@launch
            val uri = FileProvider.getUriForFile(ime, ime.packageName + PROVIDER_SUFFIX, file)
            if (Build.VERSION.SDK_INT < 25) // the grant flag only exists from 7.1 on
                ime.grantUriPermission(current.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val content = InputContentInfoCompat(uri, ClipDescription(gif.title, arrayOf(GIF_MIME)), gif.pageUrl.toUri())
            ime.inputLogic.mConnection.commitContent(content, current)
        }
    }

    private suspend fun download(context: Context, gif: Gif): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "gifs").apply { mkdirs() }
        // keep the cache small: GIFs only need to live until the app has read them
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > CACHE_MS }?.forEach { it.delete() }
        val file = File(dir, gif.id.filter { it.isLetterOrDigit() } + ".gif")
        if (file.length() > 0) return@withContext file
        Http.client.newCall(Request.Builder().url(gif.sendUrl).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val length = response.body.contentLength()
            if (length > MAX_GIF_BYTES) throw IOException("GIF too big")
            val tmp = File(dir, file.name + ".part")
            tmp.outputStream().use { out -> response.body.byteStream().use { it.copyTo(out) } }
            if (tmp.length() > MAX_GIF_BYTES) { tmp.delete(); throw IOException("GIF too big") }
            tmp.renameTo(file)
        }
        file
    }

    private fun imageLoader(context: Context): ImageLoader = loader ?: ImageLoader.Builder(context.applicationContext)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { Http.client }))
            if (Build.VERSION.SDK_INT >= 28) add(AnimatedImageDecoder.Factory()) else add(GifDecoder.Factory())
        }
        .diskCache {
            DiskCache.Builder()
                .directory(File(context.cacheDir, "gif_previews").toOkioPath())
                .maxSizeBytes(40L * 1024 * 1024)
                .build()
        }
        .build()
        .also { loader = it }

    companion object {
        const val KEY_ID = com.shivansh.voiceboard.settings.GIPHY_KEY_ID
        const val GIF_MIME = "image/gif"
        private const val TAB_TAG = "voiceboard_gif_tab"
        private const val SEARCH_TAG = "voiceboard_gif_search"
        private const val PROVIDER_SUFFIX = ".gifprovider"
        private const val MAX_QUERY = 50
        private const val MAX_GIF_BYTES = 8L * 1024 * 1024
        private const val CACHE_MS = 24L * 60 * 60 * 1000

        fun acceptsGif(editorInfo: EditorInfo): Boolean =
            EditorInfoCompat.getContentMimeTypes(editorInfo).any { ClipDescription.compareMimeTypes(GIF_MIME, it) }
    }
}
