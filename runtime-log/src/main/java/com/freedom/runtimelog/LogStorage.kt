package com.freedom.runtimelog

import java.io.File
import java.io.IOException

internal class LogStorage(private val directory: File) {
    fun append(record: LogRecord) {
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Cannot create runtime log directory")
        }
        File(directory, "runtime.jsonl").appendText(record.jsonLine() + "\n", Charsets.UTF_8)
    }
}
