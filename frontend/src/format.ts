import { InvoiceStatus, type Money } from './api/generated'

/** The amount is a decimal string; it is grouped as text and never becomes a float. */
export function money(value: Money | undefined): string {
  if (!value) return '–'
  const [whole = '', cents = ''] = value.amount.split('.')
  const grouped = whole.replace(/\B(?=(\d{3})+$)/g, '\u202f')
  return `${grouped}.${cents} ${value.currency ?? ''}`.trim()
}

export const dateTime = (iso: string) =>
  new Date(iso).toLocaleString('en-GB', { dateStyle: 'medium', timeStyle: 'short' })

export const size = (bytes: number) =>
  bytes < 1024 * 1024 ? `${Math.max(1, Math.round(bytes / 1024))} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`

export const statusLabels: Record<InvoiceStatus, string> = {
  RECEIVED: 'Received',
  PROCESSING: 'Processing',
  EXTRACTED: 'Extracted',
  NEEDS_REVIEW: 'Needs review',
  FAILED: 'Failed',
}

export const isFinal = (status: InvoiceStatus) => status !== 'RECEIVED' && status !== 'PROCESSING'
