package com.cephaliclabs.graphtouch.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.geometry.PageMm
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/**
 * Debug-only rectified preview. Draws marker IDs and the Grid 01 overlay on a new ARGB
 * bitmap display copy; the canonical grayscale Mat used for scoring is never modified.
 */
object DebugRectifiedPreview {
    fun render(result: RectificationResult.Success): Bitmap {
        val source: Mat = result.canonicalPage
        require(
            source.cols() == CanonicalPage.WIDTH_PX &&
                source.rows() == CanonicalPage.HEIGHT_PX &&
                source.channels() == 1,
        ) {
            "Expected canonical ${CanonicalPage.WIDTH_PX}x${CanonicalPage.HEIGHT_PX} grayscale page"
        }

        val displayBitmap = createBitmap(
            source.cols(),
            source.rows(),
            Bitmap.Config.ARGB_8888,
        )
        val rgba = Mat()
        try {
            Imgproc.cvtColor(source, rgba, Imgproc.COLOR_GRAY2RGBA)
            Utils.matToBitmap(rgba, displayBitmap)
        } finally {
            rgba.release()
        }

        val canvas = Canvas(displayBitmap)
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.rgb(0, 190, 255)
        }
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = Color.rgb(255, 120, 0)
        }
        val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.rgb(255, 0, 200)
        }
        val labelBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(190, 0, 0, 0)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        val gridTopY = CanonicalPage.pageMmToRaster(
            PageMm(Grid01.GRID_LEFT_MM, Grid01.GRID_TOP_MM),
        ).y.toFloat()
        val gridBottomY = CanonicalPage.pageMmToRaster(
            PageMm(Grid01.GRID_LEFT_MM, Grid01.GRID_BOTTOM_MM),
        ).y.toFloat()
        val gridLeftX = CanonicalPage.pageMmToRaster(
            PageMm(Grid01.GRID_LEFT_MM, Grid01.GRID_TOP_MM),
        ).x.toFloat()
        val gridRightX = CanonicalPage.pageMmToRaster(
            PageMm(Grid01.GRID_RIGHT_MM, Grid01.GRID_TOP_MM),
        ).x.toFloat()

        for (gx in Grid01.MIN_GX..Grid01.MAX_GX) {
            val xmm = Grid01.ORIGIN_X_MM + Grid01.PITCH_MM * gx
            val x = CanonicalPage.pageMmToRaster(
                PageMm(xmm, Grid01.GRID_TOP_MM),
            ).x.toFloat()
            canvas.drawLine(
                x,
                gridTopY,
                x,
                gridBottomY,
                if (gx == 0) axisPaint else gridPaint,
            )
        }

        for (gy in Grid01.MIN_GY..Grid01.MAX_GY) {
            val ymm = Grid01.ORIGIN_Y_MM - Grid01.PITCH_MM * gy
            val y = CanonicalPage.pageMmToRaster(
                PageMm(Grid01.GRID_LEFT_MM, ymm),
            ).y.toFloat()
            canvas.drawLine(
                gridLeftX,
                y,
                gridRightX,
                y,
                if (gy == 0) axisPaint else gridPaint,
            )
        }

        for (markerId in Grid01.MARKER_IDS.sorted()) {
            val corners = Grid01.markerCorners(markerId).map(CanonicalPage::pageMmToRaster)
            val path = Path().apply {
                moveTo(corners.first().x.toFloat(), corners.first().y.toFloat())
                for (corner in corners.drop(1)) {
                    lineTo(corner.x.toFloat(), corner.y.toFloat())
                }
                close()
            }
            canvas.drawPath(path, markerPaint)

            val centre = CanonicalPage.pageMmToRaster(Grid01.markerCentre(markerId))
            val label = "ID $markerId"
            val textWidth = labelPaint.measureText(label)
            val baseline = centre.y.toFloat() + labelPaint.textSize / 3f
            canvas.drawRect(
                centre.x.toFloat() - textWidth / 2f - 6f,
                centre.y.toFloat() - labelPaint.textSize / 2f - 4f,
                centre.x.toFloat() + textWidth / 2f + 6f,
                centre.y.toFloat() + labelPaint.textSize / 2f + 4f,
                labelBackgroundPaint,
            )
            canvas.drawText(label, centre.x.toFloat(), baseline, labelPaint)
        }

        return displayBitmap
    }
}
