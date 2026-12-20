package com.v2ray.ang.core

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Manages the lifecycle of the bundled standalone legacy Xray-core binary (`libxray_legacy.so`).
 * Used when the user explicitly selects the legacy core in Settings to roll back from the latest
 * Libv2ray core.
 */
internal class LegacyXrayRunner {

    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var process: Process? = null
    private var logDrainJob: Job? = null
    private var configFile: File? = null

    fun isRunning(): Boolean {
        return process?.isAlive == true
    }

    @Throws(Exception::class)
    fun start(context: Context, configJson: String) {
        stop()

        val binaryFile = binaryFile(context)
        if (!binaryFile.exists() || !binaryFile.isFile) {
            error("Legacy Xray binary is not available on this device ABI")
        }

        val targetConfig = File(context.filesDir, CONFIG_FILE_NAME)
        writePrivateConfig(targetConfig, configJson)

        val assetPath = Utils.userAssetPath(context)
        val startedProcess = try {
            val builder = ProcessBuilder(
                binaryFile.absolutePath,
                "run",
                "-c",
                targetConfig.absolutePath
            ).redirectErrorStream(true)

            builder.environment()["XRAY_LOCATION_ASSET"] = assetPath
            builder.environment()["XRAY_LOCATION_CERT"] = assetPath
            builder.start()
        } catch (e: Exception) {
            deleteQuietly(targetConfig)
            LogUtil.e(AppConfig.TAG, "LegacyXrayRunner: Failed to launch legacy core", e)
            throw e
        }

        val recentErrors = ArrayDeque<String>(MAX_STARTUP_LOG_LINES)
        val drainJob = ioScope.launch {
            try {
                BufferedReader(InputStreamReader(startedProcess.inputStream)).useLines { lines ->
                    lines.forEach { line ->
                        synchronized(recentErrors) {
                            if (recentErrors.size >= MAX_STARTUP_LOG_LINES) {
                                recentErrors.removeFirst()
                            }
                            recentErrors.addLast(line.take(240))
                        }
                    }
                }
            } catch (e: Exception) {
                LogUtil.d(AppConfig.TAG, "LegacyXrayRunner: Output stream closed: ${e.javaClass.simpleName}")
            }
        }

        synchronized(lock) {
            process = startedProcess
            logDrainJob = drainJob
            configFile = targetConfig
        }

        // Wait briefly to catch immediate startup failures (invalid config / port in use).
        val exitedEarly = startedProcess.waitFor(STARTUP_CHECK_MS, TimeUnit.MILLISECONDS)
        if (exitedEarly) {
            val exitCode = runCatching { startedProcess.exitValue() }.getOrDefault(-1)
            val tail = synchronized(recentErrors) { recentErrors.joinToString(" | ") }
            stop()
            val detail = if (tail.isNotBlank()) tail else "exit code $exitCode"
            error("Legacy Xray core exited during startup: $detail")
        }

        LogUtil.i(AppConfig.TAG, "LegacyXrayRunner: Started legacy Xray ${XrayCoreSelection.LEGACY_VERSION_LABEL}")
    }

    fun stop() {
        val procToStop: Process?
        val jobToCancel: Job?
        val fileToDelete: File?

        synchronized(lock) {
            procToStop = process
            jobToCancel = logDrainJob
            fileToDelete = configFile
            process = null
            logDrainJob = null
            configFile = null
        }

        if (procToStop != null) {
            try {
                procToStop.destroy()
                if (!procToStop.waitFor(STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    procToStop.destroyForcibly()
                    procToStop.waitFor(FORCE_STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                }
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                runCatching { procToStop.destroyForcibly() }
            } catch (e: Exception) {
                LogUtil.w(AppConfig.TAG, "LegacyXrayRunner: Error stopping legacy core", e)
            }
        }

        jobToCancel?.cancel()
        if (fileToDelete != null) {
            deleteQuietly(fileToDelete)
        }
    }

    /**
     * Measures HTTP delay through the running legacy core's local SOCKS5 inbound.
     * Returns elapsed milliseconds on success, or -1 if the probe fails.
     */
    fun measureDelay(socksPort: Int, testUrl: String): Long {
        if (!isRunning()) return -1L
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(AppConfig.LOOPBACK, socksPort))
        var connection: HttpURLConnection? = null
        return try {
            val startNs = System.nanoTime()
            connection = (URL(testUrl).openConnection(proxy) as HttpURLConnection).apply {
                connectTimeout = DELAY_TIMEOUT_MS
                readTimeout = DELAY_TIMEOUT_MS
                instanceFollowRedirects = false
                requestMethod = "GET"
                useCaches = false
            }
            val code = connection.responseCode
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
            if (code in 200..399) elapsedMs.coerceAtLeast(1L) else -1L
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "LegacyXrayRunner: Delay probe failed: ${e.javaClass.simpleName}")
            -1L
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    private fun writePrivateConfig(file: File, configJson: String) {
        file.parentFile?.mkdirs()
        file.writeText(configJson, Charsets.UTF_8)
        file.setReadable(false, false)
        file.setReadable(true, true)
        file.setWritable(false, false)
        file.setWritable(true, true)
    }

    private fun deleteQuietly(file: File) {
        try {
            if (file.exists()) {
                file.delete()
            }
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "LegacyXrayRunner: Failed to delete temp config", e)
        }
    }

    companion object {
        private const val CONFIG_FILE_NAME = "xray_legacy_config.json"
        private const val STARTUP_CHECK_MS = 350L
        private const val STOP_TIMEOUT_MS = 800L
        private const val FORCE_STOP_TIMEOUT_MS = 400L
        private const val DELAY_TIMEOUT_MS = 10_000
        private const val MAX_STARTUP_LOG_LINES = 8

        fun binaryFile(context: Context): File {
            return File(context.applicationInfo.nativeLibraryDir, XrayCoreSelection.LEGACY_BINARY_NAME)
        }

        fun isAvailable(context: Context): Boolean {
            return try {
                val file = binaryFile(context)
                file.exists() && file.isFile
            } catch (_: Exception) {
                false
            }
        }
    }
}
