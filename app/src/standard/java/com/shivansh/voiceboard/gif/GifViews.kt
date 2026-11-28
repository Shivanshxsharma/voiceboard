// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.gif

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import coil3.ImageLoader
import coil3.load
import coil3.request.crossfade
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings

private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

private fun tinted(context: Context, icon: Int, color: Int) =
    ContextCompat.getDrawable(context, icon)?.mutate()?.apply { setTint(color) }

/**
 * Takes the place of the emoji grid: a search pill, the GIF grid (2 columns, loads more as you scroll),
 * and the "Powered by GIPHY" mark GIPHY's terms ask for.
 */
@SuppressLint("ViewConstructor")
class GifPanel(context: Context, private val controller: GiphyGifs, private val loader: ImageLoader) : LinearLayout(context) {
    private val colors = Settings.getValues().mColors
    private val textColor = colors.get(ColorType.EMOJI_CATEGORY_SELECTED)
    private val dimColor = colors.get(ColorType.EMOJI_CATEGORY)
    private val items = mutableListOf<Gif>()
    private var nextOffset: Int? = null
    private var loading = false
    private var query: String? = null

    private val searchPill = TextView(context).apply {
        setTextColor(dimColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = context.dp(8)
        setCompoundDrawablesRelativeWithIntrinsicBounds(tinted(context, R.drawable.vb_ic_search, dimColor), null, null, null)
        setPadding(context.dp(12), 0, context.dp(12), 0)
        background = GradientDrawable().apply { cornerRadius = context.dp(18).toFloat(); setStroke(context.dp(1), dimColor) }
        contentDescription = context.getString(R.string.vb_gif_search)
        setOnClickListener { controller.beginSearch() }
    }
    private val poweredBy = TextView(context).apply {
        text = context.getString(R.string.vb_gif_powered_by)
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        setPadding(context.dp(8), 0, context.dp(4), 0)
    }
    private val grid = RecyclerView(context).apply {
        layoutManager = StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL)
        adapter = GifAdapter()
        clipToPadding = false
        setPadding(context.dp(4), 0, context.dp(4), context.dp(4))
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as StaggeredGridLayoutManager
                val last = lm.findLastVisibleItemPositions(null).maxOrNull() ?: return
                if (last >= items.size - 6) loadMore()
            }
        })
    }
    private val status = TextView(context).apply {
        setTextColor(dimColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        setPadding(context.dp(24), 0, context.dp(24), 0)
    }
    private val action = Button(context).apply { visibility = GONE; isAllCaps = false }
    private val progress = ProgressBar(context).apply { isIndeterminate = true; indeterminateTintList = ColorStateList.valueOf(textColor) }

    init {
        orientation = VERTICAL
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(8), context.dp(4), context.dp(8), context.dp(4))
            addView(searchPill, LayoutParams(0, context.dp(34), 1f))
            addView(poweredBy, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, context.dp(34)))
        }
        addView(header, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val body = FrameLayout(context)
        body.addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val center = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            addView(progress, LayoutParams(context.dp(32), context.dp(32)))
            addView(status, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(action, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(8) })
        }
        body.addView(center, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(body, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** Shows trending GIFs ([newQuery] null) or search results, starting from the top. */
    fun show(newQuery: String?) {
        query = newQuery
        searchPill.text = newQuery ?: context.getString(R.string.vb_gif_search)
        searchPill.setTextColor(if (newQuery == null) dimColor else textColor)
        items.clear()
        grid.adapter?.notifyDataSetChanged()
        nextOffset = 0
        loading = false
        loadMore()
    }

    private fun loadMore() {
        val offset = nextOffset ?: return
        if (loading) return
        loading = true
        if (items.isEmpty()) showStatus(null, loadingSpinner = true)
        val requested = query
        controller.loadPage(requested, offset) { result ->
            if (requested != query) return@loadPage // a newer search replaced this one
            loading = false
            result.onSuccess { page ->
                val start = items.size
                items += page.gifs
                nextOffset = page.nextOffset
                grid.adapter?.notifyItemRangeInserted(start, page.gifs.size)
                if (items.isEmpty()) showStatus(context.getString(R.string.vb_gif_none)) else showStatus(null)
            }.onFailure { e ->
                nextOffset = if (items.isEmpty()) null else offset
                if (items.isEmpty()) {
                    if (e is NoGiphyKeyException) showStatus(context.getString(R.string.vb_gif_no_key), context.getString(R.string.vb_gif_add_key)) {
                        controller.openSettings()
                    } else showStatus(controller.errorText(e), context.getString(R.string.vb_gif_retry)) { show(query) }
                }
            }
        }
    }

    private fun showStatus(text: String?, actionText: String? = null, loadingSpinner: Boolean = false, onAction: (() -> Unit)? = null) {
        progress.visibility = if (loadingSpinner) VISIBLE else GONE
        status.visibility = if (text != null) VISIBLE else GONE
        status.text = text
        action.visibility = if (actionText != null) VISIBLE else GONE
        action.text = actionText
        action.setOnClickListener { onAction?.invoke() }
    }

    private inner class GifAdapter : RecyclerView.Adapter<GifAdapter.Holder>() {
        inner class Holder(val image: ImageView) : RecyclerView.ViewHolder(image)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val placeholder = colors.get(ColorType.STRIP_BACKGROUND)
            val image = ImageView(parent.context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply { cornerRadius = context.dp(8).toFloat(); setColor(placeholder) }
                clipToOutline = true
            }
            return Holder(image)
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val gif = items[position]
            val columnWidth = (grid.width - grid.paddingLeft - grid.paddingRight) / 2 - context.dp(4)
            val height = if (columnWidth > 0) columnWidth * gif.previewHeight / gif.previewWidth.coerceAtLeast(1) else context.dp(100)
            holder.image.layoutParams = StaggeredGridLayoutManager.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
                .apply { setMargins(context.dp(2), context.dp(2), context.dp(2), context.dp(2)) }
            holder.image.contentDescription = gif.title
            holder.image.load(gif.previewUrl, loader) { crossfade(true) }
            holder.image.setOnClickListener { controller.insert(gif) }
        }
    }
}

