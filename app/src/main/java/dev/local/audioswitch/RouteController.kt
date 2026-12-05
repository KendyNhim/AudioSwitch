package dev.local.audioswitch

class RouteController(private val bridge: RouteBridge) {
    @Synchronized
    fun toggle(): RouteState {
        val target = bridge.current().toggleTarget()
        return if (bridge.apply(target)) target else RouteState.UNKNOWN
    }
}
