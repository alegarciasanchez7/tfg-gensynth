import { cleanup, render } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const { reportUiErrorToCore, mockUseApp, listeners, dialog, closeWindow } = vi.hoisted(() => ({
  reportUiErrorToCore: vi.fn(),
  closeWindow: vi.fn(),
  mockUseApp: vi.fn(),
  // Core events App listens to, and the last props of the close-configuration dialog
  listeners: {} as Record<string, (payload: unknown) => void>,
  dialog: { props: null as null | { isOpen: boolean; reason: string; onConfirm: (saveFirst: boolean) => Promise<void> } },
}));

// Only the global error wiring of App is under test: every panel is replaced by an empty stub
vi.mock('./core/uiErrorReporter', () => ({ reportUiErrorToCore }));
vi.mock('./context', () => ({ useApp: () => mockUseApp() }));
vi.mock('./components/layout/header/Header', () => ({ Header: () => null }));
vi.mock('./components/layout/resource-bar/ResourceBar', () => ({ ResourceBar: () => null }));
vi.mock('./components/layout/panels/left/LeftPanel', () => ({ LeftPanel: () => null }));
vi.mock('./components/workspace/Workspace', () => ({ Workspace: () => null }));
vi.mock('./components/layout/panels/right/RightPanel', () => ({ RightPanel: () => null }));
vi.mock('./components/layout/panels/bottom/BottomPanel', () => ({ BottomPanel: () => null }));
vi.mock('./components/layout/header/RestartOverlay', () => ({ RestartOverlay: () => null }));
vi.mock('./components/dialogs/CloseConfigurationDialog', () => ({
  CloseConfigurationDialog: (props: { isOpen: boolean; reason: string; onConfirm: (saveFirst: boolean) => Promise<void> }) => {
    dialog.props = props;
    return null;
  },
}));
vi.mock('./core/bridge', () => ({
  CoreCommands: { closeWindow: (confirmed: boolean) => closeWindow(confirmed) },
  bridge: {
    on: (event: string, callback: (payload: unknown) => void) => {
      listeners[event] = callback;
      return () => delete listeners[event];
    },
  },
}));
vi.mock('./components/common/ConfirmDeleteDialog', () => ({ ConfirmDeleteDialog: () => null }));
vi.mock('./components/replay/ReplayView', () => ({
  ReplayView: (props: { recording: { fileName: string }; onBack: () => void }) => (
    <button type="button" onClick={props.onBack}>replaying {props.recording.fileName}</button>
  ),
}));
vi.mock('sonner', () => ({ Toaster: () => null, toast: { info: vi.fn() } }));

import { act } from '@testing-library/react';
import App from './App';

