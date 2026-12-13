package me.weishu.kernelsu.ui.screen.install

import androidx.compose.runtime.Immutable

@Immutable
internal data class InstallUiState(
    val installMethod: InstallMethod?,
    val selectedFileName: String?,
    val partitionSelectionIndex: Int,
    val displayPartitions: List<String>,
    val slotSuffix: String,
    val installMethodOptions: List<InstallMethod>,
    val canSelectPartition: Boolean,
    val advancedOptionsShown: Boolean,
    val keepVerity: Boolean,
    val keepForceEncrypt: Boolean,
    val patchVbmetaFlag: Boolean,
    val recoveryMode: Boolean,
)

@Immutable
internal data class InstallScreenActions(
    val onBack: () -> Unit,
    val onSelectMethod: (InstallMethod) -> Unit,
    val onSelectBootImage: () -> Unit,
    val onSelectPartition: (Int) -> Unit,
    val onNext: () -> Unit,
    val onAdvancedOptionsClicked: () -> Unit,
    val onSelectKeepVerity: (Boolean) -> Unit,
    val onSelectKeepForceEncrypt: (Boolean) -> Unit,
    val onSelectPatchVbmetaFlag: (Boolean) -> Unit,
    val onSelectRecoveryMode: (Boolean) -> Unit,
)
