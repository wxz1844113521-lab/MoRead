package com.mozhi.reader.core.speech

/** Active ambient audio owner so Stage full soundscape and Theater ambient bed never overlap. */
enum class AmbientOwner {
    NONE,
    STAGE,
    THEATER
}

/** Source surface feeding playback state into the shared Theater ambient bed. */
enum class AmbientSource {
    LISTEN,
    READER,
    VN
}

/**
 * Lightweight process-wide mutex coordinator guaranteeing that Stage full soundscape and
 * Theater looping ambient bed never double-play simultaneously.
 */
object AmbientAudioCoordinator {
    @Volatile
    var activeOwner: AmbientOwner = AmbientOwner.NONE
        private set

    @Volatile
    private var stageYieldListener: (() -> Unit)? = null

    @Volatile
    private var theaterYieldListener: (() -> Unit)? = null

    fun registerStage(listener: (() -> Unit)?) {
        stageYieldListener = listener
    }

    fun registerTheater(listener: (() -> Unit)?) {
        theaterYieldListener = listener
    }

    fun acquire(owner: AmbientOwner) {
        val previous = activeOwner
        activeOwner = owner
        if (owner == AmbientOwner.STAGE && previous == AmbientOwner.THEATER) {
            theaterYieldListener?.invoke()
        } else if (owner == AmbientOwner.THEATER && previous == AmbientOwner.STAGE) {
            stageYieldListener?.invoke()
        }
    }

    fun release(owner: AmbientOwner) {
        if (activeOwner == owner) {
            activeOwner = AmbientOwner.NONE
        }
    }

    /** Pure test helper for resetting coordination state. */
    fun resetForTest() {
        activeOwner = AmbientOwner.NONE
        stageYieldListener = null
        theaterYieldListener = null
    }
}

/** Smooth target gain helper for Stage ambience/music while dialogue speech is active. */
object StageDuckingPolicy {
    const val SPEECH_DUCK_FACTOR = 0.28f

    fun targetGain(wanted: Boolean, focused: Boolean, systemDuck: Boolean, speechActive: Boolean): Float {
        if (!wanted || !focused) return 0f
        return when {
            speechActive -> SPEECH_DUCK_FACTOR
            systemDuck -> 0.3f
            else -> 1f
        }
    }
}
