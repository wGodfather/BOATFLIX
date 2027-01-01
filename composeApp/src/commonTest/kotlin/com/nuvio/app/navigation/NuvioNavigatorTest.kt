package com.nuvio.app.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import kotlin.test.Test
import kotlin.test.assertEquals

class NuvioNavigatorTest {
    private val backStack = NavBackStack<NavKey>(TabsRoute)
    private val navigator = NuvioNavigator(backStack)
    private val film = DetailRoute(type = "movie", id = "tt1", title = "Film")

    @Test
    fun `a double click opens the page once`() {
        navigator.navigate(film)
        navigator.navigate(film)

        assertEquals(listOf(TabsRoute, film), navigator.routes)
        navigator.popBackStack()
        assertEquals(TabsRoute, navigator.currentRoute)
    }

    @Test
    fun `the same page can be opened again from another one`() {
        val other = DetailRoute(type = "movie", id = "tt2", title = "Other")
        navigator.navigate(film)
        navigator.navigate(other)
        navigator.navigate(film)

        assertEquals(listOf(TabsRoute, film, other, film), navigator.routes)
    }
}
