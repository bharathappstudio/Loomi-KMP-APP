package com.echo.loomi.desktop.network

import com.google.gson.JsonParser
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger
import javax.imageio.ImageIO

object DesktopNotifications {
    private val logger = Logger.getLogger(DesktopNotifications::class.java.name)
    private val permissionFile
        get() = File(
            System.getProperty("user.home"),
            ".gemini/antigravity/loomi_cache/notif_permission.json"
        )

    @Volatile
    private var trayIcon: TrayIcon? = null

    fun hasPermissionDecision(): Boolean = permissionFile.exists()

    fun setAllowed(allowed: Boolean) {
        try {
            permissionFile.parentFile?.mkdirs()
            permissionFile.writeText("""{"granted":$allowed}""")
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "Could not save desktop notification permission", e)
        }
    }

    fun showMessage(senderName: String, message: String) {
        show("Message from $senderName", message)
    }

    fun showCall(callerName: String) {
        show("Incoming call", "$callerName is calling you")
    }

    private fun show(title: String, message: String) {
        if (!isAllowed()) return

        val icon = try {
            getTrayIcon()
        } catch (e: Exception) {
            logger.log(Level.WARNING, "Could not initialize desktop notifications", e)
            null
        } ?: return

        icon.displayMessage(
            title,
            message.take(MAX_MESSAGE_LENGTH),
            TrayIcon.MessageType.INFO
        )
    }

    private fun isAllowed(): Boolean {
        return try {
            JsonParser.parseString(permissionFile.readText())
                .asJsonObject.get("granted")?.asBoolean == true
        } catch (e: Exception) {
            logger.log(Level.WARNING, "Could not read desktop notification permission", e)
            false
        }
    }

    @Synchronized
    private fun getTrayIcon(): TrayIcon? {
        trayIcon?.let { return it }
        if (!SystemTray.isSupported()) {
            logger.warning("System tray notifications are not supported on this desktop")
            return null
        }

        val image = DesktopNotifications::class.java.getResource("/icon.png")?.let { ImageIO.read(it) }
            ?: BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        val icon = TrayIcon(image, "Loomi").apply { isImageAutoSize = true }
        SystemTray.getSystemTray().add(icon)
        trayIcon = icon
        return icon
    }

    private const val MAX_MESSAGE_LENGTH = 240
}
