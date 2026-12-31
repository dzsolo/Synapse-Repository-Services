package org.sagebionetworks.repo.manager.agent.specialist.entitymetadata;

import java.util.List;
import java.util.UUID;

import org.sagebionetworks.StackConfiguration;
import org.sagebionetworks.repo.manager.agent.Agent;
import org.springframework.ai.bedrock.converse.BedrockChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClient.ChatClientRequestSpec;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;

/**
 * A conversational entity metadata specialist agent. Each instance maintains its own
 * chat memory and is intended for a single task delegation (multi-turn within that task,
 * but discarded after).
 */
public class EntityMetadataSpecialist implements Agent {

	private final ChatClient chatClient;
	private final String conversationId;
	private final List<ToolCallback> toolCallbacks;

	EntityMetadataSpecialist(ChatModel chatModel, StackConfiguration stackConfig, List<ToolCallback> toolCallbacks,
			String systemPrompt) {
		this.toolCallbacks = toolCallbacks;
		this.conversationId = UUID.randomUUID().toString();
		ChatMemory memory = MessageWindowChatMemory.builder().maxMessages(20).build();
		this.chatClient = ChatClient.builder(chatModel)
				.defaultSystem(systemPrompt)
				.defaultToolCallbacks(toolCallbacks)
				.defaultAdvisors(MessageChatMemoryAdvisor.builder(memory).build())
				.defaultOptions(BedrockChatOptions.builder()
						.model(stackConfig.getModelIdClaudeHaiku())
						.maxTokens(Agent.MODELS_MAX_TOKENS)
						.build())
				.build();
	}

	List<ToolCallback> getToolCallbacks() {
		return toolCallbacks;
	}

	@Override
	public AgentRole getAgentRole() {
		return AgentRole.SPECIALIST;
	}

	@Override
	public ChatClientRequestSpec prepareChatClientRequestSpec(String message, ToolContext context) {
		return chatClient.prompt()
				.user(message)
				.toolContext(context.getContext())
				.advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId));
	}
}
