package com.example.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import androidx.compose.runtime.Immutable
import com.example.BuildConfig
import java.io.File
import java.security.MessageDigest

@Immutable
data class IntegrityReport(
    val packageValid: Boolean,
    val signaturePresent: Boolean,
    val signatureShortHash: String,
    val debuggerDetected: Boolean,
    val hookFrameworkDetected: Boolean,
    val installerLabel: String,
    val isReleaseHardened: Boolean,
    val isTampered: Boolean,
)

/**
 * Lightweight runtime anti-tamper & APK integrity verifier.
 * Protects against repackaging/cloning, debugger attachment, hooking frameworks,
 * and unsigned/corrupted installs — without requiring extra permissions or network calls.
 */
object AppIntegrityGuard {

    // XOR-encoded expected package name bytes (key 0x5A) to deter trivial static string edits.
    private val EXPECTED_PKG_XOR = intArrayOf(
        0x39, 0x35, 0x37, 0x74, 0x3B, 0x33, 0x29, 0x2E, 0x2F, 0x3E, 0x33, 0x35, 0x74,
        0x2D, 0x36, 0x23, 0x28, 0x33, 0x39, 0x29, 0x74, 0x2A, 0x3D, 0x3D, 0x2A, 0x23, 0x39,
    )
    private const val XOR_KEY = 0x5A

    private fun expectedPackageName(): String {
        val sb = StringBuilder(EXPECTED_PKG_XOR.size)
        for (b in EXPECTED_PKG_XOR) sb.append((b xor XOR_KEY).toChar())
        return sb.toString()
    }

    @Volatile
    private var cachedReport: IntegrityReport? = null

    fun verify(context: Context, forceRefresh: Boolean = false): IntegrityReport {
        if (!forceRefresh) cachedReport?.let { return it }

        val appCtx = context.applicationContext
        val pkgOk = appCtx.packageName == expectedPackageName()
        val certHash = computeSigningCertSha256(appCtx)
        val hasSig = certHash.isNotEmpty()
        val shortHash = if (certHash.length >= 12) {
            certHash.take(12).uppercase()
        } else {
            "UNKNOWN"
        }

        val isDebuggableFlag = (appCtx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val debuggerActive = (!BuildConfig.DEBUG && isDebuggableFlag) ||
            Debug.isDebuggerConnected() ||
            Debug.waitingForDebugger() ||
            (!BuildConfig.DEBUG && isTracerPidAttached())

        val hooked = detectHookFramework()
        val installer = detectInstallerLabel(appCtx)

        // In release builds, any package clone, missing signature, debugger/tracer, or hook triggers tamper flag.
        // In debug builds (e.g., local preview / emulator), never falsely block legitimate testing.
        val tampered = if (BuildConfig.DEBUG) {
            !pkgOk || !hasSig || hooked
        } else {
            !pkgOk || !hasSig || debuggerActive || hooked
        }

        val report = IntegrityReport(
            packageValid = pkgOk,
            signaturePresent = hasSig,
            signatureShortHash = shortHash,
            debuggerDetected = debuggerActive,
            hookFrameworkDetected = hooked,
            installerLabel = installer,
            isReleaseHardened = !BuildConfig.DEBUG,
            isTampered = tampered,
        )
        cachedReport = report
        return report
    }

    /**
     * Quick check safe to call on service startup; returns false only when active tampering
     * or APK cloning is detected in a production/release environment.
     */
    fun isSafeToRun(context: Context): Boolean {
        val report = verify(context)
        return BuildConfig.DEBUG || !report.isTampered
    }

    private fun computeSigningCertSha256(context: Context): String = runCatching {
        val pm = context.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = info.signingInfo ?: return@runCatching ""
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
            @Suppress("DEPRECATION")
            info.signatures
        }
        val first = signatures?.firstOrNull() ?: return@runCatching ""
        val digest = MessageDigest.getInstance("SHA-256").digest(first.toByteArray())
        buildString(digest.size * 2) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append(HEX_CHARS[v ushr 4])
                append(HEX_CHARS[v and 0x0F])
            }
        }
    }.getOrDefault("")

    private fun isTracerPidAttached(): Boolean = runCatching {
        val statusFile = File("/proc/self/status")
        if (!statusFile.canRead()) return@runCatching false
        statusFile.useLines { lines ->
            val tracerLine = lines.firstOrNull { it.startsWith("TracerPid:") } ?: return@useLines false
            val pid = tracerLine.substringAfter(":").trim().toIntOrNull() ?: 0
            pid > 0
        }
    }.getOrDefault(false)

    private fun detectHookFramework(): Boolean {
        // Check common runtime hooking classes cleanly via reflection (no invasive scans).
        val suspiciousClasses = arrayOf(
            "de.robv.android.xposed.XposedBridge",
            "com.saurik.substrate.MS\$2",
            "me.weishu.epic.art.Epic",
        )
        for (cls in suspiciousClasses) {
            val found = runCatching { Class.forName(cls) }.isSuccess
            if (found) return true
        }
        return false
    }

    private fun detectInstallerLabel(context: Context): String = runCatching {
        val pkg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getInstallerPackageName(context.packageName)
        }
        when (pkg) {
            "com.android.vending" -> "Google Play"
            "com.google.android.feedback" -> "Google"
            null -> "Direct / Local"
            else -> if (pkg.contains("packageinstaller", ignoreCase = true)) "Android Installer" else pkg.take(22)
        }
    }.getOrDefault("Local")

    private const val HEX_CHARS = "0123456789ABCDEF"
}
