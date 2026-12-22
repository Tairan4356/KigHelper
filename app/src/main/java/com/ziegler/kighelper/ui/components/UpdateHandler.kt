package com.ziegler.kighelper.ui.components

import android.content.Context
import android.content.Intent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ziegler.kighelper.R
import com.ziegler.kighelper.utils.UpdateConfig
import com.ziegler.kighelper.utils.UpdateManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun UpdateHandler(
    viewModel: UpdateViewModel = viewModel(), suppressDialog: Boolean = false
) {
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.checkUpdateOnce(context)
    }

    if (!suppressDialog) {
        viewModel.updateInfo?.let { info ->
            AlertDialog(
                onDismissRequest = { viewModel.dismissUpdate() },
                title = { Text(stringResource(R.string.update_available_title, info.versionName)) },
                text = { Text(info.updateContent) },
                confirmButton = {
                    Button(onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, info.downloadUrl.toUri())
                        context.startActivity(intent)
                        viewModel.dismissUpdate()
                    }) {
                        Text(stringResource(R.string.update_action))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissUpdate() }) {
                        Text(stringResource(R.string.update_later))
                    }
                })
        }
    }
}

class UpdateViewModel : ViewModel() {
    var updateInfo by mutableStateOf<UpdateConfig?>(null)
        private set

    private var checkedLanguageTag: String? = null
    private var checkJob: Job? = null

    fun checkUpdateOnce(context: Context) {
        val appContext = context.applicationContext
        val languageTag = UpdateManager.resolveLanguageTag(appContext)
        if (checkedLanguageTag == languageTag && checkJob != null) return

        val languageChanged = checkedLanguageTag != null && checkedLanguageTag != languageTag
        checkedLanguageTag = languageTag
        checkJob?.cancel()
        if (languageChanged) {
            updateInfo = null
        }
        checkJob = viewModelScope.launch {
            updateInfo = UpdateManager.checkUpdate(appContext, languageTag)
        }
    }

    fun dismissUpdate() {
        updateInfo = null
    }
}
