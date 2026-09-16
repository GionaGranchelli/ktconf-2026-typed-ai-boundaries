package dev.giona.ktconf.observability

import dev.tramai.core.policy.ClassificationSource
import dev.tramai.core.policy.DataClassification
import dev.tramai.core.security.DlpContentType
import dev.tramai.core.security.DlpContext
import dev.tramai.core.security.DlpRedaction
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.UUID
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext
import org.springframework.stereotype.Component

/**
 * Request-scoped bridge between TramAI's DLP callback and this demo's HTTP/UI layer.
 *
 * TramAI invokes the configured [dev.tramai.core.security.DlpRedactionAuditEmitter]
 * from inside engine execution, not from controller code. The demo still needs
 * to associate those redaction events with the current HTTP request so it can
 * later read the real [dev.tramai.security.audit.AuditStore] stream and return
 * the matching evidence to the frontend.
 *
 * This store does NOT replace TramAI audit persistence. It only captures the
 * safe runtime metadata emitted during one request so the application can learn
 * the correlation ID/provider/model that the engine used.
 */
@Component
class DlpRedactionEvidenceStore {
    private val sequence = AtomicLong(0)
    private val captures = ConcurrentHashMap<String, CopyOnWriteArrayList<DlpRedactionRecord>>()
    private val currentCaptureId = ThreadLocal<String?>()

    /**
     * Records the safe redaction metadata emitted by the DLP callback when the
     * current coroutine is inside an active [capture] scope.
     */
    fun record(
        context: DlpContext,
        redactions: List<DlpRedaction>,
    ) {
        val captureId = currentCaptureId.get() ?: return
        val bucket = captures.computeIfAbsent(captureId) { CopyOnWriteArrayList() }
        redactions.forEach { redaction ->
            bucket += DlpRedactionRecord(
                sequence = sequence.incrementAndGet(),
                recordedAt = Instant.now(),
                context = context,
                ruleId = redaction.ruleId,
                replacementCount = redaction.replacementCount,
            )
        }
    }

    /**
     * Executes [block] inside a request-scoped capture context and returns both
     * the block result and the DLP summary emitted during that execution.
     */
    suspend fun <T> capture(
        block: suspend () -> T,
    ): CapturedDlpExecution<T> {
        val captureId = UUID.randomUUID().toString()
        return try {
            val value = withContext(currentCaptureId.asContextElement(captureId)) { block() }
            val matching = captures.remove(captureId).orEmpty()
            CapturedDlpExecution(value = value, summary = summarize(matching))
        } finally {
            captures.remove(captureId)
        }
    }

    /** Reduces the captured runtime callback rows to one request-level DLP summary. */
    private fun summarize(
        records: List<DlpRedactionRecord>,
    ): DlpRedactionSummary {
        val matching = records
            .filter { it.context.contentType == DlpContentType.MODEL_OUTPUT }
            .sortedBy { it.sequence }
        require(matching.isNotEmpty()) {
            "No captured DLP redaction evidence was recorded"
        }

        val first = matching.first()
        val grouped = matching
            .groupBy { it.ruleId }
            .toSortedMap()
            .map { (ruleId, entries) ->
                DlpAppliedRule(
                    ruleId = ruleId,
                    replacementCount = entries.sumOf { it.replacementCount },
                )
            }

        return DlpRedactionSummary(
            correlationId = first.context.correlationId,
            operationInterface = first.context.operationInterface,
            operationMethod = first.context.operationMethod,
            providerId = first.context.providerId,
            modelName = first.context.modelName,
            contentType = first.context.contentType,
            dataClassification = first.context.dataClassification,
            classificationSource = first.context.classificationSource,
            replacementCount = grouped.sumOf { it.replacementCount },
            appliedRules = grouped,
        )
    }
}

data class CapturedDlpExecution<T>(
    val value: T,
    val summary: DlpRedactionSummary,
)

data class DlpRedactionRecord(
    val sequence: Long,
    val recordedAt: Instant,
    val context: DlpContext,
    val ruleId: String,
    val replacementCount: Int,
)

data class DlpRedactionSummary(
    val correlationId: String,
    val operationInterface: String,
    val operationMethod: String,
    val providerId: String?,
    val modelName: String?,
    val contentType: DlpContentType,
    val dataClassification: DataClassification?,
    val classificationSource: ClassificationSource?,
    val replacementCount: Int,
    val appliedRules: List<DlpAppliedRule>,
)

data class DlpAppliedRule(
    val ruleId: String,
    val replacementCount: Int,
)