describe('App', () => {
  beforeEach(() => {
    reportUiErrorToCore.mockReset().mockResolvedValue(undefined);
    mockUseApp.mockReturnValue({
      state: {
        isDark: false,
        isDirty: false,
        selection: { type: 'none' },
        groups: [],
        variables: [],
        dirtyItems: undefined,
        settings: { groupsMode: 'parallel' },
      },
      actions: {},
    });
  });

  afterEach(() => cleanup());

  it('reports uncaught UI errors to the Core', () => {
    render(<App />);

    window.dispatchEvent(new ErrorEvent('error', { message: 'boom', filename: 'Panel.tsx', lineno: 7 }));

    expect(reportUiErrorToCore).toHaveBeenCalledWith('[UI CRASH] boom at Panel.tsx:7');
  });

  it('reports unhandled promise rejections to the Core', () => {
    render(<App />);

    const event = new Event('unhandledrejection') as PromiseRejectionEvent;
    Object.defineProperty(event, 'reason', { value: 'Core unreachable' });
    window.dispatchEvent(event);

    expect(reportUiErrorToCore).toHaveBeenCalledWith('[UI UNHANDLED REJECTION] Core unreachable');
  });

  describe('projects sent from outside (edit in the command line, double click)', () => {
    const loadProjectState = vi.fn();

    const renderWith = (isDirty: boolean) => {
      loadProjectState.mockReset().mockResolvedValue(true);
      mockUseApp.mockReturnValue({
        state: { isDark: false, isDirty, selection: { type: 'none' }, groups: [], variables: [], dirtyItems: undefined, settings: { groupsMode: 'parallel' } },
        actions: { loadProjectState, newProjectState: vi.fn(), saveProjectState: vi.fn() },
      });
      return render(<App />);
    };

    it('loads the file at once when there are no unsaved changes', () => {
      renderWith(false);

      act(() => listeners['open-project-requested']({ filePath: '/p/plant.gsynth' }));

      expect(loadProjectState).toHaveBeenCalledWith(undefined, '/p/plant.gsynth');
      expect(dialog.props?.isOpen).toBe(false);
    });

    it('asks first when there are unsaved changes, then loads that file', async () => {
      renderWith(true);

      act(() => listeners['open-project-requested']({ filePath: '/p/plant.gsynth' }));

      expect(loadProjectState).not.toHaveBeenCalled();
      expect(dialog.props).toMatchObject({ isOpen: true, reason: 'load' });

      await act(() => dialog.props!.onConfirm(false));

      expect(loadProjectState).toHaveBeenCalledWith(undefined, '/p/plant.gsynth');
    });

    it('opens a recording in replay mode without asking about the project', () => {
      const openRecording = vi.fn().mockResolvedValue(true);
      loadProjectState.mockReset();
      mockUseApp.mockReturnValue({
        state: { isDark: false, isDirty: true, selection: { type: 'none' }, groups: [], variables: [], dirtyItems: undefined, settings: { groupsMode: 'parallel' } },
        actions: { loadProjectState, openRecording, newProjectState: vi.fn(), saveProjectState: vi.fn() },
      });
      render(<App />);

      act(() => listeners['open-project-requested']({ filePath: '/r/plant.GSREC' }));

      expect(openRecording).toHaveBeenCalledWith('/r/plant.GSREC');
      expect(loadProjectState).not.toHaveBeenCalled();
      expect(dialog.props?.isOpen).toBe(false);
    });

    it('goes through New when no file is sent', () => {
      renderWith(false);

      act(() => listeners['open-project-requested']({}));

      expect(dialog.props).toMatchObject({ isOpen: true, reason: 'new' });
      expect(loadProjectState).not.toHaveBeenCalled();
    });
  });

  describe('closing the desktop window', () => {
    const saveProjectState = vi.fn();
    const renderWith = (isDirty: boolean) => {
      closeWindow.mockReset().mockResolvedValue({ status: 'ok' });
      saveProjectState.mockReset().mockResolvedValue(true);
      mockUseApp.mockReturnValue({
        state: { isDark: false, isDirty, selection: { type: 'none' }, groups: [], variables: [], dirtyItems: undefined, settings: { groupsMode: 'parallel' } },
        actions: { loadProjectState: vi.fn(), newProjectState: vi.fn(), saveProjectState },
      });
      return render(<App />);
    };

    it('closes at once when there are no unsaved changes', () => {
      renderWith(false);

      act(() => listeners['close-requested']({}));

      expect(closeWindow).toHaveBeenCalledWith(true);
      expect(dialog.props?.isOpen).toBe(false);
    });

    it('asks first when there are unsaved changes and closes only once the user confirms', async () => {
      renderWith(true);

      act(() => listeners['close-requested']({}));

      expect(closeWindow).toHaveBeenCalledTimes(1);
      expect(closeWindow).toHaveBeenCalledWith(false);
      expect(dialog.props).toMatchObject({ isOpen: true, reason: 'quit' });

      await act(() => dialog.props!.onConfirm(true));

      expect(saveProjectState).toHaveBeenCalled();
      expect(closeWindow).toHaveBeenLastCalledWith(true);
    });

    it('does not ask the browser to confirm the unload once the user decided to close', async () => {
      renderWith(true);
      const unsaved = new Event('beforeunload', { cancelable: true });
      window.dispatchEvent(unsaved);
      expect(unsaved.defaultPrevented).toBe(true);

      act(() => listeners['close-requested']({}));
      await act(() => dialog.props!.onConfirm(false));

      const closing = new Event('beforeunload', { cancelable: true });
      window.dispatchEvent(closing);
      expect(closing.defaultPrevented).toBe(false);
    });
  });

  it('shows the replay mode instead of the editor while a recording is open', async () => {
    const closeRecording = vi.fn().mockResolvedValue(undefined);
    mockUseApp.mockReturnValue({
      state: {
        isDark: false, isDirty: false, selection: { type: 'none' }, groups: [], variables: [], dirtyItems: undefined,
        settings: { groupsMode: 'parallel' }, replay: { path: '/r/plant.gsrec', fileName: 'plant.gsrec' },
      },
      actions: { closeRecording, getReplayMessages: vi.fn() },
    });
    const { findByRole } = render(<App />);

    // The replay mode is loaded on first use
    const back = await findByRole('button', { name: 'replaying plant.gsrec' }, { timeout: 5000 });
    await act(async () => back.click());

    expect(closeRecording).toHaveBeenCalled();
  });

  it('stops listening once unmounted', () => {
    const { unmount } = render(<App />);
    unmount();

    window.dispatchEvent(new ErrorEvent('error', { message: 'late' }));

    expect(reportUiErrorToCore).not.toHaveBeenCalled();
  });
});