/** Replaces the suggestion strip while typing a GIF search: `[←] [🔍 query|] [✕] [search]`. */
@SuppressLint("ViewConstructor")
class GifSearchBar(context: Context, private val controller: GiphyGifs) : LinearLayout(context) {
    private val colors = Settings.getValues().mColors
    private val iconColor = colors.get(ColorType.TOOL_BAR_KEY)
    private val textColor = colors.get(ColorType.SUGGESTED_WORD)
    private val queryView = TextView(context).apply {
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.START
        gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = context.dp(8)
        setCompoundDrawablesRelativeWithIntrinsicBounds(tinted(context, R.drawable.vb_ic_search, iconColor), null, null, null)
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        visibility = GONE
        addView(button(R.drawable.vb_ic_back, R.string.vb_gif_search_cancel) { controller.endSearch(submit = false) }, LayoutParams(context.dp(44), ViewGroup.LayoutParams.MATCH_PARENT))
        addView(queryView, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        addView(button(R.drawable.vb_ic_close, R.string.vb_gif_search_clear) { controller.clearQuery() }, LayoutParams(context.dp(44), ViewGroup.LayoutParams.MATCH_PARENT))
        addView(button(R.drawable.vb_ic_search, R.string.vb_gif_search) { controller.endSearch(submit = true) }, LayoutParams(context.dp(44), ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun setQuery(query: String) {
        // a caret so it's clear the keys type here, not into the app
        queryView.text = if (query.isEmpty()) context.getString(R.string.vb_gif_search_hint) else "$query|"
        queryView.alpha = if (query.isEmpty()) 0.6f else 1f
    }

    private fun button(icon: Int, description: Int, onClick: () -> Unit) = ImageButton(context).apply {
        setImageDrawable(tinted(context, icon, iconColor))
        background = null
        contentDescription = context.getString(description)
        setOnClickListener { onClick() }
    }
}

/** The "GIF" tab at the end of the emoji category strip. */
@SuppressLint("ViewConstructor")
class GifTab(context: Context, onClick: () -> Unit) : TextView(context) {
    private val colors = Settings.getValues().mColors

    init {
        text = context.getString(R.string.vb_gif_tab)
        typeface = Typeface.DEFAULT_BOLD
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        gravity = Gravity.CENTER
        colors.setBackground(this, ColorType.STRIP_BACKGROUND)
        setSelectedTab(false)
        contentDescription = context.getString(R.string.vb_gif_tab_description)
        setOnClickListener { onClick() }
    }

    fun setSelectedTab(selected: Boolean) {
        setTextColor(colors.get(if (selected) ColorType.EMOJI_CATEGORY_SELECTED else ColorType.EMOJI_CATEGORY))
    }
}

internal fun View.removeFromParent() { (parent as? ViewGroup)?.removeView(this) }
