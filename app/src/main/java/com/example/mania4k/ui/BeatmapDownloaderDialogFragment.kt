package com.example.mania4k.ui

import android.content.DialogInterface
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.example.mania4k.R
import com.example.mania4k.data.osudirect.OsuDirectBeatmapSet
import com.example.mania4k.data.osudirect.OsuDirectRepository
import com.example.mania4k.ui.widget.ShearedPillView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(UnstableApi::class)
class BeatmapDownloaderDialogFragment : DialogFragment() {

    companion object {
        const val TAG = "BeatmapDownloaderDialog"
    }

    private lateinit var repo: OsuDirectRepository
    private var previewExoPlayer: ExoPlayer? = null
    private var activePreviewSetId: Long = -1L

    private var currentSearchQuery = ""
    private var currentStatusParam = "1" // Default Ranked
    private var currentOffset = 0
    private var isLoading = false
    private var hasMorePages = true

    private val beatmapSets = mutableListOf<OsuDirectBeatmapSet>()
    private val downloadingProgressMap = mutableMapOf<Long, Int>()

    private var searchDebounceJob: Job? = null
    private lateinit var adapter: DirectBeatmapAdapter

    private lateinit var etSearch: EditText
    private lateinit var btnSearchClear: ImageView

    private lateinit var chipRanked: ShearedPillView
    private lateinit var chipApproved: ShearedPillView
    private lateinit var chipQualified: ShearedPillView
    private lateinit var chipLoved: ShearedPillView
    private lateinit var chipPending: ShearedPillView
    private lateinit var chipAll: ShearedPillView

    private lateinit var tvRanked: TextView
    private lateinit var tvApproved: TextView
    private lateinit var tvQualified: TextView
    private lateinit var tvLoved: TextView
    private lateinit var tvPending: TextView
    private lateinit var tvAll: TextView

    private lateinit var pbLoading: ProgressBar
    private lateinit var pbBottomLoading: ProgressBar
    private lateinit var tvStatusMessage: TextView
    private lateinit var rvBeatmaps: RecyclerView

