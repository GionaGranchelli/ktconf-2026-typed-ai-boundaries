package dev.giona.ktconf.reimbursement

import dev.tramai.core.policy.DataClassification
import dev.tramai.security.ProviderRoutingConfiguration
import dev.tramai.security.ProviderTrustZone
import dev.tramai.security.governance.MinimizationRequirement
import dev.tramai.security.governance.NamedTrustZone
import dev.tramai.security.governance.ProviderDeployment
import dev.tramai.security.governance.ProviderMinimizationPolicy
import dev.tramai.security.governance.TrustZoneName
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
@ConditionalOnProperty(name = ["ktconf.reimbursement.routing-enabled"], havingValue = "true")
class ReimbursementGovernedRouting {
    @Bean
    fun reimbursementProviderRouting(): ProviderRoutingConfiguration {
        val workloadZone = ProviderTrustZone.LOCAL
        val providerZone = ProviderTrustZone.GLOBAL_CLOUD
        val providerId = "cloud-provider"
        return ProviderRoutingConfiguration(
            workloadZones = mapOf(REIMBURSEMENT_DEPLOYMENT to workloadZone),
            providerDeployments = mapOf(providerId to ProviderDeployment(
                deploymentId = providerId,
                providerId = providerId,
                trustZone = NamedTrustZone(TrustZoneName("GLOBAL_CLOUD"), providerZone),
            )),
            allowedZonePairs = setOf(workloadZone to providerZone),
        ).apply {
            minimizationPolicy = ProviderMinimizationPolicy { classification, deployment ->
                if (classification == DataClassification.PUBLIC && deployment.providerId == providerId) {
                    MinimizationRequirement.RawPermitted
                } else {
                    MinimizationRequirement.MissingOrDenied
                }
            }
        }
    }
}
