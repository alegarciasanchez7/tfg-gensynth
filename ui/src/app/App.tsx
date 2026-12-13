import { Header } from './components/layout/header/Header';
import { RecordButton } from './components/layout/header/RecordButton';
import { ResourceBar } from './components/layout/resource-bar/ResourceBar';
import { LeftPanel } from './components/layout/panels/left/LeftPanel';
import { Workspace } from './components/workspace/Workspace';
import { RightPanel } from './components/layout/panels/right/RightPanel';
import { BottomPanel } from './components/layout/panels/bottom/BottomPanel';
import { useApp } from './context';
import { Toaster, toast } from 'sonner';
import { RestartOverlay } from './components/layout/header/RestartOverlay';
import {
  CloseConfigurationDialog,
  type CloseConfigurationReason,
} from './components/dialogs/CloseConfigurationDialog';
import { pickProjectFile, type PickedProjectFile } from './core/fileStorage';
import { useCallback, useEffect, useRef, useState } from 'react';
import { useDocumentTheme } from './context/hooks/useDocumentTheme';
import { resolveDiscardTarget, useKeyboardShortcuts } from './context/hooks/useKeyboardShortcuts';
import { ConfirmDeleteDialog } from './components/common/ConfirmDeleteDialog';
import { reportUiErrorToCore } from './core/uiErrorReporter';
import { UpdateAvailableDialog } from './components/dialogs/UpdateAvailableDialog';
import { UpdateProgressDialog } from './components/dialogs/UpdateProgressDialog';
import { useUpdateCheck } from './context/hooks/useUpdateCheck';
import { openExternalUrl } from './core/jcef';
import { bridge, CoreCommands } from './core/bridge';
import type { Group, SharedOutput, Variable } from './types';
import type { DiscardItemType } from './context/actions/discardActions';
import { LazyReplayView } from './components/replay/LazyReplayView';
import { OpenRecordingDialog } from './components/replay/OpenRecordingDialog';
import { RECORDING_FILE_EXTENSION } from './core/recordingFiles';

/** Name of the variable, group, flow or output whose changes the discard shortcut discards. */
function findDiscardTargetName(
  target: { type: DiscardItemType; id: string },
  variables: readonly Variable[],
  groups: readonly Group[],
  outputs: readonly SharedOutput[],
): string | undefined {
  if (target.type === 'output') {
    return outputs.find((output) => output.id === target.id)?.name;
  }
  if (target.type === 'variable') {
    return variables.find((variable) => variable.id === target.id)?.name;
  }
  if (target.type === 'group') {
    return groups.find((group) => group.id === target.id)?.name;
  }
  return groups.flatMap((group) => group.flows).find((flow) => flow.id === target.id)?.name;
}

/** Project switch waiting for the user to confirm closing the current configuration. */
interface PendingProjectAction {
  reason: CloseConfigurationReason;
  /** File already picked for 'load' (browser mode). Desktop mode picks it after confirming. */
  file?: PickedProjectFile | null;
  /** Desktop mode: file to load without the dialog (sent by the command line or a double click). */
  filePath?: string;
}

