package org.sagebionetworks.repo.manager.agent.specialist.entitymetadata;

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
import org.sagebionetworks.repo.manager.agent.CodeInterpreterFileManager;
import org.sagebionetworks.repo.manager.agent.CodeInterpreterTools;
import org.sagebionetworks.repo.manager.config.ManagerConfiguration;
import org.sagebionetworks.repo.service.EntityService;
import org.springaicommunity.agentcore.codeinterpreter.AgentCoreCodeInterpreterClient;
import org.springframework.ai.chat.model.ChatModel;

@ExtendWith(MockitoExtension.class)
public class EntityMetadataSpecialistFactoryTest {

	@Mock
	private ChatModel mockChatModel;

	@Mock
	private StackConfiguration mockStackConfig;

	@Mock
	private EntityService mockEntityService;

	@Mock
	private CodeInterpreterFileManager mockCodeInterpreterFileManager;

	@Mock
	private AgentCoreCodeInterpreterClient mockCodeInterpreterClient;

	private EntityMetadataSpecialistFactory factory;

	@BeforeEach
	public void setup() {
		// Real tool objects, so the tests see the tool names the specialist is actually given.
		EntityMetadataSpecialistTools entityMetadataSpecialistTools = new EntityMetadataSpecialistTools(mockEntityService,
				mockCodeInterpreterFileManager);
		CodeInterpreterTools codeInterpreterTools = new CodeInterpreterTools(mockCodeInterpreterClient);
		factory = new EntityMetadataSpecialistFactory(mockChatModel, mockStackConfig, entityMetadataSpecialistTools,
				codeInterpreterTools, new ManagerConfiguration().velocityEngine());
	}

	@Test
	public void testCreate() {
		// call under test
		EntityMetadataSpecialist specialist = (EntityMetadataSpecialist) factory.create();

		assertEquals(Set.of("getEntityDetails", "getAnnotations", "getSchemaBinding", "getChildren", "getFilesMetadata",
				"addFilesToSession", "runPython"), toolNames(specialist));
	}

	@Test
	public void testCreateWithoutCodeSession() {
		// call under test
		EntityMetadataSpecialist specialist = (EntityMetadataSpecialist) factory.createWithoutCodeSession();

		assertEquals(Set.of("getEntityDetails", "getAnnotations", "getSchemaBinding", "getChildren"),
				toolNames(specialist));
		verifyNoInteractions(mockCodeInterpreterClient, mockCodeInterpreterFileManager);
	}

	@Test
	public void testRenderSystemPrompt() {
		// call under test
		String prompt = factory.renderSystemPrompt(EntityMetadataSpecialistFactory.PROMPT_TEMPLATE);

		assertNotNull(prompt);
		assertTrue(prompt.contains("entity metadata specialist"));
		assertTrue(prompt.contains("getEntityDetails"));
		assertTrue(prompt.contains("getAnnotations"));
		assertTrue(prompt.contains("getSchemaBinding"));
		assertTrue(prompt.contains("getChildren"));
		assertTrue(prompt.contains("addFilesToSession"));
	}

	@Test
	public void testRenderSystemPromptWithoutCodeSessionTemplate() {
		// call under test
		String prompt = factory.renderSystemPrompt(EntityMetadataSpecialistFactory.PROMPT_TEMPLATE_WITHOUT_CODE_SESSION);

		assertTrue(prompt.contains("entity metadata specialist"));
		assertTrue(prompt.contains("exactly as they appear"));
		assertTrue(prompt.contains("the schema $id"));
		for (String sessionWord : List.of("addFilesToSession", "getFilesMetadata", "runPython", "session")) {
			assertFalse(prompt.contains(sessionWord), sessionWord);
		}
	}

	private static Set<String> toolNames(EntityMetadataSpecialist specialist) {
		return specialist.getToolCallbacks().stream().map(tool -> tool.getToolDefinition().name())
				.collect(Collectors.toSet());
	}
}
