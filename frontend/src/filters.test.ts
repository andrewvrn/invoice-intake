import { describe, expect, it } from 'vitest'
import { rolesOf } from './auth'
import { filtersFromQuery, fromDay, queryFromFilters, toDay } from './filters'

describe('search filters in the URL', () => {
  it('survive a round trip', () => {
    const query = { supplier: 'Peeters & Co', from: '2026-11-01', status: 'NEEDS_REVIEW', sort: 'ISSUE_DATE_ASC', page: '2' }
    expect(queryFromFilters(filtersFromQuery(query))).toEqual(query)
  })

  it('leave out defaults', () => {
    expect(queryFromFilters(filtersFromQuery({}))).toEqual({})
  })

  it('ignore what someone typed wrong', () => {
    const query = { from: 'yesterday', to: '2026-99-99', status: 'PAID', sort: 'x', page: '-1', size: '9999', supplier: '  ' }
    expect(queryFromFilters(filtersFromQuery(query))).toEqual({})
  })
})

it('keeps the calendar day in every time zone', () => {
  expect(toDay(new Date(2026, 10, 16, 0, 0))).toBe('2026-11-16')
  expect(toDay(fromDay('2026-11-16'))).toBe('2026-11-16')
  expect(toDay(null)).toBeUndefined()
})

it('reads roles from an access token and survives garbage', () => {
  const payload = btoa(JSON.stringify({ realm_access: { roles: ['auditor'] } }))
  expect(rolesOf(`h.${payload}.s`)).toEqual(['auditor'])
  expect(rolesOf('garbage')).toEqual([])
})
