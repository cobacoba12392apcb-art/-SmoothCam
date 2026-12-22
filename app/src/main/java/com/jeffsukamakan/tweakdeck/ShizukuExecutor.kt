package com.jeffsukamakan.tweakdeck

import rikka.shizuku.Shizuku

object ShizukuExecutor {
    fun isReady(): Boolean =
        try { Shizuku.pingBinder() && Shizuku.checkSelfPermission() == 0 }
        catch (_: Throwable) { false }

    fun exec(cmd: String): String {
        val out = StringBuilder()
        try {
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            m.isAccessible = true
            val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            p.inputStream.bufferedReader().use { r -> out.append(r.readText()) }
            p.waitFor()
        } catch (e: Throwable) {
            out.append("ERR: ${e.message}")
        }
        return out.toString()
    }
}
