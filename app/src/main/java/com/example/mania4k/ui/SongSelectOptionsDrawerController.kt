package com.example.mania4k.ui

import android.content.Context
import android.graphics.Color
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import com.example.mania4k.R
import com.example.mania4k.data.settings.GameOrientationMode
import com.example.mania4k.data.settings.ManiaGameSettings
import com.example.mania4k.data.settings.NoteSkinType
import com.example.mania4k.data.settings.ReceptorStyleOverride
import com.example.mania4k.skin.Mania4KSkinManager
import com.example.mania4k.ui.widget.HsvColorPickerView
import com.example.mania4k.ui.widget.ShearedPillView
import com.example.mania4k.ui.widget.SkinGameplayPreviewView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.mania4k.skin.Mania4KSkinRepository
import com.example.mania4k.skin.SkinIniParser
import com.example.mania4k.skin.SkinMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

class SongSelectOptionsDrawerController(
    private val context: Context,
    private val drawerLayout: DrawerLayout,
    private val drawerRoot: View,
    var onVolumeChanged: (() -> Unit)? = null
) {
    private val settingsStore = ManiaGameSettings(context)
    private val skinRepo = Mania4KSkinRepository(context)
    private var state = settingsStore.load()

    private val tabAudioBtn: ShearedPillView = drawerRoot.findViewById(R.id.tabAudioBtn)
    private val tabGameplayBtn: ShearedPillView = drawerRoot.findViewById(R.id.tabGameplayBtn)
    private val tabCustomSkinBtn: ShearedPillView = drawerRoot.findViewById(R.id.tabCustomSkinBtn)
    private val tvTabAudio: TextView = drawerRoot.findViewById(R.id.tvTabAudio)
    private val tvTabGameplay: TextView = drawerRoot.findViewById(R.id.tvTabGameplay)
    private val tvTabCustomSkin: TextView = drawerRoot.findViewById(R.id.tvTabCustomSkin)

    private val panelAudioTab: View = drawerRoot.findViewById(R.id.panelAudioTab)
    private val panelGameplayTab: View = drawerRoot.findViewById(R.id.panelGameplayTab)
    private val panelCustomSkinTab: View = drawerRoot.findViewById(R.id.panelCustomSkinTab)

    // Audio controls
    private val seekMusicVolume: SeekBar = drawerRoot.findViewById(R.id.seekMusicVolume)
    private val tvMusicVolumeValue: TextView = drawerRoot.findViewById(R.id.tvMusicVolumeValue)
    private val seekHitsoundVolume: SeekBar = drawerRoot.findViewById(R.id.seekHitsoundVolume)
    private val tvHitsoundVolumeValue: TextView = drawerRoot.findViewById(R.id.tvHitsoundVolumeValue)

    // Gameplay controls
    private val seekBgDim: SeekBar = drawerRoot.findViewById(R.id.seekBgDim)
    private val tvBgDimValue: TextView = drawerRoot.findViewById(R.id.tvBgDimValue)
    private val seekScrollSpeed: SeekBar = drawerRoot.findViewById(R.id.seekScrollSpeed)
    private val tvScrollSpeedValue: TextView = drawerRoot.findViewById(R.id.tvScrollSpeedValue)
    private val seekOffset: SeekBar = drawerRoot.findViewById(R.id.seekOffset)
    private val tvOffsetValue: TextView = drawerRoot.findViewById(R.id.tvOffsetValue)

    private val btnModeLandscape: ShearedPillView = drawerRoot.findViewById(R.id.btnModeLandscape)
    private val btnModePortrait: ShearedPillView = drawerRoot.findViewById(R.id.btnModePortrait)
    private val tvModeLandscape: TextView = drawerRoot.findViewById(R.id.tvModeLandscape)
    private val tvModePortrait: TextView = drawerRoot.findViewById(R.id.tvModePortrait)

    private val btnHz60: ShearedPillView = drawerRoot.findViewById(R.id.btnHz60)
    private val btnHz120: ShearedPillView = drawerRoot.findViewById(R.id.btnHz120)
    private val tvHz60: TextView = drawerRoot.findViewById(R.id.tvHz60)
    private val tvHz120: TextView = drawerRoot.findViewById(R.id.tvHz120)

    private val btnJudgEasy: ShearedPillView = drawerRoot.findViewById(R.id.btnJudgEasy)
    private val btnJudgNormal: ShearedPillView = drawerRoot.findViewById(R.id.btnJudgNormal)
    private val btnJudgStrict: ShearedPillView = drawerRoot.findViewById(R.id.btnJudgStrict)
    private val tvJudgEasy: TextView = drawerRoot.findViewById(R.id.tvJudgEasy)
    private val tvJudgNormal: TextView = drawerRoot.findViewById(R.id.tvJudgNormal)
    private val tvJudgStrict: TextView = drawerRoot.findViewById(R.id.tvJudgStrict)

    // Custom Skin controls
    private val btnSkinBar: ShearedPillView = drawerRoot.findViewById(R.id.btnSkinBar)
    private val btnSkinCircle: ShearedPillView = drawerRoot.findViewById(R.id.btnSkinCircle)
    private val btnSkinArrow: ShearedPillView = drawerRoot.findViewById(R.id.btnSkinArrow)
    private val tvSkinBar: TextView = drawerRoot.findViewById(R.id.tvSkinBar)
    private val tvSkinCircle: TextView = drawerRoot.findViewById(R.id.tvSkinCircle)
    private val tvSkinArrow: TextView = drawerRoot.findViewById(R.id.tvSkinArrow)

    private val btnReceptorAuto: ShearedPillView = drawerRoot.findViewById(R.id.btnReceptorAuto)
    private val btnReceptorCircle: ShearedPillView = drawerRoot.findViewById(R.id.btnReceptorCircle)
    private val btnReceptorBar: ShearedPillView = drawerRoot.findViewById(R.id.btnReceptorBar)
    private val btnReceptorArrow: ShearedPillView = drawerRoot.findViewById(R.id.btnReceptorArrow)
    private val tvReceptorAuto: TextView = drawerRoot.findViewById(R.id.tvReceptorAuto)
    private val tvReceptorCircle: TextView = drawerRoot.findViewById(R.id.tvReceptorCircle)
    private val tvReceptorBar: TextView = drawerRoot.findViewById(R.id.tvReceptorBar)
    private val tvReceptorArrow: TextView = drawerRoot.findViewById(R.id.tvReceptorArrow)

    private val previewView: SkinGameplayPreviewView = drawerRoot.findViewById(R.id.skinGameplayPreviewView)

    // Per-Key Color Picker Controls (K1, K2, K3, K4 + HsvColorPickerView)
    private var selectedKeyIndex: Int = 0
    private val currentKeyColors: IntArray = state.keyColors.copyOf()

    private val keyButtons: List<ShearedPillView> = listOf(
        drawerRoot.findViewById(R.id.btnKey1Color),
        drawerRoot.findViewById(R.id.btnKey2Color),
        drawerRoot.findViewById(R.id.btnKey3Color),
        drawerRoot.findViewById(R.id.btnKey4Color)
    )
    private val keyLabels: List<TextView> = listOf(
        drawerRoot.findViewById(R.id.tvKey1Color),
        drawerRoot.findViewById(R.id.tvKey2Color),
        drawerRoot.findViewById(R.id.tvKey3Color),
        drawerRoot.findViewById(R.id.tvKey4Color)
    )
    private val viewColorSwatch: View = drawerRoot.findViewById(R.id.viewColorSwatch)
    private val tvKeyHexValue: TextView = drawerRoot.findViewById(R.id.tvKeyHexValue)
    private val hsvColorPicker: HsvColorPickerView = drawerRoot.findViewById(R.id.hsvColorPicker)

    private val seekNoteSize: SeekBar = drawerRoot.findViewById(R.id.seekNoteSize)
    private val tvNoteSizeValue: TextView = drawerRoot.findViewById(R.id.tvNoteSizeValue)
    private val seekHitPosition: SeekBar = drawerRoot.findViewById(R.id.seekHitPosition)
    private val tvHitPositionValue: TextView = drawerRoot.findViewById(R.id.tvHitPositionValue)
    private val seekPlayfieldZoom: SeekBar = drawerRoot.findViewById(R.id.seekPlayfieldZoom)
    private val tvPlayfieldZoomValue: TextView = drawerRoot.findViewById(R.id.tvPlayfieldZoomValue)
    private val seekLaneWidthOffset: SeekBar = drawerRoot.findViewById(R.id.seekLaneWidthOffset)
    private val tvLaneWidthOffsetValue: TextView = drawerRoot.findViewById(R.id.tvLaneWidthOffsetValue)

    private val btnSelectStageLeft: ShearedPillView = drawerRoot.findViewById(R.id.btnSelectStageLeft)
    private val btnResetStageLeft: ShearedPillView = drawerRoot.findViewById(R.id.btnResetStageLeft)
    private val tvStageLeftName: TextView = drawerRoot.findViewById(R.id.tvStageLeftName)

    private val btnSelectStageRight: ShearedPillView = drawerRoot.findViewById(R.id.btnSelectStageRight)
    private val btnResetStageRight: ShearedPillView = drawerRoot.findViewById(R.id.btnResetStageRight)
    private val tvStageRightName: TextView = drawerRoot.findViewById(R.id.tvStageRightName)

    var onRequestPickStageLeft: (() -> Unit)? = null
    var onRequestPickStageRight: (() -> Unit)? = null
    var onRequestResetStageLeft: (() -> Unit)? = null
    var onRequestResetStageRight: (() -> Unit)? = null
    var onRequestImportOsk: (() -> Unit)? = null

    // Skin Library elements
    private val btnOpenSkinLibrary: ShearedPillView = drawerRoot.findViewById(R.id.btnOpenSkinLibrary)
    private val bannerActiveOsk: View = drawerRoot.findViewById(R.id.bannerActiveOsk)
    private val tvBannerActiveOskText: TextView = drawerRoot.findViewById(R.id.tvBannerActiveOskText)

    private val panelSkinLibraryTab: View = drawerRoot.findViewById(R.id.panelSkinLibraryTab)
    private val btnImportOsk: ShearedPillView = drawerRoot.findViewById(R.id.btnImportOsk)
    private val rvSkinLibrary: RecyclerView = drawerRoot.findViewById(R.id.rvSkinLibrary)
    private val previewViewLibrary: SkinGameplayPreviewView = drawerRoot.findViewById(R.id.skinGameplayPreviewViewLibrary)

    private val skinLibraryAdapter = SkinLibraryAdapter(
        onSkinSelected = { meta ->
            CoroutineScope(Dispatchers.IO).launch {
                Mania4KSkinManager.setActiveSkin(context, meta.id)
                withContext(Dispatchers.Main) {
                    refreshState()
                    previewViewLibrary.invalidate()
                    previewView.invalidate()
                }
            }
        },
        onCustomizeBuiltinClicked = {
            selectTab(2)
        },
        onDeleteSkinClicked = { meta ->
            AlertDialog.Builder(context)
                .setTitle("Delete Skin?")
                .setMessage("Are you sure you want to delete '${meta.name}'?")
                .setPositiveButton("Delete") { _, _ ->
                    CoroutineScope(Dispatchers.IO).launch {
                        skinRepo.deleteSkin(meta.id)
                        Mania4KSkinManager.loadActiveSkin(context)
                        withContext(Dispatchers.Main) {
                            refreshSkinLibrary()
                            refreshState()
                        }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    )

    init {
        applyDrawerWidth65Percent()
        setupSkinLibraryRecyclerView()
        bindInitialState()
        bindListeners()
        bindKeyColorPicker()
    }

    private fun applyDrawerWidth65Percent() {
        val screenWidth = context.resources.displayMetrics.widthPixels
        val targetWidth = (screenWidth * 0.65f).toInt()
        drawerRoot.layoutParams = drawerRoot.layoutParams.apply {
            width = targetWidth
        }
        drawerLayout.setScrimColor(Color.parseColor("#88070A12"))
    }

    private fun bindInitialState() {
        seekMusicVolume.progress = state.musicVolumePercent
        tvMusicVolumeValue.text = "${state.musicVolumePercent}%"

        seekHitsoundVolume.progress = state.hitsoundVolumePercent
        tvHitsoundVolumeValue.text = "${state.hitsoundVolumePercent}%"

        seekBgDim.progress = state.backgroundDimPercent
        tvBgDimValue.text = "${state.backgroundDimPercent}%"

        seekScrollSpeed.progress = (state.scrollSpeed - 10).coerceIn(0, 90)
        tvScrollSpeedValue.text = "${state.scrollSpeed}"

        seekOffset.progress = (state.offsetMs + 200).coerceIn(0, 400)
        tvOffsetValue.text = formatOffset(state.offsetMs)

        previewView.setBackgroundDim(state.backgroundDimPercent)
        previewView.setScrollSpeed(state.scrollSpeed)
        previewView.setNoteSkin(state.noteSkin)

        updateGameModeUi(state.gameMode)
        updateRefreshRateToggleUi(state.targetRefreshRate)
        updateJudgmentDifficultyUi(state.judgmentDifficulty)
        updateNoteSkinUi(state.noteSkin)
        updateReceptorStyleUi(state.receptorStyle)
        updateStageLabels()
        selectTab(0)
    }

    fun refreshState() {
        state = settingsStore.load()
        updateStageLabels()
        previewView.invalidate()
    }

    private fun updateStageLabels() {
        val leftPath = state.customStageLeftPath
        if (!leftPath.isNullOrBlank()) {
            val fileName = File(leftPath).name
            tvStageLeftName.text = "Left: $fileName"
        } else {
            tvStageLeftName.text = "Stage Left: Default / Skin"
        }

        val rightPath = state.customStageRightPath
        if (!rightPath.isNullOrBlank()) {
            val fileName = File(rightPath).name
            tvStageRightName.text = "Right: $fileName"
        } else {
            tvStageRightName.text = "Stage Right: Default / Skin"
        }
    }

    private fun bindListeners() {
        tabAudioBtn.setOnClickListener { selectTab(0) }
        tabGameplayBtn.setOnClickListener { selectTab(1) }
        tabCustomSkinBtn.setOnClickListener { selectTab(2) }

        seekMusicVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tvMusicVolumeValue.text = "$progress%"
                if (fromUser) {
                    settingsStore.saveMusicVolumePercent(progress)
                    onVolumeChanged?.invoke()
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        seekHitsoundVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tvHitsoundVolumeValue.text = "$progress%"
                if (fromUser) {
                    settingsStore.saveHitsoundVolumePercent(progress)
                    onVolumeChanged?.invoke()
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        seekBgDim.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tvBgDimValue.text = "$progress%"
                previewView.setBackgroundDim(progress)
                if (fromUser) settingsStore.saveBackgroundDim(progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        seekScrollSpeed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val speed = 10 + progress
                tvScrollSpeedValue.text = "$speed"
                previewView.setScrollSpeed(speed)
                if (fromUser) settingsStore.saveScrollSpeed(speed)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        seekOffset.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val offset = progress - 200
                tvOffsetValue.text = formatOffset(offset)
                if (fromUser) settingsStore.saveOffsetMs(offset)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        btnModeLandscape.setOnClickListener {
            settingsStore.saveGameMode(GameOrientationMode.LANDSCAPE)
            updateGameModeUi(GameOrientationMode.LANDSCAPE)
        }
        btnModePortrait.setOnClickListener {
            settingsStore.saveGameMode(GameOrientationMode.PORTRAIT)
            updateGameModeUi(GameOrientationMode.PORTRAIT)
        }

        btnHz60.setOnClickListener {
            state = state.copy(targetRefreshRate = 60)
            settingsStore.saveTargetRefreshRate(60)
            updateRefreshRateToggleUi(60)
        }
        btnHz120.setOnClickListener {
            state = state.copy(targetRefreshRate = 120)
            settingsStore.saveTargetRefreshRate(120)
            updateRefreshRateToggleUi(120)
        }

        btnJudgEasy.setOnClickListener {
            state = state.copy(judgmentDifficulty = 0)
            settingsStore.saveJudgmentDifficulty(0)
            updateJudgmentDifficultyUi(0)
        }
        btnJudgNormal.setOnClickListener {
            state = state.copy(judgmentDifficulty = 1)
            settingsStore.saveJudgmentDifficulty(1)
            updateJudgmentDifficultyUi(1)
        }
        btnJudgStrict.setOnClickListener {
            state = state.copy(judgmentDifficulty = 2)
            settingsStore.saveJudgmentDifficulty(2)
            updateJudgmentDifficultyUi(2)
        }

        btnSkinBar.setOnClickListener { selectNoteSkin(NoteSkinType.BAR) }
        btnSkinCircle.setOnClickListener { selectNoteSkin(NoteSkinType.CIRCLE) }
        btnSkinArrow.setOnClickListener { selectNoteSkin(NoteSkinType.ARROW) }

        btnReceptorAuto.setOnClickListener { selectReceptorStyle(ReceptorStyleOverride.AUTO_OSK) }
        btnReceptorCircle.setOnClickListener { selectReceptorStyle(ReceptorStyleOverride.CIRCLE) }
        btnReceptorBar.setOnClickListener { selectReceptorStyle(ReceptorStyleOverride.BAR) }
        btnReceptorArrow.setOnClickListener { selectReceptorStyle(ReceptorStyleOverride.ARROW) }

        btnOpenSkinLibrary.setOnClickListener { selectTab(3) }
        btnImportOsk.setOnClickListener { onRequestImportOsk?.invoke() }

        btnSelectStageLeft.setOnClickListener { onRequestPickStageLeft?.invoke() }
        btnResetStageLeft.setOnClickListener { onRequestResetStageLeft?.invoke() }
        btnSelectStageRight.setOnClickListener { onRequestPickStageRight?.invoke() }
        btnResetStageRight.setOnClickListener { onRequestResetStageRight?.invoke() }

        drawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerOpened(drawerView: View) {
                if (panelCustomSkinTab.visibility == View.VISIBLE) {
                    previewView.startPreviewLoop()
                } else if (panelSkinLibraryTab.visibility == View.VISIBLE) {
                    previewViewLibrary.startPreviewLoop()
                }
            }

            override fun onDrawerClosed(drawerView: View) {
                previewView.stopPreviewLoop()
                previewViewLibrary.stopPreviewLoop()
            }
        })
    }

    private fun setupSkinLibraryRecyclerView() {
        rvSkinLibrary.layoutManager = LinearLayoutManager(context)
        rvSkinLibrary.adapter = skinLibraryAdapter
    }

    fun refreshSkinLibrary() {
        val activeId = skinRepo.getActiveSkinId()

        val isOskActive = activeId != Mania4KSkinRepository.DEFAULT_SKIN_BAR &&
            activeId != Mania4KSkinRepository.DEFAULT_SKIN_CIRCLE &&
            activeId != Mania4KSkinRepository.DEFAULT_SKIN_ARROW

        if (isOskActive) {
            val skinDir = skinRepo.getSkinDir(activeId)
            val parseResult = skinDir?.let { SkinIniParser.parse(it, activeId) }
            val skinName = parseResult?.metadata?.name ?: skinDir?.name ?: activeId
            bannerActiveOsk.visibility = View.VISIBLE
            tvBannerActiveOskText.text = "Using .osk: $skinName • Switch to Default to use custom colors"
        } else {
            bannerActiveOsk.visibility = View.GONE
        }

        CoroutineScope(Dispatchers.IO).launch {
            val skins = skinRepo.getAllSkins()
            withContext(Dispatchers.Main) {
                skinLibraryAdapter.submitSkins(skins, activeId)
            }
        }
    }

    private fun bindKeyColorPicker() {
        val activeSkinHitPos = Mania4KSkinManager.active4KConfig?.hitPosition?.toInt()
        val effectiveHitPos = activeSkinHitPos ?: state.hitPosition

        previewView.setKeyColors(currentKeyColors)
        previewView.setNoteSizePercent(state.noteSizePercent)
        previewView.setHitPosition(effectiveHitPos)
        previewView.setPlayfieldZoomPercent(state.playfieldZoomPercent)
        previewView.setLaneWidthOffsetPx(state.laneWidthOffsetPx)

        seekNoteSize.progress = (state.noteSizePercent - 50).coerceIn(0, 100)
        tvNoteSizeValue.text = "${state.noteSizePercent}%"

        seekHitPosition.progress = (effectiveHitPos - 240).coerceIn(0, 240)
        tvHitPositionValue.text = effectiveHitPos.toString()

        seekPlayfieldZoom.progress = (state.playfieldZoomPercent - 50).coerceIn(0, 50)
        tvPlayfieldZoomValue.text = "${state.playfieldZoomPercent}%"

        seekLaneWidthOffset.progress = state.laneWidthOffsetPx.coerceIn(0, 40)
        tvLaneWidthOffsetValue.text = "+${state.laneWidthOffsetPx} px"

        selectKeyTab(0)

        keyButtons.forEachIndexed { index, button ->
            button.setOnClickListener {
                selectKeyTab(index)
            }
        }

        hsvColorPicker.setOnColorChangedListener { pickedColor ->
            currentKeyColors[selectedKeyIndex] = pickedColor
            updateColorSwatch(pickedColor)
            previewView.setKeyColor(selectedKeyIndex, pickedColor)
            settingsStore.saveKeyColor(selectedKeyIndex, pickedColor)
        }

        seekNoteSize.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val sizePercent = 50 + progress
                tvNoteSizeValue.text = "$sizePercent%"
                previewView.setNoteSizePercent(sizePercent)
                if (fromUser) settingsStore.saveNoteSizePercent(sizePercent)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        seekHitPosition.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val hitPos = 240 + progress
                tvHitPositionValue.text = hitPos.toString()
                previewView.setHitPosition(hitPos)
                if (fromUser) settingsStore.saveHitPosition(hitPos)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        seekPlayfieldZoom.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val zoomPercent = 50 + progress
                tvPlayfieldZoomValue.text = "$zoomPercent%"
                previewView.setPlayfieldZoomPercent(zoomPercent)
                if (fromUser) settingsStore.savePlayfieldZoomPercent(zoomPercent)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        seekLaneWidthOffset.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tvLaneWidthOffsetValue.text = "+${progress} px"
                previewView.setLaneWidthOffsetPx(progress)
                if (fromUser) settingsStore.saveLaneWidthOffsetPx(progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })
    }

    private fun selectKeyTab(keyIndex: Int) {
        selectedKeyIndex = keyIndex.coerceIn(0, 3)
        for (i in 0 until 4) {
            styleTabPill(keyButtons[i], keyLabels[i], selected = (i == selectedKeyIndex))
        }
        val activeColor = currentKeyColors[selectedKeyIndex]
        hsvColorPicker.setColor(activeColor)
        updateColorSwatch(activeColor)
    }

    private fun updateColorSwatch(color: Int) {
        viewColorSwatch.setBackgroundColor(color)
        tvKeyHexValue.text = String.format("#%06X", (0xFFFFFF and color))
    }

    private fun selectTab(tabIndex: Int) {
        panelAudioTab.visibility = if (tabIndex == 0) View.VISIBLE else View.GONE
        panelGameplayTab.visibility = if (tabIndex == 1) View.VISIBLE else View.GONE
        panelCustomSkinTab.visibility = if (tabIndex == 2) View.VISIBLE else View.GONE
        panelSkinLibraryTab.visibility = if (tabIndex == 3) View.VISIBLE else View.GONE

        styleTabPill(tabAudioBtn, tvTabAudio, selected = (tabIndex == 0))
        styleTabPill(tabGameplayBtn, tvTabGameplay, selected = (tabIndex == 1))
        styleTabPill(tabCustomSkinBtn, tvTabCustomSkin, selected = (tabIndex == 2 || tabIndex == 3))

        if (tabIndex == 2 || tabIndex == 3) {
            refreshSkinLibrary()
        }

        if (tabIndex == 2 && drawerLayout.isDrawerOpen(GravityCompat.START)) {
            previewView.startPreviewLoop()
            previewViewLibrary.stopPreviewLoop()
        } else if (tabIndex == 3 && drawerLayout.isDrawerOpen(GravityCompat.START)) {
            previewViewLibrary.startPreviewLoop()
            previewView.stopPreviewLoop()
        } else {
            previewView.stopPreviewLoop()
            previewViewLibrary.stopPreviewLoop()
        }
    }

    private fun selectNoteSkin(skin: NoteSkinType) {
        settingsStore.saveNoteSkin(skin)
        val defaultId = when (skin) {
            NoteSkinType.BAR -> Mania4KSkinRepository.DEFAULT_SKIN_BAR
            NoteSkinType.CIRCLE -> Mania4KSkinRepository.DEFAULT_SKIN_CIRCLE
            NoteSkinType.ARROW -> Mania4KSkinRepository.DEFAULT_SKIN_ARROW
        }
        CoroutineScope(Dispatchers.IO).launch {
            Mania4KSkinManager.setActiveSkin(context, defaultId)
            withContext(Dispatchers.Main) {
                refreshSkinLibrary()
                refreshState()
                previewView.setNoteSkin(skin)
                previewViewLibrary.setNoteSkin(skin)
                updateNoteSkinUi(skin)
            }
        }
    }

    private fun updateGameModeUi(mode: GameOrientationMode) {
        styleTabPill(btnModeLandscape, tvModeLandscape, mode == GameOrientationMode.LANDSCAPE)
        styleTabPill(btnModePortrait, tvModePortrait, mode == GameOrientationMode.PORTRAIT)
    }

    private fun updateRefreshRateToggleUi(hz: Int) {
        styleTabPill(btnHz60, tvHz60, hz == 60)
        styleTabPill(btnHz120, tvHz120, hz == 120)
    }

    private fun updateJudgmentDifficultyUi(mode: Int) {
        styleTabPill(btnJudgEasy, tvJudgEasy, mode == 0)
        styleTabPill(btnJudgNormal, tvJudgNormal, mode == 1)
        styleTabPill(btnJudgStrict, tvJudgStrict, mode == 2)
    }

    private fun updateNoteSkinUi(skin: NoteSkinType) {
        styleTabPill(btnSkinBar, tvSkinBar, skin == NoteSkinType.BAR)
        styleTabPill(btnSkinCircle, tvSkinCircle, skin == NoteSkinType.CIRCLE)
        styleTabPill(btnSkinArrow, tvSkinArrow, skin == NoteSkinType.ARROW)
    }

    private fun selectReceptorStyle(style: ReceptorStyleOverride) {
        settingsStore.saveReceptorStyle(style)
        state = state.copy(receptorStyle = style)
        updateReceptorStyleUi(style)
        previewView.invalidate()
        previewViewLibrary.invalidate()
    }

    private fun updateReceptorStyleUi(style: ReceptorStyleOverride) {
        styleTabPill(btnReceptorAuto, tvReceptorAuto, style == ReceptorStyleOverride.AUTO_OSK)
        styleTabPill(btnReceptorCircle, tvReceptorCircle, style == ReceptorStyleOverride.CIRCLE)
        styleTabPill(btnReceptorBar, tvReceptorBar, style == ReceptorStyleOverride.BAR)
        styleTabPill(btnReceptorArrow, tvReceptorArrow, style == ReceptorStyleOverride.ARROW)
    }

    private fun styleTabPill(pill: ShearedPillView, label: TextView, selected: Boolean) {
        if (selected) {
            pill.fillColor = Color.parseColor("#18243C")
            pill.strokeColor = Color.parseColor("#2CE6FF")
            pill.strokeWidthPx = 2f
            label.setTextColor(Color.parseColor("#2CE6FF"))
        } else {
            pill.fillColor = Color.parseColor("#121829")
            pill.strokeColor = Color.parseColor("#334155")
            pill.strokeWidthPx = 1.5f
            label.setTextColor(Color.parseColor("#9AA5C4"))
        }
        pill.invalidate()
    }

    private fun formatOffset(offsetMs: Int): String {
        return if (offsetMs > 0) "+${offsetMs} ms" else "$offsetMs ms"
    }

    /**
     * Attaches a horizontal swipe detector on the Song Select main surface so
     * swiping from the left side opens the 65% Options panel smoothly.
     */
    fun attachSwipeOpener(targetView: View) {
        val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                val startX = e1?.x ?: return false
                val dx = e2.x - startX
                val dy = e2.y - (e1.y)
                val leftZoneLimit = context.resources.displayMetrics.widthPixels * 0.35f

                if (startX <= leftZoneLimit && dx > 90f && abs(dx) > abs(dy) * 1.4f && velocityX > 300f) {
                    drawerLayout.openDrawer(GravityCompat.START)
                    return true
                }
                return false
            }
        })

        targetView.setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
            false
        }
    }

    fun isOpen(): Boolean = drawerLayout.isDrawerOpen(GravityCompat.START)

    fun open() {
        drawerLayout.openDrawer(GravityCompat.START)
    }

    fun close() {
        drawerLayout.closeDrawer(GravityCompat.START)
    }

    fun release() {
        previewView.stopPreviewLoop()
    }
}
