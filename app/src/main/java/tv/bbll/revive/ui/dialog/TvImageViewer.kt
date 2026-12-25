package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.load.model.LazyHeaders
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.bbll.revive.util.ImageUrlUtils
import java.io.File

/**
 * Shared fullscreen TV image viewer supporting multi-image gallery switching,
 * 5-step zoom/pan for normal images, and lossless [BitmapRegionDecoder] tiled scrolling
 * for ultra-tall infographics.
 */
object TvImageViewer {

    private const val MAX_FULL_IMAGE_PX = 3072

    fun show(
        context: Context,
        scope: CoroutineScope,
        pictures: List<String>,
        startIndex: Int = 0,
        userAgent: String
    ) {
        if (pictures.isEmpty()) return
        val dlg = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.parseColor("#F2000000")))

        val dm = context.resources.displayMetrics
        val dp = dm.density
        val zoomLevels = floatArrayOf(1.0f, 1.75f, 2.5f, 3.5f, 5.0f)
        val longWidthRatios = floatArrayOf(0.62f, 0.82f, 1.0f)
        var zoomIdx = 0
        var longWidthIdx = 0
        var picIdx = startIndex.coerceIn(0, pictures.lastIndex)
        var panX = 0f
        var panY = 0f
        var loadedDimText = ""
        var isLongImageMode = false
        var imageLoadJob: Job? = null
        var tileAdapter: LongImageTileAdapter? = null

        fun biliGlideUrl(rawUrl: String): Any = GlideUrl(
            ImageUrlUtils.normalizeHttps(rawUrl),
            LazyHeaders.Builder()
                .addHeader("Referer", "https://www.bilibili.com")
                .addHeader("User-Agent", userAgent)
                .build()
        )

        fun stripBiliResizeSuffix(rawUrl: String): String {
            val norm = ImageUrlUtils.normalizeHttps(rawUrl)
            return if (norm.contains("hdslb.com") && norm.contains("@")) {
                norm.substringBefore("@")
            } else {
                norm
            }
        }

        val iv = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val longImageRv = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            isFocusable = false
            isFocusableInTouchMode = false
            itemAnimator = null
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                (dm.widthPixels * longWidthRatios[longWidthIdx]).toInt(),
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER_HORIZONTAL
            )
        }

        val hud = TextView(context).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding((18f * dp).toInt(), (8f * dp).toInt(), (18f * dp).toInt(), (8f * dp).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#AA000000"))
                cornerRadius = 20f * dp
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = (24f * dp).toInt() }
        }

        fun updateHud() {
            val idxPart = if (pictures.size > 1) "${picIdx + 1}/${pictures.size}  ·  " else ""
            val dimPart = if (loadedDimText.isNotEmpty()) "$loadedDimText  ·  " else ""
            val navPart = if (pictures.size > 1) "左右切图  ·  " else ""
            if (isLongImageMode) {
                val pct = (longWidthRatios[longWidthIdx] * 100).toInt()
                hud.text = "${idxPart}${dimPart}宽${pct}%  ·  上下滚动  ·  中键调宽  ·  ${navPart}返回关闭"
            } else {
                val scale = zoomLevels[zoomIdx]
                hud.text = if (scale > 1.0f) {
                    "${idxPart}${dimPart}${scale}x  ·  方向键平移  ·  中键继续放大/还原  ·  返回关闭"
                } else {
                    "${idxPart}${dimPart}1.0x  ·  中键/上键放大  ·  ${navPart}返回关闭"
                }
            }
        }

        fun applyLongImageWidth() {
            val targetW = (dm.widthPixels * longWidthRatios[longWidthIdx]).toInt()
            val lp = longImageRv.layoutParams as FrameLayout.LayoutParams
            lp.width = targetW
            longImageRv.layoutParams = lp
            tileAdapter?.updateTargetWidth(targetW)
            updateHud()
        }

        fun applyTransform() {
            val scale = zoomLevels[zoomIdx]
            if (scale <= 1.0f) {
                panX = 0f
                panY = 0f
            } else {
                val maxX = (iv.width * (scale - 1f) * 0.5f).coerceAtLeast(0f)
                val maxY = (iv.height * (scale - 1f) * 0.5f).coerceAtLeast(0f)
                panX = panX.coerceIn(-maxX, maxX)
                panY = panY.coerceIn(-maxY, maxY)
            }
            iv.animate()
                .scaleX(scale)
                .scaleY(scale)
                .translationX(panX)
                .translationY(panY)
                .setDuration(140L)
                .start()
            updateHud()
        }

        fun releaseTiles() {
            tileAdapter?.release()
            tileAdapter = null
            longImageRv.adapter = null
        }

        fun loadWithSingleImageView(source: Any) {
            isLongImageMode = false
            releaseTiles()
            longImageRv.visibility = View.GONE
            iv.visibility = View.VISIBLE
            Glide.with(context)
                .load(source)
                .apply(
                    RequestOptions()
                        .override(MAX_FULL_IMAGE_PX, MAX_FULL_IMAGE_PX)
                        .centerInside()
                        .format(DecodeFormat.PREFER_ARGB_8888)
                        .diskCacheStrategy(DiskCacheStrategy.DATA)
                )
                .listener(object : RequestListener<Drawable> {
                    override fun onLoadFailed(
                        e: GlideException?,
                        model: Any?,
                        target: Target<Drawable>,
                        isFirstResource: Boolean
                    ): Boolean {
                        loadedDimText = "加载失败"
                        updateHud()
                        return false
                    }

                    override fun onResourceReady(
                        resource: Drawable,
                        model: Any,
                        target: Target<Drawable>?,
                        dataSource: DataSource,
                        isFirstResource: Boolean
                    ): Boolean {
                        val w = resource.intrinsicWidth
                        val h = resource.intrinsicHeight
                        loadedDimText = if (w > 0 && h > 0) "${w}×${h}" else ""
                        updateHud()
                        return false
                    }
                })
                .into(iv)
        }

        fun loadCurrentPic() {
            imageLoadJob?.cancel()
            releaseTiles()
            isLongImageMode = false
            zoomIdx = 0
            longWidthIdx = 0
            panX = 0f
            panY = 0f
            loadedDimText = "加载原图中..."
            iv.visibility = View.VISIBLE
            longImageRv.visibility = View.GONE
            iv.setImageDrawable(null)
            iv.scaleX = 1f
            iv.scaleY = 1f
            iv.translationX = 0f
            iv.translationY = 0f
            updateHud()

            val originalUrl = stripBiliResizeSuffix(pictures[picIdx])
            val glideUrl = biliGlideUrl(originalUrl)
            imageLoadJob = scope.launch {
                val downloadedFile: File? = withContext(Dispatchers.IO) {
                    runCatching {
                        Glide.with(context.applicationContext)
                            .downloadOnly()
                            .load(glideUrl)
                            .submit()
                            .get()
                    }.getOrNull()
                }
                if (!dlg.isShowing) return@launch
                if (downloadedFile == null || !downloadedFile.exists()) {
                    loadWithSingleImageView(glideUrl)
                    return@launch
                }

                val bounds = withContext(Dispatchers.IO) {
                    BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                        BitmapFactory.decodeFile(downloadedFile.absolutePath, this)
                    }
                }
                val origW = bounds.outWidth
                val origH = bounds.outHeight

                if (origW > 0 && origH > MAX_FULL_IMAGE_PX && origH > origW) {
                    val decoder = withContext(Dispatchers.IO) {
                        runCatching {
                            @Suppress("DEPRECATION")
                            BitmapRegionDecoder.newInstance(downloadedFile.absolutePath, false)
                        }.getOrNull()
                    }
                    if (!dlg.isShowing) {
                        runCatching { decoder?.recycle() }
                        return@launch
                    }
                    if (decoder != null) {
                        var sampleSize = 1
                        while (origW / (sampleSize * 2) >= 1920) {
                            sampleSize *= 2
                        }
                        val targetW = (dm.widthPixels * longWidthRatios[longWidthIdx]).toInt()
                        val adapter = LongImageTileAdapter(
                            decoder = decoder,
                            origWidth = origW,
                            origHeight = origH,
                            sampleSize = sampleSize,
                            initialTargetWidth = targetW,
                            scope = scope
                        )
                        tileAdapter = adapter
                        isLongImageMode = true
                        loadedDimText = "${origW}×${origH} (长图原图)"
                        iv.visibility = View.GONE
                        longImageRv.visibility = View.VISIBLE
                        val lp = longImageRv.layoutParams as FrameLayout.LayoutParams
                        lp.width = targetW
                        longImageRv.layoutParams = lp
                        longImageRv.adapter = adapter
                        longImageRv.scrollToPosition(0)
                        updateHud()
                        return@launch
                    }
                }

                loadWithSingleImageView(downloadedFile)
            }
        }

        val container = FrameLayout(context).apply {
            isFocusable = true
            isClickable = true
            setOnClickListener {
                if (isLongImageMode) {
                    longWidthIdx = (longWidthIdx + 1) % longWidthRatios.size
                    applyLongImageWidth()
                } else {
                    zoomIdx = (zoomIdx + 1) % zoomLevels.size
                    applyTransform()
                }
            }
            setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                if (isLongImageMode) {
                    val scrollStep = (260f * dp).toInt()
                    when (keyCode) {
                        KeyEvent.KEYCODE_BACK -> { dlg.dismiss(); true }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            longWidthIdx = (longWidthIdx + 1) % longWidthRatios.size
                            applyLongImageWidth()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            longImageRv.smoothScrollBy(0, -scrollStep)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            longImageRv.smoothScrollBy(0, scrollStep)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            if (pictures.size > 1) {
                                picIdx = (picIdx - 1 + pictures.size) % pictures.size
                                loadCurrentPic()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (pictures.size > 1) {
                                picIdx = (picIdx + 1) % pictures.size
                                loadCurrentPic()
                            }
                            true
                        }
                        else -> false
                    }
                } else {
                    val scale = zoomLevels[zoomIdx]
                    val panStep = 140f * dp
                    when (keyCode) {
                        KeyEvent.KEYCODE_BACK -> { dlg.dismiss(); true }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            zoomIdx = (zoomIdx + 1) % zoomLevels.size
                            applyTransform()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (scale > 1.0f) panY += panStep else zoomIdx = (zoomIdx + 1).coerceAtMost(zoomLevels.lastIndex)
                            applyTransform()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (scale > 1.0f) panY -= panStep else if (zoomIdx > 0) zoomIdx--
                            applyTransform()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            if (scale > 1.0f) {
                                panX += panStep
                                applyTransform()
                            } else if (pictures.size > 1) {
                                picIdx = (picIdx - 1 + pictures.size) % pictures.size
                                loadCurrentPic()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (scale > 1.0f) {
                                panX -= panStep
                                applyTransform()
                            } else if (pictures.size > 1) {
                                picIdx = (picIdx + 1) % pictures.size
                                loadCurrentPic()
                            }
                            true
                        }
                        else -> false
                    }
                }
            }
        }

        dlg.setOnDismissListener {
            imageLoadJob?.cancel()
            releaseTiles()
        }

        container.addView(iv)
        container.addView(longImageRv)
        container.addView(hud)
        dlg.setContentView(container)
        dlg.show()
        loadCurrentPic()
        container.requestFocus()
    }

    private class LongImageTileAdapter(
        private val decoder: BitmapRegionDecoder,
        private val origWidth: Int,
        private val origHeight: Int,
        private val sampleSize: Int,
        initialTargetWidth: Int,
        private val scope: CoroutineScope
    ) : RecyclerView.Adapter<LongImageTileAdapter.TileVH>() {

        private val tileHeight = 1536
        private val tileCount = ((origHeight + tileHeight - 1) / tileHeight).coerceAtLeast(1)
        private val cache = LruCache<Int, Bitmap>(5)
        private val decodeLock = Any()
        @Volatile
        private var released = false
        private var targetWidth = initialTargetWidth

        class TileVH(val imageView: ImageView) : RecyclerView.ViewHolder(imageView) {
            var bindJob: Job? = null
            var boundTileIndex: Int = -1
        }

        fun updateTargetWidth(newWidth: Int) {
            targetWidth = newWidth
            notifyDataSetChanged()
        }

        fun release() {
            released = true
            cache.evictAll()
            synchronized(decodeLock) {
                runCatching { decoder.recycle() }
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TileVH {
            val iv = ImageView(parent.context).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                )
            }
            return TileVH(iv)
        }

        override fun onBindViewHolder(holder: TileVH, position: Int) {
            holder.bindJob?.cancel()
            holder.boundTileIndex = position

            val top = position * tileHeight
            val bottom = ((position + 1) * tileHeight).coerceAtMost(origHeight)
            val sliceH = (bottom - top).coerceAtLeast(1)
            val viewH = (targetWidth.toLong() * sliceH / origWidth.coerceAtLeast(1)).toInt().coerceAtLeast(1)
            val lp = holder.imageView.layoutParams
            if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != viewH) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = viewH
                holder.imageView.layoutParams = lp
            }

            val cached = cache.get(position)
            if (cached != null && !cached.isRecycled) {
                holder.imageView.setImageBitmap(cached)
                return
            }
            holder.imageView.setImageDrawable(null)

            holder.bindJob = scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    if (released) return@withContext null
                    synchronized(decodeLock) {
                        if (released || decoder.isRecycled) return@synchronized null
                        runCatching {
                            val opts = BitmapFactory.Options().apply {
                                inSampleSize = sampleSize
                                inPreferredConfig = Bitmap.Config.ARGB_8888
                            }
                            decoder.decodeRegion(Rect(0, top, origWidth, bottom), opts)
                        }.getOrNull()
                    }
                }
                if (bmp != null && !released) {
                    cache.put(position, bmp)
                    if (holder.boundTileIndex == position) {
                        holder.imageView.setImageBitmap(bmp)
                    }
                }
            }
        }

        override fun onViewRecycled(holder: TileVH) {
            holder.bindJob?.cancel()
            holder.bindJob = null
            holder.boundTileIndex = -1
            holder.imageView.setImageDrawable(null)
            super.onViewRecycled(holder)
        }

        override fun getItemCount(): Int = tileCount
    }
}
