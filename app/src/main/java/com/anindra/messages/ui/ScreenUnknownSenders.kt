package com.anindra.messages.ui

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.PermissionChecker
import com.anindra.messages.R
import com.anindra.messages.data.SettingsStore

@Composable
internal fun rememberScreenUnknownSenders(settings: SettingsStore): (Boolean) -> Unit {
    val context = LocalContext.current
    val permission = Manifest.permission.READ_CONTACTS
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        settings.screenUnknownSenders = granted
        if (!granted) Toast.makeText(context, R.string.screen_unknown_contacts_required, Toast.LENGTH_LONG).show()
    }
    return { enabled ->
        if (enabled && PermissionChecker.checkSelfPermission(context, permission) != PermissionChecker.PERMISSION_GRANTED)
            request.launch(permission)
        else settings.screenUnknownSenders = enabled
    }
}
