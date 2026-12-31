package com.fieldrepository.app.ui

import androidx.compose.runtime.MutableState

class KeptPlace(private val read: () -> StatedPlace, private val write: (StatedPlace) -> Unit) : MutableState<StatedPlace> {
    override var value: StatedPlace
        get() = read()
        set(next) {
            if (next != read()) write(next)
        }

    override fun component1(): StatedPlace = value

    override fun component2(): (StatedPlace) -> Unit = { value = it }
}
