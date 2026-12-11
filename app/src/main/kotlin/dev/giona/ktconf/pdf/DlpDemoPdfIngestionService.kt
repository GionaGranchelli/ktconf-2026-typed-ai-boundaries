package dev.giona.ktconf.pdf

import dev.giona.ktconf.domain.ConfidentialDocument
import dev.tramai.core.policy.DataClassification
import java.io.IOException
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile

/** Parsed result for the DLP demo: trusted metadata plus extracted document fields. */
data class DlpTrustedDocument(
    val document: ConfidentialDocument,
    val metadata: TrustedPdfMetadata,
)

/**
 * Local-only ingestion for the synthetic DLP PDF fixture.
 *
 * This service validates the trusted metadata contract first, then extracts
 * the document fields locally. It deliberately performs no AI classification
 * and no application-side redaction.
 */
@Service
class DlpDemoPdfIngestionService(
    private val trustedPdfIngestionService: TrustedPdfIngestionService,
) {

    /** Validates the trusted PDF contract and extracts the synthetic document fields. */
    fun readTrustedDocument(file: MultipartFile): DlpTrustedDocument {
        val trusted = trustedPdfIngestionService.readTrustedMetadata(file)
        if (trusted.metadata.classification != DataClassification.CONFIDENTIAL) {
            throw InvalidTrustedPdfException("DLP demo requires trusted CONFIDENTIAL classification")
        }
        if (trusted.metadata.residency != DataResidency.EU_ONLY) {
            throw InvalidTrustedPdfException("DLP demo requires trusted EU_ONLY residency")
        }

        try {
            Loader.loadPDF(trusted.bytes).use { document ->
                val text = PDFTextStripper().getText(document)
                return DlpTrustedDocument(
                    document = parseDocument(text),
                    metadata = trusted.metadata,
                )
            }
        } catch (error: IOException) {
            throw InvalidTrustedPdfException("Malformed or unsupported PDF", error)
        }
    }

    /** Parses the synthetic PDF text into the exact confidential document shape used by the demo. */
    private fun parseDocument(text: String): ConfidentialDocument {
        val lines = text.lineSequence()
            .map(String::trim)
            .toList()

        /** Reads a single-line `Prefix: value` field from the extracted PDF text. */
        fun lineValue(prefix: String): String = lines.firstOrNull { it.startsWith(prefix) }
            ?.substringAfter(prefix)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw InvalidTrustedPdfException("DLP document field is missing: $prefix")

        /** Reads the first non-blank line after a block heading such as `Contact:`. */
        fun blockValue(heading: String): String {
            val start = lines.indexOfFirst { it == heading }
            if (start == -1) {
                throw InvalidTrustedPdfException("DLP document field is missing: $heading")
            }
            return lines.drop(start + 1)
                .firstOrNull { it.isNotBlank() }
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: throw InvalidTrustedPdfException("DLP document field is missing: $heading")
        }

        val document = ConfidentialDocument(
            documentId = lineValue("DOCUMENT ID:"),
            company = lineValue("Company:"),
            amount = lineValue("Amount:"),
            purpose = lineValue("Purpose:"),
            paymentIban = blockValue("Payment IBAN:"),
            contactEmail = blockValue("Contact:"),
            notes = blockValue("Notes:"),
        )
        if (document.documentId != "KTCONF-DLP-001") {
            throw InvalidTrustedPdfException("Unsupported DLP demo document: ${document.documentId}")
        }
        return document
    }
}
