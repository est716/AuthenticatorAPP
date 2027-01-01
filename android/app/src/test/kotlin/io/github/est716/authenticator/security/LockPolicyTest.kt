package io.github.est716.authenticator.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockPolicyTest {
    @Test
    fun transitionsBetweenActivitiesDoNotLock() {
        val policy = LockPolicy()
        assertFalse(policy.started("main", 0, 0))
        assertFalse(policy.started("entry", 1, 0))
        assertFalse(policy.stopped("main", 2))
        assertFalse(policy.expired(3, 0))
        assertFalse(policy.started("main", 4, 0))
        assertFalse(policy.stopped("entry", 5))
        assertTrue(policy.stopped("main", 6))
        assertTrue(policy.expired(6, 0))
    }

    @Test
    fun resumeChecksElapsedTimeEvenIfHandlerDidNotRun() {
        assertEquals(setOf(0, 15, 30, 60, 300), LockPolicy.delays)
        for (delay in LockPolicy.delays) {
            val policy = LockPolicy()
            policy.started("main", 0, delay)
            policy.stopped("main", 100)
            val deadline = 100L + delay * 1000
            if (delay > 0) assertFalse(policy.expired(deadline - 1, delay))
            assertTrue(policy.expired(deadline, delay))
            assertTrue(policy.started("main", deadline + 1, delay))
            assertFalse(policy.expired(deadline + 2, delay))
        }
    }

    @Test
    fun returningBeforeDeadlineClearsPreviousTimer() {
        val policy = LockPolicy()
        policy.started("main", 1, 15)
        policy.stopped("main", 2)
        assertFalse(policy.started("main", 15001, 15))
        assertFalse(policy.expired(15002, 15))
        policy.stopped("main", 20000)
        assertFalse(policy.expired(34999, 15))
    }
}
