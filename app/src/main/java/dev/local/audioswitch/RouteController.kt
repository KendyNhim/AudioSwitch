package dev.local.audioswitch

class RouteController(private val bridge: RouteBridge) {
    /**
     * @param onTarget runs with the chosen target before the route is applied, so the
     * caller can show feedback while audioserver is still reconfiguring.
     */
    @Synchronized
    fun toggle(onTarget: ((RouteState) -> Unit)? = null): RouteState {
        val target = bridge.current().toggleTarget()
        onTarget?.invoke(target)
        return if (bridge.apply(target)) target else RouteState.UNKNOWN
    }
}
