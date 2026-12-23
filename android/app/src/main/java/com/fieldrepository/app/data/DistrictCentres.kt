package com.fieldrepository.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class DistrictCentre(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val precision: String = DistrictCentres.OWN_CENTRE
)

@Serializable
data class StateDistrictCentres(val name: String, val districts: List<DistrictCentre> = emptyList())

@Serializable
data class DistrictCentresList(val states: List<StateDistrictCentres> = emptyList()) {
    fun districts(state: String): List<DistrictCentre> = states.firstOrNull { it.name == state }?.districts.orEmpty()

    fun centre(state: String, district: String): DistrictCentre? = districts(state).firstOrNull { it.name == district }
}

object DistrictCentres {
    const val ASSET = "district-centres.json"
    const val OWN_CENTRE = "district"
    const val PRECISION_KEY = "pinPrecision"

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    @Volatile
    private var loaded: DistrictCentresList? = null

    fun decode(text: String): DistrictCentresList = json.decodeFromString(DistrictCentresList.serializer(), text)

    suspend fun list(context: Context): DistrictCentresList = loaded ?: lock.withLock {
        loaded ?: withContext(Dispatchers.IO) {
            context.applicationContext.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { decode(it.readText()) }
        }.also { loaded = it }
    }
}
