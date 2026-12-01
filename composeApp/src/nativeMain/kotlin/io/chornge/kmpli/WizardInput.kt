package io.chornge.kmpli

import com.github.ajalt.mordant.input.InputReceiver
import com.github.ajalt.mordant.input.enterRawMode
import com.github.ajalt.mordant.input.receiveKeyEvents
import com.github.ajalt.mordant.rendering.TextColors.brightCyan
import com.github.ajalt.mordant.rendering.TextColors.brightMagenta
import com.github.ajalt.mordant.rendering.TextColors.brightRed
import com.github.ajalt.mordant.rendering.TextColors.gray
import com.github.ajalt.mordant.terminal.StringPrompt
import com.github.ajalt.mordant.terminal.Terminal
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.fflush
import platform.posix.stdout

/** Choices and answers for the wizard: arrow keys where raw mode works, numbers everywhere else. */
internal class WizardInput(private val terminal: Terminal, interactive: Boolean?) {
    private val accent = brightMagenta
    private val highlight = brightCyan
    private val muted = gray
    private val danger = brightRed

    private val supportsInteractive: Boolean by lazy {
        interactive ?: runCatching { terminal.enterRawMode().close() }.isSuccess
    }

    // Running out of input is not the same as cancelling: both end the wizard without a result,
    // but only cancelling is a choice, so the caller must be able to tell them apart.
    var exhausted = false
        private set

    fun ask(label: String, default: String): String? =
        StringPrompt("  ${accent("?")} $label", terminal = terminal, default = default).ask()
            .also { if (it == null) exhausted = true }

    /** The chosen index, or null when the user cancels or input runs out. */
    fun choose(
        options: List<String>,
        showHint: Boolean = true,
        startIndex: Int = 0,
        defaultIndex: Int = startIndex
    ): Int? = if (supportsInteractive) {
        selectWithArrows(options, startIndex)
    } else {
        selectByNumber(options, showHint, defaultIndex)
    }

    private fun selectByNumber(options: List<String>, showHint: Boolean, defaultIndex: Int): Int? {
        if (showHint) {
            terminal.println(muted("  Use number to select, or q to quit"))
            terminal.println()
        }
        options.forEachIndexed { index, option -> terminal.println("    ${highlight("${index + 1}")}  $option") }
        terminal.println()

        var choice: Int? = null
        while (choice == null) {
            val answer = ask("Choice", "${defaultIndex + 1}")?.trim()
            val index = answer?.toIntOrNull()?.minus(1)
            choice = when {
                answer == null || answer.equals("q", ignoreCase = true) -> CANCELLED
                index != null && index in options.indices -> index
                else -> null.also { terminal.println(danger("  ✗ Enter a number from 1 to ${options.size}")) }
            }
        }
        return choice.takeIf { it != CANCELLED }
    }

    private fun selectWithArrows(options: List<String>, startIndex: Int): Int? {
        var cursor = startIndex.coerceIn(0, options.lastIndex)
        renderSelectList(options, cursor)
        return terminal.receiveKeyEvents { event ->
            val moved = moveCursor(event.key, cursor, options.size)
            val outcome = when {
                event.ctrl && event.key == "c" -> CANCELLED
                event.key == "Enter" -> cursor
                event.key in setOf("Escape", "q") -> CANCELLED
                else -> null
            }
            if (outcome != null || moved != null) clearSelectList(options.size)
            when {
                outcome != null -> InputReceiver.Status.Finished(outcome.takeIf { it != CANCELLED })
                moved != null -> InputReceiver.Status.Continue.also {
                    cursor = moved
                    renderSelectList(options, cursor)
                }
                else -> InputReceiver.Status.Continue
            }
        }
    }

    private fun moveCursor(key: String, cursor: Int, size: Int): Int? = when (key) {
        "ArrowUp", "Up", "k" -> (cursor - 1).mod(size)
        "ArrowDown", "Down", "j" -> (cursor + 1).mod(size)
        else -> null
    }

    private fun renderSelectList(options: List<String>, cursor: Int) {
        options.forEachIndexed { index, option ->
            terminal.println("    " + if (index == cursor) highlight("❯ $option") else "  $option")
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun clearSelectList(count: Int) {
        print("\u001B[A\u001B[2K".repeat(count) + "\r")
        fflush(stdout)
    }

    private companion object {
        const val CANCELLED = -1
    }
}
