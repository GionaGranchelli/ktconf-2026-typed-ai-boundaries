package dev.giona.ktconf.reimbursement

import dev.giona.ktconf.governance.CountingModelProvider
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@SpringBootTest(properties = [
    "ktconf.reimbursement.governed-attribution-enabled=true",
    "ktconf.reimbursement.routing-enabled=true",
])
class ReimbursementConfiguredTopologyTest(
    @Autowired val controller: ReimbursementController,
    @Autowired @Qualifier("cloudProvider") val provider: CountingModelProvider,
    @Autowired val attempts: ReimbursementAttemptStore,
) {
    @Test
    fun `explicit cloud route records eligible and review attempts but never calls provider for missing receipt`() = runBlocking {
        val beforeCalls = provider.invocationCount()
        val before = attempts.all().size
        assertEquals("DENIED_MISSING_RECEIPT", controller.assess(ReimbursementRequest("KTCONF-001 Synthetic", 12000, false)).decision)
        assertEquals(beforeCalls, provider.invocationCount())
        assertEquals(before, attempts.all().size)
        assertEquals("ELIGIBLE", controller.assess(ReimbursementRequest("KTCONF-001 Synthetic", 12000, true)).decision)
        assertEquals("HUMAN_REVIEW", controller.assess(ReimbursementRequest("KTCONF-001 Synthetic", 75000, true)).decision)
        assertEquals(beforeCalls + 2, provider.invocationCount())
        val recorded = attempts.all().drop(before)
        assertEquals(2, recorded.size)
        recorded.forEach { assertNotNull(it.workflowRunId) }
    }
}
