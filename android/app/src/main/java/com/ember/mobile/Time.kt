package com.ember.mobile

import android.content.res.Resources

/** A drop lives for 12 hours at most. */
const val MAX_DROP_MINUTES = 12 * 60

/** Time left in words, rounded down so that Ember never promises more than there is. */
fun timeLeftText(resources: Resources, expiresAtSeconds: Long, nowSeconds: Long): String {
    val minutes = ((expiresAtSeconds - nowSeconds).coerceAtLeast(0) / 60).toInt()
    return when {
        minutes >= 180 || minutes >= 60 && minutes % 60 == 0 -> resources.getString(R.string.left_hours, minutes / 60)
        minutes >= 60 -> resources.getString(R.string.left_hours_minutes, minutes / 60, minutes % 60)
        minutes > 0 -> resources.getString(R.string.left_minutes, minutes)
        else -> resources.getString(R.string.left_moments)
    }
}