    var onDismissListener: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_TITLE, com.google.android.material.R.style.Theme_MaterialComponents_DayNight_NoActionBar)
        repo = OsuDirectRepository(requireContext())
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            setBackgroundDrawableResource(android.R.color.transparent)
            WindowCompat.setDecorFitsSystemWindows(this, false)
            val controller = WindowCompat.getInsetsController(this, decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.dialog_beatmap_downloader, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        etSearch = view.findViewById(R.id.etDirectSearchQuery)
        btnSearchClear = view.findViewById(R.id.btnDirectSearchClear)

        chipRanked = view.findViewById(R.id.chipStatusRanked)
        chipApproved = view.findViewById(R.id.chipStatusApproved)
        chipQualified = view.findViewById(R.id.chipStatusQualified)
        chipLoved = view.findViewById(R.id.chipStatusLoved)
        chipPending = view.findViewById(R.id.chipStatusPending)
        chipAll = view.findViewById(R.id.chipStatusAll)

        tvRanked = view.findViewById(R.id.tvChipRanked)
        tvApproved = view.findViewById(R.id.tvChipApproved)
        tvQualified = view.findViewById(R.id.tvChipQualified)
        tvLoved = view.findViewById(R.id.tvChipLoved)
        tvPending = view.findViewById(R.id.tvChipPending)
        tvAll = view.findViewById(R.id.tvChipAll)

        pbLoading = view.findViewById(R.id.pbDirectLoading)
        pbBottomLoading = view.findViewById(R.id.pbDirectBottomLoading)
        tvStatusMessage = view.findViewById(R.id.tvDirectStatusMessage)
        rvBeatmaps = view.findViewById(R.id.rvDirectBeatmaps)

        view.findViewById<View>(R.id.btnDirectClose)?.setOnClickListener {
            dismiss()
        }

        setupFilters()
        setupSearchInput()
        setupRecyclerView()

        loadSearchResults(resetOffset = true)
    }

    private fun setupFilters() {
        val colorRanked = Color.parseColor("#42A5F5")
        val colorApproved = Color.parseColor("#4CAF50")
        val colorQualified = Color.parseColor("#00BCD4")
        val colorLoved = Color.parseColor("#FF66AA")
        val colorPending = Color.parseColor("#FFB300")
        val colorAll = Color.parseColor("#2CE6FF")
        val colorMuted = Color.parseColor("#887B94")

        val updateChipUI = { activeStatus: String ->
            currentStatusParam = activeStatus
            tvRanked.setTextColor(if (activeStatus == "1") colorRanked else colorMuted)
            tvApproved.setTextColor(if (activeStatus == "2") colorApproved else colorMuted)
            tvQualified.setTextColor(if (activeStatus == "3") colorQualified else colorMuted)
            tvLoved.setTextColor(if (activeStatus == "4") colorLoved else colorMuted)
            tvPending.setTextColor(if (activeStatus == "0") colorPending else colorMuted)
            tvAll.setTextColor(if (activeStatus.isBlank()) colorAll else colorMuted)

            loadSearchResults(resetOffset = true)
        }

        chipRanked.setOnClickListener { updateChipUI("1") }
        chipApproved.setOnClickListener { updateChipUI("2") }
        chipQualified.setOnClickListener { updateChipUI("3") }
        chipLoved.setOnClickListener { updateChipUI("4") }
        chipPending.setOnClickListener { updateChipUI("0") }
        chipAll.setOnClickListener { updateChipUI("") }
    }

    private fun setupSearchInput() {
        btnSearchClear.setOnClickListener {
            etSearch.setText("")
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val text = s?.toString() ?: ""
                btnSearchClear.visibility = if (text.isNotEmpty()) View.VISIBLE else View.GONE

                searchDebounceJob?.cancel()
                searchDebounceJob = lifecycleScope.launch {
                    delay(400L)
                    currentSearchQuery = text.trim()
                    loadSearchResults(resetOffset = true)
                }
            }

            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun setupRecyclerView() {
        val gridLayoutManager = GridLayoutManager(requireContext(), 2)
        rvBeatmaps.layoutManager = gridLayoutManager

        adapter = DirectBeatmapAdapter()
        rvBeatmaps.adapter = adapter

        // Infinite Scrolling
        rvBeatmaps.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                if (dy > 0 && !isLoading && hasMorePages) {
                    val visibleCount = gridLayoutManager.childCount
                    val totalCount = gridLayoutManager.itemCount
                    val firstVisible = gridLayoutManager.findFirstVisibleItemPosition()

                    if (visibleCount + firstVisible >= totalCount - 4) {
                        loadSearchResults(resetOffset = false)
                    }
                }
            }
        })
    }

    private fun loadSearchResults(resetOffset: Boolean) {
        if (isLoading) return
        isLoading = true

        if (resetOffset) {
            currentOffset = 0
            hasMorePages = true
            beatmapSets.clear()
            adapter.notifyDataSetChanged()
            pbLoading.visibility = View.VISIBLE
            pbBottomLoading.visibility = View.GONE
            tvStatusMessage.visibility = View.GONE
        } else {
            pbBottomLoading.visibility = View.VISIBLE
        }

        lifecycleScope.launch(Dispatchers.IO) {
            val results = repo.search4KBeatmapSets(
                query = currentSearchQuery,
                statusParam = currentStatusParam,
                offset = currentOffset
            )

            withContext(Dispatchers.Main) {
                isLoading = false
                pbLoading.visibility = View.GONE
                pbBottomLoading.visibility = View.GONE

                if (results.isEmpty()) {
                    if (resetOffset) {
                        hasMorePages = false
                        tvStatusMessage.text = "No 4K beatmaps found"
                        tvStatusMessage.visibility = View.VISIBLE
                    }
                } else {
                    hasMorePages = results.size >= 10
                    currentOffset += results.size
                    beatmapSets.addAll(results)
                    adapter.notifyDataSetChanged()
                    tvStatusMessage.visibility = View.GONE
                }
            }
        }
    }

    private fun toggleAudioPreview(set: OsuDirectBeatmapSet) {
        if (activePreviewSetId == set.id) {
            stopAudioPreview()
            return
        }

        stopAudioPreview()
        activePreviewSetId = set.id
        adapter.notifyDataSetChanged()

        try {
            val player = ExoPlayer.Builder(requireContext()).build()
            previewExoPlayer = player

            val previewUrl = "https://b.ppy.sh/preview/${set.id}.mp3"
            player.setMediaItem(MediaItem.fromUri(Uri.parse(previewUrl)))
            player.prepare()
            player.playWhenReady = true
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) {
                        stopAudioPreview()
                    }
                }
            })
        } catch (e: Exception) {
            stopAudioPreview()
        }
    }

    private fun stopAudioPreview() {
        activePreviewSetId = -1L
        try {
            previewExoPlayer?.stop()
            previewExoPlayer?.release()
        } catch (_: Exception) {}
        previewExoPlayer = null
        adapter.notifyDataSetChanged()
    }

    private fun downloadBeatmapSet(set: OsuDirectBeatmapSet) {
        downloadingProgressMap[set.id] = 0
        adapter.notifyDataSetChanged()

        lifecycleScope.launch(Dispatchers.Main) {
            val success = repo.downloadAndExtractOsz(set) { pct ->
                lifecycleScope.launch(Dispatchers.Main) {
                    downloadingProgressMap[set.id] = pct
                    adapter.notifyDataSetChanged()
                }
            }

            downloadingProgressMap.remove(set.id)
            adapter.notifyDataSetChanged()
        }
    }

    override fun onDismiss(dialog: DialogInterface) {
        stopAudioPreview()
        onDismissListener?.invoke()
        super.onDismiss(dialog)
    }

    override fun onDestroyView() {
        stopAudioPreview()
        searchDebounceJob?.cancel()
        super.onDestroyView()
    }

    inner class DirectBeatmapAdapter : RecyclerView.Adapter<DirectBeatmapAdapter.ViewHolder>() {

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val ivCover: ImageView = view.findViewById(R.id.ivDirectCover)
            val tvStatusBadge: TextView = view.findViewById(R.id.tvDirectStatusBadge)
            val btnPreview: ImageView = view.findViewById(R.id.btnDirectAudioPreview)

            val tvTitle: TextView = view.findViewById(R.id.tvDirectTitle)
            val tvArtist: TextView = view.findViewById(R.id.tvDirectArtist)
            val tvMapper: TextView = view.findViewById(R.id.tvDirectMapper)
            val containerStarPills: LinearLayout = view.findViewById(R.id.containerDirectStarPills)
            val tvStatsRow: TextView = view.findViewById(R.id.tvDirectStatsRow)

            val tvInstalledBadge: TextView = view.findViewById(R.id.tvDirectInstalledBadge)
            val btnDownload: ShearedPillView = view.findViewById(R.id.btnDirectDownload)
            val containerDownloading: LinearLayout = view.findViewById(R.id.containerDirectDownloading)
            val tvDownloadPercent: TextView = view.findViewById(R.id.tvDirectDownloadPercent)
            val pbDownloadProgress: ProgressBar = view.findViewById(R.id.pbDirectDownloadProgress)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_direct_beatmap_set, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val set = beatmapSets[position]

            holder.tvTitle.text = set.title
            holder.tvArtist.text = set.artist
            holder.tvMapper.text = "mapped by ${set.creator}"

            // Status Badge
            val statusColor = when (set.status) {
                "RANKED" -> Color.parseColor("#42A5F5")
                "APPROVED" -> Color.parseColor("#4CAF50")
                "QUALIFIED" -> Color.parseColor("#00BCD4")
                "LOVED" -> Color.parseColor("#FF66AA")
                else -> Color.parseColor("#FFB300")
            }
            holder.tvStatusBadge.text = set.status
            holder.tvStatusBadge.setTextColor(statusColor)

            // Cover Image
            val coverUrl = "https://assets.ppy.sh/beatmaps/${set.id}/covers/card.jpg"
            holder.ivCover.load(coverUrl) {
                crossfade(true)
                placeholder(R.drawable.bg_song_select_card)
                error(R.drawable.bg_song_select_card)
            }

            // Preview Button (▶ / ■)
            if (activePreviewSetId == set.id) {
                holder.btnPreview.setImageResource(R.drawable.ic_stop)
            } else {
                holder.btnPreview.setImageResource(R.drawable.ic_play_arrow)
            }

            holder.btnPreview.setOnClickListener {
                toggleAudioPreview(set)
            }

            // 4K Difficulty Star Pills (Color coded)
            holder.containerStarPills.removeAllViews()
            set.mania4KStarRatings.take(4).forEach { sr ->
                val pillView = LayoutInflater.from(holder.itemView.context).inflate(R.layout.item_direct_star_pill, holder.containerStarPills, false)
                val tvSr = pillView.findViewById<TextView>(R.id.tvStarRatingText)

                val pillColor = when {
                    sr < 2.7f -> Color.parseColor("#4CAF50") // Green
                    sr < 4.0f -> Color.parseColor("#42A5F5") // Blue
                    sr < 5.3f -> Color.parseColor("#FF9800") // Orange
                    else -> Color.parseColor("#AB47BC")       // Purple
                }

                tvSr.text = String.format(Locale.US, "4K %.1f★", sr)
                tvSr.setTextColor(pillColor)
                holder.containerStarPills.addView(pillView)
            }

            // Compact Stats Row
            val playsStr = formatCount(set.plays)
            val favesStr = formatCount(set.favourites)
            val min = set.lengthSec / 60
            val sec = set.lengthSec % 60
            val lenStr = String.format(Locale.US, "%d:%02d", min, sec)
            val bpmStr = if (set.bpm > 0) String.format(Locale.US, "%.0f", set.bpm) else "120"
            holder.tvStatsRow.text = "▶ $playsStr  •  ♥ $favesStr  •  ⏱ $lenStr  •  ♩ $bpmStr BPM"

            // Download & Installed State
            val isDownloaded = repo.isDownloaded(set.id)
            val currentProgress = downloadingProgressMap[set.id]

            if (isDownloaded) {
                holder.tvInstalledBadge.visibility = View.VISIBLE
                holder.btnDownload.visibility = View.GONE
                holder.containerDownloading.visibility = View.GONE
            } else if (currentProgress != null) {
                holder.tvInstalledBadge.visibility = View.GONE
                holder.btnDownload.visibility = View.GONE
                holder.containerDownloading.visibility = View.VISIBLE

                if (currentProgress < 0) {
                    holder.tvDownloadPercent.text = "Downloading..."
                    holder.pbDownloadProgress.isIndeterminate = true
                } else {
                    holder.tvDownloadPercent.text = "$currentProgress%"
                    holder.pbDownloadProgress.isIndeterminate = false
                    holder.pbDownloadProgress.progress = currentProgress
                }
            } else {
                holder.tvInstalledBadge.visibility = View.GONE
                holder.btnDownload.visibility = View.VISIBLE
                holder.containerDownloading.visibility = View.GONE

                holder.btnDownload.fillColor = Color.parseColor("#FF66AA")
                holder.btnDownload.strokeColor = Color.parseColor("#FF66AA")

                holder.btnDownload.setOnClickListener {
                    downloadBeatmapSet(set)
                }
            }
        }

        override fun getItemCount(): Int = beatmapSets.size

        private fun formatCount(count: Long): String {
            return when {
                count >= 1_000_000 -> String.format(Locale.US, "%.1fm", count / 1_000_000.0)
                count >= 10_000 -> String.format(Locale.US, "%.0fk", count / 1000.0)
                count >= 1_000 -> String.format(Locale.US, "%.1fk", count / 1000.0)
                else -> count.toString()
            }
        }
    }
}
