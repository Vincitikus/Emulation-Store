package com.vincitikus.emulationstore.data.emulators

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.vincitikus.emulationstore.data.extras.ExtraKind
import java.io.File

/**
 * Hands PS3 update and DLC files to ARMSX3, which installs files another app sends it and says
 * how that went. The user confirms inside ARMSX3.
 *
 * Written from ARMSX3's notes for other apps; not yet seen working on a device.
 */
object Armsx3 {
    const val Name = "ARMSX3"
    private const val Action = "com.armsx3.action.INSTALL"
    private const val Status = "com.armsx3.extra.STATUS"
    private const val Message = "com.armsx3.extra.MESSAGE"
    private val Packages = listOf("com.armsx3", "com.armsx3.play")
    private val Licenses = setOf("rap", "edat")

    /** The package of the installed ARMSX3, or null when there is none. */
    fun installed(context: Context): String? =
        Packages.firstOrNull { name -> runCatching { context.packageManager.getPackageInfo(name, 0) }.isSuccess }

    /** True for a file ARMSX3 installs: a package or a license. */
    fun takes(name: String): Boolean = name.substringAfterLast('.', "").lowercase().let { it == "pkg" || it in Licenses }

    /**
     * The order ARMSX3 wants: update packages from the oldest on, then DLC packages, then licenses.
     * Updates carry their version in the name, so the names put them in order.
     */
    fun ordered(files: List<Pair<ExtraKind, File>>): List<File> {
        val (licenses, packages) = files.filter { takes(it.second.name) }.partition { it.second.extension.lowercase() in Licenses }
        return packages.sortedWith(compareBy({ it.first }, { it.second.name.lowercase() })).map { it.second } + licenses.map { it.second }.sortedBy { it.name.lowercase() }
    }

    /** The request that hands [files] to ARMSX3, each readable by it for this one request. */
    fun request(context: Context, packageName: String, files: List<File>): Intent {
        val uris = files.map { FileProvider.getUriForFile(context, context.packageName + ".files", it) }
        return Intent(Action).setPackage(packageName).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply {
            data = uris.first()
            clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        }
    }

    /** What ARMSX3 answered: whether it installed, and its own words when it gave any. */
    fun answer(result: Intent?): Pair<Boolean, String?> =
        (result?.getStringExtra(Status) == "installed") to result?.getStringExtra(Message)?.takeIf { it.isNotBlank() }
}
