package com.freedom.transactions.wechat

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ceil
import android.graphics.Bitmap
import com.freedom.ocr.OcrLineResult

/** Light-theme message bubbles and OCR text in the same list-local pixel space. */
object WechatMessageParser {
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)
    private data class Line(val text: String, val box: Box)
    enum class Direction { OTHER, SELF }
    data class Message(val direction: Direction, val box: Box, val text: String)
    private data class Bubble(val direction: Direction, val box: Box)

    // Pixels are the full list region, row-major ARGB; line boxes are list-local.
    fun parse(bitmap: Bitmap, lines: List<OcrLineResult>): List<Message> {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val local = lines.mapNotNull { line ->
            val points = line.points
            if (line.text.isBlank() || points.size < 4 ||
                points.any { !it.first.isFinite() || !it.second.isFinite() }) return@mapNotNull null
            val box = Box(floor(points.minOf { it.first }).toInt(),
                floor(points.minOf { it.second }).toInt(),
                ceil(points.maxOf { it.first }).toInt(),
                ceil(points.maxOf { it.second }).toInt())
            if (box.left < 0 || box.top < 0 || box.right > width || box.bottom > height ||
                box.right <= box.left || box.bottom <= box.top) null else Line(line.text, box)
        }
        return parse(pixels, width, height, local)
    }

    private fun parse(pixels: IntArray, width: Int, height: Int, lines: List<Line>): List<Message> {
        require(width > 0 && height > 0 && width.toLong() * height == pixels.size.toLong())
        val bubbles = ArrayList<Bubble>()
        val scale = width / 720.0
        val visited = BooleanArray(pixels.size)
        val queue = IntArray(pixels.size)
        fun color(pixel: Int, rgb: Int): Boolean =
            abs((pixel shr 16 and 255) - (rgb shr 16 and 255)) <= 3 &&
            abs((pixel shr 8 and 255) - (rgb shr 8 and 255)) <= 3 &&
            abs((pixel and 255) - (rgb and 255)) <= 3
        for ((direction, rgb) in listOf(Direction.OTHER to 0xffffff, Direction.SELF to 0x95ec69)) {
            visited.fill(false)
            for (start in pixels.indices) {
                if (visited[start] || !color(pixels[start], rgb)) continue
                var head = 0
                var tail = 1
                queue[0] = start
                visited[start] = true
                var left = width
                var right = 0
                var top = height
                var bottom = 0
                while (head < tail) {
                    val index = queue[head++]
                    val x = index % width
                    val y = index / width
                    left = minOf(left, x)
                    right = maxOf(right, x + 1)
                    top = minOf(top, y)
                    bottom = maxOf(bottom, y + 1)
                    for (ny in maxOf(0, y - 1)..minOf(height - 1, y + 1)) {
                        for (nx in maxOf(0, x - 1)..minOf(width - 1, x + 1)) {
                            val next = ny * width + nx
                            if (!visited[next] && color(pixels[next], rgb)) {
                                visited[next] = true
                                queue[tail++] = next
                            }
                        }
                    }
                }
                val anchored = when (direction) {
                    Direction.OTHER -> left / scale in 100.0..125.0
                    Direction.SELF -> right / scale in 590.0..615.0
                }
                if (anchored && right - left >= 25 * scale &&
                    bottom - top >= 15 * scale && tail >= 400 * scale * scale) {
                    bubbles.add(Bubble(direction, Box(left, top, right, bottom)))
                }
            }
        }
        val grouped = Array(bubbles.size) { ArrayList<Line>() }
        for (line in lines) {
            val b = line.box
            val area = (b.right.toLong() - b.left) * (b.bottom.toLong() - b.top)
            var best = -1
            var ambiguous = false
            if (b.right > b.left && b.bottom > b.top) {
                for ((index, bubble) in bubbles.withIndex()) {
                    val c = bubble.box
                    val overlap = maxOf(0, minOf(b.right, c.right) - maxOf(b.left, c.left)).toLong() *
                        maxOf(0, minOf(b.bottom, c.bottom) - maxOf(b.top, c.top))
                    val score = overlap.toDouble() / area
                    if (score >= 0.7) {
                        if (best >= 0) ambiguous = true
                        best = index
                    }
                }
            }
            if (best >= 0 && !ambiguous) grouped[best].add(line)
        }
        val messages = bubbles.mapIndexedNotNull { index, bubble ->
            val group = grouped[index]
            if (group.isEmpty()) null else Message(bubble.direction, bubble.box,
                group.sortedWith(compareBy<Line> { it.box.top }.thenBy { it.box.left })
                    .joinToString("\n") { it.text })
        }.sortedWith(compareBy<Message> { it.box.top }.thenBy { it.box.left })
        // Collapse equal content only within this observation, preserving first occurrence.
        return messages.distinctBy { it.direction to it.text }
    }
}
