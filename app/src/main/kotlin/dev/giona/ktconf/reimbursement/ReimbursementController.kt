package dev.giona.ktconf.reimbursement

import com.fasterxml.jackson.databind.ObjectMapper
import dev.giona.ktconf.domain.InvoiceDocument
import dev.tramai.core.identity.ConfigurationId
import dev.tramai.core.identity.ConfigurationVersion
import dev.tramai.core.identity.DeploymentId
import dev.tramai.core.identity.EnvironmentId
import dev.tramai.core.identity.WorkloadConfigurationIdentity
import dev.tramai.core.identity.WorkloadDeploymentIdentity
import dev.tramai.core.identity.WorkloadId
import dev.tramai.core.model.ClassifiedDocument
import dev.tramai.core.observation.event.RuntimeEvents
import dev.tramai.core.observation.workflow.WorkflowTraceEventStore
import dev.tramai.orchestration.WorkflowTraceRecordingObserver
import dev.tramai.security.audit.AuditEngine
import dev.tramai.security.audit.AuditEmission
import dev.tramai.security.audit.AuditStore
import dev.tramai.core.policy.ClassificationSource
import dev.tramai.core.policy.DataClassification
import dev.tramai.orchestration.GovernedRun
import dev.tramai.orchestration.InMemoryWorkflowCheckpointStore
import dev.tramai.orchestration.ReplayPolicy
import dev.tramai.orchestration.WorkflowPersistence
import dev.tramai.orchestration.WorkflowStateCodec
import dev.tramai.orchestration.WorkflowContext
import dev.tramai.orchestration.WorkflowObserver
import dev.tramai.orchestration.workflow
import dev.tramai.server.AuditRecord
import dev.tramai.server.InMemoryAuditLogStore
import dev.tramai.server.WorkflowRunStore
import dev.tramai.server.WorkflowRunStatus
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedDeque

/** Application-owned policy; the model cannot authorize a reimbursement. */
internal fun reimbursementDecision(amountCents: Long, receiptProvided: Boolean): String = when {
    !receiptProvided -> "DENIED_MISSING_RECEIPT"
    amountCents > 50_000 -> "HUMAN_REVIEW"
    else -> "ELIGIBLE"
}

data class ReimbursementRequest(val description: String, val amountCents: Long, val receiptProvided: Boolean)
data class ReimbursementResult(val decision: String, val assessment: String?)
data class ReimbursementEvent(val time: Instant, val decision: String, val amountCents: Long)
data class ReimbursementState(val request: ReimbursementRequest, val decision: String? = null, val assessment: String? = null)

internal const val REIMBURSEMENT_WORKFLOW = "reimbursement"
internal val REIMBURSEMENT_DEPLOYMENT = WorkloadDeploymentIdentity(
    workloadId = WorkloadId("ktconf-reimbursement"),
    environmentId = EnvironmentId("demo"),
    deploymentId = DeploymentId("local"),
    configuration = WorkloadConfigurationIdentity(ConfigurationId("reimbursement-policy"), ConfigurationVersion("1")),
)

