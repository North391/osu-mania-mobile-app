package com.example.mania4k

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.example.mania4k.skin.Mania4KSkinManager
import com.example.mania4k.skin.Mania4KSkinRepository
import com.example.mania4k.skin.SkinMetadata
import com.example.mania4k.ui.widget.ShearedPillView
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

class ManiaSettingsActivity : AppCompatActivity() {

    private lateinit var tvScrollSpeedValue: TextView
    private lateinit var tvAudioOffsetValue: TextView
    private lateinit var tvBgDimValue: TextView

    private lateinit var seekScrollSpeed: SeekBar
    private lateinit var seekAudioOffset: SeekBar
    private lateinit var seekBgDim: SeekBar

    private lateinit var previewStrip: ManiaPreviewStripView
    private lateinit var tabSkinSelector: TabLayout
    private lateinit var tabPlayOrientation: TabLayout
    private lateinit var containerCustomSkins: LinearLayout

    private lateinit var skinRepo: Mania4KSkinRepository

    private var currentScrollSpeed: Float = ManiaSettingsPrefs.DEFAULT_SCROLL_SPEED
    private var currentAudioOffsetMs: Long = ManiaSettingsPrefs.DEFAULT_AUDIO_OFFSET_MS
    private var currentBgDimPercent: Int = ManiaSettingsPrefs.DEFAULT_BG_DIM_PERCENT
    private var currentSkinType: ManiaSkinType = ManiaSkinType.BAR
    private var currentOrientation: ManiaPlayOrientation = ManiaPlayOrientation.PORTRAIT

