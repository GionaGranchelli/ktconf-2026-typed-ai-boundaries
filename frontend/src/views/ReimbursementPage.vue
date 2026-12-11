<script setup>
import { onMounted, ref } from 'vue'
const description = ref('Train travel to a customer meeting')
const amount = ref(120)
const receipt = ref(true)
const result = ref(null)
const error = ref('')
const busy = ref(false)
const history = ref([])
async function refreshHistory() { const response = await fetch('/reimbursements'); if (response.ok) history.value = await response.json() }
onMounted(refreshHistory)
async function submit() {
  busy.value = true; error.value = ''; result.value = null
  try {
    const response = await fetch('/reimbursements', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ description: description.value, amountCents: Math.round(amount.value * 100), receiptProvided: receipt.value }) })
    if (!response.ok) throw new Error(`Request failed (${response.status})`)
    result.value = await response.json()
    await refreshHistory()
  } catch (e) { error.value = e.message } finally { busy.value = false }
}
</script>
<template>
  <section>
    <h2>Reimbursement policy</h2>
    <p>A receipt is required; this demo trusts the checkbox and does not verify a document. Claims above €500 are marked for human review; this demo does not perform approvals or payments. The AI assessment cannot authorize payment. Eligible and review requests are sent to DeepSeek; use synthetic expense details.</p>
    <form @submit.prevent="submit">
      <p><label>Description <input v-model="description" required></label></p>
      <p><label>Amount (€) <input v-model.number="amount" type="number" min="0.01" step="0.01" required></label></p>
      <p><label><input v-model="receipt" type="checkbox"> Receipt provided</label></p>
      <button class="btn" :disabled="busy">{{ busy ? 'Assessing…' : 'Assess reimbursement' }}</button>
    </form>
    <p><a href="/dashboard/#/runs">View workflow runs</a> · <a href="/dashboard/#/audit">View policy and AI activity</a></p>
    <h3>Recent policy decisions</h3>
    <table><thead><tr><th>Time</th><th>Amount</th><th>Decision</th></tr></thead><tbody><tr v-for="(event, i) in history" :key="i"><td>{{ new Date(event.time).toLocaleString() }}</td><td>€{{ (event.amountCents / 100).toFixed(2) }}</td><td>{{ event.decision }}</td></tr></tbody></table>
    <p v-if="error" role="alert">{{ error }}</p>
    <div v-if="result"><h3>Policy decision: {{ result.decision }}</h3><p v-if="result.assessment">AI assessment: {{ result.assessment }}</p></div>
  </section>
</template>
