package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppUpdateAssetSelectionTest {
    @Test
    fun `selects current architecture installer before other installer assets`() {
        val selected = selectBestUpdateAsset(
            assets = listOf(
                asset("Nuvio-0.2.0-windows-arm64.msi"),
                asset("Nuvio-0.2.0-windows-x64.msi"),
                asset("Nuvio-0.2.0.exe"),
            ),
            selector = AppUpdateAssetSelector(
                fileExtensions = listOf(".msi", ".exe"),
                preferredNameFragments = listOf("x64", "windows"),
                fallbackNameFragments = listOf("universal", "all"),
            ),
        )

        assertEquals("Nuvio-0.2.0-windows-x64.msi", selected?.name)
    }

    @Test
    fun `ignores unrelated octet stream assets when desktop selector has no content types`() {
        val selected = selectBestUpdateAsset(
            assets = listOf(
                asset("checksums.txt", contentType = "application/octet-stream"),
                asset("Nuvio-0.2.0-windows-x64.zip", contentType = "application/octet-stream"),
                asset("Nuvio-0.2.0-windows-x64.msi", contentType = "application/octet-stream"),
            ),
            selector = AppUpdateAssetSelector(
                fileExtensions = listOf(".msi", ".exe"),
                preferredNameFragments = listOf("x64"),
            ),
        )

        assertEquals("Nuvio-0.2.0-windows-x64.msi", selected?.name)
    }

    @Test
    fun `falls back to universal installer when architecture is not present`() {
        val selected = selectBestUpdateAsset(
            assets = listOf(
                asset("Nuvio-0.2.0-universal.msi"),
                asset("Nuvio-0.2.0-arm64.msi"),
            ),
            selector = AppUpdateAssetSelector(
                fileExtensions = listOf(".msi"),
                preferredNameFragments = listOf("x64"),
                fallbackNameFragments = listOf("universal"),
            ),
        )

        assertEquals("Nuvio-0.2.0-universal.msi", selected?.name)
    }

    @Test
    fun `supports android apk content type when extension is missing`() {
        val selected = selectBestUpdateAsset(
            assets = listOf(
                asset("Nuvio-arm64", contentType = "application/vnd.android.package-archive"),
                asset("Nuvio-x86", contentType = "application/vnd.android.package-archive"),
            ),
            selector = AppUpdateAssetSelector(
                fileExtensions = listOf(".apk"),
                contentTypes = listOf("application/vnd.android.package-archive"),
                preferredNameFragments = listOf("x86"),
            ),
        )

        assertEquals("Nuvio-x86", selected?.name)
    }

    @Test
    fun `every android abi gets its own package whatever the asset order`() {
        val names = listOf("x86_64", "x86", "universal", "armeabi-v7a", "arm64-v8a")
            .map { "BOATFLIX-Android-$it-1.48.apk" }
        listOf(
            listOf("arm64-v8a", "armeabi-v7a", "armeabi") to "arm64-v8a",
            listOf("armeabi-v7a", "armeabi") to "armeabi-v7a",
            listOf("x86") to "x86",
            listOf("x86_64", "x86") to "x86_64",
            listOf("riscv64") to "universal",
        ).forEach { (abis, expected) ->
            listOf(names, names.reversed()).forEach { order ->
                val selected = selectBestUpdateAsset(
                    assets = order.map { asset(it) },
                    selector = AppUpdateAssetSelector(
                        fileExtensions = listOf(".apk"),
                        preferredNameFragments = abis,
                        fallbackNameFragments = listOf("universal", "all"),
                    ),
                )
                assertEquals("BOATFLIX-Android-$expected-1.48.apk", selected?.name)
            }
        }
    }

    @Test
    fun `returns null when no asset matches the selector`() {
        val selected = selectBestUpdateAsset(
            assets = listOf(
                asset("Nuvio-0.2.0-windows-x64.zip"),
                asset("checksums.txt"),
            ),
            selector = AppUpdateAssetSelector(fileExtensions = listOf(".msi", ".exe")),
        )

        assertNull(selected)
    }

    private fun asset(
        name: String,
        contentType: String? = null,
    ): AppUpdateAssetCandidate =
        AppUpdateAssetCandidate(
            name = name,
            downloadUrl = "https://example.test/$name",
            contentType = contentType,
        )
}
