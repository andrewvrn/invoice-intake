<script setup lang="ts">
import Tag from 'primevue/tag'
import type { InvoiceStatus } from '../api'
import { isFinal, statusLabels } from '../format'

defineProps<{ status: InvoiceStatus }>()
const severity = { RECEIVED: 'secondary', PROCESSING: 'info', EXTRACTED: 'success', NEEDS_REVIEW: 'warn', FAILED: 'danger' }
</script>

<template>
  <Tag :severity="severity[status]" :icon="isFinal(status) ? undefined : 'pi pi-spin pi-spinner'" :value="statusLabels[status]" />
</template>
