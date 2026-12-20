package com.example.mania4k

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.Spannable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.net.Uri
import android.graphics.drawable.ColorDrawable
import android.widget.EditText
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.SeekBar
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.mania4k.ActiveBeatmapState
import com.example.mania4k.beatmap.BeatmapDeletionManager
import com.example.mania4k.beatmap.BeatmapSetGroup
import com.example.mania4k.beatmap.OszAutoImporter
import com.example.mania4k.beatmap.StorageAccessHelper
import com.example.mania4k.data.score.ManiaScoreHistoryEntity
import com.example.mania4k.data.score.ManiaScoreRepository
import com.example.mania4k.data.settings.ManiaGameSettings
import com.example.mania4k.ui.PlayerDetailsDrawerController
import com.example.mania4k.data.stats.ManiaUserStatsRepository
import com.example.mania4k.data.stats.PlayerLevelCalculator
import com.example.mania4k.ui.widget.CyanAudioEqualizerView
import com.example.mania4k.ui.ScoreListAdapter
import com.example.mania4k.ui.SongSetCascadeAdapter
import com.example.mania4k.ui.SongSelectOptionsDrawerController
import com.example.mania4k.ui.widget.ShearedPillView
import com.example.mania4k.ui.widget.TouchFxOverlayView
import com.example.mania4k.skin.Mania4KSkinManager
import java.io.File
import com.example.mania4k.data.mod.ManiaMod
import com.example.mania4k.data.mod.ManiaModManager
import com.example.mania4k.skin.Mania4KSkinRepository
import com.example.mania4k.ui.MainMenuActivity
import com.example.mania4k.ui.ModSelectorController
import java.util.Locale
import kotlin.math.abs

class SongSelectActivity : AppCompatActivity() {

    private lateinit var scoreRepo: ManiaScoreRepository
    private lateinit var audioController: RhythmAudioController
    private lateinit var scoreListAdapter: ScoreListAdapter
    private lateinit var songSetAdapter: SongSetCascadeAdapter
    private lateinit var optionsDrawerController: SongSelectOptionsDrawerController
    private lateinit var modSelectorController: ModSelectorController
    private lateinit var playerDetailsDrawerController: PlayerDetailsDrawerController
    private lateinit var userStatsRepo: ManiaUserStatsRepository

    private enum class SortMode {
        DATE_ADDED,
        NAME,
        LENGTH
    }

    private var currentSortMode: SortMode = SortMode.DATE_ADDED
    private var allCharts: List<Mania4KChart> = emptyList()
    private var allGroups: List<BeatmapSetGroup> = emptyList()
    private var selectedGroup: BeatmapSetGroup? = null
    private var selectedChart: Mania4KChart? = null

