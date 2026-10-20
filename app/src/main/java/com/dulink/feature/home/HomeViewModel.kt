package com.dulink.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dulink.core.data.ConnectionRepository

class HomeViewModel(repository: ConnectionRepository) : ViewModel() {
    val connection = repository.snapshot

    companion object {
        fun factory(repository: ConnectionRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel(repository) }
        }
    }
}
