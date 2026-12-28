<script setup lang="ts">
import Button from 'primevue/button'
import Message from 'primevue/message'
import { computed, onUnmounted, ref, watch } from 'vue'
import { api, explain, type Invoice } from '../api'
import StatusTag from '../components/StatusTag.vue'
import { dateTime, isFinal, money, size } from '../format'

const props = defineProps<{ id: string }>()
const POLL_MS = 2000

const invoice = ref<Invoice>()
const error = ref('')
const preview = ref<{ kind: 'pdf' | 'image'; url: string } | { kind: 'text'; text: string }>()
const busy = ref(false)
let timer: ReturnType<typeof setTimeout> | undefined
let gone = false

watch(() => props.id, (id) => {
  stop()
  invoice.value = undefined
  void load(id)
}, { immediate: true })
onUnmounted(() => {
  gone = true
  stop()
})

function stop() {
  clearTimeout(timer)
  closePreview()
}

async function load(id: string) {
  const current = () => !gone && id === props.id
  try {
    const loaded = await api.getInvoice({ id })
    if (!current()) return
    invoice.value = loaded
    error.value = ''
    if (!isFinal(loaded.status)) timer = setTimeout(() => load(id), POLL_MS)
  } catch (e) {
    const message = await explain(e)
    if (!current()) return
    error.value = message
    // Keep trying only if the invoice was there a moment ago.
    if (invoice.value) timer = setTimeout(() => load(id), POLL_MS * 5)
  }
}

const problems = computed(() => new Set(invoice.value?.issues.map((issue) => issue.field)))
const fields = computed(() => {
  const data = invoice.value?.data
  if (!data) return []
  return [
    { key: 'supplierName', label: 'Supplier', value: data.supplierName },
    { key: 'supplierVat', label: 'VAT number', value: data.supplierVat },
    { key: 'invoiceNumber', label: 'Invoice number', value: data.invoiceNumber },
    { key: 'issueDate', label: 'Invoice date', value: data.issueDate },
    { key: 'dueDate', label: 'Due date', value: data.dueDate },
    { key: 'net', label: 'Net', value: money(data.net) },
    { key: 'vat', label: 'VAT', value: money(data.vat) },
    { key: 'total', label: 'Total', value: money(data.total) },
  ]
})

const canPreview = computed(() => invoice.value && invoice.value.source.mediaType !== 'image/tiff')

/** The file needs the token, so the browser cannot open its address directly. */
async function withFile(use: (file: Blob, invoice: Invoice) => void | Promise<void>) {
  const current = invoice.value
  if (!current) return
  busy.value = true
  try {
    const file = await api.downloadInvoiceFile({ id: current.id })
    if (!gone && current.id === props.id) await use(file, current)
  } catch (e) {
    error.value = await explain(e)
  } finally {
    busy.value = false
  }
}

const show = () =>
  withFile(async (file, { source }) => {
    closePreview()
    // XML is shown as text: opened as a document, it could run scripts on our origin.
    if (source.mediaType === 'application/xml') preview.value = { kind: 'text', text: await file.text() }
    else {
      const url = URL.createObjectURL(new Blob([file], { type: source.mediaType }))
      preview.value = { kind: source.mediaType === 'application/pdf' ? 'pdf' : 'image', url }
    }
  })

const download = () =>
  withFile((file, { source }) => {
    const url = URL.createObjectURL(file)
    const link = Object.assign(document.createElement('a'), { href: url, download: source.fileName })
    link.click()
    setTimeout(() => URL.revokeObjectURL(url), 10_000)
  })

function closePreview() {
  if (preview.value && 'url' in preview.value) URL.revokeObjectURL(preview.value.url)
  preview.value = undefined
}
</script>

<template>
  <Message v-if="error" severity="error" :closable="false">{{ error }}</Message>
  <template v-if="invoice">
    <div class="row">
      <h1>{{ invoice.data?.invoiceNumber ?? invoice.source.fileName }}</h1>
      <StatusTag :status="invoice.status" />
    </div>
    <p v-if="!isFinal(invoice.status)" class="muted">The data appears here as soon as the file has been read.</p>
    <Message v-if="invoice.failureReason" severity="error" :closable="false">{{ invoice.failureReason }}</Message>
    <Message v-for="issue in invoice.issues" :key="issue.code + issue.field" severity="warn" :closable="false">
      {{ issue.message }} <span class="muted">({{ issue.code }})</span>
    </Message>

    <div class="columns">
      <section v-if="fields.length" class="panel">
        <h2>Invoice</h2>
        <dl>
          <template v-for="field in fields" :key="field.key">
            <dt>{{ field.label }}</dt>
            <dd :class="{ problem: problems.has(field.key) }">{{ field.value ?? '–' }}</dd>
          </template>
          <dt>Read as</dt>
          <dd>{{ invoice.format }}, confidence {{ Math.floor((invoice.confidence ?? 0) * 100) }} %</dd>
        </dl>
      </section>
      <section class="panel">
        <h2>Original file</h2>
        <dl>
          <dt>Name</dt><dd>{{ invoice.source.fileName }}</dd>
          <dt>Type</dt><dd>{{ invoice.source.mediaType }}, {{ size(invoice.source.sizeBytes) }}</dd>
          <dt>Uploaded</dt><dd>{{ dateTime(invoice.source.uploadedAt) }} by {{ invoice.source.uploadedBy }}</dd>
          <dt>SHA-256</dt><dd>{{ invoice.source.sha256 }}</dd>
        </dl>
        <p class="row">
          <Button v-if="canPreview && !preview" label="Show" icon="pi pi-eye" :loading="busy" @click="show" />
          <Button v-if="preview" label="Hide" icon="pi pi-eye-slash" severity="secondary" @click="closePreview" />
          <Button label="Download" icon="pi pi-download" severity="secondary" :disabled="busy" @click="download" />
        </p>
      </section>
    </div>

    <section v-if="preview" class="panel">
      <iframe v-if="preview.kind === 'pdf'" class="preview" :src="preview.url" title="Original PDF" />
      <img v-else-if="preview.kind === 'image'" class="preview" :src="preview.url" alt="Original scan" />
      <pre v-else-if="preview.kind === 'text'" class="preview">{{ preview.text }}</pre>
    </section>
  </template>
  <p v-else-if="!error" class="muted">Loading…</p>
</template>
