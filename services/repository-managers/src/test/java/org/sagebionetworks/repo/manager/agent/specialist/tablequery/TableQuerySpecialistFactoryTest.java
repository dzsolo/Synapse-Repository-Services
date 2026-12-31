package org.sagebionetworks.repo.manager.agent.specialist.tablequery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sagebionetworks.StackConfiguration;
import org.sagebionetworks.repo.manager.EntityManager;
import org.sagebionetworks.repo.manager.agent.CodeInterpreterFileManager;
import org.sagebionetworks.repo.manager.agent.CodeInterpreterTools;
import org.sagebionetworks.repo.manager.config.ManagerConfiguration;
import org.sagebionetworks.repo.manager.table.TableManagerSupport;
import org.sagebionetworks.repo.manager.table.TableQueryManager;
import org.springaicommunity.agentcore.codeinterpreter.AgentCoreCodeInterpreterClient;
import org.springframework.ai.chat.model.ChatModel;

@ExtendWith(MockitoExtension.class)
public class TableQuerySpecialistFactoryTest {

	@Mock
	private ChatModel mockChatModel;

	@Mock
	private StackConfiguration mockStackConfig;

	@Mock
	private TableQueryManager mockTableQueryManager;

	@Mock
	private TableManagerSupport mockTableManagerSupport;

	@Mock
	private EntityManager mockEntityManager;

	@Mock
	private CodeInterpreterFileManager mockCodeInterpreterFileManager;

	@Mock
	private AgentCoreCodeInterpreterClient mockCodeInterpreterClient;

	private TableQuerySpecialistFactory factory;

	@BeforeEach
	public void setup() {
		// Real tool objects, so the tests see the tool names the specialist is actually given.
		TableQueryTools tableQueryTools = new TableQueryTools(mockTableQueryManager, mockTableManagerSupport,
				mockEntityManager, mockCodeInterpreterFileManager);
		CodeInterpreterTools codeInterpreterTools = new CodeInterpreterTools(mockCodeInterpreterClient);
		factory = new TableQuerySpecialistFactory(mockChatModel, mockStackConfig, tableQueryTools, codeInterpreterTools,
				new ManagerConfiguration().velocityEngine());
	}

	@Test
	public void testCreate() {
		// call under test
		TableQuerySpecialist specialist = (TableQuerySpecialist) factory.create();

		assertEquals(Set.of("describeTable", "queryTable", "writeQueryToSession", "runPython"), toolNames(specialist));
	}

	@Test
	public void testCreateWithoutCodeSession() {
		// call under test
		TableQuerySpecialist specialist = (TableQuerySpecialist) factory.createWithoutCodeSession();

		assertEquals(Set.of("describeTable", "queryTable"), toolNames(specialist));
		verifyNoInteractions(mockCodeInterpreterClient, mockCodeInterpreterFileManager);
	}

	@Test
	public void testRenderSystemPrompt() {
		// call under test
		String prompt = factory.renderSystemPrompt(TableQuerySpecialistFactory.PROMPT_TEMPLATE);

		assertNotNull(prompt);
		assertTrue(prompt.contains("Table Query specialist"));
		assertTrue(prompt.contains("Synapse SQL Reference:"));
		assertTrue(prompt.contains("JOINs and sub-queries are NOT supported"));
		assertTrue(prompt.contains("select * from syn123"));
	}

	@Test
	public void testRenderSystemPromptWithoutCodeSessionTemplate() {
		// call under test
		String prompt = factory.renderSystemPrompt(TableQuerySpecialistFactory.PROMPT_TEMPLATE_WITHOUT_CODE_SESSION);

		assertTrue(prompt.contains("Table Query specialist"));
		assertTrue(prompt.contains("exactly as they appear"));
		assertTrue(prompt.contains("select * from syn123"));
		for (String sessionWord : List.of("writeQueryToSession", "runPython", "session", "CSV")) {
			assertFalse(prompt.contains(sessionWord), sessionWord);
		}
	}

	@Test
	public void testLoadSqlExamples() {
		// call under test
		List<TableQuerySpecialistFactory.SqlExample> examples = factory.loadSqlExamples();

		assertNotNull(examples);
		assertFalse(examples.isEmpty());
		assertNotNull(examples.get(0).getCategory());
		assertNotNull(examples.get(0).getDescription());
		assertNotNull(examples.get(0).getSql());
	}

	private static Set<String> toolNames(TableQuerySpecialist specialist) {
		return specialist.getToolCallbacks().stream().map(tool -> tool.getToolDefinition().name())
				.collect(Collectors.toSet());
	}
}
