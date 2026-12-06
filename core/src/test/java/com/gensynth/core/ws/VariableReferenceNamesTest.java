package com.gensynth.core.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.model.Variable;
import com.gensynth.core.persistence.NoOpStateRepository;
import com.gensynth.core.ws.runtime.FlowRuntime;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * A string variable that takes its values from a GROUP list (by the list's id): clones point to
 * their own list, GROUP and GLOBAL variables created from a flow are not copied twice, and a
 * group that cannot start names the variables, flows and groups instead of their ids.
 */
public class VariableReferenceNamesTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String LIST_ID = "8c540bc0-d94e-4a5e-95ab-5372543a51a5";
    private static final String MESSAGE_ID = "7b2bca70-0000-4000-8000-000000000001";
    private static final String TIME_ID = "0c61efa0-0000-4000-8000-000000000002";

    private UiBridgeWebSocketServer server;

    @Before
    public void setUp() throws Exception {
        server = UiBridgeWebSocketServer.createHeadless(new ConnectorCatalogService(), new NoOpStateRepository());
        // As the UI saves them, the GROUP and GLOBAL variables also carry the flow they were created from
        server.stateCommandHandler.importProject(MAPPER.readTree("""
                {"groups": [{"id": "g1", "name": "G1", "flows": [
                    {"id": "f1", "name": "S1", "technology": "file", "template": "{{mensaje}} {{time}}"}]}],
                 "variables": [
                  {"id": "%s", "name": "lista", "scope": "group", "groupId": "g1", "flowId": "f1", "type": "list",
                   "config": {"selectionStrategy": "RANDOM", "items": [{"id": "i1", "value": "a"}]}},
                  {"id": "%s", "name": "mensaje", "scope": "local", "groupId": "g1", "flowId": "f1", "type": "string",
                   "config": {"pattern": "CONSTANT", "constantValue": "x", "sourceListVariableId": "%s"}},
                  {"id": "%s", "name": "time", "scope": "global", "flowId": "f1", "type": "numeric", "config": {}}]}
                """.formatted(LIST_ID, MESSAGE_ID, LIST_ID, TIME_ID)), false);
    }

    @After
    public void tearDown() {
        server.shutdown();
    }

    private void send(String type, String payload) {
        server.onMessage(null, "{\"type\":\"" + type + "\",\"commandId\":\"c\",\"protocolVersion\":\"1.0.0\",\"payload\":" + payload + "}");
    }

    private GroupRuntime groupNamed(String name) {
        return server.groupsById.values().stream().filter(group -> group.name.equals(name)).findFirst().orElseThrow();
    }

    private List<Variable> variablesOfGroup(String groupId) {
        return server.variablesById.values().stream().filter(variable -> groupId.equals(variable.getGroupId())).toList();
    }

    private static Variable named(List<Variable> variables, String name) {
        return variables.stream().filter(variable -> variable.getName().equals(name)).findFirst().orElseThrow();
    }

    @Test
    public void aClonedGroupUsesItsOwnListAndCopiesEachVariableOnce() {
        send("CLONE_GROUP", "{\"groupId\":\"g1\",\"count\":1}");

        GroupRuntime clone = groupNamed("G1 (Clone 1)");
        List<Variable> copies = variablesOfGroup(clone.id);
        assertEquals("one list and one string, the global variable is not copied", 2, copies.size());
        Variable list = named(copies, "lista");
        assertEquals("GROUP", list.getScope());
        assertEquals(list.getId(), named(copies, "mensaje").getConfig().get("sourceListVariableId"));
        assertEquals(LIST_ID, server.variablesById.get(MESSAGE_ID).getConfig().get("sourceListVariableId"));
        assertEquals(1, server.variablesById.values().stream().filter(variable -> variable.getName().equals("time")).count());

        server.flowCommandHandler.validateGroupForStart(clone);
    }

    @Test
    public void aClonedFlowUsesItsOwnLocalListAndKeepsTheGroupOnes() {
        String localListId = "11111111-0000-4000-8000-000000000003";
        server.variablesById.put(localListId, new Variable(localListId, "local", "LOCAL", "list", "",
            Map.of("selectionStrategy", "RANDOM", "items", List.of(Map.of("id", "i1", "value", "b"))), "f1", "g1"));
        Map<String, Object> config = new HashMap<>(server.variablesById.get(MESSAGE_ID).getConfig());
        config.put("sourceListVariableId", localListId);
        server.variablesById.put(MESSAGE_ID, new Variable(MESSAGE_ID, "mensaje", "LOCAL", "string", "", config, "f1", "g1"));

        send("CLONE_FLOW", "{\"groupId\":\"g1\",\"flowId\":\"f1\",\"count\":1}");

        GroupRuntime group = server.groupsById.get("g1");
        FlowRuntime clone = group.flows.get(1);
        List<Variable> copies = server.variablesById.values().stream()
            .filter(variable -> clone.id.equals(variable.getFlowId())).toList();
        assertEquals("only the LOCAL variables are copied", 2, copies.size());
        assertEquals(named(copies, "local").getId(), named(copies, "mensaje").getConfig().get("sourceListVariableId"));
        assertEquals(1, server.variablesById.values().stream().filter(variable -> variable.getName().equals("lista")).count());

        server.flowCommandHandler.validateGroupForStart(group);
    }

    @Test
    public void aListOfAnotherGroupIsNamedWithItsGroup() {
        send("CLONE_GROUP", "{\"groupId\":\"g1\",\"count\":1}");
        GroupRuntime clone = groupNamed("G1 (Clone 1)");
        // An older clone still pointing to the list of the original group
        Variable message = named(variablesOfGroup(clone.id), "mensaje");
        Map<String, Object> config = new HashMap<>(message.getConfig());
        config.put("sourceListVariableId", LIST_ID);
        server.variablesById.put(message.getId(), new Variable(message.getId(), "mensaje", "LOCAL", "string", "",
            config, message.getFlowId(), clone.id));

        IllegalStateException error = assertThrows(IllegalStateException.class,
            () -> server.flowCommandHandler.validateGroupForStart(clone));

        assertEquals("Broken reference detected: Variable 'mensaje' of flow 'S1' (group 'G1 (Clone 1)') uses the GROUP "
            + "variable 'lista' of group 'G1', which the flows of group 'G1 (Clone 1)' cannot use. "
            + "Choose one they can use in 'mensaje'.", error.getMessage());
    }

    @Test
    public void aDeletedListIsReportedWithoutItsId() {
        server.variablesById.remove(LIST_ID);
        GroupRuntime group = server.groupsById.get("g1");

        IllegalStateException error = assertThrows(IllegalStateException.class,
            () -> server.flowCommandHandler.validateGroupForStart(group));

        String message = error.getMessage();
        assertTrue(message, message.contains("Variable 'mensaje' of flow 'S1' (group 'G1') uses a variable that no longer exists"));
        assertFalse(message, message.contains(LIST_ID));
        assertFalse(message, message.contains(MESSAGE_ID));
    }
}
