package dev.giona.ktconf.reimbursement

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.get

@SpringBootTest
@AutoConfigureMockMvc
class ReimbursementDashboardAuditTest(@Autowired val mvc: MockMvc, @Autowired val mapper: ObjectMapper) {
    @Test
    fun `dashboard audit endpoint exposes real reimbursement policy decisions`() {
        mvc.post("/reimbursements") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"description":"Taxi","amountCents":1000,"receiptProvided":false}"""
        }.andExpect { status { isOk() } }
        mvc.get("/workflows").andExpect {
            status { isOk() }
            jsonPath("$[0].name") { value("reimbursement") }
        }
        val list = mvc.get("/workflows/reimbursement/runs").andExpect {
            status { isOk() }
            jsonPath("$.runs[0].status") { value("completed") }
        }.andReturn().response.contentAsString
        val id = mapper.readTree(list)["runs"][0]["workflowId"].asText()
        val detail = mvc.get("/workflows/reimbursement/runs/$id").andExpect {
            status { isOk() }
            jsonPath("$.status") { value("completed") }
        }.andReturn().response.contentAsString
        val steps = mapper.readTree(detail)["history"].map { it["stepName"]?.asText() }
        assertTrue("evaluate-policy" in steps)
        assertTrue("summarize-expense" !in steps)
        mvc.get("/workflows/reimbursement/runs/missing").andExpect { status { isNotFound() } }
        mvc.get("/workflows/missing/runs").andExpect { status { isNotFound() } }
        val audit = mvc.get("/audit").andExpect { status { isOk() } }.andReturn().response.contentAsString
        assertTrue(mapper.readTree(audit)["entries"].any {
            it["actor"].asText() == "application-reimbursement-policy" &&
                it["action"].asText() == "reimbursement.policy.DENIED_MISSING_RECEIPT" &&
                it["resourceId"].asText() == id
        })
    }
}
