package dev.giona.ktconf.reimbursement

import dev.giona.ktconf.domain.InvoiceDocument
import dev.tramai.core.annotations.AiService
import dev.tramai.core.annotations.Operation
import dev.tramai.core.model.ClassifiedDocument

@AiService
interface ReimbursementAi {
    @Operation(
        model = "cloud-invoice-model",
        prompt = "Briefly summarize the submitted employee expense. Do not decide eligibility or payment; policy makes that decision.",
        timeoutMillis = 90_000,
    )
    suspend fun summarize(document: ClassifiedDocument<InvoiceDocument>): String
}
