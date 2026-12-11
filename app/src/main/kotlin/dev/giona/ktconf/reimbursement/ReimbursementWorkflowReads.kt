package dev.giona.ktconf.reimbursement

import dev.tramai.server.WorkflowRunDetail
import dev.tramai.server.WorkflowRunNotFoundException
import dev.tramai.server.WorkflowRunPage
import dev.tramai.server.WorkflowRunStore
import dev.tramai.server.WorkflowRunSummary
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

/** Read-only adapter for the dashboard's workflow inventory and run history. */
@RestController
class ReimbursementWorkflowReads(private val runs: WorkflowRunStore) {
    @GetMapping("/workflows")
    fun workflows(): List<Map<String, String>> = listOf(mapOf("name" to REIMBURSEMENT_WORKFLOW))

    @GetMapping("/workflows/{name}/runs")
    fun runs(
        @PathVariable name: String,
        @RequestParam(defaultValue = "0") offset: Int,
        @RequestParam(defaultValue = "50") limit: Int,
    ): WorkflowRunPage {
        requireWorkflow(name)
        if (offset < 0 || limit !in 1..200) throw ResponseStatusException(HttpStatus.BAD_REQUEST)
        return WorkflowRunPage(name, offset, limit, runs.list(name, 0, 1000).asReversed().drop(offset).take(limit).map {
            WorkflowRunSummary(it.workflowId, it.status.wireName, it.definitionVersion, it.currentStep)
        })
    }

    @GetMapping("/workflows/{name}/runs/{id}")
    fun run(@PathVariable name: String, @PathVariable id: String): WorkflowRunDetail {
        requireWorkflow(name)
        val record = try { runs.get(name, id) } catch (_: WorkflowRunNotFoundException) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
        return WorkflowRunDetail(record.workflowId, record.status.wireName, record.definitionVersion, record.currentStep, record.history, null, record.error)
    }

    private fun requireWorkflow(name: String) {
        if (name != REIMBURSEMENT_WORKFLOW) throw ResponseStatusException(HttpStatus.NOT_FOUND)
    }
}
