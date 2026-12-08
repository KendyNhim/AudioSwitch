package dev.local.audioswitch

import org.junit.Assert.assertEquals
import org.junit.Test

class RouteControllerTest {
    private class Fake(var state: RouteState, var ok: Boolean = true) : RouteBridge {
        val applied = mutableListOf<RouteState>()
        override fun current() = state
        override fun apply(target: RouteState): Boolean {
            applied += target
            if (ok) state = target
            return ok
        }
    }

    @Test fun `default toggles to speaker`() =
        assertEquals(RouteState.SPEAKER, RouteState.DEFAULT.toggleTarget())

    @Test fun `speaker toggles to default`() =
        assertEquals(RouteState.DEFAULT, RouteState.SPEAKER.toggleTarget())

    @Test fun `unknown toggles to speaker`() =
        assertEquals(RouteState.SPEAKER, RouteState.UNKNOWN.toggleTarget())

    @Test fun `toggle applies the target and reports it`() {
        val bridge = Fake(RouteState.DEFAULT)
        assertEquals(RouteState.SPEAKER, RouteController(bridge).toggle())
        assertEquals(listOf(RouteState.SPEAKER), bridge.applied)
    }

    @Test fun `two toggles return to the starting state`() {
        val bridge = Fake(RouteState.DEFAULT)
        val controller = RouteController(bridge)
        controller.toggle()
        assertEquals(RouteState.DEFAULT, controller.toggle())
        assertEquals(listOf(RouteState.SPEAKER, RouteState.DEFAULT), bridge.applied)
    }

    @Test fun `failed apply reports unknown`() {
        val bridge = Fake(RouteState.DEFAULT, ok = false)
        assertEquals(RouteState.UNKNOWN, RouteController(bridge).toggle())
    }

    @Test fun `onTarget fires with the target before the route is applied`() {
        val bridge = Fake(RouteState.DEFAULT)
        val seen = mutableListOf<String>()
        RouteController(bridge).toggle { target ->
            seen += "$target applied=${bridge.applied}"
        }
        assertEquals(listOf("SPEAKER applied=[]"), seen)
    }
}
