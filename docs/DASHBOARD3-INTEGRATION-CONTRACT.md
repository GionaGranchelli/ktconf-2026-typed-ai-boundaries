# KTConf ↔ TramAI Dashboard 3.0 integration contract

This contract describes the demo integration target. It does not claim that
all of the required TramAI APIs are available on the current pinned branch.
The dashboard remains a read-only client of TramAI's authenticated APIs; the
example must not invent a governance projection or bypass operator security.

## Identity and policy

- Workload: `ktconf-reimbursement`; environment: `demo`; deployment: `local`.
- Configuration ID: `reimbursement-policy`; configuration version: `1`.
- A single generated run ID travels unchanged with its deployment identity
  through workflow checkpoints, policy evidence and model attempts.
- No receipt: `DENIED_MISSING_RECEIPT`, and no provider invocation.
- Receipt and amount at or below 50,000 EUR cents: `ELIGIBLE`.
- Receipt and amount above 50,000 EUR cents: `HUMAN_REVIEW`.
- `HUMAN_REVIEW` is an application decision; it is not an approval and does
  not mean money was paid. No approval or payment occurs in this demo.

## Evidence and privacy

The example retains workflow checkpoints in process memory for inspection.
The framework attempt recorder stores content-free actual attempts. Governed
attribution is staged behind `ktconf.reimbursement.governed-attribution-enabled`
and defaults to false on the current upstream pin: enabling it without a
configured governed routing topology correctly fails closed before invoking a
provider. Consequently the default attempt observations have no run ID and
must not be presented as correlated. Once upstream provides validated topology
configuration, configure it and enable attribution before claiming correlation.
In-memory history is lost on restart and is not durable evidence. These stores
have no retention bound and are for short-lived demo traffic only. Checkpoint
state can include the submitted description and model response; it remains in
process memory and must not be exposed through the dashboard read APIs.
The attempt observations and standard dashboard events must not expose raw
expense descriptions, prompts, completions, tool arguments or credentials.

The existing application audit log records reimbursement decisions under the
run ID. It is not a TramAI governance projection. Upstream must provide a
public supported materialization/wiring path before this demo can claim that
it produces governance projections. Any optional payload recording must be
explicitly enabled, access controlled and redacted at an appropriate boundary.

## Acceptance at integration

1. The dashboard discovers three actual runs with the exact deployment scope:
   one denied, one eligible and one human-review run.
2. The denied run has no provider attempts; both other runs have at least one
   actual attempt attributed to their run ID. Unavailable observations are not
   represented as zero or as successful attempts.
3. Run detail represents actual recorded workflow steps and policy decisions;
   arrows, ordering and durations do not imply unrecorded causality.
4. Authentication failures are denied by the control plane; the frontend has
   a supported way to supply operator credentials. No demo bypass is installed.
5. The selected storage mode's retention and restart behavior are documented
   and tested. A memory-backed demo must explicitly say it resets on restart.
6. Default views and API responses contain no raw input, output or credentials;
   opt-in payload access has separate authorization and redaction tests.
7. End-to-end tests submit all three scenarios, check policy and model evidence,
   and verify the dashboard read APIs against the same run identities. Provider
   failures and cancellation must not be reported as successful execution.

## Development integration status

The checked-in example remains pinned to upstream commit `39841bb9`; the current
integration uses the uncommitted Dashboard 3.0 development worktree by passing
`-PtramaiSource=/home/gionag/orca/workspaces/tramAI/dashboard-3.0` to Gradle.
This local path is not a distributable dependency pin. Replace it with a reviewed
TramAI commit and update the preparation script before sharing or releasing.

Set `ktconf.reimbursement.routing-enabled=true` and
`ktconf.reimbursement.governed-attribution-enabled=true` together to enable the
explicit demo topology. It permits only PUBLIC reimbursement content to the
configured `cloud-provider` in `GLOBAL_CLOUD`; missing topology remains fail
closed. Enabling the secured dashboard also requires operator JWT configuration.

The run explorer and flow graph show retained checkpoints, content-free workflow
steps, the actual policy branch, and recorded model attempts. The application
writes its own policy event to the hash-chained audit stream under the explicit
`APPLICATION_REIMBURSEMENT_POLICY` boundary. The current governance projection
classifies this application-owned boundary as unrecognized, so the governance
policy-decision panel must not be presented as a recognized framework policy
record. Raw application logs and model payloads are not exposed in Dashboard 3.0.

The example's memory stores reset on restart. The linked TramAI worktree has not
passed the complete repository quality gate, and the full integration must not be
represented as release-ready until that gate and binary compatibility are verified.
