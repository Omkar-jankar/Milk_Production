package com.omkar.dairy.presentation.components

import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.omkar.dairy.domain.model.AppLanguage
import java.util.Locale

val LocalAppResources = staticCompositionLocalOf<Resources> {
    error("LocalAppResources must be provided inside ProvideAppLocale")
}

@Composable
fun ProvideAppLocale(
    language: AppLanguage,
    content: @Composable () -> Unit
) {
    val baseContext = LocalContext.current
    val localizedResources = remember(baseContext, language) {
        val locale = Locale.forLanguageTag(language.code)
        Locale.setDefault(locale)
        val config = Configuration(baseContext.resources.configuration)
        config.setLocale(locale)
        baseContext.createConfigurationContext(config).resources
    }
    CompositionLocalProvider(LocalAppResources provides localizedResources) {
        content()
    }
}

@Composable
fun appString(@StringRes id: Int): String {
    return LocalAppResources.current.getString(id)
}

@Composable
fun appString(@StringRes id: Int, vararg formatArgs: Any): String {
    return LocalAppResources.current.getString(id, *formatArgs)
}
