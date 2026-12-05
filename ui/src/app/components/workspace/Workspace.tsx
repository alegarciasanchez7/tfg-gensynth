import type { Selection, Group, SharedOutput, Variable } from '../../types';
import { EmptyWorkspace } from './EmptyWorkspace';
import { GroupWorkspace } from './GroupWorkspace';
import { FlowWorkspace } from './FlowWorkspace';
import { OutputWorkspace } from './OutputWorkspace';
import { useApp } from '../../context';
import { VariableEditorWorkspace } from './variables/VariableEditorWorkspace';
import { WorkspaceBreadcrumb } from './WorkspaceBreadcrumb';

interface WorkspaceProps {
  selection: Selection;
  groups: Group[];
  variables: Variable[];
  onSelectGroup: (groupId: string) => void;
  onSelectFlow: (groupId: string, flowId: string) => void;
  formatTemplate: Record<string, string>;
  onFormatChange: (flowId: string, template: string) => void;
  onClearVariableSelection: () => void;
  onClearSelection: () => void;
}

/** The shared output the selection points to, if it still exists. */
function selectedOutput(selection: Selection, outputs: readonly SharedOutput[]): SharedOutput | undefined {
  return selection.type === 'output' ? outputs.find((output) => output.id === selection.outputId) : undefined;
}

export function Workspace({
  selection,
  groups,
  variables,
  formatTemplate,
  onSelectGroup,
  onSelectFlow,
  onFormatChange,
  onClearVariableSelection,
  onClearSelection,
}: Readonly<WorkspaceProps>) {
  const { state } = useApp();
  const findGroup = (id?: string) => groups.find(g => g.id === id);
  const findFlow = (gId?: string, fId?: string) => groups.find(g => g.id === gId)?.flows.find(f => f.id === fId);
  const findVariable = (id?: string) => variables.find(v => v.id === (id || (selection.type === 'variable' ? selection.variableId : undefined)));

  const breadcrumb = (
    <WorkspaceBreadcrumb
      selection={selection}
      groups={groups}
      variables={variables}
      onSelectGroup={onSelectGroup}
      onSelectFlow={onSelectFlow}
      onClearSelection={onClearSelection}
      outputs={state.outputs}
    />
  );

  if (selection.type === 'variable' && selection.variableId) {
    const variable = findVariable();
    if (variable) {
      return (
        <div className="flex-1 flex flex-col overflow-hidden bg-[var(--c-bg3)]">
          {breadcrumb}
          {/* Keyed by variable so editor state (warnings, drafts, fullscreen) never carries over */}
          <VariableEditorWorkspace key={variable.id} variable={variable} onBack={onClearVariableSelection} />
        </div>
      );
    }
  }

  const output = selectedOutput(selection, state.outputs);
  if (output) {
    return (
      <div className="flex-1 flex flex-col overflow-hidden bg-[var(--c-bg3)]">
        {breadcrumb}
        {/* Keyed by output so drafts and the live monitor never carry over */}
        <OutputWorkspace key={output.id} output={output} />
      </div>
    );
  }

  if (selection.type === 'group' && selection.groupId) {
    const group = findGroup(selection.groupId);
    if (group) {
      return (
        <div className="flex-1 flex flex-col overflow-hidden bg-[var(--c-bg3)]">
          {breadcrumb}
          <GroupWorkspace group={group} />
        </div>
      );
    }
  }

  if (selection.type === 'flow' && selection.groupId && selection.flowId) {
    const group = findGroup(selection.groupId);
    const flow = findFlow(selection.groupId, selection.flowId);
    if (group && flow) {
      return (
        <div className="flex-1 flex flex-col overflow-hidden bg-[var(--c-bg3)]">
          {breadcrumb}
          <FlowWorkspace
            flow={flow}
            group={group}
            template={formatTemplate[flow.id]}
            onTemplateChange={(t) => onFormatChange(flow.id, t)}
          />
        </div>
      );
    }
  }

  return (
    <div className="flex-1 flex flex-col overflow-hidden bg-[var(--c-bg3)]">
      {breadcrumb}
      <EmptyWorkspace />
    </div>
  );
}
