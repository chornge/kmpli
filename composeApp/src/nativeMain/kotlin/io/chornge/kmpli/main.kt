package io.chornge.kmpli

import kotlin.system.exitProcess

fun main(args: Array<String>) {
    exitProcess(if (args.isEmpty()) runWizard() else Kmpli().run(args))
}

private fun runWizard(): Int {
    val wizard = TuiWizard()
    val result = wizard.run()
    return when {
        result != null -> {
            wizard.printProgress("Starting project generation...")
            Kmpli().create(result.toRequest())
        }
        // Cancelling is a choice and exits 0. Running out of input means nobody could answer, as
        // with `docker run` without -it, so reporting success would hide that nothing was created.
        wizard.wasInputExhausted -> {
            writeStderr("Error: no input available to answer the wizard's prompts.")
            writeStderr("Pass flags instead, or attach a terminal (docker run -it ...).")
            writeStderr("Run 'kmpli --help' for usage.")
            Kmpli.EXIT_FAILED
        }
        else -> Kmpli.EXIT_OK
    }
}
