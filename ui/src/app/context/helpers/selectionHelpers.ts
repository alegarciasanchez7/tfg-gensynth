import type { Group, Selection, SharedOutput, Variable } from '../../types';

/**
 * Whether the selected group, flow, variable or shared output still exists (an empty selection
 * always does; a shared output too when the outputs are not given).
 */
export function selectionExists(selection: Selection, groups: Group[], variables: Variable[], outputs?: SharedOutput[]): boolean {
  switch (selection.type) {
    case 'group':
      return groups.some((group) => group.id === selection.groupId);
    case 'flow':
      return groups.some((group) => group.id === selection.groupId && group.flows.some((flow) => flow.id === selection.flowId));
    case 'variable':
      return variables.some((variable) => variable.id === selection.variableId);
    case 'output':
      return !outputs || outputs.some((output) => output.id === selection.outputId);
    default:
      return true;
  }
}
