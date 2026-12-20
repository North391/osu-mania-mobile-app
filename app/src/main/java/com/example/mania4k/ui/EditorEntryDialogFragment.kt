package com.example.mania4k.ui

import android.content.Intent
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
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.example.mania4k.BeatmapLibraryScanner
import com.example.mania4k.Mania4KChart
import com.example.mania4k.ManiaMusicSummary
import com.example.mania4k.ManiaTimingTimeline
import com.example.mania4k.R
import com.example.mania4k.editor.OsuFileSerializer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

class EditorEntryDialogFragment : DialogFragment() {

    companion object {
        const val TAG = "EditorEntryDialogFragment"
    }

    private var selectedAudioUri: Uri? = null
    private var selectedBgUri: Uri? = null

    private var allCharts = mutableListOf<Mania4KChart>()
    private var filteredCharts = mutableListOf<Mania4KChart>()
    private lateinit var adapter: EditorBeatmapAdapter

    private lateinit var tabExisting: View
    private lateinit var tabCreate: View
    private lateinit var dotTabExisting: View
    private lateinit var tvTabExistingText: TextView
    private lateinit var tvTabCreateText: TextView
    private lateinit var tvBeatmapCountBadge: TextView

    private lateinit var panelExisting: View
    private lateinit var panelCreate: ScrollView

    private lateinit var tvAudioName: TextView
    private lateinit var tvBgName: TextView
    private lateinit var etTitle: EditText
    private lateinit var etArtist: EditText
    private lateinit var etCreator: EditText
    private lateinit var etVersion: EditText
    private lateinit var etBpm: EditText

