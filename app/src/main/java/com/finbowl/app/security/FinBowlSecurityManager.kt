package com.finbowl.app.security

import android.content.Context
import android.os.Process
import android.util.Log
import com.finbowl.app.JellyfinAccountManager
import com.finbowl.app.JellyfinController
import java.io.File
import java.io.FileInputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Security, identity, and orphan-process hygiene manager for FinBowl's Jellyfin server.
 */
object FinBowlSecurityManager {

    private const val TAG = "FinBowlSecurityManager"
    const val JELLYFIN_PORT = 8096

    data class JellyfinUserRecord(
        val username: String,
        val hasPassword: Boolean,
        val storedHash: String?,
        val knownPlaintextPassword: String?,
        val isAdmin: Boolean,
        val lastLoginDate: String?,
        val lastActivityDate: String?,
        val invalidLoginAttempts: Int
    )

    data class ServiceSecurityProfile(
        val serviceId: String,
        val displayName: String,
        val defaultPort: Int,
        val defaultPath: String,
        val authMode: String,
        val roleDescription: String
    )

    data class ZombiePortStatus(
        val port: Int,
        val serviceId: String,
        val serviceName: String,
        val isOccupied: Boolean,
        val isManagedOnline: Boolean,
        val isZombieConflict: Boolean
    )

    private val SERVICE_PROFILES = listOf(
        ServiceSecurityProfile(
            serviceId = "jellyfin",
            displayName = "Jellyfin Media Server",
            defaultPort = JELLYFIN_PORT,
            defaultPath = "/web/",
            authMode = "Direct Database Auth (Salted Hash)",
            roleDescription = "Standalone media streaming engine and library catalog"
        )
    )

    @JvmStatic
    fun getRegisteredUsers(context: Context): List<JellyfinUserRecord> {
        val rawUsers = JellyfinAccountManager.getRegisteredUsers(context)
        return rawUsers.map { u ->
            JellyfinUserRecord(
                username = u.username,
                hasPassword = u.hasPassword,
                storedHash = u.passwordHash,
                knownPlaintextPassword = u.knownPlaintextPassword,
                isAdmin = u.isAdmin,
                lastLoginDate = u.lastLoginDate,
                lastActivityDate = u.lastActivityDate,
                invalidLoginAttempts = u.invalidLoginAttempts
            )
        }
    }

    @JvmStatic
    fun resetPasswordToBlank(context: Context, username: String): Boolean {
        return JellyfinAccountManager.resetPasswordToBlank(context, username)
    }

    @JvmStatic
    fun setPassword(context: Context, username: String, newPassword: String): Boolean {
        return JellyfinAccountManager.setPassword(context, username, newPassword)
    }

    @JvmStatic
    fun getKnownPassword(context: Context, username: String): String? {
        return JellyfinAccountManager.getKnownPassword(context, username)
    }

    @JvmStatic
    fun storeKnownPassword(context: Context, username: String, plainPassword: String) {
        JellyfinAccountManager.storeKnownPassword(context, username, plainPassword)
    }

    @JvmStatic
    fun verifyPasswordHash(plainPassword: String, storedHash: String): Boolean {
        return JellyfinAccountManager.verifyPasswordHash(plainPassword, storedHash)
    }

    @JvmStatic
    fun getServiceProfiles(): List<ServiceSecurityProfile> = SERVICE_PROFILES

    @JvmStatic
    fun isPortListening(port: Int): Boolean {
        return try {
            ServerSocket().use { socket ->
                socket.reuseAddress = true
                socket.bind(InetSocketAddress("127.0.0.1", port))
                false
            }
        } catch (_: Throwable) {
            true
        }
    }

    @JvmStatic
    fun killProcessByPattern(pattern: String): Int {
        if (pattern.isBlank()) return 0
        var killed = 0
        try {
            val myPid = Process.myPid()
            val procDir = File("/proc")
            val entries = procDir.listFiles() ?: return 0
            val needle = pattern.lowercase(Locale.ROOT)
            val buf = ByteArray(2048)

            for (entry in entries) {
                if (!entry.isDirectory) continue
                val pid = entry.name.toIntOrNull() ?: continue
                if (pid == myPid) continue

                val cmdlineFile = File(entry, "cmdline")
                if (!cmdlineFile.exists() || !cmdlineFile.canRead()) continue

                val read = try {
                    FileInputStream(cmdlineFile).use { it.read(buf) }
                } catch (_: Throwable) {
                    0
                }
                if (read <= 0) continue

                val cmdline = String(buf, 0, read, StandardCharsets.UTF_8).replace('\u0000', ' ')
                if (cmdline.lowercase(Locale.ROOT).contains(needle)) {
                    Log.i(TAG, "Terminating orphan process PID=$pid ($pattern)")
                    terminatePid(pid)
                    killed++
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "killProcessByPattern error for $pattern: ${t.message}")
        }
        return killed
    }

    private fun terminatePid(pid: Int) {
        try { Process.sendSignal(pid, 15) } catch (_: Throwable) {}
        try { Process.killProcess(pid) } catch (_: Throwable) {}
        try { Process.sendSignal(pid, 9) } catch (_: Throwable) {}
        try { Runtime.getRuntime().exec(arrayOf("/system/bin/kill", "-9", pid.toString())) } catch (_: Throwable) {}
    }

    /**
     * Reclaims Jellyfin port 8096 and orphaned ffmpeg transcode children when no managed server is online.
     */
    @JvmStatic
    fun reclaimJellyfinProcesses(): Int {
        var killed = 0
        killed += killProcessByPattern("jellyfin.dll")
        killed += killProcessByPattern("opt/jellyfin/bin/ffmpeg")
        return killed
    }

    @JvmStatic
    fun auditPorts(context: Context?): List<ZombiePortStatus> {
        val jc = JellyfinController.getInstance()
        return SERVICE_PROFILES.map { profile ->
            val isManagedOnline = jc != null && jc.isRunning
            var isOccupied = isPortListening(profile.defaultPort)
            var isZombieConflict = isOccupied && !isManagedOnline

            if (isZombieConflict) {
                reclaimJellyfinProcesses()
                try { Thread.sleep(250) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                isOccupied = isPortListening(profile.defaultPort)
                isZombieConflict = isOccupied && !isManagedOnline
            }

            ZombiePortStatus(
                port = profile.defaultPort,
                serviceId = profile.serviceId,
                serviceName = profile.displayName,
                isOccupied = isOccupied,
                isManagedOnline = isManagedOnline,
                isZombieConflict = isZombieConflict
            )
        }
    }

    @JvmStatic
    fun reclaimAllZombiePorts(context: Context?): Int {
        val jc = JellyfinController.getInstance()
        if (jc != null && jc.isRunning) {
            return 0
        }
        return reclaimJellyfinProcesses()
    }
}
