package me.weishu.kernelsu.ui.util

import android.content.Context
import android.net.Uri
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Magisk boot image patcher for the Magisk backend.
 *
 * On this device the boot image is an MTK image whose kernel is a raw zImage;
 * the magiskboot shipped in /data/adb/magisk mis-detects that kernel as gzip
 * and `magiskboot unpack` fails with "invalid gzip header". Instead of running
 * Magisk's boot_patch.sh, the script in assets replicates it with
 * `magiskboot unpack -n` and only decompresses / patches / recompresses the
 * ramdisk before `magiskboot repack -n`.
 */
object MagiskBootPatch {
    data class Options(
        val keepVerity: Boolean = true,
        val keepForceEncrypt: Boolean = true,
        val patchVbmetaFlag: Boolean = false,
        val recoveryMode: Boolean = false,
    )

    data class Result(
        val success: Boolean,
        val message: String,
        val output: String? = null,
    )

    private val PARTITION_REGEX = Regex("^(boot|init_boot)(_[ab])?$")

    suspend fun bootPartitions(): List<String> = withContext(Dispatchers.IO) {
        val out = shell(
            "BYNAME=\$(ls -d /dev/block/by-name /dev/block/platform/*/by-name /dev/block/platform/*/*/by-name 2>/dev/null | head -n1)",
            "ls \"\$BYNAME\" 2>/dev/null",
        ).out
        out.map { it.trim() }.filter { PARTITION_REGEX.matches(it) }
    }

    suspend fun slotSuffix(): String = withContext(Dispatchers.IO) {
        shell("getprop ro.boot.slot_suffix").out.firstOrNull()?.trim().orEmpty()
    }

    /** Patch the user-selected image and save the result to Download. */
    suspend fun patchSelectedFile(context: Context, uri: Uri, options: Options): Result =
        withContext(Dispatchers.IO) {
            val staged = File(context.cacheDir, "magisk-patch-source.img")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    staged.outputStream().use { output -> input.copyTo(output) }
                } ?: return@withContext Result(false, "无法读取所选文件")
            } catch (t: Throwable) {
                return@withContext Result(false, t.message ?: "读取所选文件失败")
            }
            try {
                runScript(context, stagedPath = staged.absolutePath, partition = null, options = options)
            } finally {
                staged.delete()
            }
        }

    /** Patch the current (or the inactive slot's) boot partition and write it back. */
    suspend fun directInstall(context: Context, partition: String, options: Options): Result =
        withContext(Dispatchers.IO) {
            runScript(context, stagedPath = null, partition = partition, options = options)
        }

    private fun runScript(context: Context, stagedPath: String?, partition: String?, options: Options): Result {
        val template = context.assets.open("magisk_patch.sh").bufferedReader().use { it.readText() }
        val script = template
            .replace("@SOURCE@", stagedPath.orEmpty())
            .replace("@PARTITION@", partition.orEmpty())
            .replace("@BOOTMODE@", if (partition != null) "true" else "false")
            .replace("@KEEPVERITY@", options.keepVerity.toString())
            .replace("@KEEPFORCEENCRYPT@", options.keepForceEncrypt.toString())
            .replace("@PATCHVBMETAFLAG@", options.patchVbmetaFlag.toString())
            .replace("@RECOVERYMODE@", options.recoveryMode.toString())
        val scriptFile = File(context.cacheDir, "magisk-patch.sh")
        scriptFile.writeText(script)
        val result = shell("sh '${scriptFile.absolutePath}'")
        val okLine = result.out.firstOrNull { it.trim().startsWith("__OK") }
        return if (result.code == 0 && okLine != null) {
            Result(true, result.out.joinToString("\n").trim(), okLine.trim().removePrefix("__OK").trim())
        } else {
            Result(false, errorMessage(result))
        }
    }

    private fun shell(vararg commands: String): Shell.Result {
        val job = getRootShell().newJob()
        commands.forEach { job.add(it) }
        return job.to(ArrayList(), ArrayList()).exec()
    }

    private fun errorMessage(result: Shell.Result): String {
        result.out.firstOrNull { it.trim().startsWith("__ERR") }
            ?.let { return it.trim().removePrefix("__ERR").trim() }
        val lines = result.out.ifEmpty { result.err }.filter { it.isNotBlank() }
        return lines.takeLast(5).joinToString("\n").ifBlank { "未知错误（退出码 ${result.code}）" }
    }
}
