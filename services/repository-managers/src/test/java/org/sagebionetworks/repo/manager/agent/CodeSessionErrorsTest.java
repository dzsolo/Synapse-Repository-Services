package org.sagebionetworks.repo.manager.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

public class CodeSessionErrorsTest {

	// The text AgentCoreCodeInterpreterClient returns when AgentCore has terminated the session.
	private static final String SESSION_NOT_ACTIVE = "Execution error: software.amazon.awssdk.services.bedrockagentcore."
			+ "model.ValidationException: Code interpreter session 01M9ZYEMD56VQD3J38NZTWZ8KJ is not active (Service: "
			+ "BedrockAgentCore, Status Code: 400, Request ID: 9a4f26ca-f435-42f6-a036-6255bc16a28e) (SDK Attempt Count: 1)";

	@Test
	public void testDescribeWithSessionNotActive() {
		// call under test
		String described = CodeSessionErrors.describe("Error: " + SESSION_NOT_ACTIVE);

		assertEquals(CodeSessionErrors.SESSION_ENDED_MESSAGE, described);
	}

	@Test
	public void testDescribeWithMissingAttachmentFromInspect() {
		String output = "FILE_NOT_FOUND: attachments/SpatialOmicsUpload.csv";

		// call under test
		String described = CodeSessionErrors.describe(output);

		assertEquals(CodeSessionErrors.MISSING_ATTACHMENT_NOTE + "\n" + output, described);
	}

	@Test
	public void testDescribeWithMissingAttachmentFromPython() {
		String output = "Error: FileNotFoundError: [Errno 2] No such file or directory: 'attachments/spatial_upload.csv'";

		// call under test
		String described = CodeSessionErrors.describe(output);

		assertEquals(CodeSessionErrors.MISSING_ATTACHMENT_NOTE + "\n" + output, described);
	}

	@Test
	public void testDescribeWithMissingNonAttachmentFile() {
		// A missing file the agent wrote itself is an ordinary error, not a lost attachment.
		String output = "FILE_NOT_FOUND: query_specialist/results.csv";

		// call under test
		String described = CodeSessionErrors.describe(output);

		assertEquals(output, described);
	}

	@Test
	public void testDescribeWithAttachmentMentionedWithoutError() {
		String output = "path: attachments/SpatialOmicsUpload.csv\nsize_bytes: 92132\nline_count: 123";

		// call under test
		String described = CodeSessionErrors.describe(output);

		assertEquals(output, described);
	}

	@Test
	public void testDescribeWithOrdinaryError() {
		String output = "Error: ParserError: Error tokenizing data. C error: Expected 6 fields in line 30, saw 15";

		// call under test
		String described = CodeSessionErrors.describe(output);

		assertEquals(output, described);
	}

	@Test
	public void testDescribeWithNull() {
		// call under test
		assertNull(CodeSessionErrors.describe(null));
	}
}
