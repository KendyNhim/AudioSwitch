package dev.local.audioswitch

fun RouteState.label(): String = when (this) {
    RouteState.SPEAKER -> "Speaker"
    RouteState.DEFAULT -> "Headphones"
    RouteState.UNKNOWN -> "Unavailable"
}
