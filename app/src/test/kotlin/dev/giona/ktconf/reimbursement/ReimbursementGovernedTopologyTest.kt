package dev.giona.ktconf.reimbursement

import dev.giona.ktconf.governance.CountingModelProvider
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@SpringBootTest(properties = ["ktconf.reimbursement.governed-attribution-enabled=true"])
class ReimbursementGovernedTopologyTest(
    @Autowired val controller: ReimbursementController,
    @Autowired @Qualifier("cloudProvider") val provider: CountingModelProvider,
    @Autowired val attempts: ReimbursementAttemptStore,
) {
    @Test
    fun `missing deployment topology fails closed before provider invocation`() = runBlocking {
        val beforeCalls = provider.invocationCount()
        val beforeAttempts = attempts.all().size
        val error = assertFailsWith<Exception> {
            controller.assess(ReimbursementRequest("KTCONF-001 Synthetic train", 12000, true))
        }
        assertTrue(generateSequence(error as Throwable?) { it.cause }.any {
            it.message?.contains("no configured trust zone") == true
        })
        assertEquals(beforeCalls, provider.invocationCount())
        assertEquals(beforeAttempts, attempts.all().size)
    }
}
