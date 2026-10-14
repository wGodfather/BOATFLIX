package com.nuvio.app.features.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class SearchPeopleRowTest {
    @get:Rule val compose = createComposeRule()
    @Test fun aPersonCardOpensThePersonIdAndCrewPreference() {
        val people = listOf(PersonSearchPreview(1158, "Al Pacino", null, "Acting"),
            PersonSearchPreview(525, "Christopher Nolan", null, "Directing"))
        val opened = mutableListOf<PersonSearchPreview>()
        compose.setContent { NuvioTheme {
            Column(Modifier.testTag("people-preview").background(MaterialTheme.colorScheme.background)) {
                SearchPeopleRow(PersonSearchState("fixture", people), 16.dp, { opened += it }, {})
            }
        } }
        compose.onNodeWithText("Christopher Nolan").performClick()
        assertEquals(listOf(people[1]), opened)
        val image = compose.onNodeWithTag("people-preview").captureToImage()
        File("build/local-review-1.40").mkdirs()
        org.jetbrains.skia.Image.makeFromBitmap(image.asSkiaBitmap()).use { bitmap ->
            bitmap.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.use {
                File("build/local-review-1.40/people-preview.png").writeBytes(it.bytes)
            }
        }
    }
}