export default function App() {
  const { state, actions } = useApp();
  const [pendingAction, setPendingAction] = useState<PendingProjectAction | null>(null);
  const [isDiscardAllOpen, setIsDiscardAllOpen] = useState(false);
  const [isOpenRecordingOpen, setIsOpenRecordingOpen] = useState(false);
  const isSavingRef = useRef(false);

  const {
    isDark,
    systemStatus,
    currentFileName,
    isDirty,
    connectionMode,
    selection,
    groups,
    variables,
    bottomTab,
    formatTemplates,
    latestConnectors,
    connectorHealthSummary,
    isRestarting,
  } = state;

  // At most one silent check per session; the user decides whether to install
  useUpdateCheck(state, actions.checkForUpdates);

  useEffect(() => {
    const handleError = (event: ErrorEvent) => {
      void reportUiErrorToCore(`[UI CRASH] ${event.message} at ${event.filename}:${event.lineno}`);
    };

    const handleRejection = (event: PromiseRejectionEvent) => {
      void reportUiErrorToCore(`[UI UNHANDLED REJECTION] ${event.reason}`);
    };

    window.addEventListener('error', handleError);
    window.addEventListener('unhandledrejection', handleRejection);
    return () => {
      window.removeEventListener('error', handleError);
      window.removeEventListener('unhandledrejection', handleRejection);
    };
  }, []);

  // Set once the user confirmed closing the desktop window: the window then closes without asking again
  const closingRef = useRef(false);

  /** Closes the desktop window; the user already decided about the unsaved changes. */
  const closeWindow = useCallback(() => {
    closingRef.current = true;
    CoreCommands.closeWindow(true).catch(() => {
      // The window stays open: ask again next time
      closingRef.current = false;
    });
  }, []);

  // Window unload guard against accidental tab closing with unsaved changes
  useEffect(() => {
    const handleBeforeUnload = (e: BeforeUnloadEvent) => {
      if (isDirty && !closingRef.current) {
        e.preventDefault();
      }
    };
    window.addEventListener('beforeunload', handleBeforeUnload);
    return () => window.removeEventListener('beforeunload', handleBeforeUnload);
  }, [isDirty]);

  // "New" always asks for confirmation since it closes the current configuration
  const handleNewProjectRequest = () => {
    setPendingAction({ reason: 'new' });
  };

  const handleLoadProjectRequest = async () => {
    if (!isDirty) {
      await actions.loadProjectState();
      return;
    }
    if (connectionMode === 'jcef') {
      setPendingAction({ reason: 'load' });
      return;
    }
    // Pick the file first, while the click still counts as a user gesture for the file picker
    const file = await pickProjectFile();
    if (file) {
      setPendingAction({ reason: 'load', file });
    }
  };

  const handleCloseConfirm = async (saveFirst: boolean) => {
    const action = pendingAction;
    if (!action) return;
    // Keep the dialog open if saving was cancelled or failed, so nothing is lost
    if (saveFirst && !(await actions.saveProjectState())) return;

    setPendingAction(null);
    if (action.reason === 'quit') {
      closeWindow();
    } else if (action.reason === 'new') {
      await actions.newProjectState();
    } else {
      await actions.loadProjectState(action.file, action.filePath);
    }
  };

  // A recording opens in replay mode: the desktop app shows its open dialog, the browser asks for
  // the path (it cannot give the path of a picked file and the Core reads the file itself)
  const handleOpenRecordingRequest = () => {
    if (connectionMode === 'jcef') {
      void actions.openRecording();
    } else {
      setIsOpenRecordingOpen(true);
    }
  };

  const handleOpenRecordingPath = async (filePath: string) => {
    const opened = await actions.openRecording(filePath);
    if (opened) setIsOpenRecordingOpen(false);
    return opened;
  };

  // A project sent from outside (`edit` in the command line, a double click on a .gsynth) goes
  // through the same steps as Load and New, asking first when there are unsaved changes. A
  // recording (.gsrec) opens in replay mode at once: the project stays loaded as it is
  const isDirtyRef = useRef(isDirty);
  useEffect(() => {
    isDirtyRef.current = isDirty;
  }, [isDirty]);
  const loadProjectState = actions.loadProjectState;
  const openRecording = actions.openRecording;
  useEffect(() => bridge.on('open-project-requested', ({ filePath }) => {
    if (filePath?.toLowerCase().endsWith(RECORDING_FILE_EXTENSION)) {
      void openRecording(filePath);
    } else if (!filePath) {
      setPendingAction({ reason: 'new' });
    } else if (isDirtyRef.current) {
      setPendingAction({ reason: 'load', filePath });
    } else {
      void loadProjectState(undefined, filePath);
    }
  }), [loadProjectState, openRecording]);

  // The user closed the desktop window: close it at once when there is nothing to lose, otherwise
  // ask with the same dialog as Load and New (the Core waits for the answer, see CLOSE_WINDOW)
  useEffect(() => bridge.on('close-requested', () => {
    if (!isDirtyRef.current) {
      closeWindow();
      return;
    }
    setPendingAction({ reason: 'quit' });
    CoreCommands.closeWindow(false).catch(() => {
      // The Core only learns the user is being asked: nothing to do if it cannot be told
    });
  }), [closeWindow]);

  // Usar templates del estado directamente
  const mergedTemplates = formatTemplates;

  useDocumentTheme(isDark);

  // Ctrl+S: same as the Save button (ignored while a save is still running)
  const handleSaveShortcut = async () => {
    if (isSavingRef.current) return;
    isSavingRef.current = true;
    try {
      await actions.saveProjectState();
    } finally {
      isSavingRef.current = false;
    }
  };

  // Ctrl+Z: same as the Discard button of the selected group/flow/variable, or a confirmed
  // general discard when nothing is selected
  const handleDiscardShortcut = () => {
    const target = resolveDiscardTarget(selection, state.dirtyItems, isDirty);
    if (target === 'all') {
      setIsDiscardAllOpen(true);
      return;
    }
    if (!target) {
      toast.info(selection.type === 'none' ? 'No unsaved changes to discard' : `No unsaved changes in the selected ${selection.type}`);
      return;
    }
    const name = findDiscardTargetName(target, variables, groups, state.outputs);
    void actions.discardItemChanges(target.type, target.id);
    toast.info(`Changes discarded for ${target.type} "${name ?? target.id}"`);
  };

  useKeyboardShortcuts({ onSave: handleSaveShortcut, onDiscard: handleDiscardShortcut });

  const handleDiscardAllConfirm = async () => {
    setIsDiscardAllOpen(false);
    await actions.discardAllChanges();
    toast.info('All unsaved changes discarded');
  };

  return (
    <div
      className="h-screen w-screen flex flex-col overflow-hidden"
      style={{
        background: 'var(--c-bg3)',
        color: 'var(--c-tx2)',
        fontFamily: 'JetBrains Mono, monospace',
      }}
    >
      <RestartOverlay isVisible={isRestarting} />

      <UpdateAvailableDialog
        update={state.availableUpdate}
        isOpen={state.updateDialogOpen}
        onUpdateNow={(version) => { void actions.installUpdate(version); }}
        onNotNow={() => actions.setUpdateDialogOpen(false)}
        onSkipVersion={(version) => {
          actions.skipUpdateVersion(version);
          toast.info(`GenSynth ${version} skipped. You can still update from Settings.`);
        }}
        onOpenReleaseNotes={(url) => { void openExternalUrl(url); }}
      />

      <UpdateProgressDialog
        status={state.updateStatus}
        onCancel={() => { void actions.cancelUpdate(); }}
        onClose={actions.clearUpdateStatus}
      />

      <CloseConfigurationDialog
        isOpen={Boolean(pendingAction)}
        reason={pendingAction?.reason ?? 'new'}
        fileName={currentFileName}
        hasUnsavedChanges={isDirty}
        onConfirm={handleCloseConfirm}
        onCancel={() => setPendingAction(null)}
      />

      <OpenRecordingDialog
        isOpen={isOpenRecordingOpen}
        onCancel={() => setIsOpenRecordingOpen(false)}
        onOpen={handleOpenRecordingPath}
      />

      {state.replay ? (
        // Replay mode: a recording instead of the editor (the project stays loaded behind it)
        <LazyReplayView
          key={state.replay.path}
          recording={state.replay}
          status={state.replayStatus}
          connectors={state.connectorCatalog}
          onOpen={handleOpenRecordingRequest}
          onBack={() => { void actions.closeRecording(); }}
          fetchPage={actions.getReplayMessages}
          fetchAnalysis={actions.getReplayAnalysis}
          onStart={actions.startReplay}
          onPause={() => { void actions.pauseReplay(); }}
          onResume={() => { void actions.resumeReplay(); }}
          onStop={() => { void actions.stopReplay(); }}
        />
      ) : (
        <>
        {/* ── Header ────────────────────────────────── */}
        <Header
          systemStatus={systemStatus}
          onStatusToggle={actions.toggleSystem}
          onPauseToggle={actions.togglePause}
          onNewProject={handleNewProjectRequest}
          onLoadProject={handleLoadProjectRequest}
          onSaveProject={actions.saveProjectState}
          onSaveAsProject={actions.saveProjectStateAs}
          currentFileName={currentFileName}
          isDirty={isDirty}
          latestConnectors={latestConnectors}
          connectorHealthSummary={connectorHealthSummary}
          variables={variables}
          availableUpdateVersion={
            state.availableUpdate && state.availableUpdate.latestVersion !== state.skippedUpdateVersion
              ? state.availableUpdate.latestVersion
              : null
          }
          onShowUpdate={() => actions.setUpdateDialogOpen(true)}
          recordControl={<RecordButton />}
          onOpenRecording={handleOpenRecordingRequest}
        />

        {/* ── Compact telemetry bar ───────────────────── */}
        <ResourceBar />

        {/* ── Main 3-column layout ────────────────────── */}
        <div className="flex flex-1 overflow-hidden">
          {/* Left: Groups & Flows */}
          <LeftPanel
            groups={groups}
            variables={variables}
            selection={selection}
            formatTemplate={mergedTemplates}
            latestConnectors={latestConnectors}
            onSelectGroup={actions.selectGroup}
            onSelectFlow={actions.selectFlow}
            onToggleGroup={actions.toggleGroupExpanded}
            onCreateGroup={actions.createGroup}
            onDeleteGroup={actions.deleteGroup}
            onCreateFlow={actions.createFlow}
            onUpdateGroupConfig={actions.updateGroupConfig}
            onUpdateFlowConfig={actions.updateFlowConfig}
            onCloneGroup={actions.cloneGroup}
            onCloneFlow={actions.cloneFlow}
            onDeleteFlow={actions.deleteFlow}
            onReorderGroups={actions.reorderGroups}
            groupsRunSequentially={state.settings.groupsMode === 'sequential'}
            outputs={state.outputs}
            onCreateOutput={actions.createOutput}
          />

          {/* Center: Dynamic Workspace */}
          <Workspace
            selection={selection}
            groups={groups}
            variables={variables}
            onSelectGroup={actions.selectGroup}
            onSelectFlow={actions.selectFlow}
            formatTemplate={mergedTemplates}
            onFormatChange={actions.setFormatTemplate}
            onClearVariableSelection={actions.clearVariableSelection}
            onClearSelection={actions.clearSelection}
          />

          {/* Right: Variables */}
          <RightPanel
            variables={variables}
            selection={selection}
            onSelectVariable={actions.selectVariable}
            onInsertVariable={actions.insertVariable}
          />
        </div>

        {/* ── Bottom: Logs / Stats / Preview ─────────── */}
        <BottomPanel
          tab={bottomTab}
          onTabChange={actions.setBottomTab}
          systemStatus={systemStatus}
        />
        </>
      )}

      <ConfirmDeleteDialog
        open={isDiscardAllOpen}
        onOpenChange={setIsDiscardAllOpen}
        title="Discard all changes?"
        description="Every unsaved change (groups, flows, variables and settings) will be lost and the configuration will return to its last saved state. This cannot be undone."
        confirmLabel="Discard all"
        onConfirm={handleDiscardAllConfirm}
      />

      <Toaster position="top-right" richColors closeButton theme={isDark ? 'dark' : 'light'} />
    </div>
  );
}
