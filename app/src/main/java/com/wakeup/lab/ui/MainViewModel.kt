package com.wakeup.lab.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wakeup.lab.LabApplication
import com.wakeup.lab.data.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val repository = (app as LabApplication).repository
    private val mutable = MutableStateFlow<Snapshot?>(null)
    val state = mutable.asStateFlow()
    val error = MutableStateFlow<String?>(null)

    init {
        reload()
    }

    fun reload() {
        viewModelScope.launch {
            runCatching { repository.snapshot() }
                .onSuccess { mutable.value = it }
                .onFailure { error.value = it.message ?: "数据读取失败" }
        }
    }

    fun change(action: suspend Repository.() -> Unit) {
        viewModelScope.launch {
            runCatching {
                    repository.action()
                    mutable.value = repository.snapshot()
                    com.wakeup.lab.integration.SystemRefresh.update(getApplication())
                }
                .onFailure { error.value = it.message ?: "操作失败" }
        }
    }
}
