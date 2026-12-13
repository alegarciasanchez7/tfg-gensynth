import { useState, useMemo, type ReactNode } from 'react';
import { Power, Square, Pause, Play, FolderOpen, Save, Settings, Package, Plus, FilePlus, MessageSquare, Download, History } from 'lucide-react';
import type { SystemStatus, ConnectorHealthSummary, Variable } from '../../../types';
import type { ConnectorPluginDescriptor } from '../../../core/types';
import { PluginImportPanel } from './PluginImportPanel';
import { ConnectorCatalogDialog } from './ConnectorCatalogDialog';
import { SettingsDialog } from './settings/SettingsDialog';
import { toast } from 'sonner';
import { FEEDBACK_FORM_URL, isFeedbackAvailable } from '../../../core/feedback';
import { openExternalUrl } from '../../../core/jcef';
import { PROJECT_FILE_EXTENSION } from '../../../core/fileStorage';
import { APP_VERSION } from '../../../core/appInfo';
import { hasPreStartErrors as checkPreStartErrors } from './preStartCheck';
import { isSimulationActive } from '../../../core/systemStatus';

interface HeaderProps {
  systemStatus: SystemStatus;
  onStatusToggle: () => void;
  /** PAUSE while running, RESUME while paused (the button shows only during a run). */
  onPauseToggle?: () => void;
  onNewProject: () => void;
  onLoadProject: () => Promise<unknown>;
  onSaveProject: () => Promise<unknown>;
  onSaveAsProject: () => Promise<unknown>;
  currentFileName: string | null;
  isDirty: boolean;
  latestConnectors: ConnectorPluginDescriptor[];
  connectorHealthSummary: ConnectorHealthSummary[];
  variables: Variable[];
  /** Newer version the user has not skipped, shown as a small button next to the version. */
  availableUpdateVersion?: string | null;
  /** Opens the "update available" dialog again. */
  onShowUpdate?: () => void;
  /** The REC control shown next to START. */
  recordControl?: ReactNode;
  /** Opens a recording (.gsrec) in replay mode. */
  onOpenRecording?: () => void;
}

const systemStatusCfg: Record<SystemStatus, { color: string; dot: string; label: string; pulse: boolean }> = {
  running: { color: 'text-emerald-400', dot: 'bg-emerald-400', label: 'RUNNING', pulse: true },
  paused: { color: 'text-amber-400', dot: 'bg-amber-400', label: 'PAUSED', pulse: false },
  stopped: { color: 'text-slate-500', dot: 'bg-slate-400', label: 'STOPPED', pulse: false },
  processing: { color: 'text-amber-400', dot: 'bg-amber-400', label: 'PROCESSING', pulse: true },
};

const StatusBadge = ({ status }: { status: SystemStatus }) => {
  // The status comes from the Core: an unknown value must not crash the header
  const cfg = systemStatusCfg[status] ?? systemStatusCfg.stopped;

  return (
    <div
      className="flex items-center gap-2 px-3 py-1.5 bg-[var(--c-bg1)] border border-[var(--c-br1)] rounded"
      style={{ minWidth: 130 }}
    >
      <span className="relative flex h-2 w-2">
        <span className={`${cfg.dot} rounded-full w-2 h-2 ${cfg.pulse ? 'animate-pulse' : ''}`} />
      </span>
      <span className={`text-xs tracking-widest ${cfg.color}`} style={{ fontFamily: 'JetBrains Mono, monospace' }}>
        {cfg.label}
      </span>
    </div>
  );
};

/** Tooltip of the START/STOP button. */
function powerButtonTitle(isRunning: boolean, hasPreStartErrors: boolean): string {
  if (isRunning) return 'Stop simulator';
  if (hasPreStartErrors) return 'Warning: Validation errors or circular dependencies detected! Click to try starting anyway.';
  return 'Start simulator';
}

/** Colour classes of the START/STOP button: red to stop, amber when the start has warnings, green otherwise. */
function powerButtonToneClass(isRunning: boolean, hasPreStartErrors: boolean): string {
  if (isRunning) return 'border-red-500/50 bg-red-500/10 text-red-400 hover:bg-red-500/20';
  if (hasPreStartErrors) return 'border-amber-500/50 bg-amber-500/10 text-amber-400 hover:bg-amber-500/20';
  return 'border-emerald-500/50 bg-emerald-500/10 text-emerald-400 hover:bg-emerald-500/20';
}

