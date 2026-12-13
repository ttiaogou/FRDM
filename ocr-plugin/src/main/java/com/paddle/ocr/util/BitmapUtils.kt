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

package com.paddle.ocr.util

import com.paddle.ocr.engine.withOcrNativeResources

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc

internal object BitmapUtils {

    fun imdecodeBGR(imageBytes: ByteArray): Mat {
        return withOcrNativeResources {
            val encoded = own("ENCODED_IMAGE", MatOfByte(*imageBytes), Mat::release)
            val decoded = own("DECODED_IMAGE", Imgcodecs.imdecode(encoded, Imgcodecs.IMREAD_COLOR), Mat::release)
            transfer(decoded)
        }
    }

    fun bitmapToBGRMat(bitmap: Bitmap): Mat {
        return bitmapToMat(bitmap, Imgproc.COLOR_RGBA2BGR)
    }

    fun bitmapToRGBMat(bitmap: Bitmap): Mat {
        return bitmapToMat(bitmap, Imgproc.COLOR_RGBA2RGB)
    }

    fun bgrMatToBitmap(mat: Mat): Bitmap {
        return withOcrNativeResources {
            val rgba = own("BITMAP_RGBA", Mat(), Mat::release)
            Imgproc.cvtColor(mat, rgba, Imgproc.COLOR_BGR2RGBA)
            val bitmap = own("OUTPUT_BITMAP",
                Bitmap.createBitmap(rgba.cols(), rgba.rows(), Bitmap.Config.ARGB_8888), Bitmap::recycle)
            Utils.matToBitmap(rgba, bitmap)
            transfer(bitmap)
        }
    }

    private fun bitmapToMat(bitmap: Bitmap, colorConversionCode: Int): Mat {
        return withOcrNativeResources {
            val bmp = own("BITMAP_COPY", checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false)), Bitmap::recycle)
            val rgba = own("BITMAP_RGBA", Mat(bmp.height, bmp.width, CvType.CV_8UC4), Mat::release)
            val dst = own("CONVERTED_IMAGE", Mat(), Mat::release)
            Utils.bitmapToMat(bmp, rgba)
            Imgproc.cvtColor(rgba, dst, colorConversionCode)
            transfer(dst)
        }
    }
}
