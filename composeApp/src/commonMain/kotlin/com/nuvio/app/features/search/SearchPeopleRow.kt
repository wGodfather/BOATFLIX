package com.nuvio.app.features.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SearchPeopleRow(state: PersonSearchState, horizontalPadding: Dp,
    onPersonClick: (PersonSearchPreview) -> Unit, onRetry: () -> Unit) {
    if (state.people.isEmpty() && !state.loading && !state.failed) return
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(Modifier.padding(horizontal = horizontalPadding), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.boat_search_people), fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            if (state.loading) { Spacer(Modifier.width(12.dp)); NuvioLoadingIndicator(size = 20.dp) }
        }
        if (state.failed) Row(Modifier.padding(horizontal = horizontalPadding), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.boat_search_people_failed), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onRetry) { Text(stringResource(Res.string.action_retry)) }
        }
        if (state.people.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(top = 16.dp)) {
            items(state.people, key = { it.id }) { person ->
                Column(Modifier.width(112.dp).clickable { onPersonClick(person) }.padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center) {
                        if (person.photo != null) NuvioAsyncImage(model = person.photo, contentDescription = person.name,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Text(person.name.split(' ').mapNotNull { it.firstOrNull() }.take(2).joinToString(""),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleLarge)
                    }
                    Spacer(Modifier.height(9.dp))
                    Text(person.name, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                    if (person.department == "Directing" || person.department == "Acting") Text(
                        stringResource(if (person.preferCrew) Res.string.boat_person_director else Res.string.boat_person_actor),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
