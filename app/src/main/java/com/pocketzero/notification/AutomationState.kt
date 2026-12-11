package com.pocketzero.notification

import com.pocketzero.domain.engine.ProcessingResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class LastCapture(val at: Long, val result: ProcessingResult)

data class TestOutcome(val at: Long, val result: ProcessingResult?)

/** Live, in-memory automation status for the UI. Nothing here is persisted. */
@Singleton
class AutomationState @Inject constructor() {
    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    private val _processing = MutableStateFlow(false)
    val processing: StateFlow<Boolean> = _processing.asStateFlow()

    private val _lastCapture = MutableStateFlow<LastCapture?>(null)
    val lastCapture: StateFlow<LastCapture?> = _lastCapture.asStateFlow()

    private val _testOutcome = MutableStateFlow<TestOutcome?>(null)
    val testOutcome: StateFlow<TestOutcome?> = _testOutcome.asStateFlow()

    private val _awaitingTest = MutableStateFlow(false)
    val awaitingTest: StateFlow<Boolean> = _awaitingTest.asStateFlow()

    fun setConnected(v: Boolean) { _listenerConnected.value = v }
    fun setProcessing(v: Boolean) { _processing.value = v }
    fun recordCapture(at: Long, result: ProcessingResult) { _lastCapture.value = LastCapture(at, result) }
    fun startTest() { _testOutcome.value = null; _awaitingTest.value = true }
    fun finishTest(at: Long, result: ProcessingResult?) { _testOutcome.value = TestOutcome(at, result); _awaitingTest.value = false }
    fun cancelTest() { _awaitingTest.value = false }
}
