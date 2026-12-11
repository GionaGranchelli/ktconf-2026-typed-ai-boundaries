# Agent goal: trustworthy Dashboard 3.0 evidence for KTConf

Work from `feat/dashboard-3.0-phase1`. Follow TramAI's architecture, testing,
change-policy and merge-authorization rules. Deliver a public, supported,
end-to-end integration that lets an external Spring application produce and
inspect trustworthy workflow evidence in Dashboard 3.0. Do not fabricate
observations, bypass authorization or make the dashboard an authority.

The companion contract is `docs/DASHBOARD3-INTEGRATION-CONTRACT.md` in the
KTConf checkout (`/home/gionag/Development/ktconf-2026-typed-ai-boundaries`).
Use these exact demo identities: workload `ktconf-reimbursement`, environment
`demo`, deployment `local`, configuration `reimbursement-policy` version `1`.
A single generated run ID must travel through the workflow, its checkpoint,
policy evidence and actual model attempts. Retain completed demo runs.

Provide public, supported configuration and wiring for:

1. Retained workflow checkpoints and a run catalog, with explicit storage and
   restart semantics.
2. A validated governed deployment identity and routing topology, with
   provider-deployment and allowed-zone configuration exposed to Spring apps.
   The current pin fails closed with `Workload deployment 'local' has no
   configured trust zone` because the sovereign profile enables routing but
   the sovereign builder exposes no way to supply workload zones or provider
   deployments. Do not disable governance or infer a zone to solve this.
3. Content-free model-attempt recording, run-ID propagation, authorization,
   and a supported timeline/read API.
4. Governance projection materialization from real policy evidence, with a
   public integration path rather than requiring internal classes.
5. Structured workflow-step and branch events with timestamps and explicit
   relationships sufficient to show actual execution. Unknown values and
   unestablished relationships must remain visibly unavailable.
6. A supported operator sign-in/token integration for authenticated dashboard
   reads. Keep sensitive prompt, completion and tool payload capture opt-in,
   access-controlled and redacted. If payload inspection is included, expose a
   supported producer/store contract and prove it is populated from real data.

Fix Dashboard 3.0 to use actual policy verdicts for colors, identify the first
retry correctly, and avoid presenting model-attempt duration as full workflow
duration. The graph must not imply causality that the evidence does not prove.
Show workflow steps, decisions, AI attempts, failures and retries, and make
structured audit events distinct from ordinary logs. Provide a useful log
integration or explicitly document what is not supported.

Acceptance scenarios:

- Missing receipt produces `DENIED_MISSING_RECEIPT` and zero provider calls.
- Receipt and amount at or below 50,000 EUR cents produces `ELIGIBLE`.
- Receipt and amount above 50,000 EUR cents produces `HUMAN_REVIEW`. This is a
  demo outcome, not a completed approval or payment.
- All three runs are discoverable; the eligible and review runs show their
  actual model attempts under the same run IDs as the checkpoints and policy
  evidence. The denial shows no model attempt.
- Exercise success, failure, cancellation, retention/restart for the selected
  store, authentication/authorization, redaction and unknown-data behavior.
- Demonstrate a real consumer integration or TCK and test the authoritative
  data flow through the actual API and rendered dashboard, not only verifier
  functions. Preserve existing behavior and architectural boundaries.

Provide the final API/coordinates and exact commit, the Spring configuration
and working example, and the commands/results that verify the integration.
Call out any remaining unsupported graph, log, or payload features. Coordinate
any necessary change to the shared contract; do not merge to protected branches
without the repository owner's explicit authorization after exact-head review.