    private var exitAudioPlayer: MediaPlayer? = null
    private var isAutoScanning: Boolean = false
    private var isLaunchingGameplay: Boolean = false
    private var touchFxOverlayView: TouchFxOverlayView? = null
    private var previousSetPath: String? = null
    private var isInitialBind: Boolean = true

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        touchFxOverlayView?.handleTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    private val pickStageLeftLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        importCustomStageLeftUri(uri)
    }

    private val pickStageRightLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        importCustomStageRightUri(uri)
    }

    private val pickAvatarLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        playerDetailsDrawerController.onAvatarImagePicked(uri, this)
    }

    private val pickOskLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        importOskSkinFromUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        hideSystemBars()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_song_select)

        touchFxOverlayView = findViewById(R.id.touchFxOverlayView)

        scoreRepo = ManiaScoreRepository(this)
        audioController = RhythmAudioController(this)
        userStatsRepo = ManiaUserStatsRepository(this)

        bindFrame1Data()

        val eqView = findViewById<CyanAudioEqualizerView>(R.id.cyanAudioEqualizer)
        eqView?.onBassHit = { intensity ->
            pulsePlayButton(intensity)
        }
        scoreListAdapter = ScoreListAdapter().apply {
            onItemClick = { scoreEntry ->
                val chart = selectedChart
                if (chart != null) {
                    onScoreListItemClicked(scoreEntry, chart)
                }
            }
        }

        val drawerLayout = findViewById<DrawerLayout>(R.id.songSelectDrawerLayout)
        val drawerContainer = findViewById<View>(R.id.optionsDrawerContainer)

        optionsDrawerController = SongSelectOptionsDrawerController(
            context = this,
            drawerLayout = drawerLayout,
            drawerRoot = drawerContainer,
            onVolumeChanged = {
                audioController.applyVolumesFromSettings(this@SongSelectActivity)
            }
        )
        optionsDrawerController.attachSwipeOpener(findViewById(R.id.songSelectMainContent))

        optionsDrawerController.onRequestPickStageLeft = {
            pickStageLeftLauncher.launch(arrayOf("image/*"))
        }
        optionsDrawerController.onRequestPickStageRight = {
            pickStageRightLauncher.launch(arrayOf("image/*"))
        }
        optionsDrawerController.onRequestResetStageLeft = {
            ManiaGameSettings(this).saveCustomStageLeftPath(null)
            Mania4KSkinManager.refreshCustomStageBitmaps(this)
            optionsDrawerController.refreshState()
            Toast.makeText(this, "Stage Left reset to default / skin", Toast.LENGTH_SHORT).show()
        }
        optionsDrawerController.onRequestResetStageRight = {
            ManiaGameSettings(this).saveCustomStageRightPath(null)
            Mania4KSkinManager.refreshCustomStageBitmaps(this)
            optionsDrawerController.refreshState()
            Toast.makeText(this, "Stage Right reset to default / skin", Toast.LENGTH_SHORT).show()
        }

        optionsDrawerController.onRequestImportOsk = {
            pickOskLauncher.launch(arrayOf("*/*"))
        }

        playerDetailsDrawerController = PlayerDetailsDrawerController(
            scope = lifecycleScope,
            drawerLayout = drawerLayout,
            drawerRoot = findViewById(R.id.playerDetailsDrawerContainer),
            topWidgetRoot = findViewById(R.id.btnPlayerProfileWidget),
            statsRepo = userStatsRepo
        )
        playerDetailsDrawerController.onRequestPickAvatar = {
            pickAvatarLauncher.launch("image/*")
        }

        val btnPlay = findViewById<View>(R.id.btnPlaySelected)
        btnPlay.setOnClickListener {
            val chart = selectedChart ?: return@setOnClickListener
            launchGameplay(chart)
        }

        findViewById<RecyclerView>(R.id.rvScoreList).apply {
            layoutManager = LinearLayoutManager(this@SongSelectActivity)
            adapter = scoreListAdapter
        }

        songSetAdapter = SongSetCascadeAdapter(
            onDifficultySelected = { group, chart -> selectChart(group, chart) },
            onDeleteDifficulty = { chart -> confirmDeleteDifficulty(chart) },
            onDeleteEntireSet = { group -> confirmDeleteSet(group) }
        ).apply {
            onHeaderExpandedListener = { folderPath ->
                scrollToSelectedGroup(folderPath)
            }
        }

        findViewById<RecyclerView>(R.id.rvSongSets).apply {
            clipToPadding = false
            clipChildren = false
            layoutManager = LinearLayoutManager(this@SongSelectActivity)
            adapter = songSetAdapter
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    applyCarouselTransform(recyclerView)
                }
            })
            post { applyCarouselTransform(this) }
        }

        modSelectorController = ModSelectorController(
            overlayRoot = findViewById(R.id.modSelectorOverlay),
            onModsChanged = { activeMods ->
                updateModsButtonText(activeMods)
                val chart = selectedChart
                val primaryBpm = if (chart != null) {
                    val rawTimingPoints = ManiaTimingTimeline.parseRawTimingPointsFromOsuFile(chart.osuFile)
                    ManiaMusicSummary.extractPrimaryBpm(rawTimingPoints)
                } else 0.0
                modSelectorController.setChart(chart, primaryBpm)
            }
        )

        findViewById<View>(R.id.btnMods).setOnClickListener {
            modSelectorController.open()
        }

        updateModsButtonText(ManiaModManager.loadActiveMods(this))

        findViewById<View>(R.id.btnRandomSong).setOnClickListener {
            if (allGroups.isNotEmpty()) {
                val randomGroup = allGroups.random()
                val randomChart = randomGroup.charts.random()
                selectChart(randomGroup, randomChart)
                applyFilterAndSort()
                scrollToSelectedGroup(randomGroup.setFolderPath)
            }
        }

        val pillBack = findViewById<ShearedPillView>(R.id.btnBackToMenu)
        pillBack?.fillColor = Color.parseColor("#0F1629")
        pillBack?.strokeColor = Color.parseColor("#FF4D94")
        pillBack?.strokeWidthPx = 2f

        pillBack?.setOnClickListener {
            returnToMainMenu()
        }

        findViewById<View>(R.id.btnOpenOptions)?.setOnClickListener {
            optionsDrawerController.open()
        }

        findViewById<View>(R.id.ivTopBarAppLogo)?.setOnClickListener {
            optionsDrawerController.open()
        }

        val btnSort = findViewById<View>(R.id.btnSortMode)
        btnSort?.setOnClickListener { view ->
            showCustomSortDropdownPopup(view)
        }

        findViewById<EditText>(R.id.etSearchQuery).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilterAndSort()
            }

            override fun afterTextChanged(s: Editable?) = Unit
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (modSelectorController.isOpen()) {
                    modSelectorController.close()
                    return
                }
                if (playerDetailsDrawerController.isOpen()) {
                    playerDetailsDrawerController.close()
                    return
                }
                if (optionsDrawerController.isOpen()) {
                    optionsDrawerController.close()
                    return
                }
                returnToMainMenu()
            }
        })

        setupMusicScrubbing()
        registerDownloadsObserver()
        reloadLibrary()

        if (intent.getBooleanExtra("EXTRA_FROM_MAIN_MENU", false)) {
            val density = resources.displayMetrics.density

            val topHeaderBar = findViewById<View>(R.id.songSelectTopHeaderBar)
            val leftHeroPanel = findViewById<View>(R.id.songSelectLeftHeroPanel)
            val rvSongSets = findViewById<RecyclerView>(R.id.rvSongSets)
            val btnPlaySelected = findViewById<View>(R.id.btnPlaySelected)

            topHeaderBar?.alpha = 0f
            topHeaderBar?.translationY = -28f * density

            leftHeroPanel?.alpha = 0f
            leftHeroPanel?.translationX = -44f * density

            rvSongSets?.alpha = 0f
            rvSongSets?.translationX = 48f * density

            btnPlaySelected?.alpha = 0f
            btnPlaySelected?.translationX = 28f * density
            btnPlaySelected?.scaleX = 0.90f
            btnPlaySelected?.scaleY = 0.90f

            window.decorView.postDelayed({
                runEntranceAnimation()
            }, 16L)
        }
    }

    private fun showCustomSortDropdownPopup(anchorView: View) {
        val popupView = layoutInflater.inflate(R.layout.layout_sort_dropdown_popup, null)
        val popupWindow = PopupWindow(
            popupView,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            elevation = 16f * resources.displayMetrics.density
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }

        val tvSortText = findViewById<TextView>(R.id.tvSortModeText)

        val btnDate = popupView.findViewById<ShearedPillView>(R.id.btnSortDateAdded)
        val tvDate = popupView.findViewById<TextView>(R.id.tvSortDateAdded)

        val btnName = popupView.findViewById<ShearedPillView>(R.id.btnSortName)
        val tvName = popupView.findViewById<TextView>(R.id.tvSortName)

        val btnLength = popupView.findViewById<ShearedPillView>(R.id.btnSortLength)
        val tvLength = popupView.findViewById<TextView>(R.id.tvSortLength)

        btnDate?.shearXFactor = 0f
        btnName?.shearXFactor = 0f
        btnLength?.shearXFactor = 0f

        fun highlightOption(activeMode: SortMode) {
            val isDate = (activeMode == SortMode.DATE_ADDED)
            val isName = (activeMode == SortMode.NAME)
            val isLen = (activeMode == SortMode.LENGTH)

            btnDate?.fillColor = if (isDate) Color.parseColor("#18243C") else Color.parseColor("#121829")
            btnDate?.strokeColor = if (isDate) Color.parseColor("#2CE6FF") else Color.parseColor("#334155")
            btnDate?.strokeWidthPx = if (isDate) 2f else 1.2f
            tvDate?.setTextColor(if (isDate) Color.parseColor("#2CE6FF") else Color.parseColor("#9AA5C4"))

            btnName?.fillColor = if (isName) Color.parseColor("#18243C") else Color.parseColor("#121829")
            btnName?.strokeColor = if (isName) Color.parseColor("#2CE6FF") else Color.parseColor("#334155")
            btnName?.strokeWidthPx = if (isName) 2f else 1.2f
            tvName?.setTextColor(if (isName) Color.parseColor("#2CE6FF") else Color.parseColor("#9AA5C4"))

            btnLength?.fillColor = if (isLen) Color.parseColor("#18243C") else Color.parseColor("#121829")
            btnLength?.strokeColor = if (isLen) Color.parseColor("#2CE6FF") else Color.parseColor("#334155")
            btnLength?.strokeWidthPx = if (isLen) 2f else 1.2f
            tvLength?.setTextColor(if (isLen) Color.parseColor("#2CE6FF") else Color.parseColor("#9AA5C4"))
        }

        highlightOption(currentSortMode)

        btnDate?.setOnClickListener {
            currentSortMode = SortMode.DATE_ADDED
            tvSortText?.text = "SORT: DATE"
            applyFilterAndSort()
            popupWindow.dismiss()
        }

        btnName?.setOnClickListener {
            currentSortMode = SortMode.NAME
            tvSortText?.text = "SORT: NAME"
            applyFilterAndSort()
            popupWindow.dismiss()
        }

        btnLength?.setOnClickListener {
            currentSortMode = SortMode.LENGTH
            tvSortText?.text = "SORT: LENGTH"
            applyFilterAndSort()
            popupWindow.dismiss()
        }

        popupWindow.showAsDropDown(anchorView, 0, (6f * resources.displayMetrics.density).toInt())
    }

    private fun bindFrame1Data() {
        val chart: Mania4KChart? = ActiveBeatmapState.activeChart
        val bgBmp: Bitmap? = ActiveBeatmapState.cachedBackgroundBmp
        val coverBmp: Bitmap? = ActiveBeatmapState.cachedCoverBmp

        val ivBackdrop = findViewById<ImageView>(R.id.ivBackdrop)
        val bgDimOverlay = findViewById<View>(R.id.bgDimOverlay)
        val ivCover = findViewById<ImageView>(R.id.ivSelectedCover)

        ivBackdrop?.visibility = View.VISIBLE
        ivBackdrop?.alpha = 1.0f

        bgDimOverlay?.visibility = View.VISIBLE
        bgDimOverlay?.alpha = 1.0f

        if (bgBmp != null && !bgBmp.isRecycled) {
            ivBackdrop?.setImageBitmap(bgBmp)
            ivBackdrop?.scaleType = ImageView.ScaleType.CENTER_CROP
        } else {
            val bgPath = intent.getStringExtra("EXTRA_BG_PATH")
            if (!bgPath.isNullOrBlank() && File(bgPath).exists()) {
                val bmp = BitmapFactory.decodeFile(bgPath)
                if (bmp != null) {
                    ivBackdrop?.setImageBitmap(bmp)
                    ivBackdrop?.scaleType = ImageView.ScaleType.CENTER_CROP
                }
            }
        }

        if (chart != null) {
            findViewById<TextView>(R.id.tvSelectedTitle)?.text = chart.title
            findViewById<TextView>(R.id.tvSelectedArtist)?.text = chart.artist
            findViewById<TextView>(R.id.tvSelectedMapper)?.text = "(Mapped by ${chart.creator})"
            findViewById<TextView>(R.id.tvSongInfoLine1)?.text = "Length: ${formatTimeMs(chart.lengthMs)}   BPM: --"
            selectedChart = chart
        } else {
            val title = intent.getStringExtra("EXTRA_TITLE")
            val artist = intent.getStringExtra("EXTRA_ARTIST")
            val creator = intent.getStringExtra("EXTRA_CREATOR")
            val lengthMs = intent.getLongExtra("EXTRA_LENGTH_MS", 0L)

            if (!title.isNullOrBlank()) findViewById<TextView>(R.id.tvSelectedTitle)?.text = title
            if (!artist.isNullOrBlank()) findViewById<TextView>(R.id.tvSelectedArtist)?.text = artist
            if (!creator.isNullOrBlank()) findViewById<TextView>(R.id.tvSelectedMapper)?.text = "(Mapped by $creator)"
            if (lengthMs > 0L) findViewById<TextView>(R.id.tvSongInfoLine1)?.text = "Length: ${formatTimeMs(lengthMs)}   BPM: --"
        }

        if (coverBmp != null && !coverBmp.isRecycled) {
            ivCover?.setImageBitmap(coverBmp)
        }

        lifecycleScope.launch(Dispatchers.IO) {
            val stats = userStatsRepo.loadStats()
            val levelProgress = PlayerLevelCalculator.calculateLevel(stats.totalScore)
            withContext(Dispatchers.Main) {
                findViewById<TextView>(R.id.tvTopHeaderUsername)?.text = stats.username
                val ivAvatar = findViewById<ImageView>(R.id.ivTopHeaderAvatar)
                val path = stats.avatarPath
                if (!path.isNullOrBlank() && File(path).exists()) {
                    val bmp = BitmapFactory.decodeFile(path)
                    if (bmp != null && ivAvatar != null) {
                        ivAvatar.setImageBitmap(bmp)
                    }
                }
            }
        }
    }

    private fun runEntranceAnimation() {
        val density = resources.displayMetrics.density
        val outQuint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            PathInterpolator(0.22f, 1f, 0.36f, 1f)
        } else {
            DecelerateInterpolator(2.5f)
        }

        val topHeaderBar = findViewById<View>(R.id.songSelectTopHeaderBar)
        val leftHeroPanel = findViewById<View>(R.id.songSelectLeftHeroPanel)
        val rvSongSets = findViewById<RecyclerView>(R.id.rvSongSets)
        val btnPlaySelected = findViewById<View>(R.id.btnPlaySelected)

        // 1. Top bar: translationY -28dp -> 0f, alpha 0f -> 1f (380ms, startDelay = 0ms)
        topHeaderBar?.animate()
            ?.translationY(0f)
            ?.alpha(1f)
            ?.setDuration(380L)
            ?.setInterpolator(outQuint)
            ?.withLayer()
            ?.start()

        // 2. Left panel: translationX -44dp -> 0f, alpha 0f -> 1f (420ms, startDelay = 50ms)
        leftHeroPanel?.animate()
            ?.translationX(0f)
            ?.alpha(1f)
            ?.setStartDelay(50L)
            ?.setDuration(420L)
            ?.setInterpolator(outQuint)
            ?.withLayer()
            ?.start()

        // 3. Right RecyclerView container: translationX +48dp -> 0f, alpha 0f -> 1f (450ms, startDelay = 80ms)
        rvSongSets?.animate()
            ?.translationX(0f)
            ?.alpha(1f)
            ?.setStartDelay(80L)
            ?.setDuration(450L)
            ?.setInterpolator(outQuint)
            ?.withLayer()
            ?.withEndAction {
                applyCarouselTransform(rvSongSets)
            }
            ?.start()

        // 4. PLAY button: scale 0.90f -> 1f, translationX +28dp -> 0f, alpha 0f -> 1f (340ms, startDelay = 160ms)
        btnPlaySelected?.animate()
            ?.translationX(0f)
            ?.scaleX(1.0f)
            ?.scaleY(1.0f)
            ?.alpha(1f)
            ?.setStartDelay(160L)
            ?.setDuration(340L)
            ?.setInterpolator(outQuint)
            ?.withLayer()
            ?.start()
    }

    private fun returnToMainMenu() {
        selectedChart?.id?.let { activeId ->
            BeatmapLibraryScanner.activeTrackChartId = activeId
        }

        val topHeaderBar = findViewById<View>(R.id.songSelectTopHeaderBar)
        val leftHeroPanel = findViewById<View>(R.id.songSelectLeftHeroPanel)
        val rvSongSets = findViewById<RecyclerView>(R.id.rvSongSets)
        val btnPlaySelected = findViewById<View>(R.id.btnPlaySelected)

        val outQuint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            PathInterpolator(0.22f, 1f, 0.36f, 1f)
        } else {
            DecelerateInterpolator(2.5f)
        }

        topHeaderBar?.animate()?.alpha(0f)?.setDuration(180L)?.setInterpolator(outQuint)?.start()
        leftHeroPanel?.animate()?.alpha(0f)?.setDuration(180L)?.setInterpolator(outQuint)?.start()
        rvSongSets?.animate()?.alpha(0f)?.setDuration(180L)?.setInterpolator(outQuint)?.start()

        btnPlaySelected?.animate()?.alpha(0f)?.setDuration(180L)?.setInterpolator(outQuint)?.withEndAction {
            val intent = Intent(this, MainMenuActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(intent)
            finish()

            if (Build.VERSION.SDK_INT >= 34) {
                overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
        }?.start()
    }

    private var progressJob: Job? = null
    private var isUserScrubbing: Boolean = false

    private fun formatTimeMs(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
        val minutes = totalSec / 60
        val seconds = totalSec % 60
        return String.format(Locale.US, "%d:%02d", minutes, seconds)
    }

    private fun updateProgressReadout(elapsedMs: Long, totalMs: Long) {}

    private fun setupMusicScrubbing() {}

    private fun startProgressPolling() {}

    private fun stopProgressPolling() {
        progressJob?.cancel()
        progressJob = null
    }

    private var downloadsObserver: ContentObserver? = null

    private fun registerDownloadsObserver() {
        if (downloadsObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)
                checkAndStartAutoImport()
            }
        }
        downloadsObserver = observer
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentResolver.registerContentObserver(MediaStore.Downloads.EXTERNAL_CONTENT_URI, true, observer)
            }
            contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, observer)
        } catch (_: Exception) {}
    }

    private fun unregisterDownloadsObserver() {
        downloadsObserver?.let {
            try { contentResolver.unregisterContentObserver(it) } catch (_: Exception) {}
        }
        downloadsObserver = null
    }

    private fun importOskSkinFromUri(uri: Uri) {
        val pillImportStatus = findViewById<ShearedPillView>(R.id.pillImportStatus)
        val tvImportStatusText = findViewById<TextView>(R.id.tvImportStatusText)

        pillImportStatus?.visibility = View.VISIBLE
        tvImportStatusText?.text = "Extracting .osk skin..."

        lifecycleScope.launch(Dispatchers.IO) {
            val repo = Mania4KSkinRepository(this@SongSelectActivity)
            val result = repo.importSkinFromUri(uri, contentResolver)
            withContext(Dispatchers.Main) {
                pillImportStatus?.visibility = View.GONE
                if (result.is4KSupported) {
                    Mania4KSkinManager.setActiveSkin(this@SongSelectActivity, result.metadata.id)
                    optionsDrawerController.refreshSkinLibrary()
                    optionsDrawerController.refreshState()
                    Toast.makeText(this@SongSelectActivity, "Imported 4K Skin: ${result.metadata.name}", Toast.LENGTH_SHORT).show()
                } else {
                    val msg = result.errorMessage ?: "Skin does not support 4K"
                    Toast.makeText(this@SongSelectActivity, "Skin import failed: $msg", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    @Suppress("DEPRECATION", "MissingSuperCall")
    override fun onBackPressed() {
        if (optionsDrawerController.isOpen()) {
            optionsDrawerController.close()
            return
        }
        showExitConfirmationDialog()
    }

    private fun showExitConfirmationDialog() {
        AlertDialog.Builder(this)
            .setTitle("Quit")
            .setMessage("Are you sure you want to exit?")
            .setPositiveButton("Yes") { _, _ ->
                audioController.releaseAll()
                playExitAudioAndQuit()
            }
            .setNegativeButton("No") { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    private fun playExitAudioAndQuit() {
        try {
            exitAudioPlayer?.release()
            val player = MediaPlayer.create(this, R.raw.see_you_next_time)
            exitAudioPlayer = player
            if (player != null) {
                player.setVolume(0.10f, 0.10f)
                player.setOnCompletionListener { mp ->
                    mp.release()
                    if (exitAudioPlayer == mp) {
                        exitAudioPlayer = null
                    }
                    finishAffinity()
                }
                player.setOnErrorListener { mp, _, _ ->
                    mp.release()
                    if (exitAudioPlayer == mp) {
                        exitAudioPlayer = null
                    }
                    finishAffinity()
                    true
                }
                player.start()
            } else {
                finishAffinity()
            }
        } catch (_: Exception) {
            finishAffinity()
        }
    }

    private fun onScoreListItemClicked(scoreEntry: ManiaScoreHistoryEntity, selectedChart: Mania4KChart) {
        val summary = ManiaResultsSummary.fromHistoryEntry(
            entry = scoreEntry,
            title = selectedChart.title,
            artist = selectedChart.artist,
            version = selectedChart.version,
            osuFilePath = selectedChart.osuFile.absolutePath,
            backgroundPath = selectedChart.backgroundFile?.absolutePath
        )
        ManiaResultsActivity.launch(this, summary)
    }

    override fun onResume() {
        super.onResume()
        isLaunchingGameplay = false
        hideSystemBars()
        audioController.applyVolumesFromSettings(this)
        playerDetailsDrawerController.refreshState()
        reloadLibrary()
        checkAndStartAutoImport()
    }

    private fun checkAndStartAutoImport() {
        if (isAutoScanning) return
        if (!StorageAccessHelper.hasStoragePermission(this)) {
            StorageAccessHelper.requestStoragePermission(this)
        }

        isAutoScanning = true
        val pillImportStatus = findViewById<ShearedPillView>(R.id.pillImportStatus)
        val tvImportStatusText = findViewById<TextView>(R.id.tvImportStatusText)

        lifecycleScope.launch {
            try {
                if (allCharts.isEmpty()) {
                    OszAutoImporter.clearProcessedFingerprints(this@SongSelectActivity)
                }
                OszAutoImporter.autoScanAndImport(
                    context = this@SongSelectActivity,
                    onProgress = { current, total, name ->
                        pillImportStatus.visibility = View.VISIBLE
                        tvImportStatusText.text = "Importing ($current/$total): $name"
                    },
                    onNewSetImported = {
                        reloadLibrary()
                    }
                )
            } catch (e: Exception) {
                Log.e("SongSelect", "Error during auto import", e)
            } finally {
                pillImportStatus.visibility = View.GONE
                isAutoScanning = false
            }
        }
    }

    private fun applyCarouselTransform(rv: RecyclerView) {
        val count = rv.childCount
        if (count == 0 || rv.height <= 0) return

        val density = resources.displayMetrics.density
        val centerY = rv.height * 0.44f
        val maxDist = rv.height * 0.55f

        for (i in 0 until count) {
            val child = rv.getChildAt(i) ?: continue
            val childCenterY = (child.top + child.bottom) * 0.5f
            val normalized = ((childCenterY - centerY) / maxDist).coerceIn(-1.2f, 1.2f)
            val absDist = abs(normalized)

            val arcOffset = absDist * absDist * (32f * density)

            val holder = rv.getChildViewHolder(child)
            val isAccent = when (holder) {
                is SongSetCascadeAdapter.HeaderViewHolder -> holder.card.strokeWidthPx > 2f
                is SongSetCascadeAdapter.DifficultyViewHolder -> holder.cardName.strokeWidthPx > 2f
                else -> false
            }

            val pullLeft = if (isAccent) -8f * density else 0f
            child.translationX = arcOffset + pullLeft

            val focusScale = (1f - (absDist * 0.03f)).coerceAtLeast(0.95f)
            child.scaleX = focusScale
            child.scaleY = focusScale

            child.alpha = (1f - absDist * 0.26f).coerceIn(0.64f, 1f)
        }
    }

    private fun scrollToSelectedGroup(setFolderPath: String) {
        val rv = findViewById<RecyclerView>(R.id.rvSongSets) ?: return
        val pos = songSetAdapter.getGroupPosition(setFolderPath)
        if (pos >= 0) {
            val lm = rv.layoutManager as? LinearLayoutManager ?: return
            val targetOffset = (rv.height * 0.18f).toInt()
            lm.scrollToPositionWithOffset(pos, targetOffset)
            rv.post {
                applyCarouselTransform(rv)
            }
        }
    }

    private fun reloadLibrary() {
        if (GamePreloadCache.isPreloaded && GamePreloadCache.cachedCharts.isNotEmpty()) {
            allCharts = GamePreloadCache.cachedCharts
            allGroups = GamePreloadCache.cachedBeatmapGroups

            val targetId = BeatmapLibraryScanner.activeTrackChartId
                ?: intent.getStringExtra("EXTRA_TARGET_CHART_ID")
            intent.removeExtra("EXTRA_TARGET_CHART_ID")

            val currentChart = (if (!targetId.isNullOrBlank()) {
                allCharts.firstOrNull { it.id == targetId }
            } else null) ?: selectedChart?.let { prev ->
                allCharts.firstOrNull { it.id == prev.id }
            } ?: GamePreloadCache.activeChart ?: allGroups.firstOrNull()?.charts?.firstOrNull()

            val currentGroup = allGroups.firstOrNull { g ->
                g.charts.any { it.id == currentChart?.id }
            }

            applyFilterAndSort()
            if (currentGroup != null && currentChart != null) {
                selectChart(currentGroup, currentChart)
                scrollToSelectedGroup(currentGroup.setFolderPath)
            }
            return
        }

        lifecycleScope.launch(Dispatchers.IO) {
            val scannedCharts = BeatmapLibraryScanner.scanSaved4KCharts(this@SongSelectActivity)
            val grouped = BeatmapSetGroup.groupCharts(scannedCharts)

            withContext(Dispatchers.Main) {
                allCharts = scannedCharts
                allGroups = grouped

                val targetId = BeatmapLibraryScanner.activeTrackChartId
                    ?: intent.getStringExtra("EXTRA_TARGET_CHART_ID")
                intent.removeExtra("EXTRA_TARGET_CHART_ID")

                val currentChart = (if (!targetId.isNullOrBlank()) {
                    scannedCharts.firstOrNull { it.id == targetId }
                } else null) ?: selectedChart?.let { prev ->
                    scannedCharts.firstOrNull { it.id == prev.id }
                } ?: grouped.firstOrNull()?.charts?.firstOrNull()

                val currentGroup = grouped.firstOrNull { g ->
                    g.charts.any { it.id == currentChart?.id }
                }

                applyFilterAndSort()
                if (currentGroup != null && currentChart != null) {
                    selectChart(currentGroup, currentChart)
                    scrollToSelectedGroup(currentGroup.setFolderPath)
                }
            }
        }
    }

    private fun selectChart(group: BeatmapSetGroup, chart: Mania4KChart) {
        val isNewSongSet = (previousSetPath != group.setFolderPath)
        previousSetPath = group.setFolderPath

        selectedGroup = group
        selectedChart = chart
        BeatmapLibraryScanner.activeTrackChartId = chart.id

        val tvTitle = findViewById<TextView>(R.id.tvSelectedTitle)
        val tvArtist = findViewById<TextView>(R.id.tvSelectedArtist)
        val tvMapper = findViewById<TextView>(R.id.tvSelectedMapper)

        tvTitle?.text = chart.title
        tvArtist?.text = chart.artist

        val mapperName = chart.creator
        val fullMapperText = "(Mapped by $mapperName)"
        val spannableMapper = SpannableString(fullMapperText)
        val prefixLen = "(Mapped by ".length
        if (fullMapperText.length >= prefixLen) {
            spannableMapper.setSpan(
                ForegroundColorSpan(Color.parseColor("#B32CE6FF")),
                0,
                prefixLen,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            spannableMapper.setSpan(
                ForegroundColorSpan(Color.parseColor("#2CE6FF")),
                prefixLen,
                fullMapperText.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        tvMapper?.text = spannableMapper

        val rawTimingPoints = ManiaTimingTimeline.parseRawTimingPointsFromOsuFile(chart.osuFile)
        val primaryBpm = ManiaMusicSummary.extractPrimaryBpm(rawTimingPoints)
        val summary = ManiaMusicSummary.fromChart(chart, primaryBpm)
        modSelectorController.setChart(chart, primaryBpm)

        val bpmValStr = if (summary.bpm > 0.0) String.format(Locale.US, "%.0f", summary.bpm) else "--"
        val singleNotes = (summary.totalNotes - summary.holdNoteCount).coerceAtLeast(0)

        findViewById<TextView>(R.id.tvSongInfoLine1)?.text =
            "Length: ${summary.formattedLength}   BPM: $bpmValStr"

        findViewById<TextView>(R.id.tvSongInfoLine2)?.text =
            "Circles: $singleNotes   Sliders: ${summary.holdNoteCount}"

        findViewById<TextView>(R.id.tvSongInfoLine3)?.text =
            "Keys: 4   OD: ${chart.overallDifficulty}   HP: ${chart.hpDrainRate}"

        val coverFile = chart.backgroundFile
        val ivCover = findViewById<ImageView>(R.id.ivSelectedCover)
        val ivBackdrop = findViewById<ImageView>(R.id.ivBackdrop)

        if (coverFile != null && coverFile.exists()) {
            val cachedBmp = GamePreloadCache.wallpaperLruCache.get(coverFile.absolutePath)
            if (cachedBmp != null && !cachedBmp.isRecycled) {
                ivCover?.setImageBitmap(cachedBmp)
                ivBackdrop?.setImageBitmap(cachedBmp)
                GamePreloadCache.preloadedActiveWallpaper = cachedBmp
            } else {
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val displayMetrics = resources.displayMetrics
                        val reqW = maxOf(displayMetrics.widthPixels, 1920)
                        val reqH = maxOf(displayMetrics.heightPixels, 1080)

                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(coverFile.absolutePath, opts)
                        var sampleSize = 1
                        if (opts.outWidth > reqW * 2 || opts.outHeight > reqH * 2) {
                            var w = opts.outWidth / 2
                            var h = opts.outHeight / 2
                            while (w >= reqW && h >= reqH) {
                                w /= 2
                                h /= 2
                                sampleSize *= 2
                            }
                        }
                        val decodeOpts = BitmapFactory.Options().apply {
                            inSampleSize = sampleSize
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        val bmp = BitmapFactory.decodeFile(coverFile.absolutePath, decodeOpts)
                        if (bmp != null) {
                            GamePreloadCache.wallpaperLruCache.put(coverFile.absolutePath, bmp)
                            GamePreloadCache.preloadedActiveWallpaper = bmp
                            withContext(Dispatchers.Main) {
                                ivCover?.setImageBitmap(bmp)
                                ivBackdrop?.setImageBitmap(bmp)
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
        } else {
            ivCover?.setImageDrawable(null)
        }

        if (isNewSongSet && !isInitialBind) {
            runSongSwitchTransition()
        }
        isInitialBind = false

        val audioFile = chart.audioFile
        val eqView = findViewById<CyanAudioEqualizerView>(R.id.cyanAudioEqualizer)
        eqView?.setPrimaryBpm(primaryBpm)

        if (!isLaunchingGameplay && !isFinishing && !isDestroyed && audioFile != null && audioFile.exists()) {
            audioController.playPreviewMusic(
                audioFile = audioFile,
                crossfadeDurationMs = 1000L,
                equalizerView = eqView
            )
            startProgressPolling()
        } else {
            audioController.releaseMusic()
            eqView?.releaseVisualizer()
            stopProgressPolling()
        }

        lifecycleScope.launch(Dispatchers.IO) {
            val scores = scoreRepo.getScoreListForChart(chart.id)
            withContext(Dispatchers.Main) {
                scoreListAdapter.submitScores(scores)
                findViewById<View>(R.id.tvEmptyScores).visibility =
                    if (scores.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun runSongSwitchTransition() {
        val density = resources.displayMetrics.density
        val outQuint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            PathInterpolator(0.22f, 1f, 0.36f, 1f)
        } else {
            DecelerateInterpolator(2.5f)
        }

        val ivCover = findViewById<ImageView>(R.id.ivSelectedCover)
        val ivCoverSheen = findViewById<View>(R.id.ivCoverSheen)
        val tvTitle = findViewById<TextView>(R.id.tvSelectedTitle)
        val tvArtist = findViewById<TextView>(R.id.tvSelectedArtist)
        val tvMapper = findViewById<TextView>(R.id.tvSelectedMapper)
        val tvInfo1 = findViewById<TextView>(R.id.tvSongInfoLine1)
        val tvInfo2 = findViewById<TextView>(R.id.tvSongInfoLine2)
        val tvInfo3 = findViewById<TextView>(R.id.tvSongInfoLine3)

        ivCover?.animate()?.cancel()
        ivCoverSheen?.animate()?.cancel()
        tvTitle?.animate()?.cancel()
        tvArtist?.animate()?.cancel()
        tvMapper?.animate()?.cancel()
        tvInfo1?.animate()?.cancel()
        tvInfo2?.animate()?.cancel()
        tvInfo3?.animate()?.cancel()

        ivCover?.translationX = -28f * density
        ivCover?.scaleX = 0.92f
        ivCover?.scaleY = 0.92f
        ivCover?.alpha = 0f
        ivCover?.animate()
            ?.translationX(0f)
            ?.scaleX(1.0f)
            ?.scaleY(1.0f)
            ?.alpha(1f)
            ?.setDuration(280L)
            ?.setInterpolator(outQuint)
            ?.withLayer()
            ?.start()

        val coverWidth = (122f * density)
        ivCoverSheen?.visibility = View.VISIBLE
        ivCoverSheen?.translationX = -coverWidth
        ivCoverSheen?.alpha = 1f
        ivCoverSheen?.animate()
            ?.translationX(coverWidth)
            ?.alpha(0f)
            ?.setStartDelay(60L)
            ?.setDuration(340L)
            ?.setInterpolator(outQuint)
            ?.withEndAction { ivCoverSheen.visibility = View.GONE }
            ?.start()

        tvTitle?.translationX = -24f * density
        tvTitle?.alpha = 0f
        tvTitle?.animate()?.translationX(0f)?.alpha(1f)?.setStartDelay(30L)?.setDuration(260L)?.setInterpolator(outQuint)?.withLayer()?.start()

        tvArtist?.translationX = -20f * density
        tvArtist?.alpha = 0f
        tvArtist?.animate()?.translationX(0f)?.alpha(1f)?.setStartDelay(60L)?.setDuration(250L)?.setInterpolator(outQuint)?.withLayer()?.start()

        tvMapper?.translationX = -16f * density
        tvMapper?.alpha = 0f
        tvMapper?.animate()?.translationX(0f)?.alpha(1f)?.setStartDelay(85L)?.setDuration(240L)?.setInterpolator(outQuint)?.withLayer()?.start()

        listOf(tvInfo1, tvInfo2, tvInfo3).forEach { tv ->
            tv?.translationX = -12f * density
            tv?.alpha = 0f
            tv?.animate()?.translationX(0f)?.alpha(1f)?.setStartDelay(110L)?.setDuration(230L)?.setInterpolator(outQuint)?.withLayer()?.start()
        }
    }

    private fun applyFilterAndSort() {
        val q = findViewById<EditText>(R.id.etSearchQuery).text.toString().trim().lowercase(Locale.US)
        val filtered = if (q.isEmpty()) {
            allGroups
        } else {
            allGroups.filter {
                it.title.lowercase(Locale.US).contains(q) ||
                    it.artist.lowercase(Locale.US).contains(q) ||
                    it.creator.lowercase(Locale.US).contains(q)
            }
        }

        val sorted = when (currentSortMode) {
            SortMode.DATE_ADDED -> filtered.sortedByDescending { it.lastModifiedMs }
            SortMode.NAME -> filtered.sortedBy { it.title.lowercase(Locale.US) }
            SortMode.LENGTH -> filtered.sortedBy { it.representativeLengthMs }
        }

        songSetAdapter.submitGroups(sorted, selectedGroup?.setFolderPath, selectedChart?.id)
        val rvSongSets = findViewById<RecyclerView>(R.id.rvSongSets)
        rvSongSets?.post {
            applyCarouselTransform(rvSongSets)
        }
    }

    private fun confirmDeleteDifficulty(chart: Mania4KChart) {
        AlertDialog.Builder(this)
            .setTitle("Delete Difficulty?")
            .setMessage("Remove [4K] ${chart.version} from ${chart.title}?")
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch(Dispatchers.IO) {
                    BeatmapDeletionManager.deleteDifficulty(this@SongSelectActivity, chart)
                    withContext(Dispatchers.Main) { reloadLibrary() }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDeleteSet(group: BeatmapSetGroup) {
        AlertDialog.Builder(this)
            .setTitle("Delete Song?")
            .setMessage("Delete \"${group.title}\" and all ${group.charts.size} difficulties?")
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch(Dispatchers.IO) {
                    BeatmapDeletionManager.deleteEntireSongSet(
                        context = this@SongSelectActivity,
                        beatmapSetFolder = File(group.setFolderPath),
                        chartsInSet = group.charts
                    )
                    withContext(Dispatchers.Main) { reloadLibrary() }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun importCustomStageLeftUri(uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val stageDir = File(filesDir, "custom_stage")
                if (!stageDir.exists()) stageDir.mkdirs()
                val targetFile = File(stageDir, "mania_stage_left.png")

                contentResolver.openInputStream(uri)?.use { input ->
                    targetFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }

                ManiaGameSettings(this@SongSelectActivity).saveCustomStageLeftPath(targetFile.absolutePath)
                Mania4KSkinManager.refreshCustomStageBitmaps(this@SongSelectActivity)

                withContext(Dispatchers.Main) {
                    optionsDrawerController.refreshState()
                    Toast.makeText(this@SongSelectActivity, "Stage Left updated!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e("SongSelect", "Error setting stage left image", e)
            }
        }
    }

    private fun importCustomStageRightUri(uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val stageDir = File(filesDir, "custom_stage")
                if (!stageDir.exists()) stageDir.mkdirs()
                val targetFile = File(stageDir, "mania_stage_right.png")

                contentResolver.openInputStream(uri)?.use { input ->
                    targetFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }

                ManiaGameSettings(this@SongSelectActivity).saveCustomStageRightPath(targetFile.absolutePath)
                Mania4KSkinManager.refreshCustomStageBitmaps(this@SongSelectActivity)

                withContext(Dispatchers.Main) {
                    optionsDrawerController.refreshState()
                    Toast.makeText(this@SongSelectActivity, "Stage Right updated!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e("SongSelect", "Error setting stage right image", e)
            }
        }
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun pulsePlayButton(intensity: Float) {
        val btnPlay = findViewById<View>(R.id.btnPlaySelected) ?: return
        val targetScale = 1.0f + (0.04f * intensity.coerceIn(0f, 1f))
        btnPlay.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(80L)
            .withEndAction {
                btnPlay.animate().scaleX(1.0f).scaleY(1.0f).setDuration(120L).start()
            }
            .start()
    }

    override fun onPause() {
        super.onPause()
        findViewById<CyanAudioEqualizerView>(R.id.cyanAudioEqualizer)?.releaseVisualizer()
        audioController.releaseMusic()
    }

    override fun onStop() {
        super.onStop()
        findViewById<CyanAudioEqualizerView>(R.id.cyanAudioEqualizer)?.releaseVisualizer()
        audioController.releaseMusic()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    override fun onDestroy() {
        findViewById<CyanAudioEqualizerView>(R.id.cyanAudioEqualizer)?.releaseVisualizer()
        unregisterDownloadsObserver()
        optionsDrawerController.release()
        try {
            exitAudioPlayer?.release()
        } catch (_: Exception) {}
        exitAudioPlayer = null
        audioController.releaseAll()
        super.onDestroy()
    }

    private fun updateModsButtonText(mods: Set<ManiaMod>) {
        val tvText = findViewById<TextView>(R.id.tvModsButtonText) ?: return
        val mult = ManiaMod.calculateMultiplier(mods)
        tvText.text = if (mods.isEmpty()) {
            "MODS\n(1.00x)"
        } else if (mods.contains(ManiaMod.AUTO)) {
            "AUTO\n(UNRANKED)"
        } else {
            val modNames = mods.joinToString("") { it.code }
            String.format(Locale.US, "%s\n(%.2fx)", modNames, mult)
        }
    }

    private fun launchGameplay(chart: Mania4KChart) {
        isLaunchingGameplay = true
        stopProgressPolling()
        findViewById<CyanAudioEqualizerView>(R.id.cyanAudioEqualizer)?.releaseVisualizer()
        audioController.releaseMusic()
        audioController.releaseAll()
        val activeMods = modSelectorController.getActiveMods()
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra("EXTRA_OSU_PATH", chart.osuFile.absolutePath)
            putStringArrayListExtra("EXTRA_ACTIVE_MODS", ArrayList(activeMods.map { it.name }))
        }
        startActivity(intent)
    }
}
