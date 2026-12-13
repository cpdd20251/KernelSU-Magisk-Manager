package me.weishu.kernelsu.ui.screen.install

import android.app.Activity
import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.weishu.kernelsu.R
import me.weishu.kernelsu.ui.LocalUiMode
import me.weishu.kernelsu.ui.UiMode
import me.weishu.kernelsu.ui.component.dialog.rememberConfirmDialog
import me.weishu.kernelsu.ui.component.dialog.rememberLoadingDialog
import me.weishu.kernelsu.ui.navigation3.LocalNavigator
import me.weishu.kernelsu.ui.util.MagiskBootPatch
import me.weishu.kernelsu.ui.util.rootAvailable
import top.yukonga.miuix.kmp.basic.SnackbarHostState as MiuixSnackbarHostState

@Composable
fun InstallScreen() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val snackbarHost = remember { SnackbarHostState() }
    val miuixSnackbarHost = remember { MiuixSnackbarHostState() }
    val uiMode = LocalUiMode.current
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val loadingDialog = rememberLoadingDialog()

    var installMethod by rememberSaveable { mutableStateOf<InstallMethod?>(null) }
    var selectedFileName by rememberSaveable { mutableStateOf<String?>(null) }
    var partitions by remember { mutableStateOf(emptyList<String>()) }
    var partitionSelectionIndex by rememberSaveable { mutableIntStateOf(0) }
    var slotSuffix by remember { mutableStateOf("") }
    var advancedOptionsShown by rememberSaveable { mutableStateOf(false) }
    var keepVerity by rememberSaveable { mutableStateOf(true) }
    var keepForceEncrypt by rememberSaveable { mutableStateOf(true) }
    var patchVbmetaFlag by rememberSaveable { mutableStateOf(false) }
    var recoveryMode by rememberSaveable { mutableStateOf(false) }
    val rootAvailable by produceState(initialValue = false) { value = rootAvailable() }

    LaunchedEffect(Unit) {
        val (list, suffix) = withContext(Dispatchers.IO) {
            MagiskBootPatch.bootPartitions() to MagiskBootPatch.slotSuffix()
        }
        partitions = list
        slotSuffix = suffix
        if (list.isNotEmpty()) {
            val preferred = list.indexOfFirst { it == "init_boot$suffix" }
                .takeIf { it >= 0 }
                ?: list.indexOfFirst { it == "boot$suffix" }.takeIf { it >= 0 }
                ?: list.indexOfFirst { it == "init_boot" }.takeIf { it >= 0 }
                ?: list.indexOfFirst { it == "boot" }.takeIf { it >= 0 }
                ?: 0
            partitionSelectionIndex = preferred.coerceIn(0, list.lastIndex)
        }
    }

    fun showMessage(message: String) {
        scope.launch {
            if (uiMode == UiMode.Material) {
                snackbarHost.showSnackbar(message)
            } else {
                miuixSnackbarHost.showSnackbar(message)
            }
        }
    }

    fun options() = MagiskBootPatch.Options(
        keepVerity = keepVerity,
        keepForceEncrypt = keepForceEncrypt,
        patchVbmetaFlag = patchVbmetaFlag,
        recoveryMode = recoveryMode,
    )

    fun startPatchFile(uri: android.net.Uri) {
        scope.launch {
            loadingDialog.showLoading()
            val result = withContext(Dispatchers.IO) {
                MagiskBootPatch.patchSelectedFile(context, uri, options())
            }
            loadingDialog.hide()
            showMessage(
                if (result.success) {
                    resources.getString(R.string.install_patch_done, result.output ?: "")
                } else {
                    resources.getString(R.string.install_patch_failed, result.message)
                }
            )
        }
    }

    fun startDirectInstall(ota: Boolean) {
        val partition = partitions.getOrNull(partitionSelectionIndex)
        if (partition == null) {
            showMessage(resources.getString(R.string.install_partition_missing))
            return
        }
        val target = if (ota) {
            val other = if (slotSuffix == "_a") "_b" else "_a"
            partitions.firstOrNull { it == "boot$other" }
                ?: partitions.firstOrNull { it == "init_boot$other" }
        } else {
            partition
        }
        if (target == null) {
            showMessage(resources.getString(R.string.install_partition_missing))
            return
        }
        scope.launch {
            loadingDialog.showLoading()
            val result = withContext(Dispatchers.IO) {
                MagiskBootPatch.directInstall(context, target, options())
            }
            loadingDialog.hide()
            showMessage(
                if (result.success) {
                    resources.getString(R.string.install_flash_done, result.output ?: "")
                } else {
                    resources.getString(R.string.install_flash_failed, result.message)
                }
            )
        }
    }

    val directConfirm = rememberConfirmDialog(
        onConfirm = { startDirectInstall(false) },
        onDismiss = null,
    )

    val selectImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (it.resultCode == Activity.RESULT_OK) {
            it.data?.data?.let { uri ->
                selectedFileName = queryFileName(context, uri)
                installMethod = InstallMethod.SelectFile(uri)
            }
        }
    }

    val selectFileSummary = if (selectedFileName != null) {
        stringResource(R.string.install_selected_file, selectedFileName!!)
    } else {
        stringResource(R.string.install_select_file_summary)
    }
    val installMethodOptions = remember(rootAvailable, slotSuffix, selectFileSummary) {
        buildList {
            add(InstallMethod.SelectFile(summary = selectFileSummary))
            if (rootAvailable) add(InstallMethod.DirectInstall)
            if (rootAvailable && slotSuffix.isNotEmpty()) add(InstallMethod.DirectInstallToInactiveSlot)
        }
    }

    val displayPartitions = remember(partitions) { partitions }
    val canSelectPartition = installMethod is InstallMethod.DirectInstall ||
            installMethod is InstallMethod.DirectInstallToInactiveSlot

    val state = InstallUiState(
        installMethod = installMethod,
        selectedFileName = selectedFileName,
        partitionSelectionIndex = partitionSelectionIndex,
        displayPartitions = displayPartitions,
        slotSuffix = slotSuffix,
        installMethodOptions = installMethodOptions,
        canSelectPartition = canSelectPartition,
        advancedOptionsShown = advancedOptionsShown,
        keepVerity = keepVerity,
        keepForceEncrypt = keepForceEncrypt,
        patchVbmetaFlag = patchVbmetaFlag,
        recoveryMode = recoveryMode,
    )
    val actions = InstallScreenActions(
        onBack = dropUnlessResumed { navigator.pop() },
        onSelectMethod = { method -> installMethod = method },
        onSelectBootImage = {
            selectImageLauncher.launch(Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*" })
        },
        onSelectPartition = { index ->
            partitionSelectionIndex = index.coerceIn(0, (partitions.size - 1).coerceAtLeast(0))
        },
        onNext = {
            when (installMethod) {
                is InstallMethod.SelectFile -> {
                    val uri = (installMethod as? InstallMethod.SelectFile)?.uri
                    if (uri == null) {
                        showMessage(resources.getString(R.string.install_select_first))
                    } else {
                        startPatchFile(uri)
                    }
                }

                is InstallMethod.DirectInstall -> directConfirm.showConfirm(
                    resources.getString(R.string.direct_install),
                    resources.getString(R.string.install_direct_confirm),
                )

                is InstallMethod.DirectInstallToInactiveSlot -> startDirectInstall(true)
                null -> Unit
            }
        },
        onAdvancedOptionsClicked = { advancedOptionsShown = !advancedOptionsShown },
        onSelectKeepVerity = { keepVerity = it },
        onSelectKeepForceEncrypt = { keepForceEncrypt = it },
        onSelectPatchVbmetaFlag = { patchVbmetaFlag = it },
        onSelectRecoveryMode = { recoveryMode = it },
    )

    when (LocalUiMode.current) {
        UiMode.Miuix -> InstallScreenMiuix(state, actions, miuixSnackbarHost)
        UiMode.Material -> InstallScreenMaterial(state, actions, snackbarHost)
    }
}

private fun queryFileName(context: android.content.Context, uri: android.net.Uri): String {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx != -1 && cursor.moveToFirst()) cursor.getString(idx) else null
            } ?: uri.lastPathSegment ?: uri.toString()
    } catch (_: Throwable) {
        uri.lastPathSegment ?: uri.toString()
    }
}
