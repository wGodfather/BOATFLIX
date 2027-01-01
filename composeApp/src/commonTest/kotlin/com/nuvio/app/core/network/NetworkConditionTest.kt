package com.nuvio.app.core.network

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class NetworkConditionTest {
    private val servers = listOf("https://primary.invalid/rest/v1/", "https://fallback.invalid/rest/v1/")

    @Test
    fun withoutAnAccountServerTheInternetAloneMeansOnline() = runTest {
        assertEquals(
            NetworkCondition.Online,
            networkConditionFor(internetReachable = true, accountServerUrls = emptyList()) { error("nothing to probe") },
        )
    }

    @Test
    fun withoutInternetNoServerIsProbed() = runTest {
        for (urls in listOf(emptyList(), servers)) {
            assertEquals(NetworkCondition.NoInternet, networkConditionFor(false, urls) { error("not probed") })
        }
    }

    @Test
    fun anAccountServerDecidesOnlyWhereOneIsConfigured() = runTest {
        assertEquals(NetworkCondition.Online, networkConditionFor(true, servers) { it == servers.last() })
        assertEquals(NetworkCondition.ServersUnreachable, networkConditionFor(true, servers) { false })
    }
}
