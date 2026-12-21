package com.jeffsukamakan.tweakdeck

import rikka.shizuku.Shizuku

object ShizukuExecutor {
    fun isReady(): Boolean =
        try { Shizuku.pingBinder() && Shizuku.checkSelfPermission() == 0 }
        catch (_: Throwable) { false }

    fun exec(cmd: String): String {
        val out = StringBuilder()
        try {
            val p = Shizuku.newProcess(arrayOf("sh", "-c", cmd), null, null)
            p.inputStream.bufferedReader().use { r -> out.append(r.readText()) }
            p.waitFor()
        } catch (e: Throwable) {
            out.append("ERR: ${e.message}")
        }
        return out.toString()
    }
}
