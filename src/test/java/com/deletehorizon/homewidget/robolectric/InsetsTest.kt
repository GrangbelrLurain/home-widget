package com.deletehorizon.homewidget.robolectric

import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.ui.AllAppsActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35])
class InsetsTest {

    private fun insets(
        bars: Insets,
        cutout: Insets,
        imeBottom: Int,
    ): WindowInsetsCompat =
        WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), bars)
            .setInsets(WindowInsetsCompat.Type.displayCutout(), cutout)
            .setInsets(
                WindowInsetsCompat.Type.ime(),
                Insets.of(0, 0, 0, imeBottom),
            )
            .build()

    @Test
    fun imeInsetPadsBottomByLargestValueAndBarsCutoutPadSides() {
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        val root = activity.findViewById<View>(R.id.all_apps_root)
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom

        // Keyboard up: bottom padding grows by the IME inset (the
        // largest of bars/cutout/ime), sides add bars + cutout to the
        // existing padding, top takes the larger of bars and cutout.
        ViewCompat.dispatchApplyWindowInsets(
            root,
            insets(
                bars = Insets.of(5, 11, 7, 13),
                cutout = Insets.of(3, 20, 4, 17),
                imeBottom = 300,
            ),
        )
        assertEquals(baseLeft + 5 + 3, root.paddingLeft)
        assertEquals(baseTop + 20, root.paddingTop)
        assertEquals(baseRight + 7 + 4, root.paddingRight)
        assertEquals(baseBottom + 300, root.paddingBottom)

        // Keyboard down again: the bottom padding shrinks back to the
        // larger of the bar and cutout bottom insets.
        ViewCompat.dispatchApplyWindowInsets(
            root,
            insets(
                bars = Insets.of(5, 11, 7, 13),
                cutout = Insets.of(3, 20, 4, 17),
                imeBottom = 0,
            ),
        )
        assertEquals(baseBottom + 17, root.paddingBottom)
    }
}
