package com.example

import android.app.Application
import android.content.Context
import java.io.File

/**
 * Application entry point that runs prior to any Android System WebView initialization.
 *
 * Cleans up stale or unsigned Chromium variations seed files (`variations_seed`,
 * `variations_seed_new`, `variations_stamp`) from the private `app_webview` directory
 * so `VariationsSeedLoader` does not attempt to parse corrupt or unsigned cached seeds
 * (`variations_seed_loader.cc(37): Seed missing signature.`) on process startup.
 */
class BanglaItApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        clearStaleWebViewVariationsSeeds(this)
    }

    companion object {
        private val VARIATIONS_SEED_FILENAMES = listOf(
            "variations_seed",
            "variations_seed_new",
            "variations_stamp"
        )

        /**
         * Safely removes cached Chromium WebView Finch/variations seed files before
         * WebView initializes in this process. Must not touch `WebView` or `CookieManager`
         * APIs internally to keep Chromium uninitialized during cleanup.
         */
        fun clearStaleWebViewVariationsSeeds(context: Context) {
            runCatching {
                val baseDirs = linkedSetOf<File>()
                context.applicationInfo?.dataDir
                    ?.takeIf { it.isNotBlank() }
                    ?.let { baseDirs.add(File(it)) }
                context.filesDir?.parentFile?.let { baseDirs.add(it) }

                val webViewDirs = linkedSetOf<File>()
                baseDirs.forEach { dataRoot ->
                    if (!dataRoot.exists() || !dataRoot.isDirectory) return@forEach
                    val defaultDir = File(dataRoot, "app_webview")
                    if (defaultDir.exists() && defaultDir.isDirectory) {
                        webViewDirs.add(defaultDir)
                    }
                    dataRoot.listFiles { file ->
                        file.isDirectory && file.name.startsWith("app_webview")
                    }?.forEach { webViewDirs.add(it) }
                }

                webViewDirs.forEach { webViewDir ->
                    VARIATIONS_SEED_FILENAMES.forEach { fileName ->
                        val seedFile = File(webViewDir, fileName)
                        if (seedFile.exists() && seedFile.isFile) {
                            runCatching { seedFile.delete() }
                        }
                    }
                }
            }
        }
    }
}
