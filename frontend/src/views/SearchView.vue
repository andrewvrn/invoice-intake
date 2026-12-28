<script setup lang="ts">
import Button from 'primevue/button'
import Column from 'primevue/column'
import DataTable, { type DataTablePageEvent, type DataTableRowClickEvent, type DataTableSortEvent } from 'primevue/datatable'
import DatePicker from 'primevue/datepicker'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import Select from 'primevue/select'
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, explain, InvoiceSort, InvoiceStatus, type InvoicePage, type SearchInvoicesRequest } from '../api'
import StatusTag from '../components/StatusTag.vue'
import { filtersFromQuery, fromDay, queryFromFilters, toDay } from '../filters'
import { dateTime, money, statusLabels } from '../format'

const route = useRoute()
const router = useRouter()

const filters = computed(() => filtersFromQuery(route.query))
const form = reactive({ supplier: '', number: '', from: null as Date | null, to: null as Date | null, status: null as InvoiceStatus | null })
const result = ref<InvoicePage>()
const loading = ref(false)
const error = ref('')
const statuses = Object.values(InvoiceStatus).map((value) => ({ value, label: statusLabels[value] }))
const sortField = computed(() => (filters.value.sort?.startsWith('ISSUE') ? 'data.issueDate' : 'createdAt'))
const sortOrder = computed(() => (filters.value.sort?.endsWith('ASC') ? 1 : -1))

let latest = 0
watch(
  filters,
  async (current) => {
    Object.assign(form, {
      supplier: current.supplier ?? '', number: current.number ?? '',
      from: fromDay(current.from), to: fromDay(current.to), status: current.status ?? null,
    })
    const mine = ++latest // a slow old answer must not replace a newer one
    loading.value = true
    error.value = ''
    try {
      const page = await api.searchInvoices(current)
      if (mine === latest) result.value = page
    } catch (e) {
      const message = await explain(e)
      if (mine === latest) error.value = message
    } finally {
      if (mine === latest) loading.value = false
    }
  },
  { immediate: true },
)

const go = (change: Partial<SearchInvoicesRequest>) => router.push({ query: queryFromFilters({ ...filters.value, ...change }) })

const search = () =>
  go({
    supplier: form.supplier.trim(), number: form.number.trim(),
    from: toDay(form.from), to: toDay(form.to), status: form.status ?? undefined, page: 0,
  })
const onPage = (e: DataTablePageEvent) => go({ page: e.page, size: e.rows })
const onSort = (e: DataTableSortEvent) =>
  go({
    page: 0,
    sort: e.sortField === 'data.issueDate'
      ? e.sortOrder === 1 ? InvoiceSort.ISSUE_DATE_ASC : InvoiceSort.ISSUE_DATE_DESC
      : e.sortOrder === 1 ? InvoiceSort.CREATED_ASC : InvoiceSort.CREATED_DESC,
  })
const open = (e: DataTableRowClickEvent) => router.push({ name: 'invoice', params: { id: e.data.id } })
</script>

<template>
  <h1>Invoices</h1>
  <form class="panel filters" @submit.prevent="search">
    <label>Supplier <InputText v-model="form.supplier" placeholder="Name or VAT number" maxlength="200" /></label>
    <label>Invoice number <InputText v-model="form.number" maxlength="100" /></label>
    <label>Invoice date from <DatePicker v-model="form.from" date-format="dd/mm/yy" show-button-bar /></label>
    <label>Invoice date to <DatePicker v-model="form.to" date-format="dd/mm/yy" show-button-bar /></label>
    <label>Status <Select v-model="form.status" :options="statuses" option-label="label" option-value="value" placeholder="Any" show-clear /></label>
    <div class="row">
      <Button type="submit" label="Search" icon="pi pi-search" />
      <Button type="button" label="Clear" severity="secondary" text @click="router.push({ query: {} })" />
    </div>
  </form>

  <Message v-if="error" severity="error" :closable="false">{{ error }}</Message>
  <div class="panel">
    <DataTable
      :value="result?.items ?? []" data-key="id" lazy paginator row-hover
      :rows="filters.size" :first="filters.page! * filters.size!" :total-records="result?.totalItems ?? 0"
      :rows-per-page-options="[10, 20, 50, 100]" :loading="loading" :sort-field="sortField" :sort-order="sortOrder"
      @page="onPage" @sort="onSort" @row-click="open"
    >
      <template #empty>No invoices match.</template>
      <Column header="Supplier">
        <template #body="{ data }">
          <RouterLink :to="{ name: 'invoice', params: { id: data.id } }" @click.stop>
            {{ data.data?.supplierName ?? data.source.fileName }}
          </RouterLink>
        </template>
      </Column>
      <Column header="Number" body-class="nowrap"><template #body="{ data }">{{ data.data?.invoiceNumber ?? '–' }}</template></Column>
      <Column header="Invoice date" field="data.issueDate" sortable body-class="nowrap">
        <template #body="{ data }">{{ data.data?.issueDate ?? '–' }}</template>
      </Column>
      <Column header="Total" body-class="nowrap"><template #body="{ data }">{{ money(data.data?.total) }}</template></Column>
      <Column header="Status" body-class="nowrap"><template #body="{ data }"><StatusTag :status="data.status" /></template></Column>
      <Column header="Uploaded" field="createdAt" sortable body-class="nowrap">
        <template #body="{ data }">{{ dateTime(data.createdAt) }}</template>
      </Column>
    </DataTable>
  </div>
</template>
