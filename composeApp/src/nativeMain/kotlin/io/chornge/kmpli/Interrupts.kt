@file:OptIn(ExperimentalForeignApi::class)

package io.chornge.kmpli

import io.chornge.kmpli.interrupts.kmpli_begin_staging
import io.chornge.kmpli.interrupts.kmpli_command_finished
import io.chornge.kmpli.interrupts.kmpli_end_staging
import io.chornge.kmpli.interrupts.kmpli_exit_interrupted
import io.chornge.kmpli.interrupts.kmpli_interrupt_pending
import kotlinx.cinterop.ExperimentalForeignApi

/** Holds interrupts while a staging directory exists, so it is removed before they end the process. */
internal interface Interrupts {
    fun beginStaging()

    /** Leaves staging, then ends the process as a held interrupt asked, if one arrived. */
    fun endStaging()

    fun pending(): Boolean
}

internal class InterruptedException : Exception("Interrupted")

internal class NativeInterrupts(private val terminate: (Int) -> Unit = ::kmpli_exit_interrupted) : Interrupts {
    override fun beginStaging() = kmpli_begin_staging()

    override fun endStaging() {
        val interrupt = kmpli_end_staging()
        if (interrupt != 0) terminate(interrupt)
    }

    override fun pending(): Boolean = kmpli_interrupt_pending() != 0

    companion object {
        fun commandFinished(status: Int) = kmpli_command_finished(status)
    }
}

internal inline fun <T> Interrupts.staging(block: () -> T): T {
    beginStaging()
    try {
        return block()
    } finally {
        endStaging()
    }
}

internal fun Interrupts.stopIfInterrupted() {
    if (pending()) throw InterruptedException()
}
