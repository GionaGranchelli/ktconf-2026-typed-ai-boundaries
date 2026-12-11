package dev.giona.ktconf.reimbursement

import kotlin.test.Test
import kotlin.test.assertEquals

class ReimbursementPolicyTest {
    @Test fun `receipt and threshold determine policy outcome`() {
        assertEquals("DENIED_MISSING_RECEIPT", reimbursementDecision(500, false))
        assertEquals("ELIGIBLE", reimbursementDecision(50_000, true))
        assertEquals("HUMAN_REVIEW", reimbursementDecision(50_001, true))
    }
}