    private val pickAudioLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedAudioUri = uri
            tvAudioName.text = uri.lastPathSegment ?: "Audio file selected"
        }
    }

    private val pickBgLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedBgUri = uri
            tvBgName.text = uri.lastPathSegment ?: "Background selected"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_TITLE, com.google.android.material.R.style.Theme_MaterialComponents_DayNight_NoActionBar)
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { window ->
            window.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.dialog_editor_entry, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val root = view.findViewById<View>(R.id.dialogEditorEntryRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(
                bars.left + 24,
                bars.top + 20,
                bars.right + 24,
                bars.bottom + 16
            )
            insets
        }

        tabExisting = view.findViewById(R.id.tabEditExisting)
        tabCreate = view.findViewById(R.id.tabCreateNew)
        dotTabExisting = view.findViewById(R.id.dotTabExisting)
        tvTabExistingText = view.findViewById(R.id.tvTabExistingText)
        tvTabCreateText = view.findViewById(R.id.tvTabCreateText)
        tvBeatmapCountBadge = view.findViewById(R.id.tvBeatmapCountBadge)

        panelExisting = view.findViewById(R.id.panelEditExisting)
        panelCreate = view.findViewById(R.id.panelCreateNew)

        tvAudioName = view.findViewById(R.id.tvPickedAudioName)
        tvBgName = view.findViewById(R.id.tvPickedBgName)

        etTitle = view.findViewById(R.id.etNewTitle)
        etArtist = view.findViewById(R.id.etNewArtist)
        etCreator = view.findViewById(R.id.etNewCreator)
        etVersion = view.findViewById(R.id.etNewVersion)
        etBpm = view.findViewById(R.id.etNewBpm)

        view.findViewById<View>(R.id.btnEntryClose).setOnClickListener { dismiss() }

        setupTabs()
        setupSearch(view)
        setupCreateForm(view)
        setupRecyclerView(view)

        loadLocalCharts()
    }

    private fun setupTabs() {
        val cyan = Color.parseColor("#2CE6FF")
        val slate = Color.parseColor("#94A3B8")

        val selectExisting = {
            tabExisting.setBackgroundResource(R.drawable.bg_tab_active_cyan)
            dotTabExisting.visibility = View.VISIBLE
            tvTabExistingText.setTextColor(cyan)

            tabCreate.background = null
            tvTabCreateText.setTextColor(slate)
        }

        val selectCreate = {
            tabCreate.setBackgroundResource(R.drawable.bg_tab_active_cyan)
            tvTabCreateText.setTextColor(cyan)

            tabExisting.background = null
            dotTabExisting.visibility = View.GONE
            tvTabExistingText.setTextColor(slate)
        }

        selectExisting()

        tabExisting.setOnClickListener {
            panelExisting.visibility = View.VISIBLE
            panelCreate.visibility = View.GONE
            selectExisting()
        }

        tabCreate.setOnClickListener {
            panelExisting.visibility = View.GONE
            panelCreate.visibility = View.VISIBLE
            selectCreate()
        }
    }

    private fun setupSearch(view: View) {
        val etSearch = view.findViewById<EditText>(R.id.etEditSearchQuery)
        val btnClear = view.findViewById<ImageView>(R.id.btnSearchClear)

        btnClear.setOnClickListener {
            etSearch.text.clear()
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString()?.trim()?.lowercase() ?: ""
                btnClear.visibility = if (q.isNotEmpty()) View.VISIBLE else View.GONE

                filteredCharts.clear()
                if (q.isBlank()) {
                    filteredCharts.addAll(allCharts)
                } else {
                    filteredCharts.addAll(allCharts.filter {
                        it.title.lowercase().contains(q) ||
                        it.artist.lowercase().contains(q) ||
                        it.creator.lowercase().contains(q) ||
                        it.version.lowercase().contains(q)
                    })
                }
                tvBeatmapCountBadge.text = "${filteredCharts.size} Beatmaps Found"
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun setupCreateForm(view: View) {
        view.findViewById<View>(R.id.btnPickAudio).setOnClickListener {
            pickAudioLauncher.launch(arrayOf("audio/*"))
        }

        view.findViewById<View>(R.id.btnPickBg).setOnClickListener {
            pickBgLauncher.launch(arrayOf("image/*"))
        }

        view.findViewById<View>(R.id.btnCreateNewChart).setOnClickListener {
            createNewBeatmapAndOpen()
        }
    }

    private fun setupRecyclerView(view: View) {
        val rv = view.findViewById<RecyclerView>(R.id.rvEditBeatmaps)
        rv.layoutManager = LinearLayoutManager(requireContext())
        adapter = EditorBeatmapAdapter()
        rv.adapter = adapter
    }

    private fun loadLocalCharts() {
        lifecycleScope.launch(Dispatchers.IO) {
            val scanned = BeatmapLibraryScanner.getLoadedCharts()
                ?: BeatmapLibraryScanner.scanSaved4KCharts(requireContext())
            withContext(Dispatchers.Main) {
                allCharts.clear()
                allCharts.addAll(scanned)
                filteredCharts.clear()
                filteredCharts.addAll(scanned)
                tvBeatmapCountBadge.text = "${filteredCharts.size} Beatmaps Found"
                adapter.notifyDataSetChanged()
            }
        }
    }

    private fun createNewBeatmapAndOpen() {
        val audioUri = selectedAudioUri
        if (audioUri == null) {
            Toast.makeText(requireContext(), "Please select an audio file first!", Toast.LENGTH_SHORT).show()
            return
        }

        val title = etTitle.text.toString().trim().ifEmpty { "New Song" }
        val artist = etArtist.text.toString().trim().ifEmpty { "Unknown Artist" }
        val creator = etCreator.text.toString().trim().ifEmpty { "Mapper" }
        val version = etVersion.text.toString().trim().ifEmpty { "4K Normal" }
        val bpm = etBpm.text.toString().toDoubleOrNull() ?: 120.0

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val sanitizeName = { str: String -> str.replace(Regex("[^a-zA-Z0-9._ -]"), "_").trim() }
                val folderName = "${UUID.randomUUID()} ${sanitizeName(artist)} - ${sanitizeName(title)}"
                val songsRoot = File(requireContext().filesDir, "beatmaps")
                val targetDir = File(songsRoot, folderName)

                if (!targetDir.exists()) {
                    targetDir.mkdirs()
                }

                // Copy Audio File
                val audioFile = File(targetDir, "audio.mp3")
                requireContext().contentResolver.openInputStream(audioUri)?.use { input ->
                    FileOutputStream(audioFile).use { output ->
                        input.copyTo(output)
                    }
                }

                // Copy Background File (Optional)
                var bgFilename: String? = null
                val bgUri = selectedBgUri
                if (bgUri != null) {
                    val bgFile = File(targetDir, "bg.jpg")
                    requireContext().contentResolver.openInputStream(bgUri)?.use { input ->
                        FileOutputStream(bgFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    bgFilename = "bg.jpg"
                }

                // Write initial template .osu file (v14)
                val osuFile = File(targetDir, "${sanitizeName(artist)} - ${sanitizeName(title)} (${sanitizeName(version)}).osu")
                OsuFileSerializer.serializeOsuFile(
                    osuFile = osuFile,
                    audioFilename = "audio.mp3",
                    bgFilename = bgFilename,
                    title = title,
                    artist = artist,
                    creator = creator,
                    version = version,
                    bpm = bpm,
                    offsetMs = 0L,
                    overallDifficulty = 5.0f,
                    hpDrainRate = 5.0f,
                    notes = emptyList()
                )

                BeatmapLibraryScanner.scanSaved4KCharts(requireContext(), forceRefresh = true)

                withContext(Dispatchers.Main) {
                    dismiss()
                    openEditor(osuFile.absolutePath)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun openEditor(osuFilePath: String) {
        val intent = Intent(requireContext(), BeatmapEditorActivity::class.java).apply {
            putExtra("EXTRA_OSU_FILE_PATH", osuFilePath)
        }
        startActivity(intent)
    }

    private fun cloneDifficulty(chart: Mania4KChart) {
        val newVersion = "${chart.version} [Copy]"
        val folder = chart.folder
        val sanitizeName = { str: String -> str.replace(Regex("[^a-zA-Z0-9._ -]"), "_").trim() }
        val newOsuFile = File(folder, "${sanitizeName(chart.artist)} - ${sanitizeName(chart.title)} (${sanitizeName(newVersion)}).osu")

        val audioFilename = chart.audioFile?.name ?: "audio.mp3"
        val bgFilename = chart.backgroundFile?.name

        val success = OsuFileSerializer.serializeOsuFile(
            osuFile = newOsuFile,
            audioFilename = audioFilename,
            bgFilename = bgFilename,
            title = chart.title,
            artist = chart.artist,
            creator = chart.creator,
            version = newVersion,
            bpm = 120.0,
            offsetMs = 0L,
            overallDifficulty = chart.overallDifficulty,
            hpDrainRate = chart.hpDrainRate,
            notes = chart.notes
        )

        if (success) {
            BeatmapLibraryScanner.scanSaved4KCharts(requireContext(), forceRefresh = true)
            dismiss()
            openEditor(newOsuFile.absolutePath)
        }
    }

    private fun formatMs(ms: Long): String {
        val totalSec = (ms / 1000L).toInt()
        val min = totalSec / 60
        val sec = totalSec % 60
        return String.format(Locale.US, "%02d:%02d", min, sec)
    }

    inner class EditorBeatmapAdapter : RecyclerView.Adapter<EditorBeatmapAdapter.ViewHolder>() {

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val ivCover: ImageView = view.findViewById(R.id.ivItemEditCover)
            val tvTitle: TextView = view.findViewById(R.id.tvItemEditTitle)
            val tvSubText: TextView = view.findViewById(R.id.tvItemEditSubText)
            val tvBadgeKey: TextView = view.findViewById(R.id.tvBadgeKey)
            val tvBadgeBpm: TextView = view.findViewById(R.id.tvBadgeBpm)
            val tvBadgeLength: TextView = view.findViewById(R.id.tvBadgeLength)
            val tvBadgeNotes: TextView = view.findViewById(R.id.tvBadgeNotes)
            val btnClone: View = view.findViewById(R.id.btnItemCloneDiff)
            val btnEdit: View = view.findViewById(R.id.btnItemEditChart)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_editor_beatmap, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val chart = filteredCharts[position]
            val cleanVersion = chart.version.trim().removeSurrounding("[", "]")

            val rawPoints = ManiaTimingTimeline.parseRawTimingPointsFromOsuFile(chart.osuFile)
            val primaryBpm = ManiaMusicSummary.extractPrimaryBpm(rawPoints)
            val bpmInt = if (primaryBpm > 0) primaryBpm.toInt() else 120

            holder.tvTitle.text = "${chart.title} [$cleanVersion]"
            holder.tvSubText.text = "${chart.artist} • mapped by ${chart.creator}"
            holder.tvBadgeKey.text = "4K"
            holder.tvBadgeBpm.text = "$bpmInt BPM"
            holder.tvBadgeLength.text = formatMs(chart.lengthMs)
            holder.tvBadgeNotes.text = "${chart.notes.size} Notes"

            val bg = chart.backgroundFile
            if (bg != null && bg.exists()) {
                holder.ivCover.load(bg) {
                    crossfade(true)
                    placeholder(R.drawable.bg_item_card)
                    error(R.drawable.bg_item_card)
                }
            } else {
                holder.ivCover.setImageResource(R.drawable.bg_item_card)
            }

            holder.btnEdit.setOnClickListener {
                dismiss()
                openEditor(chart.osuFilePath)
            }

            holder.btnClone.setOnClickListener {
                cloneDifficulty(chart)
            }
        }

        override fun getItemCount(): Int = filteredCharts.size
    }
}
