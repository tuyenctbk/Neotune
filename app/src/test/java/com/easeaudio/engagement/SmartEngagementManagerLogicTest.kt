package com.easeaudio.engagement

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartEngagementManagerLogicTest {

    @Test
    fun testRatingNotPromptedIfAlreadyRated() {
        val shouldPrompt = EngagementPolicy.shouldPromptRating(
            hasRatedApp = true,
            rateDismissCount = 0,
            daysSinceLastRate = null,
            daysSinceAnyPrompt = null,
            daysSinceFirstLaunch = 15,
            sessionCount = 12,
            listeningTimeMinutes = 120,
            favoritesCount = 5
        )
        assertFalse("Should never prompt rating if user already rated", shouldPrompt)
    }

    @Test
    fun testRatingNotPromptedOnceDismissed() {
        val shouldPrompt = EngagementPolicy.shouldPromptRating(
            hasRatedApp = false,
            rateDismissCount = 1,
            daysSinceLastRate = 90,
            daysSinceAnyPrompt = 90,
            daysSinceFirstLaunch = 100,
            sessionCount = 30,
            listeningTimeMinutes = 300,
            favoritesCount = 10
        )
        assertFalse("Should never prompt rating once user dismissed it", shouldPrompt)
    }

    @Test
    fun testRatingNotPromptedWithinGlobalCooldown() {
        val shouldPrompt = EngagementPolicy.shouldPromptRating(
            hasRatedApp = false,
            rateDismissCount = 0,
            daysSinceLastRate = null,
            daysSinceAnyPrompt = 10, // less than 21-day global cooldown
            daysSinceFirstLaunch = 20,
            sessionCount = 12,
            listeningTimeMinutes = 120,
            favoritesCount = 5
        )
        assertFalse("Should not prompt rating within 21-day global cooldown", shouldPrompt)
    }

    @Test
    fun testRatingNotPromptedWithinRateCooldown() {
        val shouldPrompt = EngagementPolicy.shouldPromptRating(
            hasRatedApp = false,
            rateDismissCount = 0,
            daysSinceLastRate = 30, // only 30 days, needs 45
            daysSinceAnyPrompt = 30,
            daysSinceFirstLaunch = 40,
            sessionCount = 15,
            listeningTimeMinutes = 120,
            favoritesCount = 5
        )
        assertFalse("Should not prompt rating within 45-day rate cooldown", shouldPrompt)
    }

    @Test
    fun testRatingNotPromptedIfInsufficientExperience() {
        val tooEarlyDays = EngagementPolicy.shouldPromptRating(
            hasRatedApp = false,
            rateDismissCount = 0,
            daysSinceLastRate = null,
            daysSinceAnyPrompt = null,
            daysSinceFirstLaunch = 4, // needs 7
            sessionCount = 10,
            listeningTimeMinutes = 90,
            favoritesCount = 4
        )
        assertFalse("Should not prompt if installed for less than 7 days", tooEarlyDays)

        val tooFewSessions = EngagementPolicy.shouldPromptRating(
            hasRatedApp = false,
            rateDismissCount = 0,
            daysSinceLastRate = null,
            daysSinceAnyPrompt = null,
            daysSinceFirstLaunch = 10,
            sessionCount = 5, // needs 8
            listeningTimeMinutes = 90,
            favoritesCount = 4
        )
        assertFalse("Should not prompt if fewer than 8 sessions", tooFewSessions)

        val lowEngagement = EngagementPolicy.shouldPromptRating(
            hasRatedApp = false,
            rateDismissCount = 0,
            daysSinceLastRate = null,
            daysSinceAnyPrompt = null,
            daysSinceFirstLaunch = 10,
            sessionCount = 10,
            listeningTimeMinutes = 20, // needs 60
            favoritesCount = 1 // needs 3
        )
        assertFalse("Should not prompt if listening < 60min and favorites < 3", lowEngagement)
    }

    @Test
    fun testRatingPromptedWhenCriteriaSatisfied() {
        val shouldPromptWithListening = EngagementPolicy.shouldPromptRating(
            hasRatedApp = false,
            rateDismissCount = 0,
            daysSinceLastRate = null,
            daysSinceAnyPrompt = null,
            daysSinceFirstLaunch = 8,
            sessionCount = 9,
            listeningTimeMinutes = 75,
            favoritesCount = 0
        )
        assertTrue("Should prompt rating when user listened >= 60 min and days/sessions met", shouldPromptWithListening)

        val shouldPromptWithFavorites = EngagementPolicy.shouldPromptRating(
            hasRatedApp = false,
            rateDismissCount = 0,
            daysSinceLastRate = 50,
            daysSinceAnyPrompt = 50,
            daysSinceFirstLaunch = 60,
            sessionCount = 10,
            listeningTimeMinutes = 15,
            favoritesCount = 3
        )
        assertTrue("Should prompt rating when user added >= 3 favorites and days/sessions met", shouldPromptWithFavorites)
    }

    @Test
    fun testShareNotPromptedIfAlreadyShared() {
        val shouldPrompt = EngagementPolicy.shouldPromptShare(
            hasSharedApp = true,
            shareDismissCount = 0,
            daysSinceLastShare = null,
            daysSinceAnyPrompt = null,
            daysSinceFirstLaunch = 20,
            sessionCount = 15,
            listeningTimeMinutes = 180,
            favoritesCount = 6
        )
        assertFalse("Should never prompt share if user already shared", shouldPrompt)
    }

    @Test
    fun testShareNotPromptedOnceDismissed() {
        val shouldPrompt = EngagementPolicy.shouldPromptShare(
            hasSharedApp = false,
            shareDismissCount = 1,
            daysSinceLastShare = 90,
            daysSinceAnyPrompt = 90,
            daysSinceFirstLaunch = 100,
            sessionCount = 30,
            listeningTimeMinutes = 300,
            favoritesCount = 10
        )
        assertFalse("Should never prompt share once user dismissed it", shouldPrompt)
    }

    @Test
    fun testShareRequiresHigherLoyalty() {
        val notEnoughDays = EngagementPolicy.shouldPromptShare(
            hasSharedApp = false,
            shareDismissCount = 0,
            daysSinceLastShare = null,
            daysSinceAnyPrompt = null,
            daysSinceFirstLaunch = 10, // needs 14
            sessionCount = 15,
            listeningTimeMinutes = 150,
            favoritesCount = 6
        )
        assertFalse("Should not prompt share with < 14 days installed", notEnoughDays)

        val notEnoughSessions = EngagementPolicy.shouldPromptShare(
            hasSharedApp = false,
            shareDismissCount = 0,
            daysSinceLastShare = null,
            daysSinceAnyPrompt = null,
            daysSinceFirstLaunch = 20,
            sessionCount = 8, // needs 12
            listeningTimeMinutes = 150,
            favoritesCount = 6
        )
        assertFalse("Should not prompt share with < 12 sessions", notEnoughSessions)

        val eligible = EngagementPolicy.shouldPromptShare(
            hasSharedApp = false,
            shareDismissCount = 0,
            daysSinceLastShare = null,
            daysSinceAnyPrompt = null,
            daysSinceFirstLaunch = 15,
            sessionCount = 14,
            listeningTimeMinutes = 130,
            favoritesCount = 2
        )
        assertTrue("Should prompt share for loyal user (>= 14 days, >= 12 sessions, >= 120 min)", eligible)
    }

    @Test
    fun testOptionalUpdateInSessionLimit() {
        val shouldPrompt = EngagementPolicy.shouldPromptOptionalUpdate(
            isUpdateAvailable = true,
            isForceUpdate = false,
            isPromptShownThisSession = true,
            targetVersionCode = 200063,
            lastDismissedVersionCode = 0,
            dismissCountForVersion = 0,
            daysSinceLastUpdate = null,
            daysSinceAnyPrompt = null
        )
        assertFalse("Should not prompt optional update if prompt was already shown this session", shouldPrompt)
    }

    @Test
    fun testOptionalUpdateDismissLimitForSameVersion() {
        val shouldPromptSameVersion = EngagementPolicy.shouldPromptOptionalUpdate(
            isUpdateAvailable = true,
            isForceUpdate = false,
            isPromptShownThisSession = false,
            targetVersionCode = 200063,
            lastDismissedVersionCode = 200063,
            dismissCountForVersion = 1,
            daysSinceLastUpdate = 30,
            daysSinceAnyPrompt = 30
        )
        assertFalse("Should not prompt optional update once dismissed for this version", shouldPromptSameVersion)

        val shouldPromptNewVersion = EngagementPolicy.shouldPromptOptionalUpdate(
            isUpdateAvailable = true,
            isForceUpdate = false,
            isPromptShownThisSession = false,
            targetVersionCode = 200064,
            lastDismissedVersionCode = 200063,
            dismissCountForVersion = 1,
            daysSinceLastUpdate = 30,
            daysSinceAnyPrompt = 30
        )
        assertTrue("Should prompt optional update for newly released version", shouldPromptNewVersion)
    }

    @Test
    fun testOptionalUpdateCooldowns() {
        val withinUpdateCooldown = EngagementPolicy.shouldPromptOptionalUpdate(
            isUpdateAvailable = true,
            isForceUpdate = false,
            isPromptShownThisSession = false,
            targetVersionCode = 200063,
            lastDismissedVersionCode = 0,
            dismissCountForVersion = 0,
            daysSinceLastUpdate = 10, // needs 14
            daysSinceAnyPrompt = 25
        )
        assertFalse("Should not prompt optional update within 14 days of last update prompt", withinUpdateCooldown)

        val withinGlobalCooldown = EngagementPolicy.shouldPromptOptionalUpdate(
            isUpdateAvailable = true,
            isForceUpdate = false,
            isPromptShownThisSession = false,
            targetVersionCode = 200063,
            lastDismissedVersionCode = 0,
            dismissCountForVersion = 0,
            daysSinceLastUpdate = null,
            daysSinceAnyPrompt = 10 // needs 21
        )
        assertFalse("Should not prompt optional update within 21 days of any other prompt", withinGlobalCooldown)
    }
}
