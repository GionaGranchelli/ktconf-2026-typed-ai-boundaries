package dev.giona.ktconf.reimbursement

import com.fasterxml.jackson.databind.ObjectMapper
import dev.tramai.core.observation.attempt.AttemptHistory
import dev.tramai.orchestration.WorkflowCheckpointCatalog
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.security.KeyPairGenerator
import java.security.Signature
import java.time.Instant
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@SpringBootTest(properties = [
    "ktconf.reimbursement.governed-attribution-enabled=true",
    "ktconf.reimbursement.routing-enabled=true",
    "tramai.sovereign.ops.rest-control-plane-enabled=true",
    "tramai.sovereign.ops.resume-enabled=true",
    "tramai.sovereign.ops.mutations-enabled=true",
    "tramai.sovereign.ops.security.enabled=true",
])
@AutoConfigureMockMvc
class ReimbursementDashboardIntegrationTest(
    @Autowired private val controller: ReimbursementController,
    @Autowired private val attempts: ReimbursementAttemptStore,
    @Autowired private val checkpoints: WorkflowCheckpointCatalog,
    @Autowired private val mvc: MockMvc,
    @Autowired private val mapper: ObjectMapper,
) {
    companion object {
        private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        @JvmStatic
        @DynamicPropertySource
        fun key(registry: DynamicPropertyRegistry) {
            registry.add("tramai.sovereign.ops.security.public-key") { Base64.getEncoder().encodeToString(keys.public.encoded) }
        }
    }

    private fun token(): String {
        fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val now = Instant.now().epochSecond
        val header = encode("""{"alg":"RS256","typ":"JWT"}""".toByteArray())
        val payload = encode(mapper.writeValueAsBytes(mapOf(
            "iss" to "https://ktconf-idp.local/", "sub" to "ktconf-operator", "aud" to listOf("ktconf-dashboard"),
            "iat" to now, "exp" to now + 3600, "roles" to listOf("governance-reader"),
        )))
        val input = "$header.$payload".toByteArray()
        val signature = Signature.getInstance("SHA256withRSA").apply { initSign(keys.private); update(input) }.sign()
        return "$header.$payload.${encode(signature)}"
    }

    @Test
    fun `dashboard uses the same scoped runs and never returns expense text`() = runBlocking {
        val runIds = mutableListOf<String>()
        suspend fun submit(receipt: Boolean, cents: Long): String {
            val before = checkpoints.listCheckpoints().map { it.workflowId }.toSet()
            val result = controller.assess(ReimbursementRequest("KTCONF-001 private-expense-text", cents, receipt))
            val runId = (checkpoints.listCheckpoints().map { it.workflowId }.toSet() - before).single()
            runIds.add(runId)
            return result.decision
        }
        assertEquals("DENIED_MISSING_RECEIPT", submit(false, 12000))
        assertEquals("ELIGIBLE", submit(true, 12000))
        assertEquals("HUMAN_REVIEW", submit(true, 75000))
        assertTrue((attempts.findByWorkflowRun(runIds[0]) as AttemptHistory.Available).attempts.isEmpty())
        for (runId in runIds.drop(1)) {
            val recorded = (attempts.findByWorkflowRun(runId) as AttemptHistory.Available).attempts
            assertEquals(1, recorded.size)
            assertEquals(runId, recorded.single().workflowRunId)
        }
        mvc.perform(get("/tramai/sovereign/runs")).andExpect(status().isUnauthorized)
        val auth = "Bearer ${token()}"
        val listing = mvc.perform(get("/tramai/sovereign/runs").header("Authorization", auth))
            .andExpect(status().isOk).andReturn().response.contentAsString
        runIds.forEach { assertTrue(listing.contains(it)) }
        val scope = "?workloadId=ktconf-reimbursement&environmentId=demo&deploymentId=local" +
            "&configurationId=reimbursement-policy&configurationVersion=1"
        for ((index, runId) in runIds.withIndex()) {
            val content = mvc.perform(get("/tramai/sovereign/governance/runs/$runId/spans$scope")
                .header("Authorization", auth)).andExpect(status().isOk).andReturn().response.contentAsString
            assertTrue(content.contains(listOf("DENIED_MISSING_RECEIPT", "ELIGIBLE", "HUMAN_REVIEW")[index]))
            assertFalse(content.contains("private-expense-text"))
            val graph = mapper.readTree(content)
            val spans = graph["spans"].toList()
            val edges = graph["edges"].toList()
            val policy = spans.single { it["name"].asText() == "evaluate-policy" }
            assertTrue(edges.any { it["fromSpanId"].asText() == policy["spanId"].asText() && it["kind"].asText() == "PREDECESSOR" })
            if (index > 0) {
                val step = spans.single { it["name"].asText() == if (index == 1) "summarize-expense" else "summarize-expense-review" }
                val invocation = spans.single { it["kind"].asText() == "LLM_INVOCATION" }
                assertEquals(step["spanId"].asText(), invocation["parentSpanId"].asText())
                assertTrue(edges.any { it["fromSpanId"].asText() == step["spanId"].asText() && it["toSpanId"].asText() == invocation["spanId"].asText() })
            } else {
                assertTrue(spans.none { it["kind"].asText() == "LLM_INVOCATION" })
            }
        }
    }
}
