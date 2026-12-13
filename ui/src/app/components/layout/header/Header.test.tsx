import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { APP_VERSION } from '../../../core/appInfo';
import type { SystemStatus } from '../../../types';

// The real dialog needs the app context; a stub is enough to check how the header opens it
vi.mock('./settings/SettingsDialog', () => ({
  SettingsDialog: ({ onOpenChange }: { onOpenChange: (open: boolean) => void }) => (
    <div data-testid="settings-dialog">
      <button onClick={() => onOpenChange(false)}>close settings</button>
    </div>
  ),
}));

vi.mock('./ConnectorCatalogDialog', () => ({
  ConnectorCatalogDialog: ({ onImportPlugin }: { onImportPlugin: () => void }) => (
    <div data-testid="catalog-dialog">
      <button onClick={onImportPlugin}>import from catalog</button>
    </div>
  ),
}));
const feedbackAvailable = vi.fn(() => true);
vi.mock('../../../core/feedback', () => ({
  FEEDBACK_FORM_URL: 'https://forms.gle/example',
  isFeedbackAvailable: () => feedbackAvailable(),
}));
const openExternalUrl = vi.fn((_url: string) => Promise.resolve());
vi.mock('../../../core/jcef', () => ({ openExternalUrl: (url: string) => openExternalUrl(url) }));

vi.mock('./PluginImportPanel', () => ({
  PluginImportPanel: () => <div data-testid="plugin-import-panel" />,
}));

import { Header } from './Header';

function renderHeader(
  currentFileName: string | null,
  update: { version: string | null; onShow?: () => void } = { version: null },
  onOpenRecording?: () => void,
  power: { status?: SystemStatus; onToggle?: () => void; onPauseToggle?: () => void } = {},
) {
  return render(
    <Header
      onOpenRecording={onOpenRecording}
      onPauseToggle={power.onPauseToggle}
      availableUpdateVersion={update.version}
      onShowUpdate={update.onShow}
      systemStatus={power.status ?? 'stopped'}
      onStatusToggle={power.onToggle ?? vi.fn()}
      onNewProject={vi.fn()}
      onLoadProject={vi.fn().mockResolvedValue(undefined)}
      onSaveProject={vi.fn().mockResolvedValue(undefined)}
      onSaveAsProject={vi.fn().mockResolvedValue(undefined)}
      currentFileName={currentFileName}
      isDirty={false}
      latestConnectors={[]}
      connectorHealthSummary={[]}
      variables={[]}
    />,
  );
}

describe('Header', () => {
  afterEach(() => cleanup());

  it('shows PAUSE only while running and RESUME while paused, with STOP in both', () => {
    const onPauseToggle = vi.fn();
    const onToggle = vi.fn();
    renderHeader(null, { version: null }, undefined, { status: 'stopped', onPauseToggle });
    expect(screen.getByRole('button', { name: /START/ })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /PAUSE/ })).not.toBeInTheDocument();
    cleanup();

    renderHeader(null, { version: null }, undefined, { status: 'running', onPauseToggle });
    expect(screen.getByText('RUNNING')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /PAUSE/ }));
    expect(onPauseToggle).toHaveBeenCalledTimes(1);
    cleanup();

    renderHeader(null, { version: null }, undefined, { status: 'paused', onPauseToggle, onToggle });
    expect(screen.getByText('PAUSED')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /PAUSE/ })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /RESUME/ }));
    expect(onPauseToggle).toHaveBeenCalledTimes(2);
    fireEvent.click(screen.getByRole('button', { name: /STOP/ }));
    expect(onToggle).toHaveBeenCalledTimes(1);
  });

  it('shows a button for an available update that only reopens its dialog', () => {
    const onShow = vi.fn();
    renderHeader(null, { version: '0.5.3', onShow });

    fireEvent.click(screen.getByRole('button', { name: /Update available/ }));
    expect(onShow).toHaveBeenCalled();
    cleanup();

    renderHeader(null);
    expect(screen.queryByRole('button', { name: /Update available/ })).not.toBeInTheDocument();
  });

  it('opens a recording from the Replay button, shown only when it can be used', () => {
    const onOpenRecording = vi.fn();
    renderHeader(null, { version: null }, onOpenRecording);

    fireEvent.click(screen.getByRole('button', { name: /Replay/ }));
    expect(onOpenRecording).toHaveBeenCalled();
    cleanup();

    renderHeader(null);
    expect(screen.queryByRole('button', { name: /Replay/ })).not.toBeInTheDocument();
  });

  it('shows the file name without the project extension and keeps the full name as tooltip', () => {
    const longName = 'a_very_long_project_configuration_file_name.gsynth';
    renderHeader(longName);

    const fileName = screen.getByTestId('project-file-name');
    expect(fileName.textContent).toBe('a_very_long_project_configuration_file_name');
    expect(fileName.getAttribute('title')).toBe(longName);
    expect(fileName.className).toContain('truncate');
  });

  it('shows Untitled when no file is open', () => {
    renderHeader(null);
    expect(screen.getByTestId('project-file-name').textContent).toBe('Untitled');
  });

  it('no longer embeds the telemetry bar', () => {
    renderHeader(null);
    expect(screen.queryByTestId('resource-bar')).toBeNull();
  });

  it('opens the settings dialog from the settings button and closes it', () => {
    renderHeader(null);
    expect(screen.queryByTestId('settings-dialog')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Settings' }));
    expect(screen.getByTestId('settings-dialog')).toBeInTheDocument();

    fireEvent.click(screen.getByText('close settings'));
    expect(screen.queryByTestId('settings-dialog')).toBeNull();
  });

  it('opens the connector catalog dialog, which can switch to the plugin import', () => {
    renderHeader(null);
    fireEvent.click(screen.getByRole('button', { name: /Connectors/ }));
    expect(screen.getByTestId('catalog-dialog')).toBeInTheDocument();

    fireEvent.click(screen.getByText('import from catalog'));
    expect(screen.queryByTestId('catalog-dialog')).toBeNull();
    expect(screen.getByTestId('plugin-import-panel')).toBeInTheDocument();
  });

  it('shows the application version', () => {
    renderHeader(null);
    expect(screen.getByText(`GenSynth ${APP_VERSION}`)).toBeInTheDocument();
  });

  it('opens the feedback form in the browser from its button', () => {
    renderHeader(null);
    fireEvent.click(screen.getByRole('button', { name: /Feedback/ }));
    expect(openExternalUrl).toHaveBeenCalledWith('https://forms.gle/example');
  });

  it('hides the feedback button when the forms are not configured', () => {
    feedbackAvailable.mockReturnValueOnce(false);
    renderHeader(null);
    expect(screen.queryByRole('button', { name: /Feedback/ })).toBeNull();
  });
});
