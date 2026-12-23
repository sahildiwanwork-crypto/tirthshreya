package com.tirthshreya.marriage

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2

class GalleryViewerDialog(
    context: Context,
    initialPhotos: List<PhotoItem>,
    private val startIndex: Int,
    private val totalCountOverride: Int = initialPhotos.size,
    private val onNeedMore: ((currentCount: Int, callback: (List<PhotoItem>, Int) -> Unit) -> Unit)? = null
) : Dialog(context, R.style.Theme_TirthShreya_GalleryViewer) {

    private val photos = initialPhotos.toMutableList()
    private var totalCount = maxOf(totalCountOverride, photos.size)
    private var isLoadingMore = false
    private var noMoreData = false

    private lateinit var viewerRoot: FrameLayout
    private lateinit var viewPager: ViewPager2
    private lateinit var adapter: GalleryAdapter
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var tvCounter: TextView
    private lateinit var tvAlbum: TextView
    private lateinit var tvFileName: TextView

    private val rotations = mutableMapOf<Int, Float>()
    private var chromeVisible = true
    private var currentIndex = startIndex.coerceIn(0, (photos.size - 1).coerceAtLeast(0))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_gallery_viewer)

        window?.apply {
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        viewerRoot = findViewById(R.id.viewerRoot)
        viewPager = findViewById(R.id.viewPager)
        topBar = findViewById(R.id.topBar)
        bottomBar = findViewById(R.id.bottomBar)
        tvCounter = findViewById(R.id.tvCounter)
        tvAlbum = findViewById(R.id.tvAlbum)
        tvFileName = findViewById(R.id.tvFileName)

        ViewCompat.setOnApplyWindowInsetsListener(viewerRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val padH = (12 * context.resources.displayMetrics.density).toInt()
            val padV = (10 * context.resources.displayMetrics.density).toInt()
            topBar.setPadding(padH, bars.top + padV, padH, padV)
            bottomBar.setPadding(padH + 4, padV + 2, padH + 4, bars.bottom + padV + 6)
            insets
        }

        findViewById<ImageButton>(R.id.btnClose).setOnClickListener { dismiss() }

        findViewById<ImageButton>(R.id.btnRotate).setOnClickListener {
            val next = ((rotations[currentIndex] ?: 0f) + 90f) % 360f
            rotations[currentIndex] = next
            val rv = viewPager.getChildAt(0) as? RecyclerView
            val holder = rv?.findViewHolderForAdapterPosition(currentIndex) as? PageHolder
            holder?.imageView?.setExtraRotation(next)
        }

        findViewById<LinearLayout>(R.id.btnSave).setOnClickListener {
            val item = photos.getOrNull(currentIndex) ?: return@setOnClickListener
            MediaSaver.saveToGallery(context, item.downloadUrl, item.fileName, item.previewUrl)
        }

        findViewById<LinearLayout>(R.id.btnShare).setOnClickListener {
            val item = photos.getOrNull(currentIndex) ?: return@setOnClickListener
            MediaSaver.sharePhoto(context, item)
        }

        adapter = GalleryAdapter()
        viewPager.adapter = adapter
        viewPager.offscreenPageLimit = 2
        viewPager.setCurrentItem(currentIndex, false)
        viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                currentIndex = position
                updateHeader(position)
                prefetchNeighbors(position)
                maybeLoadMore(position)
            }
        })

        updateHeader(currentIndex)
        prefetchNeighbors(currentIndex)
        maybeLoadMore(currentIndex)
    }

    private fun maybeLoadMore(position: Int) {
        val loader = onNeedMore ?: return
        if (isLoadingMore || noMoreData) return
        if (photos.size >= totalCount && totalCount > 0) return
        if (position < photos.size - 20) return

        isLoadingMore = true
        loader(photos.size) { newItems, serverTotal ->
            isLoadingMore = false
            if (serverTotal > 0) totalCount = maxOf(serverTotal, photos.size)
            if (newItems.isEmpty()) {
                noMoreData = true
                updateHeader(currentIndex)
                return@loader
            }
            val startInsert = photos.size
            photos.addAll(newItems)
            adapter.notifyItemRangeInserted(startInsert, newItems.size)
            if (photos.size >= totalCount) noMoreData = true
            updateHeader(currentIndex)
        }
    }

    private fun updateHeader(position: Int) {
        val item = photos.getOrNull(position) ?: return
        val displayTotal = maxOf(totalCount, photos.size)
        tvCounter.text = "${position + 1} / $displayTotal"
        tvFileName.text = item.fileName
        if (item.albumName.isNotBlank()) {
            tvAlbum.visibility = View.VISIBLE
            tvAlbum.text = item.albumName
        } else {
            tvAlbum.visibility = View.GONE
        }
    }

    private fun prefetchNeighbors(position: Int) {
        listOf(position + 1, position - 1, position + 2).forEach { idx ->
            photos.getOrNull(idx)?.let {
                ImageLoader.prefetch(context, it.previewUrl, ImageLoader.MAX_DIM_FULL)
            }
        }
    }

    private fun toggleChrome() {
        chromeVisible = !chromeVisible
        val targetAlpha = if (chromeVisible) 1f else 0f
        topBar.animate().alpha(targetAlpha).setDuration(180L).withEndAction {
            if (!chromeVisible) topBar.visibility = View.GONE
        }.start()
        bottomBar.animate().alpha(targetAlpha).setDuration(180L).withEndAction {
            if (!chromeVisible) bottomBar.visibility = View.GONE
        }.start()
        if (chromeVisible) {
            topBar.visibility = View.VISIBLE
            bottomBar.visibility = View.VISIBLE
        }
    }

    private fun updateDismissBackdrop(progress: Float) {
        val alpha = ((1f - progress * 0.75f) * 255).toInt().coerceIn(0, 255)
        viewerRoot.setBackgroundColor(Color.argb(alpha, 5, 6, 10))
        if (chromeVisible) {
            topBar.alpha = 1f - progress
            bottomBar.alpha = 1f - progress
        }
    }

    private inner class PageHolder(view: View) : RecyclerView.ViewHolder(view) {
        val imageView: ZoomableImageView = view.findViewById(R.id.zoomImageView)
        val spinner: ProgressBar = view.findViewById(R.id.pageSpinner)
        val errorView: TextView = view.findViewById(R.id.pageError)
    }

    private inner class GalleryAdapter : RecyclerView.Adapter<PageHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_gallery_page, parent, false)
            return PageHolder(view)
        }

        override fun getItemCount(): Int = photos.size

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            val item = photos[position]
            val rot = rotations[position] ?: 0f
            holder.imageView.tag = item.previewUrl
            holder.imageView.setExtraRotation(rot)
            holder.imageView.resetZoomAndPosition()
            holder.errorView.visibility = View.GONE

            holder.imageView.onSingleTapListener = { toggleChrome() }
            holder.imageView.onDismissDragListener = { _, progress ->
                updateDismissBackdrop(progress)
            }
            holder.imageView.onDismissReleaseListener = { shouldDismiss ->
                if (shouldDismiss) {
                    dismiss()
                } else {
                    updateDismissBackdrop(0f)
                }
            }

            fun loadImage() {
                val cachedFull = ImageLoader.getCachedBitmap(item.previewUrl, ImageLoader.MAX_DIM_FULL)
                if (cachedFull != null && !cachedFull.isRecycled) {
                    holder.spinner.visibility = View.GONE
                    holder.errorView.visibility = View.GONE
                    holder.imageView.setImageBitmap(cachedFull)
                    holder.imageView.setExtraRotation(rotations[position] ?: 0f)
                    return
                }

                // Instant preview from cached thumbnail while full w1600 loads
                val cachedThumb = ImageLoader.getCachedBitmap(item.thumbUrl, ImageLoader.MAX_DIM_THUMB)
                if (cachedThumb != null && !cachedThumb.isRecycled) {
                    holder.imageView.setImageBitmap(cachedThumb)
                    holder.imageView.setExtraRotation(rotations[position] ?: 0f)
                } else {
                    holder.imageView.setImageDrawable(null)
                }

                holder.spinner.visibility = View.VISIBLE
                holder.errorView.visibility = View.GONE

                ImageLoader.load(context, item.previewUrl, ImageLoader.MAX_DIM_FULL) { bitmap ->
                    if (holder.imageView.tag != item.previewUrl) return@load
                    holder.spinner.visibility = View.GONE
                    if (bitmap != null && !bitmap.isRecycled) {
                        holder.imageView.setImageBitmap(bitmap)
                        holder.imageView.setExtraRotation(rotations[position] ?: 0f)
                    } else if (cachedThumb == null) {
                        holder.errorView.visibility = View.VISIBLE
                    }
                }
            }

            holder.errorView.setOnClickListener { loadImage() }
            loadImage()
        }
    }
}