@RestController
@RequestMapping("/reimbursements")
class ReimbursementController(
    private val ai: ReimbursementAi,
    private val audit: InMemoryAuditLogStore,
    private val runs: WorkflowRunStore,
    checkpoints: InMemoryWorkflowCheckpointStore,
    mapper: ObjectMapper,
    @param:Value("\${ktconf.reimbursement.governed-attribution-enabled:false}")
    private val governedAttributionEnabled: Boolean = false,
    private val workflowTraceStore: WorkflowTraceEventStore? = null,
    private val governanceAuditStore: AuditStore? = null,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val events = ConcurrentLinkedDeque<ReimbursementEvent>()
    private val observer: WorkflowObserver = workflowTraceStore?.let {
        WorkflowTraceRecordingObserver(it, delegate = ReimbursementWorkflowObserver(runs))
    } ?: ReimbursementWorkflowObserver(runs)
    private val persistence = WorkflowPersistence(
        checkpointStore = checkpoints,
        stateCodec = object : WorkflowStateCodec<ReimbursementState> {
            override fun encode(state: ReimbursementState): String = mapper.writeValueAsString(state)
            override fun decode(payload: String): ReimbursementState = mapper.readValue(payload, ReimbursementState::class.java)
        },
        deleteCheckpointOnCompletion = false,
    )
    private val workflow = workflow<ReimbursementState>(name = REIMBURSEMENT_WORKFLOW, definitionVersion = "1") {
        localStep("evaluate-policy") { state, context ->
            val decision = reimbursementDecision(state.request.amountCents, state.request.receiptProvided)
            val now = Instant.now()
            recordAudit(now, context.workflowId, "application-reimbursement-policy", "reimbursement.policy.$decision", decision)
            if (governedAttributionEnabled && governanceAuditStore != null) {
                AuditEngine(governanceAuditStore).emit(
                    AuditEmission(
                        auditStreamId = context.workflowId,
                        workflowRunId = context.workflowId,
                        correlationId = context.workflowId,
                        actor = "application-reimbursement-policy",
                        enforcementPoint = "APPLICATION_REIMBURSEMENT_POLICY",
                        decision = if (decision == "DENIED_MISSING_RECEIPT") "DENY" else "ALLOW",
                        policyVersion = "1",
                        workflowDigest = null,
                        reasonCode = decision.lowercase(),
                        metadata = mapOf(
                            "identity.workloadId" to "ktconf-reimbursement",
                            "identity.configurationId" to "reimbursement-policy",
                            "identity.configurationVersion" to "1",
                            "identity.environmentId" to "demo",
                            "identity.deploymentId" to "local",
                        ),
                    ),
                )
            }
            events.addFirst(ReimbursementEvent(now, decision, state.request.amountCents))
            while (events.size > 100) events.pollLast()
            log.info("Reimbursement policy decision: decision={}, amountCents={}, receiptProvided={}", decision, state.request.amountCents, state.request.receiptProvided)
            state.copy(decision = decision)
        }
        branchStep("route-policy", select = { state ->
            state.decision ?: error("Policy decision is missing")
        }) {
            branch("DENIED_MISSING_RECEIPT") { }
            branch("ELIGIBLE") {
                aiStep(
                    name = "summarize-expense",
                    replayPolicy = ReplayPolicy.NON_REPLAYABLE,
                    input = { state, _ -> state },
                    invoke = { state, context ->
                        val request = state.request
                        val document = InvoiceDocument("reimbursement", "Employee expense", request.amountCents, "EUR", request.description)
                        val classified = ClassifiedDocument(payload = document, classification = DataClassification.PUBLIC, source = ClassificationSource.DECLARED)
                        val assessment = ai.summarize(classified)
                        recordAudit(Instant.now(), context.workflowId, "application-reimbursement-ai", "reimbursement.ai.summary.completed", "SUCCEEDED")
                        assessment
                    },
                    merge = { state, assessment, _ -> state.copy(assessment = assessment) },
                )
            }
            branch("HUMAN_REVIEW") {
                aiStep(
                    name = "summarize-expense-review",
                    replayPolicy = ReplayPolicy.NON_REPLAYABLE,
                    input = { state, _ -> state },
                    invoke = { state, context ->
                        val request = state.request
                        val document = InvoiceDocument("reimbursement", "Employee expense", request.amountCents, "EUR", request.description)
                        val classified = ClassifiedDocument(payload = document, classification = DataClassification.PUBLIC, source = ClassificationSource.DECLARED)
                        val assessment = ai.summarize(classified)
                        recordAudit(Instant.now(), context.workflowId, "application-reimbursement-ai", "reimbursement.ai.summary.completed", "SUCCEEDED")
                        assessment
                    },
                    merge = { state, assessment, _ -> state.copy(assessment = assessment) },
                )
            }
        }
    }.build { state -> ReimbursementResult(requireNotNull(state.decision), state.assessment) }

    @GetMapping
    fun history(): List<ReimbursementEvent> = events.toList()

    @PostMapping
    suspend fun assess(@RequestBody request: ReimbursementRequest): ReimbursementResult {
        if (request.description.isBlank() || request.amountCents <= 0) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Description and positive amount are required")
        }
        val governedRun = GovernedRun.start(REIMBURSEMENT_DEPLOYMENT)
        val id = governedRun.context.workflowId
        runs.getOrCreate(REIMBURSEMENT_WORKFLOW, id, "1", null)
        return try {
            val result = if (governedAttributionEnabled) {
                workflow.run(ReimbursementState(request), governedRun, observer, persistence)
            } else {
                workflow.run(ReimbursementState(request), governedRun.context, observer, persistence)
            }
            runs.complete(REIMBURSEMENT_WORKFLOW, id, null)
            result
        } catch (error: CancellationException) {
            runs.cancel(REIMBURSEMENT_WORKFLOW, id)
            throw error
        } catch (error: Exception) {
            runs.fail(REIMBURSEMENT_WORKFLOW, id, error)
            throw error
        }
    }

    private fun recordAudit(time: Instant, id: String, actor: String, action: String, status: String) {
        audit.recordAudit(AuditRecord(time, actor, action, "reimbursement", id, status, emptyMap()))
    }
}

private class ReimbursementWorkflowObserver(private val runs: WorkflowRunStore) : WorkflowObserver {
    override fun onWorkflowStarted(workflowName: String, context: WorkflowContext) {
        runs.event(workflowName, context.workflowId, RuntimeEvents.WORKFLOW_STARTED.name, status = WorkflowRunStatus.RUNNING)
    }
    override fun onStepStarted(workflowName: String, stepName: String, context: WorkflowContext) {
        runs.event(workflowName, context.workflowId, RuntimeEvents.STEP_STARTED.name, stepName, WorkflowRunStatus.RUNNING)
    }
    override fun onStepCompleted(workflowName: String, stepName: String, context: WorkflowContext) {
        runs.event(workflowName, context.workflowId, RuntimeEvents.STEP_COMPLETED.name, stepName, WorkflowRunStatus.RUNNING)
    }
    override fun onStepFailed(workflowName: String, stepName: String, error: Throwable, context: WorkflowContext) {
        runs.event(workflowName, context.workflowId, RuntimeEvents.STEP_FAILED.name, stepName)
    }
    override fun onWorkflowCompleted(workflowName: String, context: WorkflowContext) {
        runs.event(workflowName, context.workflowId, RuntimeEvents.WORKFLOW_COMPLETED.name)
    }
    override fun onWorkflowFailed(workflowName: String, error: Throwable, context: WorkflowContext) {
        runs.event(workflowName, context.workflowId, RuntimeEvents.WORKFLOW_FAILED.name)
    }
}
