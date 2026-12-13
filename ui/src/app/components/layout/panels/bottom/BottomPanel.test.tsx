import { cleanup, render, screen } from '@testing-library/react'
import { fireEvent } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { ConnectorHealthSummary } from '../../../../types'

const mockUseApp = vi.fn()

vi.mock('../../../../context', () => ({
  useApp: () => mockUseApp(),
}))

import { BottomPanel } from './BottomPanel'

describe('BottomPanel', () => {
  const connectorHealthSummary: ConnectorHealthSummary[] = [
    {
      pluginId: 'rabbitmq',
      pluginVersion: '1.0.0',
      displayName: 'RabbitMQ Connector',
      status: 'healthy',
      flowCount: 2,
      connectedCount: 2,
      warningCount: 0,
      errorCount: 0,
    },
  ]

  beforeEach(() => {
    mockUseApp.mockReturnValue({
      state: {
        groups: [
          {
            id: 'g-file',
            name: 'File Group',
            status: 'stopped',
            throughput: '0',
            description: '',
            threads: 1,
            outputMode: 'parallel',
            expanded: true,
            flows: [
              {
                id: 'f-file',
                name: 'File Flow',
                technology: 'file',
                connectionStatus: 'disconnected',
                throughput: '0',
                hasError: false,
                interval: 1000,
                burst: 1,
                topic: 'x',
                host: 'localhost',
                port: 0,
              },
            ],
          },
        ],
        logs: [
          {
            id: 'l1',
            timestamp: '14:32:01',
            level: 'info',
            source: 'CONNECTORS',
            message: 'RabbitMQ Connector@1.0.0:healthy',
          },
          {
            id: 'l2',
            timestamp: '14:32:02',
            level: 'data',
            source: 'f-file',
            message: 'File output -> {"value":1}',
          },
        ],
        connectorHealthSummary,
      },
    })
  })

  afterEach(() => {
    cleanup()
  })

  it('opens the Logs tab when a recording is saved, once', () => {
    const onTabChange = vi.fn()
    const { rerender } = render(<BottomPanel tab="logs" onTabChange={onTabChange} systemStatus="stopped" />)
    expect(screen.getByRole('button', { name: 'Expand panel' })).toBeInTheDocument()

    const saved = { path: '/tmp/run.gsrec', messages: 5, sent: 5, failed: 0, dropped: 0, durationMs: 1000, bytes: 600 }
    mockUseApp.mockReturnValue({ ...mockUseApp(), state: { ...mockUseApp().state, lastRecording: saved } })
    rerender(<BottomPanel tab="logs" onTabChange={onTabChange} systemStatus="stopped" />)
    expect(onTabChange).toHaveBeenCalledWith('logs')
    expect(screen.getByRole('button', { name: 'Minimise panel' })).toBeInTheDocument()

    // Minimised again by the user, it stays so until another recording is saved
    fireEvent.click(screen.getByRole('button', { name: 'Minimise panel' }))
    rerender(<BottomPanel tab="logs" onTabChange={onTabChange} systemStatus="stopped" />)
    expect(screen.getByRole('button', { name: 'Expand panel' })).toBeInTheDocument()
    expect(onTabChange).toHaveBeenCalledTimes(1)
  })

  it('starts minimised and opens with its arrow button or a tab', () => {
    const onTabChange = vi.fn()
    render(<BottomPanel tab="logs" onTabChange={onTabChange} systemStatus="stopped" />)

    expect(screen.queryByText('Connector Health')).not.toBeInTheDocument()
    const toggle = screen.getByRole('button', { name: 'Expand panel' })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')

    fireEvent.click(toggle)
    expect(screen.getByText('Connector Health')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Minimise panel' }))
    expect(screen.queryByText('Connector Health')).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /Statistics/ }))
    expect(onTabChange).toHaveBeenCalledWith('stats')
    expect(screen.getByRole('button', { name: 'Minimise panel' })).toBeInTheDocument()
  })

  it('shows the send rate while running but not while paused', () => {
    const { rerender } = render(<BottomPanel tab="logs" onTabChange={vi.fn()} systemStatus="running" />)
    expect(screen.getByText(/msg\/s/)).toBeInTheDocument()

    rerender(<BottomPanel tab="logs" onTabChange={vi.fn()} systemStatus="paused" />)
    expect(screen.queryByText(/msg\/s/)).not.toBeInTheDocument()
  })

  it('renders connector health in the logs tab', () => {
    render(
      <BottomPanel
        tab="logs"
        onTabChange={vi.fn()}
        systemStatus="running"
      />,
    )
    fireEvent.click(screen.getByRole('button', { name: 'Expand panel' }))

    expect(screen.getByText('Connector Health')).toBeInTheDocument()
    expect(screen.getByText('RabbitMQ Connector')).toBeInTheDocument()
    expect(screen.getByText('healthy')).toBeInTheDocument()
    expect(screen.getByText('RabbitMQ Connector@1.0.0:healthy')).toBeInTheDocument()
  })

  it('filters only data logs when toggled', () => {
    render(
      <BottomPanel
        tab="logs"
        onTabChange={vi.fn()}
        systemStatus="running"
      />,
    )
    fireEvent.click(screen.getByRole('button', { name: 'Expand panel' }))

    expect(screen.getAllByText('RabbitMQ Connector@1.0.0:healthy').length).toBeGreaterThan(0)
    fireEvent.click(screen.getAllByText('only data')[0])
    expect(screen.queryAllByText('RabbitMQ Connector@1.0.0:healthy')).toHaveLength(0)
    expect(screen.getByText('File output -> {"value":1}')).toBeInTheDocument()
  })

  it('clears the logs with the trash button', () => {
    const clearLogs = vi.fn()
    mockUseApp.mockReturnValue({ ...mockUseApp(), actions: { clearLogs } })
    render(
      <BottomPanel
        tab="logs"
        onTabChange={vi.fn()}
        systemStatus="running"
      />,
    )
    fireEvent.click(screen.getByRole('button', { name: 'Expand panel' }))

    fireEvent.click(screen.getByRole('button', { name: 'Clear logs' }))
    expect(clearLogs).toHaveBeenCalledTimes(1)
  })
})
