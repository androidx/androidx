/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.pdf.viewer.fragment.thumbnail

import android.annotation.SuppressLint
import android.os.RemoteException
import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.pdf.PdfDocument
import androidx.pdf.viewer.fragment.PdfDocumentViewModel.Companion.isHandledRemoteException
import androidx.pdf.viewer.fragment.R
import androidx.recyclerview.widget.RecyclerView
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Binds the pages of a [PdfDocument] to the vertical thumbnail sidebar.
 *
 * @param thumbnailSize the maximum size, in pixels, at which page bitmaps are rendered.
 * @param coroutineScope the scope that owns all rendering jobs.
 * @param renderDispatcher the dispatcher used to render page bitmaps.
 * @param onThumbnailClicked invoked with the zero-based page index when a thumbnail is clicked.
 */
internal class ThumbnailAdapter(
    private val thumbnailSize: Size,
    private val coroutineScope: CoroutineScope,
    private val renderDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onThumbnailClicked: (Int) -> Unit,
) : RecyclerView.Adapter<ThumbnailAdapter.ThumbnailViewHolder>() {

    // Bounds the number of page renders in flight at once.
    private val renderSemaphore = Semaphore(MAX_CONCURRENT_RENDERS)

    /**
     * The document being previewed, or `null` if no document is loaded. Setting a new document
     * resets the selection and rebinds every item.
     */
    internal var pdfDocument: PdfDocument? = null
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field === value) return
            field = value
            selectedPageIndex = 0
            notifyDataSetChanged()
        }

    // Currently selected page
    internal var selectedPageIndex: Int = 0
        private set

    /**
     * Moves the selection highlight to [pageIndex]. No-op if the page is already selected or the
     * index is out of bounds.
     */
    internal fun updateSelectedPage(pageIndex: Int) {
        if (pageIndex == selectedPageIndex || pageIndex !in 0 until itemCount) return
        val previousSelected = selectedPageIndex
        selectedPageIndex = pageIndex
        notifyItemChangedIfValid(previousSelected)
        notifyItemChangedIfValid(selectedPageIndex)
    }

    private fun notifyItemChangedIfValid(position: Int) {
        if (position in 0 until itemCount) {
            notifyItemChanged(position, PAYLOAD_SELECTED_PAGE_CHANGED)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ThumbnailViewHolder {
        val view =
            LayoutInflater.from(parent.context).inflate(R.layout.pdf_thumbnail_item, parent, false)
        return ThumbnailViewHolder(view)
    }

    override fun getItemCount(): Int = pdfDocument?.pageCount ?: 0

    override fun onBindViewHolder(holder: ThumbnailViewHolder, position: Int) {
        holder.bind(position)
    }

    override fun onBindViewHolder(
        holder: ThumbnailViewHolder,
        position: Int,
        payloads: MutableList<Any>,
    ) {
        if (payloads.contains(PAYLOAD_SELECTED_PAGE_CHANGED)) {
            holder.updateSelectionState(position)
        } else {
            onBindViewHolder(holder, position)
        }
    }

    override fun onViewRecycled(holder: ThumbnailViewHolder) {
        super.onViewRecycled(holder)
        holder.recycle()
    }

    internal inner class ThumbnailViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val container: View = itemView.findViewById(R.id.thumbnail_container)
        private val imageView: ImageView = itemView.findViewById(R.id.thumbnail_image)
        private val pageNumberView: TextView = itemView.findViewById(R.id.thumbnail_page_number)
        private val imageBorder: View = itemView.findViewById(R.id.thumbnail_image_border)
        private var currentJob: Job? = null
        private var pageIndex: Int = RecyclerView.NO_POSITION

        init {
            container.setOnClickListener {
                val clickedIndex = pageIndex
                if (clickedIndex == RecyclerView.NO_POSITION) return@setOnClickListener
                updateSelectedPage(clickedIndex)
                onThumbnailClicked(clickedIndex)
            }
        }

        internal fun bind(pageIndex: Int) {
            this.pageIndex = pageIndex
            setupPageLabels()
            updateSelectionState(pageIndex)
            loadThumbnailBitmap()
        }

        /** Cancels pending work and releases the bitmap so recycled holders retain no memory. */
        internal fun recycle() {
            cancelPendingJob()
            // Clearing with a null drawable genuinely drops the bitmap; setImageBitmap(null) would
            // leave an empty BitmapDrawable attached to the view.
            imageView.setImageDrawable(null)
            pageIndex = RecyclerView.NO_POSITION
        }

        private fun setupPageLabels() {
            val pageLabel = (pageIndex + 1).toString()
            pageNumberView.text = pageLabel
            container.contentDescription =
                container.context.getString(androidx.pdf.R.string.desc_page, pageIndex + 1)
        }

        internal fun updateSelectionState(pageIndex: Int = this.pageIndex) {
            this.pageIndex = pageIndex
            val isSelected = (pageIndex == selectedPageIndex)
            imageBorder.visibility = if (isSelected) View.VISIBLE else View.GONE
            // Expose the selection to accessibility services
            container.isSelected = isSelected
        }

        private fun loadThumbnailBitmap() {
            cancelPendingJob()
            imageView.setImageDrawable(null)

            val doc = pdfDocument ?: return

            val loadingIndex = pageIndex
            if (loadingIndex == RecyclerView.NO_POSITION) return

            currentJob = coroutineScope.launch {
                try {
                    val bitmap = renderSemaphore.withPermit {
                        withContext(renderDispatcher) {
                            val pageInfo = doc.getPageInfo(loadingIndex)
                            val renderSize =
                                fitWithinBounds(pageInfo.width, pageInfo.height, thumbnailSize)
                            doc.getPageBitmapSource(loadingIndex).use { source ->
                                source.getBitmap(renderSize)
                            }
                        }
                    }
                    if (doc === pdfDocument && loadingIndex == pageIndex) {
                        imageView.setImageBitmap(bitmap)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RemoteException) {
                    if (!e.isHandledRemoteException) throw e
                } catch (_: IllegalStateException) {
                    // Leave thumbnail blank if page rendering fails.
                }
            }
        }

        private fun cancelPendingJob() {
            currentJob?.cancel()
            currentJob = null
        }
    }

    private companion object {
        /** Pdf Renderer concurrent calls limit */
        const val MAX_CONCURRENT_RENDERS = 4

        val PAYLOAD_SELECTED_PAGE_CHANGED = Any()

        fun fitWithinBounds(pageWidth: Int, pageHeight: Int, bounds: Size): Size {
            if (pageWidth <= 0 || pageHeight <= 0) return bounds
            val scale =
                min(bounds.width.toFloat() / pageWidth, bounds.height.toFloat() / pageHeight)
            return Size(
                (pageWidth * scale).roundToInt().coerceAtLeast(1),
                (pageHeight * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }
}
