// @vitest-environment jsdom

import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import React from 'react'
import { MemoryRouter } from 'react-router-dom'
import App from './App'
import { api } from './api'

vi.mock('./api', () => ({
  api: {
    demoLogin: vi.fn(),
    validateToken: vi.fn()
  }
}))

describe('Quick Demo Logins', () => {
  beforeEach(() => {
    vi.stubGlobal('localStorage', {
      getItem: vi.fn(() => null),
      setItem: vi.fn(),
      removeItem: vi.fn()
    })
    vi.clearAllMocks()
    api.demoLogin.mockImplementation(() => new Promise(() => {}))
  })

  afterEach(() => {
    cleanup()
    vi.unstubAllGlobals()
  })

  it.each([
    ['Student (Alice)', 'STUDENT'],
    ['Instructor', 'INSTRUCTOR'],
    ['Admin', 'ADMIN']
  ])('requests the %s demo login without sending credentials', async (label, role) => {
    render(
      <MemoryRouter initialEntries={['/login']}>
        <App />
      </MemoryRouter>
    )

    fireEvent.click(await screen.findByRole('button', { name: label }))

    expect(api.demoLogin).toHaveBeenCalledTimes(1)
    expect(api.demoLogin).toHaveBeenCalledWith(role)
  })
})
