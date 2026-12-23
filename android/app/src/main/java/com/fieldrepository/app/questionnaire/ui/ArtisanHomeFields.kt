package com.fieldrepository.app.questionnaire.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.fieldrepository.app.data.CraftCatalogueCache
import com.fieldrepository.app.data.DistrictCentres
import com.fieldrepository.app.data.DistrictCentresList
import com.fieldrepository.app.data.LocationRequest
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.questionnaire.data.QuestionnaireCopy
import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import com.fieldrepository.app.ui.CraftPickerField
import com.fieldrepository.app.ui.SearchableSelectField
import com.fieldrepository.app.ui.SelectOption
import com.fieldrepository.app.ui.field
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class ArtisanHome(
    val state: String = "",
    val district: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val precision: String? = null
) {
    val placed: Boolean get() = state.isNotBlank() && district.isNotBlank() && latitude != null && longitude != null

    fun location(): LocationRequest? {
        val lat = latitude ?: return null
        val lng = longitude ?: return null
        if (state.isBlank() || district.isBlank()) return null
        return LocationRequest(
            latitude = lat,
            longitude = lng,
            state = state,
            district = district,
            extraMetadata = JsonObject(mapOf(DistrictCentres.PRECISION_KEY to JsonPrimitive(precision ?: DistrictCentres.OWN_CENTRE)))
        )
    }
}

fun LocationRequest?.artisanHome(): ArtisanHome = if (this == null) ArtisanHome() else ArtisanHome(
    state = state.orEmpty(),
    district = district.orEmpty(),
    latitude = latitude,
    longitude = longitude,
    precision = (extraMetadata?.get(DistrictCentres.PRECISION_KEY) as? JsonPrimitive)?.contentOrNull
)

@Composable
fun ArtisanHomeAndCraftFields(artisan: NewArtisan, showMissing: Boolean, onChange: (NewArtisan) -> Unit) {
    val context = LocalContext.current
    var centres by remember { mutableStateOf(DistrictCentresList()) }
    LaunchedEffect(Unit) { attempt { DistrictCentres.list(context) }.getOrNull()?.let { centres = it } }
    val latest by rememberUpdatedState(artisan)
    val home = artisan.home
    val states = remember(centres) { centres.states.map { SelectOption(it.name, it.name) } }
    val districts = remember(centres, home.state) { centres.districts(home.state).map { SelectOption(it.name, it.name) } }
    Text(QuestionnaireCopy.s("artisan.homeHint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
    SearchableSelectField(
        label = QuestionnaireCopy.s("artisan.homeState"), options = states, selectedValue = home.state,
        modifier = Modifier.fillMaxWidth(), includeNone = false, searchable = true
    ) { state -> if (state != latest.home.state) onChange(latest.copy(home = ArtisanHome(state = state))) }
    SearchableSelectField(
        label = QuestionnaireCopy.s("artisan.homeDistrict"), options = districts, selectedValue = home.district,
        modifier = Modifier.fillMaxWidth(), includeNone = false, enabled = home.state.isNotBlank(), searchable = true
    ) { district ->
        val centre = centres.centre(latest.home.state, district)
        onChange(latest.copy(home = ArtisanHome(latest.home.state, district, centre?.latitude, centre?.longitude, centre?.precision)))
    }
    CraftPickerField(
        label = QuestionnaireCopy.s("artisan.craft"),
        selectedIds = listOfNotNull(artisan.craftId.ifBlank { null }),
        modifier = Modifier.fillMaxWidth(),
        required = true,
        isError = showMissing && artisan.craftId.isBlank(),
        fallbackNames = if (artisan.craftName.isBlank()) emptyMap() else mapOf(artisan.craftId to artisan.craftName),
        refresh = { QuestionnairePortal.refreshCrafts(context) }
    ) { ids ->
        val id = ids.firstOrNull().orEmpty()
        onChange(latest.copy(craftId = id, craftName = CraftCatalogueCache.catalogue.value?.craft(id)?.name.orEmpty()))
    }
}
