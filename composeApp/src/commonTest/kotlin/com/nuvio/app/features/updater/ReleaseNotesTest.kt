package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReleaseNotesTest {
    private val notes = """
        # BOATFLIX 1.50 — Siyah ekranda "Görüntü yok mu?" düğmesi

        ## Oynatıcı (Android)
        - Oynatıcının düğmelerine **"Görüntü yok mu?"** eklendi. Basınca video sürer.
        - Not: Ayrıntılar [sürüm sayfasında](https://example.invalid/1.50).

        ## Kurulum — hangi dosyayı indirmeliyim?

        | Cihazınız | İndireceğiniz dosya |
        |---|:---:|
        | Windows 10/11 bilgisayar | `BOATFLIX-Windows-x64-1.50.msi` |
        | Android TV | `BOATFLIX-Android-universal-1.50.apk` (her cihazda çalışır) |

        `x86` dosyaları universal değildir;
        normal telefonlara kurulmaz.

        ---
        Listedeki diğer dosyalar doğrulama içindir.
    """.trimIndent()

    @Test
    fun releaseNotesBecomeReadableBlocks() {
        val blocks = parseReleaseNotes(notes)
        assertEquals(
            listOf(
                ReleaseNoteKind.Heading to "BOATFLIX 1.50 — Siyah ekranda \"Görüntü yok mu?\" düğmesi",
                ReleaseNoteKind.Heading to "Oynatıcı (Android)",
                ReleaseNoteKind.Bullet to "Oynatıcının düğmelerine \"Görüntü yok mu?\" eklendi. Basınca video sürer.",
                ReleaseNoteKind.Bullet to "Not: Ayrıntılar sürüm sayfasında.",
                ReleaseNoteKind.Heading to "Kurulum — hangi dosyayı indirmeliyim?",
                ReleaseNoteKind.Bullet to "Cihazınız: İndireceğiniz dosya",
                ReleaseNoteKind.Bullet to "Windows 10/11 bilgisayar: BOATFLIX-Windows-x64-1.50.msi",
                ReleaseNoteKind.Bullet to "Android TV: BOATFLIX-Android-universal-1.50.apk (her cihazda çalışır)",
                ReleaseNoteKind.Paragraph to "x86 dosyaları universal değildir; normal telefonlara kurulmaz.",
                ReleaseNoteKind.Paragraph to "Listedeki diğer dosyalar doğrulama içindir.",
            ),
            blocks.map { it.kind to it.text },
        )
        assertEquals(listOf("\"Görüntü yok mu?\""), blocks[2].spans.filter { it.bold }.map { it.text })
    }

    @Test
    fun codeBlocksKeepTheirLinesAndEmptyNotesGiveNothing() {
        assertEquals(
            listOf("Kur:", "sudo apt install ./file.deb"),
            parseReleaseNotes("Kur:\n```bash\nsudo apt install ./file.deb\n```\n").map { it.text },
        )
        assertTrue(parseReleaseNotes(" \n\n---\n").isEmpty())
    }

    @Test
    fun unfinishedMarkupStaysText() {
        assertEquals(listOf("2 ** 3 is 8", "| alone"), parseReleaseNotes("2 ** 3 is 8\n\n\\| alone").map { it.text.removePrefix("\\") })
    }
}
