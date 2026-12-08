package com.togetha.map

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.google.zxing.client.android.R as ScannerResources
import kotlin.math.roundToInt

class PairingScannerActivity : CaptureActivity() {
    override fun initializeContent(): DecoratedBarcodeView {
        val root = FrameLayout(this)
        layoutInflater.inflate(ScannerResources.layout.zxing_capture, root, true)
        val spacing = (16 * resources.displayMetrics.density).roundToInt()
        val manual = Button(this).apply {
            isAllCaps = false
            text = "ввести код вручную"
            minHeight = spacing * 3
            setOnClickListener {
                setResult(Activity.RESULT_OK, Intent().putExtra(MANUAL_ENTRY, true))
                finish()
            }
        }
        val position = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        position.bottomMargin = spacing
        root.addView(manual, position)
        root.layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            if (position.bottomMargin != spacing + bottom) {
                position.bottomMargin = spacing + bottom
                manual.layoutParams = position
            }
            insets
        }
        setContentView(root)
        return root.findViewById(ScannerResources.id.zxing_barcode_scanner)
    }

    companion object {
        const val MANUAL_ENTRY = "com.togetha.map.MANUAL_PAIRING_CODE"
    }
}
