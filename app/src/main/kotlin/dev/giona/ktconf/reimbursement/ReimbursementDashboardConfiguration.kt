package dev.giona.ktconf.reimbursement

import dev.tramai.controlplane.ClassifiedRead
import dev.tramai.controlplane.QueryConsistency
import dev.tramai.controlplane.WorkloadControlPlaneQueries
import dev.tramai.controlplane.WorkloadExposure
import dev.tramai.controlplane.WorkloadLifecycleState
import dev.tramai.controlplane.WorkloadStateVersion
import dev.tramai.core.identity.DeploymentId
import dev.tramai.core.identity.EnvironmentId
import dev.tramai.core.identity.WorkloadId
import dev.tramai.core.identity.WorkloadMetadata
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain

@Configuration
class ReimbursementDashboardConfiguration {
    @Bean
    @Order(2)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    fun applicationSecurity(http: HttpSecurity): SecurityFilterChain = http
        .authorizeHttpRequests { it.requestMatchers("/tramai/sovereign/**").denyAll().anyRequest().permitAll() }
        .csrf { it.disable() }
        .build()

    @Bean
    @ConditionalOnMissingBean(WorkloadControlPlaneQueries::class)
    @ConditionalOnProperty(name = ["tramai.sovereign.ops.rest-control-plane-enabled"], havingValue = "true")
    fun reimbursementWorkloadQueries(): WorkloadControlPlaneQueries {
        val deployment = REIMBURSEMENT_DEPLOYMENT
        val read = ClassifiedRead(
            exposure = WorkloadExposure(
                identity = deployment,
                metadata = WorkloadMetadata("ktconf", "reimbursement"),
                lifecycle = WorkloadLifecycleState.ACTIVE,
                stateVersion = WorkloadStateVersion(1L),
            ),
            consistency = QueryConsistency.AUTHORITATIVE,
            observedVersion = WorkloadStateVersion(1L),
        )
        return object : WorkloadControlPlaneQueries {
            override suspend fun authoritative(
                workloadId: WorkloadId,
                environmentId: EnvironmentId,
                deploymentId: DeploymentId,
            ): ClassifiedRead? = read.takeIf {
                workloadId == deployment.workloadId && environmentId == deployment.environmentId &&
                    deploymentId == deployment.deploymentId
            }

            override suspend fun projection(
                workloadId: WorkloadId,
                environmentId: EnvironmentId,
                deploymentId: DeploymentId,
            ): ClassifiedRead? = authoritative(workloadId, environmentId, deploymentId)

            override suspend fun listAuthoritative(): List<ClassifiedRead> = listOf(read)
        }
    }
}
