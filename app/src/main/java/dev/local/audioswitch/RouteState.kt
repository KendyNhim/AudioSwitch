package dev.local.audioswitch

enum class RouteState {
    DEFAULT, SPEAKER, UNKNOWN;

    /** Wire value for the AIDL calls: DEFAULT 0, SPEAKER 1, UNKNOWN 2. */
    fun code(): Int = ordinal

    fun toggleTarget(): RouteState = when (this) {
        DEFAULT -> SPEAKER
        SPEAKER -> DEFAULT
        UNKNOWN -> SPEAKER
    }
}
