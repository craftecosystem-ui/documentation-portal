package com.fieldrepository.app.workshopsetup.portal

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.data.FieldRepository
import com.fieldrepository.app.data.LocationRequest
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.data.UserDto
import com.fieldrepository.app.ui.FieldPermissions
import com.fieldrepository.app.ui.LocationFieldsSection
import com.fieldrepository.app.ui.StatedPlace
import com.fieldrepository.app.ui.StatedPlaceState
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupApi

private const val VISIT_LOCATION_HEADING = "Visit location"

object WorkshopSetupPortal {
    @Volatile
    private var service: WorkshopSetupApi? = null

    fun mayOpen(user: UserDto?): Boolean = user != null && FieldPermissions.canManageWorkshops(user)

    fun api(context: Context): WorkshopSetupApi {
        service?.let { return it }
        return synchronized(this) {
            service ?: ApiClient.retrofit(TokenStore(context.applicationContext))
                .create(WorkshopSetupApi::class.java)
                .also { service = it }
        }
    }
}

@Composable
fun WorkshopSetupPlaceStep(
    repository: FieldRepository,
    location: LocationRequest?,
    kept: MutableState<StatedPlace>,
    onChange: (LocationRequest?) -> Unit,
    showError: Boolean,
    onMessage: (String) -> Unit,
) {
    LocationFieldsSection(
        repository = repository,
        value = location,
        onChange = onChange,
        required = true,
        isEdit = true,
        showRequirementError = showError,
        onMessage = onMessage,
        heading = VISIT_LOCATION_HEADING,
        stated = remember(kept) { StatedPlaceState(kept) },
    )
}
