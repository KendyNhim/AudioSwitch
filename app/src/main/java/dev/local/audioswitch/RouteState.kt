package dev.local.audioswitch

enum class RouteState {
    DEFAULT, SPEAKER, UNKNOWN;

    fun toggleTarget(): RouteState = when (this) {
        DEFAULT -> SPEAKER
        SPEAKER -> DEFAULT
        UNKNOWN -> SPEAKER
    }
}
