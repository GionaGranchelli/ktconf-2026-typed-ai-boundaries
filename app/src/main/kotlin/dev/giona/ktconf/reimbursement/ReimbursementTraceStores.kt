package dev.giona.ktconf.reimbursement

import dev.tramai.core.observation.attempt.AttemptAppendOutcome
import dev.tramai.core.observation.attempt.AttemptHistory
import dev.tramai.core.observation.attempt.InMemoryAttemptObservationStore
import dev.tramai.core.observation.attempt.ModelAttemptObservation
import dev.tramai.core.observation.attempt.StepAttributedAttemptObservationStore
import dev.tramai.core.observation.workflow.WorkflowTraceEvent
import dev.tramai.core.observation.workflow.WorkflowTraceEventStore
import java.util.Collections

/** Process-local demo evidence; data is lost on restart and has no retention limit. */
class ReimbursementAttemptStore : StepAttributedAttemptObservationStore {
    private val attempts = InMemoryAttemptObservationStore()
    private val stepIds = mutableMapOf<Pair<String, Int>, String>()

    override fun append(observation: ModelAttemptObservation): AttemptAppendOutcome =
        appendAttributed(observation, null)

    override fun appendAttributed(observation: ModelAttemptObservation, stepExecutionId: String?): AttemptAppendOutcome =
        synchronized(stepIds) {
            val result = attempts.append(observation)
            if (result == AttemptAppendOutcome.RECORDED && !stepExecutionId.isNullOrBlank()) {
                stepIds[observation.invocationId to observation.attempt] = stepExecutionId
            }
            result
        }

    override fun findStepExecutionId(invocationId: String, attempt: Int): String? =
        synchronized(stepIds) { stepIds[invocationId to attempt] }

    override fun findByWorkflowRun(workflowRunId: String): AttemptHistory = attempts.findByWorkflowRun(workflowRunId)
    override fun findByInvocation(invocationId: String): AttemptHistory = attempts.findByInvocation(invocationId)
    fun all(): List<ModelAttemptObservation> = attempts.all()
}

/** Process-local demo evidence; data is lost on restart and has no retention limit. */
class ReimbursementWorkflowTraceStore : WorkflowTraceEventStore {
    private val events = linkedMapOf<String, WorkflowTraceEvent>()

    override fun append(event: WorkflowTraceEvent) {
        val snapshot = event.copy(metadata = Collections.unmodifiableMap(event.metadata.toMap()))
        synchronized(events) {
            val existing = events[snapshot.eventId]
            check(existing == null || existing == snapshot) { "Conflicting workflow trace event ID: ${snapshot.eventId}" }
            if (existing == null) events[snapshot.eventId] = snapshot
        }
    }

    override fun findByWorkflowRun(workflowRunId: String): List<WorkflowTraceEvent> =
        synchronized(events) { events.values.filter { it.workflowRunId == workflowRunId } }
}
