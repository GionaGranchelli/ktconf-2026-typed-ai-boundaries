package dev.giona.ktconf.reimbursement

import dev.tramai.orchestration.InMemoryWorkflowCheckpointStore
import dev.tramai.server.AuditController
import dev.tramai.server.InMemoryAuditLogStore
import dev.tramai.server.WorkflowRunStore
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import

@Configuration
@Import(AuditController::class)
class ReimbursementAuditConfiguration {
    // shortcut: in-memory evidence is unbounded, use durable retention for sustained traffic.
    @Bean
    fun reimbursementCheckpointStore(): InMemoryWorkflowCheckpointStore = InMemoryWorkflowCheckpointStore()

    @Bean
    fun attemptObservationStore(): ReimbursementAttemptStore = ReimbursementAttemptStore()

    @Bean
    fun workflowTraceEventStore(): ReimbursementWorkflowTraceStore = ReimbursementWorkflowTraceStore()

    @Bean
    fun reimbursementWorkflowRunStore(): WorkflowRunStore = WorkflowRunStore()

    @Bean
    fun reimbursementAuditLogStore(): InMemoryAuditLogStore = InMemoryAuditLogStore(maxEntries = 50)
}
