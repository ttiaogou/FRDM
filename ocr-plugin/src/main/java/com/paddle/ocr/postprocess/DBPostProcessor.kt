// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

// Freedom adaptation: exception-safe native ownership; original OCR algorithm retained.

package com.paddle.ocr.postprocess

import com.paddle.ocr.engine.withOcrNativeResources

import android.graphics.PointF
import com.paddle.ocr.model.OCRBox
import com.paddle.ocr.util.MathUtils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

internal object DBPostProcessor {
    private const val MIN_SIZE_BEFORE_UNCLIP = 3f
    private const val MIN_SIZE_AFTER_UNCLIP = 5f

    fun process(
        pred: FloatArray,
        predShape: LongArray,
        thresh: Float,
        boxThresh: Float,
        unclipRatio: Float,
        maxCandidates: Int,
        useDilation: Boolean,
        scoreMode: String,
        boxType: String,
        originalH: Int,
        originalW: Int,
    ): List<OCRBox> = withOcrNativeResources {
        require(boxType == "quad") { "Only DBPostProcess box_type=quad is supported" }

        val pH = predShape[2].toInt()
        val pW = predShape[3].toInt()
        val scaleX = originalW.toDouble() / pW
        val scaleY = originalH.toDouble() / pH
        val normalizedScoreMode = scoreMode.lowercase()

        val rawProb = own("DETECTION_PROBABILITY", Mat(pH, pW, CvType.CV_32FC1), Mat::release)
        val mask = own("DETECTION_MASK", Mat(pH, pW, CvType.CV_8UC1), Mat::release)
        val contours = mutableListOf<MatOfPoint>()
        val hierarchy = own("DETECTION_HIERARCHY", Mat(), Mat::release)
        rawProb.put(0, 0, pred)
        val threshMat = own("DETECTION_THRESHOLD", Mat(), Mat::release)
        Imgproc.threshold(rawProb, threshMat, thresh.toDouble(), 255.0, Imgproc.THRESH_BINARY)
        threshMat.convertTo(mask, CvType.CV_8UC1)
        release(threshMat)

        val contourMask = if (useDilation) {
            val kernel = own("DETECTION_DILATION_KERNEL", Mat.ones(2, 2, CvType.CV_8UC1), Mat::release)
            val dilated = own("DETECTION_DILATED_MASK", Mat(), Mat::release)
            Imgproc.dilate(mask, dilated, kernel)
            release(kernel)
            dilated
        } else {
            mask
        }

        try {
            Imgproc.findContours(contourMask, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        } finally {
            contours.forEachIndexed { index, contour -> own("DETECTION_CONTOUR_$index", contour, Mat::release) }
        }
        val boxes = mutableListOf<OCRBox>()
        val numContours = minOf(contours.size, maxCandidates)
        for (index in 0 until numContours) {
            val contour = contours[index]
            val contour2f = own("DETECTION_CONTOUR_POINTS", MatOfPoint2f(*contour.toArray()), Mat::release)
            val rect = Imgproc.minAreaRect(contour2f)
            release(contour2f)
            val sside = minOf(rect.size.width, rect.size.height)
            if (sside < MIN_SIZE_BEFORE_UNCLIP) continue

            val rectPoints = Array(4) { Point() }
            rect.points(rectPoints)
            val orderedPoints = QuadGeometry.orderMinAreaRectPoints(rectPoints)
            val score = if (normalizedScoreMode == "slow") {
                computeBoxScore(rawProb, contour.toList())
            } else {
                computeBoxScore(rawProb, orderedPoints)
            }
            if (score < boxThresh) continue

            val expandedPts = PolygonUnclip.unclip(orderedPoints, unclipRatio)
            val expanded2f = own("DETECTION_EXPANDED_POINTS", MatOfPoint2f(), Mat::release)
            expanded2f.fromList(expandedPts)
            val expandedRect = Imgproc.minAreaRect(expanded2f)
            release(expanded2f)
            val sside2 = minOf(expandedRect.size.width, expandedRect.size.height)
            if (sside2 < MIN_SIZE_AFTER_UNCLIP) continue

            val expandedBox = Array(4) { Point() }
            expandedRect.points(expandedBox)
            val ePts = QuadGeometry.orderMinAreaRectPoints(expandedBox)
            val scaled = listOf(
                scalePoint(ePts[0], scaleX, scaleY, originalW, originalH),
                scalePoint(ePts[1], scaleX, scaleY, originalW, originalH),
                scalePoint(ePts[2], scaleX, scaleY, originalW, originalH),
                scalePoint(ePts[3], scaleX, scaleY, originalW, originalH),
            )

            val boxW = kotlin.math.hypot(
                scaled[1].x - scaled[0].x,
                scaled[1].y - scaled[0].y,
            )
            val boxH = kotlin.math.hypot(
                scaled[3].x - scaled[0].x,
                scaled[3].y - scaled[0].y,
            )
            if (boxW <= 3 || boxH <= 3) continue

            boxes.add(OCRBox(points = scaled))
        }
        boxes
    }

    private fun scalePoint(
        point: Point,
        scaleX: Double,
        scaleY: Double,
        originalW: Int,
        originalH: Int,
    ): PointF {
        return PointF(
            MathUtils.roundHalfToEven(point.x * scaleX).coerceIn(0, originalW).toFloat(),
            MathUtils.roundHalfToEven(point.y * scaleY).coerceIn(0, originalH).toFloat(),
        )
    }

    private fun computeBoxScore(probMap: Mat, points: List<Point>): Float {
        if (points.isEmpty()) return 0f
        return withOcrNativeResources {
            val h = probMap.rows()
            val w = probMap.cols()
            val xmin = points.minOf { kotlin.math.floor(it.x).toInt() }.coerceIn(0, w - 1)
            val xmax = points.maxOf { kotlin.math.ceil(it.x).toInt() }.coerceIn(0, w - 1)
            val ymin = points.minOf { kotlin.math.floor(it.y).toInt() }.coerceIn(0, h - 1)
            val ymax = points.maxOf { kotlin.math.ceil(it.y).toInt() }.coerceIn(0, h - 1)

            val mask = own("BOX_SCORE_MASK", Mat(ymax - ymin + 1, xmax - xmin + 1, CvType.CV_8UC1, Scalar(0.0)), Mat::release)
            val pts = own("BOX_SCORE_POINTS", MatOfPoint(), Mat::release).apply {
                fromList(
                    points.map { Point((it.x - xmin).toInt().toDouble(), (it.y - ymin).toInt().toDouble()) }
                )
            }
            Imgproc.fillPoly(mask, mutableListOf(pts), Scalar(1.0))

            val roi = own("BOX_SCORE_ROI", probMap.submat(ymin, ymax + 1, xmin, xmax + 1), Mat::release)
            val mean = Core.mean(roi, mask)
            mean.`val`[0].toFloat()
        }
    }
}
