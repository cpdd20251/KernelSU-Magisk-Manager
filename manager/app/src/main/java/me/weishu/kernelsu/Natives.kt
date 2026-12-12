package me.weishu.kernelsu

import android.os.Parcelable
import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.topjohnwu.superuser.Shell
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable
import me.weishu.kernelsu.Natives.Profile.RootProfileFlag
import me.weishu.kernelsu.ui.util.rootAvailable

/**
 * @author weishu
 * @date 2022/12/8.
 *
 * Magisk-backed implementation of the KernelSU manager's native bridge.
 * There is no KernelSU kernel driver on this device; every policy operation
 * is translated into Magisk's sqlite policy database instead.
 */
object Natives {
    // minimal supported kernel version of the original KernelSU driver.
    const val MINIMAL_SUPPORTED_KERNEL = 32513

    const val KERNEL_SU_DOMAIN = "u:r:ksu:s0"

    const val ROOT_UID = 0
    const val ROOT_GID = 0

    // Report a kernel version that matches the manager so the UI opens all
    // "full featured" pages; the actual authorization lives in Magisk.
    val version: Int get() = 32513

    val isSafeMode: Boolean get() = false

    val isLkmMode: Boolean get() = false

    val isLkmBundled: Boolean get() = false

    val isLateLoadMode: Boolean get() = false

    val isManager: Boolean get() = true

    val isPrBuild: Boolean get() = BuildConfig.IS_PR_BUILD

    val kernelUAPIVersion: Int get() = 32513

    val managerUAPIVersion: Int get() = 32513

    private val policyLock = Any()

    @Volatile
    private var policyCache: Map<Int, Int>? = null

    fun refreshPolicies() {
        val map = HashMap<Int, Int>()
        try {
            val out = Shell.cmd("magisk --sqlite \"SELECT uid,policy FROM policies;\"").exec().out
            for (line in out) {
                val uid = Regex("uid=(\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                val policy = Regex("policy=(-?\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                map[uid] = policy
            }
        } catch (_: Throwable) {
            // keep whatever we have
        }
        synchronized(policyLock) { policyCache = map }
    }

    private fun policies(): Map<Int, Int> {
        policyCache?.let { return it }
        refreshPolicies()
        return policyCache ?: emptyMap()
    }

    fun uidShouldUmount(uid: Int): Boolean = false

    /**
     * Get the profile of the given package.
     * @param key usually the package name
     */
    fun getAppProfile(key: String?, uid: Int): Profile {
        val allow = policies()[uid] == 2
        return Profile(key ?: "", currentUid = uid, allowSu = allow)
    }

    fun setAppProfile(profile: Profile?): Boolean {
        if (profile == null) return false
        val uid = profile.currentUid
        val sql = if (profile.allowSu) {
            "INSERT OR REPLACE INTO policies(uid,policy,until,logging,notification) VALUES($uid,2,0,1,1);"
        } else {
            "DELETE FROM policies WHERE uid=$uid;"
        }
        return try {
            val ok = Shell.cmd("magisk --sqlite \"$sql\"").exec().isSuccess
            refreshPolicies()
            ok
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * `su` compat mode can be disabled temporarily.
     *  0: disabled
     *  1: enabled
     *  negative : error
     */
    fun isSuEnabled(): Boolean = true
    fun setSuEnabled(enabled: Boolean): Boolean = true

    /**
     * Kernel module umount can be disabled temporarily.
     *  0: disabled
     *  1: enabled
     *  negative : error
     */
    fun isKernelUmountEnabled(): Boolean = false
    fun setKernelUmountEnabled(enabled: Boolean): Boolean = true

    /**
     * SELinux hide is a KernelSU kernel feature; Magisk has no equivalent here.
     */
    fun isSelinuxHideEnabled(): Boolean = false
    fun setSelinuxHideEnabled(enabled: Boolean): Int = -1

    /**
     * Get the user name for the uid, following Android's conventional naming.
     */
    fun getUserName(uid: Int): String? {
        if (uid == 0) return "root"
        if (uid == 1000) return "system"
        val userId = uid / 100000
        val appId = uid % 100000
        return if (appId in 10000..19999) {
            "u${userId}_a${appId - 10000}"
        } else {
            null
        }
    }

    fun getSuperuserCount(): Int = policies().values.count { it == 2 }

    private const val NON_ROOT_DEFAULT_PROFILE_KEY = "$"
    private const val NOBODY_UID = 9999

    fun setDefaultUmountModules(umountModules: Boolean): Boolean {
        Profile(
            NON_ROOT_DEFAULT_PROFILE_KEY,
            NOBODY_UID,
            false,
            umountModules = umountModules
        ).let {
            return setAppProfile(it)
        }
    }

    fun isDefaultUmountModules(): Boolean {
        getAppProfile(NON_ROOT_DEFAULT_PROFILE_KEY, NOBODY_UID).let {
            return it.umountModules
        }
    }

    fun isFullFeatured(): Boolean {
        return isManager && kernelUAPIVersion == managerUAPIVersion && rootAvailable()
    }

    @Keep
    @Immutable
    @Parcelize
    @Serializable
    data class Profile(
        // and there is a default profile for root and non-root
        val name: String,
        // current uid for the package, this is convivent for kernel to check
        // if the package name doesn't match uid, then it should be invalidated.
        val currentUid: Int = 0,

        // if this is true, kernel will grant root permission to this package
        val allowSu: Boolean = false,

        // these are used for root profile
        val rootUseDefault: Boolean = true,
        val rootTemplate: String? = null,
        val uid: Int = ROOT_UID,
        val gid: Int = ROOT_GID,
        val groups: List<Int> = mutableListOf(),
        val capabilities: List<Int> = mutableListOf(),
        val context: String = KERNEL_SU_DOMAIN,
        val namespace: Int = Namespace.INHERITED.ordinal,

        val nonRootUseDefault: Boolean = true,
        val umountModules: Boolean = true,
        var rules: String = "", // this field is save in ksud!!

        val flags: Long = FLAG_KSU_NO_NEW_PRIVS,
    ) : Parcelable {
        @Keep
        enum class RootProfileFlag(val display: String, val desc: Int) {
            NO_NEW_PRIVS(
                "NO_NEW_PRIVS",
                R.string.profile_flags_desc_no_new_privs
            )
        }

        enum class Namespace {
            INHERITED,
            GLOBAL,
            INDIVIDUAL,
        }

        constructor() : this("")
    }

    const val FLAG_KSU_NO_NEW_PRIVS = 1L
}

fun List<RootProfileFlag>.toRawFlags(): Long =
    fold(0L) { acc, flag -> acc.or(1L.shl(flag.ordinal)) }

fun List<RootProfileFlag>.toOrdinalList(): List<Int> =
    map { it.ordinal }

fun Long.toRootProfileFlags(): List<RootProfileFlag> =
    RootProfileFlag.entries.filter { 1L.shl(it.ordinal).and(this) != 0L }.toList()
