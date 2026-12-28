package org.sagebionetworks.repo.manager.agent.tool;

import org.springframework.ai.chat.model.ToolContext;

/**
 * Test fixture for {@link JSONEntityTool#requiresWriteAccess()}: one tool that changes data and one that only
 * reads, each recording how many times it ran.
 */
public class ExampleWriteJSONEntityTool extends JSONEntityToolBase {

	private int writeCount;
	private int readCount;

	public ExampleWriteJSONEntityTool() {
		super();
	}

	@JSONEntityTool(name = "writeValue", description = "Changes a value", requiresWriteAccess = true)
	public String writeValue(@JSONEntityToolParam(description = "The new value", required = true) String value,
			ToolContext context) {
		writeCount++;
		return "wrote " + value;
	}

	@JSONEntityTool(name = "readValue", description = "Reads a value")
	public String readValue(ToolContext context) {
		readCount++;
		return "read";
	}

	public int getWriteCount() {
		return writeCount;
	}

	public int getReadCount() {
		return readCount;
	}
}
