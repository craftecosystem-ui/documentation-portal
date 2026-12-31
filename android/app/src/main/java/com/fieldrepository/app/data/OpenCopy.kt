package com.fieldrepository.app.data

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import com.fieldrepository.app.MainActivity

private const val HANDED_OVER = "handed_over"

private const val TO_THE_OPEN_COPY =
    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP

fun Context.openAppIntent(): Intent = Intent(this, MainActivity::class.java).addFlags(TO_THE_OPEN_COPY)

fun Activity.handedToTheOpenCopy(): Boolean {
    if (intent.getBooleanExtra(HANDED_OVER, false)) return false
    val open = getSystemService(ActivityManager::class.java).appTasks.firstOrNull { holdsAnotherCopy(it) }
    val onward = Intent(intent).setClass(this, javaClass).putExtra(HANDED_OVER, true).addFlags(TO_THE_OPEN_COPY)
    val handedOver = open != null && attempt { open.startActivity(this, onward, null) }.isSuccess
    if (isTaskRoot) {
        if (handedOver) finishAndRemoveTask()
        return handedOver
    }
    finish()
    if (!handedOver) startActivity(onward)
    return true
}

@Suppress("DEPRECATION")
private fun Activity.holdsAnotherCopy(task: ActivityManager.AppTask): Boolean = attempt {
    val about = task.taskInfo ?: return@attempt false
    about.id != -1 && about.id != taskId && about.baseActivity == componentName
}.getOrDefault(false)
