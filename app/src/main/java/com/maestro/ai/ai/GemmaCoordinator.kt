package com.maestro.ai.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Global mutex coordinating exclusive use of the Gemma engine across
 * Scene analysis, Music Portrait generation, Weekly Report keyword inference,
 * and AI Radio DJ commentary.
 *
 * Only one Owner can hold the engine at a time. Other callers suspend until released.
 * UI surfaces observe `currentOwner` to display "AI 推断中" / "AI inferring" hints.
 */
object GemmaCoordinator {
    val mutex = Mutex()

    sealed class Owner {
        data object None : Owner()
        data object Scene : Owner()
        data object Portrait : Owner()
        data object Weekly : Owner()
        data object Dj : Owner()
    }

    private val _currentOwner = MutableStateFlow<Owner>(Owner.None)
    val currentOwner: StateFlow<Owner> = _currentOwner

    suspend fun <T> withOwner(owner: Owner, block: suspend () -> T): T {
        return mutex.withLock {
            _currentOwner.value = owner
            try {
                block()
            } finally {
                _currentOwner.value = Owner.None
            }
        }
    }

    /** Best-effort owner check; returns true if no one holds the lock. */
    fun isFree(): Boolean = !mutex.isLocked
}