export function Header({
  systemStatus,
  onStatusToggle,
  onPauseToggle,
  onNewProject,
  onLoadProject,
  onSaveProject,
  onSaveAsProject,
  currentFileName,
  isDirty,
  latestConnectors,
  connectorHealthSummary,
  variables = [],
  availableUpdateVersion = null,
  onShowUpdate,
  recordControl = null,
  onOpenRecording,
}: Readonly<HeaderProps>) {
  const [showSettings, setShowSettings] = useState(false);
  const [showCatalog, setShowCatalog] = useState(false);
  const [showPluginImport, setShowPluginImport] = useState(false);
  const [loadingState, setLoadingState] = useState(false);
  // STOP ends the run whether it is sending or paused
  const isRunning = isSimulationActive(systemStatus);
  const isPaused = systemStatus === 'paused';

  const displayName = currentFileName || 'Untitled';
  // Every project is a .gsynth file, so the extension is hidden to save header width
  const shortName = displayName.toLowerCase().endsWith(PROJECT_FILE_EXTENSION)
    ? displayName.slice(0, -PROJECT_FILE_EXTENSION.length)
    : displayName;

  // Perform a pre-start check to highlight interlock/cycle/broken-references errors
  const hasPreStartErrors = useMemo(() => checkPreStartErrors(variables), [variables]);

  /** Runs a file action (load/save) with the file buttons disabled, logging its failure. */
  const runFileAction = async (action: () => Promise<unknown>, label: string) => {
    setLoadingState(true);
    try {
      await action();
    } catch (error) {
      console.error(`[Header] ${label} project error:`, error);
    } finally {
      setLoadingState(false);
    }
  };

  return (
    <div
      className="relative z-[100] flex items-center gap-3 px-4 border-b border-[var(--c-br1)] bg-[var(--c-bg2)] shrink-0 select-none overflow-visible"
      style={{ height: 50 }}
    >
      {/* ── Left: Main Project Controls ── */}
      {/* Logo + Name + Dirty indicator */}
      <div className="flex items-center gap-2.5 mr-1 shrink-0">
        <div className="flex items-center justify-center w-7 h-7 overflow-hidden">
          <img src="/logo_azul.png" alt="GenSynth Logo" className="w-full h-full object-contain" />
        </div>
        <div className="flex items-center gap-1 min-w-0">
          <span
            className="max-w-[160px] truncate text-sm font-bold text-[var(--c-tx1)] tracking-tight"
            style={{ fontFamily: 'JetBrains Mono, monospace' }}
            title={displayName}
            data-testid="project-file-name"
          >
            {shortName}
          </span>
          {isDirty && (
            <span
              className="text-amber-400 font-bold text-sm"
              title="Unsaved changes in project"
            >
              *
            </span>
          )}
        </div>
      </div>

      {/* Separator */}
      <div className="w-px h-6 bg-[var(--c-br1)] shrink-0" />

      {/* Status badge */}
      <div className="shrink-0">
        <StatusBadge status={systemStatus} />
      </div>

      {/* Power controls */}
      <div className="flex items-center gap-1 shrink-0">
        <button
          onClick={onStatusToggle}
          title={powerButtonTitle(isRunning, hasPreStartErrors)}
          className={`flex items-center gap-1.5 px-3 py-1.5 rounded border text-xs transition-all ${powerButtonToneClass(isRunning, hasPreStartErrors)}`}
          style={{ fontFamily: 'JetBrains Mono, monospace' }}
        >
          {isRunning ? (
            <><Square size={11} fill="currentColor" /> STOP</>
          ) : (
            <><Power size={11} /> START</>
          )}
        </button>
        {isRunning && onPauseToggle && (
          // Icon only, like a media player: the badge already says RUNNING or PAUSED
          <button
            onClick={onPauseToggle}
            aria-label={isPaused ? 'RESUME' : 'PAUSE'}
            title={isPaused ? 'Resume the simulation where it left off' : 'Pause the simulation: nothing is sent until you resume it, and the outputs and the recording stay open'}
            className={`flex items-center justify-center w-7 h-7 rounded border transition-all ${isPaused
              ? 'border-emerald-500/50 bg-emerald-500/10 text-emerald-400 hover:bg-emerald-500/20'
              : 'border-amber-500/50 bg-amber-500/10 text-amber-400 hover:bg-amber-500/20'}`}
          >
            {isPaused ? <Play size={11} fill="currentColor" /> : <Pause size={11} fill="currentColor" />}
          </button>
        )}
        {recordControl}
      </div>

      {/* Separator */}
      <div className="w-px h-6 bg-[var(--c-br1)] shrink-0" />

      {/* File actions: New, Load, Save, Save as */}
      <div className="flex items-center gap-1 shrink-0">
        <button
          onClick={onNewProject}
          disabled={loadingState}
          title="Create a new configuration from scratch"
          className="flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-[var(--c-br1)] text-xs text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)] transition-all disabled:opacity-50 disabled:cursor-not-allowed"
        >
          <FilePlus size={12} /> New
        </button>
        <button
          onClick={() => runFileAction(onLoadProject, 'Load')}
          disabled={loadingState}
          title="Load configuration from file"
          className="flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-[var(--c-br1)] text-xs text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)] transition-all disabled:opacity-50 disabled:cursor-not-allowed"
        >
          <FolderOpen size={12} /> Load
        </button>
        {onOpenRecording && (
          <button
            onClick={onOpenRecording}
            disabled={loadingState}
            title="Open a recording (.gsrec) to look at its messages and replay them"
            className="flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-[var(--c-br1)] text-xs text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)] transition-all disabled:opacity-50 disabled:cursor-not-allowed"
          >
            <History size={12} /> Replay
          </button>
        )}
        <button
          onClick={() => runFileAction(onSaveProject, 'Save')}
          disabled={loadingState}
          title="Save changes to configuration file (Ctrl+S)"
          className="flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-[var(--c-br1)] text-xs text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)] transition-all disabled:opacity-50 disabled:cursor-not-allowed"
        >
          <Save size={12} /> Save
        </button>
        <button
          onClick={() => runFileAction(onSaveAsProject, 'Save As')}
          disabled={loadingState}
          title="Save configuration as a new file"
          className="flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-[var(--c-br1)] text-xs text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)] transition-all disabled:opacity-50 disabled:cursor-not-allowed"
        >
          <Save size={12} /> Save as
        </button>
      </div>

      {/* Separator */}
      <div className="w-px h-6 bg-[var(--c-br1)] shrink-0" />

      {/* Connector catalog button */}
      <div className="relative shrink-0">
        <button
          onClick={() => setShowCatalog(s => !s)}
          className={`flex items-center gap-1.5 px-2.5 py-1.5 rounded border text-xs transition-all ${showCatalog
              ? 'border-cyan-500/50 bg-cyan-500/10 text-cyan-400'
              : 'border-[var(--c-br1)] text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)]'
            }`}
          style={{ fontFamily: 'JetBrains Mono, monospace' }}
        >
          <Package size={12} /> Connectors ({latestConnectors.length})
        </button>
        {/* Mounted only while open, so the dialog always starts on the first connector */}
        {showCatalog && (
          <ConnectorCatalogDialog
            open
            onOpenChange={setShowCatalog}
            latestConnectors={latestConnectors}
            connectorHealthSummary={connectorHealthSummary}
            onImportPlugin={() => {
              setShowCatalog(false);
              setShowPluginImport(true);
            }}
          />
        )}
      </div>

      {/* Plugin import button */}
      <div className="relative shrink-0">
        <button
          id="plugin-import-toggle"
          onClick={() => setShowPluginImport(s => !s)}
          className={`flex items-center justify-center w-7 h-7 rounded border transition-all ${showPluginImport
              ? 'border-cyan-500/50 bg-cyan-500/10 text-cyan-400'
              : 'border-[var(--c-br1)] text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)]'
            }`}
          title="Import Plugin"
        >
          <Plus size={13} />
        </button>
        {showPluginImport && (
          <PluginImportPanel onClose={() => setShowPluginImport(false)} />
        )}
      </div>

      {/* Spacer */}
      <div className="flex-1 min-w-[12px]" />

      {/* Version badge: Settings shows it too, so narrow screens leave the room to the run controls */}
      <div className="hidden 2xl:block text-[10px] text-[var(--c-tx5)] tracking-wider shrink-0 mr-1" style={{ fontFamily: 'JetBrains Mono, monospace' }}>
        GenSynth {APP_VERSION}
      </div>

      {/* A newer version the user has not skipped: never installs by itself, only opens the dialog */}
      {availableUpdateVersion && onShowUpdate && (
        <button
          onClick={onShowUpdate}
          title={`GenSynth ${availableUpdateVersion} is available`}
          className="flex items-center gap-1.5 px-2 py-1 rounded border text-[10px] transition-all shrink-0 mr-1 border-cyan-500/40 text-cyan-500 hover:bg-cyan-500/10"
          style={{ fontFamily: 'JetBrains Mono, monospace' }}
        >
          <Download size={11} /> Update available
        </button>
      )}

      {/* Feedback */}
      {isFeedbackAvailable() && (
        <button
          onClick={() => {
            openExternalUrl(FEEDBACK_FORM_URL).catch((error: unknown) => {
              toast.error(`Could not open the feedback form: ${error instanceof Error ? error.message : String(error)}`);
            });
          }}
          title="Report a bug or send feedback: opens a form in your browser"
          className="flex items-center gap-1.5 px-2.5 py-1.5 rounded border text-xs transition-all shrink-0 border-[var(--c-br1)] text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)]"
          style={{ fontFamily: 'JetBrains Mono, monospace' }}
        >
          <MessageSquare size={12} /> Feedback
        </button>
      )}

      {/* Settings */}
      <div className="relative shrink-0">
        <button
          onClick={() => setShowSettings(true)}
          aria-label="Settings"
          title="Settings"
          className={`flex items-center justify-center w-7 h-7 rounded border transition-all ${showSettings
              ? 'border-cyan-500/50 bg-cyan-500/10 text-cyan-400'
              : 'border-[var(--c-br1)] text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)]'
            }`}
        >
          <Settings size={13} />
        </button>
        {/* Mounted only while open, so the dialog always starts on its first category */}
        {showSettings && <SettingsDialog open onOpenChange={setShowSettings} />}
      </div>
    </div>
  );
}
