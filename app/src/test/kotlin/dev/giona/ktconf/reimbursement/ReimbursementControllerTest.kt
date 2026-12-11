package dev.giona.ktconf.reimbursement

import com.fasterxml.jackson.databind.ObjectMapper
import dev.giona.ktconf.domain.InvoiceDocument
import dev.tramai.orchestration.InMemoryWorkflowCheckpointStore
import dev.tramai.orchestration.WorkflowPersistence
import dev.tramai.orchestration.WorkflowStateCodec
import dev.tramai.orchestration.recoverGovernedRun
import dev.tramai.core.model.ClassifiedDocument
import dev.tramai.server.InMemoryAuditLogStore
import dev.tramai.server.WorkflowRunStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.springframework.web.server.ResponseStatusException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ReimbursementControllerTest {
    private var calls = 0
    private val ai = object : ReimbursementAi {
        override suspend fun summarize(document: ClassifiedDocument<InvoiceDocument>): String {
            calls++
            return "Expense summary"
        }
    }
    private val audit = InMemoryAuditLogStore()
    private val runs = WorkflowRunStore()
    private val checkpoints = InMemoryWorkflowCheckpointStore()
    private val mapper = ObjectMapper().findAndRegisterModules()
    private val controller = ReimbursementController(ai, audit, runs, checkpoints, mapper, true)

    @Test fun `missing receipt denies without invoking the model`() = runBlocking {
        val result = controller.assess(ReimbursementRequest("Taxi", 1000, false))
        assertEquals("DENIED_MISSING_RECEIPT", result.decision)
        assertNull(result.assessment)
        assertEquals(0, calls)
        val run = runs.list(REIMBURSEMENT_WORKFLOW, 0, 10).single()
        assertEquals("completed", run.status.wireName)
        assertEquals(false, run.history.any { it.stepName == "summarize-expense" })
        val retained = checkpoints.listCheckpoints().single()
        assertEquals(emptyList(), InMemoryWorkflowCheckpointStore().listCheckpoints())
        assertEquals(run.workflowId, retained.workflowId)
        val recovery = WorkflowPersistence(checkpoints, object : WorkflowStateCodec<ReimbursementState> {
            override fun encode(state: ReimbursementState): String = mapper.writeValueAsString(state)
            override fun decode(payload: String): ReimbursementState = mapper.readValue(payload, ReimbursementState::class.java)
        })
        assertEquals(REIMBURSEMENT_DEPLOYMENT, recovery.recoverGovernedRun(REIMBURSEMENT_WORKFLOW, run.workflowId)?.identity?.deployment)
        assertEquals("DENIED_MISSING_RECEIPT", controller.history().single().decision)
        assertEquals("reimbursement.policy.DENIED_MISSING_RECEIPT", audit.query().entries.single().action)
    }

    @Test fun `eligible and review requests invoke the model and retain policy decisions`() = runBlocking {
        assertEquals("ELIGIBLE", controller.assess(ReimbursementRequest("Train", 50_000, true)).decision)
        val review = controller.assess(ReimbursementRequest("Hotel", 50_001, true))
        assertEquals("HUMAN_REVIEW", review.decision)
        assertEquals("Expense summary", review.assessment)
        assertEquals(2, calls)
        assertEquals(true, runs.list(REIMBURSEMENT_WORKFLOW, 0, 10).all { run -> run.history.any { it.stepName in setOf("summarize-expense", "summarize-expense-review") } })
        val entries = audit.query().entries
        assertEquals(2, entries.count { it.action == "reimbursement.ai.summary.completed" })
        assertEquals(entries[0].resourceId, entries[1].resourceId)
        assertEquals(entries[2].resourceId, entries[3].resourceId)
        assertEquals(listOf("HUMAN_REVIEW", "ELIGIBLE"), controller.history().map { it.decision })
    }

    @Test fun `dashboard log retains the most recent fifty decisions`() = runBlocking {
        val dashboardAudit = ReimbursementAuditConfiguration().reimbursementAuditLogStore()
        val dashboardController = ReimbursementController(ai, dashboardAudit, WorkflowRunStore(), InMemoryWorkflowCheckpointStore(), mapper)
        repeat(51) { dashboardController.assess(ReimbursementRequest("Taxi", 1000, false)) }
        assertEquals(50L, dashboardAudit.query().totalCount)
    }

    @Test fun `provider failure is recorded as a failed run without a success event`() = runBlocking {
        val failingAi = object : ReimbursementAi {
            override suspend fun summarize(document: ClassifiedDocument<InvoiceDocument>): String = error("provider failure")
        }
        val failedRuns = WorkflowRunStore()
        val failedAudit = InMemoryAuditLogStore()
        val failingController = ReimbursementController(failingAi, failedAudit, failedRuns, InMemoryWorkflowCheckpointStore(), mapper)
        assertFailsWith<Exception> { failingController.assess(ReimbursementRequest("Hotel", 1000, true)) }
        val run = failedRuns.list(REIMBURSEMENT_WORKFLOW, 0, 10).single()
        assertEquals("failed", run.status.wireName)
        assertEquals("Workflow execution failed", run.error)
        assertEquals(false, failedAudit.query().entries.any { it.action == "reimbursement.ai.summary.completed" })
    }

    @Test fun `cancellation propagates and marks the run cancelled`() = runBlocking {
        val cancelledAi = object : ReimbursementAi {
            override suspend fun summarize(document: ClassifiedDocument<InvoiceDocument>): String = throw CancellationException("cancelled")
        }
        val cancelledRuns = WorkflowRunStore()
        val cancelledController = ReimbursementController(cancelledAi, InMemoryAuditLogStore(), cancelledRuns, InMemoryWorkflowCheckpointStore(), mapper)
        assertFailsWith<CancellationException> { cancelledController.assess(ReimbursementRequest("Hotel", 1000, true)) }
        assertEquals("cancelled", cancelledRuns.list(REIMBURSEMENT_WORKFLOW, 0, 10).single().status.wireName)
    }

    @Test fun `invalid input is rejected without history or model calls`() = runBlocking {
        assertFailsWith<ResponseStatusException> { controller.assess(ReimbursementRequest("", 0, true)) }
        assertEquals(0, calls)
        assertEquals(emptyList(), controller.history())
    }
}
