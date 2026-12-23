package com.tirthshreya.marriage

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

class NativeGalleryActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_EVENT_ID = "extra_event_id"
        const val EXTRA_INITIAL_ALBUM = "extra_initial_album"
    }

    private lateinit var recyclerView: RecyclerView
    private lateinit var folderChipsContainer: LinearLayout
    private lateinit var tvGalleryTitle: TextView
    private lateinit var tvGalleryCount: TextView
    private lateinit var centerSpinner: ProgressBar
    private lateinit var errorContainer: LinearLayout
    private lateinit var loadingMorePill: TextView
    private lateinit var btnScrollTop: ImageButton

    private lateinit var adapter: PhotoGridAdapter
    private val photos = mutableListOf<PhotoItem>()
    private var availableAlbums = listOf<String>()

    private var eventId = PhotoApiClient.DEFAULT_EVENT_ID
    private var activeAlbum = "ALL"
    private var totalServerPhotos = 0
    private var isLoading = false
    private var reachedEnd = false
    private var viewerDialog: GalleryViewerDialog? = null
    private var requestToken = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_native_gallery)

        ImageLoader.init(this)

        eventId = intent.getStringExtra(EXTRA_EVENT_ID)?.takeIf { it.isNotBlank() }
            ?: PhotoApiClient.DEFAULT_EVENT_ID
        activeAlbum = intent.getStringExtra(EXTRA_INITIAL_ALBUM)?.takeIf { it.isNotBlank() }
            ?: "ALL"

        val root = findViewById<View>(R.id.galleryRoot)
        recyclerView = findViewById(R.id.photoRecyclerView)
        folderChipsContainer = findViewById(R.id.folderChipsContainer)
        tvGalleryTitle = findViewById(R.id.tvGalleryTitle)
        tvGalleryCount = findViewById(R.id.tvGalleryCount)
        centerSpinner = findViewById(R.id.centerSpinner)
        errorContainer = findViewById(R.id.errorContainer)
        loadingMorePill = findViewById(R.id.loadingMorePill)
        btnScrollTop = findViewById(R.id.btnScrollTop)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.btnRetryLoad).setOnClickListener { loadAlbum(activeAlbum) }
        btnScrollTop.setOnClickListener { recyclerView.smoothScrollToPosition(0) }

        // 2-column grid with uncropped fitCenter photo frames + footer Save button on every card
        val gridLayoutManager = GridLayoutManager(this, 2)
        recyclerView.layoutManager = gridLayoutManager
        recyclerView.setHasFixedSize(false)
        recyclerView.setItemViewCacheSize(20)
        adapter = PhotoGridAdapter()
        recyclerView.adapter = adapter

        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(rv, dx, dy)
                val firstVisible = gridLayoutManager.findFirstVisibleItemPosition()
                val lastVisible = gridLayoutManager.findLastVisibleItemPosition()
                btnScrollTop.visibility = if (firstVisible > 10) View.VISIBLE else View.GONE

                // Auto-load next batch seamlessly well before reaching the bottom
                if (!isLoading && !reachedEnd && lastVisible >= photos.size - 24) {
                    loadNextPage()
                }
            }
        })

        loadAlbum(activeAlbum)
    }

    private fun loadAlbum(album: String) {
        activeAlbum = album
        requestToken++
        val myToken = requestToken

        photos.clear()
        adapter.notifyDataSetChanged()
        totalServerPhotos = 0
        reachedEnd = false
        isLoading = false
        errorContainer.visibility = View.GONE
        loadingMorePill.visibility = View.GONE
        btnScrollTop.visibility = View.GONE

        tvGalleryTitle.text = if (album == "ALL") "All Wedding Photos" else album.replace("  ", " ")
        tvGalleryCount.text = "Loading photos…"
        rebuildFolderChips()

        // Show cached first page immediately while fetching fresh server data
        val cached = PhotoApiClient.getCachedFirstPage(this, eventId, album)
        if (cached != null && cached.photos.isNotEmpty()) {
            if (availableAlbums.isEmpty() && cached.albums.isNotEmpty()) {
                availableAlbums = cached.albums
                rebuildFolderChips()
            }
            photos.addAll(cached.photos)
            totalServerPhotos = cached.total
            adapter.notifyDataSetChanged()
            centerSpinner.visibility = View.GONE
            updateCountText()
        } else {
            centerSpinner.visibility = View.VISIBLE
        }

        isLoading = true
        PhotoApiClient.fetchPhotosPage(
            context = this,
            eventId = eventId,
            album = album,
            offset = 0,
            limit = PhotoApiClient.PAGE_LIMIT
        ) { result ->
            if (myToken != requestToken) return@fetchPhotosPage
            isLoading = false
            centerSpinner.visibility = View.GONE

            if (result == null) {
                if (photos.isEmpty()) {
                    errorContainer.visibility = View.VISIBLE
                    tvGalleryCount.text = "Failed to load"
                }
                return@fetchPhotosPage
            }

            if (result.albums.isNotEmpty()) {
                availableAlbums = result.albums
                rebuildFolderChips()
            }

            photos.clear()
            photos.addAll(result.photos)
            totalServerPhotos = result.total
            reachedEnd = photos.size >= totalServerPhotos || result.photos.isEmpty()
            adapter.notifyDataSetChanged()
            recyclerView.scrollToPosition(0)
            updateCountText()
        }
    }

    private fun loadNextPage(viewerCallback: ((List<PhotoItem>, Int) -> Unit)? = null) {
        if (isLoading || reachedEnd) {
            viewerCallback?.invoke(emptyList(), totalServerPhotos)
            return
        }
        val myToken = requestToken
        val offset = photos.size
        isLoading = true
        if (viewerCallback == null) {
            loadingMorePill.visibility = View.VISIBLE
        }

        PhotoApiClient.fetchPhotosPage(
            context = this,
            eventId = eventId,
            album = activeAlbum,
            offset = offset,
            limit = PhotoApiClient.PAGE_LIMIT
        ) { result ->
            if (myToken != requestToken) {
                viewerCallback?.invoke(emptyList(), totalServerPhotos)
                return@fetchPhotosPage
            }
            isLoading = false
            loadingMorePill.visibility = View.GONE

            if (result == null) {
                viewerCallback?.invoke(emptyList(), totalServerPhotos)
                return@fetchPhotosPage
            }

            totalServerPhotos = maxOf(result.total, totalServerPhotos)
            if (result.photos.isEmpty()) {
                reachedEnd = true
                updateCountText()
                viewerCallback?.invoke(emptyList(), totalServerPhotos)
                return@fetchPhotosPage
            }

            val startInsert = photos.size
            photos.addAll(result.photos)
            adapter.notifyItemRangeInserted(startInsert, result.photos.size)
            if (photos.size >= totalServerPhotos) {
                reachedEnd = true
            }
            updateCountText()
            viewerCallback?.invoke(result.photos, totalServerPhotos)
        }
    }

    private fun updateCountText() {
        val total = maxOf(totalServerPhotos, photos.size)
        tvGalleryCount.text = if (photos.size < total) {
            "Showing ${photos.size} / $total photos • scroll to load all"
        } else {
            "All $total photos loaded"
        }
    }

    private fun rebuildFolderChips() {
        folderChipsContainer.removeAllViews()
        val density = resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padV = (7 * density).toInt()
        val marginEnd = (8 * density).toInt()

        val allChipItems = mutableListOf("ALL" to "All Folders")
        availableAlbums.forEach { albumName ->
            allChipItems.add(albumName to albumName.replace("  ", " "))
        }

        allChipItems.forEach { (rawValue, label) ->
            val chip = TextView(this).apply {
                text = label
                textSize = 12.5f
                setPadding(padH, padV, padH, padV)
                setTextColor(getColor(R.color.text_primary))
                val isSelected = rawValue == activeAlbum
                setBackgroundResource(if (isSelected) R.drawable.chip_active else R.drawable.chip_inactive)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    this.marginEnd = marginEnd
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (activeAlbum != rawValue) {
                        loadAlbum(rawValue)
                    }
                }
            }
            folderChipsContainer.addView(chip)
        }
    }

    private fun openViewerAt(position: Int) {
        if (photos.isEmpty()) return
        viewerDialog?.dismiss()
        val dlg = GalleryViewerDialog(
            context = this,
            initialPhotos = photos.toList(),
            startIndex = position,
            totalCountOverride = maxOf(totalServerPhotos, photos.size),
            onNeedMore = { _, callback ->
                loadNextPage(callback)
            }
        )
        viewerDialog = dlg
        dlg.show()
    }

    private inner class GridHolder(view: View) : RecyclerView.ViewHolder(view) {
        val thumbContainer: FrameLayout = view.findViewById(R.id.thumbContainer)
        val thumb: ImageView = view.findViewById(R.id.gridThumb)
        val spinner: ProgressBar = view.findViewById(R.id.thumbSpinner)
        val retryBtn: TextView = view.findViewById(R.id.thumbRetry)
        val albumTag: TextView = view.findViewById(R.id.gridAlbumTag)
        val btnSave: LinearLayout = view.findViewById(R.id.btnCardSave)
    }

    private inner class PhotoGridAdapter : RecyclerView.Adapter<GridHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GridHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_grid_photo, parent, false)
            return GridHolder(view)
        }

        override fun getItemCount(): Int = photos.size

        override fun onBindViewHolder(holder: GridHolder, position: Int) {
            val item = photos[position]
            holder.thumb.tag = item.thumbUrl
            holder.albumTag.text = if (item.albumName.isNotBlank()) {
                item.albumName.replace("  ", " ")
            } else {
                item.fileName
            }

            fun loadThumb(urlToTry: String, isFallback: Boolean) {
                val maxDim = if (isFallback) ImageLoader.MAX_DIM_FULL else ImageLoader.MAX_DIM_THUMB
                val cached = ImageLoader.getCachedBitmap(urlToTry, maxDim)
                if (cached != null && !cached.isRecycled) {
                    holder.spinner.visibility = View.GONE
                    holder.retryBtn.visibility = View.GONE
                    holder.thumb.setImageBitmap(cached)
                    return
                }

                holder.thumb.setImageDrawable(null)
                holder.spinner.visibility = View.VISIBLE
                holder.retryBtn.visibility = View.GONE

                ImageLoader.load(this@NativeGalleryActivity, urlToTry, maxDim) { bm ->
                    if (holder.thumb.tag != item.thumbUrl) return@load
                    if (bm != null && !bm.isRecycled) {
                        holder.spinner.visibility = View.GONE
                        holder.retryBtn.visibility = View.GONE
                        holder.thumb.setImageBitmap(bm)
                    } else if (!isFallback && item.previewUrl != urlToTry) {
                        // Automatically fall back from w400 to w1600
                        loadThumb(item.previewUrl, true)
                    } else {
                        holder.spinner.visibility = View.GONE
                        holder.retryBtn.visibility = View.VISIBLE
                    }
                }
            }

            loadThumb(item.thumbUrl, false)

            holder.retryBtn.setOnClickListener {
                loadThumb(item.previewUrl, true)
            }

            holder.thumbContainer.setOnClickListener {
                val adapterPos = holder.bindingAdapterPosition
                if (adapterPos != RecyclerView.NO_POSITION) {
                    openViewerAt(adapterPos)
                }
            }

            // Working footer Save button on every single photo card (with w1600 fallback!)
            holder.btnSave.setOnClickListener {
                MediaSaver.saveToGallery(
                    context = this@NativeGalleryActivity,
                    primaryUrl = item.downloadUrl,
                    rawFileName = item.fileName,
                    fallbackUrl = item.previewUrl
                )
            }
        }
    }

    override fun onDestroy() {
        viewerDialog?.dismiss()
        viewerDialog = null
        super.onDestroy()
    }
}
