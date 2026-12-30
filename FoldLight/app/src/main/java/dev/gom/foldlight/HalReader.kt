package dev.gom.foldlight

import android.os.IBinder
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/** Constructed by Shizuku in a short-lived, non-daemon user service.
 * Fixed arguments only. No caller-supplied commands or file paths. */
class HalReader : IHalFeed.Stub() {
    private val running=AtomicBoolean()
    @Volatile private var process:Process?=null
    private val death=IBinder.DeathRecipient { destroy() }

    override fun start(client:IHalListener) {
        if (!running.compareAndSet(false,true)) return
        Thread({
            try {
                client.asBinder().linkToDeath(death,0)
                val window=HalWindow(SystemClock.elapsedRealtimeNanos())
                val child=ProcessBuilder("/system/bin/logcat","-b","main","-b","system","-v","raw","-T","1",
                    "-e","folding_angle|lid_angle_fusion","-s","sensors-hal:I")
                    .redirectErrorStream(true).start()
                process=child
                if (!running.get()) { child.destroy(); return@Thread }
                client.onState(1)
                child.inputStream.bufferedReader().use { input ->
                    while (running.get()) {
                        val line=input.readLine() ?: break
                        val value=HalParser.parse(line) ?: continue
                        if (window.accept(value,SystemClock.elapsedRealtimeNanos())) {
                            client.onSample(value.ns,value.channel,value.degrees)
                        }
                    }
                }
            } catch (_:Exception) {
                // No raw logs, user data, or exception payloads leave this process.
            } finally {
                process?.destroy()
                if (running.getAndSet(false)) runCatching { client.onState(-1) }
                runCatching { client.asBinder().unlinkToDeath(death,0) }
                exitProcess(0)
            }
        },"FoldLight-angle").start()
    }
    override fun destroy() {
        running.set(false)
        process?.destroy()
        exitProcess(0)
    }
}
