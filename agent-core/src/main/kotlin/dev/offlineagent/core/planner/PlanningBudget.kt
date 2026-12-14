package dev.offlineagent.core.planner

import dev.offlineagent.core.actions.Action

enum class PlanningPass {
    DISPATCH, VERIFY_COMPLETION;

    fun allows(action: Action): Boolean =
        this == DISPATCH || action == Action.Finish || action == Action.Stop
}

class PlanningBudget(private val maximumActions: Int) {
    // Bound replanning after malformed outputs or unstable screens.
    private val maximumPlans = minOf(maximumActions * 4, 1_000)
    private var plans = 0
    private var completionPassUsed = false

    fun next(dispatched: Int, hasCompletionProof: Boolean): PlanningPass? {
        if (dispatched >= maximumActions) {
            if (!hasCompletionProof || completionPassUsed) return null
            completionPassUsed = true
            return PlanningPass.VERIFY_COMPLETION
        }
        if (plans >= maximumPlans) return null
        plans++
        return PlanningPass.DISPATCH
    }
}
