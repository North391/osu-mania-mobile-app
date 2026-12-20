package com.example.mania4k.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import com.example.mania4k.R
import com.example.mania4k.data.stats.ManiaUserStats
import com.example.mania4k.data.stats.ManiaUserStatsRepository
import com.example.mania4k.data.stats.PlayerLevelCalculator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class PlayerDetailsDrawerController(
    private val scope: CoroutineScope,
    private val drawerLayout: DrawerLayout,
    private val drawerRoot: View,
    private val topWidgetRoot: View,
    private val statsRepo: ManiaUserStatsRepository
) {
    private val tvTopHeaderUsername: TextView = topWidgetRoot.findViewById(R.id.tvTopHeaderUsername)
    private val ivTopHeaderAvatar: ImageView = topWidgetRoot.findViewById(R.id.ivTopHeaderAvatar)

    private val ivDrawerAvatar: ImageView = drawerRoot.findViewById(R.id.ivDrawerAvatar)
    private val btnChangeAvatar: View = drawerRoot.findViewById(R.id.btnChangeAvatar)
    private val tvDrawerUsername: TextView = drawerRoot.findViewById(R.id.tvDrawerUsername)
    private val tvPlayerLevel: TextView = drawerRoot.findViewById(R.id.tvPlayerLevel)
    private val btnClosePlayerDrawer: View = drawerRoot.findViewById(R.id.btnClosePlayerDrawer)

    private val tvXpBarLevelTitle: TextView = drawerRoot.findViewById(R.id.tvXpBarLevelTitle)
    private val tvXpBarPercentage: TextView = drawerRoot.findViewById(R.id.tvXpBarPercentage)
    private val tvXpBarReadout: TextView = drawerRoot.findViewById(R.id.tvXpBarReadout)
    private val pbXpProgress: ProgressBar = drawerRoot.findViewById(R.id.pbXpProgress)

    private val tvStatTotalScore: TextView = drawerRoot.findViewById(R.id.tvStatTotalScore)
    private val tvStatAccuracy: TextView = drawerRoot.findViewById(R.id.tvStatAccuracy)
    private val tvStatPlayCount: TextView = drawerRoot.findViewById(R.id.tvStatPlayCount)

    private val tvGradeCountS: TextView = drawerRoot.findViewById(R.id.tvGradeCountS)
    private val tvGradeCountA: TextView = drawerRoot.findViewById(R.id.tvGradeCountA)
    private val tvGradeCountB: TextView = drawerRoot.findViewById(R.id.tvGradeCountB)

    private var xpAnimator: ValueAnimator? = null
    private var currentUsername: String = "Player1"

    var onRequestPickAvatar: (() -> Unit)? = null

    init {
        topWidgetRoot.setOnClickListener {
            open()
        }

        btnClosePlayerDrawer.setOnClickListener {
            close()
        }

        btnChangeAvatar.setOnClickListener {
            onRequestPickAvatar?.invoke()
        }

        tvDrawerUsername.setOnClickListener {
            showEditUsernameDialog(drawerRoot.context)
        }
    }

    fun showEditUsernameDialog(context: Context) {
        val input = EditText(context).apply {
            setText(currentUsername)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#7C88A8"))
            maxLines = 1
            isSingleLine = true
            setSelection(text.length)
            setPadding(48, 32, 48, 32)
        }

        val container = FrameLayout(context).apply {
            setPadding(40, 20, 40, 10)
            addView(input)
        }

        AlertDialog.Builder(context)
            .setTitle("Edit Username")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty()) {
                    statsRepo.saveUsername(newName)
                    refreshState()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun isOpen(): Boolean = drawerLayout.isDrawerOpen(GravityCompat.END)

    fun open() {
        refreshState()
        drawerLayout.openDrawer(GravityCompat.END)
    }

    fun close() {
        drawerLayout.closeDrawer(GravityCompat.END)
    }

    fun refreshState() {
        scope.launch {
            val stats = statsRepo.loadStats()
            bindStats(stats)
        }
    }

    private fun bindStats(stats: ManiaUserStats) {
        val levelProgress = PlayerLevelCalculator.calculateLevel(stats.totalScore)
        currentUsername = stats.username

        tvTopHeaderUsername.text = stats.username
        tvDrawerUsername.text = stats.username
        tvPlayerLevel.text = "LV. ${levelProgress.level}"

        tvXpBarLevelTitle.text = "LEVEL ${levelProgress.level}"
        tvXpBarPercentage.text = levelProgress.formattedPercentage
        tvXpBarReadout.text = "${levelProgress.formattedCurrentXp} / ${levelProgress.formattedRequiredXp} XP"

        // Smoothly animate progress bar from 0 to progressRatio on opening
        xpAnimator?.cancel()
        val targetVal = (levelProgress.progressRatio * 1000f).toInt().coerceIn(0, 1000)
        xpAnimator = ValueAnimator.ofInt(0, targetVal).apply {
            duration = 450L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                pbXpProgress.progress = anim.animatedValue as Int
            }
            start()
        }

        tvStatTotalScore.text = stats.formattedTotalScore
        tvStatAccuracy.text = stats.formattedAccuracy
        tvStatPlayCount.text = "${stats.playCount}"

        tvGradeCountS.text = "${stats.countS}"
        tvGradeCountA.text = "${stats.countA}"
        tvGradeCountB.text = "${stats.countB}"

        val path = stats.avatarPath
        if (!path.isNullOrBlank() && File(path).exists()) {
            val bmp = BitmapFactory.decodeFile(path)
            if (bmp != null) {
                ivTopHeaderAvatar.setImageBitmap(bmp)
                ivDrawerAvatar.setImageBitmap(bmp)
                return
            }
        }

        ivTopHeaderAvatar.setImageResource(R.mipmap.ic_launcher)
        ivDrawerAvatar.setImageResource(R.mipmap.ic_launcher)
    }

    fun onAvatarImagePicked(uri: Uri, context: Context) {
        scope.launch(Dispatchers.IO) {
            try {
                val targetFile = File(context.filesDir, "profile_avatar.png")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        input.copyTo(output)
                    }
                }
                statsRepo.saveAvatarPath(targetFile.absolutePath)
                val stats = statsRepo.loadStats()
                withContext(Dispatchers.Main) {
                    bindStats(stats)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}
