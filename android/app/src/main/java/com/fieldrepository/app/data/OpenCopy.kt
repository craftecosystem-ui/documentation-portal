package com.fieldrepository.app.data

import android.app.Activity
import android.content.Intent

private const val HANDED_OVER = "handed_over"

fun Activity.handedToTheOpenCopy(): Boolean {
    if (isTaskRoot || intent.getBooleanExtra(HANDED_OVER, false)) return false
    val onward = Intent(intent).setClass(this, javaClass).putExtra(HANDED_OVER, true).addFlags(
        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
    )
    finish()
    startActivity(onward)
    return true
}
