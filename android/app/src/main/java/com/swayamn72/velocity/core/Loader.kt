package com.swayamn72.velocity.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * What every screen that loads something needs. It keeps its data while the phone is turned or
 * another screen is in front.
 */
abstract class Loader : ViewModel() {
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
    private var hasFinished by mutableStateOf(false)
    private var job: Job? = null

    /** Loading again, so there is already something on the screen. */
    val isRefreshing get() = isLoading && hasFinished

    /** If something is still loading, `replace` stops that. Otherwise nothing new starts. */
    protected fun start(replace: Boolean = false, work: suspend () -> Unit) {
        if (replace) job?.cancel() else if (job?.isActive == true) return
        isLoading = true
        job = viewModelScope.launch {
            try {
                work()
            } catch (problem: ApiError) {
                error = problem
            } catch (problem: RiderError) {
                error = problem
            } finally {
                // If it was replaced, the newer one is still loading.
                if (isActive) {
                    isLoading = false
                    hasFinished = true
                }
            }
        }
    }
}

/** For a page that only loads one thing. */
class Loading<T>(private val work: suspend () -> T) : Loader() {
    var result by mutableStateOf<T?>(null)

    fun load() = start(replace = true) { result = work() }
}
