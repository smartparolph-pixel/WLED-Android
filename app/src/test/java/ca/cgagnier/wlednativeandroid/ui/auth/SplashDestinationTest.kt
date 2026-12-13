package ca.cgagnier.wlednativeandroid.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Test

class SplashDestinationTest {

    @Test
    fun storeBuildsSkipLogIn() {
        assertEquals(SplashDestination.MAIN, splashDestination(accountsEnabled = false, hasSession = false))
        assertEquals(SplashDestination.MAIN, splashDestination(accountsEnabled = false, hasSession = true))
    }

    @Test
    fun withAccountsLogInIsAskedOnlyWhenSignedOut() {
        assertEquals(SplashDestination.LOGIN, splashDestination(accountsEnabled = true, hasSession = false))
        assertEquals(SplashDestination.MAIN, splashDestination(accountsEnabled = true, hasSession = true))
    }
}