    private val pickOskLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        importOskSkinUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        hideSystemBars()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mania_settings)

        skinRepo = Mania4KSkinRepository(this)

        tvScrollSpeedValue = findViewById(R.id.tvScrollSpeedValue)
        tvAudioOffsetValue = findViewById(R.id.tvAudioOffsetValue)
        tvBgDimValue = findViewById(R.id.tvBgDimValue)

        seekScrollSpeed = findViewById(R.id.seekScrollSpeed)
        seekAudioOffset = findViewById(R.id.seekAudioOffset)
        seekBgDim = findViewById(R.id.seekBgDim)

        previewStrip = findViewById(R.id.previewStrip)
        tabSkinSelector = findViewById(R.id.tabSkinSelector)
        tabPlayOrientation = findViewById(R.id.tabPlayOrientation)
        containerCustomSkins = findViewById(R.id.containerCustomSkins)

        findViewById<ShearedPillView>(R.id.btnImportOsk)?.setOnClickListener {
            pickOskLauncher.launch(
                arrayOf(
                    "*/*",
                    "application/octet-stream",
                    "application/zip",
                    "application/x-zip-compressed"
                )
            )
        }

        ManiaPlayOrientation.entries.forEach { mode ->
            tabPlayOrientation.addTab(
                tabPlayOrientation.newTab().setText(mode.displayName).setTag(mode)
            )
        }

        tabPlayOrientation.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                currentOrientation = tab.tag as? ManiaPlayOrientation ?: return
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        ManiaSkinType.entries.forEach { skin ->
            tabSkinSelector.addTab(tabSkinSelector.newTab().setText(skin.displayName).setTag(skin))
        }

        tabSkinSelector.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val selected = tab.tag as? ManiaSkinType ?: return
                currentSkinType = selected
                previewStrip.setSkinType(selected)

                lifecycleScope.launch(Dispatchers.IO) {
                    Mania4KSkinManager.setActiveSkin(this@ManiaSettingsActivity, selected.id)
                }
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        val loaded = ManiaSettingsPrefs.load(this)
        applyValuesToUi(
            loaded.scrollSpeedPxPerMs,
            loaded.audioOffsetMs,
            loaded.backgroundDimPercent,
            loaded.skinType,
            loaded.playOrientation
        )

        seekScrollSpeed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                currentScrollSpeed = 0.40f + progress * 0.05f
                previewStrip.scrollSpeedPxPerMs = currentScrollSpeed
                updateLabels()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        seekAudioOffset.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                currentAudioOffsetMs = -250L + progress * 5L
                updateLabels()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        seekBgDim.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                currentBgDimPercent = progress * 5
                previewStrip.backgroundDimAlpha = currentBgDimPercent / 100f
                updateLabels()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        findViewById<Button>(R.id.btnResetDefaults).setOnClickListener {
            val defaults = ManiaSettingsPrefs.resetDefaults(this)
            applyValuesToUi(
                defaults.scrollSpeedPxPerMs,
                defaults.audioOffsetMs,
                defaults.backgroundDimPercent,
                defaults.skinType,
                defaults.playOrientation
            )
        }

        findViewById<Button>(R.id.btnSaveAndBack).setOnClickListener {
            ManiaSettingsPrefs.save(
                this,
                Mania4KSettings(
                    scrollSpeedPxPerMs = currentScrollSpeed,
                    audioOffsetMs = currentAudioOffsetMs,
                    backgroundDimPercent = currentBgDimPercent,
                    skinType = currentSkinType,
                    playOrientation = currentOrientation
                )
            )
            finish()
        }

        reloadSkinsList()
    }

    private fun importOskSkinUri(uri: Uri) {
        Toast.makeText(this, "Importing .osk skin...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch(Dispatchers.IO) {
            val result = skinRepo.importSkinFromUri(uri, contentResolver)
            withContext(Dispatchers.Main) {
                if (result.is4KSupported) {
                    Toast.makeText(
                        this@ManiaSettingsActivity,
                        "Skin \"${result.metadata.name}\" imported!",
                        Toast.LENGTH_LONG
                    ).show()
                    Mania4KSkinManager.loadActiveSkin(this@ManiaSettingsActivity)
                    reloadSkinsList()
                } else {
                    Toast.makeText(
                        this@ManiaSettingsActivity,
                        result.errorMessage ?: "Skin does not support 4K mode",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun reloadSkinsList() {
        lifecycleScope.launch(Dispatchers.IO) {
            val allSkins = skinRepo.getAllSkins()
            val activeId = skinRepo.getActiveSkinId()

            withContext(Dispatchers.Main) {
                containerCustomSkins.removeAllViews()
                val density = resources.displayMetrics.density

                val customOnly = allSkins.filter {
                    it.id != Mania4KSkinRepository.DEFAULT_SKIN_BAR &&
                        it.id != Mania4KSkinRepository.DEFAULT_SKIN_CIRCLE &&
                        it.id != Mania4KSkinRepository.DEFAULT_SKIN_ARROW
                }

                for (skin in customOnly) {
                    val isActive = skin.id == activeId

                    val card = ShearedPillView(this@ManiaSettingsActivity).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply {
                            bottomMargin = (8 * density).toInt()
                        }
                        shearXFactor = 0f
                        cornerRadiusPx = 12 * density
                        fillColor = if (isActive) Color.parseColor("#E6121829") else Color.parseColor("#CC121829")
                        strokeColor = if (isActive) Color.parseColor("#2CE6FF") else Color.parseColor("#212C44")
                        strokeWidthPx = if (isActive) 2.5f else 1.2f
                    }

                    val row = LinearLayout(this@ManiaSettingsActivity).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding((16 * density).toInt(), (10 * density).toInt(), (16 * density).toInt(), (10 * density).toInt())
                    }

                    val infoCol = LinearLayout(this@ManiaSettingsActivity).apply {
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        orientation = LinearLayout.VERTICAL
                    }

                    val titleTv = TextView(this@ManiaSettingsActivity).apply {
                        text = skin.name
                        setTextColor(Color.WHITE)
                        textSize = 15f
                        setTypeface(typeface, Typeface.BOLD)
                    }

                    val authorTv = TextView(this@ManiaSettingsActivity).apply {
                        text = "Author: ${skin.author}  •  ${if (skin.is4KSupported) "4K Supported" else "Unsupported"}"
                        setTextColor(if (skin.is4KSupported) Color.parseColor("#2CE6FF") else Color.parseColor("#F43F5E"))
                        textSize = 12f
                    }

                    infoCol.addView(titleTv)
                    infoCol.addView(authorTv)
                    row.addView(infoCol)

                    val btnApply = ShearedPillView(this@ManiaSettingsActivity).apply {
                        layoutParams = LinearLayout.LayoutParams((72 * density).toInt(), (32 * density).toInt()).apply {
                            marginEnd = (6 * density).toInt()
                        }
                        shearXFactor = 0f
                        cornerRadiusPx = 16 * density
                        fillColor = if (isActive) Color.parseColor("#332CE6FF") else Color.parseColor("#22161F33")
                        strokeColor = Color.parseColor("#2CE6FF")
                        strokeWidthPx = 1f
                    }
                    val applyTv = TextView(this@ManiaSettingsActivity).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        gravity = Gravity.CENTER
                        text = if (isActive) "ACTIVE" else "APPLY"
                        setTextColor(Color.parseColor("#2CE6FF"))
                        textSize = 11f
                        setTypeface(typeface, Typeface.BOLD)
                    }
                    btnApply.addView(applyTv)
                    btnApply.setOnClickListener {
                        lifecycleScope.launch(Dispatchers.IO) {
                            Mania4KSkinManager.setActiveSkin(this@ManiaSettingsActivity, skin.id)
                            withContext(Dispatchers.Main) {
                                reloadSkinsList()
                            }
                        }
                    }
                    row.addView(btnApply)

                    val btnDelete = ShearedPillView(this@ManiaSettingsActivity).apply {
                        layoutParams = LinearLayout.LayoutParams((36 * density).toInt(), (32 * density).toInt())
                        shearXFactor = 0f
                        cornerRadiusPx = 16 * density
                        fillColor = Color.parseColor("#22F43F5E")
                        strokeColor = Color.parseColor("#F43F5E")
                        strokeWidthPx = 1f
                    }
                    val deleteTv = TextView(this@ManiaSettingsActivity).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        gravity = Gravity.CENTER
                        text = "X"
                        setTextColor(Color.parseColor("#F43F5E"))
                        textSize = 12f
                        setTypeface(typeface, Typeface.BOLD)
                    }
                    btnDelete.addView(deleteTv)
                    btnDelete.setOnClickListener {
                        lifecycleScope.launch(Dispatchers.IO) {
                            skinRepo.deleteSkin(skin.id)
                            Mania4KSkinManager.loadActiveSkin(this@ManiaSettingsActivity)
                            withContext(Dispatchers.Main) {
                                reloadSkinsList()
                            }
                        }
                    }
                    row.addView(btnDelete)

                    card.addView(row)
                    containerCustomSkins.addView(card)
                }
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

    override fun onResume() {
        super.onResume()
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    private fun applyValuesToUi(
        scrollSpeed: Float,
        audioOffsetMs: Long,
        bgDimPercent: Int,
        skinType: ManiaSkinType,
        playOrientation: ManiaPlayOrientation
    ) {
        currentScrollSpeed = scrollSpeed.coerceIn(0.40f, 3.50f)
        currentAudioOffsetMs = audioOffsetMs.coerceIn(-250L, 250L)
        currentBgDimPercent = bgDimPercent.coerceIn(0, 95)
        currentSkinType = skinType
        currentOrientation = playOrientation

        seekScrollSpeed.progress = ((currentScrollSpeed - 0.40f) / 0.05f).roundToInt().coerceIn(0, 62)
        seekAudioOffset.progress = ((currentAudioOffsetMs + 250L) / 5L).toInt().coerceIn(0, 100)
        seekBgDim.progress = (currentBgDimPercent / 5).coerceIn(0, 19)

        val savedModeIndex = ManiaPlayOrientation.entries.indexOf(playOrientation).coerceAtLeast(0)
        tabPlayOrientation.getTabAt(savedModeIndex)?.select()

        val savedIndex = ManiaSkinType.entries.indexOf(skinType).coerceAtLeast(0)
        tabSkinSelector.getTabAt(savedIndex)?.select()

        previewStrip.scrollSpeedPxPerMs = currentScrollSpeed
        previewStrip.backgroundDimAlpha = currentBgDimPercent / 100f
        previewStrip.setSkinType(skinType)

        updateLabels()
    }

    private fun updateLabels() {
        tvScrollSpeedValue.text = String.format(Locale.US, "%.2f px/ms", currentScrollSpeed)
        val sign = if (currentAudioOffsetMs > 0) "+" else ""
        tvAudioOffsetValue.text = "$sign${currentAudioOffsetMs} ms"
        tvBgDimValue.text = "$currentBgDimPercent%"
    }
}
