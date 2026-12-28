package com.ember.mobile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

/** Keeps the running app, with its transfers, while Android rebuilds the screen. */
class EmberViewModel(application: Application) : AndroidViewModel(application) {
    val controller = EmberController(application)

    override fun onCleared() = controller.close()

    companion object {
        fun factory(application: Application) = viewModelFactory { initializer { EmberViewModel(application) } }
    }
}
