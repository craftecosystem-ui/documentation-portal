package com.fieldrepository.app.ui

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fieldrepository.app.data.DraftValues
import com.fieldrepository.app.data.LocationRequest
import kotlinx.serialization.Serializable

@Serializable
data class StatedPlace(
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

internal class StatedPlaceState(parkedIn: MutableState<StatedPlace> = mutableStateOf(StatedPlace())) {
    var parked by parkedIn
    var inherited by mutableStateOf<Pair<InheritedPlace, InheritResult>?>(null)
    var inheritPrevious by mutableStateOf(StatedPlace())
    var touched by mutableStateOf(false)
    var round by mutableIntStateOf(0)
        private set
    var undone: String? = null

    fun follow(source: InheritedPlace, current: StatedPlace, fromDevice: Set<String> = emptySet()): StatedPlace? {
        val last = inherited
        if (last != null && last.first.sourceId == source.sourceId) return null
        val own = withoutInherited(current)
        val offered = inheritStatedAddress("", "", "", source)
        val free = listOf("state" to own.state, "district" to own.district, "village" to own.village, "pincode" to own.pincode)
            .all { (field, value) -> value.isBlank() || field in fromDevice }
        if (offered.filled.isEmpty() || !free || source.sourceId == undone) {
            inherited = null
            inheritPrevious = StatedPlace()
            return own.takeIf { it != current }
        }
        undone = null
        inheritPrevious = own
        inherited = source to offered
        return own.copy(state = offered.state, district = offered.district, village = offered.village, pincode = offered.pincode)
    }

    private fun withoutInherited(current: StatedPlace): StatedPlace {
        val before = inherited?.second ?: return current
        fun free(field: String, now: String, then: String) = if (field in before.filled && now == then) "" else now
        val district = free("district", current.district, before.district)
        return current.copy(
            state = if (district.isNotBlank()) current.state else free("state", current.state, before.state),
            district = district,
            village = free("village", current.village, before.village),
            pincode = free("pincode", current.pincode, before.pincode)
        )
    }

    fun reset() {
        parked = StatedPlace()
        inherited = null
        inheritPrevious = StatedPlace()
        touched = false
        undone = null
        round++
    }

    fun kept(location: LocationRequest?): Map<String, String> {
        val place = location?.statedPlace() ?: parked
        val chosen = mapOf(
            STATE to place.state, DISTRICT to place.district, "village" to place.village,
            "pincode" to place.pincode, "pinLat" to place.pinLat, "pinLng" to place.pinLng,
            "touched" to touched.toString(), "undone" to undone.orEmpty()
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
        parked = StatedPlace(text(STATE), text(DISTRICT), text("village"), text("pincode"), text("pinLat"), text("pinLng"))
        touched = text("touched") == "true"
        undone = text("undone").ifBlank { null }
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
