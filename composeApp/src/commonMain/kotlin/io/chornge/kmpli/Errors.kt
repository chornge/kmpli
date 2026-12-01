package io.chornge.kmpli

// The command line itself was wrong. Reported with exit code 2, before anything is downloaded.
class InvalidInputException(message: String) : Exception(message)

// The command line was fine but the project could not be generated. Reported with exit code 1.
open class GenerationException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal fun invalidInput(message: String): Nothing = throw InvalidInputException(message)

internal fun generationFailed(message: String): Nothing = throw GenerationException(message)
