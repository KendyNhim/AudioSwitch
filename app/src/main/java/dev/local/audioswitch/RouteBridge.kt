package dev.local.audioswitch

interface RouteBridge {
    fun current(): RouteState
    fun apply(target: RouteState): Boolean
}
