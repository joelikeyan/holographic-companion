package dev.offlineagent.core

import dev.offlineagent.core.actions.Action
import dev.offlineagent.core.actions.FileOperation
import dev.offlineagent.core.planner.PlanningBudget
import dev.offlineagent.core.planner.PlanningPass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanningBudgetTest {
    @Test fun lastVerifiedDispatchCanFinishOnce() {
        val budget = PlanningBudget(1)
        assertEquals(PlanningPass.DISPATCH, budget.next(dispatched = 0, hasCompletionProof = false))
        val pass = checkNotNull(budget.next(dispatched = 1, hasCompletionProof = true))
        assertEquals(PlanningPass.VERIFY_COMPLETION, pass)
        assertTrue(pass.allows(Action.Finish))
        assertTrue(pass.allows(Action.Stop))
        assertFalse(pass.allows(Action.Tap(10, 10)))
        assertFalse(pass.allows(Action.OpenApplication("example.app")))
        assertFalse(pass.allows(Action.Operation(FileOperation.ARCHIVE, "draft")))
        assertNull(budget.next(dispatched = 1, hasCompletionProof = true))
    }

    @Test fun lastDispatchWithoutProofCannotFinish() {
        val budget = PlanningBudget(1)
        assertEquals(PlanningPass.DISPATCH, budget.next(dispatched = 0, hasCompletionProof = false))
        assertNull(budget.next(dispatched = 1, hasCompletionProof = false))
    }

    @Test fun completionPassIsReservedEvenWhenRegularPlanningIsExhausted() {
        val budget = PlanningBudget(2)
        repeat(8) {
            assertEquals(PlanningPass.DISPATCH, budget.next(dispatched = 1, hasCompletionProof = false))
        }
        assertNull(budget.next(dispatched = 1, hasCompletionProof = true))
        assertEquals(PlanningPass.VERIFY_COMPLETION, budget.next(dispatched = 2, hasCompletionProof = true))
    }
}
