package com.example.ui.util

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.LayoutDirection
import com.example.core.model.AppLanguage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class LocalizedContextWrapper(
    base: Context,
    private val localizedResources: Resources
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedResources
    override fun getAssets(): AssetManager = localizedResources.assets
}

@Composable
fun ProvideAppLocale(
    language: AppLanguage,
    content: @Composable () -> Unit
) {
    val baseContext = LocalContext.current
    val activityResultOwner = LocalActivityResultRegistryOwner.current
    val backPressedOwner = LocalOnBackPressedDispatcherOwner.current
    val localizedContext = remember(baseContext, language) {
        createLocalizedContext(baseContext, language)
    }
    val layoutDirection = if (language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    val providers = buildList<ProvidedValue<*>> {
        add(LocalContext provides localizedContext)
        add(LocalResources provides localizedContext.resources)
        add(LocalLayoutDirection provides layoutDirection)
        if (activityResultOwner != null) {
            add(LocalActivityResultRegistryOwner provides activityResultOwner)
        }
        if (backPressedOwner != null) {
            add(LocalOnBackPressedDispatcherOwner provides backPressedOwner)
        }
    }.toTypedArray()

    CompositionLocalProvider(values = providers, content = content)
}

fun createLocalizedContext(baseContext: Context, language: AppLanguage): Context {
    val locale = Locale.forLanguageTag(language.code)
    val config = Configuration(baseContext.resources.configuration)
    config.setLocale(locale)
    config.setLayoutDirection(locale)
    val configContext = baseContext.createConfigurationContext(config)
    return LocalizedContextWrapper(baseContext, configContext.resources)
}

fun formatDuration(seconds: Long): String {
    val s = seconds.coerceAtLeast(0L)
    val hours = s / 3600
    val minutes = (s % 3600) / 60
    val secs = s % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, secs)
}

fun formatBytes(bytes: Long): String {
    val b = bytes.coerceAtLeast(0L).toDouble()
    return when {
        b < 1024 -> String.format(Locale.US, "%.0f B", b)
        b < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", b / 1024)
        b < 1024 * 1024 * 1024 -> String.format(Locale.US, "%.2f MB", b / (1024 * 1024))
        else -> String.format(Locale.US, "%.2f GB", b / (1024 * 1024 * 1024))
    }
}

fun formatSpeed(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"

fun formatTimestamp(epochMs: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(epochMs))
