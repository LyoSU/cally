// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.transcription

import dev.lyo.callrec.core.L
import dev.lyo.callrec.di.AppContainer
import dev.lyo.callrec.storage.RecordingPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** UI-observable state of a single transcription run. */
sealed interface TranscribeState {
    data object Idle : TranscribeState
    data object Running : TranscribeState
    data class Done(val text: String) : TranscribeState
    data class Error(val message: String) : TranscribeState
}

/**
 * Runs one transcription at a time for the screen that owns it. Work runs on
 * the app scope so leaving the screen doesn't throw away a paid-for result:
 * the transcript still lands in the DB.
 */
class TranscribeJob(
    private val container: AppContainer,
) {
    private val _state = MutableStateFlow<TranscribeState>(TranscribeState.Idle)
    val state: StateFlow<TranscribeState> = _state.asStateFlow()

    private var currentJob: Job? = null

    fun start(callId: String, audioPath: String) {
        if (currentJob?.isActive == true) return
        _state.value = TranscribeState.Running
        currentJob = container.appScope.launch(Dispatchers.IO) {
            try {
                L.i("TranscribeJob", "starting transcribe callId=$callId")
                val audioFile = requireNotNull(RecordingPaths.materializeToCache(container.appContext, audioPath)) {
                    "could not open $audioPath for transcription"
                }
                val text = CloudTranscriber(container.appContext, container.settings).transcribe(audioFile)
                L.d("TranscribeJob", "got ${text.length} chars")
                container.db.calls().setTranscript(callId, text)
                _state.value = TranscribeState.Done(text)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                L.e("TranscribeJob", "transcription failed", t)
                _state.value = TranscribeState.Error(t.message ?: t.javaClass.simpleName)
            }
        }
    }
}
