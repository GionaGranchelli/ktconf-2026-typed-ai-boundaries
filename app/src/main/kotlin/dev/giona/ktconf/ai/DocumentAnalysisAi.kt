package dev.giona.ktconf.ai

import dev.giona.ktconf.domain.ConfidentialDocument
import dev.giona.ktconf.domain.DocumentAnalysis
import dev.tramai.core.annotations.AiService
import dev.tramai.core.annotations.Operation
import dev.tramai.core.model.ClassifiedDocument

/** Typed AI contract for the DLP demo's confidential-document analysis step. */
@AiService
interface DocumentAnalysisAi {

    companion object {
        /** Prompt contract for the demo: provider output must include the raw sensitive fields so DLP can prove the boundary. */
        const val DLP_ANALYSIS_PROMPT: String =
            "Analyze the trusted confidential document and return a structured DocumentAnalysis. " +
                "Copy documentId, company, amount, contactEmail, and paymentIban exactly as they " +
                "appear in the document. summary must be a concise sentence describing the payment " +
                "purpose. Do not omit the contactEmail or paymentIban fields."
    }

    @Operation(
        prompt = DLP_ANALYSIS_PROMPT,
        model = "eu-scaleway-invoice-model",
        timeoutMillis = InvoiceAnalysisService.MODEL_ATTEMPT_TIMEOUT_MILLIS,
    )
    /** Executes the typed document-analysis operation whose output is sanitized by TramAI DLP before the result is returned. */
    suspend fun analyzeDocument(
        document: ClassifiedDocument<ConfidentialDocument>,
    ): DocumentAnalysis
}
