package dev.local.audioswitch

class RouteService : IRouteService.Stub() {
    override fun setSpeaker(): Boolean = AudioStrategy.setSpeaker()

    override fun setDefault(): Boolean = AudioStrategy.setDefault()

    override fun getState(): Int = when (AudioStrategy.current()) {
        RouteState.DEFAULT -> 0
        RouteState.SPEAKER -> 1
        RouteState.UNKNOWN -> 2
    }

    // Shizuku calls this reflectively when it tears the user service down.
    fun destroy() {}
}
