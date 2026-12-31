package org.sagebionetworks.repo.manager.agent.specialist.entitymetadata;

import java.io.StringWriter;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.velocity.Template;
import org.apache.velocity.VelocityContext;
import org.apache.velocity.app.VelocityEngine;
import org.sagebionetworks.StackConfiguration;
import org.sagebionetworks.repo.manager.agent.Agent;
import org.sagebionetworks.repo.manager.agent.CodeInterpreterTools;
import org.sagebionetworks.repo.model.agent.AgentAccessLevel;
import org.sagebionetworks.repo.model.agent.SpecialistCard;
import org.sagebionetworks.repo.model.agent.SpecialistExample;
import org.sagebionetworks.repo.model.agent.SpecialistLifecycleState;
import org.sagebionetworks.repo.model.agent.SpecialistType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;

/**
 * Factory for creating {@link EntityMetadataSpecialist} instances. Each instance gets a fresh
 * conversation memory and a pre-rendered system prompt.
 */
@Service
public class EntityMetadataSpecialistFactory {

	public static final String DISPLAY_NAME = "Synapse Entity Metadata Specialist";

	static final String PROMPT_TEMPLATE = "prompts/entity-metadata-specialist.vtp";
	static final String PROMPT_TEMPLATE_WITHOUT_CODE_SESSION = "prompts/entity-metadata-specialist-without-code-session.vtp";
	// An allow-list, so a tool added to EntityMetadataSpecialistTools is excluded until it is added here.
	static final Set<String> TOOL_NAMES_WITHOUT_CODE_SESSION = Set.of("getEntityDetails", "getAnnotations", "getSchemaBinding",
			"getChildren");

	private final ChatModel chatModel;
	private final StackConfiguration stackConfig;
	private final EntityMetadataSpecialistTools entityMetadataSpecialistTools;
	private final CodeInterpreterTools codeInterpreterTools;
	private final VelocityEngine velocityEngine;
	private final String renderedSystemPrompt;
	private final String renderedSystemPromptWithoutCodeSession;

	public EntityMetadataSpecialistFactory(ChatModel chatModel, StackConfiguration stackConfig,
			EntityMetadataSpecialistTools entityMetadataSpecialistTools, CodeInterpreterTools codeInterpreterTools,
			VelocityEngine velocityEngine) {
		this.chatModel = chatModel;
		this.stackConfig = stackConfig;
		this.entityMetadataSpecialistTools = entityMetadataSpecialistTools;
		this.codeInterpreterTools = codeInterpreterTools;
		this.velocityEngine = velocityEngine;
		this.renderedSystemPrompt = renderSystemPrompt(PROMPT_TEMPLATE);
		this.renderedSystemPromptWithoutCodeSession = renderSystemPrompt(PROMPT_TEMPLATE_WITHOUT_CODE_SESSION);
	}

	/**
	 * @return A new copy of the public card that describes this specialist to supervisor developers.
	 */
	public static SpecialistCard card() {
		return new SpecialistCard().setSpecialistType(SpecialistType.ENTITY_METADATA).setDisplayName(DISPLAY_NAME)
				.setDescription("Retrieves and interprets a Synapse entity's details, annotations, bound JSON schema, and children.")
				.setProvider("Synapse").setExternal(false).setVersion("1.0.0")
				.setLifecycleState(SpecialistLifecycleState.ACTIVE)
				.setCapabilities(List.of("describe an entity", "list annotations, including schema-derived ones",
						"report the bound JSON schema", "list the children of a container"))
				.setInputDescription("A self-contained request naming the entity ID and what you need to know about it, "
						+ "for example its annotations, its schema binding, or the files in a folder.")
				.setOutputDescription("The entity's details as they appear in Synapse: names, types, annotation keys "
						+ "and values, the bound schema, or a list of children with their IDs.")
				.setRequiredAccessLevel(AgentAccessLevel.PUBLICLY_ACCESSIBLE)
				.setExampleInvocations(List.of(new SpecialistExample()
						.setQuery("Entity syn12345678: what annotations does it have, and is a JSON schema bound to it?")
						.setResponsePreview("syn12345678 is a FileEntity with annotations 'assay' = 'RNA-seq' and "
								+ "'species' = 'Human', validated against the bound schema 'org.example-Dataset-1.0.0'.")));
	}

	/**
	 * @return A specialist with every entity metadata tool and the code-interpreter tools. Its session tools copy
	 *         files into, and run Python in, the code-interpreter session supplied in the tool context.
	 */
	public Agent create() {
		List<ToolCallback> tools = Stream.concat(entityMetadataSpecialistTools.getToolCallbacks().stream(),
				codeInterpreterTools.getToolCallbacks().stream()).toList();
		return new EntityMetadataSpecialist(chatModel, stackConfig, tools, renderedSystemPrompt);
	}

	/**
	 * @return A specialist for a custom supervisor to delegate to. It has only the session-free tools
	 *         ({@link #TOOL_NAMES_WITHOUT_CODE_SESSION}), so it never needs a code-interpreter session, and it answers with
	 *         entity IDs, names, types, and annotation keys and values exactly as they appear in Synapse.
	 */
	public Agent createWithoutCodeSession() {
		List<ToolCallback> tools = entityMetadataSpecialistTools.getToolCallbacks().stream()
				.filter(tool -> TOOL_NAMES_WITHOUT_CODE_SESSION.contains(tool.getToolDefinition().name())).toList();
		return new EntityMetadataSpecialist(chatModel, stackConfig, tools, renderedSystemPromptWithoutCodeSession);
	}

	String renderSystemPrompt(String promptTemplate) {
		VelocityContext context = new VelocityContext();
		// The shared engine runs in strict-reference mode, so bind $D to a literal '$' and use ${D} in
		// the template wherever a literal dollar sign is intended (e.g. JSON Schema keywords like $ref/$id).
		context.put("D", "$");

		Template template = velocityEngine.getTemplate(promptTemplate);
		StringWriter writer = new StringWriter();
		template.merge(context, writer);
		return writer.toString();
	}
}
