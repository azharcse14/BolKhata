package com.bolkhata.core.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.IOException

internal const val SAMPLE_RATE = 16_000

/** Blocking source of 16 kHz mono audio in [-1, 1]. */
internal interface AudioInput : AutoCloseable {
    /** Returns the number of samples, or -1 at the end. */
    fun read(samples: FloatArray): Int
}

/** 16 kHz 16-bit mono is the one format that every Android device must record. */
@SuppressLint("MissingPermission") // SpeechEngine.listen() asks for it
internal class Microphone : AudioInput {
    private val record = AudioRecord(
        MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        SAMPLE_RATE * 2 * 10, // 10 s: nothing is lost while a slow phone recognizes
    )
    private var pcm = ShortArray(0)

    init {
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw MicrophoneBusyException()
        } catch (e: Exception) { // IllegalStateException when it could not be opened
            record.release()
            throw e
        }
    }

    override fun read(samples: FloatArray): Int {
        if (pcm.size != samples.size) pcm = ShortArray(samples.size)
        val n = record.read(pcm, 0, pcm.size)
        if (n < 0) throw IOException("the microphone failed: $n")
        // During a call Android does not stop the recording; it only makes it silent.
        if (record.activeRecordingConfiguration?.isClientSilenced == true) throw MicrophoneBusyException()
        for (i in 0 until n) samples[i] = pcm[i] / 32768f
        return n
    }

    override fun close() = record.release()
}
