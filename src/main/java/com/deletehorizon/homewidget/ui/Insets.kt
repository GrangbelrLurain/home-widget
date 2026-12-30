package com.deletehorizon.homewidget.ui

import android.app.Activity
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import kotlin.math.max

/**
 * Edge-to-edge: content draws behind the system bars with matching
 * padding. The IME is folded in as well: with decorFitsSystemWindows
 * off, a plain adjustResize does not shrink the window, so the bottom
 * padding must grow by the taller of the system bars, the display
 * cutout and the keyboard -- otherwise the keyboard covers content
 * pinned to the bottom (the picker's 완료 button). On the other sides
 * the larger of the bar and cutout insets is added to the existing
 * padding (they overlap rather than stack).
 */
fun Activity.applyEdgeToEdgeInsets(root: View) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    val baseLeft = root.paddingLeft
    val baseTop = root.paddingTop
    val baseRight = root.paddingRight
    val baseBottom = root.paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        view.updatePadding(
            left = baseLeft + max(bars.left, cutout.left),
            top = baseTop + max(bars.top, cutout.top),
            right = baseRight + max(bars.right, cutout.right),
            bottom = baseBottom + maxOf(bars.bottom, cutout.bottom, ime.bottom),
        )
        insets
    }
}
