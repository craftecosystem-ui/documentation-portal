package com.fieldrepository.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fieldrepository.app.data.DraftValues
import com.fieldrepository.app.data.LocationRequest

internal data class StatedPlace(
    val state: String = "",
    val district: String = "",
    val village: String = "",
    val pincode: String = "",
    val pinLat: String = "",
    val pinLng: String = ""
) {
    val isEmpty: Boolean
        get() = state.isBlank() && district.isBlank() && village.isBlank() && pincode.isBlank() &&
            pinLat.isBlank() && pinLng.isBlank()
}

internal class StatedPlaceState {
    var parked by mutableStateOf(StatedPlace())
    var inherited by mutableStateOf<Pair<InheritedPlace, InheritResult>?>(null)
    var inheritPrevious by mutableStateOf(StatedPlace())
    var touched by mutableStateOf(false)
    var round by mutableIntStateOf(0)
        private set
    private var fromDraft = false

    fun takesArtisanPlace(held: StatedPlace): Boolean =
        !fromDraft || (held.state.isBlank() && held.district.isBlank())

    fun withoutInherited(held: StatedPlace): StatedPlace {
        val before = inherited?.second ?: return held
        return held.copy(
            state = if ("state" in before.filled && held.state == before.state) inheritPrevious.state else held.state,
            district = if ("district" in before.filled && held.district == before.district) inheritPrevious.district else held.district,
            village = if ("village" in before.filled && held.village == before.village) inheritPrevious.village else held.village,
            pincode = if ("pincode" in before.filled && held.pincode == before.pincode) inheritPrevious.pincode else held.pincode
        )
    }

    fun reset() {
        parked = StatedPlace()
        inherited = null
        inheritPrevious = StatedPlace()
        touched = false
        fromDraft = false
        round++
    }

    fun kept(location: LocationRequest?): Map<String, String> {
        val place = location?.statedPlace() ?: parked
        val chosen = mapOf(
            STATE to place.state, DISTRICT to place.district, "village" to place.village,
            "pincode" to place.pincode, "pinLat" to place.pinLat, "pinLng" to place.pinLng,
            "touched" to touched.toString()
        )
        val (source, filled) = inherited ?: return chosen
        return chosen + mapOf(
            "fromName" to source.fromName, "fromId" to source.sourceId.orEmpty(), "filled" to filled.filled.joinToString(","),
            "fromState" to filled.state, "fromDistrict" to filled.district,
            "fromVillage" to filled.village, "fromPincode" to filled.pincode
        )
    }

    fun restore(kept: Map<String, String>) {
        fun text(key: String) = kept[key].orEmpty()
        fromDraft = true
        parked = StatedPlace(text(STATE), text(DISTRICT), text("village"), text("pincode"), text("pinLat"), text("pinLng"))
        touched = text("touched") == "true"
        inheritPrevious = StatedPlace()
        val filled = text("filled").split(",").filter { it.isNotBlank() }
        inherited = if (filled.isEmpty()) null else InheritedPlace(
            fromName = text("fromName"), sourceId = text("fromId").ifBlank { null },
            state = text("fromState"), district = text("fromDistrict"), village = text("fromVillage"), pincode = text("fromPincode")
        ) to InheritResult(text("fromState"), text("fromDistrict"), text("fromVillage"), filled, text("fromPincode"))
    }

    fun restoreFrom(decoded: Any?) {
        val kept = decoded as? Map<*, *> ?: return
        restore(kept.entries.associate { (key, value) -> key.toString() to value.toString() })
    }

    fun draftInto(draft: FormDraft, key: String, location: () -> LocationRequest?) {
        draft.bindCustom("$key.place", { DraftValues.encode(kept(location())) }, { restoreFrom(DraftValues.decode(it)) })
    }

    companion object {
        const val STATE = "state"
        const val DISTRICT = "district"
    }
}
