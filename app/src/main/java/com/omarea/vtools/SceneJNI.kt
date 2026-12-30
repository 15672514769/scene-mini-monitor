package com.omarea.vtools

import java.io.BufferedReader
import java.io.File
import java.io.FileReader

class SceneJNI {
    fun getKernelPropLong(path: String): Long {
        return try {
            val f = File(path)
            if (!f.exists()) return -1
            val br: BufferedReader = BufferedReader(FileReader(f))
            val line = br.readLine()
            br.close()
            line?.trim()?.toLongOrNull() ?: -1
        } catch (ex: Exception) {
            -1
        }
    }
}
