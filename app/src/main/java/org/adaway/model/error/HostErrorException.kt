package org.adaway.model.error

/**
 * This class is an [Exception] thrown on hosts error.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class HostErrorException : Exception {
    /**
     * The exception error type.
     */
    val error: HostError

    /**
     * Constructor.
     *
     * @param error The exception error type.
     */
    constructor(error: HostError) : super("An host error ${error.name} occurred") {
        this.error = error
    }

    /**
     * Constructor.
     *
     * @param error The exception error type.
     * @param cause The cause of this exception.
     */
    constructor(error: HostError, cause: Throwable?) : super("An host error ${error.name} occurred", cause) {
        this.error = error
    }
}
