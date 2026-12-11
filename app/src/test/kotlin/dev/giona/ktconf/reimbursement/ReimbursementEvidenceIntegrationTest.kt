package dev.giona.ktconf.reimbursement

import com.fasterxml.jackson.databind.ObjectMapper
import dev.tramai.orchestration.InMemoryWorkflowCheckpointStore
import dev.tramai.server.InMemoryAuditLogStore
import dev.tramai.server.WorkflowRunStore
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
class ReimbursementEvidenceIntegrationTest(
    @Autowired val mvc: MockMvc,
    @Autowired val mapper: ObjectMapper,
    @Autowired val runs: WorkflowRunStore,
    @Autowired val checkpoints: InMemoryWorkflowCheckpointStore,
    @Autowired val attempts: ReimbursementAttemptStore,
    @Autowired val audit: InMemoryAuditLogStore,
) {
    @Test
    fun `real runtime records attempts without inventing run correlation until topology is configured`() = runBlocking {
        val existingRuns = runs.list(REIMBURSEMENT_WORKFLOW, 0, 1000).map { it.workflowId }.toSet()
        val existingAttempts = attempts.all().map { it.invocationId }.toSet()
        val pending = mvc.post("/reimbursements") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"description":"KTCONF-001 Synthetic train","amountCents":12000,"receiptProvided":true}"""
        }.andReturn()
        val response = if (pending.request.isAsyncStarted) mvc.perform(asyncDispatch(pending)).andReturn().response else pending.response
        assertEquals(200, response.status)
        assertEquals("ELIGIBLE", mapper.readTree(response.contentAsString)["decision"].asText())
        val run = runs.list(REIMBURSEMENT_WORKFLOW, 0, 1000).single { it.workflowId !in existingRuns }
        val checkpoint = checkpoints.listCheckpoints().single { it.workflowId == run.workflowId }
        assertEquals(REIMBURSEMENT_WORKFLOW, checkpoint.workflowName)
        assertEquals("KTCONF-001 Synthetic train", mapper.readValue(checkpoint.statePayload, ReimbursementState::class.java).request.description)
        val exposedDetail = mvc.get("/workflows/reimbursement/runs/${run.workflowId}")
            .andExpect { status { isOk() } }.andReturn().response.contentAsString
        assertFalse(exposedDetail.contains("Synthetic train"))
        val recorded = attempts.all().filter { it.invocationId !in existingAttempts }
        assertTrue(recorded.any { it.providerId == "cloud-provider" })
        assertTrue(recorded.all { it.workflowRunId == null })
        assertFalse(recorded.toString().contains("KTCONF-001 Synthetic train"))
        assertTrue(audit.query().entries.any { it.resourceId == run.workflowId && it.action == "reimbursement.policy.ELIGIBLE" })
    }
}
