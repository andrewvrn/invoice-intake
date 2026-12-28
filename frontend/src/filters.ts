import type { LocationQuery } from 'vue-router'
import { InvoiceSort, InvoiceStatus, type SearchInvoicesRequest } from './api/generated'

/** The search lives in the URL, so a link shows a colleague the same result. */
export function filtersFromQuery(query: LocationQuery): SearchInvoicesRequest {
  return {
    supplier: text(query.supplier),
    number: text(query.number),
    from: day(query.from),
    to: day(query.to),
    status: oneOf(InvoiceStatus, query.status),
    sort: oneOf(InvoiceSort, query.sort) ?? InvoiceSort.CREATED_DESC,
    page: whole(query.page, 0, 0, 100_000),
    size: whole(query.size, 20, 1, 100),
  }
}

/** Leaves out empty and default values to keep links short. */
export function queryFromFilters(filters: SearchInvoicesRequest): Record<string, string> {
  const defaults: SearchInvoicesRequest = { sort: InvoiceSort.CREATED_DESC, page: 0, size: 20 }
  return Object.fromEntries(
    Object.entries(filters)
      .filter(([key, value]) => value != null && value !== '' && value !== defaults[key as keyof SearchInvoicesRequest])
      .map(([key, value]) => [key, String(value)]),
  )
}

/** The calendar day as the user sees it. toISOString() would give the day before, east of Greenwich. */
export function toDay(date: Date | null | undefined): string | undefined {
  if (!date) return undefined
  const two = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${two(date.getMonth() + 1)}-${two(date.getDate())}`
}

export function fromDay(value: string | undefined): Date | null {
  return value ? new Date(`${value}T00:00:00`) : null
}

function text(value: unknown): string | undefined {
  return typeof value === 'string' && value.trim() ? value.trim() : undefined
}

function day(value: unknown): string | undefined {
  return typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value) && !isNaN(Date.parse(value)) ? value : undefined
}

function oneOf<T extends string>(allowed: Record<string, T>, value: unknown): T | undefined {
  return Object.values(allowed).find((v) => v === value)
}

function whole(value: unknown, fallback: number, min: number, max: number): number {
  const n = typeof value === 'string' && value !== '' ? Number(value) : NaN
  return Number.isInteger(n) && n >= min && n <= max ? n : fallback
}
