package com.itimetable.lab.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.itimetable.lab.LabApplication
import com.itimetable.lab.data.*
import com.itimetable.lab.integration.RefreshScope
import com.itimetable.lab.integration.SystemRefresh
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class MainViewModel(app: Application) : AndroidViewModel(app) {
    internal var wallpaperEdit: WallpaperEdit? = null
    internal val intelligence = IntelligenceSession()
    internal val intelligenceScope
        get() = viewModelScope

    val repository = (app as LabApplication).repository
    private val mutable = MutableStateFlow<Snapshot?>(null)
    val state = mutable.asStateFlow()
    val error = MutableStateFlow<String?>(null)
    private val mutations = Mutex()
    private val systemUpdates = Mutex()
    private var reloadJob: Job? = null
    private var reloadRequested = false

    init {
        intelligence.restoreDraft(app)
        reload()
    }

    fun reload() {
        reloadRequested = true
        if (reloadJob?.isActive == true) return
        reloadJob =
            viewModelScope.launch {
                try {
                    do {
                        reloadRequested = false
                        mutations.withLock {
                            mutable.value = withContext(Dispatchers.IO) { repository.snapshot() }
                        }
                    } while (reloadRequested)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error.value = failure.message ?: "数据读取失败"
                }
            }
    }

    fun change(refresh: RefreshScope = RefreshScope.ALL, action: suspend Repository.() -> Unit) {
        viewModelScope.launch {
            try {
                mutations.withLock {
                    repository.action()
                    mutable.value = withContext(Dispatchers.IO) { repository.snapshot() }
                }
                if (refresh != RefreshScope.NONE)
                    systemUpdates.withLock {
                        SystemRefresh.update(
                            getApplication(),
                            mutable.value,
                            reminders = refresh == RefreshScope.ALL,
                        )
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error.value = failure.message ?: "操作失败"
            }
        }
    }
}
